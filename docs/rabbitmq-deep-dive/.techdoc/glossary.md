# Glossary (canonical)

Source of truth for terminology. Phase 6 uses this file to detect drift.
Quy tắc chung: thuật ngữ giữ tiếng Anh, viết thường giữa câu (tên sản phẩm viết hoa: RabbitMQ, Kafka, Pulsar, NATS, Redis, SQS, SNS). Giải thích bằng tiếng Việt ở lần xuất hiện đầu tiên mỗi chương, link về phụ lục A.
Chỉ liệt kê "Không dùng" với biến thể đặc trưng, không cấm từ tiếng Việt thông dụng dễ trùng chuỗi.
Tên phiên bản: "RabbitMQ 4.3", "Kafka 4.2" — không viết "v4.3", "RMQ".

## broker
**Dùng**: broker (message broker)
**Không dùng**: "môi giới tin nhắn"
**Định nghĩa**: Tiến trình trung gian nhận message từ producer, lưu giữ và giao cho consumer. RabbitMQ, Kafka, Pulsar đều là broker nhưng với mô hình dữ liệu khác nhau.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: node (một broker RabbitMQ có thể là cluster nhiều node)

## message
**Dùng**: message
**Không dùng**: "tin nhắn", "thông điệp"
**Định nghĩa**: Đơn vị dữ liệu đi qua broker, gồm body (bytes) và properties/headers.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: event (một loại message mang ý nghĩa "điều đã xảy ra"), record (thuật ngữ Kafka)

## producer / publisher
**Dùng**: publisher khi nói về AMQP/RabbitMQ; producer khi nói chung hoặc về Kafka
**Định nghĩa**: Ứng dụng gửi message vào broker.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: —

## consumer
**Dùng**: consumer
**Không dùng**: "người tiêu thụ"
**Định nghĩa**: Ứng dụng nhận message. Trong AMQP 0-9-1, consumer là một subscription đăng ký bằng `basic.consume` trên một channel, không phải một process.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: consumer instance/worker (một process có thể có nhiều consumer)

## queue model / log model
**Dùng**: "mô hình queue" và "mô hình log"
**Định nghĩa**: Queue: consume là lấy message ra khỏi broker, mỗi message có trạng thái riêng (ready/unacked). Log: message được append và giữ lại theo retention; consumer chỉ dịch offset, nhiều consumer đọc độc lập.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: queue (cấu trúc cụ thể trong RabbitMQ — stream của RabbitMQ thuộc mô hình log dù được khai báo như một queue)

## smart broker / dumb consumer
**Dùng**: "smart broker" (để trong ngoặc kép lần đầu, ghi rõ là cách nói phổ biến)
**Định nghĩa**: Cách mô tả phổ biến: broker gánh định tuyến và theo dõi trạng thái từng message (RabbitMQ), đối lập với broker chỉ lưu log còn consumer tự quản lý vị trí đọc (Kafka).
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: —

## node
**Dùng**: node
**Định nghĩa**: Một instance RabbitMQ (một Erlang VM). Cluster gồm nhiều node chia sẻ metadata.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: replica (bản sao của một queue trên một node)

## cluster
**Dùng**: cluster
**Định nghĩa**: Tập node RabbitMQ chia sẻ metadata (user, vhost, exchange, binding, queue definition) qua metadata store. Message không tự nhân bản giữa node trừ khi queue là quorum queue hoặc stream.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: federation (liên kết lỏng giữa các cluster độc lập)

## virtual host
**Dùng**: virtual host; viết tắt vhost sau lần đầu
**Định nghĩa**: Namespace logic trong một cluster: mỗi vhost có exchange, queue, binding, permission riêng.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: cluster riêng (vhost vẫn dùng chung tài nguyên và alarm của cluster)

## connection
**Dùng**: connection
**Định nghĩa**: Một kết nối TCP (thường kèm TLS) giữa client và node, sống lâu.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: channel

## channel
**Dùng**: channel
**Định nghĩa**: Kết nối logic được multiplex trên một connection trong AMQP 0-9-1. Mọi thao tác (publish, consume, ack) diễn ra trên channel. Lỗi ở mức channel đóng channel, không đóng connection.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: session/link (khái niệm tương ứng trong AMQP 1.0)

