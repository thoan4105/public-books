#!/usr/bin/env bash
# Chạy redis-cli trong container: ./r.sh a PING
cd "$(dirname "$0")" || exit 1
n=$1; shift
exec docker compose exec -T "$n" redis-cli "$@"
