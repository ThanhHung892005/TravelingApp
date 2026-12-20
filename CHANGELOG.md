# Nhật ký thay đổi

Ghi lại những gì đã thay đổi hoặc sửa theo yêu cầu. Mục mới nhất ở trên cùng.

## 20/12/2026 - đặt vùng chạy Vercel ở Singapore
- `backend/vercel.json`: thêm `"regions": ["sin1"]`. Trước đó function chạy ở `iad1` (Mỹ) còn Neon ở Singapore nên mỗi lượt gọi database mất ~250 ms; API có database mất 1-2 giây. Kết quả sau khi sửa sẽ đo lại.

## 20/12/2026 - mở OTP email trên Vercel, bỏ init_db khi chạy trên Vercel
- Vercel Production: thêm `SMTP_USER`, `SMTP_PASSWORD`, gỡ `DEMO_EXPIRES_AT` (mở lại đăng ký, OTP, quên mật khẩu, Google). Tài khoản mẫu vẫn dùng được.
- `main.py`: không chạy `init_db()` khi có biến `VERCEL` (khởi động nguội mất ~58 giây vì tạo bảng/migrate trên Neon). Chạy local/Docker vẫn tự khởi tạo.
- Lưu ý: `vercel deploy` từ thư mục `backend/` lỗi vì Root Directory đã đặt là `backend`; dùng `vercel redeploy <url>` hoặc push lên `main`.

## 20/12/2026 - gửi OTP qua email thật (SMTP Gmail)
- `backend/app/mailer.py` (mới): gửi mã OTP bằng `smtplib` (Gmail cổng 465 SSL, hoặc STARTTLS nếu đổi cổng), không thêm thư viện.
- `routers/auth.py` `/auth/otp/send`: nếu có `SMTP_USER` + `SMTP_PASSWORD` thì gửi mail; gửi lỗi thì trả 502 và KHÔNG lưu mã (không tốn lượt xin). Chưa cấu hình thì như cũ: in mã ra log server.
- `config.py`: thêm `smtp_host/port/user/password/from/timeout_seconds`.
- `tests/test_mailer.py`: 4 test với SMTP giả. Chưa gửi thử mail thật vì cần mật khẩu ứng dụng của Gmail.

## 20/12/2026 - chuẩn bị backend để deploy Vercel

- Thêm `backend/index.py` (điểm vào `app`), `backend/vercel.json` (`maxDuration` 60s cho trợ lý AI), `backend/.python-version` (3.12, chưa thử trên Vercel).
- `app/netutil.client_ip`: trên Vercel (có biến `VERCEL`) lấy IP từ `X-Forwarded-For`, chạy local thì dùng IP kết nối trực tiếp. Dùng ở giới hạn đăng nhập (`auth.py`) và `vnp_IpAddr` (`payments.py`). Test mới `tests/test_netutil.py`.
- `db.py`: `pool_size=5, max_overflow=5, pool_recycle=300` cho serverless.
- Tách `requirements-dev.txt` (kèm pytest); `requirements.txt` bỏ pytest cho gói nhẹ hơn. README đổi lệnh cài.
- pytest 121 test qua. Chưa deploy thật nên các mục Vercel chưa được xác nhận.

## 20/12/2026 - kiểm tra sau khi gộp Redis + VNPAY vào `V2`

- Sửa lỗi `GeminiEmbedder.embed_documents` (nhánh redis): gọi hàm không tồn tại `_key_and_model` nên server **không khởi động được trên DB trống khi có khoá Gemini** (nạp chính sách). Đổi sang `_keys_and_model` và chọn khoá chưa cooldown. pytest dùng MockEmbedder nên không bắt được lỗi này.
- Thử thật bằng Redis + Postgres tạm: Redis `ok`, cache ảnh đại diện, giới hạn đăng nhập sai (429 sau 10 lần), VNPAY tạo giao dịch/URL ký đúng/IPN sai chữ ký, sai số tiền, thành công, lặp, đơn hiện ở Đặt chỗ; trợ lý AI trả lời thật (tìm chỗ ở, thời tiết).

## 20/12/2026 - nhánh `guest-only`: chỉ còn vai Khách, sửa chat trợ lý

