# Database: ghi chú nghiên cứu

**Đã dùng để viết xong bộ này ngày 2026-12-28.** Hiện trạng trước khi sửa: 0 link nguồn. 11 bài tầng 0–1 đầy đủ, tầng 2–6 là dàn ý. MultiXact, savepoint, shard, UUIDv7, lock_timeout chỉ có ở 1 file mỗi mục. Không nhắc PostgreSQL 18 hay async I/O.

## Case

- ✅ **Sentry, XID wraparound, 20/07/2015** `[db-sentry]` https://blog.sentry.io/transaction-id-wraparound-in-postgres/
    - Ngừng gần cả ngày làm việc ở Mỹ. Khi cơ chế bảo vệ kích hoạt, chỉ còn cách ngừng ghi và vacuum. Đặt 100GB maintenance memory nhưng có giới hạn cứng 1GB. Cần kiểm tra giới hạn này ở các bản mới.
- ✅ **GitLab, subtransaction** `[db-gitlab-sub]` https://about.gitlab.com/blog/why-we-spent-the-last-month-eliminating-postgresql-subtransactions/
    - Một `SAVEPOINT` trong lúc có transaction dài làm snapshot trên replica bị suboverflow, nghẽn ở SubtransControlLock (PG13 đổi tên thành SubtransSLRU). Trước đó tưởng phải vượt 64 subtransaction.
- ✅ **Metronome, MultiXact, 05/2025** `[db-metronome]` https://metronome.com/blog/root-cause-analysis-postgresql-multixact-member-exhaustion-incidents-may-2025
    - Bảng gần 10TB đang chuyển sang partition. Job backfill nhanh hơn làm cạn không gian member (khoảng 4 tỷ), ghi bị lỗi; tái diễn khi backlog được xử lý tiếp. Vacuum bỏ qua index để thoát.
- ✅ **GitHub, 21/10/2018** `[db-github18]` https://github.blog/news-insights/company-news/oct21-post-incident-analysis/
    - Mất kết nối 43 giây → 24 giờ 11 phút suy giảm. Orchestrator (dựa trên Raft) có quorum ở bờ Tây và cloud bờ Đông, chuyển primary sang bờ Tây.
- ✅ **GitLab, 31/01/2017** `[db-gitlab17]` https://about.gitlab.com/blog/postmortem-of-database-outage-of-january-31/
    - Kỹ sư xoá nhầm thư mục dữ liệu, dừng sau một hai giây thì đã mất khoảng 300GB. Backup `pg_dump` và LVM snapshot chạy mỗi 24 giờ. Cần đọc kỹ phần vì sao backup không dùng được.
- ✅ **GoCardless, 10/10/2017** `[db-gocardless]` https://gocardless.com/blog/incident-review-api-and-dashboard-outage-on-10th-october/
    - Pacemaker không promote replica đồng bộ. Backup VIP đang nằm trên chính node đó. HN: 322 điểm.
- ✅ **Notion, sharding** `[db-notion]` https://www.notion.com/blog/sharding-postgres-at-notion
    - VACUUM bắt đầu treo, lo wraparound. Shard theo workspace ID: 480 logical shard, 32 database, 15 schema mỗi database. 480 chia hết cho nhiều số nên dễ tăng số máy.
- ✅ **Figma, sharding ngang** `[db-figma]` https://www.figma.com/blog/how-figmas-databases-team-lived-to-tell-the-scale/
    - "Colo" là nhóm bảng dùng chung shard key và cách chia vật lý. DBProxy phân tích và định tuyến truy vấn. Tách logical shard khỏi physical shard.
- ✅ **OpenAI** `[db-openai]` https://openai.com/index/scaling-postgresql/
    - Một primary Azure PostgreSQL, gần 50 replica nhiều vùng, PgBouncer trên Kubernetes. Nhiều sự cố cùng kiểu: cache hỏng hoặc truy vấn đắt dồn tải về DB.
- ⚠️ **Uber, Postgres → MySQL (2016)** https://www.uber.com/en-US/blog/postgres-to-mysql-migration/
    - Theo nguồn thứ cấp: write amplification vì index trỏ thẳng tới vị trí vật lý. Dựa trên Postgres 9.2. Phản biện: https://lwn.net/Articles/696085

- ✅ **GitLab, `lock_manager`, 04/2023** `[db-gitlab-lockmanager]`: khóa vượt fast-path vì bảng nhiều index. Dùng ở 02-02, link nằm trong bài.
- ✅ **GoCardless, planner** `[db-gocardless-planner]`: `ANALYZE` đoán sai `n_distinct`, cộng `LIMIT 1`. Dùng ở 03-01.
- ✅ **Woowahan Brothers, HikariCP, 2020** `[db-woowahan-hikari]`: mỗi việc cần hai kết nối, pool tự khóa. Bài tiếng Hàn. Dùng ở 06-01.
- ✅ **fsync, 2018**: https://lwn.net/Articles/752063/ và https://wiki.postgresql.org/wiki/Fsync_Errors. Dùng ở 00-01.
- ✅ **Jepsen MySQL 8.0.34**: https://jepsen.io/analyses/mysql-8.0.34. Dùng ở 00-03.

## Khoá học, tham khảo

- CMU 15-445 (Fall 2025, project BusTub). Bản 2026 có trang FAQ; chưa mở được lịch học.
- interdb.jp/pg `[db-interdb]` · use-the-index-luke.com `[db-luke]` · Jepsen PostgreSQL 12.3 `[db-jepsen]`
- USENIX SREcon 2026, "5 Wrong Hypotheses about PostgreSQL Multi-Transaction Locks": https://www.usenix.org/node/316319 (chưa đọc)

## Câu hỏi forum (dba.stackexchange, số vote)

139 kích thước một dòng (23879) · 135 composite index cho cột đầu (27481) · 118 DELETE rất chậm (37034) · 79 bản ghi mới nhất theo nhóm (49540) · 75 IN danh sách lớn (91247)
