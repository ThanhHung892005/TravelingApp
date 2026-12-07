package com.example.travelingapp.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.HostRequest;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.AuthUtil;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.PasswordUtil;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;

// Toàn bộ thao tác SQLite nằm ở đây (xem Chương 6 - SQLiteOpenHelper).
// Các Activity/Fragment chỉ gọi hàm, không tự viết SQL.
public class DatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "traveling.db";
    // Lịch sử phiên bản:
    //   2 = thêm điểm sao mới cho dữ liệu mẫu
    //   3 = mật khẩu được băm (SHA-256) thay vì lưu thô
    //   4 = đăng nhập bằng email (Gmail) thay vì SĐT; mỗi tài khoản có muối riêng
    //   5 = Việt hoá tên chỗ ở, đánh giá mẫu, thông báo mẫu
    //   6 = vai trò Chủ nhà / Admin: cột role, phone, locked; host_id, hidden; bảng HostRequest, BlockedDate
    //   7 = khoá ngoại (FOREIGN KEY), Review duy nhất theo (user, chỗ ở), thêm chỉ mục; host_id trống = NULL
    //   8 = Booking.refund (tiền đã hoàn khi huỷ) để doanh thu chủ nhà giữ đúng phần không hoàn
    //   9 = thêm 10 chỗ ở mẫu: 5 ở Việt Nam, 5 ở Châu Phi
    private static final int DB_VERSION = 14;
    public static final long DEMO_PAYMENT_DECLINED = -2;
    private final Context context;

    public DatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        this.context = context.getApplicationContext();
    }

    private void addStayPolicyMetadata(SQLiteDatabase db) {
        addColumn(db, "Listing", "policy_version", "TEXT DEFAULT 'local-demo-v1'");
        addColumn(db, "Listing", "policy_zone", "TEXT");
        addColumn(db, "Booking", "policy_zone", "TEXT");
        addColumn(db, "Booking", "device_policy_zone", "INTEGER NOT NULL DEFAULT 0");
        db.execSQL("UPDATE Listing SET policy_version=?, policy_zone=? WHERE name=? AND location=?",
                new Object[]{com.example.travelingapp.util.CancellationPolicy.BALI_VERSION,
                        "Asia/Makassar", "Nhà trên cây Balian", "Bali, Indonesia, Asia"});
    }

    private void addPaymentSnapshot(SQLiteDatabase db) {
        addColumn(db, "Booking", "nightly_rate", "INTEGER");
        addColumn(db, "Booking", "service_fee", "REAL");
        addColumn(db, "Booking", "payment_method", "TEXT");
    }

    private void addBookingEventMetadata(SQLiteDatabase db) {
        addColumn(db, "Booking", "request_key", "TEXT");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_booking_request ON Booking(user_id, request_key)");
        addColumn(db, "Notification", "event_key", "TEXT");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_notification_event ON Notification(user_id, event_key)");
    }

    private void addSpecMetadata(SQLiteDatabase db) {
        addColumn(db, "User", "demo_mobile", "TEXT");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_user_demo_mobile ON User(demo_mobile)");
        addColumn(db, "User", "contact_email", "TEXT");
        addColumn(db, "User", "avatar_file", "TEXT");
        addColumn(db, "Listing", "gallery_images", "TEXT");
        addColumn(db, "Booking", "policy_version", "TEXT NOT NULL DEFAULT 'local-demo-v1'");
        addColumn(db, "Booking", "cancel_reason", "TEXT");
        addColumn(db, "Booking", "stay_name", "TEXT");
        addColumn(db, "Notification", "booking_id", "INTEGER");
        addColumn(db, "Notification", "read_at", "TEXT");
        db.execSQL("CREATE TABLE IF NOT EXISTS DemoMessage (user_id INTEGER NOT NULL REFERENCES User(id) ON DELETE CASCADE, "
                + "thread_id INTEGER NOT NULL, message_id TEXT NOT NULL, body TEXT NOT NULL, created_at TEXT NOT NULL, "
                + "PRIMARY KEY (user_id, thread_id, message_id))");
    }

    private void addColumn(SQLiteDatabase db, String table, String column, String definition) {
        if (!hasColumn(db, table, column)) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }

    // ===================== TẠO BẢNG =====================
    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE User (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "email TEXT UNIQUE, name TEXT, password TEXT, salt TEXT, " +
                "role TEXT DEFAULT 'GUEST', phone TEXT DEFAULT '', locked INTEGER DEFAULT 0)");

        createTables(db, "");
        createIndexes(db);
        addSpecMetadata(db);
        addBookingEventMetadata(db);
        addPaymentSnapshot(db);
        seedData(db);
        addStayPolicyMetadata(db);
    }

    // Bật khoá ngoại sau khi tạo/nâng cấp xong (lúc tạo bảng và dựng lại bảng thì để tắt cho dễ).
    @Override
    public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        if (!db.isReadOnly()) db.setForeignKeyConstraintsEnabled(true);
    }

    // Tạo 7 bảng có khoá ngoại. sfx = "" khi tạo mới; "_new" khi dựng lại bảng lúc nâng cấp từ bản 6.
    // Khoá ngoại luôn trỏ tới tên bảng chính thức (User, Listing).
    private void createTables(SQLiteDatabase db, String sfx) {
        db.execSQL("CREATE TABLE Listing" + sfx + " (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "name TEXT, location TEXT, category TEXT, type TEXT, " +
                "price INTEGER, bedrooms INTEGER, beds INTEGER, baths INTEGER, " +
                "guests_max INTEGER, image TEXT, description TEXT, " +
                "amenities TEXT, rating REAL, hidden INTEGER DEFAULT 0, " +
                "host_id INTEGER REFERENCES User(id))");
        db.execSQL("CREATE TABLE Booking" + sfx + " (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "user_id INTEGER NOT NULL REFERENCES User(id), " +
                "listing_id INTEGER NOT NULL REFERENCES Listing(id), " +
                "check_in TEXT, check_out TEXT, guests INTEGER, " +
                "total REAL, status TEXT, ref_code TEXT, created_at TEXT, refund REAL DEFAULT 0)");
        db.execSQL("CREATE TABLE Favorite" + sfx + " (" +
                "user_id INTEGER NOT NULL REFERENCES User(id) ON DELETE CASCADE, " +
                "listing_id INTEGER NOT NULL REFERENCES Listing(id) ON DELETE CASCADE, " +
                "PRIMARY KEY (user_id, listing_id))");
        // Mỗi người chỉ đánh giá một chỗ ở một lần (DB chặn, không chỉ code)
        db.execSQL("CREATE TABLE Review" + sfx + " (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "user_id INTEGER NOT NULL REFERENCES User(id), " +
                "listing_id INTEGER NOT NULL REFERENCES Listing(id), " +
                "rating INTEGER, content TEXT, created_at TEXT, " +
                "UNIQUE (user_id, listing_id))");
        db.execSQL("CREATE TABLE Notification" + sfx + " (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "user_id INTEGER NOT NULL REFERENCES User(id) ON DELETE CASCADE, " +
                "title TEXT, content TEXT, created_at TEXT)");
        db.execSQL("CREATE TABLE HostRequest" + sfx + " (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "user_id INTEGER NOT NULL REFERENCES User(id), " +
                "full_name TEXT, phone TEXT, address TEXT, description TEXT, " +
                "status TEXT, reason TEXT DEFAULT '', created_at TEXT, reviewed_at TEXT, " +
                "reviewed_by INTEGER REFERENCES User(id))");
        db.execSQL("CREATE TABLE BlockedDate" + sfx + " (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "listing_id INTEGER NOT NULL REFERENCES Listing(id) ON DELETE CASCADE, " +
                "date_from TEXT, date_to TEXT)");
    }

    // Chỉ mục cho các truy vấn hay dùng (xoá bảng thì chỉ mục mất theo nên tạo lại sau khi dựng bảng)
    private void createIndexes(SQLiteDatabase db) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_listing_host ON Listing(host_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_booking_user ON Booking(user_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_booking_listing ON Booking(listing_id, check_in)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_review_listing ON Review(listing_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_notif_user ON Notification(user_id)");
    }

    // Bản 6 -> 7: dựng lại 7 bảng có khoá ngoại, GIỮ NGUYÊN dữ liệu hợp lệ.
    // Dòng mồ côi (trỏ tới người/chỗ ở không còn) và đánh giá trùng bị bỏ khi chép.
    private void migrateToConstraints(SQLiteDatabase db) {
        createTables(db, "_new");
        String okUser = "user_id IN (SELECT id FROM User)";
        String okListing = "listing_id IN (SELECT id FROM Listing)";
        // host_id cũ = 0 hoặc không có thật -> NULL
        db.execSQL("INSERT INTO Listing_new (id,name,location,category,type,price,bedrooms,beds,baths," +
                "guests_max,image,description,amenities,rating,hidden,host_id) " +
                "SELECT id,name,location,category,type,price,bedrooms,beds,baths," +
                "guests_max,image,description,amenities,rating,hidden," +
                "CASE WHEN host_id IN (SELECT id FROM User) THEN host_id ELSE NULL END FROM Listing");
        db.execSQL("INSERT INTO Booking_new (id,user_id,listing_id,check_in,check_out,guests,total,status,ref_code,created_at) " +
                "SELECT id,user_id,listing_id,check_in,check_out,guests,total,status,ref_code,created_at FROM Booking " +
                "WHERE " + okUser + " AND " + okListing);
        db.execSQL("INSERT INTO Favorite_new (user_id,listing_id) SELECT user_id,listing_id FROM Favorite " +
                "WHERE " + okUser + " AND " + okListing);
        db.execSQL("INSERT OR IGNORE INTO Review_new (id,user_id,listing_id,rating,content,created_at) " +
                "SELECT id,user_id,listing_id,rating,content,created_at FROM Review " +
                "WHERE " + okUser + " AND " + okListing + " ORDER BY id");
        db.execSQL("INSERT INTO Notification_new (id,user_id,title,content,created_at) " +
                "SELECT id,user_id,title,content,created_at FROM Notification WHERE " + okUser);
        db.execSQL("INSERT INTO HostRequest_new (id,user_id,full_name,phone,address,description,status,reason," +
                "created_at,reviewed_at,reviewed_by) " +
                "SELECT id,user_id,full_name,phone,address,description,status,reason,created_at,reviewed_at," +
                "CASE WHEN reviewed_by IN (SELECT id FROM User) THEN reviewed_by ELSE NULL END " +
                "FROM HostRequest WHERE " + okUser);
        db.execSQL("INSERT INTO BlockedDate_new (id,listing_id,date_from,date_to) " +
                "SELECT id,listing_id,date_from,date_to FROM BlockedDate WHERE " + okListing);

        String[] tables = {"Booking", "Favorite", "Review", "Notification", "HostRequest", "BlockedDate", "Listing"};
        for (String t : tables) db.execSQL("DROP TABLE " + t);
        for (String t : tables) db.execSQL("ALTER TABLE " + t + "_new RENAME TO " + t);
        createIndexes(db);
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
        // Bản 4 -> 5: dịch dữ liệu mẫu sang tiếng Việt, GIỮ NGUYÊN dữ liệu người dùng tự tạo.
        if (oldVersion < 5) {
            String[][] listingNames = {
                    {"Balian treehouse", "Nhà trên cây Balian"},
                    {"Apartment in Omaha", "Căn hộ ở Omaha"},
                    {"Apartment in San Jose", "Căn hộ ở San Jose"},
                    {"Seaside villa", "Biệt thự ven biển"},
                    {"Beach bungalow", "Bungalow bên biển"},
                    {"Riviera studio", "Studio Riviera"},
                    {"Mountain cabin", "Nhà gỗ trên núi"},
                    {"Chalet with fireplace", "Chalet có lò sưởi"},
                    {"Highland homestay", "Homestay vùng cao"},
                    {"Tea hill lodge", "Nhà nghỉ đồi chè"},
                    {"Dorm in Innsbruck", "Phòng tập thể ở Innsbruck"},
                    {"Forest tent", "Lều trong rừng"},
                    {"Lakeside camp", "Trại bên hồ"},
                    {"Pine glamping dome", "Lều vòm giữa rừng thông"},
                    {"Desert camp", "Trại sa mạc"}
            };
            for (String[] p : listingNames) {
                db.execSQL("UPDATE Listing SET name=? WHERE name=?", new Object[]{p[1], p[0]});
                db.execSQL("UPDATE Notification SET content=REPLACE(content, ?, ?)", new Object[]{p[0], p[1]});
            }
            String[][] reviewTexts = {
                    {"We loved staying in this charming home! It had all the amenities we needed.", "Chúng tôi rất thích ngôi nhà xinh xắn này! Có đầy đủ mọi tiện nghi cần thiết."},
                    {"The location was convenient, but we were disappointed with the cleanliness.", "Vị trí thuận tiện nhưng chúng tôi hơi thất vọng về độ sạch sẽ."},
                    {"The photos don't do this home justice - it's absolutely stunning in person.", "Ảnh chụp không thể hiện hết vẻ đẹp của căn nhà, ngoài đời đẹp tuyệt vời."},
                    {"This home was perfect for our family vacation! The kids loved the pool.", "Căn nhà hoàn hảo cho kỳ nghỉ gia đình! Bọn trẻ rất thích hồ bơi."},
                    {"Cozy cabin, the fireplace was perfect on cold nights.", "Nhà gỗ ấm cúng, lò sưởi thật tuyệt vào những đêm lạnh."},
                    {"Great chalet, very close to the ski lift.", "Chalet tuyệt vời, rất gần cáp treo trượt tuyết."}
            };
            for (String[] p : reviewTexts) {
                db.execSQL("UPDATE Review SET content=? WHERE content=?", new Object[]{p[1], p[0]});
            }
        }
        // Bản 5 -> 6: thêm vai trò Chủ nhà / Admin, GIỮ NGUYÊN mọi dữ liệu cũ (người cũ thành GUEST).
        if (oldVersion < 6) {
            if (!hasColumn(db, "User", "role")) db.execSQL("ALTER TABLE User ADD COLUMN role TEXT DEFAULT 'GUEST'");
            // DB rất cũ (bản 1-3) đã có cột phone dùng làm tên đăng nhập nên chỉ thêm khi chưa có
            if (!hasColumn(db, "User", "phone")) db.execSQL("ALTER TABLE User ADD COLUMN phone TEXT DEFAULT ''");
            if (!hasColumn(db, "User", "locked")) db.execSQL("ALTER TABLE User ADD COLUMN locked INTEGER DEFAULT 0");
            db.execSQL("ALTER TABLE Listing ADD COLUMN host_id INTEGER DEFAULT 0");
            db.execSQL("ALTER TABLE Listing ADD COLUMN hidden INTEGER DEFAULT 0");
            createHostTables(db);
            seedRoles(db);
        }
        // Bản 6 -> 7: khoá ngoại, ràng buộc duy nhất, chỉ mục (giữ dữ liệu hợp lệ).
        if (oldVersion < 7) {
            migrateToConstraints(db);
        }
        // Bản 7 -> 8: thêm cột refund. Đơn đã huỷ từ trước coi như hoàn đủ (không còn dữ liệu để biết).
        if (oldVersion < 8) {
            if (!hasColumn(db, "Booking", "refund")) {
                db.execSQL("ALTER TABLE Booking ADD COLUMN refund REAL DEFAULT 0");
            }
            db.execSQL("UPDATE Booking SET refund = total WHERE status='CANCELLED'");
        }
        // Bản 8 -> 9: thêm chỗ ở mẫu Việt Nam + Châu Phi cho người đã có DB (không thêm lại nếu đã có tên đó).
        if (oldVersion < 9) {
            addExtraListings(db);
            db.execSQL("UPDATE Listing SET host_id=(SELECT id FROM User WHERE email='john@gmail.com') " +
                    "WHERE host_id IS NULL");
        }
        if (oldVersion < 11) addSpecMetadata(db);
        if (oldVersion < 12) addBookingEventMetadata(db);
        if (oldVersion < 13) addPaymentSnapshot(db);
        if (oldVersion < 14) addStayPolicyMetadata(db);
    }

    // Bảng cho vai trò chủ nhà: đơn xin làm chủ nhà và lịch bận của từng chỗ ở.
    private void createHostTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE HostRequest (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "user_id INTEGER, full_name TEXT, phone TEXT, address TEXT, description TEXT, " +
                "status TEXT, reason TEXT DEFAULT '', created_at TEXT, reviewed_at TEXT, reviewed_by INTEGER)");
        db.execSQL("CREATE TABLE BlockedDate (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "listing_id INTEGER, date_from TEXT, date_to TEXT)");
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        boolean found = false;
        while (c.moveToNext()) {
            if (column.equals(c.getString(1))) found = true;
        }
        c.close();
        return found;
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
        addListing(db, "Nhà trên cây Balian", "Bali, Indonesia, Asia", "Beach", "Entire place",
                20, 1, 1, 1, 2, "room1",
                "Biệt thự Bali yên tĩnh, cách biển vài phút đi bộ, có hồ bơi và vườn nhiệt đới.",
                "Wifi,Kitchen,Pool,Garden", 4.5);
        addListing(db, "Căn hộ ở Omaha", "Omaha, USA", "Beach", "Entire place",
                20, 1, 1, 1, 2, "room2",
                "Căn hộ sáng sủa, đầy đủ tiện nghi, gần bờ hồ.",
                "Wifi,Kitchen,Washer", 5.0);
        addListing(db, "Căn hộ ở San Jose", "San Jose, USA", "Beach", "Private room",
                28, 1, 1, 1, 2, "room3",
                "Phòng riêng gần trung tâm, có phòng tắm riêng.",
                "Wifi,Iron,Hair dryer", 5.0);
        addListing(db, "Biệt thự ven biển", "Phuket, Thailand, Asia", "Beach", "Entire place",
                120, 3, 4, 2, 6, "room1",
                "Villa sát biển với hồ bơi riêng, phù hợp gia đình đông người.",
                "Wifi,Kitchen,Pool,Gym,Garden", 4.7);
        addListing(db, "Bungalow bên biển", "Nha Trang, Vietnam, Asia", "Beach", "Private room",
                35, 1, 1, 1, 2, "room2",
                "Bungalow nhỏ cách biển 50 mét, có ban công nhìn ra biển.",
                "Wifi,Outdoor space,Hair dryer", 4.4);
        addListing(db, "Studio Riviera", "Nice, France, Europe", "Beach", "Entire place",
                95, 1, 1, 1, 2, "room3",
                "Studio hiện đại gần bãi biển và khu phố cổ.",
                "Wifi,Kitchen,Washer,Iron", 4.6);

        // --- Mountain (id 7..11) ---
        addListing(db, "Nhà gỗ trên núi", "Alps, Switzerland, Europe", "Mountain", "Entire place",
                55, 2, 3, 1, 4, "room4",
                "Nhà gỗ trên núi, có lò sưởi và view dãy Alps.",
                "Wifi,Kitchen,Fireplace", 4.8);
        addListing(db, "Chalet có lò sưởi", "Chamonix, France, Europe", "Mountain", "Entire place",
                140, 3, 5, 2, 8, "room4",
                "Chalet rộng rãi gần khu trượt tuyết, có phòng xông hơi.",
                "Wifi,Kitchen,Fireplace,Washer,Gym", 4.9);
        addListing(db, "Homestay vùng cao", "Sapa, Vietnam, Asia", "Mountain", "Private room",
                18, 1, 2, 1, 3, "room5",
                "Homestay của người dân bản địa, ngắm ruộng bậc thang.",
                "Wifi,Garden,Outdoor space", 4.3);
        addListing(db, "Nhà nghỉ đồi chè", "Da Lat, Vietnam, Asia", "Mountain", "Entire place",
                45, 2, 2, 1, 4, "room2",
                "Nhà gỗ giữa đồi chè, không khí mát mẻ quanh năm.",
                "Wifi,Kitchen,Garden,BBQ", 4.6);
        addListing(db, "Phòng tập thể ở Innsbruck", "Innsbruck, Austria, Europe", "Mountain", "Dormitory",
                15, 1, 6, 2, 6, "room5",
                "Phòng tập thể sạch sẽ cho người đi bộ đường dài.",
                "Wifi,Kitchen,Washer", 4.0);

        // --- Camping (id 12..15) ---
        addListing(db, "Lều trong rừng", "Da Lat, Vietnam, Asia", "Camping", "Dormitory",
                12, 1, 4, 1, 4, "room5",
                "Khu cắm trại trong rừng thông, có sẵn lều và túi ngủ.",
                "Outdoor space,BBQ", 4.2);
        addListing(db, "Trại bên hồ", "Lake Bled, Slovenia, Europe", "Camping", "Private room",
                30, 1, 2, 1, 2, "room4",
                "Lều cao cấp bên hồ, có thuyền kayak miễn phí.",
                "Outdoor space,BBQ,Kayak", 4.5);
        addListing(db, "Lều vòm giữa rừng thông", "Da Lat, Vietnam, Asia", "Camping", "Entire place",
                60, 1, 1, 1, 2, "room3",
                "Lều vòm trong suốt giữa rừng thông, ngắm sao ban đêm.",
                "Wifi,Hair dryer,Outdoor space", 4.8);
        addListing(db, "Trại sa mạc", "Wadi Rum, Jordan, Asia", "Camping", "Dormitory",
                25, 1, 4, 1, 6, "room1",
                "Trại sa mạc kiểu Bedouin, có bữa tối quanh lửa trại.",
                "Outdoor space,BBQ", 4.1);

        // 10 chỗ ở mẫu thêm (Việt Nam, Châu Phi), id 16-25
        addExtraListings(db);

        // ---------- 3. ĐÁNH GIÁ MẪU (user 2,3,4 viết cho listing 1,2,4,7,8,14) ----------
        addReview(db, 2, 1, 4, "Chúng tôi rất thích ngôi nhà xinh xắn này! Có đầy đủ mọi tiện nghi cần thiết.", "2025-01-10 09:00");
        addReview(db, 3, 1, 3, "Vị trí thuận tiện nhưng chúng tôi hơi thất vọng về độ sạch sẽ.", "2025-01-12 15:30");
        addReview(db, 4, 1, 5, "Ảnh chụp không thể hiện hết vẻ đẹp của căn nhà, ngoài đời đẹp tuyệt vời.", "2025-01-20 11:20");
        addReview(db, 2, 2, 5, "Căn hộ sạch sẽ, chủ nhà thân thiện.", "2025-02-02 08:10");
        addReview(db, 4, 4, 5, "Căn nhà hoàn hảo cho kỳ nghỉ gia đình! Bọn trẻ rất thích hồ bơi.", "2025-02-15 18:45");
        addReview(db, 3, 7, 5, "Nhà gỗ ấm cúng, lò sưởi thật tuyệt vào những đêm lạnh.", "2025-03-01 20:00");
        addReview(db, 2, 8, 5, "Chalet tuyệt vời, rất gần cáp treo trượt tuyết.", "2025-03-05 10:00");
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
        addNotification(db, 1, "Đặt phòng thành công", "Nhà gỗ trên núi, mã 00000072697001");
        addNotification(db, 1, "Đặt phòng thành công", "Nhà trên cây Balian, mã 00000072697002");

        // ---------- 6. VAI TRÒ CHỦ NHÀ / ADMIN ----------
        seedRoles(db);
    }

    // Dữ liệu mẫu cho vai trò mới (cũng dùng khi nâng cấp từ bản 5):
    //  - admin@gmail.com / admin123 : quản trị viên, tạo sẵn, không tự đăng ký được
    //  - john@gmail.com : chủ nhà của 15 chỗ ở mẫu (đã có đơn xin được duyệt)
    //  - jennifer@gmail.com : có 1 đơn xin làm chủ nhà đang chờ duyệt để Admin thử duyệt
    private void seedRoles(SQLiteDatabase db) {
        Cursor c = db.rawQuery("SELECT 1 FROM User WHERE email='admin@gmail.com'", null);
        boolean hasAdmin = c.moveToFirst();
        c.close();
        if (!hasAdmin) addUser(db, "admin@gmail.com", "Quản trị viên", "admin123");
        db.execSQL("UPDATE User SET role='ADMIN' WHERE email='admin@gmail.com'");

        db.execSQL("UPDATE User SET role='HOST', phone='0901234567' WHERE email='john@gmail.com'");
        db.execSQL("UPDATE Listing SET host_id=(SELECT id FROM User WHERE email='john@gmail.com') WHERE host_id IS NULL OR host_id=0");
        db.execSQL("UPDATE User SET phone='0912345678' WHERE email='jennifer@gmail.com'");

        addHostRequest(db, "john@gmail.com", "John King", "0901234567", "Bali, Indonesia",
                "Cho thuê các chỗ ở ven biển và vùng núi.", Constants.REQ_APPROVED, "");
        addHostRequest(db, "jennifer@gmail.com", "Jennifer Harris", "0912345678", "Đà Lạt, Việt Nam",
                "Có 2 căn nhà gỗ muốn cho khách thuê dài ngày.", Constants.REQ_PENDING, "");
    }

    private void addHostRequest(SQLiteDatabase db, String email, String fullName, String phone,
                                String address, String desc, String status, String reason) {
        Cursor c = db.rawQuery("SELECT id FROM User WHERE email=?", new String[]{email});
        if (c.moveToFirst()) {
            ContentValues v = new ContentValues();
            v.put("user_id", c.getInt(0));
            v.put("full_name", fullName);
            v.put("phone", phone);
            v.put("address", address);
            v.put("description", desc);
            v.put("status", status);
            v.put("reason", reason);
            v.put("created_at", DateUtil.nowText());
            db.insert("HostRequest", null, v);
        }
        c.close();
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
        if (Constants.STATUS_CANCELLED.equals(status)) v.put("refund", total);   // đơn mẫu đã huỷ: hoàn đủ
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

    // 10 chỗ ở mẫu thêm ở bản 9: Việt Nam (5) và Châu Phi (5). Bỏ qua chỗ ở đã có cùng tên.
    private void addExtraListings(SQLiteDatabase db) {
        Object[][] rows = {
            {"Homestay phố cổ Hội An", "Hoi An, Vietnam, Asia", "Beach", "Private room", 28, 1, 1, 1, 2, "room2",
                "Phòng nhỏ trong ngôi nhà cổ, đi bộ 10 phút ra phố đèn lồng và bãi biển An Bàng.",
                "Wifi,Garden,Hair dryer", 4.7},
            {"Villa nhìn vịnh Hạ Long", "Ha Long, Vietnam, Asia", "Beach", "Entire place", 85, 3, 4, 2, 6, "room4",
                "Villa có hồ bơi nhìn thẳng ra vịnh, thích hợp cho gia đình hoặc nhóm bạn.",
                "Wifi,Kitchen,Pool,BBQ", 4.8},
            {"Bungalow Phú Quốc", "Phu Quoc, Vietnam, Asia", "Beach", "Private room", 50, 1, 1, 1, 3, "room1",
                "Bungalow gỗ giữa vườn dừa, cách bãi Sao 5 phút đi xe.",
                "Wifi,Outdoor space,Kayak", 4.5},
            {"Nhà sàn Hà Giang", "Ha Giang, Vietnam, Asia", "Mountain", "Entire place", 22, 2, 3, 1, 6, "room5",
                "Nhà sàn của người Tày bên đường lên cao nguyên đá, có bếp củi và vườn rau.",
                "Wifi,Kitchen,Fireplace,Garden", 4.6},
            {"Lều đồi chè Mộc Châu", "Moc Chau, Vietnam, Asia", "Camping", "Entire place", 14, 1, 2, 1, 4, "room3",
                "Lều dựng sẵn giữa đồi chè, buổi sáng có sương và mây dưới chân.",
                "Outdoor space,BBQ", 4.4},
            {"Lều Sahara Merzouga", "Merzouga, Morocco, Africa", "Camping", "Entire place", 40, 1, 2, 1, 4, "room3",
                "Cưỡi lạc đà vào đêm, ngủ lều giữa đồi cát và ngắm sao sa mạc.",
                "Outdoor space,BBQ", 4.8},
            {"Lều safari Maasai Mara", "Maasai Mara, Kenya, Africa", "Camping", "Entire place", 95, 1, 2, 1, 4, "room3",
                "Lều sang trọng bên thảo nguyên, buổi sáng có đoàn linh dương đi ngang.",
                "Wifi,Outdoor space,BBQ", 4.9},
            {"Biệt thự Cape Town", "Cape Town, South Africa, Africa", "Beach", "Entire place", 110, 3, 4, 3, 6, "room4",
                "Biệt thự nhìn ra Đại Tây Dương, có hồ bơi và sân thượng ngắm hoàng hôn.",
                "Wifi,Kitchen,Pool,Washer", 4.7},
            {"Nhà gỗ Drakensberg", "Drakensberg, South Africa, Africa", "Mountain", "Entire place", 45, 2, 3, 1, 5, "room5",
                "Nhà gỗ dưới chân dãy Drakensberg, có lò sưởi và đường mòn đi bộ ngay cửa.",
                "Wifi,Kitchen,Fireplace", 4.5},
            {"Bungalow Zanzibar", "Zanzibar, Tanzania, Africa", "Beach", "Private room", 60, 1, 1, 1, 2, "room2",
                "Bungalow trên bãi cát trắng, nước biển xanh ngọc và hải sản nướng mỗi tối.",
                "Wifi,Outdoor space,Kayak", 4.6},
        };
        for (Object[] r : rows) {
            Cursor c = db.rawQuery("SELECT 1 FROM Listing WHERE name=?", new String[]{(String) r[0]});
            boolean exists = c.moveToFirst();
            c.close();
            if (exists) continue;
            addListing(db, (String) r[0], (String) r[1], (String) r[2], (String) r[3],
                    (Integer) r[4], (Integer) r[5], (Integer) r[6], (Integer) r[7], (Integer) r[8],
                    (String) r[9], (String) r[10], (String) r[11], (Double) r[12]);
        }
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
                "SELECT id, name, email, salt, password, role, phone, locked FROM User WHERE email=?",
                new String[]{AuthUtil.normalizeEmail(email)});
        User u = null;
        if (c.moveToFirst()) {
            String hashed = PasswordUtil.hash(c.getString(3), password);
            if (hashed.equals(c.getString(4))) {
                u = new User();
                fillUser(u, c);
            }
        }
        c.close();
        return u;
    }

    // Đọc id, name, email (cột 0-2) và role, phone, locked (cột 5-7) vào đối tượng User.
    private void fillUser(User u, Cursor c) {
        u.id = c.getInt(0);
        u.name = c.getString(1);
        u.email = c.getString(2);
        u.role = c.getString(5) == null ? Constants.ROLE_GUEST : c.getString(5);
        u.phone = c.getString(6) == null ? "" : c.getString(6);
        u.locked = c.getInt(7) == 1;
    }

    // Cùng thứ tự cột với câu lệnh trong login() để dùng chung fillUser (cột 3, 4 là số 0 giữ chỗ)
    private static final String USER_COLS = "SELECT id, name, email, 0, 0, role, phone, locked FROM User ";

    // Lấy người dùng theo email (dùng cho đăng nhập Google); không có thì null.
    public User getUserByEmail(String email) {
        Cursor c = getReadableDatabase().rawQuery(
                USER_COLS + "WHERE email=?",
                new String[]{AuthUtil.normalizeEmail(email)});
        User u = null;
        if (c.moveToFirst()) {
            u = new User();
            fillUser(u, c);
        }
        c.close();
        return u;
    }

    // Đặt lại mật khẩu (quên mật khẩu): tạo muối mới rồi băm lại. Trả true nếu có tài khoản.
    public boolean updatePassword(String email, String newPassword) {
        String salt = PasswordUtil.newSalt();
        ContentValues v = new ContentValues();
        v.put("salt", salt);
        v.put("password", PasswordUtil.hash(salt, newPassword));
        return getWritableDatabase().update("User", v, "email=?",
                new String[]{AuthUtil.normalizeEmail(email)}) > 0;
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
                                          String orderBy, String query) {
        StringBuilder where = new StringBuilder("hidden=0");   // chỗ ở bị chủ nhà ẩn thì không hiện
        ArrayList<String> args = new ArrayList<>();

        if (category != null && !category.isEmpty()) {
            where.append(" AND category=?");
            args.add(category);
        }
        if (location != null && !location.isEmpty() && !location.equals("Anywhere")) {
            where.append(" AND location LIKE ?");
            args.add("%" + location + "%");
        }
        // Chữ gõ ở ô tìm kiếm: khớp tên hoặc địa điểm, có và không dấu ("Đà Lạt" khớp "Da Lat")
        if (query != null && !query.trim().isEmpty()) {
            String q1 = "%" + query.trim() + "%";
            String q2 = "%" + ViText.stripAccents(query.trim()) + "%";
            where.append(" AND (name LIKE ? OR location LIKE ? OR name LIKE ? OR location LIKE ?)");
            args.add(q1);
            args.add(q1);
            args.add(q2);
            args.add(q2);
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
            // Chủ nhà đặt lịch bận trong khoảng đó thì cũng coi như không còn trống
            where.append(" AND id NOT IN (SELECT listing_id FROM BlockedDate " +
                    "WHERE date_from < ? AND date_to > ?)");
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
            l.galleryImages = c.getString(c.getColumnIndexOrThrow("gallery_images"));
            l.policyVersion = c.getString(c.getColumnIndexOrThrow("policy_version"));
            l.policyZone = c.getString(c.getColumnIndexOrThrow("policy_zone"));
            l.description = c.getString(c.getColumnIndexOrThrow("description"));
            l.amenities = c.getString(c.getColumnIndexOrThrow("amenities"));
            l.rating = c.getDouble(c.getColumnIndexOrThrow("rating"));
            l.hostId = c.getInt(c.getColumnIndexOrThrow("host_id"));
            l.hidden = c.getInt(c.getColumnIndexOrThrow("hidden")) == 1;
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
                        "WHERE f.user_id=? AND l.hidden=0", new String[]{String.valueOf(userId)});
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
        if (busy) return false;
        return !isBlocked(listingId, checkIn, checkOut);   // chủ nhà đặt lịch bận cũng không đặt được
    }

    // Khoảng ngày này có chồng lên lịch bận của chủ nhà không? (cùng quy tắc chồng ngày)
    private boolean isBlocked(int listingId, String from, String to) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM BlockedDate WHERE listing_id=? AND date_from < ? AND date_to > ?",
                new String[]{String.valueOf(listingId), to, from});
        boolean blocked = c.moveToFirst();
        c.close();
        return blocked;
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

    // Trả về id đơn mới, hoặc -1 nếu không hợp lệ. DB tự kiểm tra lại mọi quy tắc
    // (không chỉ dựa vào giao diện): tài khoản, chỗ ở, ngày, sức chứa, trùng ngày.
    public long confirmDemoBooking(int userId, com.example.travelingapp.util.CheckoutQuote reviewed,
                                   com.example.travelingapp.util.DemoCard method, String requestKey, String refCode) {
        if (reviewed == null || method == null || requestKey == null || requestKey.isEmpty()) return -1;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            User user = getUser(userId);
            if (user == null || user.locked || Constants.ROLE_ADMIN.equals(user.role)) return -1;
            try (Cursor existing = db.rawQuery(
                    "SELECT id FROM Booking WHERE user_id=? AND request_key=?",
                    new String[]{String.valueOf(userId), requestKey})) {
                if (existing.moveToFirst()) {
                    db.setTransactionSuccessful();
                    return existing.getLong(0);
                }
            }
            Listing stay = getListing(reviewed.stayId);
            String checkIn = reviewed.checkIn;
            String checkOut = reviewed.checkOut;
            com.example.travelingapp.util.CheckoutQuote current =
                    com.example.travelingapp.util.CheckoutQuote.from(stay, checkIn, checkOut, reviewed.guests);
            if (!reviewed.equals(current) || stay.hostId == userId || method.expired()
                    || !isAvailable(reviewed.stayId, checkIn, checkOut)
                    || hasOverlappingBooking(userId, checkIn, checkOut)) return -1;
            if (method.declines) return DEMO_PAYMENT_DECLINED;
            long id = insertDemoBooking(db, userId, stay, current, method, requestKey, refCode);
            insertBookingEvent(db, userId, (int) id, "confirmed",
                    context.getString(com.example.travelingapp.R.string.notif_booked_title),
                    context.getString(com.example.travelingapp.R.string.notif_booked_msg, stay.name, checkIn, checkOut, refCode));
            if (stay.hostId > 0) {
                insertBookingEvent(db, stay.hostId, -1, "host-confirmed:" + id,
                        context.getString(com.example.travelingapp.R.string.host_new_booking_title),
                        context.getString(com.example.travelingapp.R.string.host_new_booking_msg, stay.name, checkIn, checkOut, refCode));
            }
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    private long insertDemoBooking(SQLiteDatabase db, int userId, Listing stay,
                                   com.example.travelingapp.util.CheckoutQuote quote,
                                   com.example.travelingapp.util.DemoCard method, String requestKey, String refCode) {
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("listing_id", stay.id);
        v.put("check_in", quote.checkIn);
        v.put("check_out", quote.checkOut);
        v.put("guests", quote.guests);
        v.put("total", quote.total);
        v.put("status", Constants.STATUS_PAID);
        v.put("ref_code", refCode);
        v.put("stay_name", stay.name);
        v.put("request_key", requestKey);
        v.put("nightly_rate", quote.nightlyRate);
        v.put("service_fee", quote.fee);
        v.put("payment_method", method.label());
        v.put("policy_version", quote.policyVersion);
        v.put("policy_zone", quote.policyZone);
        v.put("device_policy_zone", quote.devicePolicyZone ? 1 : 0);
        v.put("created_at", DateUtil.nowText());
        return db.insertOrThrow("Booking", null, v);
    }

    // status = null -> lấy tất cả
    public ArrayList<Booking> getBookings(int userId, String status) {
        return readBookings(userId, status, -1, 0, 0);
    }

    public ArrayList<Booking> getBookingsPage(int userId, String status, int offset, int size) {
        if (offset < 0 || size < 1 || size > 100) throw new IllegalArgumentException("Invalid booking page");
        return readBookings(userId, status, -1, offset, size);
    }

    public Booking getOwnedBooking(int userId, int bookingId) {
        if (bookingId <= 0) return null;
        ArrayList<Booking> rows = readBookings(userId, null, bookingId, 0, 1);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private ArrayList<Booking> readBookings(int userId, String status, int bookingId, int offset, int size) {
        User user = getUser(userId);
        if (user == null || user.locked) return new ArrayList<>();
        completePastBookings(userId);
        String sql = "SELECT b.id, b.listing_id, COALESCE(b.stay_name, l.name), b.check_in, b.check_out, " +
                "b.guests, b.total, b.status, b.ref_code, l.image, b.created_at, b.policy_version, b.refund, "
                + "b.nightly_rate, b.service_fee, b.payment_method, b.policy_zone, b.device_policy_zone " +
                "FROM Booking b JOIN Listing l ON l.id = b.listing_id WHERE b.user_id=?";
        ArrayList<String> args = new ArrayList<>();
        args.add(String.valueOf(userId));
        if (Constants.STATUS_PAID.equals(status)) {
            sql += " AND b.status IN (?, ?, ?)";
            args.add(Constants.STATUS_PAID);
            args.add(Constants.STATUS_PAYMENT_PENDING);
            args.add(Constants.STATUS_PAYMENT_FAILED);
        } else if (status != null) {
            sql += " AND b.status=?";
            args.add(status);
        }
        if (bookingId > 0) {
            sql += " AND b.id=?";
            args.add(String.valueOf(bookingId));
        }
        sql += Constants.STATUS_PAID.equals(status) ? " ORDER BY b.check_in ASC, b.id ASC"
                : " ORDER BY b.check_in DESC, b.id DESC";

        if (size > 0) {
            sql += " LIMIT ? OFFSET ?";
            args.add(String.valueOf(size));
            args.add(String.valueOf(offset));
        }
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
            b.image = c.getString(9);
            b.createdAt = c.getString(10);
            b.policyVersion = c.getString(11);
            b.refund = c.getDouble(12);
            b.nightlyRate = c.isNull(13) ? null : c.getInt(13);
            b.serviceFee = c.isNull(14) ? null : c.getDouble(14);
            b.paymentMethod = c.getString(15);
            b.policyZone = c.getString(16);
            b.devicePolicyZone = c.getInt(17) != 0;
            list.add(b);
        }
        c.close();
        return list;
    }

    // Huỷ đơn của chính khách này. Chỉ huỷ được đơn PAID chưa tới ngày nhận phòng.
    // Trả về số tiền hoàn (theo chính sách) hoặc -1 nếu không huỷ được (sai chủ đơn, đã huỷ, đã qua ngày...).
    public double cancelBooking(int userId, com.example.travelingapp.util.CancellationPolicy.Quote displayed, String reason) {
        int bookingId = displayed.bookingId;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Booking booking = getOwnedBooking(userId, bookingId);
            if (booking == null) return -1;
            long now = android.os.SystemClock.elapsedRealtime();
            com.example.travelingapp.util.CancellationPolicy.Quote current =
                    com.example.travelingapp.util.CancellationPolicy.quote(booking, now);
            if (!displayed.matches(current, now)) return -1;
            double refund = displayed.refund;
            ContentValues values = new ContentValues();
            values.put("cancel_reason", reason);
            values.put("status", Constants.STATUS_CANCELLED);
            values.put("refund", refund);
            int changed = db.update("Booking", values, "id=? AND user_id=? AND status='PAID'",
                    new String[]{String.valueOf(bookingId), String.valueOf(userId)});
            if (changed != 1) return -1;
            insertBookingEvent(db, userId, bookingId, "cancelled",
                    context.getString(com.example.travelingapp.R.string.notif_cancel_title),
                    context.getString(com.example.travelingapp.R.string.notif_cancel_msg, booking.refCode, PricingUtil.money(refund)));
            Listing stay = getListing(booking.listingId);
            if (stay != null && stay.hostId > 0) {
                insertBookingEvent(db, stay.hostId, -1, "host-cancelled:" + bookingId,
                        context.getString(com.example.travelingapp.R.string.host_cancel_title),
                        context.getString(com.example.travelingapp.R.string.host_cancel_msg, booking.listingName, booking.refCode));
            }
            db.setTransactionSuccessful();
            return refund;
        } finally {
            db.endTransaction();
        }
    }

    private void insertBookingEvent(SQLiteDatabase db, int userId, int bookingId, String event,
                                    String title, String message) {
        ContentValues values = new ContentValues();
        values.put("user_id", userId);
        values.put("event_key", bookingId > 0 ? event + ":" + bookingId : event);
        if (bookingId > 0) values.put("booking_id", bookingId);
        values.put("title", title);
        values.put("content", message);
        values.put("created_at", DateUtil.nowText());
        db.insertOrThrow("Notification", null, values);
    }

    // Khách có đơn đã hoàn tất ở chỗ này không? (điều kiện để được viết đánh giá)
    public boolean hasCompletedBooking(int userId, int listingId) {
        completePastBookings(userId);
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM Booking WHERE user_id=? AND listing_id=? AND status='COMPLETED'",
                new String[]{String.valueOf(userId), String.valueOf(listingId)});
        boolean ok = c.moveToFirst();
        c.close();
        return ok;
    }

    // ===================== ĐÁNH GIÁ =====================
    // Trả về true nếu lưu được. DB tự kiểm tra: phải có đơn COMPLETED, chưa đánh giá, 1-5 sao, có nội dung.
    public boolean insertReview(int userId, int listingId, int rating, String content) {
        if (rating < 1 || rating > 5 || content == null || content.trim().isEmpty()) return false;
        if (!hasCompletedBooking(userId, listingId) || hasReviewed(userId, listingId)) return false;
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("listing_id", listingId);
        v.put("rating", rating);
        v.put("content", content.trim());
        v.put("created_at", DateUtil.nowText());
        SQLiteDatabase w = getWritableDatabase();
        if (w.insert("Review", null, v) == -1) return false;
        recalcRating(w, listingId);
        return true;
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
    // Áp dụng cho MỌI đơn (không chỉ của userId) để khách, chủ nhà và nút đánh giá luôn thấy cùng trạng thái.
    // So sánh chuỗi "yyyy-MM-dd" được vì cùng định dạng.
    public void completePastBookings(int userId) {
        ContentValues v = new ContentValues();
        v.put("status", Constants.STATUS_COMPLETED);
        getWritableDatabase().update("Booking", v,
                "status='PAID' AND check_out < ?", new String[]{DateUtil.addDays(0)});
    }

    public static final String DEMO_MOBILE = com.example.travelingapp.util.DemoPhoneNumber.SAMPLE;

    public int openVerifiedDemoProfile(String mobile) {
        if (!DEMO_MOBILE.equals(mobile)) return -1;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("demo_mobile", mobile);
        v.put("name", "");
        db.insertWithOnConflict("User", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        try (Cursor c = db.rawQuery("SELECT id FROM User WHERE demo_mobile=? AND locked=0",
                new String[]{mobile})) {
            return c.moveToFirst() ? c.getInt(0) : -1;
        }
    }

    public static final class ProfileDetails {
        public String mobile;
        public String email;
        public String avatar;
    }

    public ProfileDetails getProfileDetails(int userId) {
        ProfileDetails result = new ProfileDetails();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT demo_mobile, contact_email, avatar_file FROM User WHERE id=? AND locked=0",
                new String[]{String.valueOf(userId)})) {
            if (c.moveToFirst()) {
                result.mobile = c.getString(0);
                result.email = c.getString(1);
                result.avatar = c.getString(2);
            }
        }
        return result;
    }

    public boolean saveProfileChanges(int userId, String name, String email, boolean changeAvatar,
                                      String previousAvatar, String avatarFile) {
        ContentValues values = new ContentValues();
        if (name != null) {
            name = com.example.travelingapp.util.ProfileFields.normalize(name);
            if (!com.example.travelingapp.util.ProfileFields.validName(name)) return false;
            values.put("name", name);
        }
        if (email != null) {
            email = email.trim();
            if (!email.isEmpty() && !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) return false;
            values.put("contact_email", email);
        }
        String selection = "id=? AND locked=0";
        ArrayList<String> args = new ArrayList<>();
        args.add(String.valueOf(userId));
        if (changeAvatar) {
            values.put("avatar_file", avatarFile);
            if (previousAvatar == null) selection += " AND avatar_file IS NULL";
            else {
                selection += " AND avatar_file=?";
                args.add(previousAvatar);
            }
        }
        return values.size() > 0
                && getWritableDatabase().update("User", values, selection, args.toArray(new String[0])) == 1;
    }

    public static final class FeedItem {
        public int id;
        public int bookingId;
        public String title;
        public String body;
        public String time;
        public boolean unread;
        public String eventKey;
    }

    public ArrayList<FeedItem> getFeed(int userId) {
        ArrayList<FeedItem> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, booking_id, title, content, created_at, read_at, event_key FROM Notification "
                        + "WHERE user_id=? AND EXISTS (SELECT 1 FROM User WHERE id=user_id AND locked=0) "
                        + "ORDER BY created_at DESC, id DESC",
                new String[]{String.valueOf(userId)})) {
            while (c.moveToNext()) {
                FeedItem item = new FeedItem();
                item.id = c.getInt(0);
                item.bookingId = c.getInt(1);
                item.title = c.getString(2);
                item.body = c.getString(3);
                item.time = c.getString(4);
                item.unread = c.isNull(5);
                item.eventKey = c.getString(6);
                result.add(item);
            }
        }
        return result;
    }

    public int unreadFeedCount(int userId) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM Notification WHERE user_id=? AND read_at IS NULL "
                        + "AND EXISTS (SELECT 1 FROM User WHERE id=user_id AND locked=0)",
                new String[]{String.valueOf(userId)})) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    public void markBookingAlertRead(int userId, int bookingId, String event) {
        if (!"confirmed".equals(event) && !"cancelled".equals(event)) return;
        ContentValues values = new ContentValues();
        values.put("read_at", DateUtil.nowText());
        getWritableDatabase().update("Notification", values,
                "user_id=? AND booking_id=? AND event_key=? AND read_at IS NULL "
                        + "AND EXISTS (SELECT 1 FROM User WHERE id=user_id AND locked=0)",
                new String[]{String.valueOf(userId), String.valueOf(bookingId), event + ":" + bookingId});
    }

    public void markFeedRead(int userId, int itemId) {
        ContentValues v = new ContentValues();
        v.put("read_at", DateUtil.nowText());
        String where = "user_id=? AND read_at IS NULL "
                + "AND EXISTS (SELECT 1 FROM User WHERE id=user_id AND locked=0)";
        String[] args = itemId > 0
                ? new String[]{String.valueOf(userId), String.valueOf(itemId)}
                : new String[]{String.valueOf(userId)};
        getWritableDatabase().update("Notification", v, where + (itemId > 0 ? " AND id=?" : ""), args);
    }

    public static final class DemoMessage {
        public final long rowId;
        public final String text;
        public final String time;

        DemoMessage(long rowId, String text, String time) {
            this.rowId = rowId;
            this.text = text;
            this.time = time;
        }
    }

    public static final class DemoConversation {
        public final int bookingId;
        public final String subject;
        public final String preview;
        public final String time;

        DemoConversation(int bookingId, String subject, String preview, String time) {
            this.bookingId = bookingId;
            this.subject = subject;
            this.preview = preview;
            this.time = time;
        }
    }

    public ArrayList<DemoConversation> getDemoConversations(int userId) {
        ArrayList<DemoConversation> result = new ArrayList<>();
        if (!hasDemoThread(userId, 0)) return result;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT m.thread_id, COALESCE(b.stay_name, l.name), substr(m.body,1,90), m.created_at "
                        + "FROM DemoMessage m LEFT JOIN Booking b ON b.id=m.thread_id AND b.user_id=m.user_id "
                        + "LEFT JOIN Listing l ON l.id=b.listing_id WHERE m.user_id=? "
                        + "AND (m.thread_id=0 OR b.id IS NOT NULL) AND m.rowid IN "
                        + "(SELECT MAX(rowid) FROM DemoMessage WHERE user_id=? GROUP BY thread_id) "
                        + "ORDER BY m.rowid DESC",
                new String[]{String.valueOf(userId), String.valueOf(userId)})) {
            boolean general = false;
            while (c.moveToNext()) {
                int threadId = c.getInt(0);
                String subject = threadId == 0 ? "General support" : c.getString(1) + " · #"
                        + Booking.displayId(threadId);
                result.add(new DemoConversation(threadId, subject, c.getString(2), c.getString(3)));
                if (threadId == 0) general = true;
            }
            if (!general) result.add(new DemoConversation(0, "General support", "Ask a question about your trip", ""));
        }
        return result;
    }

    public ArrayList<DemoMessage> getDemoMessages(int userId, int bookingId, long beforeRowId, int size) {
        ArrayList<DemoMessage> result = new ArrayList<>();
        if (size < 1 || size > 100 || !hasDemoThread(userId, bookingId)) return result;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT rowid, body, created_at FROM DemoMessage WHERE user_id=? AND thread_id=? "
                        + "AND rowid < ? ORDER BY rowid DESC LIMIT ?",
                new String[]{String.valueOf(userId), String.valueOf(bookingId), String.valueOf(beforeRowId), String.valueOf(size)})) {
            while (c.moveToNext()) result.add(new DemoMessage(c.getLong(0), c.getString(1), c.getString(2)));
        }
        return result;
    }

    public boolean hasDemoThread(int userId, int bookingId) {
        User me = getUser(userId);
        return me != null && !me.locked && (bookingId == 0 || getOwnedBooking(userId, bookingId) != null);
    }

    public boolean saveDemoMessage(int userId, int bookingId, String messageId, String text) {
        if (!hasDemoThread(userId, bookingId) || text.isEmpty() || text.length() > 2000) return false;
        ContentValues v = new ContentValues();
        v.put("user_id", userId);
        v.put("thread_id", bookingId);
        v.put("message_id", messageId);
        v.put("body", text);
        v.put("created_at", DateUtil.nowText());
        SQLiteDatabase db = getWritableDatabase();
        if (db.insertWithOnConflict("DemoMessage", null, v, SQLiteDatabase.CONFLICT_IGNORE) >= 0) return true;
        try (Cursor c = db.rawQuery("SELECT 1 FROM DemoMessage WHERE user_id=? AND thread_id=? AND message_id=?",
                new String[]{String.valueOf(userId), String.valueOf(bookingId), messageId})) {
            return c.moveToFirst();
        }
    }

    // ===================== HỒ SƠ =====================
    public User getUser(int userId) {
        Cursor c = getReadableDatabase().rawQuery(
                USER_COLS + "WHERE id=?",
                new String[]{String.valueOf(userId)});
        User u = null;
        if (c.moveToFirst()) {
            u = new User();
            fillUser(u, c);
        }
        c.close();
        return u;
    }

    // ===================== THÔNG BÁO (Inbox) =====================
    public void insertNotification(int userId, String title, String content) {
        insertNotification(userId, title, content, -1);
    }

    public void insertNotification(int userId, String title, String content, int bookingId) {
        ContentValues v = new ContentValues();
        if (bookingId > 0) v.put("booking_id", bookingId);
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

    // ===================== ĐƠN XIN LÀM CHỦ NHÀ =====================
    private static final String REQ_COLS =
            "SELECT r.id, r.user_id, u.email, r.full_name, r.phone, r.address, r.description, " +
            "r.status, r.reason, r.created_at FROM HostRequest r JOIN User u ON u.id = r.user_id ";

    private ArrayList<HostRequest> readRequests(Cursor c) {
        ArrayList<HostRequest> list = new ArrayList<>();
        while (c.moveToNext()) {
            HostRequest r = new HostRequest();
            r.id = c.getInt(0);
            r.userId = c.getInt(1);
            r.userEmail = c.getString(2);
            r.fullName = c.getString(3);
            r.phone = c.getString(4);
            r.address = c.getString(5);
            r.description = c.getString(6);
            r.status = c.getString(7);
            r.reason = c.getString(8) == null ? "" : c.getString(8);
            r.createdAt = c.getString(9);
            list.add(r);
        }
        c.close();
        return list;
    }

    // Đơn mới nhất của người dùng (null nếu chưa nộp lần nào)
    public HostRequest getLatestRequest(int userId) {
        Cursor c = getReadableDatabase().rawQuery(REQ_COLS + "WHERE r.user_id=? ORDER BY r.id DESC LIMIT 1",
                new String[]{String.valueOf(userId)});
        ArrayList<HostRequest> list = readRequests(c);
        return list.isEmpty() ? null : list.get(0);
    }

    public boolean hasPendingRequest(int userId) {
        HostRequest r = getLatestRequest(userId);
        return r != null && Constants.REQ_PENDING.equals(r.status);
    }

    // Nộp đơn: chỉ Khách chưa có đơn chờ mới nộp được (kiểm tra cả ở đây, không chỉ ở giao diện).
    // Trả true nếu ghi được. Số điện thoại cũng được lưu vào hồ sơ.
    public boolean submitHostRequest(int userId, String fullName, String phone,
                                     String address, String description) {
        User u = getUser(userId);
        if (u == null || !HostUtil.canApply(u.role, hasPendingRequest(userId))) return false;
        SQLiteDatabase w = getWritableDatabase();
        w.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("user_id", userId);
            v.put("full_name", fullName.trim());
            v.put("phone", phone.trim());
            v.put("address", address.trim());
            v.put("description", description.trim());
            v.put("status", Constants.REQ_PENDING);
            v.put("created_at", DateUtil.nowText());
            w.insert("HostRequest", null, v);

            ContentValues pv = new ContentValues();
            pv.put("phone", phone.trim());
            w.update("User", pv, "id=?", new String[]{String.valueOf(userId)});
            w.setTransactionSuccessful();
            return true;
        } finally {
            w.endTransaction();
        }
    }

    // Admin: các đơn đang chờ duyệt, cũ nhất lên trước
    public ArrayList<HostRequest> getPendingRequests() {
        Cursor c = getReadableDatabase().rawQuery(
                REQ_COLS + "WHERE r.status=? ORDER BY r.id", new String[]{Constants.REQ_PENDING});
        return readRequests(c);
    }

    // Duyệt: đơn -> APPROVED, người nộp -> HOST, gửi thông báo. Chỉ chạy khi đơn còn PENDING.
    public boolean approveRequest(int requestId, int adminId) {
        SQLiteDatabase w = getWritableDatabase();
        w.beginTransaction();
        try {
            Cursor c = w.rawQuery(REQ_COLS + "WHERE r.id=?", new String[]{String.valueOf(requestId)});
            ArrayList<HostRequest> list = readRequests(c);
            if (list.isEmpty() || !Constants.REQ_PENDING.equals(list.get(0).status)) return false;
            HostRequest r = list.get(0);

            ContentValues v = new ContentValues();
            v.put("status", Constants.REQ_APPROVED);
            v.put("reviewed_at", DateUtil.nowText());
            v.put("reviewed_by", adminId);
            w.update("HostRequest", v, "id=?", new String[]{String.valueOf(requestId)});

            // Chỉ nâng quyền khi người nộp vẫn là GUEST (không đụng tới Admin)
            ContentValues uv = new ContentValues();
            uv.put("role", Constants.ROLE_HOST);
            w.update("User", uv, "id=? AND role=?",
                    new String[]{String.valueOf(r.userId), Constants.ROLE_GUEST});

            insertNotification(r.userId, "Đơn làm chủ nhà đã được duyệt",
                    "Chúc mừng! Bạn đã là chủ nhà. Vào tab Hồ sơ, bấm \"Quản lý chỗ ở của tôi\" để đăng chỗ ở đầu tiên.");
            w.setTransactionSuccessful();
            return true;
        } finally {
            w.endTransaction();
        }
    }

    // Từ chối: bắt buộc có lý do; người nộp xem được lý do và nộp lại.
    public boolean rejectRequest(int requestId, int adminId, String reason) {
        if (!HostUtil.isValidReason(reason)) return false;
        SQLiteDatabase w = getWritableDatabase();
        w.beginTransaction();
        try {
            Cursor c = w.rawQuery(REQ_COLS + "WHERE r.id=?", new String[]{String.valueOf(requestId)});
            ArrayList<HostRequest> list = readRequests(c);
            if (list.isEmpty() || !Constants.REQ_PENDING.equals(list.get(0).status)) return false;

            ContentValues v = new ContentValues();
            v.put("status", Constants.REQ_REJECTED);
            v.put("reason", reason.trim());
            v.put("reviewed_at", DateUtil.nowText());
            v.put("reviewed_by", adminId);
            w.update("HostRequest", v, "id=?", new String[]{String.valueOf(requestId)});

            insertNotification(list.get(0).userId, "Đơn làm chủ nhà bị từ chối",
                    "Lý do: " + reason.trim());
            w.setTransactionSuccessful();
            return true;
        } finally {
            w.endTransaction();
        }
    }

    // ===================== QUẢN LÝ TÀI KHOẢN (Admin) =====================
    // Mọi tài khoản trừ Admin
    public ArrayList<User> getManageableUsers() {
        Cursor c = getReadableDatabase().rawQuery(
                USER_COLS + "WHERE role<>'ADMIN' ORDER BY id", null);
        ArrayList<User> list = new ArrayList<>();
        while (c.moveToNext()) {
            User u = new User();
            fillUser(u, c);
            list.add(u);
        }
        c.close();
        return list;
    }

    // Khoá / mở khoá. Không bao giờ khoá được Admin.
    public boolean setLocked(int userId, boolean locked) {
        ContentValues v = new ContentValues();
        v.put("locked", locked ? 1 : 0);
        return getWritableDatabase().update("User", v, "id=? AND role<>'ADMIN'",
                new String[]{String.valueOf(userId)}) > 0;
    }

    // ===================== CHỦ NHÀ: CHỖ Ở =====================
    // Chỗ ở của chủ nhà, kể cả chỗ đang ẩn
    public ArrayList<Listing> getListingsByHost(int hostId) {
        Cursor c = getReadableDatabase().query("Listing", null, "host_id=?",
                new String[]{String.valueOf(hostId)}, null, null, "id DESC");
        return readListings(c);
    }

    private ContentValues listingValues(String name, String location, String category, String type,
                                        int price, int bedrooms, int beds, int baths, int guestsMax,
                                        String desc, String amenities) {
        ContentValues v = new ContentValues();
        v.put("name", name.trim());
        v.put("location", location.trim());
        v.put("category", category);
        v.put("type", type);
        v.put("price", price);
        v.put("bedrooms", bedrooms);
        v.put("beds", beds);
        v.put("baths", baths);
        v.put("guests_max", guestsMax);
        v.put("description", desc.trim());
        v.put("amenities", amenities);
        return v;
    }

    // Đăng chỗ ở mới (chỉ HOST). Trả id mới, hoặc -1 nếu người gọi không phải chủ nhà.
    public long insertListing(int hostId, String name, String location, String category, String type,
                              int price, int bedrooms, int beds, int baths, int guestsMax,
                              String image, String desc, String amenities) {
        User u = getUser(hostId);
        if (u == null || !Constants.ROLE_HOST.equals(u.role)) return -1;
        ContentValues v = listingValues(name, location, category, type, price, bedrooms, beds,
                baths, guestsMax, desc, amenities);
        v.put("image", image);
        v.put("rating", 0.0);
        v.put("host_id", hostId);
        return getWritableDatabase().insert("Listing", null, v);
    }

    // Sửa chỗ ở: chỉ sửa được chỗ ở của chính mình (điều kiện host_id trong câu lệnh)
    public boolean updateListing(int hostId, int listingId, String name, String location,
                                 String category, String type, int price, int bedrooms, int beds,
                                 int baths, int guestsMax, String desc, String amenities) {
        ContentValues v = listingValues(name, location, category, type, price, bedrooms, beds,
                baths, guestsMax, desc, amenities);
        return getWritableDatabase().update("Listing", v, "id=? AND host_id=?",
                new String[]{String.valueOf(listingId), String.valueOf(hostId)}) > 0;
    }

    public boolean setListingHidden(int hostId, int listingId, boolean hidden) {
        ContentValues v = new ContentValues();
        v.put("hidden", hidden ? 1 : 0);
        return getWritableDatabase().update("Listing", v, "id=? AND host_id=?",
                new String[]{String.valueOf(listingId), String.valueOf(hostId)}) > 0;
    }

    // ===================== CHỦ NHÀ: LỊCH BẬN =====================
    // Mỗi phần tử: {id, từ ngày, đến ngày}
    public ArrayList<String[]> getBlockedDates(int listingId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, date_from, date_to FROM BlockedDate WHERE listing_id=? ORDER BY date_from",
                new String[]{String.valueOf(listingId)});
        ArrayList<String[]> list = new ArrayList<>();
        while (c.moveToNext()) {
            list.add(new String[]{String.valueOf(c.getInt(0)), c.getString(1), c.getString(2)});
        }
        c.close();
        return list;
    }

    // Chặn khoảng ngày [from, to). Không chặn được nếu đã có khách đặt trong khoảng đó.
    public boolean addBlockedDate(int hostId, int listingId, String from, String to) {
        if (!HostUtil.isValidRange(from, to)) return false;
        Listing l = getListing(listingId);
        if (l == null || l.hostId != hostId) return false;
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM Booking WHERE listing_id=? AND status<>'CANCELLED' " +
                        "AND check_in < ? AND check_out > ?",
                new String[]{String.valueOf(listingId), to, from});
        boolean hasBooking = c.moveToFirst();
        c.close();
        if (hasBooking) return false;
        ContentValues v = new ContentValues();
        v.put("listing_id", listingId);
        v.put("date_from", from);
        v.put("date_to", to);
        return getWritableDatabase().insert("BlockedDate", null, v) != -1;
    }

    // Chỉ xoá được lịch bận thuộc chỗ ở của chính chủ nhà này
    public boolean removeBlockedDate(int hostId, int blockedId) {
        return getWritableDatabase().delete("BlockedDate",
                "id=? AND listing_id IN (SELECT id FROM Listing WHERE host_id=?)",
                new String[]{String.valueOf(blockedId), String.valueOf(hostId)}) > 0;
    }

    // ===================== CHỦ NHÀ: ĐƠN, DOANH THU, ĐÁNH GIÁ =====================
    // Đơn đặt vào các chỗ ở của chủ nhà này
    public ArrayList<Booking> getBookingsForHost(int hostId) {
        completePastBookings(hostId);
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT b.id, b.listing_id, l.name, b.check_in, b.check_out, b.guests, b.total, " +
                        "b.status, b.ref_code, u.name FROM Booking b " +
                        "JOIN Listing l ON l.id = b.listing_id JOIN User u ON u.id = b.user_id " +
                        "WHERE l.host_id=? ORDER BY b.check_in DESC",
                new String[]{String.valueOf(hostId)});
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
            b.guestName = c.getString(9);
            list.add(b);
        }
        c.close();
        return list;
    }

    // Doanh thu theo tháng nhận phòng: đơn PAID, COMPLETED, cộng phần không hoàn của đơn đã huỷ.
    // Mỗi phần tử: {tháng "yyyy-MM", tổng tiền, số đơn}
    public ArrayList<String[]> getRevenueByMonth(int hostId) {
        completePastBookings(hostId);
        // Đơn huỷ: chủ nhà giữ phần không hoàn (tổng - hoàn). Đơn huỷ hoàn đủ thì = 0, không tính.
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT substr(b.check_in, 1, 7), " +
                        "SUM(CASE WHEN b.status='CANCELLED' THEN b.total - b.refund ELSE b.total END), COUNT(*) " +
                        "FROM Booking b JOIN Listing l ON l.id = b.listing_id " +
                        "WHERE l.host_id=? AND (b.status IN ('PAID','COMPLETED') " +
                        "OR (b.status='CANCELLED' AND b.total - b.refund > 0)) " +
                        "GROUP BY substr(b.check_in, 1, 7) ORDER BY 1 DESC",
                new String[]{String.valueOf(hostId)});
        ArrayList<String[]> list = new ArrayList<>();
        while (c.moveToNext()) {
            list.add(new String[]{c.getString(0), String.valueOf(c.getDouble(1)),
                    String.valueOf(c.getInt(2))});
        }
        c.close();
        return list;
    }

    // Đánh giá của khách về các chỗ ở của chủ nhà này
    public ArrayList<Review> getReviewsForHost(int hostId) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT u.name, r.rating, r.content, r.created_at, l.name FROM Review r " +
                        "JOIN User u ON u.id = r.user_id JOIN Listing l ON l.id = r.listing_id " +
                        "WHERE l.host_id=? ORDER BY r.id DESC",
                new String[]{String.valueOf(hostId)});
        ArrayList<Review> list = new ArrayList<>();
        while (c.moveToNext()) {
            Review r = new Review();
            r.userName = c.getString(0);
            r.rating = c.getInt(1);
            r.content = c.getString(2);
            r.createdAt = c.getString(3);
            r.listingName = c.getString(4);
            list.add(r);
        }
        c.close();
        return list;
    }
}
