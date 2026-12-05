# Kết quả I4: Circuit breaker và rate limiting

Khi ngân hàng bên ngoài hỏng 3 phút, phiên bản không có bảo vệ **sập toàn bộ**: p95 lên 10 s (giới hạn chờ của k6) và 69 % request lỗi, kể cả xem số dư và chuyển tiền vốn không gọi ngân hàng. Có circuit breaker, app vẫn chạy bình thường trong lúc ngân hàng hỏng: p95 26 ms, 0 % lỗi; topup/withdraw nhận ngay câu trả lời "ngân hàng không khả dụng" (503). Rate limiting chặn 87 % request của một user gửi 150 req/s và giảm một nửa độ trễ đuôi của user bình thường (p95 70 → 36 ms). Khi không có sự cố, hai cơ chế này gần như không tốn gì.

Thuộc tính chất lượng cải thiện: **availability** (tính sẵn sàng, khả năng chịu lỗi) và **security** (chống lạm dụng). Tính đúng đắn của I1 + I2 giữ nguyên.

## 1. Thay đổi

| | Vấn đề | Giải pháp |
| --- | --- | --- |
| **Ngân hàng** | Ở v3, topup và withdraw không gọi ngân hàng nào, nên không thể hiện được việc phụ thuộc hệ thống bên ngoài. | Port ra `BankGatewayPort` + `HttpBankGatewayAdapter` gọi một ngân hàng giả (`mock_bank.py`) có thể chỉnh độ chậm và tỉ lệ lỗi khi đang chạy. Topup lấy tiền từ ngân hàng **trước** khi cộng ví; withdraw trừ ví **trước** rồi mới chi tiền. Ngân hàng lỗi → `BankUnavailableException` → transaction rollback → 503. |
| **Circuit breaker** | Lời gọi ngân hàng nằm trong transaction, nên mỗi topup/withdraw giữ một kết nối DB (pool có 10) trong lúc chờ. Ngân hàng chậm 2 s → pool cạn → mọi request cần DB phải chờ: lỗi dây chuyền (cascading failure). | **Decorator** `ResilientBankGatewayAdapter` bọc adapter HTTP bằng circuit breaker của Resilience4j: xét 20 lời gọi gần nhất, ≥ 50 % lỗi hoặc chậm hơn 500 ms thì **mở**; khi mở, trả 503 ngay không gọi ngân hàng; sau 5 s cho 3 lời gọi thử (half-open). Timeout đọc 1 s thay vì 10 s. |
| **Rate limiting** | Một user có thể gửi bao nhiêu request cũng được, chiếm CPU của mọi user khác. | `RateLimitFilter` chạy ngay sau filter JWT, mỗi user tối đa 20 request/s, vượt quá trả **429** ngay, trước khi chạm controller, DB hay Redis. |

Cả ba đều là adapter mới phía sau port hoặc filter ở rìa; domain không đổi, application chỉ thêm một lời gọi `BankGatewayPort`. Breaker và rate limit bật/tắt bằng cấu hình (`APP_BANK_RESILIENCE_ENABLED`, `APP_RATELIMIT_ENABLED`) mà không đổi code.

## 2. Cách đo

- **Cùng một bản build, hai cấu hình, cùng một phiên Kaggle:** `v4-unguarded` (tắt cả hai cờ: gọi ngân hàng thẳng, timeout 10 s, không giới hạn) và `v4-resilience` (bật cả hai). Khác biệt vì thế chỉ đến từ breaker và rate limiter. Mỗi bài test chạy lần lượt cho hai cấu hình, đảo thứ tự xen kẽ.
- **Máy:** Intel Xeon 2.20 GHz, 2 lõi vật lý × 2 luồng. App + MySQL + Redis ghim vào CPU 0,2; k6 và ngân hàng giả ghim vào CPU 1,3 (ngân hàng đóng vai hệ thống bên ngoài, không được lấy CPU của app).
- **Commit:** bộ test `df9e51b` (bài UC2 chạy lại với `4227e9f`, xem mục 5); app `v4-resilience` = `4c49fbc`.
- **Bài test mới:**

| Bài test | Mô tả |
| --- | --- |
| bank_fault | 100 req/s trong 7 phút, hỗn hợp như bài load. Phút 2–5: ngân hàng lỗi 50 % và chậm 2 s mỗi lời gọi. Phút 5–7: hồi phục. Mỗi request được gắn nhãn pha (trước / lỗi / sau). Trong pha lỗi, 503 trên topup/withdraw được tính là câu trả lời đúng; hết giờ thì vẫn là lỗi. |
| abuse | 100 req/s từ 300 user bình thường, cộng thêm một user gửi 150 req/s xem số dư, trong 5 phút. Số liệu của user bình thường được tách riêng. |

