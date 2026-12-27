# Glossary (canonical)

Source of truth for terminology. Phase 6 uses this file to detect drift.
Quy tắc chung: thuật ngữ giữ tiếng Anh, viết thường giữa câu, trừ tên riêng của kiến trúc/nguyên lý (Clean Architecture, Hexagonal Architecture, Dependency Rule, Conway's Law…). Giải thích bằng tiếng Việt ở lần xuất hiện đầu tiên trong mỗi chương, link về phụ lục A.
"Không dùng" chỉ liệt kê biến thể dịch đặc trưng — không cấm từ tiếng Việt thông dụng dễ trùng chuỗi.

---

## architecture
**Dùng**: "kiến trúc" (từ thông dụng, được dịch)
**Định nghĩa**: Hình dạng của hệ thống — cách chia thành component, cách sắp xếp component và cách chúng giao tiếp — được chọn để giữ chi phí phát triển, triển khai, vận hành và bảo trì ở mức thấp trong suốt vòng đời hệ thống.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: design (thiết kế chi tiết) — không có ranh giới cứng; kiến trúc là phần quyết định mà sai thì đắt nhất

## policy
**Dùng**: policy
**Không dùng**: "chính sách nghiệp vụ"
**Định nghĩa**: Quy tắc và thủ tục nghiệp vụ — phần mang giá trị thật của hệ thống, tồn tại kể cả khi không có máy tính.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: business logic nói chung — policy có "level"; không phải mọi logic đều cùng level

## detail
**Dùng**: detail
**Định nghĩa**: Những thứ cần để người, hệ thống khác hoặc lập trình viên giao tiếp với policy nhưng không ảnh hưởng hành vi nghiệp vụ: database, web, framework, message broker, thiết bị I/O.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: "không quan trọng" — detail vẫn quan trọng về vận hành; "detail" chỉ nói về hướng phụ thuộc

## level
**Dùng**: level (của policy)
**Định nghĩa**: Khoảng cách của một policy tới input và output của hệ thống. Càng xa I/O càng cao level, càng ít thay đổi vì lý do kỹ thuật.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: layer — layer là cách tổ chức code; level là thuộc tính của policy

## Dependency Rule
**Dùng**: Dependency Rule (viết hoa)
**Không dùng**: "quy tắc phụ thuộc", "luật phụ thuộc"
**Định nghĩa**: Source-code dependency chỉ được hướng vào policy level cao hơn; code ở vòng trong không được nhắc tên bất kỳ thứ gì ở vòng ngoài.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: DIP (Dependency Inversion Principle, mức class) — DIP là kỹ thuật để thực thi Dependency Rule

## source-code dependency
**Dùng**: source-code dependency (hoặc "compile-time dependency")
**Định nghĩa**: Quan hệ "A nhắc tên B trong code" — A phải biết B để compile.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: flow of control — luồng chạy lúc runtime, có thể ngược chiều source-code dependency

## flow of control
**Dùng**: flow of control
**Định nghĩa**: Thứ tự các lời gọi lúc runtime (controller → use case → DB).
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: source-code dependency

## boundary
**Dùng**: boundary; "ranh giới" được dùng khi nói chung
**Định nghĩa**: Đường phân tách giữa policy và detail (hoặc giữa hai policy khác level), được hiện thực bằng interface do phía policy sở hữu cộng với dữ liệu đơn giản đi qua.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: layer (một boundary có thể chạy giữa hai layer, nhưng có layer không có boundary thật); bounded context (ranh giới mô hình nghiệp vụ, chương 10)

## component
**Dùng**: component
**Định nghĩa**: Đơn vị triển khai/release nhỏ nhất (JAR, module, package có ranh giới được enforce).
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: class; service (component có thể chạy chung process)

## component principles
**Dùng**: tên viết tắt REP, CCP, CRP (cohesion) và ADP, SDP, SAP (coupling); tên đầy đủ ở lần đầu
**Định nghĩa**: REP — Reuse/Release Equivalence; CCP — Common Closure; CRP — Common Reuse; ADP — Acyclic Dependencies; SDP — Stable Dependencies; SAP — Stable Abstractions.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: SOLID (mức class)

## instability
**Dùng**: instability (I)
**Không dùng**: "độ bất ổn định"
**Định nghĩa**: I = Ce / (Ca + Ce), với Ca là số phụ thuộc đi vào (fan-in), Ce là số phụ thuộc đi ra (fan-out). I = 0: rất ổn định (khó đổi); I = 1: rất bất ổn định (dễ đổi).
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: "hay lỗi" — instability chỉ đo hướng phụ thuộc, không đo chất lượng

## abstractness
**Dùng**: abstractness (A)
**Định nghĩa**: A = Na / Nc — tỷ lệ abstract class/interface trên tổng số class của component.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: abstraction (khái niệm thiết kế chung)

## distance from the main sequence
**Dùng**: distance from the main sequence (D), định nghĩa D = |A + I − 1| trong khoảng 0..1
**Định nghĩa**: Khoảng cách của component tới đường A + I = 1. Bộ tài liệu này dùng D chuẩn hóa 0..1 (như sách *Clean Architecture* và JDepend); một số nguồn gọi bản này là D' và chia thêm √2.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: —

## zone of pain
**Dùng**: zone of pain
**Định nghĩa**: Vùng gần (A=0, I=0): component cụ thể và rất ổn định — nhiều thứ phụ thuộc vào nó nên khó đổi, nhưng không có abstraction để mở rộng. Metric không thấy tần suất sửa; component ở vùng này chỉ thật sự "đau" khi còn hay phải sửa (ví dụ schema DB dùng chung).
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: zone of uselessness (gần A=1, I=1: abstraction không ai dùng)

## entity
**Dùng**: entity
**Không dùng**: "thực thể nghiệp vụ"
**Định nghĩa**: Trong Clean Architecture: object chứa enterprise business rules — rule cốt lõi, tồn tại độc lập với ứng dụng cụ thể.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: JPA `@Entity` (lớp ánh xạ bảng — detail của persistence); entity theo DDD (object có identity)

## enterprise business rules
**Dùng**: enterprise business rules (rule nghiệp vụ cốt lõi)
**Định nghĩa**: Rule đúng với doanh nghiệp bất kể có ứng dụng nào, ví dụ "một bác sĩ không thể có hai lịch hẹn chồng giờ".
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: application business rules

## application business rules
**Dùng**: application business rules
**Định nghĩa**: Rule chỉ có nghĩa trong một ứng dụng cụ thể — thứ tự các bước của một use case, ví dụ "đặt lịch xong thì giữ chỗ 15 phút chờ thanh toán".
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: enterprise business rules

## use case
**Dùng**: use case
**Không dùng**: "ca sử dụng", "trường hợp sử dụng"
**Định nghĩa**: Một hành động mà hệ thống thực hiện cho actor, chứa application business rules và điều phối entity. Trong code thường là một interactor.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: service class kiểu layered (gom nhiều use case, thường biết cả DB lẫn web)

## interactor
**Dùng**: interactor
**Định nghĩa**: Class hiện thực một use case, nhận request model qua input port, gọi entity và output port.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: application service (tên DDD/Onion cho vai trò tương tự)

## port
**Dùng**: port; "input port" / "output port" khi nói theo Clean, "driving port" / "driven port" khi nói theo Hexagonal
**Không dùng**: "cổng giao tiếp"
**Định nghĩa**: Interface do lõi ứng dụng sở hữu, định nghĩa một cuộc hội thoại có mục đích với thế giới ngoài.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: network port; adapter (bên hiện thực/gọi port)

## adapter
**Dùng**: adapter; "driving adapter" (primary) / "driven adapter" (secondary)
**Không dùng**: "bộ chuyển đổi", "bộ chuyển tiếp"
**Định nghĩa**: Code chuyển đổi giữa giao thức của lõi và một công nghệ cụ thể (HTTP, JPA, Kafka, SDK cổng thanh toán).
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: Adapter pattern GoF (cùng ý tưởng, nhưng ở đây là vai trò kiến trúc)

## presenter
**Dùng**: presenter
**Định nghĩa**: Adapter phía output, chuyển response model của use case thành view model cho một kênh hiển thị cụ thể.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: controller (phía input)

## request model / response model
**Dùng**: request model, response model
**Định nghĩa**: Cấu trúc dữ liệu đơn giản đi qua boundary của use case; không chứa entity, không chứa kiểu của framework.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: DTO của web layer (có thể trùng hình dạng nhưng thuộc adapter)

## Clean Architecture
**Dùng**: Clean Architecture (viết hoa, không dịch)
**Không dùng**: "kiến trúc sạch"
**Định nghĩa**: Kiến trúc do Robert C. Martin tổng hợp (blog 2012, sách 2017): các vòng tròn đồng tâm entity → use case → interface adapter → framework & driver, ràng buộc bằng Dependency Rule.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: "code sạch" (Clean Code — mức hàm/class)

## Hexagonal Architecture
**Dùng**: Hexagonal Architecture, hoặc Ports & Adapters
**Không dùng**: "kiến trúc lục giác"
**Định nghĩa**: Kiến trúc của Alistair Cockburn (2005): ứng dụng giao tiếp với mọi actor ngoài qua port, mỗi port có một hoặc nhiều adapter; mục đích ban đầu là chạy và test ứng dụng không cần UI hay DB. Hình lục giác chỉ là công cụ vẽ.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: layered architecture (Hexagonal không có trên/dưới, chỉ có trong/ngoài)

## Onion Architecture
**Dùng**: Onion Architecture
**Không dùng**: "kiến trúc củ hành"
**Định nghĩa**: Kiến trúc của Jeffrey Palermo (2008): domain model ở tâm, các vòng domain service và application service bao quanh, infrastructure ở ngoài cùng; phụ thuộc hướng vào tâm.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: Clean Architecture (gần như trùng ý; Onion nhấn domain model, Clean nhấn use case)

## BCE
**Dùng**: BCE (Boundary–Control–Entity)
**Định nghĩa**: Cách chia object của Ivar Jacobson (OOSE, 1992): boundary giao tiếp với actor, control điều phối một use case, entity giữ dữ liệu và hành vi bền vững.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: boundary theo nghĩa Clean Architecture (ở BCE, boundary là một loại object)

## Vertical Slice Architecture
**Dùng**: Vertical Slice Architecture; gọi tắt "vertical slice"
**Định nghĩa**: Tổ chức code theo từng request/tính năng (slice) thay vì theo layer; tối thiểu coupling giữa slice, tối đa coupling trong slice (Jimmy Bogard, 2018).
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: package by feature (chỉ là cách đóng gói; vertical slice còn từ chối áp chung một cấu trúc cho mọi slice)

## Functional Core, Imperative Shell
**Dùng**: Functional Core, Imperative Shell (FC/IS)
**Định nghĩa**: Lõi gồm hàm thuần không side effect chứa toàn bộ quyết định; vỏ mỏng làm I/O và gọi lõi (Gary Bernhardt).
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: Hexagonal (FC/IS là một cách hiện thực cùng lõi ý tưởng, ràng buộc bằng tính thuần thay vì interface)

## Screaming Architecture
**Dùng**: Screaming Architecture
**Định nghĩa**: Cấu trúc cấp cao nhất của codebase phải "hét lên" nghiệp vụ (đặt lịch, thanh toán) thay vì framework (controller, repository).
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: package by feature (một cách đạt được)

## rich domain model
**Dùng**: rich domain model
**Định nghĩa**: Domain object chứa cả dữ liệu lẫn hành vi và tự bảo vệ invariant của nó.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: "object nhiều method" — tiêu chí là bảo vệ invariant, không phải số method

## anemic domain model
**Dùng**: anemic domain model
**Không dùng**: "mô hình thiếu máu"
**Định nghĩa**: Domain object chỉ có getter/setter, mọi logic nằm ở service. Fowler (2003) gọi là anti-pattern; bộ này xem nó là trade-off có điều kiện.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: transaction script (lựa chọn có chủ đích, không giả vờ là domain model)

## invariant
**Dùng**: invariant
**Không dùng**: "bất biến nghiệp vụ"
**Định nghĩa**: Điều kiện nghiệp vụ phải luôn đúng với một object sau mọi thao tác, ví dụ "tổng tiền đã thanh toán ≤ giá lịch hẹn".
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: validation đầu vào (kiểm tra cú pháp ở adapter)

## value object
**Dùng**: value object
**Định nghĩa**: Object không có identity, so sánh theo giá trị, bất biến (immutable), ví dụ `Money`, `TimeSlot`.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: DTO (không có hành vi, không bảo vệ invariant)

## domain service
**Dùng**: domain service
**Định nghĩa**: Hành vi nghiệp vụ không thuộc tự nhiên về một entity nào, vẫn nằm trong lõi, không biết hạ tầng.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: application service / interactor (điều phối use case, có thể gọi port)

## domain event
**Dùng**: domain event
**Định nghĩa**: Sự kiện nghiệp vụ phát và xử lý trong cùng process, trong một bounded context.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: integration event

## integration event
**Dùng**: integration event
**Định nghĩa**: Sự kiện vượt boundary sang module/service/bounded context khác, luôn bất đồng bộ, chỉ phát sau khi transaction đã commit.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: domain event

## persistence ignorance
**Dùng**: persistence ignorance
**Định nghĩa**: Domain class không bị định hình bởi cách nó được lưu trữ — không annotation ORM, không constructor rỗng bắt buộc, không lazy proxy.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: "không có DB" — vẫn có DB, chỉ là domain không biết

## aggregate
**Dùng**: aggregate
**Định nghĩa**: Cụm object được coi là một đơn vị nhất quán khi thay đổi; mọi thay đổi đi qua một root. Bộ này chỉ dùng khái niệm ở mức "ranh giới nhất quán của một lần lưu" — thiết kế và sizing aggregate nằm ngoài phạm vi.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: bounded context (ranh giới mô hình, lớn hơn nhiều)

## optimistic locking
**Dùng**: optimistic locking
**Định nghĩa**: Phát hiện ghi đè đồng thời bằng cột version: lần ghi nào thấy version đã đổi thì thất bại và phải thử lại.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: pessimistic locking (khóa trước khi đọc)

## repository
**Dùng**: repository; "repository port" khi nói interface do lõi sở hữu
**Định nghĩa**: Abstraction cho phép lõi truy xuất aggregate/entity như một collection trong bộ nhớ.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: Spring Data `JpaRepository` (một adapter/công cụ, kéo theo kiểu của framework)

## mapping
**Dùng**: mapping (chuyển đổi giữa mô hình của các vòng)
**Định nghĩa**: Code chuyển object giữa domain model, persistence model và web model.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: ORM mapping (ánh xạ object ↔ bảng)

## transaction boundary
**Dùng**: transaction boundary
**Định nghĩa**: Điểm mở và đóng một transaction DB; trong bộ này đặt ở mức use case.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: boundary kiến trúc

## unit of work
**Dùng**: unit of work
**Định nghĩa**: Object theo dõi các thay đổi trong một giao dịch nghiệp vụ và ghi chúng xuống một lần (Fowler, PoEAA 2002).
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: transaction DB (unit of work có thể bao một transaction)

## cross-cutting concern
**Dùng**: cross-cutting concern
**Định nghĩa**: Mối quan tâm cắt ngang nhiều use case: logging, metrics, tracing, security, transaction.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: —

## package by layer / package by feature / package by component
**Dùng**: giữ nguyên ba cụm này
**Định nghĩa**: Simon Brown so sánh bốn cách đóng gói: theo tầng kỹ thuật (layer); theo tính năng (feature); ports & adapters; theo component (một interface public + phần hiện thực package-private).
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: Vertical Slice Architecture

## fitness function
**Dùng**: fitness function (architectural fitness function)
**Định nghĩa**: Cơ chế đánh giá khách quan một đặc tính kiến trúc, thường là test tự động chạy trong CI.
**Lần đầu xuất hiện**: chương 13 (chương 8 chỉ nhắc ArchUnit như một ví dụ, link về 13)
**Dễ nhầm với**: unit test (kiểm hành vi, không kiểm đặc tính kiến trúc)

## modular monolith
**Dùng**: modular monolith
**Không dùng**: "nguyên khối mô-đun"
**Định nghĩa**: Một đơn vị triển khai duy nhất, bên trong chia module theo domain với ranh giới được enforce chặt.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: monolith thông thường (không có ranh giới được enforce)

## distributed monolith
**Dùng**: distributed monolith
**Không dùng**: "nguyên khối phân tán"
**Định nghĩa**: Nhiều service tách process nhưng phải deploy cùng nhau — chịu chi phí phân tán mà không có independent deployability.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: microservices

## service
**Dùng**: service (process độc lập giao tiếp qua mạng); "microservice" chỉ khi nói về trào lưu/kiểu kiến trúc
**Định nghĩa**: Một cách hiện thực boundary ở mức process/mạng — không tự nó là kiến trúc.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: service class trong layered (Spring `@Service`) — luôn ghi rõ "service class" khi nói loại này

## bounded context
**Dùng**: bounded context
**Không dùng**: "ngữ cảnh giới hạn", "ngữ cảnh bị chặn"
**Định nghĩa**: Phạm vi trong đó một mô hình nghiệp vụ và ngôn ngữ của nó nhất quán; ngoài phạm vi đó cùng một từ có thể mang nghĩa khác.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: module/service (ranh giới kỹ thuật; nên trùng nhưng không bắt buộc)

## ubiquitous language
**Dùng**: ubiquitous language
**Định nghĩa**: Ngôn ngữ chung giữa người nghiệp vụ và kỹ sư, dùng nguyên văn trong code, trong một bounded context.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: glossary toàn công ty (không tồn tại một ngôn ngữ đúng cho mọi context)

## context map
**Dùng**: context map
**Định nghĩa**: Bản đồ các bounded context và kiểu quan hệ giữa chúng (customer-supplier, conformist, ACL, shared kernel, open host service, published language, partnership, separate ways, big ball of mud).
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: sơ đồ triển khai

## anti-corruption layer
**Dùng**: anti-corruption layer (ACL)
**Không dùng**: "lớp chống tham nhũng", "lớp chống hư hỏng"
**Định nghĩa**: Lớp dịch giữa mô hình của mình và mô hình của context/hệ thống khác, để mô hình bên ngoài không "rò" vào trong.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: adapter trong một service (chương 6) — ACL là adapter ở mức quan hệ giữa hai bounded context

## Conway's Law
**Dùng**: Conway's Law
**Định nghĩa**: Tổ chức thiết kế hệ thống sẽ tạo ra thiết kế sao chép cấu trúc giao tiếp của chính nó (Conway, 1968).
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: inverse Conway maneuver (chủ động sắp xếp đội để đạt kiến trúc mong muốn)

## coupling
**Dùng**: coupling; "temporal coupling" cho coupling về thời gian
**Không dùng**: "khớp nối", "sự ghép nối"
**Định nghĩa**: Mức độ một phần phải biết hoặc phụ thuộc vào phần khác. Hohpe (2024) phân 8 chiều: technology, location, topology, data format & type, semantic, conversation, order, temporal.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: dependency (một đường coupling cụ thể)

## transactional outbox
**Dùng**: transactional outbox; gọi tắt "outbox"
**Không dùng**: "hộp thư đi"
**Định nghĩa**: Ghi message vào bảng outbox trong cùng transaction với thay đổi nghiệp vụ; một relay đọc bảng và publish ra broker.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: two-phase commit

## idempotent consumer
**Dùng**: idempotent consumer
**Định nghĩa**: Consumer xử lý cùng một message nhiều lần cho kết quả như một lần, thường bằng cách lưu ID message đã xử lý trong cùng transaction.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: exactly-once delivery

## saga
**Dùng**: saga; "choreography" / "orchestration"
**Định nghĩa**: Chuỗi local transaction, mỗi bước có compensating transaction để bù khi bước sau thất bại.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: distributed transaction (2PC)

## consumer-driven contract
**Dùng**: consumer-driven contract
**Định nghĩa**: Hợp đồng API do phía provider suy ra từ kỳ vọng của các consumer, kiểm tra tự động trước khi release.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: OpenAPI spec (mô tả provider, không nói consumer dùng phần nào)

## data ownership
**Dùng**: data ownership ("sở hữu dữ liệu")
**Định nghĩa**: Mỗi dữ liệu có đúng một boundary được quyền ghi và quyết định schema.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: quyền truy cập (đọc được ≠ sở hữu)

## CQS
**Dùng**: CQS (Command-Query Separation)
**Định nghĩa**: Nguyên lý mức method (Meyer): method hoặc đổi trạng thái, hoặc trả dữ liệu, không làm cả hai.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: CQRS

## CQRS
**Dùng**: CQRS (Command Query Responsibility Segregation)
**Định nghĩa**: Dùng mô hình riêng để ghi và mô hình riêng để đọc.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: CQS; event sourcing (thường đi cùng nhưng độc lập)

## event sourcing
**Dùng**: event sourcing
**Không dùng**: "nguồn sự kiện"
**Định nghĩa**: Lưu trạng thái dưới dạng chuỗi event bất biến; trạng thái hiện tại là kết quả replay.
**Lần đầu xuất hiện**: chương 12
**Dễ nhầm với**: event-driven architecture (giao tiếp bằng event, không nói cách lưu)

## eventual consistency
**Dùng**: eventual consistency
**Định nghĩa**: Các bản dữ liệu sẽ nhất quán sau một khoảng trễ nếu không có thay đổi mới.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: "không nhất quán"

## quality attribute
**Dùng**: quality attribute
**Định nghĩa**: Đặc tính phi chức năng của hệ thống: maintainability, testability, deployability, performance, availability… (ISO/IEC 25010 là một bảng phân loại).
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: requirement chức năng

## partial boundary
**Dùng**: partial boundary
**Định nghĩa**: Boundary làm một phần để giảm chi phí: Skip the Last Step, One-Dimensional Boundary, Facade (Martin).
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: "không có boundary"

## ADR
**Dùng**: ADR (Architecture Decision Record)
**Định nghĩa**: Bản ghi ngắn một quyết định kiến trúc: Title, Status, Context, Decision, Consequences (Nygard, 2011).
**Lần đầu xuất hiện**: chương 13
**Dễ nhầm với**: tài liệu thiết kế dài

## seam
**Dùng**: seam
**Định nghĩa**: Chỗ có thể đổi hành vi của chương trình mà không sửa code tại chỗ đó (Feathers).
**Lần đầu xuất hiện**: chương 14
**Dễ nhầm với**: port (port là seam được thiết kế có chủ đích)

## branch by abstraction
**Dùng**: branch by abstraction
**Định nghĩa**: Đưa một abstraction vào trước phần cần thay, chuyển dần các caller sang abstraction, rồi thay hiện thực phía sau — mọi bước đều release được.
**Lần đầu xuất hiện**: chương 14
**Dễ nhầm với**: feature branch trong VCS

## strangler fig
**Dùng**: strangler fig (Strangler Fig Application)
**Định nghĩa**: Xây hệ mới bao quanh hệ cũ, chuyển dần chức năng sang đến khi hệ cũ có thể tắt.
**Lần đầu xuất hiện**: chương 14
**Dễ nhầm với**: big-bang rewrite

## big ball of mud
**Dùng**: big ball of mud
**Định nghĩa**: Hệ thống cấu trúc lộn xộn, lớn dần do sửa chữa tạm bợ dưới áp lực thời gian (Foote & Yoder, 1997).
**Lần đầu xuất hiện**: chương 14
**Dễ nhầm với**: legacy (legacy có thể có cấu trúc tốt)
