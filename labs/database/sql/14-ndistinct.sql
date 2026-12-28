-- Bài 03-01: các dòng cùng giá trị nằm cạnh nhau làm n_distinct bị đoán thấp (nguyên nhân gốc của case GoCardless; ở cỡ này plan chưa lật)
\pset pager off
SET max_parallel_workers_per_gather = 0;
DROP TABLE IF EXISTS chuyen_trang_thai;
-- cứ 100 dòng thì 20 dòng liền nhau thuộc cùng một payout, 80 dòng còn lại NULL
CREATE TABLE chuyen_trang_thai AS
SELECT g AS id, CASE WHEN g % 100 < 20 THEN g / 100 END AS payout_id, repeat('x', 60) AS note
FROM generate_series(1, 10000000) g;
ALTER TABLE chuyen_trang_thai ADD PRIMARY KEY (id);
CREATE INDEX ct_payout ON chuyen_trang_thai (payout_id);
VACUUM chuyen_trang_thai;
CREATE TEMP VIEW xem AS SELECT n_distinct, null_frac FROM pg_stats WHERE tablename = 'chuyen_trang_thai' AND attname = 'payout_id';
\echo '--- thật: 100001 payout, mỗi payout 20 dòng. statistics target 100 (mặc định)'
ANALYZE chuyen_trang_thai; TABLE xem;
EXPLAIN (ANALYZE, TIMING OFF) SELECT * FROM chuyen_trang_thai WHERE payout_id = 99990 ORDER BY id LIMIT 1;
\echo '--- target 1000'
ALTER TABLE chuyen_trang_thai ALTER payout_id SET STATISTICS 1000; ANALYZE chuyen_trang_thai; TABLE xem;
\echo '--- đặt tay n_distinct'
ALTER TABLE chuyen_trang_thai ALTER payout_id SET STATISTICS 100;
ALTER TABLE chuyen_trang_thai ALTER payout_id SET (n_distinct = 100000); ANALYZE chuyen_trang_thai; TABLE xem;
EXPLAIN (ANALYZE, TIMING OFF) SELECT * FROM chuyen_trang_thai WHERE payout_id = 99990 ORDER BY id LIMIT 1;
DROP TABLE chuyen_trang_thai CASCADE;
