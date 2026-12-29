#!/usr/bin/env bash
# Chạm maxmemory với từng chính sách
cd "$(dirname "$0")" || exit 1
docker compose up -d --force-recreate a >/dev/null 2>&1; sleep 1
thu() {   # $1 = policy, $2 = có TTL hay không
  ./r.sh a FLUSHALL >/dev/null; ./r.sh a CONFIG RESETSTAT >/dev/null
  ./r.sh a CONFIG SET maxmemory 50mb maxmemory-policy "$1" >/dev/null
  v=$(printf 'x%.0s' $(seq 1 1000)); ttl=$2
  ok=$(for i in $(seq 1 60000); do echo "SET k:$i $v $ttl"; done | ./r.sh a | grep -c '^OK')
  printf '%-14s %-10s ghi được %6s/60000   evicted_keys=%s\n' "$1" "${ttl:-không TTL}" "$ok" \
    "$(./r.sh a INFO stats | tr -d '\r' | sed -n 's/^evicted_keys://p')"
}
thu noeviction ""
thu volatile-lru ""
thu volatile-lru "EX 3600"
thu allkeys-lru ""
echo; echo "Lỗi mà ứng dụng nhận được:"
./r.sh a CONFIG SET maxmemory-policy noeviction maxmemory 1mb >/dev/null; ./r.sh a SET x 1
echo "Đọc vẫn được: $(./r.sh a EXISTS k:59999)"