Các bài load, stress, UC1, UC2 và money check như ở [i1-i2-results.md](i1-i2-results.md), mục 2.

## 3. Ngân hàng lỗi: circuit breaker

![Bài bank_fault: độ trễ p95 và tỉ lệ lỗi theo pha](figures/i4-bank-fault.png)

Trong 3 phút ngân hàng lỗi:

| | v4-unguarded | v4-resilience |
| --- | --- | --- |
| p95, mọi request | 10 s (hết giờ) | **26 ms** |
| Request lỗi | 69,3 % | **0 %** |
| Xem số dư: p95 / lỗi | 10 s / 48,5 % | **2,7 ms / 0 %** |
| Chuyển tiền: p95 / lỗi | 10 s / 79,3 % | **30 ms / 0 %** |
| Topup: p95 / lỗi | 10 s / 84,4 % | **7 ms / 0 %** |
| Request k6 không gửi kịp (cả bài) | 11.912 | **0** |
| Trả 503 "ngân hàng không khả dụng" (cả bài) | 49 | 2.755 |
| Money check | OK | OK |

Nhận xét:

- **Lỗi dây chuyền là có thật.** Xem số dư và chuyển tiền không hề gọi ngân hàng, nhưng ở v4-unguarded chúng hỏng gần như nặng bằng topup. Các topup/withdraw chờ ngân hàng 2 s giữ hết 10 kết nối DB, nên mọi request khác xếp hàng cho tới khi hết giờ. Chỉ 49 request nhận được 503; phần còn lại hết giờ trước khi ngân hàng kịp trả lời.
- **Breaker cô lập ngân hàng khỏi phần còn lại của app.** Khi breaker mở, topup/withdraw trả 503 trong vài mili giây mà không giữ kết nối DB, nên xem số dư và chuyển tiền chạy như không có sự cố. Người dùng mất tạm thời chức năng nạp/rút, nhưng không mất cả ứng dụng (graceful degradation).
- **Log của breaker cho thấy đúng chu trình của pattern** ([`bank_fault_breaker.log`](../stress-test/results/v4-unguarded_vs_v4-resilience/v4-resilience/bank_fault_breaker.log)): mở lúc 03:55:48; sau đó cứ 5 s thử lại (29 lần half-open, 28 lần thử thất bại và mở lại); đóng lúc 03:58:47, tức 179 s sau khi mở, khớp với 3 phút ngân hàng hỏng. Breaker tự phát hiện ngân hàng đã khỏe mà không cần ai can thiệp.
- **Sau khi ngân hàng hồi phục, cả hai đều trở lại bình thường** (p95 25–29 ms). Khác biệt chỉ nằm ở 3 phút sự cố.
- **Không mất tiền:** ngân hàng lỗi → rollback, nên money check OK ở cả hai.

## 4. Một user lạm dụng: rate limiting

![Bài abuse: độ trễ của user bình thường và lượng request của kẻ lạm dụng được xử lý](figures/i4-abuse.png)

| | v4-unguarded | v4-resilience |
| --- | --- | --- |
| User bình thường: p50 / p95 / p99 | 16 / 70 / 167 ms | 15 / **36** / **83** ms |
| User bình thường: request lỗi | 0 % | 0 % |
| Request của kẻ lạm dụng được xử lý | 150 req/s | **20 req/s** |
| Số 429 trả cho kẻ lạm dụng | 0 | 39.000 / 45.001 (87 %) |

- Giới hạn đúng như cấu hình: 45.001 − 39.000 = 6.001 request được xử lý trong 300 s, tức 20 req/s.
- **Độ trễ đuôi của user bình thường giảm một nửa** (p95 70 → 36 ms, p99 167 → 83 ms). 130 req/s bị chặn ở filter, không đi tới DB hay Redis, nên không còn tranh CPU với user khác.
- **Tác dụng nhỏ hơn dự đoán ban đầu.** Không có rate limit, app vẫn không sập: request của kẻ lạm dụng là đọc số dư, được Redis (I3) trả rất rẻ, nên tổng 250 req/s vẫn trong sức chứa với loại request này. Rate limit bảo vệ độ trễ của user bình thường, chứ không phải cứu app khỏi sập trong bài này. Với request đắt hơn (chuyển tiền, lịch sử dài), tác dụng sẽ lớn hơn.

