-- Bài 02-02: BRIN khi thứ tự vật lý khớp, và sau khi UPDATE làm dòng dời chỗ
\pset pager off
SET max_parallel_workers_per_gather = 0;
DROP TABLE IF EXISTS b;
CREATE TABLE b AS SELECT id, customer_id, timestamptz '2026-01-01' + id * interval '10 second' AS created_at, 'x' AS note
FROM orders ORDER BY id;
CREATE INDEX b_brin ON b USING brin (created_at);
CREATE INDEX b_cust ON b USING brin (customer_id);
VACUUM ANALYZE b;
SELECT relpages FROM pg_class WHERE relname = 'b';
SET enable_seqscan = off;
\echo '--- mới nạp, đúng thứ tự'
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, COSTS OFF)
SELECT count(*) FROM b WHERE created_at >= '2026-06-01' AND created_at < '2026-06-02';
\echo '--- cột ngẫu nhiên'
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, COSTS OFF) SELECT count(*) FROM b WHERE customer_id = 777;
UPDATE b SET note = 'y' WHERE id % 50 = 0;
VACUUM ANALYZE b;
\echo '--- sau khi UPDATE 2% số dòng rải đều'
SELECT attname, correlation FROM pg_stats WHERE tablename = 'b' AND attname = 'created_at';
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, COSTS OFF)
SELECT count(*) FROM b WHERE created_at >= '2026-06-01' AND created_at < '2026-06-02';
DROP TABLE b;
