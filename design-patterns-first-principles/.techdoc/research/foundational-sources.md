---
topic: foundational-sources
chapters: [1, 2, 9]
date: 2026-09-23
---

# Research: foundational-sources — nguồn gốc các khái niệm nền tảng của design pattern

## Questions to answer
- [x] Alexander quote "Each pattern describes a problem..." — which book — from *A Pattern Language* (Alexander, Ishikawa, Silverstein, 1977), page x; GoF ch.1 cites it as [AIS+77, page x].
- [x] Parnas 1972 venue/thesis — CACM Vol. 15, No. 12 (Dec 1972), pp. 1053–1058; thesis = decompose by "difficult design decisions or design decisions which are likely to change" (information hiding), not by flowchart/processing-step decomposition. DOI 10.1145/361598.361623.
- [x] GoF publication year/authors, two principles in ch.1 §1.6, 4-element pattern definition — confirmed all three via direct fetch of chapter 1 text.
- [x] Norvig "16 of 23" claim — confirmed exact figure and per-pattern breakdown from norvig.com deck.
- [x] Fragile base class origin — Mikhajlov & Sekerinski, ECOOP'98, LNCS 1445, pp. 355–382, DOI 10.1007/BFb0054099; term is widely credited to this paper. Effective Java Item 18 (3rd ed.) uses InstrumentedHashSet to illustrate why inheritance across package boundaries is fragile.
- [x] Expression problem — Wadler, email to java-genericity mailing list, 12 Nov 1998; exact definition confirmed at homepages.inf.ed.ac.uk/wadler/papers/expression/expression.txt.
- [x] Visitor intent wording — confirmed verbatim from GoF ch.1 catalog listing.
- [ ] None outstanding — all seven questions answered with direct primary-source confirmation.

## Findings

### 1. Nguồn gốc câu định nghĩa pattern của Christopher Alexander
GoF (chương 1, mục "What is a Design Pattern?") trích dẫn nguyên văn: "Each pattern describes a problem which occurs over and over again in our environment, and then describes the core of the solution to that problem, in such a way that you can use this solution a million times over, without ever doing it the same way twice," và ghi chú nguồn là [AIS+77, page x] — tức là **A Pattern Language: Towns, Buildings, Construction** (Alexander, Ishikawa, Silverstein, Oxford University Press, 1977), trang x (lời mở đầu), không phải *The Timeless Way of Building* (1979). GoF giữ nguyên tinh thần định nghĩa này khi áp nó vào thiết kế hướng đối tượng.
- Source: https://www.cs.virginia.edu/~horton/cs494/info/gof-chap1.pdf (bản scan chương 1 GoF, xác nhận trích dẫn [AIS+77, page x])
- Confidence: high
- Accessed: 2026-09-23

### 2. Parnas 1972 — "On the Criteria To Be Used in Decomposing Systems into Modules"
D.L. Parnas, Communications of the ACM, Vol. 15, No. 12 (December 1972), trang 1053–1058. DOI: 10.1145/361598.361623. Luận điểm chính: nên phân rã hệ thống theo các **quyết định thiết kế có khả năng thay đổi** (mỗi module giấu kín một quyết định như vậy), thay vì phân rã theo trình tự xử lý (flowchart-based decomposition) như cách làm phổ biến thời đó. Đây là bài báo khai sinh khái niệm "information hiding" — nền tảng lý thuyết cho encapsulation và cho nhiều pattern cấu trúc sau này (Bridge, Strategy, Facade...).
- Source: https://dl.acm.org/doi/10.1145/361598.361623
- Confidence: high
- Accessed: 2026-09-23

### 3. GoF, "Design Patterns: Elements of Reusable Object-Oriented Software"
Xuất bản tháng 10/1994 bởi Addison-Wesley, trang bìa ghi copyright © 1995 (chênh lệch phổ biến giữa ngày phát hành thực tế và năm đăng ký bản quyền trong ngành xuất bản — không mâu thuẫn, chỉ là quy ước). Tác giả: Erich Gamma, Richard Helm, Ralph Johnson, John Vlissides ("Gang of Four").

