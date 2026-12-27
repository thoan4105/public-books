# Glossary (canonical)

Source of truth for terminology. Phase 6 uses this file to detect drift.
Quy tắc chung: thuật ngữ giữ tiếng Anh, viết thường khi ở giữa câu (trừ tên pattern viết hoa chữ đầu: Strategy, Decorator…). Giải thích bằng tiếng Việt ở lần xuất hiện đầu tiên trong mỗi chương, link về phụ lục A.
Chỉ liệt kê "Không dùng" với biến thể đặc trưng — không cấm từ tiếng Việt thông dụng dễ trùng chuỗi.

## design pattern
**Dùng**: design pattern; gọi tắt "pattern"
**Không dùng**: "mẫu thiết kế", "mẫu hình thiết kế"
**Định nghĩa**: Tên gọi cho một lời giải lặp lại cho một vấn đề thiết kế trong một bối cảnh, kèm hệ quả của lời giải đó. Theo GoF gồm bốn yếu tố: name, problem, solution, consequences.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: idiom (lời giải gắn với một ngôn ngữ cụ thể, ví dụ holder idiom); architectural pattern (phạm vi toàn hệ thống — ngoài bộ này)

## force
**Dùng**: "lực thiết kế" hoặc "lực" (giữ "force" trong ngoặc ở lần đầu)
**Định nghĩa**: Một yêu cầu hoặc ràng buộc kéo thiết kế về một hướng — ví dụ "phải thêm được cổng thanh toán mới mà không deploy lại module đơn hàng". Pattern là cách cân bằng các lực mâu thuẫn nhau.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: requirement (yêu cầu chức năng; lực có thể là yêu cầu phi chức năng hoặc dự đoán thay đổi)

## axis of change
**Dùng**: "trục thay đổi" (axis of change)
**Định nghĩa**: Một chiều mà code thực tế thay đổi theo thời gian, độc lập với các chiều khác — ví dụ "loại khách hàng" và "kênh gửi thông báo" là hai trục.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: variation point (chỗ trong code nơi trục thay đổi được hiện thực)

## coupling
**Dùng**: coupling
**Không dùng**: "khớp nối", "sự ghép nối"
**Định nghĩa**: Mức độ một module phải biết về module khác. Đo thực dụng: khi A đổi, B có phải sửa hoặc build lại không.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: dependency (một dependency là một đường coupling; coupling là độ mạnh của đường đó)

## cohesion
**Dùng**: cohesion
**Không dùng**: "độ kết dính", "tính kết dính"
**Định nghĩa**: Mức độ các phần trong một module cùng phục vụ một mục đích và thay đổi cùng nhau.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: kích thước module (module nhỏ vẫn có thể cohesion thấp)

## information hiding
**Dùng**: information hiding
**Định nghĩa**: Nguyên tắc của Parnas: mỗi module giấu một quyết định thiết kế dễ thay đổi sau interface của nó.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: encapsulation (cơ chế ngôn ngữ như `private`; information hiding là tiêu chí phân rã)

## indirection
**Dùng**: indirection
**Định nghĩa**: Một tầng trung gian giữa bên gọi và bên thực thi (interface, object bọc, lời gọi qua function). Mang lại khả năng thay thế, trả giá bằng độ khó đọc và debug.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: abstraction (abstraction là việc giấu chi tiết; indirection là cơ chế, có thể có indirection mà không có abstraction nào tốt)

## abstraction
**Dùng**: abstraction
**Định nghĩa**: Một hợp đồng mô tả *cái gì* mà không ràng buộc *thế nào*; trong Java thường là interface hoặc sealed interface.
**Lần đầu xuất hiện**: chương 1
**Dễ nhầm với**: abstract class (một cơ chế cụ thể để khai báo abstraction, kèm coupling của inheritance)

## dynamic dispatch
**Dùng**: dynamic dispatch
**Định nghĩa**: Việc chọn cài đặt method nào để chạy dựa trên kiểu runtime của receiver.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: overloading (chọn theo kiểu compile-time của tham số — static dispatch)

