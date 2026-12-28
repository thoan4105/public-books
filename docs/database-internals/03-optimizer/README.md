# Tầng 3: Optimizer và thống kê

> Tiên quyết: [00-04](../00-nen-tang/00-04-sql-to-plan.md) (từ SQL tới plan) và [tầng 2](../02-index/README.md).

Optimizer hiếm khi sai vì thuật toán. Nó sai vì **đoán sai số dòng**, rồi sai số đó nhân lên qua từng bước join. Hai bài trong tầng này đi theo đúng thứ tự đó.

| Bài | Nội dung | Case production |
|---|---|---|
| [03-01 Thống kê và ước lượng](03-01-thong-ke-va-uoc-luong.md) | ANALYZE lưu gì, `n_distinct`, cột phụ thuộc nhau, extended statistics | GoCardless: `n_distinct` lệch 100 lần |
| [03-02 Chi phí, LIMIT và join](03-02-chi-phi-limit-join.md) | Bẫy `LIMIT`, chọn kiểu join, `work_mem`, can thiệp khi khẩn cấp | Dùng tiếp case GoCardless |

Plan đổi theo thời gian, generic plan và ghim plan: [01-07](../01-truc-kien-truc/01-07-plan-stability.md).
