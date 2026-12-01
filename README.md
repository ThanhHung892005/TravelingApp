# Traveling App – Khung dự án (Java, Android)

Khung code cho đồ án môn Lập trình ứng dụng di động. Chỉ dùng kiến thức trong tài liệu môn học,
dữ liệu lưu SQLite cục bộ, không cần server.

## Cách chạy thử
Thư mục này đã là **dự án Gradle hoàn chỉnh** (AGP 9.3.3, Gradle 9.5, minSdk 27), không cần tạo project mới.
1. Android Studio → **File > Open** → chọn thư mục `TravelingApp` → chờ **Gradle Sync** xong.
2. Chọn máy ảo (ví dụ `Pixel_4`) ở thanh trên → bấm nút **Run ▶**.
3. Chạy bằng dòng lệnh: `./gradlew assembleDebug` → file APK ở `app/build/outputs/apk/debug/app-debug.apk`.
4. Ảnh chỗ ở `room1`…`room5` hiện là ảnh vector minh hoạ trong `res/drawable`. Muốn dùng ảnh thật, thả file `room1.jpg`… vào `res/drawable` (xoá file `.xml` cùng tên) – khớp cột `image` trong `DatabaseHelper.seedData`.
5. Nếu đã chạy app một lần trước đó rồi sửa dữ liệu mẫu, **gỡ app khỏi máy ảo** để SQLite tạo lại bảng. Tăng `DB_VERSION` thì `onUpgrade` giữ dữ liệu người dùng (từ bản 2 trở lên; bản 3→4 đổi định danh từ SĐT sang Gmail: tài khoản cũ được gán Gmail mẫu hoặc `SĐT@gmail.com`); chỉ bản 1 cũ mới bị nạp lại từ đầu.
6. Chạy unit test (không cần máy ảo): `./gradlew testDebugUnitTest` – 30 test cho `PricingUtil`, `DateUtil`, `PasswordUtil`, `AuthUtil`, `HostUtil`.

## Dữ liệu mẫu (tự tạo lần đầu mở app)
- **Tài khoản demo:** Gmail `demo@gmail.com`, mật khẩu `1234` (đã có sẵn 3 đơn đặt, 3 thông báo). Đăng nhập bằng **Gmail** (chỉ nhận `@gmail.com`, không phân biệt hoa/thường). Mật khẩu được băm SHA-256 kèm muối ngẫu nhiên riêng của từng tài khoản, không lưu thô. Ba tài khoản mẫu còn lại: `john@`, `jennifer@`, `elizabeth@gmail.com` (cùng mật khẩu `1234`)
- **Vai trò mẫu:** `admin@gmail.com` / `admin123` là **Admin** (tạo sẵn, không tự đăng ký được); `john@gmail.com` là **Chủ nhà** của 15 chỗ ở mẫu; `jennifer@gmail.com` đang có 1 **đơn xin làm chủ nhà chờ duyệt** để Admin thử duyệt; các tài khoản còn lại là Khách
- 15 chỗ ở: Beach 6, Mountain 5, Camping 4; vùng Asia / Europe / USA để thử lọc "Where to?"
- 8 đánh giá mẫu cho các chỗ ở số 1, 2, 4, 7, 8, 14
- 3 đơn của tài khoản demo: 1 `COMPLETED` (để thử viết đánh giá), 1 `PAID` sắp tới (thử huỷ + hoàn 100%), 1 `CANCELLED`
- Sửa dữ liệu mẫu ở `DatabaseHelper.seedData`; sau khi sửa phải gỡ app khỏi máy ảo (hoặc tăng `DB_VERSION`) để nạp lại

## Cấu trúc
| Thư mục | Vai trò | Kiến thức |
|---|---|---|
| `db/DatabaseHelper` | Tạo bảng, dữ liệu mẫu, mọi truy vấn | SQLiteOpenHelper (Chương 6) |
| `model/` | Listing, User, Booking, Review | Java class |
| `util/` | Hằng số, ngày, tính tiền/hoàn tiền, băm mật khẩu, phiên đăng nhập | SharedPreferences (Chương 5) |
| `activity/` | Splash, Login, Main, Search, Filter, Detail, Confirm, Success | Activity, Intent, ActivityForResult |
| `fragment/` | 5 tab: Search, Favorites, Bookings, Inbox, Profile | Fragment, ViewPager2 |
| `adapter/ListingAdapter` | Dòng chỗ ở dùng chung | ListView + BaseAdapter tuỳ biến |

