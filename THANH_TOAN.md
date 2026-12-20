# Luồng thanh toán TravelingApp

## Trạng thái hiện tại

| Phương thức | Hành vi hiện tại |
| --- | --- |
| Chuyển khoản ngân hàng | App hiển thị ảnh QR mẫu. Khi khách bấm **Xác nhận đặt chỗ**, backend tạo đơn ở trạng thái `PAID`. Luồng này giả lập thao tác xác nhận trong app, chưa đối chiếu giao dịch ngân hàng. |
| MoMo | App hiển thị màn xác nhận. Backend tạo đơn ở trạng thái `PAID` sau khi khách xác nhận. Luồng này chưa kết nối với API MoMo. |
| VNPAY | App và backend đã có luồng tích hợp Sandbox. Backend tạo giao dịch chờ, giữ phòng và chỉ xác nhận đơn sau khi xác minh kết quả với VNPAY. Môi trường hiện tại chưa có cấu hình Merchant Sandbox và URL HTTPS nhận IPN, nên chưa thử trực tiếp với cổng VNPAY. |

[Màn xác nhận đặt chỗ](app/src/main/java/com/example/travelingapp/activity/ConfirmActivity.java) · [API thanh toán VNPAY](backend/app/routers/payments.py)

## Luồng VNPAY Sandbox

1. Khách bấm ô **VNPAY** ngay tại mục **Hình thức thanh toán**. FastAPI kiểm tra lịch phòng, sức chứa, báo giá và chính sách huỷ. Nếu hợp lệ, server ghi một giao dịch `PENDING` và giữ phòng tối đa **10 phút**.
2. Android mở trang thanh toán VNPAY Sandbox bằng trình duyệt. FastAPI giữ tổng tiền của đơn theo USD và quy đổi sang VND theo tỷ giá cố định của app, **1 USD = 25.000 ₫**, trước khi tạo URL thanh toán. Có thể dùng thẻ thử do VNPAY cấp. Việc quét QR phụ thuộc phương thức được bật trên trang Sandbox.
3. Khi VNPAY gửi **IPN** về FastAPI, server kiểm tra chữ ký, mã Merchant, mã giao dịch, số tiền và mã kết quả. Nếu giao dịch thành công và lượt giữ phòng còn hiệu lực, backend tạo đơn `PAID`. IPN gửi lặp không tạo thêm đơn.
4. Khi trình duyệt đến Return URL, trang thử mở màn thanh toán qua Deep Link. Nếu trình duyệt chặn mở tự động, khách bấm **Quay lại TravelingApp**. Link chỉ mang mã giao dịch. Android đọc trạng thái từ FastAPI ngay khi mở và cập nhật khoảng **4 giây** trong lúc màn hình đang mở. Nút **Kiểm tra lại** có thể yêu cầu FastAPI truy vấn VNPAY bằng `QueryDr` nếu chưa có kết quả xác nhận.

```mermaid
sequenceDiagram
    participant App as Android
    participant API as FastAPI
    participant DB as PostgreSQL
    participant VNPAY as VNPAY Sandbox
    App->>API: Tạo giao dịch thanh toán
    API->>DB: Lưu giao dịch chờ và giữ phòng
    API-->>App: Trả URL thanh toán
    App->>VNPAY: Mở trang thanh toán
    VNPAY->>API: Gửi kết quả qua IPN
    API->>DB: Lưu kết quả và tạo đơn nếu đủ điều kiện
    App->>API: Kiểm tra trạng thái khi quay lại app
    API-->>App: Trả trạng thái giao dịch
```

| Trạng thái trả về app | Ý nghĩa |
| --- | --- |
| `PENDING` | Giao dịch đang chờ xác nhận và còn trong thời hạn giữ phòng. |
| `PAID` | Giao dịch đã xác minh thành công và đã tạo đơn đặt chỗ. |
| `FAILED` | Kết quả thanh toán thất bại. Lượt giữ phòng của giao dịch được giải phóng. |
| `EXPIRED` | Đã hết thời hạn giữ phòng và hệ thống chưa xác nhận giao dịch thành công. |
| `REVIEW` | VNPAY báo thành công nhưng backend chưa thể xác nhận đơn, ví dụ phản hồi đến sau khi hết giữ phòng. Giao dịch được lưu để đối soát. |

