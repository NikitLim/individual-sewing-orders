-- H2 2.3.232. Execute on an empty database.
CREATE TABLE customers (
    customer_id BIGINT PRIMARY KEY CHECK (customer_id > 0),
    full_name VARCHAR(200) NOT NULL,
    phone VARCHAR(60) NOT NULL
);

CREATE TABLE garment_models (
    model_id BIGINT PRIMARY KEY CHECK (model_id > 0),
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000) NOT NULL
);

CREATE TABLE orders (
    order_id BIGINT PRIMARY KEY CHECK (order_id > 0),
    customer_id BIGINT NOT NULL REFERENCES customers(customer_id) ON DELETE RESTRICT,
    model_id BIGINT NOT NULL REFERENCES garment_models(model_id) ON DELETE RESTRICT,
    due_date DATE,
    status VARCHAR(30) NOT NULL,
    requirements VARCHAR(2000) NOT NULL,
    CHECK (status IN ('черновик', 'согласован', 'отклонён'))
);

CREATE TABLE measurements (
    measurement_id BIGINT PRIMARY KEY CHECK (measurement_id > 0),
    order_id BIGINT NOT NULL REFERENCES orders(order_id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    value_cm DECIMAL(12,3) NOT NULL CHECK (value_cm > 0),
    UNIQUE (order_id, name)
);

CREATE TABLE materials (
    material_id BIGINT PRIMARY KEY CHECK (material_id > 0),
    name VARCHAR(200) NOT NULL,
    unit VARCHAR(20) NOT NULL,
    unit_price_kopecks BIGINT NOT NULL CHECK (unit_price_kopecks >= 0),
    stock_quantity DECIMAL(12,3) NOT NULL CHECK (stock_quantity >= 0)
);

CREATE TABLE order_materials (
    order_material_id BIGINT PRIMARY KEY CHECK (order_material_id > 0),
    order_id BIGINT NOT NULL REFERENCES orders(order_id) ON DELETE CASCADE,
    material_id BIGINT NOT NULL REFERENCES materials(material_id) ON DELETE RESTRICT,
    quantity DECIMAL(12,3) NOT NULL CHECK (quantity > 0),
    unit_price_kopecks BIGINT NOT NULL CHECK (unit_price_kopecks >= 0)
);

CREATE TABLE operations (
    operation_id BIGINT PRIMARY KEY CHECK (operation_id > 0),
    name VARCHAR(200) NOT NULL,
    base_price_kopecks BIGINT NOT NULL CHECK (base_price_kopecks >= 0)
);

CREATE TABLE order_operations (
    order_operation_id BIGINT PRIMARY KEY CHECK (order_operation_id > 0),
    order_id BIGINT NOT NULL REFERENCES orders(order_id) ON DELETE CASCADE,
    operation_id BIGINT NOT NULL REFERENCES operations(operation_id) ON DELETE RESTRICT,
    quantity DECIMAL(12,3) NOT NULL CHECK (quantity > 0),
    unit_price_kopecks BIGINT NOT NULL CHECK (unit_price_kopecks >= 0)
);

CREATE TABLE production_tasks (
    task_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY CHECK (task_id > 0),
    order_id BIGINT NOT NULL REFERENCES orders(order_id) ON DELETE RESTRICT,
    issued_at DATE NOT NULL,
    due_date DATE NOT NULL,
    specification VARCHAR(3000) NOT NULL,
    UNIQUE (order_id),
    CHECK (due_date >= issued_at)
);

