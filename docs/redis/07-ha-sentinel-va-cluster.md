# 07 — High availability: Sentinel và Cluster

Hai giải pháp giải quyết **hai bài toán khác nhau**. Nhầm lẫn điểm này dẫn đến kiến trúc sai từ đầu.

| | Sentinel | Cluster |
|---|---|---|
| Giải quyết | **Availability** (tự động failover) | **Scale** (chia dữ liệu) + availability |
| Dữ liệu | Toàn bộ nằm trên mỗi node | Chia theo 16384 slot |
| Giới hạn RAM | RAM của một node | Tổng RAM các shard |
| Multi-key | Đầy đủ | Chỉ trong cùng slot |
| Độ phức tạp client | Thấp (hỏi Sentinel địa chỉ master) | Cao (routing, MOVED/ASK) |

**Quy tắc chọn:** nếu dataset vừa RAM một node (< ~50GB là ngưỡng thực dụng) → Sentinel. Nếu không vừa, hoặc write throughput vượt 1 core → Cluster.

---

## PHẦN A — SENTINEL

## A.1 Cơ chế

Sentinel là **process riêng** (thực chất là Redis chạy ở sentinel mode), làm 4 việc: monitoring, notification, automatic failover, configuration provider.

**Phát hiện lỗi hai tầng:**

- **SDOWN** (Subjectively Down): một Sentinel không nhận `PING` reply trong `down-after-milliseconds`.
- **ODOWN** (Objectively Down): đủ `quorum` Sentinel cùng báo SDOWN.

**Bầu leader:** dùng thuật toán kiểu Raft đơn giản hoá. Một Sentinel muốn failover phải được **majority của tổng số Sentinel** bầu (khác với `quorum` dùng để tuyên bố ODOWN). Đây là điểm hay nhầm:

> `quorum` = số phiếu để **kết luận master chết**.
> `majority` = số phiếu để **được phép thực hiện failover**.

Ví dụ 5 Sentinel, `quorum 2`: 2 Sentinel đủ để tuyên bố ODOWN, nhưng vẫn cần 3 (majority) để failover. Đặt `quorum` thấp mà bị network partition thì nhánh thiểu số **không thể** failover — đó là hành vi mong muốn.

**Chọn replica để promote**, theo thứ tự: loại replica bị disconnect lâu → `replica-priority` thấp nhất (0 = không bao giờ promote) → `replication offset` lớn nhất → `run_id` nhỏ nhất.

Sau failover, Sentinel `SLAVEOF` các replica còn lại trỏ về master mới, và ghi lại config vào file của chính nó.

## A.2 Yêu cầu triển khai

- **Số Sentinel lẻ, tối thiểu 3**, đặt ở **3 failure domain khác nhau** (3 AZ, hoặc 3 rack). 2 Sentinel là vô nghĩa: mất 1 thì không còn majority.
- Sentinel nên chạy trên máy **khác** với Redis (hoặc ít nhất trên app node) — nếu Sentinel và Redis chết cùng nhau, bạn mất cả khả năng phán quyết.
- Client phải hỗ trợ Sentinel (Lettuce, Jedis, Redisson đều có) — client hỏi Sentinel "master của `mymaster` ở đâu" rồi kết nối trực tiếp.

## A.3 Bẫy Sentinel

1. **Split-brain**: master cũ bị cô lập nhưng vẫn sống, client cũ vẫn ghi vào nó. Khi mạng hồi phục, master cũ bị demote thành replica và **toàn bộ write trong khoảng đó bị xoá** (nó full resync từ master mới). Giảm thiểu bằng `min-replicas-to-write 1` + `min-replicas-max-lag 10` trên **mọi** node.
2. **`down-after-milliseconds` quá thấp** (ví dụ 1000) → failover giả khi GC pause hoặc network jitter. 5000–30000 tuỳ SLA.
3. **Client không reconnect đúng** sau failover → treo cho đến khi TCP timeout. Cấu hình timeout ở tầng socket, đừng dựa vào TCP keepalive mặc định (2 giờ).
4. **Trong K8s**, Pod IP đổi sau restart nhưng Sentinel cache địa chỉ cũ → cần `announce-ip`/`announce-port` hoặc dùng Redis Operator.
5. **Sentinel không quản lý được nhiều master độc lập tốt** nếu bạn không đặt tên rõ ràng; và Sentinel **không** shard.