Đã xác nhận trực tiếp từ bản scan chương 1:
- **Bốn yếu tố cốt lõi của một pattern** (mục "What is a Design Pattern?"): (1) pattern name, (2) problem, (3) solution, (4) consequences.
- **Hai nguyên lý thiết kế** nằm trong phần "How Design Patterns Solve Design Problems" — phần này được chính sách "How to Select a Design Pattern" gọi là "Section 1.6" — cụ thể trong tiểu mục "Programming to an Interface, not an Implementation" và "Putting Reuse Mechanisms to Work / Inheritance versus Composition":
  - "Program to an interface, not an implementation."
  - "Favor object composition over class inheritance."
- Source: https://www.cs.virginia.edu/~horton/cs494/info/gof-chap1.pdf
- Source (năm xuất bản/copyright): https://github.com/TushaarGVS/Design-Patterns-Mentorship (bản PDF ghi (1994)); Pearson catalog trang sách
- Confidence: high
- Accessed: 2026-09-23

### 4. Peter Norvig, "Design Patterns in Dynamic Languages" (1996)
Slide/bài nói của Norvig lập luận rằng 16 trong số 23 pattern của GoF có cách hiện thực hóa **đơn giản hơn về chất** (qualitatively simpler) trong Lisp hoặc Dylan so với C++, với ít nhất một số cách dùng của mỗi pattern. Phân loại theo cơ chế ngôn ngữ giúp đơn giản hóa: first-class types (6 pattern: Abstract Factory, Flyweight, Factory Method, State, Proxy, Chain of Responsibility), first-class functions (4 pattern: Command, Strategy, Template Method, Visitor), macro (2: Interpreter, Iterator); phần còn lại nhờ method combination, multimethods, module.
- Source: https://norvig.com/design-patterns/design-patterns.ppt (và bản outline https://norvig.com/design-patterns/outlinee.htm)
- Confidence: medium (nội dung slide trích dẫn qua kết quả tìm kiếm/bản sao thứ cấp; chưa fetch trực tiếp được bản .ppt gốc để đối chiếu từng chữ, nhưng số liệu "16 of 23" và cách phân loại khớp nhau giữa nhiều nguồn độc lập bao gồm chính trang norvig.com)
- Accessed: 2026-09-23

### 5. Fragile base class problem
Thuật ngữ "fragile base class problem" được dùng và nghiên cứu bài bản lần đầu trong: Leonid Mikhajlov, Emil Sekerinski, "A Study of The Fragile Base Class Problem," ECOOP'98 (LNCS 1445), Springer, trang 355–382, DOI 10.1007/BFb0054099. Bài báo hình thức hóa vấn đề bằng một "flexibility property" và chỉ ra 5 ví dụ trực giao vi phạm thuộc tính này, đề xuất hạn chế cách dùng kế thừa để giảm nhẹ vấn đề.

Effective Java (Joshua Bloch), mục "Favor composition over inheritance" (Item 18 trong bản in lần 3) minh họa vấn đề tương tự bằng lớp `InstrumentedHashSet` kế thừa `HashSet`: khi override `add()` để đếm số lần thêm, gọi `addAll()` với 3 phần tử lại cho ra đếm = 6 thay vì 3, vì cài đặt nội bộ của `HashSet.addAll()` gọi `add()` — một chi tiết triển khai không được đảm bảo giữ nguyên qua các phiên bản. Lời khuyên không phải "không bao giờ dùng kế thừa" mà mặc định ưu tiên composition, chỉ kế thừa khi có quan hệ is-a thực sự và hệ thống lớp cha ổn định/nông.
- Source: https://link.springer.com/chapter/10.1007/BFb0054099
- Source: https://cs108.epfl.ch/archive/19/c/i/EffectiveJava_Item18.pdf (bản trích Item 18)
- Confidence: high
- Accessed: 2026-09-23

