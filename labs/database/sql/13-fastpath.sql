-- Bài 02-02: mỗi index của bảng là một khóa mà planner phải lấy
\pset pager off
SELECT split_part(version(), ' ', 2) AS ban, current_setting('max_locks_per_transaction') AS max_locks_per_transaction;
CREATE TABLE nhieu_index AS SELECT g AS id, g % 100 AS a FROM generate_series(1,1000) g;
SELECT format('CREATE INDEX ON nhieu_index ((a + %s))', g) FROM generate_series(1,30) g \gexec
BEGIN;
SELECT count(*) FROM nhieu_index WHERE a = 5;
SELECT fastpath, count(*) FROM pg_locks WHERE pid = pg_backend_pid() AND locktype = 'relation'
  AND (relation = 'nhieu_index'::regclass OR relation IN (SELECT indexrelid FROM pg_index WHERE indrelid = 'nhieu_index'::regclass))
GROUP BY 1 ORDER BY 1;
COMMIT;
\echo '--- prepared statement, plan generic đã cache'
SET plan_cache_mode = force_generic_plan;
PREPARE dem(int) AS SELECT count(*) FROM nhieu_index WHERE a = $1;
EXECUTE dem(5);
BEGIN;
EXECUTE dem(5);
SELECT count(*) AS so_khoa FROM pg_locks l WHERE pid = pg_backend_pid() AND locktype = 'relation'
  AND (relation = 'nhieu_index'::regclass OR relation IN (SELECT indexrelid FROM pg_index WHERE indrelid = 'nhieu_index'::regclass));
COMMIT;
DROP TABLE nhieu_index;
