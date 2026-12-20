package com.example.travelingapp.model;

// Một chỗ ở. Dùng public field cho đơn giản, dễ đọc.
public class Listing {
    public int id;
    public String name;
    public String location;
    public String locality;
    public String category;   // Beach / Mountain / Camping / City / Rural
    public String type;       // Entire place / Private room / Dormitory
    public int price;         // giá mỗi đêm (USD)
    public int bedrooms;
    public int beds;
    public int baths;
    public int guestsMax;     // tổng = người lớn + trẻ em
    public int maxAdults;
    public int maxChildren;
    public boolean sharedGuestCapacity;
    public String galleryImages;
    public String address;
    public String coordinates;   // "vĩ độ,kinh độ", có thể trống
    public String policyVersion;
    public String policyZone;
    public String image;      // tên file trong drawable, ví dụ "room1"
    public String description;
    public String amenities;  // các tiện nghi cách nhau bởi dấu phẩy: "Wifi,Kitchen,Pool"
    public double rating;
    public int hostId;        // id chủ nhà (0 = chưa có chủ)
    public String hostName = "";  // chỉ có ở trang chi tiết
    public boolean bookable = true;  // server báo còn nhận đặt (chưa ẩn, chủ nhà không bị khoá)
    public boolean hidden;    // chủ nhà đã ẩn: không hiện khi tìm kiếm
}
