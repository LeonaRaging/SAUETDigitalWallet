# Kết quả I5: Hàng đợi chuyển tiền với RabbitMQ

Khi tải tăng đột biến lên 500 req/s trong một phút, phiên bản có hàng đợi giữ p95 của toàn bộ API ở **2,0 s thay vì 7,0 s**, gửi được nhiều request hơn và **hồi phục ngay** sau đỉnh (p99 37 ms so với 2,6 s). Với ví nóng (mọi lệnh chuyển vào một ví), p99 giảm từ **462 ms xuống 62 ms**. Cái giá là lệnh chuyển không còn xong ngay: API trả 202, tiền thực sự chuyển xong sau vài chục mili giây khi tải thường, nhưng **tới khoảng 1 phút** trong đỉnh tải và **1,5 phút** khi quá tải kéo dài. Hàng đợi không tăng sức xử lý của máy; nó dời phần việc nặng ra khỏi request để phần còn lại của hệ thống vẫn trả lời được.

Thuộc tính chất lượng cải thiện: **hiệu năng khi tải tăng đột biến** và **khả năng mở rộng** (phần nhận lệnh và phần xử lý tách rời). Tính đúng đắn của I1 + I2 giữ nguyên, kể cả khi RabbitMQ giao lại message.

## 1. Thay đổi

| | Vấn đề | Giải pháp |
| --- | --- | --- |
| **Nhận lệnh** | Mỗi lệnh chuyển tiền chạy hết transaction DB trong request. Khi request dồn tới, luồng Tomcat và kết nối DB bị chiếm, mọi endpoint chậm theo. | `POST /transfer` chỉ kiểm tra nhanh (ví nhận tồn tại, không tự chuyển cho mình), ghi trạng thái **PENDING** vào Redis, đưa lệnh vào RabbitMQ, chờ RabbitMQ xác nhận (publisher confirm) rồi trả **202** kèm `referenceCode`. |
| **Hàng đợi** | | Exchange `transfers` chia lệnh vào 4 hàng đợi theo `sourceWalletId % 4`: lệnh của một ví luôn vào cùng hàng đợi và được xử lý đúng thứ tự gửi. Mỗi hàng đợi tối đa 10.000 lệnh; đầy thì RabbitMQ từ chối và app trả **503** thay vì nhận lệnh rồi bỏ. |
| **Xử lý** | | `TransferQueueListener`, một luồng cho mỗi hàng đợi, gọi **đúng `TransferUseCase.transfer()` cũ** (I1 + I2 + I3 không đổi), rồi ghi **COMPLETED** hoặc **REJECTED** (ví dụ không đủ số dư). Lỗi nghiệp vụ không bao giờ được thử lại; lỗi hạ tầng được thử lại tối đa 3 lần. |
| **Tra trạng thái** | | `GET /transactions/{referenceCode}/status` đọc trạng thái từ Redis; chỉ chủ ví gửi mới xem được. |

Patterns trong slide: **Queue-Based Load Leveling** (Thiết kế cho hiệu năng & chịu tải; RabbitMQ là công nghệ ví dụ của slide) và kiến trúc **event-driven** (3 Architecture styles). Về Hexagonal: consumer là một **driving adapter thứ hai** bên cạnh REST controller, gọi cùng một use case; lõi chuyển tiền không đổi một dòng. Việc RabbitMQ có thể giao một message nhiều lần (at-least-once) an toàn nhờ I1: xử lý lại một lệnh đã xong chỉ trả về giao dịch cũ.

Bật/tắt bằng `APP_TRANSFER_ASYNC` mà không đổi code. I4 (circuit breaker, throttling) bật ở cả hai cấu hình.

## 2. Cách đo

- **Cùng một bản build `v5-queue` (`c1a3fe6`), hai cấu hình, cùng một phiên Kaggle:** `v5-sync` (`APP_TRANSFER_ASYNC=false`, chuyển tiền trả 200 như v4) và `v5-async` (`true`, trả 202). Bộ test `6ef40ad`. Mỗi bài test chạy lần lượt cho hai cấu hình, đảo thứ tự xen kẽ.
- **Máy:** Intel Xeon 2.20 GHz, 2 lõi vật lý × 2 luồng. App + MySQL + Redis + **RabbitMQ** ghim vào CPU 0,2: broker là một phần hệ thống của mình nên chi phí CPU của nó được tính. k6 và ngân hàng giả ở CPU 1,3.
- **Sau mỗi bài test:** chờ hàng đợi hết rồi mới chạy money check; đọc mọi trạng thái trong Redis để tính **thời gian một lệnh chờ** (từ lúc trả 202 tới lúc chuyển xong) và thời gian hàng đợi cần để hết sau khi k6 dừng.
- **Bài spike:** 50 req/s trong 2 phút, đỉnh trong 1 phút, rồi 50 req/s trong 3 phút; hỗn hợp request như bài load. Chạy ở hai mức đỉnh: 300 req/s (phiên chính) và **500 req/s** (một phiên riêng, cùng commit, xem mục 6).

