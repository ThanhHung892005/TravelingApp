package com.example.travelingapp.net;

import android.content.Context;

import com.example.travelingapp.R;
import com.example.travelingapp.agent.model.ActionCard;
import com.example.travelingapp.agent.model.AgentReply;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.FeedItem;
import com.example.travelingapp.model.ProfileDetails;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.CheckoutQuote;
import com.example.travelingapp.util.PaymentMethod;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

// Gọi API của server FastAPI. Mọi hàm là BLOCKING: chỉ gọi trong Net.run() (luồng nền).
// Tên hàm giữ gần giống DatabaseHelper cũ cho dễ đối chiếu. Lỗi -> ApiException (có lời nhắn từ server).
public class ApiClient implements AutoCloseable {

    private final String base;
    private final SessionManager session;

    public ApiClient(Context context) {
        base = context.getString(R.string.api_base_url);
        session = new SessionManager(context);
    }

    // ===================== HTTP =====================
    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }

    // Trả về JSON (JSONObject hoặc JSONArray) hoặc null nếu body rỗng
    private Object call(String method, String path, JSONObject body) {
        return call(method, path, body, 15000);
    }

    // readTimeoutMs: trợ lý AI trả lời lâu hơn các API thường
    private Object call(String method, String path, JSONObject body, int readTimeoutMs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + path).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(readTimeoutMs);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            String token = session.getToken();
            if (!token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : readAll(in);
            if (code >= 400) throw new ApiException(code, errorText(code, text));
            if (text.isEmpty() || text.equals("null")) return null;
            return text.charAt(0) == '[' ? new JSONArray(text) : new JSONObject(text);
        } catch (IOException e) {
            throw new ApiException(0, "Không kết nối được máy chủ");
        } catch (JSONException e) {
            throw new ApiException(0, "Dữ liệu máy chủ trả về không đúng");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    // Lấy "detail" của FastAPI; lỗi kiểm tra dữ liệu (422) thì nói chung chung
    private static String errorText(int code, String text) {
        try {
            Object d = new JSONObject(text).get("detail");
            if (d instanceof String) return (String) d;
        } catch (JSONException ignored) {
        }
        if (code == 401) return "Phiên đăng nhập đã hết hạn, hãy đăng nhập lại";
        if (code == 422) return "Dữ liệu gửi lên không hợp lệ";
        return "Lỗi máy chủ (" + code + ")";
    }

    private JSONObject obj(Object o) {
        return (JSONObject) o;
    }

    private static JSONObject json(Object... kv) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        } catch (JSONException ignored) {
        }
        return o;
    }

    // ===================== NGƯỜI DÙNG =====================
    private User parseUser(JSONObject o) {
        User u = new User();
        u.id = o.optInt("id");
        u.name = o.optString("name");
        u.email = o.optString("email");
        u.role = o.optString("role", "GUEST");
        u.phone = o.optString("phone", "");
        u.locked = o.optBoolean("locked");
        u.contactEmail = o.optString("contactEmail", "");
        u.hasAvatar = o.optBoolean("hasAvatar");
        u.needsProfile = o.optBoolean("needsProfile");
        return u;
    }

    // Lưu token + thông tin phiên, trả User
    private User saveAuth(JSONObject o) {
        User u = parseUser(o.optJSONObject("user"));
        session.saveToken(o.optString("token"));
        session.saveLogin(u.id, u.name);
        return u;
    }

    // Gửi mã OTP; purpose = "REGISTER" hoặc "RESET". Trả mã khi server bật OTP_DEV_ECHO (mô phỏng), không thì "".
    public String sendOtp(String email, String purpose) {
        JSONObject o = obj(call("POST", "auth/otp/send", json("email", email, "purpose", purpose)));
        return o.optString("devOtp", "");
    }

    public User register(String email, String name, String password, String otp) {
        return saveAuth(obj(call("POST", "auth/register",
                json("email", email, "name", name, "password", password, "otp", otp))));
    }

    public User login(String email, String password) {
        return saveAuth(obj(call("POST", "auth/login", json("email", email, "password", password))));
    }

    public User googleLogin(String idToken, String email, String name) {
        return saveAuth(obj(call("POST", "auth/google", json("idToken", idToken, "email", email, "name", name))));
    }

    public void resetPassword(String email, String otp, String newPassword) {
        call("POST", "auth/reset", json("email", email, "otp", otp, "newPassword", newPassword));
    }

    public User getMe() {
        return parseUser(obj(call("GET", "auth/me", null)));
    }

    public User updateName(String name) {
        return parseUser(obj(call("PUT", "auth/me", json("name", name))));
    }

    // ===================== CHỖ Ở =====================
    private Listing parseListing(JSONObject o) {
        Listing l = new Listing();
        l.id = o.optInt("id");
        l.name = o.optString("name");
        l.location = o.optString("location");
        l.locality = o.optString("locality");
        if (l.locality.isEmpty()) l.locality = ViText.locality(l.location);
        l.category = o.optString("category");
        l.type = o.optString("type");
        l.price = o.optInt("price");
        l.bedrooms = o.optInt("bedrooms");
        l.beds = o.optInt("beds");
        l.baths = o.optInt("baths");
        l.guestsMax = o.optInt("guestsMax");
        l.maxAdults = o.optInt("maxAdults", l.guestsMax);
        l.maxChildren = o.optInt("maxChildren");
        l.sharedGuestCapacity = o.optBoolean("sharedGuestCapacity");
        l.image = o.optString("image", "room1");
        l.description = o.optString("description");
        l.amenities = o.optString("amenities");
        l.rating = o.optDouble("rating", 0);
        l.hostId = o.optInt("hostId");
        l.hidden = o.optBoolean("hidden");
        l.galleryImages = o.optString("galleryImages", "");
        l.address = o.optString("address", "");
        l.coordinates = o.optString("coordinates", "");
        l.hostName = o.optString("hostName", "");
        l.policyVersion = o.optString("policyVersion", "local-demo-v1");
        l.policyZone = o.optString("policyZone", "").isEmpty() ? null : o.optString("policyZone");
        l.bookable = o.optBoolean("bookable", true);
        return l;
    }

    private ArrayList<Listing> parseListings(Object arr) {
        ArrayList<Listing> list = new ArrayList<>();
        JSONArray a = (JSONArray) arr;
        for (int i = 0; a != null && i < a.length(); i++) list.add(parseListing(a.optJSONObject(i)));
        return list;
    }

    // sort: "rating_desc" | "price_asc" | "price_desc". Tham số rỗng/0 thì server bỏ qua điều kiện đó.
    public ArrayList<Listing> getListings(String category, String location, int maxPrice, String type,
                                          String amenities, int guests, int children, String checkIn, String checkOut,
                                          String sort, String query) {
        String path = "listings?category=" + enc(category) + "&location=" + enc(location)
                + "&maxPrice=" + maxPrice + "&type=" + enc(type) + "&amenities=" + enc(amenities)
                + "&guests=" + guests + "&children=" + children + "&checkIn=" + enc(checkIn) + "&checkOut=" + enc(checkOut)
                + "&sort=" + enc(sort) + "&q=" + enc(query);
        return parseListings(call("GET", path, null));
    }

    public Listing getListing(int id) {
        return parseListing(obj(call("GET", "listings/" + id, null)));
    }

    private Review parseReview(JSONObject o) {
        Review r = new Review();
        r.id = o.optInt("id");
        r.userName = o.optString("userName");
        r.listingName = o.optString("listingName");
        r.rating = o.optInt("rating");
        r.content = o.optString("content");
        r.createdAt = o.optString("createdAt");
        return r;
    }

    private ArrayList<Review> parseReviews(Object arr) {
        ArrayList<Review> list = new ArrayList<>();
        JSONArray a = (JSONArray) arr;
        for (int i = 0; a != null && i < a.length(); i++) list.add(parseReview(a.optJSONObject(i)));
        return list;
    }

    public ArrayList<Review> getReviews(int listingId) {
        return parseReviews(call("GET", "listings/" + listingId + "/reviews", null));
    }

    public boolean isAvailable(int listingId, String checkIn, String checkOut) {
        return obj(call("GET", "listings/" + listingId + "/availability?checkIn=" + enc(checkIn)
                + "&checkOut=" + enc(checkOut), null)).optBoolean("available");
    }

    // ===================== YÊU THÍCH =====================
    public boolean isFavorite(int listingId) {
        return obj(call("GET", "favorites/" + listingId, null)).optBoolean("favorite");
    }

    // Trả trạng thái mới (true = đã thích)
    public boolean toggleFavorite(int listingId) {
        return obj(call("POST", "favorites/" + listingId + "/toggle", json())).optBoolean("favorite");
    }

    public ArrayList<Listing> getFavorites() {
        return parseListings(call("GET", "favorites", null));
    }

    // ===================== ĐẶT PHÒNG =====================
    private Booking parseBooking(JSONObject o) {
        Booking b = new Booking();
        b.id = o.optInt("id");
        b.listingId = o.optInt("listingId");
        b.listingName = o.optString("listingName");
        b.checkIn = o.optString("checkIn");
        b.checkOut = o.optString("checkOut");
        b.guests = o.optInt("guests");
        b.total = o.optDouble("total");
        b.status = o.optString("status");
        b.refCode = o.optString("refCode");
        b.refund = o.optDouble("refund", 0);
        b.listingImage = o.optString("listingImage", "room1");
        b.image = b.listingImage;
        b.createdAt = o.optString("createdAt");
        b.policyVersion = o.optString("policyVersion", "local-demo-v1");
        b.policyZone = o.optString("policyZone", "").isEmpty() ? null : o.optString("policyZone");
        b.devicePolicyZone = o.optBoolean("devicePolicyZone", true);
        b.nightlyRate = o.isNull("nightlyRate") ? null : o.optInt("nightlyRate");
        b.serviceFee = o.isNull("serviceFee") ? null : o.optDouble("serviceFee");
        b.paymentMethod = o.optString("paymentMethod", "");
        if (b.paymentMethod.isEmpty()) b.paymentMethod = null;
        b.guestName = o.optString("guestName");
        b.guestId = o.optInt("guestId");
        return b;
    }

    private ArrayList<Booking> parseBookings(Object arr) {
        ArrayList<Booking> list = new ArrayList<>();
        JSONArray a = (JSONArray) arr;
        for (int i = 0; a != null && i < a.length(); i++) list.add(parseBooking(a.optJSONObject(i)));
        return list;
    }

    // Giữ chỗ trong lúc thanh toán; trả số giây còn lại
    public int holdDates(int listingId, String checkIn, String checkOut) {
        return obj(call("POST", "holds", json("listingId", listingId, "checkIn", checkIn,
                "checkOut", checkOut))).optInt("seconds");
    }

    public void releaseHold() {
        call("DELETE", "holds", null);
    }

    // status rỗng = tất cả
    public ArrayList<Booking> getBookings(String status) {
        return parseBookings(call("GET", "bookings/me?status=" + enc(status), null));
    }

    // Trả số tiền hoàn
    public double cancelBooking(int bookingId) {
        return obj(call("POST", "bookings/" + bookingId + "/cancel", json())).optDouble("refund", 0);
    }

    // true = đã ở xong và chưa đánh giá (hiện nút viết đánh giá)
    public boolean canReview(int listingId) {
        return obj(call("GET", "listings/" + listingId + "/review-state", null)).optBoolean("canReview");
    }

    public void addReview(int listingId, int rating, String content) {
        call("POST", "listings/" + listingId + "/reviews", json("rating", rating, "content", content));
    }

    // ===================== THÔNG BÁO =====================
    // Mỗi phần tử: "Tiêu đề\nNội dung\nThời gian" (giống bản cũ để đổ thẳng vào adapter)
    public ArrayList<String> getNotifications() {
        ArrayList<String> list = new ArrayList<>();
        JSONArray a = (JSONArray) call("GET", "notifications", null);
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            list.add(o.optString("title") + "\n" + com.example.travelingapp.util.PricingUtil.localizeRefund(o.optString("content")) + "\n" + o.optString("createdAt"));
        }
        return list;
    }

    // Ảnh chỗ ở do chủ nhà tải lên: tên "img:<id>"
    public String getImageBase64(String name) {
        return obj(call("GET", "images/" + name.substring(4), null)).optString("data", "");
    }

    // ===================== MÀN MỚI: THANH TOÁN, HUỶ, THÔNG BÁO, HỒ SƠ, =====================
    // Cho phép dùng trong try-with-resources như DatabaseHelper cũ (không có gì để đóng)
    @Override
    public void close() {
    }


    // Người dùng hiện tại (server xác định theo token, nên tham số id chỉ để giữ tên hàm cũ)
    public User getUser(int ignoredId) {
        return getMe();
    }

    public ProfileDetails getProfileDetails(int ignoredId) {
        User u = getMe();
        ProfileDetails d = new ProfileDetails();
        d.phone = u.phone.isEmpty() ? null : u.phone;
        d.email = u.contactEmail.isEmpty() ? null : u.contactEmail;
        d.hasAvatar = u.hasAvatar;
        return d;
    }

    // Ảnh đại diện dạng base64 ("" nếu chưa có)
    public String getAvatarBase64() {
        return obj(call("GET", "auth/me/avatar", null)).optString("avatar", "");
    }

    // name / email / phone = null: giữ nguyên. avatarBase64 = null: giữ nguyên; "" : xoá ảnh.
    public User saveProfile(String name, String email, String phone, String avatarBase64) {
        JSONObject body = new JSONObject();
        try {
            if (name != null) body.put("name", name);
            if (email != null) body.put("contactEmail", email);
            if (phone != null) body.put("phone", phone);
            if (avatarBase64 != null) body.put("avatar", avatarBase64);
        } catch (JSONException ignored) {
        }
        User u = parseUser(obj(call("PUT", "auth/me/profile", body)));
        session.saveLogin(u.id, u.name);
        return u;
    }

    // Đơn của chính mình; null nếu không có / không phải của mình
    public Booking getOwnedBooking(int ignoredUserId, int bookingId) {
        if (bookingId <= 0) return null;
        try {
            return parseBooking(obj(call("GET", "bookings/" + bookingId, null)));
        } catch (ApiException e) {
            if (e.status == 404) return null;
            throw e;
        }
    }

    // Số tiền hoàn nếu huỷ ngay bây giờ (null = không huỷ được)
    public Double getCancelRefund(int bookingId) {
        JSONObject o = obj(call("GET", "bookings/" + bookingId, null));
        return o.isNull("cancelRefund") ? null : o.optDouble("cancelRefund");
    }

    public ArrayList<Booking> getBookingsPage(int ignoredUserId, String status, int offset, int size) {
        return parseBookings(call("GET", "bookings/me?status=" + enc(status) + "&offset=" + offset
                + "&limit=" + size, null));
    }

    public int confirmBooking(CheckoutQuote q, PaymentMethod method,
                              boolean policyReviewed, String requestKey, int children) {
        JSONObject o = obj(call("POST", "bookings", json("listingId", q.stayId, "checkIn", q.checkIn,
                "checkOut", q.checkOut, "guests", q.guests, "children", children, "paymentMethod", method.id, "requestKey", requestKey,
                "expectedTotal", q.total, "policyVersion", q.policyVersion, "policyReviewed", policyReviewed)));
        return o.optInt("id");
    }

    public JSONObject createVnpayPayment(CheckoutQuote quote, String requestKey, int children) {
        return obj(call("POST", "payments/vnpay", json("listingId", quote.stayId, "checkIn", quote.checkIn,
                "checkOut", quote.checkOut, "guests", quote.guests, "children", children,
                "requestKey", requestKey, "expectedTotal", quote.total, "policyVersion", quote.policyVersion,
                "policyReviewed", true)));
    }

    public JSONObject activeVnpayPayment(int listingId) {
        return obj(call("GET", "payments/vnpay/active?listingId=" + listingId, null));
    }

    public JSONObject vnpayPayment(String reference) {
        return obj(call("GET", "payments/vnpay/" + enc(reference), null));
    }

    public JSONObject checkVnpayPayment(String reference) {
        return obj(call("POST", "payments/vnpay/" + enc(reference) + "/check", null));
    }

    // Huỷ theo ước tính đã hiện cho khách; server tính lại, lệch thì báo 409
    public double cancelBooking(int bookingId, double expectedRefund, String reason) {
        return obj(call("POST", "bookings/" + bookingId + "/cancel",
                json("expectedRefund", expectedRefund, "reason", reason == null ? "" : reason))).optDouble("refund", 0);
    }

    // ----- Thông báo -----
    public ArrayList<FeedItem> getFeed(int ignoredUserId) {
        ArrayList<FeedItem> list = new ArrayList<>();
        JSONArray a = (JSONArray) call("GET", "notifications", null);
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            FeedItem f = new FeedItem();
            f.id = o.optInt("id");
            f.bookingId = o.optInt("bookingId");
            f.title = o.optString("title");
            f.body = com.example.travelingapp.util.PricingUtil.localizeRefund(o.optString("content"));
            f.time = o.optString("createdAt");
            f.unread = o.optBoolean("unread");
            f.eventKey = o.optString("eventKey");
            list.add(f);
        }
        return list;
    }

    public int unreadFeedCount(int ignoredUserId) {
        return obj(call("GET", "notifications/unread-count", null)).optInt("count");
    }

    // itemId <= 0: đánh dấu đã đọc tất cả
    public void markFeedRead(int ignoredUserId, int itemId) {
        call("POST", "notifications/read", json("id", Math.max(itemId, 0)));
    }

    public void markBookingAlertRead(int ignoredUserId, int bookingId, String event) {
        call("POST", "notifications/read", json("bookingId", bookingId, "event", event == null ? "" : event));
    }

    // ===================== TRỢ LÝ AI =====================
    // optString của org.json trả về chữ "null" khi server gửi null; hàm này trả "" cho null hoặc thiếu
    private static String str(JSONObject o, String key) {
        return o.isNull(key) ? "" : o.optString(key, "");
    }

    // history: các lượt gần nhất, mỗi phần tử {"sender": "USER"/"ASSISTANT", "text": "..."}
    // Server cho Gemini tối đa 25 giây nên chờ đọc 35 giây.
    public AgentReply agentChat(String message, JSONArray history) {
        JSONObject res = obj(call("POST", "agent/chat", json("message", message, "locale", "vi", "history", history), 35000));
        AgentReply reply = new AgentReply(str(res, "messageText"), str(res, "errorType"),
                str(res, "retryablePrompt"));
        JSONArray cards = res.optJSONArray("actionCards");
        for (int i = 0; cards != null && i < cards.length(); i++) {
            JSONObject c = cards.optJSONObject(i);
            if (c == null) continue;
            ActionCard.Type type;
            try {
                type = ActionCard.Type.valueOf(c.optString("type"));
            } catch (IllegalArgumentException e) {
                continue;   // loại thẻ app chưa biết: bỏ qua
            }
            reply.cards.add(new ActionCard(type, str(c, "title"), str(c, "subtitle"),
                    str(c, "priceOrBadge"), c.optInt("bookingId"), c.optInt("listingId"),
                    str(c, "checkInDate"), str(c, "checkOutDate"),
                    c.optInt("guestCount"), c.optInt("childCount"), str(c, "clauseId")));
        }
        JSONArray shortcuts = res.optJSONArray("quickShortcuts");
        for (int i = 0; shortcuts != null && i < shortcuts.length(); i++) {
            JSONObject s = shortcuts.optJSONObject(i);
            if (s != null) reply.shortcuts.add(new AgentReply.Shortcut(str(s, "label"), str(s, "actionType")));
        }
        return reply;
    }

    public JSONObject getPolicyClause(String clauseId) {
        return obj(call("GET", "agent/policies/" + enc(clauseId), null));
    }
}