---

## PHẦN B — CLUSTER

## B.1 Cơ chế phân mảnh

**16384 hash slot.** `slot = CRC16(key) mod 16384`. Vì sao 16384 chứ không phải 65536? Vì mỗi node broadcast bitmap slot trong gossip message; 16384 bit = 2KB, còn 65536 bit = 8KB — quá tốn cho heartbeat gửi liên tục. Đồng thời Redis Cluster được thiết kế cho tối đa ~1000 node, 16384 slot là đủ mịn.

**Hash tag**: nếu key chứa `{...}`, chỉ phần trong ngoặc được hash.
`user:{12345}:profile` và `order:{12345}:list` → cùng slot → dùng chung được trong `MULTI`/Lua.
Đây là công cụ thiết kế **bắt buộc phải nghĩ từ đầu**, không phải chữa cháy về sau.

**Gossip protocol** trên cluster bus (port +10000): node trao đổi PING/PONG chứa thông tin về node khác. Phát hiện lỗi: `PFAIL` (một node nghi) → gossip → `FAIL` khi majority master đồng ý. Replica của node FAIL tự ứng cử, được các master còn lại bầu (cần majority master).

**`cluster-node-timeout`** là tham số then chốt: quyết định thời gian phát hiện lỗi và cũng là thời gian một node bị cô lập tự dừng phục vụ.

## B.2 Redirection

- **MOVED**: slot đã thuộc node khác vĩnh viễn → client cập nhật slot map và gửi lại.
- **ASK**: slot đang **migrate**, key này đã chuyển → client gửi `ASKING` + lệnh tới node đích, **không** cập nhật slot map (vì chỉ tạm thời).
- **CROSSSLOT**: lệnh đa key mà các key khác slot → **lỗi**, không tự động xử lý.

Client tốt (Lettuce cluster, JedisCluster, Redisson) cache slot map và refresh khi gặp MOVED hoặc theo chu kỳ. Cấu hình `topologyRefreshOptions` trong Lettuce là việc bắt buộc — mặc định Lettuce **không** tự refresh periodic, chỉ refresh adaptive khi gặp MOVED.

## B.3 Resharding

`CLUSTER SETSLOT <slot> MIGRATING/IMPORTING` + `MIGRATE` từng key. Mỗi key được chuyển bằng lệnh `MIGRATE` **đồng bộ và atomic** (serialize → gửi → xoá ở nguồn).

Rủi ro: một key 500MB làm `MIGRATE` block cả hai node trong nhiều giây, có thể timeout và để lại trạng thái dở dang. **Big key là kẻ thù số một của Cluster.**

## B.4 Những gì bạn MẤT khi dùng Cluster

Đây là phần các bài viết giới thiệu hay bỏ qua:

- **Chỉ có database 0.** `SELECT` không dùng được.
- **Lệnh đa key** (`MGET`, `MSET`, `SINTER`, `SUNIONSTORE`, `ZUNIONSTORE`, `RENAME`, `SMOVE`, `BITOP`) chỉ hoạt động khi cùng slot.
- **Transaction (`MULTI`)** và **Lua script** chỉ trong một slot.
- **Pub/Sub**: RESP2 broadcast message tới **mọi node** (tốn băng thông). Redis 7 có `SSUBSCRIBE` (sharded pub/sub) giới hạn theo slot — nên dùng.
- **`KEYS`, `SCAN`, `DBSIZE`, `FLUSHALL`** chỉ tác động lên node được gọi → phải fan-out thủ công.
- **Availability**: mặc định `cluster-require-full-coverage yes` → mất một shard không có replica = **toàn cluster ngừng phục vụ**. Đặt `no` nếu bạn muốn degrade một phần.

## B.5 Cluster không phải là hệ thống nhất quán

