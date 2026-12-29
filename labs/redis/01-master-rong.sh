#!/usr/bin/env bash
# Master không lưu đĩa, chết rồi tự bật lại: replica còn dữ liệu hay mất theo?
cd "$(dirname "$0")" || exit 1
docker compose up -d --force-recreate >/dev/null 2>&1
until [ "$(./r.sh b INFO replication | tr -d '\r' | sed -n 's/^master_link_status://p')" = up ]; do sleep 0.5; done
./r.sh a EVAL "for i=1,100000 do redis.call('SET','k:'..i,i) end" 0 >/dev/null
until [ "$(./r.sh b DBSIZE)" = "$(./r.sh a DBSIZE)" ]; do sleep 0.5; done
echo "trước  : master $(./r.sh a DBSIZE) key, replica $(./r.sh b DBSIZE) key"
docker compose kill -s KILL a >/dev/null 2>&1; sleep 1
echo "master chết, replica còn : $(./r.sh b DBSIZE) key"
docker compose start a >/dev/null 2>&1
until [ "$(./r.sh b INFO replication | tr -d '\r' | sed -n 's/^master_link_status://p')" = up ]; do sleep 0.5; done
echo "master bật lại : master $(./r.sh a DBSIZE) key, replica $(./r.sh b DBSIZE) key"