## static dispatch
**Dùng**: static dispatch
**Định nghĩa**: Việc chọn method lúc compile dựa trên kiểu khai báo; trong Java là overloading, static method, private method.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: dynamic dispatch

## double dispatch
**Dùng**: double dispatch
**Không dùng**: "điều phối kép"
**Định nghĩa**: Chọn cài đặt dựa trên kiểu runtime của *hai* object. Java chỉ có single dispatch, nên Visitor giả lập bằng hai lời gọi dynamic dispatch nối nhau.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: multiple dispatch/multimethods (ngôn ngữ hỗ trợ trực tiếp, ví dụ CLOS)

## vtable
**Dùng**: vtable
**Định nghĩa**: Mô hình khái niệm của dynamic dispatch: mỗi class có một bảng con trỏ tới cài đặt method; lời gọi đi qua bảng của kiểu runtime. Dùng như mô hình để hiểu, không mô tả chính xác JIT.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: —

## polymorphism
**Dùng**: polymorphism
**Không dùng**: "đa hình", "tính đa hình"
**Định nghĩa**: Một lời gọi trên cùng kiểu khai báo cho ra hành vi khác nhau tùy object thật. Trong tài liệu này mặc định là subtype polymorphism.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: generics (parametric polymorphism — cùng code cho nhiều kiểu)

## inheritance
**Dùng**: inheritance
**Không dùng**: "kế thừa", "thừa kế"
**Định nghĩa**: Class con nhận cả interface lẫn cài đặt của class cha (implementation inheritance). Khi chỉ nhận interface thì gọi là "implement interface".
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: subtyping (quan hệ thay thế được; có thể có mà không cần inheritance cài đặt)

## composition
**Dùng**: composition
**Định nghĩa**: Một object giữ tham chiếu tới object khác và dùng nó qua interface, thay vì nhận cài đặt qua inheritance.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: delegation (composition kèm việc forward lời gọi — một dạng cụ thể của composition)

## delegation
**Dùng**: delegation
**Định nghĩa**: Object chuyển tiếp (forward) lời gọi sang object khác nó đang giữ. Kotlin hỗ trợ ở mức cú pháp với `by`.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: composition

## fragile base class
**Dùng**: fragile base class
**Định nghĩa**: Sửa cài đặt nội bộ của class cha (dù không đổi signature) làm hỏng class con, vì class con phụ thuộc vào chi tiết đó.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: breaking change của API public

## nominal typing
**Dùng**: nominal typing
**Định nghĩa**: Kiểu tương thích khi được khai báo rõ quan hệ (`implements`, `extends`). Java là nominal.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: structural typing

## structural typing
**Dùng**: structural typing
**Định nghĩa**: Kiểu tương thích khi có đủ member cần thiết, không cần khai báo. TypeScript structural; Go implement interface ngầm theo method set.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: duck typing (kiểm tra lúc runtime, không có kiểm tra tĩnh)

## first-class function
**Dùng**: first-class function
**Định nghĩa**: Function là một giá trị: truyền được, trả về được, lưu được. Trong Java hiện thực qua lambda + functional interface.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: method reference (một cú pháp tạo ra function value)

## closure
**Dùng**: closure
**Định nghĩa**: Function kèm theo các biến nó bắt (capture) từ scope bao quanh. Về bản chất tương đương một object có một method và vài field bất biến.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: lambda (cú pháp; một lambda không bắt biến nào không có trạng thái)

## sum type
**Dùng**: sum type
**Định nghĩa**: Kiểu có giá trị thuộc đúng một trong một tập case đóng, đã biết. Java biểu diễn bằng sealed interface + các record permitted.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: enum (sum type mà mỗi case không mang dữ liệu riêng theo từng instance)

## sealed type
**Dùng**: sealed type (sealed interface / sealed class)
**Định nghĩa**: Kiểu chỉ cho phép một danh sách subtype khai báo trong `permits` (hoặc cùng file), giúp compiler biết tập case là đóng. JEP 409, GA JDK 17.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: final class (cấm hoàn toàn subtype)