Cluster vẫn dùng **async replication** trong mỗi shard. Mọi vấn đề mất write ở file 06 vẫn nguyên vẹn, chỉ là bây giờ xảy ra độc lập trên từng shard. Cluster **không** có consensus cho dữ liệu (chỉ có gossip + bầu cử cho topology).

---

## C. So sánh topology

| Topology | RAM tối đa | Write scale | Failover | Multi-key | Ops complexity |
|---|---|---|---|---|---|
| Single instance | 1 node | 1 core | Không | Đầy đủ | Thấp nhất |
| Master–replica (manual) | 1 node | 1 core | Thủ công | Đầy đủ | Thấp |
| Sentinel | 1 node | 1 core | Tự động | Đầy đủ | Trung bình |
| Cluster | N shard | N core | Tự động | Hạn chế | Cao |
| Client-side sharding | N node | N core | Tự làm | Không | Cao (nhưng đơn giản về mặt server) |
| Proxy (Envoy/twemproxy) | N node | N core | Tuỳ | Hạn chế | Trung bình–cao |
| Managed (ElastiCache/MemoryDB/Cloud Memorystore) | Tuỳ | Tuỳ | Nhà cung cấp | Tuỳ | Thấp, chi phí cao |

**Đáng lưu ý: AWS MemoryDB** dùng multi-AZ transaction log để đạt **durability strongly consistent** — đây là câu trả lời cho "tôi cần Redis API nhưng không được mất write". Đổi lại: đắt và latency write cao hơn ElastiCache đáng kể.

---

## D. Best practices

- Bắt đầu bằng **Sentinel**. Chỉ chuyển sang Cluster khi có lý do định lượng (RAM hoặc CPU), không phải vì "cho hiện đại".
- Nếu chắc chắn sẽ lên Cluster, **thiết kế key với hash tag ngay từ đầu**, và **cấm** lệnh đa key trong code review. Chuyển từ non-cluster sang cluster sau này là dự án nhiều tháng.
- Mỗi shard **phải** có ít nhất 1 replica ở AZ khác. Cluster không replica = cluster không HA.
- Số shard nên là số có thể chia đôi/nhân đôi thuận tiện; đừng bắt đầu với 3 shard rồi phải reshard sang 4.
- Test failover định kỳ trong staging (`DEBUG SLEEP`, `CLUSTER FAILOVER`, kill -9 node) — failover chưa test = failover không tồn tại.
- Theo dõi `cluster_state`, `cluster_slots_pfail`, `cluster_known_nodes`.

## E. Bẫy production

1. **Cluster 3 master, không replica** → mất 1 node = mất 1/3 dữ liệu và cả cluster từ chối phục vụ.
2. **Hot slot**: một key cực nóng (ví dụ `config:global`) làm một shard chịu 80% traffic. Sharding không giải quyết hot key — phải replicate key đó ra nhiều key hoặc cache local.
3. **Hash tag dùng sai** khiến tất cả key rơi vào một slot (`{app}:user:1`, `{app}:user:2`...) → cluster degenerate thành single node.
4. **Lettuce không refresh topology** sau failover → treo cho đến khi restart app.
5. **`cluster-node-timeout` quá thấp** → failover giả hàng loạt khi có network jitter.
6. **Migrate slot khi có big key** → timeout, slot ở trạng thái `importing` treo, phải can thiệp thủ công.

## F. Câu hỏi tự kiểm tra

1. Phân biệt `quorum` và `majority` trong Sentinel. Với 5 Sentinel và `quorum 2`, nhánh có 2 Sentinel bị cô lập có failover được không?
2. Vì sao 16384 slot mà không phải 65536?
3. Khác biệt về ngữ nghĩa giữa MOVED và ASK, và tại sao client phải xử lý khác nhau?
4. Cluster có giải quyết được hot key không? Nếu không thì giải quyết bằng gì?
5. Bạn có 200GB dữ liệu và cần multi-key transaction trên toàn bộ. Thiết kế thế nào?
6. Vì sao `cluster-require-full-coverage yes` là mặc định, và khi nào bạn nên đổi?
