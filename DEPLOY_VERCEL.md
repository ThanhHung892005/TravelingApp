# Deploy bản demo TravelingApp lên Vercel

## Tình trạng hiện tại

**Chưa có URL Vercel và chưa có APK dành cho thầy chấm.** Lần thử deploy ẩn danh bị Vercel từ chối và phiên CLI đã kết thúc mà chưa đăng nhập. Khi tiếp tục, chạy lệnh đăng nhập mới để lấy mã xác nhận mới.

| Hạng mục | Tình trạng |
| --- | --- |
| Ứng dụng Android | Có luồng tìm phòng, đặt chỗ và chọn trực tiếp Ngân hàng, MoMo, VNPAY. Màn kết quả VNPAY dùng Deep Link để quay lại app. Màn thành công có nút về Trang chủ. |
| Thanh toán | Ngân hàng và MoMo xác nhận theo luồng dùng thử. VNPAY Sandbox đã có IPN, kiểm tra trạng thái từ FastAPI và Deep Link. Muốn trình diễn VNPAY trên máy chủ mới, cần cập nhật cấu hình Sandbox và địa chỉ IPN. |
| Backend | FastAPI và PostgreSQL đã chạy thử. Mã backend nằm trong `backend/`, là thư mục cần chọn khi deploy. |
| Cơ sở dữ liệu demo | Đã tạo PostgreSQL tạm trên Neon, tách khỏi Docker local. Đã nạp 16 chỗ ở và 3 đơn mẫu, kiểm tra đăng nhập và tải dữ liệu qua API. Tài khoản dành để chấm là `demo@gmail.com` với mật khẩu riêng đã tạo. |
| Giới hạn thời gian | API đọc `DEMO_EXPIRES_AT` và trả HTTP `410` sau hạn. Giá trị tạm hiện có là **15:52:48 ngày 21/12/2026, giờ Việt Nam**. Hãy đặt lại khi chuẩn bị gửi app cho thầy để thầy có đủ khoảng 24 giờ. |
| Build APK | Gradle nhận `-PtravelingApiBaseUrl=...` để đóng APK trỏ vào backend HTTPS. APK dùng localhost đã có, còn APK trỏ vào Vercel cần đợi URL thật. |
| Kiểm thử | 107 bài kiểm thử backend và 49 bài kiểm thử Android đã đạt. Deploy cloud và giao dịch Sandbox trên tên miền mới chưa được kiểm tra. |