**Bỏ Admin, Chủ nhà, Hộp thư (để chia việc cho 3 người, chỉ làm vai Khách)**
- Android: xoá 6 màn `Host*`/`AdminRequests`, `ChatActivity`, `InboxFragment`, `InboxSheetFragment`, model `HostRequest`/`HostThread`/`DemoConversation`/`DemoMessage`, 3 layout, 56 chuỗi `host_*`/`admin_*`/`inbox_*`. Bỏ nút "Nhắn chủ nhà", nút "Tin nhắn" ở Thông báo, thẻ chủ nhà ở Hồ sơ; "Liên hệ hỗ trợ" thành "Hỏi trợ lý du lịch". `ApiClient` bỏ các hàm host/admin/nhắn tin; `RoleUtil.homeActivity` luôn về `MainActivity`.
- Server: xoá router `admin`, `host`, `messages`, `chat`, module `chatbot`; trợ lý AI bỏ công cụ `get_host_summary`, thẻ `OPEN_HOST_REPORT`, lối tắt `OPEN_HOST_SUMMARY`; bỏ các hàm `services`/`deps` không còn ai gọi. Vẫn giữ user HOST/ADMIN và 31 chỗ ở của `john` trong dữ liệu mẫu, bảng `host_requests`/`chat_messages` và `models` (nợ kỹ thuật, chưa xoá).
- Test: bỏ test host/admin/chat; pytest 81 qua, `assembleDebug`, unit test, lint (0 lỗi) qua. Thử máy ảo: đăng nhập, trang chủ, Hồ sơ, Thông báo, Chi tiết, bong bóng trợ lý đều chạy, không văng.
- Lint (lỗi từ nhánh ui-refresh): `ViewCompat.setAccessibilityHeading`, `tools:targetApi` cho style, thêm `orientation`, `app:tint`.

**Chat trợ lý** (xem mục bên dưới cùng ngày): hiển thị markdown (`MarkdownLite`), giá bằng đồng, nhãn loại/tiện nghi tiếng Việt, prompt có ngày hôm nay, điều khoản giá nói đúng 10% phí.

## 20/12/2026 - làm mới giao diện (nhánh `feature/traveling-ui-refresh` của Le-Van-Dai-17, đã gộp vào V2 bằng fast-forward, `317babd`)
- Chi tiết chỗ ở: viết lại `DetailActivity`; thêm màn `StayDetailsActivity` (tiện nghi, dịch vụ, giặt ủi, phòng tắm, số phòng/giường) và `StayReviewsActivity` (tổng hợp sao, danh sách đánh giá). Nút "Liên hệ với chỗ ở" đổi thành "Nhắn chủ nhà".
- Xác nhận đặt chỗ: viết lại `ConfirmActivity` (ngày lưu trú, số khách, tổng tiền).
- Thanh toán: bỏ `PaymentMethodActivity`, `DemoCard` và các thẻ demo (Visa 4242, bị từ chối, hết hạn); chỉ còn **chuyển khoản ngân hàng (QR)** và **MoMo** (`DemoPaymentMethod`, server `rules.DEMO_PAYMENT_METHODS`: `qr-demo`, `momo-demo`). `POST /bookings` nhận `paymentMethod` này, không còn mã 402. Màn Thành công: "Đặt chỗ thành công!", "Lưu phiếu đặt chỗ".
- Trợ lý AI: ô soạn tin mới, màn lịch sử trò chuyện `AgentChatHistoryActivity`, lưu nhiều cuộc bằng `AgentConversationStore`.
- Tìm kiếm: `SearchActivity` đơn giản hơn (bỏ "Tìm gần đây"). Đặt chỗ: thêm nút "Đánh giá", "Đặt lại". Thông báo giới hạn người lớn / trẻ em (`trip_*`).
- Nhận diện: logo `traveling_brand_logo.png`, icon launcher mới, chỉnh splash. Xoá `ic_bubble_travel`, `bg_bubble_badge` (bong bóng chat V2.3 vẫn còn, dùng `bg_chat_bubble`).
- Chữ giao diện: bỏ chữ "mô phỏng/demo" ở nhiều chỗ (OTP, điều khoản chủ nhà mục 10). OTP vẫn chỉ mô phỏng, khi báo cáo phải ghi rõ.
- Backend: `rules.is_vietnam` chặt hơn (địa điểm phải dạng `Thành phố, Vietnam[, Asia]`), thêm `domestic_listing`, `get_domestic_listing`, `locality_name` (tên có dấu); `guest_capacity_error` + `Listing.child_limit` kiểm tra riêng trẻ em; `review_seed.py` (đánh giá mẫu); `create_review` khoá dòng chỗ ở và chặn chỗ ở ngoài Việt Nam; `seed.py` viết lại; `main.migrate()` đổi vài câu chữ demo cũ trong DB dev.
- Kiểm tra (trong worktree riêng): `assembleDebug` thành công, unit test Android qua, pytest 96 test qua. CHƯA xem giao diện trên máy ảo.
- Lưu ý: container Docker `backend-api-1` đang chạy code cũ, cần build lại và nạp lại DB dev để thấy dữ liệu / thanh toán mới.

