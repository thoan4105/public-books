#!/usr/bin/env bash
# 100.000 khách hàng × 15 trường ngắn, bốn cách lưu
cd "$(dirname "$0")" || exit 1
docker compose up -d --force-recreate a >/dev/null 2>&1; sleep 1
do_() {   # $1 = tên, $2 = Lua sinh dữ liệu cho khách hàng i
  ./r.sh a FLUSHALL SYNC >/dev/null; t0=$(mem)
  ./r.sh a EVAL "for i=1,100000 do $2 end return 1" 0 >/dev/null
  t1=$(mem); printf '%-34s %4d byte/khách hàng   (%s)\n' "$1" $(((t1-t0)/100000)) "$3"
}
mem() { ./r.sh a INFO memory | tr -d '\r' | sed -n 's/^used_memory://p'; }
do_ "15 key String riêng"        "for f=1,15 do redis.call('SET','c:'..i..':f'..f,'gia-tri-'..f) end" "1,5 triệu key"
H="local a={} for f=1,15 do a[#a+1]='f'..f a[#a+1]='gia-tri-'..f end redis.call('HSET','c:'..i,unpack(a))"
do_ "1 Hash 15 trường, listpack"  "$H" "encoding listpack"
./r.sh a CONFIG SET hash-max-listpack-entries 10 >/dev/null
do_ "1 Hash 15 trường, hashtable" "$H" "vượt ngưỡng listpack"
./r.sh a CONFIG SET hash-max-listpack-entries 512 >/dev/null
do_ "1 String chứa JSON"          "local a={} for f=1,15 do a[#a+1]='\"f'..f..'\":\"gia-tri-'..f..'\"' end redis.call('SET','c:'..i,'{'..table.concat(a,',')..'}')" "đọc hay sửa đều phải lấy cả khối"