## record
**Dùng**: record
**Định nghĩa**: Class dữ liệu bất biến, compiler sinh constructor, accessor, `equals`/`hashCode`/`toString`. JEP 395, GA JDK 16.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: value object (khái niệm thiết kế; record là một cách cài)

## pattern matching
**Dùng**: pattern matching
**Định nghĩa**: Kiểm tra cấu trúc/kiểu của giá trị và bóc tách nó trong một biểu thức (`instanceof` pattern, `switch` pattern, record pattern).
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: design pattern (không liên quan — trùng từ "pattern")

## exhaustiveness
**Dùng**: exhaustiveness (switch exhaustive)
**Định nghĩa**: Yêu cầu compiler: `switch` dùng pattern phải phủ hết mọi case có thể; với sealed type, thêm subtype mới làm switch cũ ngừng compile.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: default branch (phủ hết bằng cách nuốt mọi case — làm mất lợi ích của exhaustiveness)

## dependency direction
**Dùng**: "hướng phụ thuộc" (dependency direction)
**Định nghĩa**: Chiều mũi tên "A biết về B" trong code nguồn: import, tham chiếu kiểu. Là thứ quyết định thay đổi lan theo hướng nào.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: luồng điều khiển (runtime A gọi B — có thể ngược với hướng phụ thuộc)

## Dependency Inversion Principle
**Dùng**: Dependency Inversion Principle (DIP)
**Không dùng**: "nguyên lý đảo ngược phụ thuộc"
**Định nghĩa**: Module mức cao và mức thấp cùng phụ thuộc vào abstraction; abstraction không phụ thuộc chi tiết. Abstraction thuộc về phía module mức cao.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: dependency injection (kỹ thuật nối object; DIP là quy tắc về hướng phụ thuộc)

## dependency injection
**Dùng**: dependency injection (DI)
**Không dùng**: "tiêm phụ thuộc", "tiêm sự phụ thuộc", "tiêm dependency"
**Định nghĩa**: Object nhận collaborator từ bên ngoài (qua constructor, setter, field) thay vì tự tạo hoặc tự đi tìm.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: DI container (công cụ tự động hóa DI; DI làm tay vẫn là DI)

## inversion of control
**Dùng**: inversion of control (IoC)
**Định nghĩa**: Framework gọi code của bạn thay vì code của bạn gọi thư viện. DI là một dạng IoC áp dụng cho việc nối dependency; Template Method là một dạng khác.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: DIP

## composition root
**Dùng**: composition root
**Định nghĩa**: Nơi duy nhất trong ứng dụng biết mọi class cụ thể và nối chúng lại (hàm `main`, hoặc cấu hình container).
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: —

## DI container
**Dùng**: DI container (trong Spring: `ApplicationContext`)
**Định nghĩa**: Thư viện tự tạo object, nối dependency và quản lý lifecycle/scope theo khai báo.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: Service Locator (khi code ứng dụng tự gọi `getBean`, container bị dùng như locator)

## scope
**Dùng**: scope (bean scope)
**Định nghĩa**: Quy tắc container dùng để quyết định bao lâu thì tạo instance mới: singleton (một instance mỗi container), prototype (mỗi lần xin), request…
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: Singleton pattern (một instance mỗi classloader, do chính class ép)

## Service Locator
**Dùng**: Service Locator
**Định nghĩa**: Object mà code gọi tới để xin dependency lúc runtime. Dependency không hiện trên API public của class dùng nó.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: Abstract Factory (factory có kiểu cụ thể, chỉ tạo được thứ nó khai báo)

## static factory method
**Dùng**: static factory method
**Định nghĩa**: Method static trả về instance thay cho constructor (`List.of`, `Optional.of`). Có tên, có thể cache, có thể trả subtype. Không phải pattern Factory Method của GoF.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: Factory Method

## Factory Method
**Dùng**: Factory Method
**Định nghĩa**: Pattern GoF: class cha định nghĩa method tạo object, class con override để quyết định tạo loại nào.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: static factory method; Template Method (Factory Method là Template Method mà bước được override là bước tạo object)