## 19/12/2026 - chỉnh giao diện theo ý user
- Trang chủ: tiêu đề "Bạn muốn đi đâu?", ô tìm kiếm "Chọn địa điểm và ngày đến" (1 dòng) kèm dòng phụ "Điểm đến · Ngày · Số khách".
- Màn Tìm kiếm: logo riêng cho từng vùng (vector): Toàn quốc = cờ, Miền Bắc = núi + ruộng bậc thang, Miền Trung = biển + bình minh, Miền Nam = dừa + sông nước (`ic_region_north/central/south`).
- Hộp thư thành bong bóng chat nổi (góc phải dưới, logo máy bay giấy, nền gradient cam→hồng, số tin chủ nhà chưa đọc); bấm mở bảng Hộp thư nhỏ cao ~65% (`InboxSheetFragment`). Tab thứ 4 của thanh dưới đổi thành **Thông báo** (`NotificationsFragment`, có số chưa đọc); gỡ dòng Thông báo khỏi Hồ sơ, xoá `NotificationsActivity`.
- Hộp thư: bỏ "Trợ lý AI" cũ (dòng chung, tin theo đơn, nút "Hỏi trợ lý về một đơn") và ô "Tìm theo tên, chỗ ở, nội dung"; ô đầu đổi tên "Trợ lý", chỉ còn "Trợ lý du lịch".
- Đặt chỗ: bỏ nút "Làm mới đặt chỗ" (tab tự tải lại); "Retry" khi lỗi đổi thành "Thử lại". Chi tiết đơn bỏ "Xem chính sách huỷ", "Nhắn chủ nhà", "Hỏi trợ lý AI về đơn này"; đơn đã hoàn thành chỉ còn nút "Viết đánh giá". Màn Thành công cũng bỏ "Xem chính sách huỷ".
- Sửa lỗi: bấm "Xem chỗ ở" trong chat trợ lý AI bị văng (màn Chi tiết nhận ngày rỗng, cắt chuỗi gây NullPointerException). Thẻ giờ gửi kèm ngày/số khách (mặc định ngày mai→ngày kia, 1 khách); `DetailActivity` tự đặt ngày mặc định nếu thiếu.
- Đăng ký / đăng nhập Google lần đầu vào thẳng trang chủ, bỏ màn "Hoàn tất hồ sơ" (server tạo tài khoản với `needs_profile=False`, app `RoleUtil.needsProfile` luôn false). SĐT và ảnh sửa sau ở Hồ sơ.
- Đặt phòng: một người được đặt NHIỀU chỗ ở cùng ngày (bỏ luật "không trùng đơn của chính mình" ở giữ chỗ/đặt/báo giá AI). Vẫn chặn đặt chồng ngày ở CÙNG một chỗ (kể cả của chính mình). Điều khoản POL-BOOK-01 cập nhật; `seed_policies` nay tự cập nhật điều khoản đã đổi nội dung.
- Chi tiết chỗ ở: vẫn bỏ dòng "Chủ nhà: tên", nhưng GIỮ nút nhắn tin, nhãn đổi thành "Liên hệ với chỗ ở". Màn chat của khách ghi "Liên hệ với chỗ ở" thay vì tên chủ nhà (chủ nhà vẫn thấy tên khách).
- Tab đầu đổi "Tìm kiếm" thành **Trang chủ** (icon ngôi nhà mới `ic_tab_home`). Ô tìm kiếm đổi chữ thành "Chọn ngày và địa điểm bạn muốn đến" (cả màn Tìm kiếm), cho phép xuống 2 dòng. Số khách mặc định = 1 (trước là 2).
- **Chỉ Việt Nam**: server ẩn chỗ ở nước ngoài ở tìm kiếm, yêu thích và trợ lý AI (`search_listings`, `/favorites`); chỗ ở cũ vẫn mở được từ đơn đã đặt. Bộ chọn vùng chỉ còn Toàn quốc / Miền Bắc / Miền Trung / Miền Nam (`rules.VN_REGIONS` ánh xạ thành phố -> miền; thành phố lạ chỉ hiện ở "Toàn quốc"). Form đăng chỗ ở của chủ nhà chỉ còn vùng Việt Nam.
- **Chi tiết chỗ ở**: bỏ dòng "Chủ nhà" và nút "Nhắn chủ nhà"; mục "Chính sách" đổi tên "Nội quy", bỏ đoạn chữ giờ nhận/trả phòng và hoàn tiền, chỉ còn nút "Xem nội quy và hỗ trợ"; "Đánh giá" xuống sau Nội quy, hiện tên người đánh giá (đậm) và sao màu vàng.
- **Xác nhận và thanh toán**: bỏ đồng hồ giữ chỗ (server vẫn giữ chỗ 10 phút), bỏ nút sửa ngày/số khách, bỏ "/đêm" cạnh tên, hình thức thanh toán là danh sách chọn ngay trên màn (QR, Visa 4242, thẻ bị từ chối, thẻ hết hạn), bỏ nút và điều kiện "Xem chính sách huỷ" trước khi thanh toán (chính sách huỷ xem ở màn Thành công và Chi tiết đơn). Chi tiết giá có thứ bậc: tiền phòng thường, phí/thuế nhạt nhỏ, dòng Tổng to đậm màu nhấn.
- Test: backend 94 test qua (sửa test cho 16 chỗ ở trong nước, thêm kiểm tra lọc miền), unit test Android qua.