## Luồng màn hình
```
Splash → (đã đăng nhập?) → Login ↔ Register (đăng ký: nhập form → hộp thoại OTP → vào app)
                         → MainActivity [Search | Favorites | Bookings | Inbox | Profile]
Search tab → SearchActivity (setResult) / FilterActivity (setResult) → danh sách
          → DetailActivity → ConfirmActivity → SuccessActivity → tab Bookings
```

## Sơ đồ use case
Tác nhân duy nhất là **Người dùng** (khách đặt chỗ). App chạy hoàn toàn trên máy với SQLite cục bộ, nên không có server và không có quản trị viên. Chú giải: **include** là mũi tên liền (use case gốc luôn gọi use case kèm theo); **extend** là mũi tên đứt nét trỏ về use case gốc (chỉ chạy khi cần); hộp viền cam là use case trọng tâm của sơ đồ. Vẽ bằng skill `diagram-design`; bản HTML và SVG nằm cùng thư mục trong `docs/usecase/`.

### 1. Tài khoản
![Use case tài khoản](docs/usecase/usecase-1-tai-khoan.png)

| Use case | Mô tả |
|---|---|
| Đăng ký / đăng nhập | Dùng Gmail (chỉ nhận `@gmail.com`) và mật khẩu; mật khẩu băm SHA-256 kèm muối. Màn `LoginActivity` |
| Xác thực OTP (include) | Khi đăng ký phải nhập mã OTP mới vào app. OTP mô phỏng, hiện bằng Toast, chưa gửi email thật |
| Đăng nhập Google (extend) | Cách đăng nhập thay thế bằng Credential Manager; cần Web client ID thật trong `strings.xml` |
| Quên mật khẩu (extend) | Nhập Gmail, xác thực OTP, rồi đặt mật khẩu mới |
| Sửa hồ sơ | Chỉ sửa được tên; Gmail là tên đăng nhập nên chỉ đọc |

### 2. Tìm kiếm và đặt phòng
![Use case tìm kiếm và đặt phòng](docs/usecase/usecase-2-tim-va-dat-phong.png)

| Use case | Mô tả |
|---|---|
| Tìm kiếm và lọc | Chọn vùng, ngày, số khách; sắp xếp theo đánh giá hoặc giá; lọc 6 tiện nghi |
| Xem chi tiết chỗ ở | Ảnh vuốt ngang, mô tả, tiện nghi, đánh giá của khách trước |
| Lưu yêu thích | Thêm/bỏ chỗ ở khỏi tab Favorites |
| Đặt phòng và thanh toán | Màn `ConfirmActivity`: sửa ngày/khách, xác nhận và thanh toán, sau đó sang màn thành công |
| Tính tổng tiền (include) | Số đêm × giá + phí phụ (`PricingUtil.total`) |
| Kiểm tra trùng ngày (include) | Không cho đặt chồng ngày, không vượt sức chứa, tối thiểu 1 người lớn (`DatabaseHelper.isAvailable`) |
| Giữ chỗ 10 phút (include) | Hết thời gian giữ chỗ thì phải đặt lại (`Constants.HOLD_MILLIS`) |

### 3. Sau khi đặt
![Use case sau khi đặt](docs/usecase/usecase-3-sau-khi-dat.png)

| Use case | Mô tả |
|---|---|
| Xem đơn đặt | Tab Bookings chia 3 nhóm: sắp tới, đã qua, đã huỷ; đơn qua ngày trả phòng tự thành `COMPLETED` |
| Huỷ đơn | Huỷ đơn `PAID` còn hiệu lực, đơn chuyển sang `CANCELLED` |
| Tính tiền hoàn (include) | Trước 3 ngày hoàn 100%, còn 1–2 ngày hoàn 50%, sát ngày không hoàn |
| Viết đánh giá | Chấm sao và nhận xét cho chỗ ở đã ở |
| Đơn đã hoàn thành? (include) | Chỉ cho đánh giá khi có đơn `COMPLETED` và chưa đánh giá chỗ đó |
| Xem hộp thư | Tab Inbox hiện các thông báo của tài khoản |

## Sơ đồ use case: vai trò Chủ nhà và Quản trị viên
Đã cài đặt (DB bản 6). Chủ nhà kế thừa mọi use case của Khách; Admin là tài khoản tạo sẵn (`admin@gmail.com`), không tự đăng ký.

