-- Schema di partenza per orders_db. Flyway governa lo schema, Hibernate lo
-- valida soltanto (ddl-auto=validate in application.yml): in un contesto
-- enterprise le migrazioni non sono mai delegate all'auto-DDL di Hibernate,
-- perché serve uno storico versionato e revisionabile di ogni cambio schema.

CREATE TABLE orders
(
    id           UUID PRIMARY KEY,
    customer_id  VARCHAR(100)   NOT NULL,
    status       VARCHAR(20)    NOT NULL,
    total_amount NUMERIC(12, 2) NOT NULL,
    created_at   TIMESTAMPTZ    NOT NULL,
    updated_at   TIMESTAMPTZ    NOT NULL
);

CREATE TABLE order_items
(
    id         UUID PRIMARY KEY,
    order_id   UUID           NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id VARCHAR(100)   NOT NULL,
    quantity   INTEGER        NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(12, 2) NOT NULL CHECK (unit_price > 0)
);

CREATE INDEX idx_orders_customer_id ON orders (customer_id);
CREATE INDEX idx_order_items_order_id ON order_items (order_id);