## 5. Khi không có sự cố, và tính đúng đắn

| Bài test | v4-unguarded p95 | v4-resilience p95 | Lỗi (cả hai) |
| --- | --- | --- | --- |
| Load 100 req/s, 10 phút | 24,6 ms | 25,7 ms | 0 % |
| Stress 100 req/s | 35,0 ms | 35,5 ms | 0 % |
| Stress 200 req/s | 1,9 s | 1,7 s | 0 % |
| Stress 300 req/s | 5,0 s | 5,0 s | 0 % |
| Stress 400 req/s | 6,6 s | 6,4 s | 0 % |

- **Chi phí của breaker và rate limiter khi mọi thứ bình thường không đo được** (chênh lệch nằm trong nhiễu). Cả hai vẫn bão hòa ở khoảng 200 req/s; tải tối đa duy trì được (p95 < 500 ms, lỗi < 1 %) vẫn là 100 req/s. I4 không nhằm tăng thông lượng.
- **UC1:** cả hai 50/50 vòng trừ tiền đúng một lần, không trừ thừa. **UC2:** cả hai 200/200 lệnh thua nhận 400, không vòng nào cả hai lệnh cùng thành công, không sai số dư.
- **Money check:** OK ở mọi bài load, bank_fault, abuse.
- **Lần chạy UC2 đầu tiên của v4-resilience báo 187 vòng "sai số dư"** ([`uc2_before_fix.txt`](../stress-test/results/v4-unguarded_vs_v4-resilience/v4-resilience/uc2_before_fix.txt)). Đó là lỗi của script test: UC2 gửi các vòng liên tục từ một user, khoảng 150 req/s, nên rate limiter trả 429 cho 92 % request, kể cả các lần đọc số dư mà script dùng để kiểm tra. Không vòng nào cả hai lệnh cùng thành công. Sau khi thêm 0,5 s nghỉ giữa các vòng (commit `4227e9f`), UC2 được chạy lại cho cả hai cấu hình trong cùng một phiên và đều sạch. Chính sự cố này cũng là một bằng chứng rằng rate limiter hoạt động.

## 6. Hạn chế còn lại

- **Gọi ngân hàng bên trong transaction DB.** Đơn giản và an toàn về tiền nhờ rollback, nhưng chính điều này làm lỗi ngân hàng lan sang DB. Breaker giảm thiệt hại chứ không loại bỏ nguyên nhân. Cách triệt để là tách lời gọi ngân hàng khỏi transaction (saga / outbox, hướng của I5).
- **Topup: nếu ngân hàng đã trừ tiền mà ghi DB lỗi thì không có bước hoàn tiền.** Cần giao dịch bù (compensation). `Idempotency-Key` được gửi kèm làm `reference` để ngân hàng thật có thể chống trừ hai lần khi app gửi lại.
- **Login/register chưa bị giới hạn**, vì toàn bộ bài test đi từ một IP. Khi triển khai thật nên giới hạn theo IP ở gateway (Nginx) phía trước app. Kế hoạch ban đầu có một gateway riêng; không làm vì trên Kaggle nó là thêm một tiến trình dùng chung lõi CPU với app, và I3 đã cho thấy chi phí đó.
- **Bộ đếm rate limit nằm trong bộ nhớ của một instance.** Chạy nhiều instance thì cần bộ đếm chung (ví dụ trong Redis) hoặc đặt ở gateway.
- **Một kịch bản lỗi ngân hàng** (50 % lỗi + 2 s chậm). Chưa thử ngân hàng chết hẳn hay chỉ chậm mà không lỗi, và mới có một lần đo theo cặp.

## Dữ liệu gốc

[`../stress-test/results/v4-unguarded_vs_v4-resilience/`](../stress-test/results/v4-unguarded_vs_v4-resilience/), mỗi cấu hình một thư mục:

- `<test>.json`: tóm tắt của k6; số liệu ở trên lấy từ `{scenario:load}` (user bình thường) và `{scenario:load,phase:...,name:...}` (theo pha và loại request)
- `<test>.txt`: output đầy đủ của k6
- `<test>_money.json`: kết quả money check
- `bank_fault_breaker.log`: các lần chuyển trạng thái của circuit breaker (rỗng ở v4-unguarded vì không có breaker)
- `uc2.*`: lần chạy lại sau khi sửa script; `uc2_before_fix.*`: lần chạy đầu
- `machine.txt`: CPU, commit và cấu hình của lần chạy chính; `machine_uc2_rerun.txt`: của lần chạy lại UC2
