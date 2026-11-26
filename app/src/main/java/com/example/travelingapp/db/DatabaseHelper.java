package com.example.travelingapp.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.AuthUtil;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PasswordUtil;

import java.util.ArrayList;

// Toàn bộ thao tác SQLite nằm ở đây (xem Chương 6 - SQLiteOpenHelper).
// Các Activity/Fragment chỉ gọi hàm, không tự viết SQL.
public class DatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "traveling.db";
    // Lịch sử phiên bản:
    //   2 = thêm điểm sao mới cho dữ liệu mẫu
    //   3 = mật khẩu được băm (SHA-256) thay vì lưu thô
    //   4 = đăng nhập bằng email (Gmail) thay vì SĐT; mỗi tài khoản có muối riêng
    private static final int DB_VERSION = 4;

    public DatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    // ===================== TẠO BẢNG =====================
    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE User (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "email TEXT UNIQUE, name TEXT, password TEXT, salt TEXT)");

        db.execSQL("CREATE TABLE Listing (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "name TEXT, location TEXT, category TEXT, type TEXT, " +
                "price INTEGER, bedrooms INTEGER, beds INTEGER, baths INTEGER, " +
                "guests_max INTEGER, image TEXT, description TEXT, " +
                "amenities TEXT, rating REAL)");

        db.execSQL("CREATE TABLE Booking (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "user_id INTEGER, listing_id INTEGER, " +
                "check_in TEXT, check_out TEXT, guests INTEGER, " +
                "total REAL, status TEXT, ref_code TEXT, created_at TEXT)");

        db.execSQL("CREATE TABLE Favorite (" +
                "user_id INTEGER, listing_id INTEGER, " +
                "PRIMARY KEY (user_id, listing_id))");

        db.execSQL("CREATE TABLE Review (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "user_id INTEGER, listing_id INTEGER, " +
                "rating INTEGER, content TEXT, created_at TEXT)");

        db.execSQL("CREATE TABLE Notification (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "user_id INTEGER, title TEXT, content TEXT, created_at TEXT)");

        seedData(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Bản 1 -> chỉ có dữ liệu mẫu cũ, nạp lại từ đầu cho đơn giản.
        if (oldVersion < 2) {
            db.execSQL("DROP TABLE IF EXISTS Notification");
            db.execSQL("DROP TABLE IF EXISTS Review");
            db.execSQL("DROP TABLE IF EXISTS Favorite");
            db.execSQL("DROP TABLE IF EXISTS Booking");
            db.execSQL("DROP TABLE IF EXISTS Listing");
            db.execSQL("DROP TABLE IF EXISTS User");
            onCreate(db);
            return;
        }
        // Bản 2 -> 3: GIỮ NGUYÊN đơn đặt, yêu thích, đánh giá; chỉ băm lại mật khẩu đang lưu thô.
        if (oldVersion < 3) {
            Cursor c = db.rawQuery("SELECT id, phone, password FROM User", null);
            while (c.moveToNext()) {
                ContentValues v = new ContentValues();
                v.put("password", PasswordUtil.hash(c.getString(1), c.getString(2)));
                db.update("User", v, "id=?", new String[]{String.valueOf(c.getInt(0))});
            }
            c.close();
        }
        // Bản 3 -> 4: đổi định danh từ SĐT sang email, GIỮ NGUYÊN mọi dữ liệu khác.
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE User ADD COLUMN salt TEXT");
            // Mật khẩu cũ được băm với muối = SĐT; giữ nguyên muối đó nên không phải băm lại.
            db.execSQL("UPDATE User SET salt = phone");

            // Đọc hết ra danh sách trước rồi mới sửa, tránh vừa duyệt vừa ghi cùng bảng.
            ArrayList<int[]> ids = new ArrayList<>();
            ArrayList<String> emails = new ArrayList<>();
            java.util.HashSet<String> used = new java.util.HashSet<>();
            Cursor c = db.rawQuery("SELECT id, phone, email FROM User", null);
            while (c.moveToNext()) {
                String email = AuthUtil.normalizeEmail(c.getString(2));
                // Chưa có email, hoặc trùng với người khác -> tạo email tạm từ SĐT
                if (email.isEmpty() || used.contains(email)) {
                    email = seedEmailFor(c.getString(1));
                }
                used.add(email);
                ids.add(new int[]{c.getInt(0)});
                emails.add(email);
            }
            c.close();
            for (int i = 0; i < ids.size(); i++) {
                ContentValues v = new ContentValues();
                v.put("email", emails.get(i));
                db.update("User", v, "id=?", new String[]{String.valueOf(ids.get(i)[0])});
            }
            db.execSQL("CREATE UNIQUE INDEX idx_user_email ON User(email)");
        }
    }

    // Email cho tài khoản cũ chưa có email: 4 tài khoản mẫu có email riêng, còn lại lấy "SĐT@gmail.com".
    private static String seedEmailFor(String phone) {
        if ("0900000000".equals(phone)) return "demo@gmail.com";
        if ("0900000001".equals(phone)) return "john@gmail.com";
        if ("0900000002".equals(phone)) return "jennifer@gmail.com";
        if ("0900000003".equals(phone)) return "elizabeth@gmail.com";
        return phone + "@gmail.com";
    }

    // ===================== DỮ LIỆU MẪU =====================
    private void seedData(SQLiteDatabase db) {
        // ---------- 1. NGƯỜI DÙNG MẪU (id tự tăng: 1, 2, 3, 4) ----------
        // Tài khoản demo để đăng nhập thử: demo@gmail.com / mật khẩu 1234
        addUser(db, "demo@gmail.com", "Demo User", "1234");
        addUser(db, "john@gmail.com", "John King", "1234");
        addUser(db, "jennifer@gmail.com", "Jennifer Harris", "1234");
        addUser(db, "elizabeth@gmail.com", "Elizabeth Lopez", "1234");

        // ---------- 2. CHỖ Ở MẪU (id tự tăng 1..15) ----------
        // Cột location có ghi vùng (Asia / Europe) để lọc "Where to?" bằng LIKE hoạt động.
        // Tên ảnh (cột image) là file trong res/drawable: room1 .. room5.

        // --- Beach (id 1..6) ---
        addListing(db, "Balian treehouse", "Bali, Indonesia, Asia", "Beach", "Entire place",
                20, 1, 1, 1, 2, "room1",
                "Biệt thự Bali yên tĩnh, cách biển vài phút đi bộ, có hồ bơi và vườn nhiệt đới.",
                "Wifi,Kitchen,Pool,Garden", 4.5);
        addListing(db, "Apartment in Omaha", "Omaha, USA", "Beach", "Entire place",
                20, 1, 1, 1, 2, "room2",
                "Căn hộ sáng sủa, đầy đủ tiện nghi, gần bờ hồ.",
                "Wifi,Kitchen,Washer", 5.0);
        addListing(db, "Apartment in San Jose", "San Jose, USA", "Beach", "Private room",
                28, 1, 1, 1, 2, "room3",
                "Phòng riêng gần trung tâm, có phòng tắm riêng.",
                "Wifi,Iron,Hair dryer", 5.0);
        addListing(db, "Seaside villa", "Phuket, Thailand, Asia", "Beach", "Entire place",
                120, 3, 4, 2, 6, "room1",
                "Villa sát biển với hồ bơi riêng, phù hợp gia đình đông người.",
                "Wifi,Kitchen,Pool,Gym,Garden", 4.7);
        addListing(db, "Beach bungalow", "Nha Trang, Vietnam, Asia", "Beach", "Private room",
                35, 1, 1, 1, 2, "room2",
                "Bungalow nhỏ cách biển 50 mét, có ban công nhìn ra biển.",
                "Wifi,Outdoor space,Hair dryer", 4.4);
        addListing(db, "Riviera studio", "Nice, France, Europe", "Beach", "Entire place",
                95, 1, 1, 1, 2, "room3",
                "Studio hiện đại gần bãi biển và khu phố cổ.",
                "Wifi,Kitchen,Washer,Iron", 4.6);

        // --- Mountain (id 7..11) ---
        addListing(db, "Mountain cabin", "Alps, Switzerland, Europe", "Mountain", "Entire place",
                55, 2, 3, 1, 4, "room4",
                "Nhà gỗ trên núi, có lò sưởi và view dãy Alps.",
                "Wifi,Kitchen,Fireplace", 4.8);
        addListing(db, "Chalet with fireplace", "Chamonix, France, Europe", "Mountain", "Entire place",
                140, 3, 5, 2, 8, "room4",
                "Chalet rộng rãi gần khu trượt tuyết, có phòng xông hơi.",
                "Wifi,Kitchen,Fireplace,Washer,Gym", 4.9);
        addListing(db, "Highland homestay", "Sapa, Vietnam, Asia", "Mountain", "Private room",
                18, 1, 2, 1, 3, "room5",
                "Homestay của người dân bản địa, ngắm ruộng bậc thang.",
                "Wifi,Garden,Outdoor space", 4.3);
        addListing(db, "Tea hill lodge", "Da Lat, Vietnam, Asia", "Mountain", "Entire place",
                45, 2, 2, 1, 4, "room2",
                "Nhà gỗ giữa đồi chè, không khí mát mẻ quanh năm.",
                "Wifi,Kitchen,Garden,BBQ", 4.6);
        addListing(db, "Dorm in Innsbruck", "Innsbruck, Austria, Europe", "Mountain", "Dormitory",
                15, 1, 6, 2, 6, "room5",
                "Phòng tập thể sạch sẽ cho người đi bộ đường dài.",
                "Wifi,Kitchen,Washer", 4.0);

        // --- Camping (id 12..15) ---
        addListing(db, "Forest tent", "Da Lat, Vietnam, Asia", "Camping", "Dormitory",
                12, 1, 4, 1, 4, "room5",
                "Khu cắm trại trong rừng thông, có sẵn lều và túi ngủ.",
                "Outdoor space,BBQ", 4.2);
        addListing(db, "Lakeside camp", "Lake Bled, Slovenia, Europe", "Camping", "Private room",
                30, 1, 2, 1, 2, "room4",
                "Lều cao cấp bên hồ, có thuyền kayak miễn phí.",
                "Outdoor space,BBQ,Kayak", 4.5);
        addListing(db, "Pine glamping dome", "Da Lat, Vietnam, Asia", "Camping", "Entire place",
                60, 1, 1, 1, 2, "room3",
                "Lều vòm trong suốt giữa rừng thông, ngắm sao ban đêm.",
                "Wifi,Hair dryer,Outdoor space", 4.8);
        addListing(db, "Desert camp", "Wadi Rum, Jordan, Asia", "Camping", "Dormitory",
                25, 1, 4, 1, 6, "room1",
                "Trại sa mạc kiểu Bedouin, có bữa tối quanh lửa trại.",
                "Outdoor space,BBQ", 4.1);

        // ---------- 3. ĐÁNH GIÁ MẪU (user 2,3,4 viết cho listing 1,2,4,7,8,14) ----------
        addReview(db, 2, 1, 4, "We loved staying in this charming home! It had all the amenities we needed.", "2025-01-10 09:00");
        addReview(db, 3, 1, 3, "The location was convenient, but we were disappointed with the cleanliness.", "2025-01-12 15:30");
        addReview(db, 4, 1, 5, "The photos don't do this home justice - it's absolutely stunning in person.", "2025-01-20 11:20");
        addReview(db, 2, 2, 5, "Căn hộ sạch sẽ, chủ nhà thân thiện.", "2025-02-02 08:10");
        addReview(db, 4, 4, 5, "This home was perfect for our family vacation! The kids loved the pool.", "2025-02-15 18:45");
        addReview(db, 3, 7, 5, "Cozy cabin, the fireplace was perfect on cold nights.", "2025-03-01 20:00");
        addReview(db, 2, 8, 5, "Great chalet, very close to the ski lift.", "2025-03-05 10:00");
        addReview(db, 4, 14, 4, "Ngắm sao rất đẹp, hơi lạnh về đêm.", "2025-03-10 07:30");

        // Điểm sao = trung bình review thật, nên tính lại cho mọi chỗ ở sau khi nạp review mẫu
        for (int id = 1; id <= 15; id++) recalcRating(db, id);

        // ---------- 4. ĐƠN ĐẶT MẪU CHO TÀI KHOẢN DEMO (user 1) ----------
        // Ngày tính theo hôm nay để dữ liệu luôn hợp lý, dù chạy app vào lúc nào.
        // Đơn đã hoàn tất (quá khứ) -> để thử chức năng viết đánh giá.
        addBooking(db, 1, 7, DateUtil.addDays(-20), DateUtil.addDays(-17), 2, 175.0,
                Constants.STATUS_COMPLETED, "00000072697001");
        // Đơn sắp tới (còn > 3 ngày) -> huỷ sẽ được hoàn 100%.
        addBooking(db, 1, 1, DateUtil.addDays(10), DateUtil.addDays(13), 2, 70.0,
                Constants.STATUS_PAID, "00000072697002");
        // Đơn đã huỷ -> để thấy trạng thái CANCELLED trong danh sách.
        addBooking(db, 1, 4, DateUtil.addDays(30), DateUtil.addDays(32), 4, 250.0,
                Constants.STATUS_CANCELLED, "00000072697003");

        // ---------- 5. THÔNG BÁO MẪU CHO TÀI KHOẢN DEMO ----------
        addNotification(db, 1, "Chào mừng đến với Traveling", "Tài khoản demo đã sẵn sàng. Hãy thử đặt phòng!");
        addNotification(db, 1, "Đặt phòng thành công", "Mountain cabin, mã 00000072697001");
        addNotification(db, 1, "Đặt phòng thành công", "Balian treehouse, mã 00000072697002");
    }

    // ----- Các hàm phụ chỉ dùng khi tạo dữ liệu mẫu -----
    private void addUser(SQLiteDatabase db, String email, String name, String password) {
        String salt = PasswordUtil.newSalt();
        ContentValues v = new ContentValues();
        v.put("email", email);
        v.put("name", name);
        v.put("salt", salt);
        v.put("password", PasswordUtil.hash(salt, password));
        db.insert("User", null, v);
    }

    private void addReview(SQLiteDatabase db, int userId, int listingId,
                           int rating, String content, String createdAt) {
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("listing_id", listingId);
        v.put("rating", rating);
        v.put("content", content);
        v.put("created_at", createdAt);
        db.insert("Review", null, v);
    }

    private void addBooking(SQLiteDatabase db, int userId, int listingId,
                            String checkIn, String checkOut, int guests,
                            double total, String status, String refCode) {
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("listing_id", listingId);
        v.put("check_in", checkIn);
        v.put("check_out", checkOut);
        v.put("guests", guests);
        v.put("total", total);
        v.put("status", status);
        v.put("ref_code", refCode);
        v.put("created_at", DateUtil.nowText());
        db.insert("Booking", null, v);
    }

    private void addNotification(SQLiteDatabase db, int userId, String title, String content) {
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("title", title);
        v.put("content", content);
        v.put("created_at", DateUtil.nowText());
        db.insert("Notification", null, v);
    }

    private void addListing(SQLiteDatabase db, String name, String location,
                            String category, String type, int price,
                            int bedrooms, int beds, int baths, int guestsMax,
                            String image, String desc, String amenities, double rating) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("location", location);
        v.put("category", category);
        v.put("type", type);
        v.put("price", price);
        v.put("bedrooms", bedrooms);
        v.put("beds", beds);
        v.put("baths", baths);
        v.put("guests_max", guestsMax);
        v.put("image", image);
        v.put("description", desc);
        v.put("amenities", amenities);
        v.put("rating", rating);
        db.insert("Listing", null, v);
    }

    // ===================== NGƯỜI DÙNG =====================
    // true nếu email đã có tài khoản. Dùng để báo lỗi sớm, TRƯỚC khi gửi mã OTP.
    public boolean isEmailRegistered(String email) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM User WHERE email=?", new String[]{AuthUtil.normalizeEmail(email)});
        boolean exists = c.moveToFirst();
        c.close();
        return exists;
    }

    // Trả về id người dùng mới, hoặc -1 nếu email đã tồn tại.
    public long registerUser(String email, String name, String password) {
        String salt = PasswordUtil.newSalt();   // mỗi tài khoản một muối riêng
        ContentValues v = new ContentValues();
        v.put("email", AuthUtil.normalizeEmail(email));
        v.put("name", name);
        v.put("salt", salt);
        v.put("password", PasswordUtil.hash(salt, password));
        return getWritableDatabase().insert("User", null, v); // trùng email -> -1
    }

    // Trả về User nếu đúng, null nếu sai.
    // Lấy muối của tài khoản ra, băm mật khẩu vừa nhập với muối đó rồi so với chuỗi đã lưu.
    public User login(String email, String password) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, email, salt, password FROM User WHERE email=?",
                new String[]{AuthUtil.normalizeEmail(email)});
        User u = null;
        if (c.moveToFirst()) {
            String hashed = PasswordUtil.hash(c.getString(3), password);
            if (hashed.equals(c.getString(4))) {
                u = new User();
                u.id = c.getInt(0);
                u.name = c.getString(1);
                u.email = c.getString(2);
            }
        }
        c.close();
        return u;
    }

    // Email là tên đăng nhập nên không cho đổi; chỉ đổi được tên hiển thị.
    public void updateName(int userId, String name) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        getWritableDatabase().update("User", v, "id=?", new String[]{String.valueOf(userId)});
    }

    // ===================== CHỖ Ở =====================
    // Tìm kiếm + lọc + sắp xếp. Tham số nào rỗng/0 thì bỏ qua điều kiện đó.
    // amenities: chuỗi tiện nghi cần có, cách nhau dấu phẩy, ví dụ "Wifi,Pool" (rỗng = không lọc)
    // guests   : số khách; chỉ lấy chỗ ở chứa được ít nhất ngần này người (0 = không lọc)
    // checkIn/checkOut: chỉ lấy chỗ ở còn trống cả khoảng ngày này (rỗng = không lọc)
    public ArrayList<Listing> getListings(String category, String location,
                                          int maxPrice, String type, String amenities,
                                          int guests, String checkIn, String checkOut,
                                          String orderBy) {
        StringBuilder where = new StringBuilder("1=1");
        ArrayList<String> args = new ArrayList<>();

        if (category != null && !category.isEmpty()) {
            where.append(" AND category=?");
            args.add(category);
        }
        if (location != null && !location.isEmpty() && !location.equals("Anywhere")) {
            where.append(" AND location LIKE ?");
            args.add("%" + location + "%");
        }
        if (maxPrice > 0) {
            where.append(" AND price<=?");
            args.add(String.valueOf(maxPrice));
        }
        if (type != null && !type.isEmpty()) {
            where.append(" AND type=?");
            args.add(type);
        }
        // Đủ chỗ cho số khách
        if (guests > 0) {
            where.append(" AND guests_max>=?");
            args.add(String.valueOf(guests));
        }
        // Còn trống trong khoảng ngày: loại bỏ chỗ ở có đơn (chưa huỷ) chồng khoảng ngày này.
        // Cùng quy tắc chồng ngày với isAvailable(): cũ.check_in < mới.check_out VÀ cũ.check_out > mới.check_in
        if (checkIn != null && !checkIn.isEmpty() && checkOut != null && !checkOut.isEmpty()) {
            where.append(" AND id NOT IN (SELECT listing_id FROM Booking " +
                    "WHERE status<>'CANCELLED' AND check_in < ? AND check_out > ?)");
            args.add(checkOut);
            args.add(checkIn);
        }
        // Mỗi tiện nghi được chọn là 1 điều kiện LIKE (chỗ ở phải có TẤT CẢ tiện nghi đã chọn)
        if (amenities != null && !amenities.isEmpty()) {
            for (String a : amenities.split(",")) {
                where.append(" AND amenities LIKE ?");
                args.add("%" + a.trim() + "%");
            }
        }

        Cursor c = getReadableDatabase().query("Listing", null, where.toString(),
                args.toArray(new String[0]), null, null, orderBy);
        return readListings(c);
    }

    public Listing getListing(int id) {
        Cursor c = getReadableDatabase().query("Listing", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        ArrayList<Listing> list = readListings(c);
        return list.isEmpty() ? null : list.get(0);
    }

    private ArrayList<Listing> readListings(Cursor c) {
        ArrayList<Listing> list = new ArrayList<>();
        while (c.moveToNext()) {
            Listing l = new Listing();
            l.id = c.getInt(c.getColumnIndexOrThrow("id"));
            l.name = c.getString(c.getColumnIndexOrThrow("name"));
            l.location = c.getString(c.getColumnIndexOrThrow("location"));
            l.category = c.getString(c.getColumnIndexOrThrow("category"));
            l.type = c.getString(c.getColumnIndexOrThrow("type"));
            l.price = c.getInt(c.getColumnIndexOrThrow("price"));
            l.bedrooms = c.getInt(c.getColumnIndexOrThrow("bedrooms"));
            l.beds = c.getInt(c.getColumnIndexOrThrow("beds"));
            l.baths = c.getInt(c.getColumnIndexOrThrow("baths"));
            l.guestsMax = c.getInt(c.getColumnIndexOrThrow("guests_max"));
            l.image = c.getString(c.getColumnIndexOrThrow("image"));
            l.description = c.getString(c.getColumnIndexOrThrow("description"));
            l.amenities = c.getString(c.getColumnIndexOrThrow("amenities"));
            l.rating = c.getDouble(c.getColumnIndexOrThrow("rating"));
            list.add(l);
        }
        c.close();
        return list;
    }

    // ===================== YÊU THÍCH =====================
    public boolean isFavorite(int userId, int listingId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM Favorite WHERE user_id=? AND listing_id=?",
                new String[]{String.valueOf(userId), String.valueOf(listingId)});
        boolean exist = c.moveToFirst();
        c.close();
        return exist;
    }

    // Đang thích thì bỏ thích, chưa thích thì thêm. Trả về trạng thái mới.
    public boolean toggleFavorite(int userId, int listingId) {
        if (isFavorite(userId, listingId)) {
            getWritableDatabase().delete("Favorite", "user_id=? AND listing_id=?",
                    new String[]{String.valueOf(userId), String.valueOf(listingId)});
            return false;
        }
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("listing_id", listingId);
        getWritableDatabase().insert("Favorite", null, v);
        return true;
    }

    public ArrayList<Listing> getFavorites(int userId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT l.* FROM Listing l JOIN Favorite f ON l.id = f.listing_id " +
                        "WHERE f.user_id=?", new String[]{String.valueOf(userId)});
        return readListings(c);
    }

    // ===================== ĐẶT PHÒNG =====================
    // Phòng còn trống nếu KHÔNG có đơn nào (chưa huỷ) chồng khoảng ngày.
    // Hai khoảng chồng nhau khi: cũ.check_in < mới.check_out VÀ cũ.check_out > mới.check_in
    public boolean isAvailable(int listingId, String checkIn, String checkOut) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM Booking WHERE listing_id=? AND status<>'CANCELLED' " +
                        "AND check_in < ? AND check_out > ?",
                new String[]{String.valueOf(listingId), checkOut, checkIn});
        boolean busy = c.moveToFirst();
        c.close();
        return !busy;
    }

    // Người dùng này đã có đơn (chưa huỷ) trùng khoảng ngày ở BẤT KỲ chỗ ở nào chưa?
    // Một người không thể ở 2 nơi cùng lúc. Cùng quy tắc chồng ngày với isAvailable().
    public boolean hasOverlappingBooking(int userId, String checkIn, String checkOut) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM Booking WHERE user_id=? AND status<>'CANCELLED' " +
                        "AND check_in < ? AND check_out > ?",
                new String[]{String.valueOf(userId), checkOut, checkIn});
        boolean overlap = c.moveToFirst();
        c.close();
        return overlap;
    }

    // Trả về id đơn mới
    public long insertBooking(int userId, int listingId, String checkIn, String checkOut,
                              int guests, double total, String status, String refCode) {
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("listing_id", listingId);
        v.put("check_in", checkIn);
        v.put("check_out", checkOut);
        v.put("guests", guests);
        v.put("total", total);
        v.put("status", status);
        v.put("ref_code", refCode);
        v.put("created_at", DateUtil.nowText());
        return getWritableDatabase().insert("Booking", null, v);
    }

    // status = null -> lấy tất cả
    public ArrayList<Booking> getBookings(int userId, String status) {
        String sql = "SELECT b.id, b.listing_id, l.name, b.check_in, b.check_out, " +
                "b.guests, b.total, b.status, b.ref_code " +
                "FROM Booking b JOIN Listing l ON l.id = b.listing_id WHERE b.user_id=?";
        ArrayList<String> args = new ArrayList<>();
        args.add(String.valueOf(userId));
        if (status != null) {
            sql += " AND b.status=?";
            args.add(status);
        }
        sql += " ORDER BY b.check_in DESC";

        Cursor c = getReadableDatabase().rawQuery(sql, args.toArray(new String[0]));
        ArrayList<Booking> list = new ArrayList<>();
        while (c.moveToNext()) {
            Booking b = new Booking();
            b.id = c.getInt(0);
            b.listingId = c.getInt(1);
            b.listingName = c.getString(2);
            b.checkIn = c.getString(3);
            b.checkOut = c.getString(4);
            b.guests = c.getInt(5);
            b.total = c.getDouble(6);
            b.status = c.getString(7);
            b.refCode = c.getString(8);
            list.add(b);
        }
        c.close();
        return list;
    }

    public void updateBookingStatus(int bookingId, String status) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        getWritableDatabase().update("Booking", v, "id=?",
                new String[]{String.valueOf(bookingId)});
    }

    // Khách có đơn đã hoàn tất ở chỗ này không? (điều kiện để được viết đánh giá)
    public boolean hasCompletedBooking(int userId, int listingId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM Booking WHERE user_id=? AND listing_id=? AND status='COMPLETED'",
                new String[]{String.valueOf(userId), String.valueOf(listingId)});
        boolean ok = c.moveToFirst();
        c.close();
        return ok;
    }

    // ===================== ĐÁNH GIÁ =====================
    public void insertReview(int userId, int listingId, int rating, String content) {
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("listing_id", listingId);
        v.put("rating", rating);
        v.put("content", content);
        v.put("created_at", DateUtil.nowText());
        SQLiteDatabase w = getWritableDatabase();
        w.insert("Review", null, v);

        recalcRating(w, listingId);
    }

    // Điểm của chỗ ở = trung bình các review thật (làm tròn 1 chữ số).
    // Chưa có review nào thì giữ nguyên điểm mẫu.
    private void recalcRating(SQLiteDatabase w, int listingId) {
        Cursor c = w.rawQuery("SELECT AVG(rating), COUNT(*) FROM Review WHERE listing_id=?",
                new String[]{String.valueOf(listingId)});
        if (c.moveToFirst() && c.getInt(1) > 0) {
            double avg = Math.round(c.getDouble(0) * 10) / 10.0;
            ContentValues rv = new ContentValues();
            rv.put("rating", avg);
            w.update("Listing", rv, "id=?", new String[]{String.valueOf(listingId)});
        }
        c.close();
    }

    // Người dùng này đã đánh giá chỗ ở này chưa? (mỗi người chỉ đánh giá 1 lần)
    public boolean hasReviewed(int userId, int listingId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM Review WHERE user_id=? AND listing_id=?",
                new String[]{String.valueOf(userId), String.valueOf(listingId)});
        boolean ok = c.moveToFirst();
        c.close();
        return ok;
    }

    public ArrayList<Review> getReviews(int listingId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT u.name, r.rating, r.content, r.created_at " +
                        "FROM Review r JOIN User u ON u.id = r.user_id " +
                        "WHERE r.listing_id=? ORDER BY r.id DESC",
                new String[]{String.valueOf(listingId)});
        ArrayList<Review> list = new ArrayList<>();
        while (c.moveToNext()) {
            Review r = new Review();
            r.userName = c.getString(0);
            r.rating = c.getInt(1);
            r.content = c.getString(2);
            r.createdAt = c.getString(3);
            list.add(r);
        }
        c.close();
        return list;
    }

    // Đơn đã trả phòng (check_out < hôm nay) thì tự chuyển PAID -> COMPLETED.
    // Gọi mỗi lần mở tab Bookings. So sánh chuỗi "yyyy-MM-dd" được vì cùng định dạng.
    public void completePastBookings(int userId) {
        ContentValues v = new ContentValues();
        v.put("status", "COMPLETED");
        getWritableDatabase().update("Booking", v,
                "user_id=? AND status='PAID' AND check_out < ?",
                new String[]{String.valueOf(userId), DateUtil.addDays(0)});
    }

    // ===================== HỒ SƠ =====================
    public User getUser(int userId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, name, email FROM User WHERE id=?",
                new String[]{String.valueOf(userId)});
        User u = null;
        if (c.moveToFirst()) {
            u = new User();
            u.id = c.getInt(0);
            u.name = c.getString(1);
            u.email = c.getString(2);
        }
        c.close();
        return u;
    }

    // ===================== THÔNG BÁO (Inbox) =====================
    public void insertNotification(int userId, String title, String content) {
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("title", title);
        v.put("content", content);
        v.put("created_at", DateUtil.nowText());
        getWritableDatabase().insert("Notification", null, v);
    }

    // Mỗi phần tử là 1 chuỗi "Tiêu đề\nNội dung" để đổ thẳng vào ArrayAdapter<String>
    public ArrayList<String> getNotifications(int userId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT title, content, created_at FROM Notification " +
                        "WHERE user_id=? ORDER BY id DESC",
                new String[]{String.valueOf(userId)});
        ArrayList<String> list = new ArrayList<>();
        while (c.moveToNext()) {
            list.add(c.getString(0) + "\n" + c.getString(1) + "\n" + c.getString(2));
        }
        c.close();
        return list;
    }
}
