import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

final class JdbcOrders {
    private final String url;
    private final String user;
    private final String password;

    JdbcOrders(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    OrderResult evaluate(long orderId, OrderService service) throws SQLException {
        try (var connection = DriverManager.getConnection(url, user, password)) {
            connection.setAutoCommit(false);
            try {
                var result = evaluate(connection, orderId, service);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException error) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    error.addSuppressed(rollbackError);
                }
                throw error;
            }
        }
    }

    private OrderResult evaluate(Connection connection, long orderId, OrderService service)
            throws SQLException {
        // Lock the order before looking for a task so competing issues use the same task.
        var orders = read(connection, """
                SELECT customer_id, model_id, due_date, status, requirements
                FROM orders WHERE order_id = ? FOR UPDATE
                """, orderId, row -> new Order(orderId, row.getLong(1), row.getLong(2),
                row.getObject(3, LocalDate.class), row.getString(4), row.getString(5),
                List.of(), List.of(), List.of()));
        if (orders.isEmpty()) return null;

        var header = orders.getFirst();
        var measurements = read(connection, """
                SELECT measurement_id, name, value_cm FROM measurements
                WHERE order_id = ? ORDER BY measurement_id
                """, orderId, row -> new Measurement(row.getLong(1), orderId,
                row.getString(2), row.getBigDecimal(3)));
        var materials = read(connection, """
                SELECT order_material_id, material_id, quantity, unit_price_kopecks
                FROM order_materials WHERE order_id = ? ORDER BY order_material_id
                """, orderId, row -> new OrderMaterial(row.getLong(1), orderId,
                row.getLong(2), row.getBigDecimal(3), row.getLong(4)));
        var operations = read(connection, """
                SELECT order_operation_id, operation_id, quantity, unit_price_kopecks
                FROM order_operations WHERE order_id = ? ORDER BY order_operation_id
                """, orderId, row -> new OrderOperation(row.getLong(1), orderId,
                row.getLong(2), row.getBigDecimal(3), row.getLong(4)));
        var order = new Order(orderId, header.customerId(), header.modelId(), header.dueDate(),
                header.status(), header.requirements(), measurements, materials, operations);

        var customers = read(connection, """
                SELECT full_name, phone FROM customers WHERE customer_id = ?
                """, order.customerId(), row -> new Customer(order.customerId(),
                row.getString(1), row.getString(2)));
        var models = read(connection, """
                SELECT name, description FROM garment_models WHERE model_id = ?
                """, order.modelId(), row -> new GarmentModel(order.modelId(),
                row.getString(1), row.getString(2)));
        var stock = read(connection, """
                SELECT material_id, name, unit, unit_price_kopecks, stock_quantity
                FROM materials WHERE material_id IN
                    (SELECT material_id FROM order_materials WHERE order_id = ?)
                """, orderId, row -> new Material(row.getLong(1), row.getString(2), row.getString(3),
                row.getLong(4), row.getBigDecimal(5)));
        var savedTasks = read(connection, """
                SELECT task_id, issued_at, due_date, specification
                FROM production_tasks WHERE order_id = ?
                """, orderId, row -> new ProductionTask(row.getLong(1), orderId,
                row.getObject(2, LocalDate.class), row.getObject(3, LocalDate.class),
                row.getString(4)));
        var data = new OrderData(customers, models, List.of(order), stock, List.of(), savedTasks);
        var existing = savedTasks.isEmpty() ? null : savedTasks.getFirst();
        var result = service.evaluate(order, data, 0, existing);
        if (!result.accepted() || existing != null) return result;
        return new OrderResult(result.checks(), result.cost(), insert(connection, result.task()), "");
    }

    private ProductionTask insert(Connection connection, ProductionTask draft) throws SQLException {
        try (var statement = connection.prepareStatement("""
                INSERT INTO production_tasks (order_id, issued_at, due_date, specification)
                VALUES (?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, draft.orderId());
            statement.setObject(2, draft.issuedAt());
            statement.setObject(3, draft.dueDate());
            statement.setString(4, draft.specification());
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("СУБД не вернула номер задания");
                return new ProductionTask(keys.getLong(1), draft.orderId(), draft.issuedAt(),
                        draft.dueDate(), draft.specification());
            }
        }
    }

    @FunctionalInterface
    private interface RowReader<T> {
        T read(ResultSet row) throws SQLException;
    }

    private static <T> List<T> read(Connection connection, String sql, long id, RowReader<T> reader)
            throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (var rows = statement.executeQuery()) {
                var result = new ArrayList<T>();
                while (rows.next()) result.add(reader.read(rows));
                return result;
            }
        }
    }
}