## exchange
**Dùng**: exchange
**Không dùng**: "bộ trao đổi", "sàn giao dịch"
**Định nghĩa**: Đối tượng nhận message từ publisher và quyết định chuyển tới queue nào dựa trên loại exchange, routing key/headers và binding. Exchange không lưu message.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: queue

## exchange type
**Dùng**: tên gốc: default, direct, fanout, topic, headers, `x-local-random`, `x-consistent-hash`
**Định nghĩa**: Thuật toán định tuyến của exchange.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: —

## binding
**Dùng**: binding
**Định nghĩa**: Quy tắc nối exchange với queue (hoặc exchange khác), kèm binding key/arguments dùng để khớp message.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: subscription (khái niệm phía consumer)

## routing key
**Dùng**: routing key
**Định nghĩa**: Chuỗi (tối đa 255 byte) publisher gắn vào message; exchange dùng nó để khớp với binding key.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: binding key (mẫu phía binding, có thể chứa wildcard `*`, `#`), partition key của Kafka

## topology
**Dùng**: topology
**Định nghĩa**: Tập exchange, queue, binding, policy của một hệ thống — "hình dạng" đường đi của message.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: cluster topology (bố trí node)

## alternate exchange
**Dùng**: alternate exchange (AE)
**Định nghĩa**: Exchange dự phòng nhận message mà exchange chính không định tuyến được.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: dead letter exchange (nhận message bị loại khỏi queue, không phải message không route được)

## unroutable message
**Dùng**: unroutable message ("message không định tuyến được")
**Định nghĩa**: Message mà exchange không khớp với binding nào; bị bỏ, trả về qua `basic.return` (khi `mandatory`) hoặc chuyển tới alternate exchange.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: dead-lettered message

## policy
**Dùng**: policy; operator policy
**Định nghĩa**: Cấu hình áp vào queue/exchange theo pattern tên, thay đổi được lúc chạy mà không phải khai báo lại. Operator policy do người vận hành đặt để giới hạn.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: queue argument (`x-...`, cố định khi khai báo)

## queue argument
**Dùng**: queue argument (ví dụ `x-queue-type`)
**Định nghĩa**: Tham số truyền lúc khai báo queue; không đổi được nếu không xoá queue.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: policy

## classic queue
**Dùng**: classic queue
**Định nghĩa**: Loại queue gốc của RabbitMQ, không nhân bản (từ 4.0), lưu trên một node.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: classic mirrored queue (đã bị bỏ ở 4.0)

## quorum queue
**Dùng**: quorum queue
**Không dùng**: "hàng đợi đồng thuận"
**Định nghĩa**: Queue nhân bản dựa trên Raft (thư viện Ra), confirm khi đa số replica đã ghi. Lựa chọn mặc định cho dữ liệu không được mất.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: stream (cũng nhân bản nhưng là mô hình log)

## stream
**Dùng**: stream (RabbitMQ Stream); super stream
**Định nghĩa**: Loại queue append-only, consume không phá huỷ, đọc theo offset, có retention. Super stream là một stream logic gồm nhiều partition stream.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: Kafka topic (super stream ≈ topic, stream ≈ partition), Redis Streams (sản phẩm khác)

## replica
**Dùng**: replica; leader; follower
**Định nghĩa**: Bản sao của một quorum queue/stream trên một node. Leader nhận ghi, follower sao chép.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: node

## Raft
**Dùng**: Raft
**Định nghĩa**: Thuật toán đồng thuận: một thao tác được commit khi đa số thành viên đã ghi log. RabbitMQ dùng Raft cho quorum queue (qua thư viện Ra) và metadata store Khepri.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: —

## Khepri
**Dùng**: Khepri
**Định nghĩa**: Metadata store dựa trên Raft. Là metadata store duy nhất từ RabbitMQ 4.3, thay cho Mnesia.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: Mnesia (store cũ, đã bị bỏ)

## durable / persistent
**Dùng**: durable (cho queue/exchange); persistent (cho message, `delivery_mode=2`)
**Định nghĩa**: Durable queue sống sót qua restart; persistent message được ghi đĩa. Hai thuộc tính độc lập.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: replicated (durable không có nghĩa là có bản sao ở node khác)

## publisher confirm
**Dùng**: publisher confirm
**Không dùng**: "xác nhận nhà xuất bản"
**Định nghĩa**: Cơ chế broker gửi `basic.ack`/`basic.nack` cho publisher khi đã nhận trách nhiệm với message.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: consumer ack (chiều ngược lại), transaction (`tx`)

