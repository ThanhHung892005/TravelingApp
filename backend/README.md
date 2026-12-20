# Traveling API (FastAPI + PostgreSQL)

Backend của app Android Traveling (nhánh V2). Tài liệu API tự sinh: http://localhost:8000/docs

## Chạy bằng Docker (khuyến nghị)
```bash
docker compose up --build
```

## Chạy tay (không Docker)
```bash
python3 -m venv .venv && .venv/bin/pip install -r requirements-dev.txt
# cần một PostgreSQL có database `traveling` và `traveling_test`; chỉnh DATABASE_URL trong .env nếu khác mặc định
.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8000
.venv/bin/pytest -q            # 29 test nghiệp vụ (dùng database traveling_test)
```
Lần chạy đầu tự tạo bảng, ràng buộc chống trùng ngày (`EXCLUDE ... daterange`) và nạp dữ liệu mẫu.

## Tài khoản mẫu
`demo@gmail.com` / `1234` (khách), `john@gmail.com` / `1234` (chủ nhà của 16 chỗ ở mẫu tại Việt Nam), `jennifer@gmail.com` / `1234` (đang xin làm chủ nhà), `elizabeth@gmail.com` / `1234`, `admin@gmail.com` / `admin123`.

## Thanh toán VNPAY Sandbox

1. Đăng ký Merchant thử nghiệm tại [VNPAY](https://sandbox.vnpayment.vn/devreg/). Điền `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET` và địa chỉ HTTPS của backend vào `VNPAY_PUBLIC_BASE_URL` trong `.env`. Khi cần, cấu hình `VNPAY_SERVER_IP` theo IP máy chủ gửi truy vấn sang VNPAY.
2. Đăng ký URL IPN với VNPAY và chuyển tiếp đúng hai đường dẫn cho môi trường thử nghiệm. Giữ các API còn lại của server phát triển trong mạng riêng.
   - IPN: `https://<host>/api/v1/payments/vnpay/ipn`
   - Trang quay lại app: `https://<host>/api/v1/payments/vnpay/return`. Trang thử mở TravelingApp qua Deep Link và có nút **Quay lại TravelingApp** nếu trình duyệt yêu cầu người dùng bấm.
3. Khởi động lại FastAPI để nạp cấu hình và tạo bảng `vnpay_payments`. Chọn **VNPAY** ở bước thanh toán, dùng [dữ liệu thử do VNPAY cung cấp](https://sandbox.vnpayment.vn/apis/vnpay-demo/) và quay lại app để xem kết quả. QR phụ thuộc phương thức được bật trên trang thanh toán Sandbox.

App kiểm tra trạng thái khi đang mở màn thanh toán. Nút **Kiểm tra lại** có thể truy vấn VNPAY khi chưa nhận được IPN. Giá lưu trong đơn vẫn theo USD, số tiền gửi VNPAY quy đổi sang VND theo tỷ giá cố định của app. Giao dịch thành công tới sau khi hết giữ phòng được lưu để đối soát. Bản tích hợp này dùng cổng Sandbox và chưa gửi yêu cầu hoàn tiền qua VNPAY.

## Ghi chú
- Xác thực: JWT (`Authorization: Bearer ...`), mật khẩu PBKDF2-SHA256 có muối.
- OTP: 6 số, sinh ở server, lưu băm, hết hạn 5 phút, tối đa 5 lần thử, xin lại sau 60 giây (tối đa 5 lần/giờ). Chưa có SMTP: **đọc mã ở cửa sổ log server** (dòng `[OTP]`). `OTP_DEV_ECHO=true` trả mã trong response, chỉ dùng khi test.
- Google: server luôn xác minh ID token với `GOOGLE_CLIENT_ID` (mặc định là Web client ID của app).
- Khoá JWT: đặt `JWT_SECRET`, hoặc server tự sinh vào `.jwt_secret`.
- Dùng điện thoại qua cáp USB: chạy server với `--host 127.0.0.1` rồi `adb reverse tcp:8000 tcp:8000`, máy khác trong mạng không gọi được.
- Đăng nhập Google: đặt `GOOGLE_CLIENT_ID` thì server xác minh ID token qua Google; để trống thì tin email app gửi (chỉ dùng khi phát triển).
- Giá, tổng tiền, trạng thái, hoàn tiền đều do server tính; app không gửi lên được.