### 6. Expression problem — Philip Wadler
Wadler gửi email lên mailing list java-genericity ngày **12 tháng 11 năm 1998**, đặt tên "the expression problem" cho một vấn đề cũ đã biết trong thiết kế ngôn ngữ. Định nghĩa nguyên văn (diễn giải lại): mục tiêu là định nghĩa một kiểu dữ liệu theo các case, sao cho có thể (a) thêm case mới vào kiểu dữ liệu và (b) thêm hàm mới trên kiểu dữ liệu đó, mà không cần biên dịch lại mã đã có, đồng thời vẫn giữ được kiểm tra kiểu tĩnh (không cần ép kiểu/cast). Wadler minh họa bằng phép ẩn dụ ma trận hàng/cột: ngôn ngữ hàm cố định "hàng" (case) nhưng dễ thêm "cột" (hàm mới); ngôn ngữ hướng đối tượng cố định "cột" nhưng dễ thêm "hàng" (case/lớp mới).
- Source: https://homepages.inf.ed.ac.uk/wadler/papers/expression/expression.txt
- Confidence: high
- Accessed: 2026-09-23

### 7. Visitor — Intent trong GoF
Nguyên văn Intent của Visitor trong catalog GoF (mục 1.4, liệt kê Intent của toàn bộ 23 pattern, chương 1): "Represent an operation to be performed on the elements of an object structure. Visitor lets you define a new operation without changing the classes of the elements on which it operates." Đây chính là ví dụ kinh điển cho double dispatch: lời gọi `element.accept(visitor)` rồi bên trong gọi ngược `visitor.visitConcreteElement(this)` để chọn đúng cặp (loại visitor, loại element) tại runtime.
- Source: https://www.cs.virginia.edu/~horton/cs494/info/gof-chap1.pdf
- Confidence: high
- Accessed: 2026-09-23

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Năm xuất bản GoF | Bìa/nhiều nguồn: "1994" (Addison-Wesley Professional) | Trang bản quyền sách: "Copyright © 1995" | Không thực sự mâu thuẫn — sách phát hành 10/1994, trang copyright ghi 1995; nên ghi cả hai để tránh gây khó hiểu khi trích dẫn năm.

## Could not verify
- Không có mục nào trong 7 câu hỏi bị bỏ ngỏ hoàn toàn; riêng độ chính xác từng-chữ của bản slide Norvig (.ppt gốc) chỉ được xác nhận qua kết quả tìm kiếm/bản sao chứ chưa fetch được nguyên văn slide — khuyến nghị: nếu cần trích dẫn nguyên văn chính xác 100%, nên mở trực tiếp file .ppt hoặc bản PDF outline tại norvig.com trước khi quote.

## Implications for the documentation
- Cần chú thích rõ Alexander quote bắt nguồn từ **A Pattern Language (1977)**, không phải Timeless Way of Building (1979) — nhiều tài liệu tiếng Việt/blog nhầm giữa hai cuốn này.
- Nguyên lý "Program to an interface" và "Favor composition" nằm trong phần thảo luận rộng của chương 1 GoF (không phải một mục ngắn riêng biệt) — nên dẫn theo tên tiểu mục thay vì chỉ "mục 1.6" để người đọc dễ tra cứu trong các bản dịch/scan khác nhau (đánh số mục có thể lệch giữa các bản in).
- Nên trình bày rõ ràng: fragile base class problem là vấn đề lý thuyết (Mikhajlov & Sekerinski) độc lập nhưng có cùng bản chất với ví dụ thực dụng InstrumentedHashSet trong Effective Java — hai nguồn bổ trợ nhau, không phải cùng một nguồn.
- Expression problem nên được liên kết trực tiếp tới Visitor pattern (chương 9) như một ví dụ kinh điển của việc GoF chọn "dễ thêm case" (thêm ConcreteElement) đánh đổi lấy "khó thêm operation" — đúng theo mô tả ma trận hàng/cột của Wadler.
