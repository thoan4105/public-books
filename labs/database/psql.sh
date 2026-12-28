#!/usr/bin/env bash
# Chạy psql trong container.
#   ./psql.sh                      mở psql trên primary
#   ./psql.sh sql/01-index.sql     chạy một file trên primary
#   NODE=standby ./psql.sh         mở psql trên standby
set -euo pipefail
node="hoanhoc-db-${NODE:-primary}"
opts=(-e PGPASSWORD=lab)
if [ $# -gt 0 ] && [ -f "$1" ]; then
  file="$1"; shift
  docker exec -i "${opts[@]}" "$node" psql -X -h 127.0.0.1 -U postgres "$@" < "$file"
elif [ -t 0 ] && [ $# -eq 0 ]; then
  docker exec -it "${opts[@]}" "$node" psql -X -h 127.0.0.1 -U postgres
else
  docker exec -i "${opts[@]}" "$node" psql -X -h 127.0.0.1 -U postgres "$@"
fi