Vercel chạy **backend FastAPI**. Thầy sử dụng app bằng **file APK trên Android**. Dữ liệu demo nằm ở **Neon PostgreSQL**. [FastAPI trên Vercel](https://vercel.com/docs/frameworks/backend/fastapi) · [PostgreSQL trên Vercel](https://vercel.com/docs/postgres) · [Luồng thanh toán trong dự án](THANH_TOAN.md)

## Những gì còn nằm trên máy này

Thư mục chuẩn bị hiện tại là `%TEMP%\traveling-vercel-demo-b2a64f37f2`.

| Tệp hoặc thư mục | Dùng để làm gì |
| --- | --- |
| `runtime.env` | Chứa URL Neon, khoá JWT và thời hạn đã tạo cho bản demo. Dùng giá trị ở đây khi nhập biến môi trường trên Vercel. |
| `guest-password.txt` | Mật khẩu của tài khoản `demo@gmail.com` dùng để gửi cho thầy cùng APK. |
| `travelingapp-demo/` | Bản sao backend đã chuẩn bị cho CLI. Nếu mã nguồn thay đổi thêm, deploy trực tiếp từ `D:\TravelingApp\backend` để dùng bản mới nhất. |

Giữ `runtime.env` trên máy. Chỉ gửi cho thầy APK và tài khoản khách demo. Cơ sở dữ liệu Neon là tài nguyên tạm. Nếu để quá hạn của Neon, cần tạo cơ sở dữ liệu demo mới và nạp lại dữ liệu mẫu. [Thời hạn cơ sở dữ liệu Neon tạm](https://neon.com/claimable-neon)

## Các bước bạn tự làm

### 1. Đăng nhập và tạo dự án Vercel

Mở PowerShell trên máy đang chứa dự án. Đăng nhập bằng tài khoản Vercel của bạn và xác nhận mã mới trong trình duyệt.

```powershell
cd D:\TravelingApp\backend
npx.cmd --yes vercel@latest login
npx.cmd --yes vercel@latest link
```

Ở bước `link`, chọn tài khoản hoặc team của bạn, tạo project riêng như `travelingapp-demo`, rồi chọn thư mục hiện tại. **Thư mục chạy CLI là `backend`**. Cách này dùng mã đang có trên máy, kể cả các thay đổi sau lần push trước. Nếu chọn import GitHub qua dashboard, cần push đúng nhánh và chọn **Root Directory → backend** trước khi deploy. [Liên kết dự án bằng Vercel CLI](https://vercel.com/docs/cli/link)

### 2. Điền biến môi trường cho Production

Vào **Vercel Dashboard → project → Settings → Environment Variables**. Thêm các biến sau cho môi trường **Production**.

| Biến | Giá trị |
| --- | --- |
| `DATABASE_URL` | Sao chép từ `runtime.env` của demo. URL này trỏ vào PostgreSQL riêng trên Neon. |
| `JWT_SECRET` | Sao chép từ `runtime.env` của demo. Dùng cùng một giá trị giữa các lần deploy trong ngày chấm. |
| `DEMO_EXPIRES_AT` | Thời điểm đóng demo theo UTC. Tạo giá trị mới ngay trước khi deploy bằng lệnh bên dưới. |
| `OTP_DEV_ECHO` | `false`. Thầy dùng tài khoản khách đã chuẩn bị. |

```powershell
[DateTimeOffset]::UtcNow.AddHours(24).ToString("yyyy-MM-ddTHH:mm:ss'Z'")
```

[Biến môi trường trên Vercel](https://vercel.com/docs/environment-variables)

### 3. Deploy backend và kiểm tra

```powershell
cd D:\TravelingApp\backend
npx.cmd --yes vercel@latest deploy --prod
```

Sao chép URL HTTPS được in ra. Dùng tên miền ổn định của project cho APK. Kiểm tra `/health` trả `{"ok": true}` và `/api/v1/listings` trả dữ liệu mẫu. Nếu thầy mở app mà gặp trang đăng nhập Vercel, kiểm tra chế độ bảo vệ deployment của **bản demo**. App cần gọi được API của URL Production và đã có đăng nhập TravelingApp riêng. [Deploy từ CLI](https://vercel.com/docs/cli/deploying-from-cli) · [Deployment Protection](https://vercel.com/docs/deployment-protection)

### 4. Build APK và gửi cho thầy

Thay `ten-project.vercel.app` bằng tên miền thật. Giữ dấu gạch chéo cuối `/api/v1/`.

```powershell
cd D:\TravelingApp
.\gradlew.bat assembleDebug '-PtravelingApiBaseUrl=https://ten-project.vercel.app/api/v1/'
```

APK nằm tại `app\build\outputs\apk\debug\app-debug.apk`. Cài thử trên máy ảo hoặc điện thoại, đăng nhập `demo@gmail.com` và kiểm tra trang chủ, đặt chỗ, điều hướng về Trang chủ. Gửi cho thầy APK, email và mật khẩu demo, cùng thời hạn chấm theo giờ Việt Nam.

## Nếu thầy cần chấm VNPAY Sandbox

1. Thêm `VNPAY_TMN_CODE` và `VNPAY_HASH_SECRET` của Merchant **Sandbox** vào môi trường Production trên Vercel. Dùng môi trường Sandbox để thử giao dịch.
2. Đặt `VNPAY_PUBLIC_BASE_URL=https://ten-project.vercel.app`.
3. Cập nhật địa chỉ IPN trong cấu hình Merchant Sandbox thành `https://ten-project.vercel.app/api/v1/payments/vnpay/ipn`. Return URL là `https://ten-project.vercel.app/api/v1/payments/vnpay/return` và được FastAPI gắn vào giao dịch.
4. Deploy lại và thực hiện một giao dịch bằng thẻ thử. Xác nhận app nhận trạng thái từ FastAPI và hiện màn thành công. Quét QR phụ thuộc phương thức được bật trên trang Sandbox.

Nếu cần chấm chatbot kết nối Gemini, cấu hình thêm `GEMINI_API_KEY` riêng cho project và thử một lượt hỏi từ APK. Các khoá này chưa được đưa lên Vercel.

[Tài liệu IPN VNPAY](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html) · [Dữ liệu thanh toán thử](https://sandbox.vnpayment.vn/apis/vnpay-demo/)

## Sau khi chấm xong

Đến `DEMO_EXPIRES_AT`, API tự ngừng phục vụ bản demo. Nếu cần gỡ tài nguyên, xoá riêng deployment trên Vercel sau khi thầy chấm xong. [Xoá deployment trên Vercel](https://vercel.com/docs/cli/remove)
