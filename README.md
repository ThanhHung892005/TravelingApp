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
6. Chạy unit test (không cần máy ảo): `./gradlew testDebugUnitTest` – 23 test cho `PricingUtil`, `DateUtil`, `PasswordUtil`, `AuthUtil`.

## Dữ liệu mẫu (tự tạo lần đầu mở app)
- **Tài khoản demo:** Gmail `demo@gmail.com`, mật khẩu `1234` (đã có sẵn 3 đơn đặt, 3 thông báo). Đăng nhập bằng **Gmail** (chỉ nhận `@gmail.com`, không phân biệt hoa/thường). Mật khẩu được băm SHA-256 kèm muối ngẫu nhiên riêng của từng tài khoản, không lưu thô. Ba tài khoản mẫu còn lại: `john@`, `jennifer@`, `elizabeth@gmail.com` (cùng mật khẩu `1234`)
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