## 18/12/2026 (nhánh V2, chưa push)

### Gộp nhánh trợ lý AI vào V2
- Gộp `001-ai-travel-agent` (trợ lý Gemini + tra chính sách bằng pgvector), giải quyết 5 xung đột.
- Server mới cần **pgvector**: chạy bằng `docker compose up --build` (Postgres 14 cục bộ không có).

### Sửa phía server cho khớp luật V2
- Phí dịch vụ 10% thay phí phụ cố định (`extraFees` thành `serviceFee`); câu lệnh cho AI nói đúng phí.
- Báo giá và tìm kiếm có người lớn / trẻ em như lúc đặt thật; dùng chung `services.overlaps_own`.
- Thêm loại City, Rural; tiện nghi tự do; thẻ hành động đổi chữ theo vi/en.
- `/agent/chat` không còn chặn cả server; giới hạn 8 tin/phút, 60 tin/giờ (429); timeout Gemini 25 giây.
- `.env.example` đặt lại `OTP_DEV_ECHO=false`. 7 test mới, tổng 83 test qua.

### Màn chat trợ lý du lịch (Android)
- Tab Hộp thư, dòng "Trợ lý du lịch": bong bóng chat, thẻ mở Chi tiết / Xác nhận đặt / Đơn / Báo cáo, gợi ý nhanh, "Thử lại", lưu trong máy.
- Sửa lỗi câu trả lời thành công bị hiện như lỗi (`optString` trả chữ "null").

### Chạy không cần cáp
- Thêm APK `share/TravelingApp-wifi.apk` trỏ tới IP Wi-Fi của Mac (`192.168.1.221`); `share/` đã vào `.gitignore`.
- Đã đưa V2 lên `main`.

### Chưa kiểm tra hoặc còn tồn tại
- Chưa thử Gemini thật (cần `GEMINI_API_KEY`); chưa push V2 sau khi gộp agent.
- Địa chỉ IP trong `strings.xml` chưa commit, đừng đưa lên main.
- Chưa có nội dung đầy đủ khi bấm thẻ điều khoản, chưa hiện ảnh trên thẻ.
- Hai dòng "Trợ lý du lịch" và "Trợ lý AI" ở Hộp thư dễ nhầm.