## 3. Spike: queue-based load leveling

![Spike 500 req/s: độ trễ theo pha, và thời gian trả lời so với thời gian chuyển xong](figures/i5-spike.png)

Trong phút đỉnh 500 req/s:

| | v5-sync | v5-async |
| --- | --- | --- |
| p95, mọi request | 7,0 s | **2,0 s** |
| Trung vị, mọi request | 5,6 s | **1,1 s** |
| Xem số dư: p95 | 6,9 s | **1,6 s** |
| Request gửi được trong phút đỉnh | 22.375 (373 req/s) | **26.819 (447 req/s)** |
| Request k6 không gửi kịp (cả bài) | 5.375 | **931** |
| p99 trong 3 phút sau đỉnh | 2,6 s | **37 ms** |
| Lệnh chuyển: API trả lời, p95 | 7,0 s | **2,1 s** |
| Lệnh chuyển: tiền chuyển xong, p95 | 7,0 s (trong request) | 56,9 s (chờ trong hàng đợi) |
| Lỗi, money check | 0 %, OK | 0 %, OK |

Nhận xét:

- **Hàng đợi hứng đỉnh tải đúng như pattern mô tả.** 14.453 lệnh chuyển vào hàng đợi trong lúc đỉnh; 4 consumer xử lý đều tay, và hàng đợi đã hết trước khi bài test kết thúc. Không lệnh nào mất, không lệnh nào treo PENDING.
- **Cả những request không liên quan tới chuyển tiền cũng nhanh hơn** (xem số dư p95 6,9 → 1,6 s), vì phần việc DB nặng nhất đã rời khỏi request và chỉ còn tối đa 4 transaction chuyển tiền chạy cùng lúc.
- **Hồi phục ngay sau đỉnh.** Bản đồng bộ còn kéo đuôi vài giây (p99 2,6 s) để xả các request đang xếp hàng trong Tomcat; bản hàng đợi về bình thường ngay.
- **Cái giá:** người dùng nhận 202 trong ~2 s, nhưng tiền chuyển xong sau gần 1 phút (p95 57 s). Đây đúng là lưu ý của slide: "người dùng phải chờ kết quả".
- **Async vẫn chậm tới 2 s trong đỉnh**, vì mọi thứ dùng chung một lõi CPU: nhận 202, đọc số dư, consumer và RabbitMQ đều tranh CPU. Hàng đợi chỉ san đều phần việc chuyển tiền, không tạo thêm CPU.
- **Ở đỉnh 300 req/s, bản đồng bộ chưa quá tải** (p95 48 ms, không lỗi) nên hàng đợi không có gì để cứu; bản async còn chậm hơn một chút (p95 66 ms) và lệnh chờ tới 16 s. Hàng đợi chỉ có lợi khi tải thật sự vượt sức chứa.

## 4. Ví nóng: ít tranh chấp khóa hơn

![Ví nóng, stress và thời gian chờ trong hàng đợi](figures/i5-hot-stress.png)

| Ví nóng, 100 req/s | v5-sync | v5-async |
| --- | --- | --- |
| p50 / p95 / p99 | 15 / 47 / 462 ms | **9 / 29 / 62 ms** |
| max | 1.171 ms | **260 ms** |
| Lệnh chờ trong hàng đợi: p50 / p95 | | 24 / 87 ms |

Bản đồng bộ để hàng chục luồng Tomcat cùng giành khóa dòng của một ví; bản hàng đợi chỉ có tối đa 4 consumer chạm vào nó. Đuôi độ trễ giảm 7 lần, trong khi lệnh chỉ chờ trong hàng đợi vài chục mili giây. Đây là kết quả tốt nhất của I5 ở tải bình thường.

## 5. Tải thường và quá tải kéo dài

| Bài test | v5-sync p95 | v5-async p95 | Gửi được (sync / async) | Async: lệnh chờ, trung vị | Hàng đợi hết sau |
| --- | --- | --- | --- | --- | --- |
| Load 100 req/s, 10 phút | 28,7 ms | 25,9 ms | 60.001 / 60.001 | 21 ms | < 1 s |
| Stress 100 | 38,7 ms | 46,1 ms | 12.000 / 12.001 | 26 ms | < 1 s |
| Stress 200 | 2,1 s | **0,7 s** | 23.652 / 23.904 | 40 s | 29 s |
| Stress 300 | 5,6 s | **3,9 s** | 26.386 / 34.916 | 95 s | 80 s |
| Stress 400 | 6,8 s | **5,8 s** | 28.118 / 35.332 | 98 s | 83 s |

