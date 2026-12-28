-- Bài 01-03, 02-01: khoá bigint, UUID v7, UUID v4, nạp 1 triệu dòng thành 20 lô
\pset pager off
SET synchronous_commit = off;
DROP TABLE IF EXISTS k_bigint, k_v7, k_v4;
CREATE TABLE k_bigint (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, body text);
CREATE TABLE k_v7     (id uuid DEFAULT uuidv7() PRIMARY KEY, body text);
CREATE TABLE k_v4     (id uuid DEFAULT uuidv4() PRIMARY KEY, body text);
CREATE TEMP TABLE kq (bang text, wal bigint, ms numeric);
CREATE PROCEDURE nap(t text) LANGUAGE plpgsql AS $$
DECLARE a pg_lsn; s timestamptz;
BEGIN
  CHECKPOINT; a := pg_current_wal_insert_lsn(); s := clock_timestamp();
  FOR i IN 1..20 LOOP
    EXECUTE format('INSERT INTO %I (body) SELECT repeat(''x'', 100) FROM generate_series(1, 50000)', t);
    COMMIT;
    IF i % 5 = 0 THEN CHECKPOINT; END IF;   -- giả lập checkpoint xen giữa lúc ghi
  END LOOP;
  INSERT INTO kq VALUES (t, pg_current_wal_insert_lsn() - a, extract(epoch FROM clock_timestamp()-s)*1000);
END $$;
CALL nap('k_bigint'); CALL nap('k_v7'); CALL nap('k_v4');
SELECT bang, pg_size_pretty(wal) AS wal, round(ms) AS ms,
       pg_size_pretty(pg_relation_size((bang||'_pkey')::regclass)) AS index_size,
       (pgstatindex(bang||'_pkey')).avg_leaf_density AS mat_do_la,
       (pgstatindex(bang||'_pkey')).leaf_pages AS trang_la
FROM kq;
DROP PROCEDURE nap;
DROP TABLE k_bigint, k_v7, k_v4;
