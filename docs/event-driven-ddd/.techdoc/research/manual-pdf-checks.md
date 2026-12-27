---
topic: manual-pdf-checks
chapters: [1, 2, 4]
date: 2026-10-08
---

# Research: kiểm tra thủ công các PDF researcher không đọc được

## Questions to answer
- [x] Bốn quy tắc của Vernon: tên chính xác — có, đọc trực tiếp PDF
- [x] Bốn lý do phá quy tắc của Vernon — có
- [x] Domain Events có phải thuật ngữ mới sau sách 2003/2004 của Evans không — có (đánh dấu *)
- [x] Định nghĩa Bounded Context của Evans — có

## Findings
### Vernon, Effective Aggregate Design (2011), bốn quy tắc
Tiêu đề "Rule:" trong PDF: (1) Model True Invariants In Consistency Boundaries (Part I); (2) Design Small Aggregates (Part I); (3) Reference Other Aggregates By Identity (Part II); (4) Use Eventual Consistency Outside the Boundary (Part II). Vernon định nghĩa invariant là "a business rule that must always be consistent" và phân biệt nhất quán transactional (tức thì, atomic) với eventual.
- Source: https://www.dddcommunity.org/wp-content/uploads/files/pdf_articles/Vernon_2011_1.pdf ; https://www.dddcommunity.org/wp-content/uploads/files/pdf_articles/Vernon_2011_2.pdf
- Confidence: high
- Accessed: 2026-10-08

### Vernon, Reasons To Break the Rules (Part II)
Bốn lý do: User Interface Convenience; Lack of Technical Mechanisms; Global Transactions; Query Performance.
- Source: https://www.dddcommunity.org/wp-content/uploads/files/pdf_articles/Vernon_2011_2.pdf
- Confidence: high
- Accessed: 2026-10-08

### Evans, DDD Reference (2015, CC BY 4.0)
Mục lục đánh dấu "*" = "New term introduced since the 2004 book": Domain Events, Partnership, Big Ball of Mud. Định nghĩa Domain Events: mô hình hoá hoạt động trong domain như chuỗi sự kiện rời rạc, mỗi event là một domain object, khác với system event; thường bất biến, mang timestamp lúc xảy ra, identity các entity liên quan, có thể thêm timestamp lúc ghi nhận vào hệ thống. Lời cảm ơn ghi nhận Greg Young, Udi Dahan về CQRS và Event Sourcing.
Bounded Context: "Model expressions, like any other phrase, only have meaning in context." → "Explicitly define the context within which a model applies. Explicitly set boundaries in terms of team organization, usage within specific parts of the application, and physical manifestations such as code bases and database schemas."
- Source: https://www.domainlanguage.com/wp-content/uploads/2016/05/DDD_Reference_2015-03.pdf
- Confidence: high
- Accessed: 2026-10-08

## Source conflicts
| Claim | Source A | Source B | Note |
|---|---|---|---|
| Năm sách Evans | Thường trích 2003 (bản in cuối 2003) | DDD Reference ghi "the 2004 book" | Sách xuất bản 08/2003 (copyright 2004). Viết "2003" và không nhấn năm. |

## Could not verify
- (không)
