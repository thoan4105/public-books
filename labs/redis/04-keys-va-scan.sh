#!/usr/bin/env bash
# Tìm và xóa theo mẫu trên 2 triệu key: KEYS chặn server bao lâu, SCAN thì sao?
cd "$(dirname "$0")" || exit 1
docker compose up -d --force-recreate a >/dev/null 2>&1; sleep 1
./r.sh a DEBUG POPULATE 2000000 tmp 10 >/dev/null
./r.sh a CONFIG SET slowlog-log-slower-than 0 >/dev/null
max() { ./r.sh a INFO commandstats | tr -d '\r' | sed -n "s/^cmdstat_$1:calls=\([0-9]*\),usec=\([0-9]*\).*/\1 \2/p"; }
./r.sh a CONFIG RESETSTAT >/dev/null
docker compose exec -T a sh -c "redis-cli KEYS 'tmp:*' > /dev/null"
set -- $(max keys);  echo "KEYS : $1 lệnh, chặn server $(($2/1000)) ms trong MỘT lần"
./r.sh a CONFIG RESETSTAT >/dev/null
docker compose exec -T a sh -c "redis-cli --scan --pattern 'tmp:*' --count 1000 > /tmp/k"
set -- $(max scan);  echo "SCAN : $1 lệnh, trung bình $(($2/$1)) µs mỗi lệnh, tổng $(($2/1000)) ms chia nhỏ"
./r.sh a CONFIG RESETSTAT >/dev/null
docker compose exec -T a sh -c "xargs -n 500 redis-cli UNLINK < /tmp/k > /dev/null; rm /tmp/k"
set -- $(max unlink); echo "UNLINK theo lô 500: $1 lệnh, trung bình $(($2/$1)) µs mỗi lệnh. Còn lại $(./r.sh a DBSIZE) key"