## Abstract Factory
**Dùng**: Abstract Factory
**Định nghĩa**: Interface tạo ra một họ object liên quan, đảm bảo chúng đi cùng nhau.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: Factory Method

## Builder
**Dùng**: Builder
**Định nghĩa**: Object tích lũy tham số từng bước rồi tạo ra object đích bất biến trong một lần gọi `build()`.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: fluent interface (phong cách API; Builder là một ứng dụng)

## Singleton
**Dùng**: Singleton
**Định nghĩa**: Pattern GoF: class tự đảm bảo chỉ có một instance và cung cấp điểm truy cập toàn cục tới nó.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: singleton scope của container

## Strategy
**Dùng**: Strategy
**Định nghĩa**: Đóng gói một thuật toán thay thế được sau một interface; bên dùng được cấu hình với một strategy từ bên ngoài.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: State (state tự chuyển; strategy do bên ngoài chọn và không tự chuyển)

## Template Method
**Dùng**: Template Method
**Định nghĩa**: Class cha cố định khung thuật toán, class con override các bước (hook method).
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: Spring `*Template` class (như `JdbcTemplate` — thực chất dùng callback, gần Strategy hơn)

## hook method
**Dùng**: hook method
**Định nghĩa**: Method trong class cha có cài đặt mặc định (thường rỗng) để class con tùy chọn override.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: abstract method (bắt buộc override)

## Command
**Dùng**: Command
**Định nghĩa**: Biến một yêu cầu/hành động thành object, để có thể xếp hàng, log, retry, undo hoặc gửi đi.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: Strategy (strategy là *cách làm*; command là *việc cần làm* kèm dữ liệu của nó)

## Decorator
**Dùng**: Decorator
**Không dùng**: "bộ trang trí"
**Định nghĩa**: Object cùng interface với object nó bọc, forward lời gọi và thêm hành vi trước/sau. Có thể xếp chồng.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: Proxy (cùng cấu trúc; Proxy nhằm kiểm soát truy cập)

## Proxy
**Dùng**: Proxy
**Định nghĩa**: Object đứng thay object thật cùng interface để kiểm soát truy cập: trì hoãn tạo, gọi từ xa, kiểm quyền, thêm cross-cutting concern.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: Decorator; Adapter (Adapter đổi interface)

## dynamic proxy
**Dùng**: dynamic proxy
**Định nghĩa**: Proxy sinh lúc runtime thay vì viết tay. Hai cách trong Java: JDK dynamic proxy (`java.lang.reflect.Proxy`, chỉ cho interface) và subclass proxy (CGLIB — sinh class con).
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: bytecode weaving (AspectJ sửa bytecode của chính class — không có object bọc)

## AOP
**Dùng**: AOP (aspect-oriented programming); advice, pointcut giữ nguyên tiếng Anh
**Định nghĩa**: Cách áp cross-cutting concern (transaction, log, security) lên nhiều method bằng khai báo. Spring AOP hiện thực bằng dynamic proxy.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: AspectJ (một hiện thực AOP bằng weaving, không cần proxy)

## self-invocation
**Dùng**: self-invocation
**Định nghĩa**: Method gọi method khác trên chính `this`. Với proxy-based AOP, lời gọi này không đi qua proxy nên advice không chạy.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: recursion

## Chain of Responsibility
**Dùng**: Chain of Responsibility
**Định nghĩa**: Chuỗi handler, mỗi handler xử lý rồi quyết định có chuyển tiếp cho handler kế tiếp không. Servlet Filter, middleware là dạng phổ biến.
**Lần đầu xuất hiện**: chương 6
**Dễ nhầm với**: Decorator xếp chồng (decorator luôn forward; handler trong chain có thể dừng chuỗi)

## Adapter
**Dùng**: Adapter
**Định nghĩa**: Object chuyển interface có sẵn thành interface mà bên gọi mong đợi.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: Facade (Facade tạo interface mới đơn giản hơn cho một cụm class; Adapter khớp với một interface đã có)