- **Tải thường (100 req/s):** gần như như nhau; trung vị của bản async thấp hơn (15 → 9 ms) vì 202 trả về sớm, p99 cao hơn một chút (42 → 55 ms). Lệnh chờ trong hàng đợi chỉ ~20 ms.
- **Quá tải kéo dài:** API của bản async nhanh hơn và nhận được nhiều request hơn, nhưng **hàng đợi chỉ dài ra**: ở 300 req/s một lệnh chờ trung bình 95 s. Tốc độ chuyển tiền xong thực tế của bản async ở mức này khoảng 60 lệnh/s (12.125 lệnh trong 200 s), **thấp hơn** bản đồng bộ (ước tính ~77 lệnh/s từ tỉ lệ chuyển tiền 35 % trong hỗn hợp), vì chỉ có 4 consumer và RabbitMQ lấy thêm CPU. Hàng đợi hợp với đỉnh ngắn, không thay thế được việc tăng sức xử lý khi tải cao kéo dài.
- Tải tối đa duy trì được (p95 < 500 ms, lỗi < 1 %) vẫn là **100 req/s** cho cả hai.

## 6. Tính đúng đắn

- **UC1:** cả hai 50/50 vòng trừ tiền đúng một lần. Ở bản async, 20 bản sao cùng `Idempotency-Key` chỉ tạo một message trong hàng đợi.
- **UC2:** cả hai 200/200 vòng chỉ một lệnh thành công, không sai số dư. Bản đồng bộ trả 400 cho lệnh thua; bản async nhận cả hai (202) rồi lệnh thua thành **REJECTED** vì hai lệnh của cùng một ví nằm cùng hàng đợi và chạy lần lượt.
- **Money check OK** ở load, hot, spike 300 và spike 500. Mọi lệnh trong hàng đợi đều COMPLETED hoặc REJECTED, không lệnh nào treo PENDING.
- Bài spike 500 req/s chạy trong một phiên Kaggle riêng (cùng commit), vì ở phiên chính mức 300 req/s chưa làm bản đồng bộ quá tải. Mỗi bài test so sánh hai cấu hình trong cùng một phiên, nên kết luận của từng bài vẫn công bằng.

## 7. Hạn chế còn lại

- **Đổi hợp đồng API.** Chuyển tiền trả 202 và client phải hỏi trạng thái; số dư chưa đổi ngay sau 202 (nhất quán sau, eventual consistency).
- **Ghi PENDING vào Redis và gửi vào RabbitMQ không nguyên tử.** App chết giữa hai bước thì lệnh treo PENDING (tiền không sai vì chưa làm gì). Cách đúng: **Transactional Outbox**.
- **Message lỗi hạ tầng 3 lần bị bỏ** và lệnh treo PENDING; cần dead-letter queue để xem lại.
- **Số consumer cố định 4.** Tăng lên sẽ xả hàng đợi nhanh hơn nhưng lại tăng tranh chấp DB; chưa đo các mức khác.
- **Chỉ chuyển tiền đi qua hàng đợi;** topup/withdraw vẫn đồng bộ và vẫn gọi ngân hàng trong transaction (hạn chế của I4).
- **Trên Kaggle mọi thứ dùng chung một lõi**, nên lợi ích lớn nhất của kiến trúc này (chạy consumer trên máy khác, mở rộng phần nhận và phần xử lý riêng) không đo được, chỉ mô tả được.

## Dữ liệu gốc

[`../stress-test/results/v5-sync_vs_v5-async/`](../stress-test/results/v5-sync_vs_v5-async/), mỗi cấu hình một thư mục:

- `<test>.json`, `<test>.txt`: tóm tắt và output đầy đủ của k6; số liệu theo pha lấy từ `{scenario:load,phase:...,name:...}`
- `<test>_queue.json`: số lệnh vào hàng đợi, COMPLETED / REJECTED / PENDING, thời gian chờ (p50, p95, p99, max), thời gian hàng đợi cần để hết sau bài test
- `<test>_money.json`: kết quả money check
- `spike_300.*`: phiên chính; `spike_500.*`: phiên riêng chỉ chạy spike 500 req/s
- `machine.txt`: CPU, commit và cấu hình của phiên chính; `machine_spike500.txt`: của phiên spike 500