## 18/12/2026 - Hộp thư vẫn hiện "Trợ lý du lịch" khi tải tin nhắn lỗi (chưa commit)
- `InboxFragment`: tách `addTravelAssistantRow()`; khi `messages/threads` lỗi (vd server cũ trả 404) vẫn hiện dòng trợ lý để mở chat, kèm thông báo lỗi và nút "Thử lại". Đã thử trên máy ảo với server cũ.

## 18/12/2026 - kiểm tra nghiệp vụ trợ lý AI (chưa commit)
- Thêm `backend/tests/test_agent_audit.py` (11 test): báo giá khớp đặt thật, biên ngày, quyền chỗ ở, xem trước hoàn tiền = huỷ thật (cả chính sách mặc định và Bali), doanh thu chủ nhà, tìm kiếm, phân quyền endpoint.
- Sửa 2 lỗi nghiệp vụ trong `agent/tools.py` (báo giá): người khác đang giữ chỗ thì báo `HELD_BY_OTHER` (trước đây báo còn trống nhưng đặt thật bị 409); đơn của chính mình trùng ngày báo `USER_OVERLAP` (trước đây báo nhầm `BOOKING_CONFLICT`).
- Pytest 94/94 qua (pgvector Docker).

## 10/12/2026 (chưa commit)

### Sửa tab Yêu thích
- Chưa lưu gì thì có lời hướng dẫn và nút "Khám phá chỗ ở".
- Bỏ tim thì thẻ biến mất ngay, có nút "Hoàn tác"; chỗ mới lưu đứng đầu; hiện số chỗ đã lưu.
- Trang chi tiết có nút tim.
- Mở chỗ ở từ đây theo đúng ngày, số khách đang chọn ở trang chủ; nền và lề giống trang chủ.

### Chỗ ở mới đăng hiện "Mới"
- Chỗ chưa ai chấm điểm hiện "Mới" thay cho "★ 0.0".

### Đổi tiêu đề ở màn tìm kiếm
- "Khi nào" → "Bạn đi ngày nào?", "Bao nhiêu khách?" → "Ai đi cùng bạn?".

### Sửa trang tìm kiếm và bộ lọc
- Tìm chữ không dấu ra tên có dấu và ngược lại; gõ "Việt Nam", "Mỹ", "dalat" đều tìm được.
- Mở lại màn tìm kiếm giữ điều kiện cũ; lịch mở đúng ngày đang chọn.
- Thanh tìm kiếm hiện ngày và số khách; nút lọc có số bộ lọc đang bật; thêm nút "Xoá lọc".
- Màn bộ lọc có tiêu đề, nút đóng; "Loại chỗ ở" đổi thành "Hình thức thuê"; tiện nghi xếp 2 cột.
- Phần đầu trang chủ cuộn cùng danh sách.

### Báo trùng ngày ngay khi vào thanh toán
- Có đơn khác trùng ngày (hoặc chỗ đã kín) thì màn thanh toán báo ngay và khoá nút, không đợi đến lúc trả tiền.

### Chuyển khoản QR (demo)
- Thêm lựa chọn **Chuyển khoản QR (demo)** cạnh thẻ mẫu: hiện mã QR, số tiền, nội dung và đồng hồ giữ chỗ; bấm "Tôi đã chuyển khoản" mới tạo đơn.
- Mã QR (`qr_demo.png`) chỉ chứa chữ, không có số tài khoản.

### Thanh toán
- Server bắt buộc có thẻ, đúng giá và đã xem chính sách mới tạo đơn.
- Mất mạng lúc xác nhận: app giữ mã chống đặt trùng; server chỉ trả đơn cũ khi đúng cùng một lần đặt.
- Giữ chỗ 10 phút thật ở server (bảng `holds`), rời màn thanh toán thì trả chỗ.
- Phí dịch vụ đổi từ 10 USD cố định sang 10% tiền phòng (đơn cũ giữ nguyên).
- Thông báo hoàn tiền theo loại tiền đang chọn; đơn cũ ghi "Không lưu phương thức"; "Expires" thành "Hạn dùng".