## consumer acknowledgement
**Dùng**: ack; nack; reject; "manual ack" / "automatic ack"
**Định nghĩa**: Consumer báo broker đã xử lý xong (ack) hoặc thất bại (nack/reject, có hoặc không requeue). Automatic ack: broker coi message đã xong ngay khi gửi đi.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: `AcknowledgeMode.AUTO` của Spring (container tự ack *sau khi* listener chạy xong — vẫn là manual ack ở mức AMQP)

## requeue
**Dùng**: requeue
**Định nghĩa**: Đưa message đã giao trở lại queue để giao lại.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: retry (chiến lược tổng thể, có thể dùng requeue hoặc topology riêng)

## redelivery
**Dùng**: redelivery; cờ `redelivered`
**Định nghĩa**: Message được giao lại sau khi chưa được ack (consumer chết, nack requeue). Cờ `redelivered=true` báo khả năng đã được xử lý một phần.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: duplicate do publisher gửi lại

## delivery guarantee
**Dùng**: at-most-once, at-least-once, exactly-once (giữ nguyên tiếng Anh)
**Định nghĩa**: Mức bảo đảm số lần message được xử lý. RabbitMQ cung cấp at-least-once; exactly-once chỉ đạt được ở mức xử lý nhờ idempotency.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: effectively-once (thuật ngữ của stream dedup)

## idempotency
**Dùng**: idempotency; idempotent consumer
**Không dùng**: "tính lũy đẳng"
**Định nghĩa**: Tính chất xử lý cùng một message nhiều lần cho cùng kết quả như một lần.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: deduplication (một cách đạt idempotency)

## transactional outbox
**Dùng**: transactional outbox (gọi tắt outbox)
**Định nghĩa**: Ghi message vào bảng outbox trong cùng transaction DB với thay đổi nghiệp vụ, rồi một tiến trình riêng publish sang broker. Giải bài toán dual-write.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: CDC (một cách đọc bảng outbox)

## dual-write
**Dùng**: dual-write
**Định nghĩa**: Ghi vào hai hệ thống (DB và broker) mà không có transaction chung, dẫn tới khả năng một bên thành công, một bên thất bại.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: —

## prefetch
**Dùng**: prefetch (prefetch count, `basic.qos`)
**Không dùng**: "tìm nạp trước"
**Định nghĩa**: Số message tối đa đã giao nhưng chưa ack mà một consumer được giữ.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: batch size (prefetch không gom message thành lô)

## competing consumers
**Dùng**: competing consumers
**Định nghĩa**: Nhiều consumer cùng đọc một queue, mỗi message chỉ tới một consumer.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: fan-out (mỗi consumer nhận bản riêng)

## single active consumer
**Dùng**: single active consumer (SAC)
**Định nghĩa**: Chế độ queue chỉ giao cho một consumer tại một thời điểm, các consumer khác đứng chờ thay thế.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: exclusive consumer (không có cơ chế chuyển giao, quorum queue không hỗ trợ)

## consumer priority
**Dùng**: consumer priority (`x-priority`)
**Định nghĩa**: Ưu tiên giao message cho consumer có priority cao khi nó còn chỗ prefetch.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: message priority / priority queue

## consumer timeout
**Dùng**: consumer timeout (delivery acknowledgement timeout)
**Định nghĩa**: Thời hạn tối đa từ lúc giao tới lúc ack; quá hạn broker cancel consumer hoặc đóng channel.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: TTL (thời hạn message nằm trong queue)

## dead letter exchange
**Dùng**: dead letter exchange (DLX); dead-lettering; dead letter queue (DLQ)
**Không dùng**: "thư chết"
**Định nghĩa**: Exchange nhận message bị loại khỏi queue vì rejected, expired, maxlen hoặc delivery_limit. DLQ là queue bind vào DLX.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: alternate exchange

## TTL
**Dùng**: TTL (message TTL, queue TTL)
**Định nghĩa**: Thời gian sống: message TTL giới hạn thời gian message nằm trong queue; queue TTL (`x-expires`) xoá queue không dùng.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: consumer timeout

## delivery limit
**Dùng**: delivery limit (`x-delivery-limit`)
**Định nghĩa**: Số lần giao thất bại tối đa của quorum queue trước khi message bị dead-letter hoặc bỏ. Mặc định 20 từ 4.0.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: retry count phía client

