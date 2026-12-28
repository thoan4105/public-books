#!/usr/bin/env bash
# Bài 01-03: thu hồi chỗ trống bằng REPACK (CONCURRENTLY) và VACUUM FULL trong khi vẫn có ghi (PostgreSQL 19)
set -euo pipefail
cd "$(dirname "$0")"
q() { bash psql.sh -qAt "$@" 2>&1 | grep -v NOTICE || true; }
kt() { q -c "SELECT pg_size_pretty(pg_total_relation_size('p'))"; }
docker exec hoanhoc-db-primary bash -c "echo '\\set i random(1,1000000)
UPDATE p SET n = n + 1 WHERE id = :i * 4;' > /tmp/p.sql"
for lenh in "REPACK (CONCURRENTLY) p" "VACUUM (FULL) p"; do
  q -c "DROP TABLE IF EXISTS p; CREATE TABLE p (id int PRIMARY KEY, n int, pad text) WITH (autovacuum_enabled=off); INSERT INTO p SELECT g, 0, repeat('x',200) FROM generate_series(1,4000000) g;" -c "DELETE FROM p WHERE id % 4 <> 0" -c "VACUUM ANALYZE p" -c "CHECKPOINT"
  echo "=== $lenh"; echo "trước: $(kt)"
  # -l ghi độ trễ từng transaction (cột 3, micro giây)
  docker exec -e PGPASSWORD=lab hoanhoc-db-primary bash -c "cd /tmp && rm -f pl.* && pgbench -n -h 127.0.0.1 -U postgres -c4 -T10 -l --log-prefix=pl -f /tmp/p.sql postgres >/dev/null 2>&1; cat pl.* | awk '{n++; if (\$3>m) m=\$3; if (\$3>100000) c++} END {printf \"ghi: %d transaction, chậm nhất %d ms, %d cái trên 100 ms\\n\", n, m/1000, c}'" &
  sleep 2; t0=$(date +%s%N); q -c "$lenh"; echo "lệnh chạy $(( ($(date +%s%N)-t0)/1000000 )) ms"; wait
  echo "sau: $(kt)"
done
q -c "DROP TABLE p"
