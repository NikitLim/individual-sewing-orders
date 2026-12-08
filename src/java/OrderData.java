import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

record OrderData(List<Customer> customers, List<GarmentModel> models, List<Order> orders,
                 List<Material> materials, List<Operation> operations,
                 List<ProductionTask> tasks) {
    static OrderData load(Path folder) throws IOException {
        var customers = load(folder, "customers", "customer_id\tfull_name\tphone",
                c -> new Customer(id(c, 0), c[1], c[2]));
        var models = load(folder, "garment_models", "model_id\tname\tdescription",
                c -> new GarmentModel(id(c, 0), c[1], c[2]));
        var measurements = load(folder, "measurements", "measurement_id\torder_id\tname\tvalue_cm",
                c -> new Measurement(id(c, 0), id(c, 1), c[2], new BigDecimal(c[3])));
        var materials = load(folder, "materials", "material_id\tname\tunit\tunit_price_kopecks\tstock_quantity",
                c -> new Material(id(c, 0), c[1], c[2], id(c, 3), new BigDecimal(c[4])));
        var orderMaterials = load(folder, "order_materials", "order_material_id\torder_id\tmaterial_id\tquantity\tunit_price_kopecks",
                c -> new OrderMaterial(id(c, 0), id(c, 1), id(c, 2), new BigDecimal(c[3]), id(c, 4)));
        var operations = load(folder, "operations", "operation_id\tname\tbase_price_kopecks",
                c -> new Operation(id(c, 0), c[1], id(c, 2)));
        var orderOperations = load(folder, "order_operations", "order_operation_id\torder_id\toperation_id\tquantity\tunit_price_kopecks",
                c -> new OrderOperation(id(c, 0), id(c, 1), id(c, 2), new BigDecimal(c[3]), id(c, 4)));
        var tasks = load(folder, "production_tasks", "task_id\torder_id\tissued_at\tdue_date\tspecification",
                c -> new ProductionTask(id(c, 0), id(c, 1), LocalDate.parse(c[2]),
                        LocalDate.parse(c[3]), c[4]));
        var orders = load(folder, "orders", "order_id\tcustomer_id\tmodel_id\tdue_date\tstatus\trequirements", c -> {
            long orderId = id(c, 0);
            return new Order(orderId, id(c, 1), id(c, 2),
                    c[3].isBlank() ? null : LocalDate.parse(c[3]), c[4], c[5],
                    measurements.stream().filter(m -> m.orderId() == orderId).toList(),
                    orderMaterials.stream().filter(m -> m.orderId() == orderId).toList(),
                    orderOperations.stream().filter(o -> o.orderId() == orderId).toList());
        });
        return new OrderData(customers, models, orders, materials, operations, tasks);
    }

    private static <T> List<T> load(Path folder, String name, String header,
                                    Function<String[], T> decode) throws IOException {
        var rows = Files.readAllLines(folder.resolve(name + ".tsv"));
        if (rows.isEmpty() || !header.equals(rows.get(0))) {
            throw new IllegalArgumentException(name + ".tsv: ожидаемый заголовок: " + header);
        }
        int width = header.split("\t", -1).length;
        var result = new java.util.ArrayList<T>();
        for (int index = 1; index < rows.size(); index++) {
            var cells = rows.get(index).split("\t", -1);
            try {
                if (cells.length != width) {
                    throw new IllegalArgumentException("ожидалось столбцов: " + width);
                }
                result.add(decode.apply(cells));
            } catch (IllegalArgumentException | java.time.DateTimeException error) {
                throw new IllegalArgumentException(name + ".tsv, строка " + (index + 1)
                        + ": неверный формат данных", error);
            }
        }
        return List.copyOf(result);
    }

    private static long id(String[] cells, int index) {
        return Long.parseLong(cells[index]);
    }
}
