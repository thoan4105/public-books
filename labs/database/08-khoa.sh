#!/usr/bin/env bash
# Bài 01-05: hàng đợi khóa của DDL, lock_timeout, multixact từ khóa ngoại, CREATE INDEX CONCURRENTLY hỏng
set -euo pipefail
cd "$(dirname "$0")"
q() { bash psql.sh -qAt "$@"; }
q -c "DROP TABLE IF EXISTS con, cha; CREATE TABLE cha (id int PRIMARY KEY, ten text); INSERT INTO cha SELECT g, 'x' FROM generate_series(1,1000) g;"

hang_doi() {   # $1 lock_timeout của ALTER
  { echo "BEGIN;"; echo "SELECT count(*) FROM cha;"; sleep 5; echo "COMMIT;"; } | q >/dev/null &
  sleep 1
  q -c "SET lock_timeout='$1'; ALTER TABLE cha ADD COLUMN IF NOT EXISTS moi int;" 2>&1 | sed 's/^/  ALTER: /' &
  sleep 0.3
  t0=$(date +%s%N)
  q -c "SELECT ten FROM cha WHERE id = 1" >/dev/null &
  local doc=$!
  sleep 0.4
  q -F ' | ' -c "SELECT pid, wait_event_type, left(query,60), pg_blocking_pids(pid) FROM pg_stat_activity WHERE datname='postgres' AND cardinality(pg_blocking_pids(pid)) > 0 ORDER BY query_start"
  wait $doc
  echo "  SELECT theo khóa chính mất $(( ($(date +%s%N)-t0)/1000000 )) ms (gồm thời gian mở docker exec và kết nối)"
  wait
}
echo "=== 1. ALTER TABLE không đặt lock_timeout"; hang_doi 0
echo "=== 2. ALTER TABLE với lock_timeout = 1s"; q -c "ALTER TABLE cha DROP COLUMN IF EXISTS moi"; hang_doi 1s

echo "=== 3. Nhiều transaction cùng INSERT dòng con trỏ tới một dòng cha"
q -c "CREATE TABLE con (id bigserial, cha_id int REFERENCES cha(id));"
q -F ' | ' -c "SELECT 'trước', * FROM pg_get_multixact_stats();"
for i in $(seq 1 8); do
  { echo "BEGIN;"; echo "INSERT INTO con(cha_id) VALUES (1);"; sleep 3; echo "COMMIT;"; } | q >/dev/null &
done
wait
q -F ' | ' -c "SELECT 'sau', * FROM pg_get_multixact_stats();"

echo "=== 4. CREATE UNIQUE INDEX CONCURRENTLY gặp dữ liệu trùng"
q -c "CREATE UNIQUE INDEX CONCURRENTLY cha_ten ON cha(ten);" 2>&1 | head -1 || true
q -F ' | ' -c "SELECT indexrelid::regclass, indisvalid, indisready FROM pg_index WHERE NOT indisvalid"
q -c "DROP TABLE con, cha;"
