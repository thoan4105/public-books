# Tầng 6: Application layer

> Tiên quyết: [01-01](../01-truc-kien-truc/01-01-process-connection-model.md) và [00-03](../00-nen-tang/00-03-transaction-theory.md).

Nhiều "sự cố database" bắt đầu ở driver, pool hoặc framework. Database chỉ là nơi triệu chứng hiện ra.

| Bài | Nội dung | Case production |
|---|---|---|
| [06-01 JDBC và connection pool](06-01-jdbc-va-pool.md) | `fetchSize`, batch, prepared statement, cỡ pool, pool deadlock | Woowahan: 16 thread, pool 10, mỗi việc cần 2 kết nối |
| [06-02 Spring và ORM](06-02-spring-va-orm.md) | `@Transactional`, propagation, N+1, ID, phân trang | Dẫn sang GitLab 2021 và OpenAI |

Mọi số đo lấy từ một ứng dụng Spring Boot chạy được: [`labs/database/app`](https://github.com/thoan4105/public-books/tree/main/labs/database/app).
