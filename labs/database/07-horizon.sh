#!/usr/bin/env bash
# Bài 01-04: transaction nào chặn VACUUM dọn dòng chết
set -euo pipefail
cd "$(dirname "$0")"
q() { bash psql.sh -qAt "$@"; }
q -c "DROP TABLE IF EXISTS v; CREATE TABLE v (id int, n int) WITH (autovacuum_enabled=off); DROP TABLE IF EXISTS khac; CREATE TABLE khac (id int);"

thu() {   # $1 tên kịch bản, $2 lệnh BEGIN, $3 lệnh trong transaction
  echo "=== $1"
  q -c "TRUNCATE v; INSERT INTO v SELECT g, 0 FROM generate_series(1,100000) g; "
  { echo "SET application_name='giu';"; echo "$2"; echo "$3"; sleep 4; echo "ROLLBACK;"; } | q >/dev/null &
  sleep 1.5
  q -F ' | ' -c "SELECT 'state=' || state, 'backend_xid=' || coalesce(backend_xid::text,'-'), 'backend_xmin=' || coalesce(backend_xmin::text,'-') FROM pg_stat_activity WHERE application_name='giu'"
  q -c "UPDATE v SET n = 1;"
  q -c "VACUUM (VERBOSE) v;" 2>&1 | grep -E 'tuples:|removable cutoff'
  wait
}
thu "READ COMMITTED, chỉ mới SELECT"  "BEGIN;" "SELECT count(*) FROM khac;"
thu "READ COMMITTED, đã INSERT"       "BEGIN;" "INSERT INTO khac VALUES (1);"
thu "REPEATABLE READ, chỉ mới SELECT" "BEGIN ISOLATION LEVEL REPEATABLE READ;" "SELECT count(*) FROM khac;"
q -c "DROP TABLE v, khac;"
