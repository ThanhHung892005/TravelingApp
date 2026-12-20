# Traveling API (FastAPI + PostgreSQL)

Backend của app Android Traveling (nhánh V2). Tài liệu API tự sinh: http://localhost:8000/docs

## Chạy bằng Docker (khuyến nghị)
```bash
docker compose up --build
```

## Chạy tay (không Docker)
```bash
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
# cần một PostgreSQL có database `traveling` và `traveling_test`; chỉnh DATABASE_URL trong .env nếu khác mặc định
.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8000
.venv/bin/pytest -q            # 29 test nghiệp vụ (dùng database traveling_test)
```
Lần chạy đầu tự tạo bảng, ràng buộc chống trùng ngày (`EXCLUDE ... daterange`) và nạp dữ liệu mẫu.

## Tài khoản mẫu
`demo@gmail.com` / `1234` (khách), `john@gmail.com` / `1234` (chủ nhà của 16 chỗ ở mẫu tại Việt Nam), `jennifer@gmail.com` / `1234` (đang xin làm chủ nhà), `elizabeth@gmail.com` / `1234`, `admin@gmail.com` / `admin123`.

## Ghi chú
- Xác thực: JWT (`Authorization: Bearer ...`), mật khẩu PBKDF2-SHA256 có muối.
- OTP: 6 số, sinh ở server, lưu băm, hết hạn 5 phút, tối đa 5 lần thử, xin lại sau 60 giây (tối đa 5 lần/giờ). Chưa có SMTP: **đọc mã ở cửa sổ log server** (dòng `[OTP]`). `OTP_DEV_ECHO=true` trả mã trong response, chỉ dùng khi test.
- Google: server luôn xác minh ID token với `GOOGLE_CLIENT_ID` (mặc định là Web client ID của app).
- Khoá JWT: đặt `JWT_SECRET`, hoặc server tự sinh vào `.jwt_secret`.
- Dùng điện thoại qua cáp USB: chạy server với `--host 127.0.0.1` rồi `adb reverse tcp:8000 tcp:8000`, máy khác trong mạng không gọi được.
- Đăng nhập Google: đặt `GOOGLE_CLIENT_ID` thì server xác minh ID token qua Google; để trống thì tin email app gửi (chỉ dùng khi phát triển).
- Giá, tổng tiền, trạng thái, hoàn tiền đều do server tính; app không gửi lên được.
