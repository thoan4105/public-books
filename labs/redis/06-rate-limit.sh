#!/usr/bin/env bash
# Giới hạn 5 lượt: cửa sổ cố định để lọt gấp đôi ở mép; INCREX thay cho INCR + EXPIRE
cd "$(dirname "$0")" || exit 1
docker compose up -d --force-recreate a >/dev/null 2>&1; sleep 1
docker compose exec -T a bash <<'IN'
rc() { redis-cli "$@"; }
dem() {
  ok=0
  for i in 1 2 3 4 5 6 7; do
    r=$(rc INCREX "rl:$(( $(date +%s) / 10 ))" UBOUND 5 EX 10 ENX | tail -1)
    [ "$r" = 1 ] && ok=$((ok+1))
  done
  echo "$1: lọt $ok/7 lượt"
}
echo "== Cửa sổ cố định theo đồng hồ, 5 lượt mỗi 10 giây"
while [ $(( $(date +%s%3N) % 10000 )) -lt 9700 ]; do sleep 0.02; done     # sát mép cửa sổ
t0=$(date +%s%3N)
dem "ngay trước mép"
while [ $(( $(date +%s%3N) % 10000 )) -ge 9000 ]; do sleep 0.01; done
dem "ngay sau mép  "
echo "tất cả trong $(( $(date +%s%3N) - t0 )) ms"
echo; echo "== INCREX: bị từ chối thì không tăng, và không gia hạn TTL"
rc SET otp 5 EX 100 >/dev/null
echo "đã đủ 5, xin thêm (giá trị, phần đã cộng): $(rc INCREX otp UBOUND 5 EX 3600 ENX | tr '\n' ' ')"
echo "TTL vẫn là: $(rc TTL otp)"
IN
