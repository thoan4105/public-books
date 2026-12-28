#!/usr/bin/env bash
# Bài 04-02: khôi phục về thời điểm ngay trước khi lỡ DROP TABLE
set -euo pipefail
cd "$(dirname "$0")"
q() { bash psql.sh -qAt "$@"; }
c=hoanhoc-db-pitr
trap 'docker rm -f $c >/dev/null 2>&1 || true' EXIT
q -c "DROP TABLE IF EXISTS quan_trong; CREATE TABLE quan_trong AS SELECT g AS id FROM generate_series(1,1000) g"
net=$(docker inspect -f '{{range $k,$v := .NetworkSettings.Networks}}{{$k}}{{end}}' hoanhoc-db-primary)
docker run -d --name $c --network "$net" -u postgres -e PGPASSWORD=lab --entrypoint sleep postgres:19 600 >/dev/null
d() { MSYS_NO_PATHCONV=1 docker exec "$@"; }
d $c mkdir -p /tmp/wal
d -d $c pg_receivewal -h primary -U postgres -D /tmp/wal
sleep 1
t0=$(date +%s); d $c pg_basebackup -h primary -U postgres -D /tmp/data -X none --checkpoint=fast 2>/dev/null
echo "base backup: $(( $(date +%s)-t0 )) giây, $(d $c du -sh /tmp/data | cut -f1)"
d $c pg_verifybackup -n /tmp/data
q -c "INSERT INTO quan_trong SELECT g FROM generate_series(1001,1500) g"
sleep 1; moc=$(q -c "SELECT now()"); sleep 1
q -c "DROP TABLE quan_trong"; echo "mốc khôi phục: $moc; sau đó bảng bị DROP"
q -c "SELECT pg_switch_wal()" >/dev/null; sleep 2
t0=$(date +%s)
d $c bash -c "cat >> /tmp/data/postgresql.auto.conf <<X
restore_command = 'cp /tmp/wal/%f %p'
recovery_target_time = '$moc'
recovery_target_action = 'promote'
max_prepared_transactions = 5
X
touch /tmp/data/recovery.signal; pg_ctl -D /tmp/data -w -t 120 -l /tmp/log start >/dev/null"
for i in $(seq 1 60); do [ "$(d $c psql -h 127.0.0.1 -U postgres -qAtc 'SELECT pg_is_in_recovery()')" = f ] && break; sleep 1; done
d $c grep -E 'recovery stopping|last completed' /tmp/log | cut -c1-140
echo "khôi phục xong sau $(( $(date +%s)-t0 )) giây, số dòng: $(d $c psql -h 127.0.0.1 -U postgres -qAtc 'SELECT count(*) FROM quan_trong')"