### Trang chi tiết chỗ ở
- Chính sách huỷ đổi theo ngày đang chọn, chỉ nêu các mốc hoàn tiền còn hiệu lực.
- Báo ngay ngày đã kín, chỗ của chính mình, chỗ đã ẩn hoặc quá số khách; nút đặt bị mờ.
- Chỗ chưa có đánh giá ghi "Chưa có đánh giá" thay cho "★ 0.0".
- Sắp xếp lại: chủ nhà, mô tả, tiện nghi, đánh giá, chính sách; bỏ nút trùng. Thanh dưới có giá, tổng tiền và ngày.

### Ảnh phần giới thiệu
- Ba trang giới thiệu dùng ảnh mới `pic1`, `pic2`, `pic3` (theo thứ tự), không còn dùng chung ảnh chỗ ở.

### Sửa chữ phía chủ nhà (thấy khi thử bằng tài khoản John)
- Hộp thư của chủ nhà: ô đổi thành **Khách của tôi**, nút đổi thành **Nhắn khách từ đơn đặt**.
- Chat do chủ nhà mở không còn ghi "khách hỏi"; màn đơn đổi tiêu đề thành **Đơn khách đặt**.
- Màn Thông báo: "unread" đổi sang tiếng Việt.

### Tin nhắn chia 2 ô, nhắn tin với chủ nhà
- Tab Hộp thư có 2 ô: **Trợ lý AI** (chatbot của app) và **Chủ nhà**.
- Chatbot để sẵn chỗ phát triển: thay hàm `reply()` trong `backend/app/chatbot.py`.
- **Nhắn tin thật giữa khách và chủ nhà** (bảng `host_messages`, API `/messages`): có số tin chưa đọc, màn đang mở tự nhận tin mới sau tối đa 5 giây.
- Lối vào: nút "Nhắn chủ nhà" ở trang chỗ ở và chi tiết đơn; chủ nhà chạm vào một đơn trong "Đơn đặt" để nhắn khách.
- Chủ nhà được **thông báo khi có đánh giá mới**; nút trong chat chỉ ghi "đánh giá" khi khách còn được đánh giá.
- Chỉ khách và chủ nhà của cuộc trò chuyện đọc được; chủ nhà không tự nhắn cho người chưa hỏi, chưa đặt.

### Hộp thư và trò chuyện
- Danh sách mới: hỗ trợ chung ghim trên cùng, cuộc trò chuyện theo đơn xếp mới nhất trước, mỗi dòng có icon, tin cuối, ngày, nhãn "Mới".
- Thêm nút **Hỏi về một đơn đặt chỗ** để mở trò chuyện riêng cho từng đơn.
- Tìm kiếm được cả nội dung, gõ không dấu cũng ra; không gọi lại server mỗi lần gõ.
- Chat dạng bong bóng hai bên, có câu hỏi gợi ý; gửi xong không phải tải lại cả màn.
- Hỗ trợ **trả lời tự động** theo từ khoá (huỷ, thanh toán, nhận phòng). Server thêm cột `chat_messages.from_support`.

### Thiết kế lại tab Hồ sơ
- Thẻ đầu trang: ảnh đại diện tròn ở giữa, tên, email, nhãn Khách/Chủ nhà, nút Sửa hồ sơ.
- Các mục đổi từ nút to thành danh sách có icon và mũi tên, gom nhóm; số thông báo chưa đọc hiện trong chấm đỏ.

### Nút Đăng xuất
- Đổi sang **màu đỏ** ở tab Hồ sơ, màn Admin và nút xác nhận trong hộp thoại đăng xuất.

### Cài đặt → Tuỳ chọn
- Đổi thẻ "Notifications" thành **Thông báo**.
- Sửa: hai công tắc "Báo đặt chỗ trên máy này" và "Ưu đãi qua email" không hiện trên màn hình.
- **Tiền tệ hiển thị** chọn được USD hoặc VND (tỷ giá demo 1 USD = 25.000 ₫), áp dụng cho giá ở các màn trong app. Thanh toán demo và giá chủ nhà nhập vẫn là USD.
- Mục Ngôn ngữ ghi rõ app hiện chỉ có tiếng Việt.
- Sửa lời giải thích ở "Quyền riêng tư" (dữ liệu lưu trên máy chủ) và "Ưu đãi qua email" (bản demo chưa gửi email).

