# Kết quả I3: Phân trang, index và cache đọc Redis (CQRS)

I3 làm endpoint lịch sử giao dịch nhanh hơn khoảng **5 lần** (p95 200 → 37 ms, p99 477 → 50 ms khi mỗi user có 200 giao dịch cũ). Khi quá tải, v3 xử lý được thêm khoảng 5–10 % request và có tỉ lệ lỗi chỉ bằng một nửa ở mức 600 req/s. Cái giá phải trả là đuôi độ trễ ở tải thường tăng nhẹ (p95 35 → 44 ms), vì Redis dùng chung một lõi CPU với app và MySQL.

Thuộc tính chất lượng cải thiện: **hiệu năng** (performance: độ trễ, thông lượng) và **khả năng mở rộng** (scalability) của phía đọc. Tính đúng đắn của I1 + I2 vẫn giữ nguyên.

## 1. Thay đổi

| | Vấn đề ở v2 | Giải pháp |
| --- | --- | --- |
| **Phân trang** | `GET /transactions` trả về **toàn bộ** lịch sử. User có 200 giao dịch nhận 200 dòng mỗi lần gọi, và chi phí tăng theo độ dài lịch sử. | Tham số `page`, `size` (mặc định 20, giới hạn 1..100). Repository dùng `Pageable`, sắp xếp `createdAt DESC, id DESC`. Chi phí mỗi request giờ cố định, không phụ thuộc lịch sử dài bao nhiêu. |
| **Index** | Bảng `transactions` không có index cho `source_wallet_id` / `target_wallet_id` + `created_at`. Truy vấn lịch sử phải quét và sắp xếp nhiều dòng. | Hai index `idx_tx_source_created (source_wallet_id, created_at)` và `idx_tx_target_created (target_wallet_id, created_at)`. Không dùng `DESC` để MySQL có thể gộp hai index cho điều kiện `OR` (index merge) rồi đọc ngược. |
| **Cache đọc Redis (CQRS)** | Mọi lần đọc ví, số dư, tài khoản ngân hàng đều đi thẳng vào MySQL, cạnh tranh với các lệnh ghi. | Tách phía đọc ra các **query port** riêng (`WalletQueryPort`, `LinkedBankQueryPort`). Adapter `adapter/out/cache/` dùng mẫu **cache-aside** với Redis: đọc cache trước, trượt thì đọc MySQL rồi ghi vào cache. |

Chi tiết cache:

- **Xóa cache sau khi commit:** `ReadCacheEvictor` đăng ký với `TransactionSynchronizationManager`, chỉ xóa key khi transaction ghi đã commit. Nếu xóa trước commit, một request đọc chen vào có thể nạp lại số dư cũ.
- **TTL:** 60 s cho ví và tài khoản ngân hàng; 1 giờ cho ánh xạ `wallet:user:{userId}` → `walletId` (gần như không đổi).
- **Redis hỏng thì quay về MySQL:** mọi lỗi Redis được bắt và ghi log, request vẫn đọc từ DB. Cache chỉ giúp nhanh hơn, không phải điều kiện để hệ thống chạy.
- **Giữ đúng Hexagonal:** domain và application không import Redis hay Jackson; mọi thứ liên quan cache nằm trong `adapter/out/cache/`.

## 2. Cách đo

- **Cùng một phiên Kaggle, cùng một máy**, như ở I1 + I2: notebook `digitalwallet-stress-test/v2/LoadTest.ipynb` chạy mỗi bài test lần lượt cho cả hai phiên bản, đảo thứ tự xen kẽ.
- **Máy:** Intel Xeon 2.20 GHz, 2 lõi vật lý × 2 luồng. App + MySQL + **Redis** ghim vào CPU 0,2 (lõi vật lý 0); k6 ghim vào CPU 1,3. Cả v2 lẫn v3 đều có Redis chạy cùng lõi (v2 không dùng), nên điều kiện CPU như nhau.
- **Redis được `FLUSHALL` trước mỗi bài test**, nên mỗi lần đo đều bắt đầu với cache rỗng.
- **Commit:** bộ test `84809b2`; `v2-consistency` = `aa83723` (I1 + I2); `v3-cqrs-cache` = `7e4cf5f` (I3).
- **Bài test:** load (100 req/s, 10 phút, 300 user), history (100 req/s, 5 phút, mỗi user có sẵn 200 giao dịch), stress (100 → 800 req/s, mỗi mức 2 phút), money check sau load và history. Mô tả đầy đủ ở [i1-i2-results.md](i1-i2-results.md), mục 2.

## 3. Độ trễ ở tải thường (100 req/s)

![Độ trễ p50/p95/p99 trước và sau I3](figures/i3-latency.png)

| Bài test | | p50 | p95 | p99 | max |
| --- | --- | --- | --- | --- | --- |
| History (200 giao dịch/user) | v2 | 24,3 ms | 200,2 ms | 476,8 ms | 2.342 ms |
| | v3 | **10,0 ms** | **37,4 ms** | **49,6 ms** | **165 ms** |
| Load | v2 | 16,9 ms | 34,9 ms | 52,1 ms | 199 ms |
| | v3 | 14,9 ms | 43,9 ms | 65,4 ms | 187 ms |

- **History:** p95 giảm 5,4 lần, p99 giảm 9,6 lần, max giảm 14 lần. v2 còn để k6 không gửi kịp 11 request; v3 không còn request nào bị bỏ.
- **Load:** trung vị nhanh hơn một chút (16,9 → 14,9 ms) vì nhiều lần đọc trúng cache, nhưng p95/p99 chậm hơn khoảng 9–13 ms (xem mục 5).

