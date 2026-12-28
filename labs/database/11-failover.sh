#!/usr/bin/env bash
# Bài 05-02: failover khi standby bất đồng bộ chưa nhận đủ WAL. Cuối bài dựng lại standby từ đầu.
set -euo pipefail
cd "$(dirname "$0")"
q() { bash psql.sh -qAt "$@"; }
s() { NODE=standby bash psql.sh -qAt "$@"; }
net=$(docker inspect -f '{{range $k,$v := .NetworkSettings.Networks}}{{$k}}{{end}}' hoanhoc-db-primary)
q -c "DROP TABLE IF EXISTS f; CREATE TABLE f (id int PRIMARY KEY, noi_ghi text);" -c "INSERT INTO f SELECT g, 'truoc su co' FROM generate_series(1,100) g"
sleep 1
echo "=== 1. Đứt mạng giữa hai node; primary cũ vẫn nhận ghi"
docker network disconnect "$net" hoanhoc-db-standby
q -c "INSERT INTO f SELECT g, 'primary cu' FROM generate_series(101,140) g"
echo "=== 2. Promote standby rồi ghi vào đó"
s -c "SELECT pg_promote()" >/dev/null
s -c "INSERT INTO f SELECT g, 'primary moi' FROM generate_series(101,125) g"
echo "=== 3. Hai bên đều nhận ghi (split brain)"
echo "primary cũ:"; q -F ' | ' -c "SELECT noi_ghi, count(*) FROM f GROUP BY 1 ORDER BY 1" | sed 's/^/  /'
echo "primary mới:"; s -F ' | ' -c "SELECT noi_ghi, count(*) FROM f GROUP BY 1 ORDER BY 1" | sed 's/^/  /'
echo "timeline: cũ $(q -c "SELECT timeline_id FROM pg_control_checkpoint()"), mới $(s -c "CHECKPOINT" -c "SELECT timeline_id FROM pg_control_checkpoint()")"
echo "id trùng nhưng nội dung khác: 101-125; chỉ có ở primary cũ: 126-140"
echo "=== Dọn: bỏ node đã promote, dựng lại standby"
docker rm -f hoanhoc-db-standby >/dev/null
for i in $(seq 1 60); do q -c "SELECT pg_drop_replication_slot('standby1')" >/dev/null 2>&1 && break; sleep 1; done
docker compose up -d --wait standby 2>/dev/null
q -c "DROP TABLE f" -c "SELECT client_addr IS NOT NULL, state FROM pg_stat_replication"
