package com.example.travelingapp.util;

// Gom các hằng số dùng chung: tên extra của Intent, mã request, trạng thái đơn.
public class Constants {
    // Key để truyền dữ liệu qua Intent (putExtra / getExtra)
    public static final String EXTRA_LISTING_ID = "listing_id";
    public static final String EXTRA_CHECK_IN   = "check_in";
    public static final String EXTRA_CHECK_OUT  = "check_out";
    public static final String EXTRA_GUESTS     = "guests";
    public static final String EXTRA_LOCATION   = "location";
    public static final String EXTRA_MAX_PRICE  = "max_price";
    public static final String EXTRA_TYPE       = "type";
    public static final String EXTRA_AMENITIES  = "amenities";   // "Wifi,Pool,Gym"
    public static final String EXTRA_REF        = "ref_code";
    public static final String EXTRA_AMOUNT     = "amount";
    public static final String EXTRA_OPEN_TAB   = "open_tab";

    // Mã request cho startActivityForResult (xem ActivityForResult.pdf)
    public static final int REQ_SEARCH = 100;
    public static final int REQ_FILTER = 101;

    // Trạng thái đơn đặt phòng
    public static final String STATUS_PAID      = "PAID";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    // Phí phụ cố định (theo thiết kế: Kayak fee + Street parking fee)
    public static final int EXTRA_FEES = 10;

    // Thời gian giữ chỗ khi đang thanh toán: 10 phút
    public static final long HOLD_MILLIS = 10 * 60 * 1000L;
}
