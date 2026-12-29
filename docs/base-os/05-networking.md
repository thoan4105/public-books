> **Tầng 0 — Nền tảng trước JVM** · Phần 5/8
> [⌂ Mục lục](README.md) · [← Phần 4 — I/O và storage](04-io.md) · [Phần 6 — Phương pháp đo →](06-phuong-phap-do.md)

---

# Phần 5 — Networking

Từ `send()` tới NIC, rồi từ TCP lên HTTP. Đây là tầng giải thích được **connection pool thực chất giới hạn tài nguyên nào**, và vì sao `read-timeout: 10000` không phải là giới hạn thời gian request.

| | |
|---|---|
| **Cần nắm trước** | Mục 0.4, 0.5, 0.9 của Phần 1. Mục D1-D2 của Phần 4 (mô hình buffer giống hệt). |
| **Thời lượng gợi ý** | ~1 tuần kèm lab 31-38. |

!!! info "Phiên bản"
    Đối chiếu với kernel Linux nhánh chính, JDK 21, Apache HttpClient 5 và Spring Cloud OpenFeign, tháng 12/2026.
    Bảng độ trễ là bậc độ lớn để ước lượng; RTT thật hãy đo giữa hai máy của bạn.

---

## Trong phần này

- [E1. Chuỗi mạng: từ `send()` tới dây](#e1-chuỗi-mạng-từ-send-tới-dây)
- [E2. Vòng đời TCP connection](#e2-vòng-đời-tcp-connection)
- [E3. Socket buffer, flow control, congestion control](#e3-socket-buffer-flow-control-congestion-control)
- [E4. Kernel network stack và NIC](#e4-kernel-network-stack-và-nic)
- [E5. Từ TCP lên HTTP và TLS](#e5-từ-tcp-lên-http-và-tls)
- [E6. Connection pool thực chất giới hạn cái gì](#e6-connection-pool-thực-chất-giới-hạn-cái-gì)
- [E7. Ma trận timeout](#e7-ma-trận-timeout)
- [E8. Công cụ](#e8-công-cụ)
- [Case production](#case-production)

---

## E1. Chuỗi mạng: từ `send()` tới dây

```
PHÍA GỬI                              PHÍA NHẬN
Application                           Application
   ↓ send() / write()                    ↑ read() / recv()
Socket send buffer (kernel)           Socket recv buffer (kernel)
   ↓ ← send() trả về Ở ĐÂY               ↑ ← dữ liệu chờ ở đây
TCP                                   TCP
   ↓ cwnd, rwnd, retransmit, ACK         ↑ reorder, ACK, flow control
IP / routing                          IP
   ↓                                     ↑
qdisc (hàng đợi gửi)                  softirq / NAPI
   ↓                                     ↑
Driver + NIC ring buffer              NIC ring buffer + IRQ
   ↓                                     ↑
        ═══════ dây / switch / router ═══════
```

**`send()` trả về không có nghĩa là dữ liệu đã ra khỏi máy**, càng không có nghĩa là bên kia đã nhận. Nó chỉ có nghĩa là "đã copy xong vào socket send buffer của kernel". Song song hoàn hảo với `write()` vào page cache ở [Phần 4](04-io.md#d1-chuỗi-io-từ-write-tới-nand) — cùng một mô hình: syscall trả về ở một tầng đệm, độ bền vững/độ tin cậy nằm ở tầng sâu hơn.

Khác biệt then chốt so với disk I/O: **mạng có một bên thứ hai có thể chậm, mất gói, hoặc biến mất im lặng.** Đó là lý do timeout và retry là chuyện của mạng chứ không phải của disk.

### Bảng chi phí

| Thao tác | Latency điển hình |
|---|---|
| `send()` vào socket buffer | 1-10µs (chi phí syscall + copy) |
| Loopback RTT | 20-50µs |
| Cùng rack / cùng AZ | 0,2-0,5ms |
| Cross-AZ trong một region | 0,5-2ms |
| Cross-region (VN ↔ Singapore) | 30-50ms |
| Cross-continent | 150-250ms |
| **TCP handshake** | **1 RTT** trước khi gửi được byte dữ liệu đầu tiên |
| **TLS 1.2 handshake** | **+2 RTT** |
| **TLS 1.3 handshake** | **+1 RTT** (0-RTT nếu resume) |
| DNS lookup (miss cache) | 1-50ms |

> **Con số phải khắc:** mở một kết nối HTTPS mới tới service cross-AZ tốn `1 (TCP) + 1 (TLS 1.3) = 2 RTT ≈ 2-4ms` **trước khi** gửi được byte request nào. Với TLS 1.2 là 3 RTT. Đây là lý do toán học khiến connection pool tồn tại — và cũng là lý do pool cấu hình sai đắt hơn nhiều so với cảm nhận trực giác.

---

## E2. Vòng đời TCP connection

### Hai hàng đợi ở phía server

Đây là kiến thức có tỉ lệ giá trị cao nhất trong mục E2, vì nó giải thích một lớp sự cố mà **client thấy timeout còn server không thấy gì cả**.

```
Client SYN
   ↓
┌─────────────────┐   SYN queue (đang bắt tay dở)
│  SYN-RECV       │   giới hạn: min(listen(backlog), net.core.somaxconn)
│                 │   tràn, tcp_syncookies=1 (mặc định): trả lời bằng SYN cookie,
└─────────────────┘                            không tốn chỗ trong queue
   ↓ ACK cuối tới                tcp_syncookies=0: SYN bị DROP
┌─────────────────┐   Accept queue (đã bắt tay xong)
│  ESTABLISHED    │   giới hạn: min(listen(backlog), net.core.somaxconn)
│  chờ app gọi    │   tràn → SYN mới bị DROP, và ACK cuối thì theo
│  accept()       │   tcp_abort_on_overflow:
└─────────────────┘     = 0 (mặc định): bỏ qua im lặng, chờ gửi lại
   ↓ app gọi accept()   = 1: gửi RST, client thấy "connection reset"
Socket sẵn sàng đọc/ghi
```

Nhiều tài liệu, kể cả bản trước của bài này, ghi SYN queue bị giới hạn bởi `tcp_max_syn_backlog`. Điều đó đúng với kernel trước 4.3. Trong mã nguồn hiện nay, cả hai queue so với cùng một số là backlog của socket; `tcp_max_syn_backlog` chỉ còn được xét khi **tắt** SYN cookie, để dành phần tư cuối cho các client đã biết.

**Vì sao đây là bẫy:** khi accept queue tràn với `tcp_abort_on_overflow=0`, kernel **im lặng vứt gói ACK cuối**. Client tưởng kết nối đã mở (nó đã nhận SYN-ACK), gửi request, không ai trả lời, rồi timeout. Phía server: không có log, không có exception, application code chưa từng nhìn thấy kết nối đó. Bạn sẽ đi tìm nguyên nhân trong application vô ích.

Chẩn đoán:

```bash
# Với listening socket: Recv-Q = accept queue hiện tại, Send-Q = giới hạn
ss -lnt
# State   Recv-Q  Send-Q  Local Address:Port
# LISTEN  128     128     0.0.0.0:8080        ← ĐẦY

# Đếm số lần tràn (con số này phải là 0)
nstat -az | grep -E 'TcpExtListenOverflows|TcpExtListenDrops'
netstat -s | grep -E 'listen queue|SYNs to LISTEN'
```

Hai tham số phải khớp nhau, và **giá trị nhỏ hơn thắng**:

| Tầng | Tham số | Mặc định |
|---|---|---|
| Kernel | `net.core.somaxconn` | 4096 (kernel ≥ 5.4), trước đó 128 |
| Ứng dụng | tham số `backlog` của `listen()` | Tomcat `acceptCount=100`. Netty đọc `somaxconn` của máy; không đọc được mới dùng 128 (Windows 200) |

Tomcat để mặc định thì accept queue là **100**, dù kernel cho phép 4096.

> **Chính kiến:** accept queue lớn **không** phải là giải pháp cho việc app xử lý chậm. Nó chỉ đổi "từ chối nhanh" thành "chờ lâu rồi timeout" — tức là biến một tín hiệu rõ ràng thành một tín hiệu mờ. Queue nên đủ để hấp thụ burst ngắn (vài trăm), không nên đủ để giấu vấn đề capacity. Đây đúng là lập luận về bounded queue của thread pool ở [B4](03-he-dieu-hanh.md#b4-process-thread-cpu-core-và-scheduler).

### TIME_WAIT: hiểu đúng để không tắt bậy

Bên nào **chủ động đóng** (gửi FIN trước) sẽ giữ socket ở `TIME_WAIT` trong 2×MSL (Linux: 60 giây, hằng số biên dịch, không sửa bằng sysctl).

Lý do tồn tại: (1) gói trễ của kết nối cũ có thể tới sau và bị nhận nhầm vào kết nối mới cùng bộ 4 (src IP, src port, dst IP, dst port); (2) đảm bảo ACK cuối cùng tới được bên kia.

Vấn đề thực tế: **cạn ephemeral port**. Dải mặc định `net.ipv4.ip_local_port_range` là 32768-60999, tức ~28.000 port. Một client mở kết nối mới liên tục tới **cùng một** server:port sẽ cạn port trong ~28.000/60 ≈ **470 kết nối/giây**.

```bash
ss -s                                    # tổng quan, xem số timewait
ss -tan state time-wait | wc -l
sysctl net.ipv4.ip_local_port_range
```

| Cách xử lý | Đánh giá |
|---|---|
| **Dùng connection pool / keep-alive** | **Đúng nhất.** Không mở kết nối mới thì không có TIME_WAIT |
| Mở rộng `ip_local_port_range` | Hợp lý, nới lên `1024 65535` |
| `net.ipv4.tcp_tw_reuse=1` | Chỉ có tác dụng **cho phía client (outbound)**. Mặc định là `2`: chỉ áp dụng cho loopback. Tài liệu kernel khuyên không đổi nếu không có người hiểu rõ tư vấn |
| `tcp_tw_recycle` | **Đã bị xoá khỏi kernel 4.12.** Nó phá vỡ kết nối từ client sau NAT. Nếu thấy nó trong tài liệu nào thì tài liệu đó đã cũ |
| `SO_LINGER 0` để tránh TIME_WAIT | **Đừng.** Nó gửi RST, có thể mất dữ liệu đang trên đường |

> **Nếu server của bạn có nhiều TIME_WAIT**, nghĩa là **server đang chủ động đóng kết nối**. Thường là do keep-alive timeout của server ngắn hơn của client, hoặc `Connection: close`. Đó là thứ cần sửa, không phải tăng port range.

### CLOSE_WAIT: luôn là bug của ứng dụng

`CLOSE_WAIT` nghĩa là: **bên kia đã gửi FIN, kernel của bạn đã ACK, và đang chờ ứng dụng của bạn gọi `close()`.** Kernel không thể tự đóng thay bạn.

Socket ở `CLOSE_WAIT` **không có timeout** — nó tồn tại mãi cho tới khi tiến trình gọi `close()` hoặc chết.

> **Quy tắc chẩn đoán:** nhiều `CLOSE_WAIT` = code không đóng resource. Kể cả khi code có `close()`, thread đáng lẽ gọi nó có thể đang bị kẹt; xem [virtual thread bị ghim](03-he-dieu-hanh.md#virtual-thread-bị-ghim-vào-carrier). Trong Java thường là thiếu try-with-resources, hoặc response body của HTTP client không được consume/close (đặc biệt Apache HttpClient: không đọc hết entity thì kết nối không trả về pool và không được đóng). Đây là một trong số ít chỉ số mạng **chỉ thẳng vào application code**, không cần điều tra thêm.

```bash
ss -tan state close-wait
ss -tanp state close-wait | head    # kèm tên tiến trình
```

---

## E3. Socket buffer, flow control, congestion control

### BDP: Little's Law cho mạng

```
Throughput = Window / RTT
```

Đây **chính là** Little's Law, giống MLP, thread pool và queue depth ở các phần trước. "Window" là số byte được phép có mặt trên đường mà chưa được ACK — tức là số việc song song.

```
RTT 100ms, window 64KB  →  64KB / 0,1s = 640 KB/s ≈ 5 Mbps
                            ...trên đường truyền 10 Gbps.

Muốn đạt 1 Gbps với RTT 100ms cần window = 1Gbps × 0,1s / 8 = 12,5 MB
```

**Bandwidth-Delay Product (BDP) = bandwidth × RTT** là kích thước window cần thiết để lấp đầy đường truyền. Với kết nối đường dài, window nhỏ khiến bạn dùng được vài phần trăm băng thông đã trả tiền — và không có chỉ số nào ở tầng ứng dụng cho thấy điều đó.

Window thực tế = `min(cwnd của bên gửi, rwnd của bên nhận)`:

- **rwnd** (receive window): bên nhận quảng bá, phụ thuộc socket receive buffer còn trống. **Nếu ứng dụng đọc chậm, rwnd co lại và bóp nghẹt bên gửi** — flow control.
- **cwnd** (congestion window): bên gửi tự ước lượng, phụ thuộc mất gói và thuật toán congestion control.

```bash
sysctl net.ipv4.tcp_rmem    # min default max — autotuning của receive buffer
sysctl net.ipv4.tcp_wmem
ss -tin                     # xem cwnd, rtt, retrans của TỪNG kết nối đang mở
```

`ss -tin` là công cụ bị đánh giá thấp nhất trong mảng này: nó hiện `rtt`, `cwnd`, `retrans`, `bytes_retrans` cho từng kết nối. Thấy `retrans` khác 0 là biết ngay có mất gói, không cần tcpdump.

> **Lưu ý:** đặt `SO_RCVBUF`/`SO_SNDBUF` bằng tay sẽ **tắt autotuning** của kernel. Trên Linux hiện đại, autotuning thường tốt hơn con số bạn đoán. Chỉ đặt tay khi đã đo và biết rõ BDP.
>
> Chiều ngược lại cũng có giá: `tcp_rmem` tối đa quá lớn từng gây đứng hình ở Cloudflare, xem [phần Case](#cloudflare-buffer-nhận-quá-lớn-làm-kernel-đứng-hình).

### Slow start: vì sao kết nối mới luôn chậm

TCP không bắt đầu ở tốc độ tối đa. `initcwnd` mặc định là **10 gói ≈ 14KB**, rồi nhân đôi mỗi RTT.

```
RTT 1        gửi được ~14 KB
RTT 2        ~28 KB
RTT 3        ~56 KB
RTT 4        ~112 KB
```

Một response 100KB trên kết nối mới cần **~4 RTT** chỉ vì slow start, cộng 1 RTT handshake, cộng 1-2 RTT TLS. Trên kết nối đã ấm, nó về trong 1 RTT.

> **Đây là lý do thứ hai (và thường lớn hơn lý do handshake) khiến connection pool quan trọng.** Kết nối được tái sử dụng không chỉ tiết kiệm handshake — nó còn giữ được `cwnd` đã lớn.

**Cái bẫy ít người biết:** `net.ipv4.tcp_slow_start_after_idle` mặc định **bật**. Một kết nối keep-alive nằm im quá một RTO (~200ms) sẽ bị **thu nhỏ `cwnd`** dần về initcwnd. Nghĩa là connection pool của bạn giữ được kết nối nhưng **không giữ được tốc độ** nếu traffic thưa. Với service nội bộ RTT thấp và traffic không đều, tắt nó là hợp lý:

```bash
sysctl -w net.ipv4.tcp_slow_start_after_idle=0
```

### Nagle + delayed ACK: 40ms stall kinh điển

Hai tối ưu hợp lý riêng lẻ, kết hợp lại thành thảm hoạ.

- **Nagle** (bên gửi): "nếu còn dữ liệu chưa được ACK, hãy gom dữ liệu nhỏ lại, đừng gửi ngay." Mục tiêu: tránh gói tin 1 byte payload + 40 byte header.
- **Delayed ACK** (bên nhận): "đừng ACK ngay, chờ tối đa 40ms xem có dữ liệu gửi ngược lại để ghép ACK vào không." Mục tiêu: giảm số gói.

Ghép lại:

```
Gửi:  write(header)      → gửi ngay (chưa có gì pending)
      write(body)        → Nagle GIỮ LẠI vì header chưa được ACK
Nhận: nhận header        → delayed ACK, chờ tới 40ms
      ...
      40ms sau, ACK      → Nagle mới thả body ra
```

**Deadlock 40ms mỗi request**, và nó chỉ xuất hiện khi ứng dụng ghi thành nhiều lần `write()` nhỏ. Triệu chứng đặc trưng: latency phân bố hai cụm, một cụm ~1ms và một cụm ~40ms, không có gì ở giữa.

Cách chữa, theo thứ tự ưu tiên:

1. **Gộp thành một lần ghi** — dồn header + body vào một buffer rồi `write()` một lần. Đây là cách đúng nhất, vì nó giải quyết nguyên nhân.
2. **`TCP_NODELAY`** — tắt Nagle. Trong Java: `socket.setTcpNoDelay(true)`, Netty `ChannelOption.TCP_NODELAY`.

> Hầu hết framework hiện đại (Netty, Tomcat NIO, gRPC) đã bật `TCP_NODELAY` mặc định. Nhưng `java.net.Socket` trần thì **không** — nếu bạn viết client TCP tay, đây là dòng đầu tiên cần thêm.

### Congestion control

| Thuật toán | Cơ chế | Phù hợp |
|---|---|---|
| **CUBIC** (mặc định Linux) | Dựa vào **mất gói** làm tín hiệu tắc nghẽn | Mạng có dây, mất gói hiếm |
| **BBR** | Dựa vào **ước lượng bandwidth và RTT** | Mạng đường dài, có buffer bloat, có mất gói ngẫu nhiên |

BBR thường thắng rõ trên đường truyền cross-region hoặc qua mạng có buffer lớn. Trên mạng nội bộ RTT thấp, chênh lệch nhỏ.

```bash
sysctl net.ipv4.tcp_congestion_control
sysctl -w net.ipv4.tcp_congestion_control=bbr    # cần module tcp_bbr
```

---

## E4. Kernel network stack và NIC

### Đường nhận gói

```
NIC nhận frame
   ↓ DMA vào ring buffer
   ↓ raise IRQ (hoặc để NAPI polling nếu đang tải cao)
softirq NET_RX          ← chạy trên CPU nào? Quyết định bởi RSS/RPS
   ↓ GRO gom các gói nhỏ thành gói lớn
   ↓ đi qua netfilter/iptables
   ↓ tìm socket
Socket receive buffer
   ↓
Ứng dụng gọi read()
```

**Softirq tiêu tốn CPU nhưng không hiện ra trong `%usr`.** Nó hiện ở `%soft` của `top`/`mpstat`, và ở tiến trình `ksoftirqd/N`. Nếu một core có `%soft` cao (>30%), core đó đang bận xử lý mạng và mọi Java thread chạy trên đó bị ảnh hưởng — kể cả thời gian tới safepoint.

```bash
mpstat -P ALL 1              # cột %soft theo từng core
cat /proc/net/softnet_stat   # cột 2 khác 0 = gói bị DROP do backlog đầy
cat /proc/interrupts | grep -i eth
```

### RSS, RPS, RFS

NIC hiện đại có nhiều queue. **RSS** (Receive Side Scaling) băm bộ 4 để phân gói vào các queue, mỗi queue gắn IRQ riêng, gắn core riêng → xử lý mạng song song.

Vấn đề thường gặp: `irqbalance` phân IRQ mạng lên đúng core đang chạy hot thread của app. Với service latency-critical, cách làm là ghim IRQ mạng vào một tập core riêng và ghim app vào tập còn lại.

**RFS** (Receive Flow Steering) đi xa hơn: đưa gói tới **đúng core mà ứng dụng đang `read()`**, để dữ liệu nóng trong cache của core đó. Đây là ứng dụng trực tiếp của kiến thức cache locality ở [Phần 2](02-phan-cung.md#a2-tổ-chức-cache).

### Offload

| Offload | Làm gì | Rủi ro |
|---|---|---|
| **TSO/GSO** | Kernel đưa buffer lớn (64KB) xuống, NIC tự cắt thành gói MTU | Tăng độ trễ hàng đợi (bufferbloat) |
| **GRO/LRO** | NIC/kernel gom nhiều gói nhận được thành một buffer lớn | LRO không dùng được khi forward/bridge (container!) |
| **Checksum offload** | NIC tính checksum | Làm `tcpdump` hiện checksum "sai" — bình thường, đừng hoảng |

```bash
ethtool -k eth0          # xem offload đang bật
ethtool -S eth0          # thống kê drop/error của NIC
ethtool -g eth0          # kích thước ring buffer
```

`rx_dropped` hoặc `rx_no_buffer` tăng nghĩa là NIC ring buffer đầy trước khi softirq kịp xử lý — cần tăng ring buffer (`ethtool -G`) hoặc phân tải RSS tốt hơn.

### Đặc thù container

Mỗi pod có network namespace riêng, nối qua `veth` pair. Gói phải đi qua thêm bridge/iptables/eBPF của CNI. Với `kube-proxy` chế độ `iptables`, số rule tăng tuyến tính theo số service — cluster lớn thì mỗi gói đi qua hàng nghìn rule. `IPVS` hoặc CNI dựa trên eBPF (Cilium) tránh được điều này.

**Conntrack** là chỗ hay nổ trong cluster tải cao: mỗi kết nối chiếm một entry, tràn bảng thì gói bị drop im lặng.

```bash
sysctl net.netfilter.nf_conntrack_max
cat /proc/sys/net/netfilter/nf_conntrack_count
dmesg | grep -i 'nf_conntrack: table full'   # tín hiệu rõ ràng nhất
```

---

## E5. Từ TCP lên HTTP và TLS

### Ba thế hệ HTTP, và hệ quả với connection pool

| | HTTP/1.1 | HTTP/2 | HTTP/3 |
|---|---|---|---|
| Transport | TCP | TCP | **QUIC trên UDP** |
| Song song trên một kết nối | **1 request tại một thời điểm** | Nhiều stream multiplex | Nhiều stream |
| Head-of-line blocking | **Ở tầng HTTP** — request chậm chặn cả hàng | Hết ở tầng HTTP, **còn ở tầng TCP** | Hết cả hai |
| Header | Text, lặp lại mỗi request | HPACK nén | QPACK nén |
| Handshake | TCP + TLS | TCP + TLS (ALPN) | **QUIC gộp, 1 RTT hoặc 0-RTT** |
| Pool cần bao nhiêu kết nối | **Nhiều** (bằng số request song song) | **Ít** (số request song song chia cho số stream mỗi kết nối) | Ít |

**Điểm quan trọng nhất cho việc cấu hình:** HTTP/2 vẫn bị **TCP-level head-of-line blocking** — một gói mất thì *mọi* stream trên kết nối đó dừng chờ retransmit, vì TCP đảm bảo thứ tự cho toàn bộ byte stream. Trên mạng có mất gói, HTTP/2 với một kết nối có thể **tệ hơn** HTTP/1.1 với 6 kết nối. HTTP/3 sinh ra chính để giải quyết điều này bằng cách cho mỗi stream một dòng riêng trên QUIC.

> **Hệ quả trực tiếp:** `max-connections: 200` là con số **hợp lý cho HTTP/1.1**, và gần như **vô nghĩa cho HTTP/2** — với HTTP/2 bạn cần điều chỉnh `SETTINGS_MAX_CONCURRENT_STREAMS`, không phải số kết nối. Nếu bạn nâng cấp downstream lên HTTP/2 mà giữ nguyên config pool, bạn đang cấu hình sai tham số.

### TLS

| | RTT trước byte dữ liệu đầu | Ghi chú |
|---|---|---|
| TLS 1.2 full | 2 | Cộng 1 RTT của TCP = 3 tổng |
| TLS 1.2 resume (session ticket) | 1 | |
| **TLS 1.3 full** | **1** | Cộng 1 TCP = 2 tổng |
| TLS 1.3 resume (PSK) | 1 | |
| TLS 1.3 0-RTT | **0** | Dữ liệu đi kèm ClientHello. **Không an toàn với request không idempotent** — có thể bị replay |

Chi phí CPU: handshake tốn bất đối xứng (RSA/ECDHE, ~1ms CPU), còn mã hoá đối xứng sau đó gần như miễn phí trên CPU có AES-NI. Nghĩa là **chi phí TLS gần như toàn bộ nằm ở handshake** — lại thêm một lý do nữa để tái sử dụng kết nối.

Trong Java: session resumption hoạt động qua `SSLSessionContext`, và HTTP client phải tái dùng cùng `SSLContext` thì mới có cache. Tạo `SSLContext` mới cho mỗi request là mất luôn cache này.

---

## E6. Connection pool thực chất giới hạn cái gì

Chuỗi đầy đủ từ code của bạn tới server phía kia:

```
Business thread                    ← giới hạn: thread pool size
   ↓ gọi HTTP client
Connection pool                    ← giới hạn: max-connections (per route và total)
   ↓ lấy được một connection
Socket (fd)                        ← giới hạn: ulimit -n, fs.file-max
   ↓
TCP connection                     ← giới hạn: ephemeral port (nếu là client)
   ↓                                          conntrack table (nếu qua NAT/CNI)
Kernel: cwnd, socket buffer        ← giới hạn: BDP, congestion window
   ↓
NIC / mạng                         ← giới hạn: bandwidth, RTT
   ↓
SERVER phía kia                    ← GIỚI HẠN THẬT thường nằm ở đây
```

**Câu trả lời: connection pool không giới hạn tài nguyên của bạn. Nó giới hạn tải bạn đặt lên server phía kia, và giới hạn số thread của bạn bị kẹt chờ.**

Nó là một **bulkhead** — cơ chế cách ly sự cố, cùng họ với bounded queue của thread pool. Nếu downstream chậm, pool cạn, và các thread tiếp theo bị **từ chối nhanh** thay vì cùng nhau chờ. Không có pool (hoặc pool vô hạn), một downstream chậm sẽ hút cạn toàn bộ thread của bạn và biến sự cố của họ thành sự cố của bạn.

### Kích thước pool: vẫn là Little's Law

```
Số connection cần = Throughput mục tiêu × Latency trung bình

500 req/s × 40ms = 20 connection
```

Đúng công thức đã dùng cho thread pool ở [B4](03-he-dieu-hanh.md#b4-process-thread-cpu-core-và-scheduler). Với HTTP/1.1, số connection cần ≈ số request đồng thời. Với HTTP/2, chia thêm cho số stream mỗi kết nối.

`max-connections: 200` cho một downstream trả lời trung bình 40ms nghĩa là bạn đang cho phép đặt tới 5.000 req/s lên nó. **Câu hỏi phải hỏi: nó chịu được bao nhiêu?** Pool size của bạn nên xuất phát từ capacity của họ, không phải từ con số tròn.

### Phân tích một cấu hình Feign thường gặp

```yaml
spring:
  cloud:
    openfeign:
      client:
        config:
          default:
            connectTimeout: 5000
            readTimeout: 10000
      httpclient:
        max-connections: 200          # đây cũng là mặc định
```

| Tham số | Thực sự đo cái gì | Đánh giá |
|---|---|---|
| `connectTimeout: 5000` | Thời gian bắt tay TCP (+TLS tuỳ client). **Không** gồm DNS ở nhiều client | **Quá dài.** Trong cùng AZ, handshake là ~1ms. 5 giây nghĩa là bạn chờ 5 giây để phát hiện một host chết. Nên đặt 200-500ms cho service nội bộ |
| `readTimeout: 10000` | **Khoảng cách tối đa GIỮA HAI LẦN có byte về** (`SO_TIMEOUT`), **không phải tổng thời gian request** | **Hiểu sai phổ biến nhất.** Một server nhả 1 byte mỗi 9 giây sẽ **không bao giờ** timeout. Cần thêm một deadline tổng. Đo thử ở [Lab 5](08-lab-chay-duoc.md#lab-5-read-timeout-không-phải-deadline) |
| `max-connections: 200` | Tổng số kết nối trong pool | Phải xem cùng `max-connections-per-route`, mặc định **50**. Con số 50 này mới là trần cho mỗi downstream; nó cũng ngăn một downstream chậm chiếm hết 200 |
| **(thiếu)** `httpclient.hc5.connection-request-timeout` | **Thời gian chờ để LẤY ĐƯỢC connection từ pool** | **Đây là tham số quan trọng nhất và hay bị bỏ quên nhất.** Mặc định của OpenFeign và Apache HttpClient 5 là **3 phút**, gần như vô hạn so với một request. Khi pool cạn, thread đứng chờ, và đó là đường tới cascading failure |
| **(thiếu)** deadline tổng | Tổng thời gian cho cả lời gọi | Không có thì không có ràng buộc trên thật sự nào |

**Ba tham số ẩn khác cần kiểm tra:**

- **Idle timeout của client vs keep-alive timeout của server.** Nếu server đóng kết nối sau 5s idle mà client giữ 60s, client sẽ gửi request vào một kết nối đang chết → `NoHttpResponseException` / `Connection reset` ngẫu nhiên, tỉ lệ thấp, rất khó tái hiện. **Quy tắc: idle timeout của client phải NHỎ HƠN keep-alive timeout của server.** Với Apache HttpClient còn có `validateAfterInactivity` để kiểm tra trước khi dùng lại.
- **Response body không được đóng.** Apache HttpClient: không consume hết entity thì kết nối không trả về pool. Pool cạn dần theo thời gian, biểu hiện giống memory leak nhưng thực ra là connection leak. Kèm theo là `CLOSE_WAIT` tăng.
- **DNS TTL.** JVM cache DNS. `networkaddress.cache.ttl` mặc định là **30 giây**. Cache vĩnh viễn (`-1`) chỉ xảy ra khi có Security Manager, thứ không bật được nữa từ JDK 24 ([JEP 486](https://openjdk.org/jeps/486)), hoặc khi ai đó đặt tay trong `java.security`. Với downstream đứng sau load balancer đổi IP, cache vĩnh viễn nghĩa là bạn gọi mãi vào IP chết.

### Cascading failure: chuỗi sự kiện

```
Downstream chậm từ 40ms → 2s
   ↓
Connection pool (200) cạn trong ~0,04s ở tải 5.000 req/s
   ↓
connection-request-timeout 3 phút → business thread ĐỨNG CHỜ
   ↓
Thread pool (200) cạn
   ↓
Accept queue của chính bạn đầy
   ↓
Client CỦA BẠN timeout → RETRY
   ↓
Tải tăng gấp đôi → downstream càng chậm
   ↓
Sập dây chuyền
```

Bốn chốt chặn, theo thứ tự hiệu quả:

1. **`connection-request-timeout` ngắn** (100-500ms). Chốt rẻ nhất và hiệu quả nhất. Nó biến "chờ mãi" thành "fail nhanh".
2. **Deadline tổng cho mỗi lời gọi**, và **timeout phải giảm dần khi đi sâu vào chuỗi gọi** (timeout budget). Nếu API của bạn có SLA 1s mà bạn cho downstream 10s, timeout của bạn vô nghĩa.
3. **Circuit breaker** — ngừng gọi hẳn khi tỉ lệ lỗi vượt ngưỡng, cho downstream thời gian hồi phục.
4. **Retry có kiểm soát**: budget (ví dụ tối đa 10% tổng request), exponential backoff + jitter, và **chỉ retry thao tác idempotent**. Retry không giới hạn là cách biến một sự cố nhỏ thành outage.

---

## E7. Ma trận timeout

Mặc định của thư viện Java thường là vô hạn hoặc dài tới mức vô dụng. Đây là danh sách cần rà:

| Tầng | Timeout | Mặc định điển hình | Nên đặt (service nội bộ) |
|---|---|---|---|
| DNS | resolve timeout + `networkaddress.cache.ttl` | 30s / cache lâu | TTL 30-60s |
| Pool | **`connection-request-timeout`** | **3 phút** (HttpClient 5) | 100-500ms |
| TCP | `connect-timeout` | 3 phút (HttpClient 5); ∞ (`java.net.Socket`, `java.net.http`) | 200-500ms |
| TLS | handshake timeout | thường gộp vào connect | |
| Socket | `read-timeout` (`SO_TIMEOUT`) | ∞ | ~p99,9 của downstream |
| Ứng dụng | **deadline tổng** | **không có** | Từ SLA, giảm dần theo độ sâu |
| Keep-alive | idle timeout của client | 60s | **< keep-alive của server** |
| TCP | `SO_KEEPALIVE` + `tcp_keepalive_time` | tắt / 7200s | Bật, 30-60s nếu qua NAT/LB |

> **`HttpRequest.timeout()` của `java.net.http` trên JDK 21 không phải deadline tổng.** Nó dừng khi nhận xong header; body nhỏ giọt vẫn chạy tiếp. Các JDK mới đã đổi cách cài đặt để tính cả body ([JDK-8208693](https://bugs.openjdk.org/browse/JDK-8208693), tích hợp 12/2025). Trên JDK 21, dùng `sendAsync(...)` kèm `future.get(1, SECONDS)` rồi hủy.

> **`SO_KEEPALIVE` đáng chú ý riêng.** Mặc định TCP không phát hiện được bên kia biến mất (mất điện, rớt mạng) — socket ở `ESTABLISHED` vĩnh viễn. Nếu bật keepalive của Linux thì mặc định `tcp_keepalive_time=7200` giây, tức **2 tiếng**. Trong khi NAT và load balancer thường xoá kết nối im lặng sớm hơn nhiều; tra con số của nhà cung cấp bạn dùng. Kết quả: pool giữ đầy kết nối chết. Đặt `tcp_keepalive_time` xuống 60s, hoặc dùng application-level ping (HTTP/2 PING, gRPC keepalive).

---

## E8. Công cụ

| Câu hỏi | Công cụ |
|---|---|
| Accept queue có tràn không | `ss -lnt` (Recv-Q/Send-Q), <code>nstat -az &#124; grep ListenOverflow</code> |
| Kết nối đang ở trạng thái nào | `ss -tan state ...`, `ss -s` |
| Có mất gói / retransmit không | **`ss -tin`** (hiện `rtt`, `cwnd`, `retrans` từng kết nối) |
| Thống kê TCP toàn hệ thống | `nstat -az`, `netstat -s` |
| Gói bị drop ở đâu | `/proc/net/softnet_stat`, `ethtool -S`, `dropwatch` |
| CPU dành cho mạng | `mpstat -P ALL 1` cột `%soft` |
| Conntrack đầy chưa | `/proc/sys/net/netfilter/nf_conntrack_count` vs `_max` |
| Latency thật của từng gói | `tcpdump -i any -w out.pcap`, đọc bằng Wireshark |
| Java thread đang chờ mạng | JFR `jdk.SocketRead`/`jdk.SocketWrite`, async-profiler `-e wall` |
| Kết nối leak | `ss -tanp` + <code>lsof -p &lt;pid&gt; &#124; grep TCP</code>, đếm `CLOSE_WAIT` |
| Đo băng thông/latency thật | `iperf3`, `sockperf`, `ping -i 0.01` |

**JFR có event mạng sẵn** mà ít người bật: `jdk.SocketRead` và `jdk.SocketWrite` ghi lại địa chỉ đích, số byte, và thời gian. Với threshold 10ms, nó chỉ ra ngay downstream nào chậm mà không cần APM.

```
-XX:StartFlightRecording=settings=profile,+jdk.SocketRead#threshold=10ms
```

---

## Case production

### GitHub: gói tin trễ 100 ms vì một lệnh đọc file thống kê

**Bối cảnh.** GitHub chạy phần lớn dịch vụ trên Kubernetes. Một số dịch vụ có độ trễ lẻ tẻ trên 100 ms mà ứng dụng không giải thích được. MySQL ghi nhận truy vấn mất vài mili giây, phía gọi lại thấy hơn 100 ms.

**Triệu chứng.** Chỉ xảy ra khi có một node Kubernetes tham gia, và chỉ trên một số node "xấu".

**Cách truy nguyên.** Đây là phần đáng học nhất: mỗi bước bỏ đi một lớp.

| Bước | Bỏ đi | Kết quả |
|---|---|---|
| 1 | HTTP và ứng dụng: chỉ gửi gói SYN bằng `hping3` | Vẫn trễ |
| 2 | NAT và iptables: gọi thẳng IP trong overlay | Vẫn trễ |
| 3 | TCP: dùng ICMP | Vẫn trễ |
| 4 | Overlay: hai máy ping thẳng nhau | Vẫn trễ |
| 5 | Đổi chiều gửi | Lỗi nằm ở phía **nhận** của node xấu |

Sau đó họ dùng `bcc` xem tiến trình nào đang chạy trên core lúc gói được xử lý. Ngay trước mỗi đợt trễ luôn là `cadvisor`, rồi `ksoftirqd` xử lý dồn.

**Cơ chế.** cAdvisor đọc `memory.stat` của cgroup. Trên kernel 4.9 của họ, lệnh đọc này có lúc mất hơn 100 ms, vì kernel phải duyệt qua rất nhiều cgroup "ma": container đã xóa nhưng phần cache tính cho nó (dentry, inode) chưa được thu hồi. Trong lúc kernel bận trên core đó, gói tin của core đó nằm chờ trong NIC.

**Cách xử lý.** Kernel từ 4.19 đọc `memory.stat` nhanh hơn nên hết lỗi. Trong lúc nâng cấp, họ tự phát hiện node bị trễ rồi rút tải và khởi động lại.

**Áp vào hệ thống của bạn.**

- Trên node nghi ngờ: `time cat /sys/fs/cgroup/memory.stat > /dev/null` (cgroup v1: `/sys/fs/cgroup/memory/memory.stat`). GitHub đo được 153 ms trên node xấu.
- `ps -eo comm,psr,pcpu | grep ksoftirqd`: một core có `ksoftirqd` bận hơn hẳn các core khác là dấu hiệu.
- Agent giám sát tốn CPU "nhưng máy còn dư" vẫn đáng xem. Nội bộ GitHub đã có người thấy cAdvisor tốn CPU bất thường mà bỏ qua.

**Giới hạn.** Nguyên nhân cụ thể thuộc về kernel cũ. Kiểu lỗi thì không: bất kỳ syscall nào giữ core lâu đều có thể làm trễ gói tin của tiến trình khác.

### Cloudflare: buffer nhận quá lớn làm kernel đứng hình

**Bối cảnh.** Một khách hàng báo thỉnh thoảng có request mất tới 30 giây. Hệ thống giám sát và NGINX không thấy gì.

**Triệu chứng.** Ping tới router phía trước server thì ổn định. Ping tới chính server có lần mất 1,8 giây. `tcpdump` cho thấy gói đã tới, nhưng kernel hơn 1 giây sau mới trả lời.

**Cơ chế.** Dùng SystemTap, họ lần từ `net_rx_action` (có lần chạy 23 ms) tới hàm `tcp_collapse`, tối đa 21 ms. Buffer nhận tính cả phần dữ liệu quản lý đi kèm mỗi gói. Nhiều gói nhỏ làm phần đó chiếm chỗ, và khi thiếu bộ nhớ kernel phải gộp gói lại, rất giống GC. Buffer càng lớn thì gộp càng lâu; mức tối đa của họ là 32 MiB.

**Cách xử lý.** Hạ mức tối đa của `tcp_rmem` xuống 2 MiB thì `tcp_collapse` còn tối đa 3 ms. Họ chọn **4 MiB** để không hại throughput của kết nối có RTT dài.

**Áp vào hệ thống của bạn.**

- `sysctl net.ipv4.tcp_rmem`. Mặc định của kernel cho mức tối đa là từ 128 KB tới 32 MB tùy RAM. Nếu ai đó đã tăng nó theo một bài "tuning Linux" trên mạng, hãy hỏi lý do.
- `nstat -az TcpExtTCPRcvCollapsed`: số này tăng nhanh cùng lúc với độ trễ là đáng xem.
- Tính BDP trước khi tăng buffer: 1 Gbps với RTT 20 ms chỉ cần 2,5 MB.

**Giới hạn.** Bài không ghi năm kernel cụ thể và đã khá cũ; con số mili giây không chuyển sang máy bạn được. Bài học là buffer lớn hơn không miễn phí.

---

## Nguồn tham khảo

Truy cập ngày 2026-12-29.

**Case**

- GitHub, [Debugging network stalls on Kubernetes](https://github.blog/engineering/debugging-network-stalls-on-kubernetes/)
- Cloudflare, [The story of one latency spike](https://blog.cloudflare.com/the-story-of-one-latency-spike/)
- Cloudflare, [SYN packet handling in the wild](https://blog.cloudflare.com/syn-packet-handling-in-the-wild/) (SYN queue, accept queue, SYN cookie)

**Kernel**

- Linux, [IP Sysctl](https://docs.kernel.org/networking/ip-sysctl.html)
- Mã nguồn Linux, [`tcp_conn_request()`](https://github.com/torvalds/linux/blob/master/net/ipv4/tcp_input.c) (điều kiện bỏ SYN) và [`inet_connection_sock.h`](https://github.com/torvalds/linux/blob/master/include/net/inet_connection_sock.h) (giới hạn queue)
- [RFC 6928](https://www.rfc-editor.org/rfc/rfc6928) (initial window 10 gói)

**Thư viện**

- [Spring Cloud OpenFeign](https://docs.spring.io/spring-cloud-openfeign/reference/spring-cloud-openfeign.html), Apache HttpClient 5: [`RequestConfig`](https://github.com/apache/httpcomponents-client/blob/master/httpclient5/src/main/java/org/apache/hc/client5/http/config/RequestConfig.java), [`ConnectionConfig`](https://github.com/apache/httpcomponents-client/blob/master/httpclient5/src/main/java/org/apache/hc/client5/http/config/ConnectionConfig.java)
- [Tomcat 11 HTTP Connector](https://tomcat.apache.org/tomcat-11.0-doc/config/http.html), Netty [`NetUtil`](https://github.com/netty/netty/blob/4.1/common/src/main/java/io/netty/util/NetUtil.java)
- JDK 21, [Networking Properties](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/doc-files/net-properties.html)

---

[⌂ Mục lục](README.md) · [← Phần 4 — I/O và storage](04-io.md) · [Phần 6 — Phương pháp đo →](06-phuong-phap-do.md)
