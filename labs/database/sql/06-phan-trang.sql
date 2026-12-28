-- Bài 06-02: OFFSET và keyset
\pset pager off
SET max_parallel_workers_per_gather = 0;
CREATE INDEX IF NOT EXISTS i_created_id ON orders (created_at, id);
VACUUM orders;
EXPLAIN (ANALYZE, TIMING OFF) SELECT * FROM orders ORDER BY created_at, id LIMIT 20 OFFSET 1000000;
SELECT created_at AS c, id AS i FROM orders ORDER BY created_at, id LIMIT 1 OFFSET 999999 \gset
EXPLAIN (ANALYZE, TIMING OFF) SELECT * FROM orders WHERE (created_at, id) > (:'c', :i) ORDER BY created_at, id LIMIT 20;
\echo '--- viết tách bằng OR: không còn là điều kiện index gọn'
EXPLAIN (ANALYZE, TIMING OFF) SELECT * FROM orders WHERE created_at > :'c' OR (created_at = :'c' AND id > :i) ORDER BY created_at, id LIMIT 20;
DROP INDEX i_created_id;
\echo '=== Bản ghi mới nhất của mỗi nhóm'
DROP INDEX IF EXISTS i_cust_created;
CREATE INDEX i_cust_created ON orders (customer_id, created_at DESC); VACUUM ANALYZE orders;
CREATE TEMP TABLE khach AS SELECT g AS id FROM generate_series(1,50000) g; ANALYZE khach;
EXPLAIN (ANALYZE, TIMING OFF) SELECT DISTINCT ON (customer_id) customer_id, id, amount FROM orders ORDER BY customer_id, created_at DESC;
EXPLAIN (ANALYZE, TIMING OFF) SELECT k.id, o.id, o.amount FROM khach k CROSS JOIN LATERAL
  (SELECT id, amount FROM orders WHERE customer_id = k.id ORDER BY created_at DESC LIMIT 1) o;
DROP INDEX i_cust_created;