### Đăng chỗ ở mới / sửa chỗ ở
- Tách "số khách tối đa" thành **số người lớn** và **số trẻ em**. Khi đặt phòng, trẻ em được dùng suất người lớn còn trống; người lớn không được dùng suất trẻ em.
- Thêm ô **Tiện nghi khác** để tự nhập, nhiều mục cách nhau bằng dấu phẩy.
- Thêm **ảnh chính** (ảnh đại diện, bắt buộc) và **ảnh mô tả phụ**.
- Ảnh phụ **không giới hạn số lượng**, hiện đúng thứ tự thêm, mỗi ảnh có số thứ tự; chạm vào ảnh để bỏ.
- Sửa: ảnh chụp dọc có thể bị xoay ngang khi tải lên; chọn nhiều ảnh lớn có thể làm hết bộ nhớ.

Lưu ý: nếu chọn nhiều ảnh trong một lần, thứ tự do trình chọn ảnh của điện thoại quyết định.

### Tab Hồ sơ
- Chủ nhà có thẻ **Chỗ ở của tôi** nền xanh đậm ngay dưới thông tin cá nhân, ghi số chỗ ở đang có.
- Việt hoá nút "Notifications" và "Retry".

### Địa chỉ và bản đồ
- Form đăng chỗ ở thêm **địa chỉ** (bắt buộc) và **toạ độ** (không bắt buộc, dán từ Google Maps).
- Màn "Vị trí" hiện địa chỉ và có nút **Mở Google Maps**: có toạ độ thì ghim đúng điểm, không thì tìm theo địa chỉ.
- Chỗ ở cũ chưa có địa chỉ thì tìm theo khu vực; khi sửa phải bổ sung địa chỉ mới lưu được.
- Địa chỉ hiện cho mọi khách, kể cả khi chưa đặt.

### Giao diện nút
- Nút quay lại / đóng đổi từ chữ "<" sang nút tròn trắng có biểu tượng, ở mọi màn.
- Nhãn "1 photo" đổi thành nhãn bo tròn có biểu tượng ảnh, ghi "1 ảnh"; màn thư viện ảnh cũng đã Việt hoá.
- Các nút chính, nút viền và nút phụ bo góc mềm hơn, có hiệu ứng khi chạm.
- Ba tab ở màn Đặt chỗ gộp thành một thanh chọn, chỉ tab đang chọn được tô màu.

### Loại hình chỗ ở
- Thêm **Thành phố** và **Nông thôn** ở trang chủ, bộ lọc và form đăng chỗ ở.
- Thêm 6 chỗ ở mẫu cho hai loại này (tổng 31).

### Đăng nhập, đăng ký, hồ sơ
- Chỉ còn **một màn đăng nhập** (Gmail và Google); bỏ đăng nhập bằng số điện thoại.
- Số điện thoại chỉ là thông tin liên hệ trong hồ sơ.
- Đăng ký xong phải **hoàn tất hồ sơ** (họ tên, Gmail, số điện thoại) mới dùng được app.
- Sửa lỗi đăng nhập Google không được (server không xác minh được chứng chỉ).

### Bảo mật
- Server luôn xác minh token Google.
- Mã OTP gồm 6 số, không gửi về app (đọc ở log server); xin lại sau 60 giây, tối đa 5 lần mỗi giờ.
- Khoá đăng nhập (JWT) tự sinh và không đưa lên git.

### Chạy trên điện thoại thật
- App gọi server qua `127.0.0.1:8000`; cắm USB rồi chạy `adb reverse tcp:8000 tcp:8000` (nếu server chạy cổng khác thì đổi số thứ hai).

## Chưa kiểm tra hoặc còn tồn tại
- Chưa thử trên điện thoại: bấm Lưu chỗ ở có ảnh, xem ảnh đã tải lên, giới hạn người lớn khi đặt phòng.
- Chưa thử trên điện thoại: quên mật khẩu với OTP mới.
- Mật khẩu tài khoản admin mẫu đang công khai trên GitHub.
- Chưa giới hạn số lần thử mật khẩu.
- Chữ "Không gian ngoài trời" ở bộ lọc bị cắt nhẹ.
