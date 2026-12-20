package com.example.travelingapp.util;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Đổi các giá trị lưu trong DB (tiếng Anh, dùng để lọc) sang chữ tiếng Việt để HIỂN THỊ.
// Dữ liệu trong SQLite giữ nguyên nên các câu lọc không bị ảnh hưởng.
public class ViText {

    public static String rating(double rating) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.ROOT);
        format.setMinimumFractionDigits(1);
        format.setMaximumFractionDigits(1);
        return format.format(rating);
    }

    public static String type(String type) {
        if ("Entire place".equals(type)) return "Nguyên căn";
        if ("Private room".equals(type)) return "Phòng riêng";
        if ("Dormitory".equals(type)) return "Phòng tập thể";
        return type;
    }

    public static String region(String region) {
        if ("Anywhere".equals(region)) return "Toàn quốc";
        if ("North".equals(region)) return "Miền Bắc";
        if ("Central".equals(region)) return "Miền Trung";
        if ("South".equals(region)) return "Miền Nam";
        if ("Europe".equals(region)) return "Châu Âu";
        if ("Asia".equals(region)) return "Châu Á";
        if ("Vietnam".equals(region)) return "Việt Nam";
        if ("USA".equals(region)) return "Mỹ";
        if ("Africa".equals(region)) return "Châu Phi";
        return region;
    }

    // Dùng khi kết nối với backend chưa trả về tên địa phương riêng.
    public static String locality(String location) {
        String name = location.replaceFirst("(?iu),\\s*(Vietnam|Việt Nam)(\\s*,\\s*(Asia|Châu Á))?\\s*$", "");
        return name.equals(location) ? location(location) : name.trim();
    }

    // Địa điểm dạng "Bali, Indonesia, Asia" -> "Bali, Indonesia, Châu Á"
    public static String location(String location) {
        // "South Africa" phải đứng trước "Africa" để không bị dịch thành "South Châu Phi"
        String[] en = {"Asia", "Europe", "USA", "Thailand", "Vietnam", "France",
                "Switzerland", "Austria", "Jordan", "South Africa", "Africa", "Morocco", "Tanzania"};
        String[] vi = {"Châu Á", "Châu Âu", "Mỹ", "Thái Lan", "Việt Nam", "Pháp",
                "Thụy Sĩ", "Áo", "Jordan", "Nam Phi", "Châu Phi", "Ma-rốc", "Tanzania"};
        String result = location;
        for (int i = 0; i < en.length; i++) result = result.replace(en[i], vi[i]);
        return result;
    }

    // Bỏ dấu tiếng Việt để tìm "Đà Lạt" khớp với "Da Lat" lưu trong DB
    public static String stripAccents(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return n.replace('đ', 'd').replace('Đ', 'D');
    }

    public static String amenity(String a) {
        String[] en = {"Wifi", "Kitchen", "Pool", "Gym", "Outdoor space", "Garden",
                "Washer", "Iron", "Hair dryer", "Fireplace", "BBQ", "Kayak", "Dryer", "Bathtub"};
        String[] vi = {"Wifi", "Bếp", "Hồ bơi", "Phòng gym", "Không gian ngoài trời", "Vườn",
                "Máy giặt", "Bàn ủi", "Máy sấy tóc", "Lò sưởi", "Nướng BBQ", "Thuyền kayak", "Máy sấy quần áo", "Bồn tắm"};
        for (int i = 0; i < en.length; i++) if (en[i].equals(a)) return vi[i];
        return a;
    }

    // "Wifi,Pool" -> "Wifi\nHồ bơi"
    public static String amenities(String csv) {
        StringBuilder sb = new StringBuilder();
        for (String a : csv.split(",")) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(amenity(a.trim()));
        }
        return sb.toString();
    }

    public static List<String> amenityNames(String csv) {
        List<String> names = new ArrayList<>();
        if (csv != null) {
            for (String item : csv.split(",")) {
                String name = item.trim();
                if (!name.isEmpty()) names.add(name);
            }
        }
        return names;
    }

    // Trạng thái đơn xin làm chủ nhà
    public static String requestStatus(String status) {
        if ("PENDING".equals(status)) return "Đang chờ duyệt";
        if ("APPROVED".equals(status)) return "Đã duyệt";
        if ("REJECTED".equals(status)) return "Bị từ chối";
        return status;
    }

    public static String role(String role) {
        if ("HOST".equals(role)) return "Chủ nhà";
        if ("ADMIN".equals(role)) return "Quản trị viên";
        return "Khách";
    }

    public static String bookingStatus(String status) {
        if ("PAID".equals(status)) return "Đã thanh toán";
        if ("COMPLETED".equals(status)) return "Hoàn thành";
        if ("CANCELLED".equals(status)) return "Đã huỷ";
        return status;
    }

    public static String category(String c) {
        if ("Beach".equals(c)) return "Biển";
        if ("Mountain".equals(c)) return "Núi";
        if ("Camping".equals(c)) return "Cắm trại";
        if ("City".equals(c)) return "Thành phố";
        if ("Rural".equals(c)) return "Nông thôn";
        return c;
    }

    public static String nights(int n) {
        return n + " đêm";
    }
}
