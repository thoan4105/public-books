#!/usr/bin/env bash
# Master trả OK cho SET NX nhưng chưa kịp gửi sang replica. Replica lên thay: ai giữ khóa?
cd "$(dirname "$0")" || exit 1
docker compose up -d --force-recreate >/dev/null 2>&1
until [ "$(./r.sh b INFO replication | tr -d '\r' | sed -n 's/^master_link_status://p')" = up ]; do sleep 0.5; done
docker network disconnect public-books-redis-lab_default "$(docker compose ps -q b)"   # mạng đứt
# SET và WAIT phải đi chung một kết nối: WAIT chỉ tính lệnh ghi của chính kết nối đó
kq=$(printf 'SET lock:loan:42 tien-trinh-A NX PX 60000\nWAIT 1 500\n' | ./r.sh a | tr -d '\r')
echo "A xin khóa ở master      : $(echo "$kq" | sed -n 1p)"
echo "A chờ 1 replica xác nhận : $(echo "$kq" | sed -n 2p) replica"
docker compose kill -s KILL a >/dev/null 2>&1
./r.sh b REPLICAOF NO ONE >/dev/null                    # failover
echo "B xin khóa ở master mới  : $(./r.sh b SET lock:loan:42 tien-trinh-B NX PX 60000)"
echo "khóa đang thuộc về       : $(./r.sh b GET lock:loan:42)   (A vẫn tin là của mình)"
