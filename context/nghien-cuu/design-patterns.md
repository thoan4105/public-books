# Design Patterns: ghi chú nghiên cứu

**Hiện trạng `docs/design-patterns-first-principles`**: 47 link ở phụ lục. Không nhắc Netty, Resilience4j, feature flag. Ở chủ đề này, "production thật" chủ yếu là mã nguồn framework, không phải sự cố.

## Case

- 🔎 **Netty ChannelPipeline** `[dp-netty]` https://netty.io/4.1/api/io/netty/channel/ChannelPipeline.html: Javadoc có sơ đồ luồng inbound và outbound.
- 🔎 **Resilience4j** `[dp-r4j]` https://resilience4j.readme.io/docs/getting-started: decorator bằng higher-order function. Cần đọc mã nguồn để lấy thứ tự bọc mặc định.
- ✅ **The Wrong Abstraction** `[dp-abstraction]` https://sandimetz.com/blog/2016/1/20/the-wrong-abstraction
    - Lặp code rẻ hơn trừu tượng sai; mô tả quá trình người sau thêm tham số và nhánh vào abstraction cũ.
- ⚠️ **Knight Capital, 01/08/2012** https://www.sec.gov/news/press-release/2013-222
    - Theo tóm tắt lệnh của SEC: cờ kích hoạt Power Peg được dùng lại cho code mới; một trong tám server còn code cũ; lỗ hơn 460 triệu USD; không ai rà lại lần triển khai. Phạt 12 triệu USD. Các nguồn khác ghi 440 hoặc 465 triệu, dùng số của SEC.

## Tham khảo

https://refactoring.guru/design-patterns · https://java-design-patterns.com/ · https://web.mit.edu/6.031/www/sp22/ `[dp-mit]`

## Câu hỏi forum (Software Engineering, số vote)

623 bỏ Singleton thì dùng gì (40373) · 456 logic ở service hay model (218011) · 338 interface khi chỉ có một class (159813) · 227 vì sao nhiều class vậy (369154)
