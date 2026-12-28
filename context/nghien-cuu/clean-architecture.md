# Clean Architecture: ghi chú nghiên cứu

**Hiện trạng `docs/clean-architecture-solution`**: 78 link ở phụ lục. Có Shopify/Packwerk (3 file), Spring Modulith (12 file). Chưa có Segment, Netflix. Case study phòng khám là hư cấu.

## Case

- ✅ **Segment** `[ca-segment]` https://www.twilio.com/en-us/blog/developers/best-practices/goodbye-microservices
    - Hơn 140 service gộp về một. Có lúc 3 kỹ sư toàn thời gian chỉ giữ hệ thống chạy. Bộ test mất tới một giờ, sau khi có Traffic Recorder còn mili giây.
- ✅ **Shopify, Under Deconstruction** `[ca-shopify]` https://shopify.engineering/shopify-monolith
    - 37 component có public entrypoint. Hai hướng chia: ưu tiên ownership hay ưu tiên boundary.
- ✅ **Packwerk nhìn lại (2024)** `[ca-packwerk]` https://shopify.engineering/a-packwerk-retrospective
    - Privacy check biến công cụ thành chỗ thiết kế API, bị bỏ ở bản 3.0; mục tiêu gốc là đồ thị phụ thuộc. Đối chiếu với đoạn Packwerk đã có trong bài 09.
- ✅ **GitHub Scientist** `[ca-scientist]` https://github.blog/developer-skills/application-development/scientist/
    - Viết lại code phân quyền: chạy cả đường cũ và mới, ghi lại chỗ lệch, sửa tới khi hết. Chỉ hợp với thao tác không có side effect.
- ⚠️ **Netflix, Hexagonal** https://netflixtechblog.com/ready-for-changes-with-hexagonal-architecture-b315ec967749
    - Nguồn thứ cấp: đổi từ JSON API sang GraphQL trong khoảng 2 giờ. Kiểm tra con số ở bản gốc. Bản chép: https://hackmd.io/@pierodibello/ready-for-changes-with-hexagonal-architecture
- ⚠️ **Uber, DOMA** https://www.uber.com/en-IN/blog/microservice-architecture/ (chưa có dữ kiện)

## Tham khảo

https://docs.spring.io/spring-modulith/reference/ `[modulith]` · https://github.com/thombergs/buckpal `[ca-buckpal]` · https://github.com/kgrzybek/modular-monolith-with-ddd `[ca-kgrz]` (module giao tiếp bất đồng bộ qua integration event)

## Câu hỏi forum (Stack Overflow, số vote)

72 Clean hay Onion (23479879) · 60 transaction (50871171) · 52 use case gọi use case (43803666) · 37 validate ở đâu (57603422) · 33 DTO ở đâu (54748149)
Software Engineering: 98 rich domain model (213577) · 94 application và domain layer (140999)