| Vai trò | Cách có được | Chức năng chính |
|---|---|---|
| Khách (`GUEST`) | Đăng ký bình thường | Tìm, đặt phòng, huỷ, đánh giá (đã có) |
| Chủ nhà (`HOST`) | Nộp đơn, được Admin duyệt | Đăng và quản lý chỗ ở, xem đơn, đánh giá, doanh thu |
| Quản trị viên (`ADMIN`) | Tạo sẵn trong dữ liệu mẫu | Duyệt hoặc từ chối đơn làm chủ nhà |

Điều kiện nộp đơn: tài khoản là `GUEST`, nhập số điện thoại hợp lệ (10 số, bắt đầu bằng 0), chưa có đơn `PENDING`, và đã đồng ý điều khoản. Việc duyệt chỉ mang tính mô phỏng vì app không có server.

| Vai trò | Vào bằng | Màn hình |
|---|---|---|
| Khách | tab Hồ sơ → "Đăng ký làm chủ nhà" | `HostRequestActivity`; trạng thái đơn hiện ở Hồ sơ |
| Chủ nhà | tab Hồ sơ → "Quản lý chỗ ở của tôi" | `HostHomeActivity`, `HostListingActivity`, `HostBlockedActivity`, `HostReportActivity` (đơn / doanh thu / đánh giá) |
| Admin | đăng nhập `admin@gmail.com` | `AdminRequestsActivity`: duyệt / từ chối đơn, khoá / mở tài khoản |

### 4. Đăng ký làm chủ nhà
![Use case đăng ký làm chủ nhà](docs/usecase/usecase-4-dang-ky-chu-nha.png)

### 5. Chủ nhà
![Use case chủ nhà](docs/usecase/usecase-5-chu-nha.png)

### 6. Quản trị viên
![Use case quản trị viên](docs/usecase/usecase-6-admin.png)

## Các chức năng đã hoàn thiện
| Chức năng | Nơi làm | Kiến thức |
|---|---|---|
| Sắp xếp (rating, giá tăng/giảm) | `SearchFragment` + `Spinner` | Spinner, SQL `ORDER BY` |
| Lọc tiện nghi (6 CheckBox) | `FilterActivity`, `DatabaseHelper.getListings` | CheckBox, SQL `LIKE`; bộ lọc được nhớ khi mở lại |
| Ảnh chi tiết vuốt ngang | `DetailActivity`, `ImageFragment`, `ImageSliderAdapter` | ViewPager2 + Fragment |
| Viết đánh giá | `DetailActivity` + `dialog_review` | AlertDialog, RatingBar; chỉ khi có đơn COMPLETED và chưa đánh giá |
| Chia tab Bookings 3 nhóm | `BookingsFragment` | Tab Upcoming / Past / Cancelled; đơn qua ngày trả phòng tự thành COMPLETED |
| Đăng ký / đăng nhập | `LoginActivity`, `AuthUtil`, `PasswordUtil`, `SessionManager`, `dialog_otp.xml` | EditText.setError, AlertDialog, SharedPreferences; OTP mô phỏng hiện bằng Toast (chưa gửi email thật); mật khẩu băm SHA-256 + muối riêng |
| Sửa hồ sơ | `ProfileFragment` | EditText; chỉ sửa tên, Gmail là tên đăng nhập nên chỉ đọc |
| Sửa ngày/khách ở màn Confirm | `ConfirmActivity` + `SearchActivity` | ActivityForResult, kiểm tra sức chứa và trùng ngày |
| Icon tab, logo, ảnh minh hoạ | `res/drawable/ic_tab_*.xml`, `ic_logo.xml`, `room*.xml` | Vector Drawable |
| Chọn vùng "Where to?" | `SearchActivity` + `item_region.xml` | GridView + BaseAdapter |
| Chuỗi giao diện trong layout | `res/values/strings.xml` | String resource |

## Việc còn có thể mở rộng
- Thêm ảnh thật cho từng chỗ ở (hiện dùng lại 5 ảnh vector `room1`…`room5`)
- Chuyển nốt chuỗi trong code Java (Toast, setText) sang `strings.xml`
- Nhắc nhận phòng bằng `BroadcastReceiver` + notification (tuỳ chọn, ngoài tài liệu)
- Trả một phần, mã giảm giá (giai đoạn 2)

## Quy tắc nghiệp vụ đã cài sẵn
- Tổng tiền = số đêm × giá + phí phụ (`PricingUtil.total`)
- Tối thiểu 1 người lớn; không vượt sức chứa
- Không đặt trùng ngày (`DatabaseHelper.isAvailable`)
- Giữ chỗ 10 phút khi ở màn thanh toán
- Huỷ trước 3 ngày hoàn 100%, 1–2 ngày hoàn 50%, sát ngày không hoàn