## Facade
**Dùng**: Facade
**Định nghĩa**: Một interface đơn giản đặt trước một subsystem phức tạp.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: Mediator; god object (Facade tự phình logic thành god object)

## Bridge
**Dùng**: Bridge
**Định nghĩa**: Tách hai trục thay đổi độc lập thành hai hierarchy nối nhau bằng composition, tránh N×M subclass.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: Strategy (Bridge về cấu trúc là Strategy áp cho cả hierarchy, với hai phía cùng tiến hóa)

## State
**Dùng**: State (State pattern)
**Định nghĩa**: Mỗi trạng thái là một object riêng cài hành vi của trạng thái đó; context ủy thác cho state hiện tại và state có thể chuyển context sang state khác.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: Strategy

## state machine
**Dùng**: state machine
**Không dùng**: "máy trạng thái"
**Định nghĩa**: Mô hình gồm tập trạng thái, tập sự kiện và bảng transition (trạng thái hiện tại + sự kiện → trạng thái mới + hành động).
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: State pattern (một cách cài state machine)

## transition
**Dùng**: transition
**Định nghĩa**: Một bước chuyển từ trạng thái này sang trạng thái khác do một sự kiện, có thể kèm guard và action.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: —

## Composite
**Dùng**: Composite
**Định nghĩa**: Lá và nút nhánh cùng implement một interface, để bên dùng xử lý cả cây như một phần tử.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: composition (kỹ thuật chung; Composite là pattern cụ thể cho cấu trúc cây)

## Visitor
**Dùng**: Visitor
**Định nghĩa**: Tách operation khỏi cấu trúc object: mỗi operation là một visitor, element gọi lại `visitor.visit(this)` để chọn đúng method theo kiểu của cả hai.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: Iterator (duyệt; Visitor là phép toán)

## expression problem
**Dùng**: expression problem
**Định nghĩa**: Bài toán của Wadler (1998): thêm được cả case mới lẫn operation mới cho một kiểu dữ liệu mà không sửa/biên dịch lại code cũ, vẫn giữ kiểm tra kiểu tĩnh.
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: —

## Iterator
**Dùng**: Iterator; internal iteration / external iteration
**Định nghĩa**: Tách việc duyệt khỏi cấu trúc dữ liệu. External: bên dùng kéo từng phần tử (`Iterator.next()`); internal: cấu trúc tự duyệt và gọi function của bên dùng (`forEach`).
**Lần đầu xuất hiện**: chương 9
**Dễ nhầm với**: Stream (pipeline xử lý lazy, dựa trên internal iteration)

## Observer
**Dùng**: Observer; publisher / subscriber (listener)
**Không dùng**: "người quan sát"
**Định nghĩa**: Object (subject) giữ danh sách listener và thông báo cho họ khi có thay đổi; subject không biết listener cụ thể.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: pub/sub qua message broker (vượt process, có buffer — ngoài bộ)

## Mediator
**Dùng**: Mediator
**Định nghĩa**: Object trung tâm điều phối tương tác giữa nhiều object, để chúng không tham chiếu trực tiếp lẫn nhau (N×N → N×1).
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: Facade; event bus (mediator có logic điều phối; bus chỉ chuyển sự kiện)

## event bus
**Dùng**: event bus (in-process); trong Spring: `ApplicationEventPublisher`
**Định nghĩa**: Kênh trung gian trong cùng process: publisher đẩy event, bus chuyển cho mọi listener đăng ký loại event đó.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: message broker

## over-engineering
**Dùng**: over-engineering
**Định nghĩa**: Indirection hoặc tính linh hoạt được dựng cho một trục thay đổi không tồn tại hoặc chưa xuất hiện.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: thiết kế tốt cho thay đổi đã quan sát được

## YAGNI
**Dùng**: YAGNI ("You Aren't Gonna Need It")
**Định nghĩa**: Nguyên tắc XP: không dựng tính năng dựa trên nhu cầu tưởng tượng. Không phản đối các practice giữ cho code dễ thay đổi (refactoring, test).
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: "không thiết kế gì cả"