## poison message
**Dùng**: poison message
**Định nghĩa**: Message luôn làm consumer thất bại; nếu requeue vô hạn sẽ chặn hoặc làm nóng hệ thống.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: transient failure (lỗi tạm thời, retry có thể thành công)

## parking-lot queue
**Dùng**: parking-lot queue
**Định nghĩa**: Queue cuối của chuỗi retry, giữ message cần người can thiệp; không có consumer tự động.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: DLQ (DLQ có thể là bước trung gian của retry)

## length limit
**Dùng**: length limit (`x-max-length`, `x-max-length-bytes`); overflow behaviour (`drop-head`, `reject-publish`, `reject-publish-dlx`)
**Định nghĩa**: Giới hạn số/byte message ready trong queue và hành vi khi tràn.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: memory alarm (giới hạn toàn node)

## flow control
**Dùng**: flow control; credit-based flow control; trạng thái `flow`
**Định nghĩa**: Cơ chế nội bộ làm chậm connection publish khi process phía sau không theo kịp.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: resource alarm (chặn hẳn publish toàn cluster)

## backpressure
**Dùng**: backpressure
**Không dùng**: "áp lực ngược", "back-pressure"
**Định nghĩa**: Tín hiệu từ phía nhận buộc phía gửi chậm lại khi không theo kịp.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: rate limiting (giới hạn theo chính sách, không theo năng lực)

## resource alarm
**Dùng**: memory alarm; disk alarm; "resource alarm" khi nói chung
**Định nghĩa**: Trạng thái node vượt memory high watermark hoặc dưới disk free limit; toàn cluster chặn connection publish.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: flow control

## memory high watermark
**Dùng**: memory high watermark (`vm_memory_high_watermark`)
**Định nghĩa**: Ngưỡng bộ nhớ mà vượt qua thì kích hoạt memory alarm. Mặc định 0.6 RAM.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: —

## claim-check
**Dùng**: claim-check (pattern)
**Định nghĩa**: Lưu payload lớn ở object storage, message chỉ mang tham chiếu.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: —

## network partition
**Dùng**: network partition
**Định nghĩa**: Mạng giữa các node bị chia cắt, mỗi phía không thấy phía kia.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: partition của Kafka (đơn vị chia dữ liệu)

## partition (Kafka)
**Dùng**: partition (luôn kèm ngữ cảnh "partition của Kafka" hoặc "partition stream" để tránh nhầm với network partition)
**Định nghĩa**: Đơn vị chia dữ liệu và song song trong Kafka; một log có thứ tự.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: network partition

## feature flag
**Dùng**: feature flag
**Định nghĩa**: Cờ bật tính năng ở mức cluster; mọi stable feature flag phải bật trước khi nâng cấp.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: deprecated feature

## federation / shovel
**Dùng**: federation (exchange federation, queue federation); shovel
**Định nghĩa**: Federation liên kết lỏng các broker để chuyển message theo nhu cầu; shovel là bơm message một chiều từ nguồn tới đích. Cả hai bất đồng bộ, hợp với WAN.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: clustering

## blue-green deployment
**Dùng**: blue-green
**Định nghĩa**: Dựng cluster mới song song, chuyển traffic sang rồi bỏ cluster cũ.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: rolling upgrade (nâng cấp từng node trong cùng cluster)

## consumer group (Kafka)
**Dùng**: consumer group
**Định nghĩa**: Nhóm consumer Kafka chia partition: mỗi partition chỉ được một consumer trong group đọc.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: share group, competing consumers

## share group (Kafka)
**Dùng**: share group (Kafka share groups, KIP-932)
**Định nghĩa**: Cơ chế Kafka (production-ready từ 4.2) cho nhiều consumer cùng đọc một partition với ack từng record.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: consumer group

## head-of-line blocking
**Dùng**: head-of-line blocking
**Định nghĩa**: Một phần tử chậm hoặc lỗi ở đầu hàng chặn mọi phần tử phía sau.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: —

## visibility timeout
**Dùng**: visibility timeout
**Định nghĩa**: Cơ chế SQS: message nhận về bị ẩn trong một khoảng thời gian; nếu consumer không xoá, message hiện lại.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: consumer timeout của RabbitMQ (gần tương đương về mục đích)

## fan-out
**Dùng**: fan-out
**Định nghĩa**: Một message tới nhiều đích, mỗi đích nhận bản riêng.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: fanout exchange (một cách cụ thể để fan-out)