## 4. Stress

![Stress: thông lượng, độ trễ p95 và tỉ lệ lỗi theo mức tải](figures/i3-stress.png)

| Tải mục tiêu (req/s) | v2 đạt được | v3 đạt được | v2 p95 | v3 p95 | v2 lỗi | v3 lỗi |
| --- | --- | --- | --- | --- | --- | --- |
| 100 | 100 | 100 | 39 ms | 50 ms | 0 % | 0 % |
| 200 | 193,5 | 190,9 | 4,1 s | 4,2 s | 0 % | 0 % |
| 300 | 188,6 | **210,2** | 6,4 s | 5,7 s | 0 % | 0 % |
| 400 | 197,7 | **208,2** | 8,0 s | 7,6 s | 0,05 % | 0,03 % |
| 500 | 204,3 | **212,9** | 9,3 s | 9,2 s | 1,15 % | 1,35 % |
| 600 | 203,7 | **221,1** | 10 s | 10 s | 35,48 % | **18,17 %** |
| 800 | 251,1 | 248,3 | 10 s | 10 s | 90,74 % | 92,95 % |

Nhận xét:

- **Cả hai vẫn bão hòa ở khoảng 200–220 req/s.** Tải tối đa duy trì được (p95 < 500 ms, lỗi < 1 %) là **100 req/s cho cả hai**. Giới hạn vẫn là một lõi CPU dùng chung cho app, MySQL và Redis.
- **Khi quá tải (300–600 req/s), v3 xử lý được thêm 5–11 % request** và ở 600 req/s chỉ lỗi 18 % so với 35 % của v2. Mỗi lần đọc trúng cache tiết kiệm công việc cho MySQL, nên lượng CPU còn lại phục vụ được thêm request.
- Ở 800 req/s cả hai đều sụp (phần lớn request hết thời gian chờ 10 s); khác biệt ở mức này là nhiễu.
- **Tính đúng đắn giữ nguyên:** mọi money check đều OK, không có lỗi 409 nào ở cả hai phiên bản.

## 5. Vì sao tải thường lại chậm hơn ở đuôi

Ở tải load 100 req/s và stress 100 req/s, p95/p99 của v3 cao hơn v2 khoảng 10–25 ms. Nguyên nhân:

- **Redis chạy cùng lõi CPU với app và MySQL.** Khi Redis đang xử lý, các luồng của app phải chờ lượt CPU. Trên một lõi vật lý, mỗi tiến trình thêm vào đều lấy bớt thời gian của các tiến trình khác.
- **Mỗi lần đọc cache có thêm một vòng mạng và một lần chuyển đổi JSON.** Với các truy vấn vốn đã rẻ (đọc một ví theo khóa chính, MySQL đã có sẵn trong buffer pool), Redis không nhanh hơn MySQL bao nhiêu, nhưng lần trượt cache lại tốn thêm một vòng.
- **Cache-aside có thêm việc khi ghi:** mỗi giao dịch xóa vài key sau commit.

Đây là **đánh đổi của cache ngoài tiến trình trên một máy**. Một cache trong tiến trình (Caffeine) sẽ không có vòng mạng, nhưng không dùng chung được giữa nhiều instance của app. Redis có lợi khi hệ thống mở rộng ngang (nhiều instance cùng đọc một cache, cache tách khỏi máy chạy app), và khi truy vấn đọc thật sự đắt như lịch sử giao dịch.

## 6. Hạn chế còn lại

- **Cache-aside có thể giữ dữ liệu cũ tối đa 60 s** trong một trường hợp hiếm: request đọc trượt cache, đọc số dư cũ từ DB, rồi ghi vào cache **sau khi** request ghi đã commit và xóa key. TTL 60 s giới hạn thời gian sai lệch này. Mọi lệnh ghi vẫn kiểm tra số dư bằng câu `UPDATE` nguyên tử của I2, nên số liệu hiển thị có thể cũ nhưng tiền không bao giờ sai.
- **Chưa đo tỉ lệ trúng cache.** Lần đo sau nên ghi `redis-cli INFO stats` (`keyspace_hits`, `keyspace_misses`) sau mỗi bài test.
- **Chưa tách riêng tác dụng của từng phần.** Phần lớn cải thiện ở bài history nhiều khả năng đến từ phân trang + index chứ không phải Redis. Muốn biết chắc cần đo thêm một phiên bản chỉ có phân trang + index, không có Redis.
- **Phân trang thay đổi API:** `GET /transactions` giờ chỉ trả trang đầu (20 giao dịch). Client cũ cần gọi thêm `page` để lấy phần còn lại.
- **Mới có một lần đo theo cặp.** Kết quả history chênh lệch lớn nên đáng tin; các khác biệt nhỏ ở tải thường và stress nên được xác nhận bằng thêm một hai phiên đo.

## Dữ liệu gốc

[`../stress-test/results/v2-consistency_vs_v3-cqrs-cache/`](../stress-test/results/v2-consistency_vs_v3-cqrs-cache/), mỗi phiên bản một thư mục:

- `<test>.json`: tóm tắt của k6 (`--summary-export`); số liệu ở trên lấy từ `http_req_duration{scenario:load}`, không tính các request chuẩn bị dữ liệu
- `<test>.txt`: output đầy đủ của k6
- `<test>_money.json`: kết quả money check
- `machine.txt`: thông tin CPU và commit đã đo
