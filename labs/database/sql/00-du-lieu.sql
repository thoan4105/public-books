-- Dữ liệu mẫu: 3 triệu đơn hàng, id và created_at tăng cùng nhau
\timing on
SET synchronous_commit = off;
CREATE EXTENSION IF NOT EXISTS pageinspect;
CREATE EXTENSION IF NOT EXISTS pgstattuple;
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;

DROP TABLE IF EXISTS orders CASCADE;
SELECT setseed(0.42);
CREATE TABLE orders AS
SELECT g::bigint                                       AS id,
       (1 + floor(random() * 50000))::int              AS customer_id,
       CASE WHEN random() < 0.001 THEN 'PENDING'
            WHEN random() < 0.05  THEN 'CANCELLED'
            WHEN random() < 0.2   THEN 'PAID'
            ELSE 'SHIPPED' END                         AS status,
       timestamptz '2026-01-01' + g * interval '10 second' AS created_at,
       (random() * 1000)::numeric(10,2)                AS amount,
       repeat('x', 60)                                 AS note
FROM   generate_series(1, 3000000) g;
ALTER TABLE orders ADD PRIMARY KEY (id);
VACUUM ANALYZE orders;
SELECT pg_size_pretty(pg_relation_size('orders')) AS bang,
       pg_size_pretty(pg_relation_size('orders_pkey')) AS khoa_chinh;
SELECT status, count(*) FROM orders GROUP BY 1 ORDER BY 2;