## anti-pattern
**Dùng**: anti-pattern
**Định nghĩa**: Lời giải lặp lại trông hợp lý nhưng hệ quả xấu hơn lợi ích.
**Lần đầu xuất hiện**: chương 3
**Dễ nhầm với**: code smell (dấu hiệu có thể có vấn đề, chưa chắc là lỗi)

## god object
**Dùng**: god object
**Định nghĩa**: Một class biết và làm quá nhiều việc; mọi thay đổi đều đi qua nó.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: Facade (Facade mỏng, chỉ chuyển tiếp)

## refactoring
**Dùng**: refactoring
**Định nghĩa**: Thay đổi cấu trúc code mà không đổi hành vi quan sát được, thực hiện bằng các bước nhỏ an toàn.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: rewrite

## self-use
**Dùng**: self-use
**Định nghĩa**: Method của một class gọi method khác (có thể override) của chính class đó. Là kênh để thay đổi cài đặt của class cha lan xuống class con.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: self-invocation (cùng hiện tượng gọi `this`, nhưng nhìn từ góc proxy — chương 6)

## receiver
**Dùng**: receiver
**Định nghĩa**: Object mà method được gọi trên nó (`policy` trong `policy.discountCents(order)`); kiểu runtime của nó quyết định dynamic dispatch.
**Lần đầu xuất hiện**: chương 2
**Dễ nhầm với**: tham số (chỉ tham gia qua kiểu compile-time)

## guarded pattern
**Dùng**: guarded pattern (`case X x when <điều kiện>`)
**Định nghĩa**: Nhánh switch chỉ khớp khi kiểu đúng và điều kiện đúng; nếu điều kiện sai, switch xét tiếp các nhánh sau. JEP 441.
**Lần đầu xuất hiện**: chương 8
**Dễ nhầm với**: `if` bên trong nhánh (không chuyển sang nhánh khác khi sai)

## outbox
**Dùng**: outbox (bảng outbox)
**Định nghĩa**: Bảng trong cùng database nơi lệnh hoặc sự kiện được ghi cùng transaction với thay đổi nghiệp vụ, để worker gửi đi sau khi commit; hoặc cả hai được lưu, hoặc không cái nào.
**Lần đầu xuất hiện**: chương 5
**Dễ nhầm với**: message broker (hạ tầng chuyển message; outbox là cách đưa message vào đó mà không mất)

## idempotency key
**Dùng**: idempotency key; idempotency
**Định nghĩa**: Id gắn với một yêu cầu, để phía nhận nhận ra lần gửi lại và không thực hiện hai lần. Idempotency: xử lý lại cùng một yêu cầu không gây tác dụng hai lần.
**Lần đầu xuất hiện**: chương 4
**Dễ nhầm với**: id của entity (một đơn có thể có nhiều lần thử thanh toán, mỗi lần một key)

## port
**Dùng**: port
**Định nghĩa**: Interface do module mức cao sở hữu, để module khác implement (DIP). Dùng ở chương 10 để gọi trực tiếp mà không import module ngoại vi.
**Lần đầu xuất hiện**: chương 10
**Dễ nhầm với**: hexagonal architecture (kiến trúc toàn hệ thống — ngoài bộ này)

## contract test
**Dùng**: contract test
**Định nghĩa**: Test kiểm tra hợp đồng giữa code của ta và API thật của bên kia (thường chạy với sandbox), đặt ở Adapter.
**Lần đầu xuất hiện**: chương 7
**Dễ nhầm với**: unit test với mock (không phát hiện được breaking change của bên kia)

## anemic abstraction
**Dùng**: anemic abstraction ("abstraction thiếu máu")
**Định nghĩa**: Interface sao chép nguyên danh sách method của class duy nhất implement nó, không giấu quyết định nào.
**Lần đầu xuất hiện**: chương 11
**Dễ nhầm với**: interface ở ranh giới module theo DIP (giấu hướng phụ thuộc)
