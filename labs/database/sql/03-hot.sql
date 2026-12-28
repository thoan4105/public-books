-- Bài 01-03: UPDATE cột không index, cột có index, và fillfactor
\pset pager off
DROP TABLE IF EXISTS h;
CREATE TABLE h (id int PRIMARY KEY, a int, b int, c int, d int, dem int, pad text);
CREATE INDEX ON h(a); CREATE INDEX ON h(b); CREATE INDEX ON h(c); CREATE INDEX ON h(d);
CREATE TEMP TABLE kq (kich_ban text, wal text, hot_pct numeric);
CREATE PROCEDURE thu(ten text, ff int, cot text) LANGUAGE plpgsql AS $$
DECLARE l pg_lsn; u bigint; hu bigint;
BEGIN
  TRUNCATE h; EXECUTE format('ALTER TABLE h SET (fillfactor=%s, autovacuum_enabled=off)', ff);
  INSERT INTO h SELECT g, g, g, g, g, 0, repeat('x',50) FROM generate_series(1,200000) g;
  COMMIT; CHECKPOINT;
  l := pg_current_wal_insert_lsn();
  EXECUTE format('UPDATE h SET %I = %I + 1 WHERE id %% 10 = 0', cot, cot);
  -- thống kê của chính transaction này, đọc được trước khi COMMIT
  SELECT n_tup_upd, n_tup_hot_upd INTO u, hu FROM pg_stat_xact_user_tables WHERE relname = 'h';
  INSERT INTO kq SELECT ten, pg_size_pretty(pg_current_wal_insert_lsn() - l), round(100.0 * hu / u, 1);
  COMMIT;
END $$;
CALL thu('cot khong index, fillfactor 100', 100, 'dem');
CALL thu('cot khong index, fillfactor 85', 85, 'dem');
CALL thu('cot co index, fillfactor 85', 85, 'a');
SELECT * FROM kq;
DROP PROCEDURE thu; DROP TABLE h;
