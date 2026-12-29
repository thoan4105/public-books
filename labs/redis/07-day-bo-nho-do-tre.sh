#!/usr/bin/env bash
# Cùng một tải ghi: còn chỗ trống so với chạm trần và phải evict liên tục
cd "$(dirname "$0")" || exit 1
docker compose up -d --force-recreate a >/dev/null 2>&1; sleep 1
do_() {
  ./r.sh a FLUSHALL SYNC >/dev/null; ./r.sh a CONFIG SET maxmemory "$2" maxmemory-policy "$3" >/dev/null
  docker compose exec -T a redis-benchmark -q --csv -t set -d 1000 -r 1000000 -n 600000 -c 100 >/dev/null   # làm đầy
  ./r.sh a CONFIG RESETSTAT >/dev/null
  kq=$(docker compose exec -T a redis-benchmark --csv -t set -d 1000 -r 1000000 -n 400000 -c 100 | tail -1 | tr -d '"\r')
  IFS=, read -r _ rps avg min p50 p95 p99 mx <<<"$kq"
  printf '%-34s %8.0f lệnh/s  p50 %s ms  p99 %s ms  max %s ms  evict %s\n' "$1" "$rps" "$p50" "$p99" "$mx" \
    "$(./r.sh a INFO stats | tr -d '\r' | sed -n 's/^evicted_keys://p')"
}
do_ "còn chỗ (2 GB)" 2gb allkeys-lru
do_ "chạm trần (200 MB), allkeys-lru" 200mb allkeys-lru
do_ "chạm trần (200 MB), allkeys-lfu" 200mb allkeys-lfu
