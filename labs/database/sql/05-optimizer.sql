-- Bài 03-01, 03-02
\pset pager off
SET max_parallel_workers_per_gather = 0;
\echo '=== 1. Hai cột phụ thuộc nhau, trước và sau CREATE STATISTICS'
DROP TABLE IF EXISTS dia_chi;
SELECT setseed(0.1);
CREATE TABLE dia_chi AS
SELECT g AS id, q/20 AS tinh, q AS quan FROM (SELECT g, floor(random()*600)::int AS q FROM generate_series(1,600000) g) x;
VACUUM ANALYZE dia_chi;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, BUFFERS OFF) SELECT * FROM dia_chi WHERE tinh = 5 AND quan = 105;
\echo '--- hai điều kiện loại trừ nhau: ước lượng dư chứ không thiếu'
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, BUFFERS OFF) SELECT * FROM dia_chi WHERE tinh = 6 AND quan = 105;
CREATE STATISTICS dc_dep (dependencies) ON tinh, quan FROM dia_chi; ANALYZE dia_chi;
\echo '--- sau CREATE STATISTICS (dependencies)'
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, BUFFERS OFF) SELECT * FROM dia_chi WHERE tinh = 5 AND quan = 105;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, BUFFERS OFF) SELECT * FROM dia_chi WHERE tinh = 6 AND quan = 105;
\echo '--- thêm mcv, statistics target 1000'
DROP STATISTICS dc_dep; CREATE STATISTICS dc_mcv (mcv) ON tinh, quan FROM dia_chi;
ALTER STATISTICS dc_mcv SET STATISTICS 1000; ANALYZE dia_chi;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, BUFFERS OFF) SELECT * FROM dia_chi WHERE tinh = 5 AND quan = 105;
EXPLAIN (ANALYZE, TIMING OFF, SUMMARY OFF, BUFFERS OFF) SELECT * FROM dia_chi WHERE tinh = 6 AND quan = 105;
DROP TABLE dia_chi;

\echo '=== 2. Bẫy LIMIT: dữ liệu cần tìm nằm ở cuối thứ tự quét'
DROP TABLE IF EXISTS viec;
CREATE TABLE viec AS SELECT g AS id, CASE WHEN g > 1990000 THEN 'LOI' ELSE 'XONG' END AS trang_thai, repeat('x',80) AS note
FROM generate_series(1,2000000) g;
ALTER TABLE viec ADD PRIMARY KEY (id); CREATE INDEX viec_tt ON viec (trang_thai); VACUUM ANALYZE viec;
EXPLAIN (ANALYZE, TIMING OFF) SELECT * FROM viec WHERE trang_thai = 'LOI' ORDER BY id LIMIT 10;
EXPLAIN (ANALYZE, TIMING OFF) SELECT * FROM viec WHERE trang_thai = 'LOI' ORDER BY id;
\echo '--- index đúng cho câu này'
CREATE INDEX viec_tt_id ON viec (trang_thai, id);
EXPLAIN (ANALYZE, TIMING OFF) SELECT * FROM viec WHERE trang_thai = 'LOI' ORDER BY id LIMIT 10;
DROP INDEX viec_tt_id;

\echo '=== 3. Generic plan với cột lệch'
PREPARE q(text) AS SELECT count(note) FROM viec WHERE trang_thai = $1;
SET plan_cache_mode = force_custom_plan;
EXPLAIN (ANALYZE, TIMING OFF, BUFFERS OFF) EXECUTE q('LOI');
SET plan_cache_mode = force_generic_plan;
EXPLAIN (ANALYZE, TIMING OFF, BUFFERS OFF) EXECUTE q('LOI');
RESET plan_cache_mode;
DEALLOCATE q; PREPARE q(text) AS SELECT count(note) FROM viec WHERE trang_thai = $1;
\o /dev/null
EXECUTE q('LOI'); EXECUTE q('LOI'); EXECUTE q('LOI'); EXECUTE q('LOI'); EXECUTE q('LOI'); EXECUTE q('LOI'); EXECUTE q('LOI');
\o
SELECT name, generic_plans, custom_plans FROM pg_prepared_statements;

\echo '=== 4. pg_plan_advice (PostgreSQL 19)'
LOAD 'pg_plan_advice';
EXPLAIN (COSTS OFF, PLAN_ADVICE) SELECT * FROM viec WHERE trang_thai = 'LOI' ORDER BY id LIMIT 10;
SET pg_plan_advice.advice = 'INDEX_SCAN(viec viec_tt)';
EXPLAIN (ANALYZE, TIMING OFF, COSTS OFF) SELECT * FROM viec WHERE trang_thai = 'LOI' ORDER BY id LIMIT 10;
RESET pg_plan_advice.advice;
DROP TABLE viec;

\echo '=== 5. work_mem và số batch của Hash Join; thống kê cũ'
CREATE TEMP TABLE khach AS SELECT g AS id, 'khach ' || g AS ten FROM generate_series(1,50000) g; ANALYZE khach;
SET enable_mergejoin = off; SET enable_nestloop = off;
SET work_mem = '1MB';
EXPLAIN (ANALYZE, TIMING OFF, COSTS OFF) SELECT count(k.ten) FROM orders o JOIN khach k ON k.id = o.customer_id;
SET work_mem = '16MB';
EXPLAIN (ANALYZE, TIMING OFF, COSTS OFF) SELECT count(k.ten) FROM orders o JOIN khach k ON k.id = o.customer_id;
