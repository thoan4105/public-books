-- Bài 02-01, 02-02. Tắt parallel để plan dễ đọc.
SET max_parallel_workers_per_gather = 0;
\pset pager off
\echo '=== 1. Cây B-tree cao bao nhiêu'
SELECT level, fastroot, allequalimage FROM bt_metap('orders_pkey');
SELECT btpo_level, live_items, avg_item_size, free_size FROM bt_page_stats('orders_pkey', 1);
SELECT tree_level, internal_pages, leaf_pages, avg_leaf_density FROM pgstatindex('orders_pkey');

\echo '=== 2. 20 đơn mới nhất của một khách: hai cách đánh index'
CREATE INDEX i_cust ON orders (customer_id);
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT * FROM orders WHERE customer_id = 777 ORDER BY created_at DESC LIMIT 20;
CREATE INDEX i_cust_created ON orders (customer_id, created_at);
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT * FROM orders WHERE customer_id = 777 ORDER BY created_at DESC LIMIT 20;
\echo '--- (customer_id, created_at) thay được (customer_id)'
DROP INDEX i_cust;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT count(*) FROM orders WHERE customer_id = 777;

\echo '=== 3. Thứ tự cột: cột = trước, cột khoảng sau'
CREATE INDEX i_created_cust ON orders (created_at, customer_id);
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT id FROM orders WHERE customer_id = 777 AND created_at >= '2026-06-01' AND created_at < '2026-10-01';
BEGIN; DROP INDEX i_cust_created;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT id FROM orders WHERE customer_id = 777 AND created_at >= '2026-06-01' AND created_at < '2026-10-01';
ROLLBACK;
DROP INDEX i_created_cust;

\echo '=== 4. Skip scan (PostgreSQL 18+): bỏ cột đầu, ít giá trị và nhiều giá trị'
CREATE INDEX i_status_created ON orders (status, created_at);
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT id FROM orders WHERE created_at >= '2026-06-01' AND created_at < '2026-06-01 01:00';
DROP INDEX i_status_created;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT id FROM orders WHERE created_at >= '2026-06-01' AND created_at < '2026-06-01 01:00';

\echo '=== 5. Index-only scan phụ thuộc visibility map'
CREATE INDEX i_cust_inc ON orders (customer_id) INCLUDE (amount);
VACUUM orders;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT sum(amount) FROM orders WHERE customer_id BETWEEN 1000 AND 1100;
UPDATE orders SET note = 'y' WHERE id % 50 = 0;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT sum(amount) FROM orders WHERE customer_id BETWEEN 1000 AND 1100;
VACUUM orders;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF)
SELECT sum(amount) FROM orders WHERE customer_id BETWEEN 1000 AND 1100;
DROP INDEX i_cust_inc;

\echo '=== 6. Partial index và deduplication: kích thước'
CREATE INDEX i_status ON orders (status);
CREATE INDEX i_status_nodedup ON orders (status) WITH (deduplicate_items = off);
CREATE INDEX i_pending ON orders (created_at) WHERE status = 'PENDING';
CREATE INDEX i_created ON orders (created_at);
CREATE INDEX i_created_brin ON orders USING brin (created_at);
SELECT indexrelname, pg_size_pretty(pg_relation_size(indexrelid)) FROM pg_stat_user_indexes
WHERE relname = 'orders' ORDER BY pg_relation_size(indexrelid);

DROP INDEX i_status, i_status_nodedup, i_pending, i_created, i_created_brin, i_cust_created;
