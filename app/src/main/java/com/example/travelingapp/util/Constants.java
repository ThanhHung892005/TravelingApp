package com.example.travelingapp.util;

// Gom các hằng số dùng chung: tên extra của Intent, mã request, trạng thái đơn.
public class Constants {
    // Key để truyền dữ liệu qua Intent (putExtra / getExtra)
    public static final String EXTRA_LISTING_ID = "listing_id";
    public static final String EXTRA_CHECK_IN   = "check_in";
    public static final String EXTRA_CHECK_OUT  = "check_out";
    public static final String EXTRA_GUESTS     = "guests";
    public static final String EXTRA_CHILDREN   = "children";   // số trẻ em trong EXTRA_GUESTS
    public static final String EXTRA_LOCATION   = "location";
    public static final String EXTRA_QUERY      = "query";      // chữ người dùng gõ ở ô tìm kiếm
    public static final String EXTRA_FULL_SEARCH = "full_search";   // mở màn tìm đầy đủ từ trang chủ
    public static final String EXTRA_MAX_PRICE  = "max_price";
    public static final String EXTRA_TYPE       = "type";
    public static final String EXTRA_CATEGORY  = "category";    // Beach, City...; "" = mọi loại
    public static final String EXTRA_AMENITIES  = "amenities";   // "Wifi,Pool,Gym"
    public static final String EXTRA_REF        = "ref_code";
    public static final String EXTRA_AMOUNT     = "amount";
    public static final String EXTRA_OPEN_TAB   = "open_tab";

    // Mã request cho startActivityForResult (xem ActivityForResult.pdf)
    public static final int REQ_SEARCH = 100;
    public static final int REQ_FILTER = 101;

    // Trạng thái đơn đặt phòng
    public static final String STATUS_PAYMENT_PENDING = "PAYMENT_PENDING";
    public static final String STATUS_PAYMENT_FAILED = "PAYMENT_FAILED";
    public static final String STATUS_PAID      = "PAID";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    // Vai trò người dùng
    public static final String ROLE_GUEST = "GUEST";
    public static final String ROLE_HOST  = "HOST";
    public static final String ROLE_ADMIN = "ADMIN";

    // Trạng thái đơn xin làm chủ nhà
    public static final String REQ_PENDING  = "PENDING";
    public static final String REQ_APPROVED = "APPROVED";
    public static final String REQ_REJECTED = "REJECTED";

    // Extra Intent cho các màn của chủ nhà
    public static final String EXTRA_REPORT_MODE = "report_mode";   // bookings / revenue / reviews
    public static final String REPORT_BOOKINGS = "bookings";
    public static final String REPORT_REVENUE  = "revenue";
    public static final String REPORT_REVIEWS  = "reviews";

    // Giới hạn đặt phòng và lịch bận
    public static final int MAX_NIGHTS       = 30;    // một đơn tối đa 30 đêm
    public static final int MAX_DAYS_AHEAD   = 365;   // chỉ nhận ngày trong vòng 1 năm tới
    public static final int MAX_BLOCK_DAYS   = 90;    // một lần chặn lịch tối đa 90 ngày

    // Phí dịch vụ
    public static final int FEE_PERCENT = 10;   // phí dịch vụ: % tiền phòng (giống server)
}
