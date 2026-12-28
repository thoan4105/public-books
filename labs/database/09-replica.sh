#!/usr/bin/env bash
# Bài 05-01: đọc lại bản ghi vừa ghi, hủy truy vấn trên standby, synchronous_commit, slot giữ WAL
set -euo pipefail
cd "$(dirname "$0")"
q() { bash psql.sh -qAt "$@"; }
s() { NODE=standby bash psql.sh -qAt "$@"; }
ms() { echo $(( ($(date +%s%N)-$1)/1000000 )); }
don_dep() {
  docker start hoanhoc-db-standby >/dev/null 2>&1 || true
  q -c "ALTER SYSTEM RESET synchronous_standby_names" -c "SELECT pg_reload_conf()" >/dev/null 2>&1 || true
}
trap don_dep EXIT
q -c "DROP TABLE IF EXISTS r; CREATE TABLE r (id int PRIMARY KEY, n int); INSERT INTO r SELECT g, 0 FROM generate_series(1,1000) g;"
sleep 1

echo "=== 1. Standby áp WAL chậm (giả lập bằng pg_wal_replay_pause)"
s -c "SELECT pg_wal_replay_pause()" >/dev/null
lsn=$(q -c "INSERT INTO r VALUES (5001, 1)" -c "SELECT pg_current_wal_insert_lsn()")
echo "đọc ngay trên standby: $(s -c "SELECT count(*) FROM r WHERE id = 5001") dòng"
echo "WAIT FOR LSN, chờ tối đa 1s: $(s -c "WAIT FOR LSN '$lsn' WITH (MODE 'standby_replay', TIMEOUT '1s', NO_THROW)")"
s -c "SELECT pg_wal_replay_resume()" >/dev/null
echo "sau khi áp tiếp:             $(s -c "WAIT FOR LSN '$lsn' WITH (MODE 'standby_replay', TIMEOUT '5s', NO_THROW)"), đọc được $(s -c "SELECT count(*) FROM r WHERE id = 5001") dòng"

echo "=== 2. Truy vấn dài trên standby gặp VACUUM trên primary (max_standby_streaming_delay = 2s cho nhanh)"
s -c "ALTER SYSTEM SET max_standby_streaming_delay='2s'" -c "SELECT pg_reload_conf()" >/dev/null
{ s -c "BEGIN ISOLATION LEVEL REPEATABLE READ; SELECT count(*) FROM r; SELECT pg_sleep(8); COMMIT;" 2>&1 | sed 's/^/  standby: /' || true; } &
sleep 1; q -c "DELETE FROM r WHERE id <= 500;"; q -c "VACUUM r;"; wait
s -F ' | ' -c "SELECT 'confl_snapshot', confl_snapshot FROM pg_stat_database_conflicts WHERE datname='postgres'"
s -c "ALTER SYSTEM RESET max_standby_streaming_delay" -c "SELECT pg_reload_conf()" >/dev/null

echo "=== 3. Độ trễ COMMIT theo synchronous_commit (pgbench 1 client, 5 giây mỗi mức)"
q -c "ALTER SYSTEM SET synchronous_standby_names='*'" -c "SELECT pg_reload_conf()" >/dev/null; sleep 1
docker exec hoanhoc-db-primary bash -c "echo '\\set i random(501,1000)
UPDATE r SET n = n + 1 WHERE id = :i;' > /tmp/u.sql"
for m in off local remote_write on remote_apply; do
  r=$(docker exec -e PGPASSWORD=lab -e PGOPTIONS="-c synchronous_commit=$m" hoanhoc-db-primary bash -c "pgbench -n -h 127.0.0.1 -U postgres -c1 -T5 -f /tmp/u.sql postgres" 2>/dev/null | grep 'latency average')
  echo "$m: $r"
done

echo "=== 4. Standby đồng bộ duy nhất chết"
docker stop -t 5 hoanhoc-db-standby >/dev/null
q -c "SET statement_timeout='2s'" -c "INSERT INTO r VALUES (6001, 1)" 2>&1 | sed 's/^/  phiên ghi: /' &
sleep 5
echo "sau 5 giây, statement_timeout=2s: $(q -F ' | ' -c "SELECT state, wait_event, left(query,30) FROM pg_stat_activity WHERE wait_event='SyncRep'")"
q -c "SELECT pg_cancel_backend(pid) FROM pg_stat_activity WHERE wait_event='SyncRep'" >/dev/null; wait
echo "dòng 6001 trên primary: $(q -c "SELECT count(*) FROM r WHERE id = 6001")"
q -c "ALTER SYSTEM RESET synchronous_standby_names" -c "SELECT pg_reload_conf()" >/dev/null

echo "=== 5. Slot của standby đã chết giữ WAL"
slot() { q -F ' | ' -c "SELECT slot_name, active, pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(), restart_lsn)) AS giu_lai, wal_status, safe_wal_size FROM pg_replication_slots"; }
slot
q -c "CREATE TABLE rac AS SELECT g, repeat('x',100) FROM generate_series(1,3000000) g" -c "CHECKPOINT"; slot
docker start hoanhoc-db-standby >/dev/null
for i in $(seq 1 30); do [ "$(q -c "SELECT count(*) FROM pg_stat_replication WHERE state='streaming' AND replay_lsn >= pg_current_wal_lsn()")" = 1 ] && break; sleep 1; done
slot
q -c "DROP TABLE rac, r"