## multi-tenancy
**Dùng**: multi-tenancy; tenant
**Định nghĩa**: Nhiều khách hàng/đội dùng chung hạ tầng với cách ly logic.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: —

## command / event
**Dùng**: command; event
**Định nghĩa**: Command là yêu cầu "làm X", gửi tới đúng một bên xử lý. Event là thông báo "X đã xảy ra", bất kỳ ai quan tâm đều có thể nhận.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: message (khái niệm chung)

## request-reply
**Dùng**: request-reply; RPC (khi nói về gọi đồng bộ qua broker)
**Định nghĩa**: Gửi request kèm `reply_to` và `correlation_id`, chờ reply.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: —

## direct reply-to
**Dùng**: direct reply-to (`amq.rabbitmq.reply-to`)
**Định nghĩa**: Pseudo-queue cho phép nhận reply mà không cần khai báo queue reply.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: exclusive reply queue

## correlation id
**Dùng**: correlation id (property `correlation_id`)
**Định nghĩa**: Định danh gắn reply với request tương ứng.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: message id

## MQTT QoS
**Dùng**: QoS 0, QoS 1, QoS 2
**Định nghĩa**: Mức bảo đảm giao của MQTT: tối đa một lần / ít nhất một lần / đúng một lần. RabbitMQ hỗ trợ QoS 0 và 1.
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: AMQP prefetch (`basic.qos`)

## retained message
**Dùng**: retained message
**Định nghĩa**: Message MQTT broker giữ lại cho topic để giao ngay cho subscriber mới.
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: persistent message

## consistent hash exchange
**Dùng**: consistent hash exchange (`x-consistent-hash`)
**Định nghĩa**: Exchange (plugin đi kèm) phân phối message vào các queue theo hash của routing key/header/property, theo trọng số binding.
**Lần đầu xuất hiện**: chương 14
**Dễ nhầm với**: partitioner của Kafka (Kafka gán key→partition ổn định; consistent hash exchange không ổn định khi topology đổi)

## offset
**Dùng**: offset
**Định nghĩa**: Vị trí của message trong log/stream; consumer lưu offset để đọc tiếp.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: delivery tag (định danh giao trên channel)

## retention
**Dùng**: retention
**Định nghĩa**: Chính sách giữ dữ liệu của log/stream theo thời gian hoặc kích thước.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: TTL (áp lên message trong queue)

## log compaction
**Dùng**: log compaction
**Định nghĩa**: Kafka giữ lại record mới nhất cho mỗi key, bỏ các bản cũ. RabbitMQ stream không có.
**Lần đầu xuất hiện**: chương 14
**Dễ nhầm với**: retention

## tiered storage
**Dùng**: tiered storage
**Định nghĩa**: Đẩy segment cũ của log sang object storage để giữ lâu với chi phí thấp.
**Lần đầu xuất hiện**: chương 14
**Dễ nhầm với**: —

## throughput / latency
**Dùng**: throughput; latency; p99
**Không dùng**: "thông lượng"
**Định nghĩa**: Throughput: số message (hoặc byte) xử lý mỗi giây. Latency: thời gian một message đi qua hệ thống.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: —

## load leveling
**Dùng**: load leveling
**Định nghĩa**: Dùng queue để hấp thụ đỉnh tải, consumer xử lý với tốc độ ổn định.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: load balancing

## shared subscription
**Dùng**: shared subscription (MQTT 5)
**Định nghĩa**: Nhiều client MQTT cùng subscribe `$share/<group>/<topic>`, mỗi message chỉ tới một client trong nhóm — competing consumers phía MQTT. RabbitMQ 4.3 chưa hỗ trợ.
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: competing consumers trên queue AMQP (RabbitMQ hỗ trợ)

## RPO / RTO
**Dùng**: RPO (recovery point objective), RTO (recovery time objective)
**Định nghĩa**: RPO là lượng dữ liệu tối đa có thể mất khi sự cố; RTO là thời gian hệ thống không phục vụ được.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: availability (RTO), durability (RPO)

## KRaft
**Dùng**: KRaft
**Định nghĩa**: Chế độ metadata dựa trên Raft của Kafka, thay ZooKeeper; là chế độ duy nhất từ Kafka 4.0.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: Khepri (metadata store dựa trên Raft của RabbitMQ)
