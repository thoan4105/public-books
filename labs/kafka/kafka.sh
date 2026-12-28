#!/usr/bin/env bash
# Chạy công cụ Kafka trong container: ./kafka.sh kafka-topics.sh --list
cd "$(dirname "$0")" || exit 1
tool=$1; shift
MSYS_NO_PATHCONV=1 exec docker compose exec -T kafka-1 \
  "/opt/kafka/bin/$tool" --bootstrap-server kafka-1:9092,kafka-2:9092,kafka-3:9092 "$@"