[Màn theo dõi giao dịch](app/src/main/java/com/example/travelingapp/activity/VnpayPaymentActivity.java) · [Quy tắc thời hạn và tỷ giá](backend/app/rules.py) · [Tài liệu tích hợp VNPAY](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html) · [API QueryDr](https://sandbox.vnpayment.vn/apis/docs/truy-van-hoan-tien/querydr%26refund.html)

## Công nghệ đang dùng

| Thành phần | Vai trò |
| --- | --- |
| **Android Java, XML và Material Components** | Hiển thị màn đặt phòng, chọn phương thức, mở trình duyệt và theo dõi trạng thái thanh toán. |
| **FastAPI, Python và HTTPX** | Kiểm tra báo giá, tạo URL thanh toán, nhận IPN và truy vấn kết quả từ VNPAY. Khoá ký Sandbox nằm ở backend. |
| **PostgreSQL và SQLAlchemy** | Lưu bảng `vnpay_payments` và đơn đặt chỗ. Giao dịch cơ sở dữ liệu, khoá dòng và ràng buộc giúp cập nhật nhất quán, hạn chế đặt trùng và xử lý IPN gửi lặp. |
| **VNPAY Sandbox** | Cung cấp trang thanh toán và dữ liệu thử. Sandbox trả kết quả giao dịch thử để backend xác minh. |
| **Docker Compose** | Chạy FastAPI và PostgreSQL trên máy phát triển. |

Luồng hiện tại dùng PostgreSQL để giữ phòng và lưu kết quả thanh toán. **Chưa cần cài Redis.** Một tunnel như ngrok chỉ cần thiết khi backend chạy local và chưa có địa chỉ HTTPS công khai cho VNPAY gọi về.

## Các bước còn thiếu

### Chạy thử đầy đủ trên Sandbox

1. **Tạo địa chỉ HTTPS cho backend.** Dùng máy chủ HTTPS sẵn có hoặc dùng ngrok khi chạy local. Chỉ công khai hai đường dẫn dưới đây, vì các API phát triển khác vẫn phục vụ nội bộ.

   | Đường dẫn | Mục đích |
   | --- | --- |
   | `https://<host>/api/v1/payments/vnpay/ipn` | VNPAY gửi kết quả giao dịch trực tiếp về FastAPI. Đăng ký đường dẫn này với VNPAY. |
   | `https://<host>/api/v1/payments/vnpay/return` | Trang trình duyệt mở lại app qua Deep Link và cung cấp nút bấm dự phòng. Backend tự gắn đường dẫn này vào URL thanh toán. |

2. **Đăng ký Merchant Sandbox.** Dùng trang đăng ký VNPAY để lấy mã Merchant và khoá ký. Thêm các biến sau vào `backend/.env` hiện có. Giữ khoá ký trên backend và ngoài Git.

   ```dotenv
   VNPAY_TMN_CODE=ma_merchant_sandbox
   VNPAY_HASH_SECRET=khoa_sandbox
   VNPAY_PUBLIC_BASE_URL=https://ten-may-chu
   ```

3. **Nạp lại cấu hình.** Từ thư mục `backend`, chạy `docker compose up -d --no-deps --force-recreate api`.
4. **Kiểm thử trực tiếp.** Trên máy ảo, bấm **Đặt ngay** ở màn chi tiết phòng, rồi bấm ô **VNPAY**. Thử giao dịch thành công và thất bại bằng thẻ VNPAY cung cấp. Kiểm tra giao dịch chờ, hết hạn và việc app tự cập nhật khi quay lại. Nếu tài khoản Sandbox có bật QR, thử thêm luồng quét QR.

Kết quả kiểm thử hiện có gồm **105 bài kiểm thử backend và 49 bài kiểm thử Android đạt**. Các ca VNPAY đã kiểm tra bằng phản hồi thử, gồm sai chữ ký, sai số tiền, IPN gửi lặp và thành công đến muộn. Các ca Return URL và Deep Link kiểm tra việc chỉ chuyển mã giao dịch và bỏ qua trạng thái truyền vào. Trên máy ảo đã xác nhận mã giao dịch không tồn tại hiển thị lỗi từ FastAPI, kể cả khi link kèm `status=PAID`.

[Đăng ký VNPAY Sandbox](https://sandbox.vnpayment.vn/devreg/) · [Thẻ thử VNPAY](https://sandbox.vnpayment.vn/apis/vnpay-demo/) · [Hướng dẫn backend](backend/README.md#thanh-toán-vnpay-sandbox) · [Bộ kiểm thử VNPAY](backend/tests/test_vnpay.py)

### Nếu đưa vào sử dụng với tiền thật

- Đăng ký dịch vụ VNPAY chính thức và triển khai backend trên địa chỉ HTTPS ổn định. Tách cấu hình thử nghiệm và vận hành, đồng thời kiểm thử đầy đủ với thông tin kết nối được cấp cho môi trường chính thức.
- Bổ sung quy trình xử lý giao dịch `REVIEW`, đối soát và hoàn tiền qua VNPAY. Backend hiện ghi nhận giao dịch cần đối soát, còn chức năng huỷ đơn hiện chưa gửi yêu cầu hoàn tiền tới VNPAY.
- Quyết định cách xử lý hai lựa chọn chuyển khoản và MoMo hiện đang giả lập. Trước khi mở thanh toán thật, chỉ hiển thị phương thức có tích hợp và xác nhận giao dịch phù hợp.
