package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RatingBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.fragment.ImageSliderAdapter;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;

// Màn chi tiết chỗ ở. Nhận listing_id + ngày + số khách qua Intent.
public class DetailActivity extends AppCompatActivity {

    private ApiClient api;
    private Listing listing;
    private int userId;
    private String checkIn, checkOut;   // đổi được ngay tại màn này
    private int guests;
    private int children;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);

        api = new ApiClient(this);
        userId = new SessionManager(this).getUserId();

        // Nhận dữ liệu từ màn trước
        int listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);
        checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
        checkOut = getIntent().getStringExtra(Constants.EXTRA_CHECK_OUT);
        guests = getIntent().getIntExtra(Constants.EXTRA_GUESTS, 1);
        children = getIntent().getIntExtra(Constants.EXTRA_CHILDREN, 0);
        // Mở từ nơi không kèm ngày (vd thẻ trợ lý AI): mặc định ngày mai -> ngày kia, tránh lỗi khi hiện ngày
        if (checkIn == null || checkOut == null || checkIn.length() < 10 || checkOut.length() < 10) {
            checkIn = DateUtil.addDays(1);
            checkOut = DateUtil.addDays(2);
        }

        // Tải chỗ ở từ server rồi mới dựng màn hình
        Net.run(this, () -> api.getListing(listingId), l -> {
            listing = l;
            setup();
        }, e -> {
            Toast.makeText(this, e.status == 404 ? getString(R.string.err_listing_not_found) : e.getMessage(),
                    Toast.LENGTH_SHORT).show();
            finish();
        });
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
    }

    // Phần còn lại của onCreate, chạy sau khi đã có dữ liệu chỗ ở
    private void setup() {
        showListing();
        setupGallery();
        showReviews();
        setupFavorite();
        ViewGroup content = findViewById(R.id.detailContent);
        for (int i = 0; i < 6; i++) Anim.riseIn(content.getChildAt(i), i);

        // Đổi ngày / số khách: mở SearchActivity (điền sẵn) rồi nhận kết quả
        updateBooking();
        findViewById(R.id.tvTripDates).setOnClickListener(v -> {
            Intent i = new Intent(this, SearchActivity.class);
            i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
            i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
            i.putExtra(Constants.EXTRA_GUESTS, guests);
            i.putExtra(Constants.EXTRA_CHILDREN, children);
            startActivityForResult(i, Constants.REQ_SEARCH);
        });

        View.OnClickListener map = v -> startActivity(StayInformationActivity.open(this, listing.id, null, true));
        findViewById(R.id.btnViewMap).setOnClickListener(map);
        findViewById(R.id.btnDetailPolicies).setOnClickListener(v ->
                startActivity(StayInformationActivity.open(this, listing.id, checkIn, false)));

        // "Hỏi chủ nhà về chỗ ở này": không hiện với chỗ ở của chính mình
        View message = findViewById(R.id.btnMessageHost);
        message.setVisibility(listing.hostId > 0 && listing.hostId != userId ? View.VISIBLE : View.GONE);
        message.setOnClickListener(v -> startActivity(ChatActivity.openHost(this, listing.id, 0)));

        // "Viết đánh giá": mở hộp thoại đánh giá
        findViewById(R.id.btnWriteReview).setOnClickListener(v -> showReviewDialog());

        // "Đặt ngay": sang màn xác nhận, mang theo mọi thông tin cần thiết
        findViewById(R.id.btnBook).setOnClickListener(v -> {
            // Hỏi server ngày còn trống không (lúc đặt thật server còn kiểm tra lại)
            Net.run(this, () -> api.isAvailable(listing.id, checkIn, checkOut), free -> {
                if (!free) {
                    Toast.makeText(this, getString(R.string.err_date_booked), Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent i = new Intent(this, ConfirmActivity.class);
                i.putExtra(Constants.EXTRA_LISTING_ID, listing.id);
                i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
                i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
                i.putExtra(Constants.EXTRA_GUESTS, guests);
            i.putExtra(Constants.EXTRA_CHILDREN, children);
                startActivity(i);
            });
        });
    }

    // Nút tim trên ảnh: hỏi server trạng thái rồi bật/tắt khi chạm
    private void setupFavorite() {
        ImageButton heart = findViewById(R.id.btnFavorite);
        Net.run(this, () -> api.isFavorite(listing.id), fav -> paintHeart(heart, fav), e -> { });
        heart.setOnClickListener(v -> {
            Anim.pop(heart);
            heart.setEnabled(false);   // chờ server trả lời, tránh bấm đúp
            Net.run(this, () -> api.toggleFavorite(listing.id), fav -> {
                paintHeart(heart, fav);
                heart.setEnabled(true);
            }, e -> {
                heart.setEnabled(true);
                Net.defaultFail(this, e);
            });
        });
    }

    private void paintHeart(ImageButton heart, boolean fav) {
        heart.setImageResource(fav ? R.drawable.ic_heart_on : R.drawable.ic_heart_off);
    }

    // Cập nhật thanh đặt phòng và chính sách theo ngày, số khách đang chọn
    private void updateBooking() {
        ((TextView) findViewById(R.id.tvTripDates)).setText(getString(R.string.detail_trip,
                shortDate(checkIn), shortDate(checkOut), guests));

        int nights = (int) DateUtil.nights(checkIn, checkOut);
        ((TextView) findViewById(R.id.tvTotal)).setText(nights > 0
                ? "Tổng " + nights + " đêm: " + PricingUtil.money(PricingUtil.total(listing.price, nights)) + " (gồm phí)" : "");

        String blocker = blocker();
        showBlocker(blocker);
        if (blocker != null) return;

        // Hỏi server ngày còn trống không; bỏ qua kết quả nếu người dùng đã đổi ngày khác
        String in = checkIn, out = checkOut;
        Net.run(this, () -> api.isAvailable(listing.id, in, out), free -> {
            if (!free && in.equals(checkIn) && out.equals(checkOut) && blocker() == null) {
                showBlocker(getString(R.string.err_date_booked));
            }
        });
    }

    // Lý do không đặt được, null nếu đặt được (chưa tính ngày kín do server báo)
    private String blocker() {
        if (listing.hostId == userId) return getString(R.string.err_own_listing);
        if (!listing.bookable) return getString(R.string.err_listing_hidden);
        if (!HostUtil.isValidStay(checkIn, checkOut, DateUtil.addDays(0))) return "Ngày không hợp lệ, hãy chọn lại";
        if (guests - children > listing.maxAdults) return "Tối đa " + listing.maxAdults + " người lớn";
        if (guests > listing.guestsMax) return getString(R.string.err_max_guests, listing.guestsMax);
        return null;
    }

    private void showBlocker(String reason) {
        TextView text = findViewById(R.id.tvBlocker);
        text.setText(reason);
        text.setVisibility(reason == null ? View.GONE : View.VISIBLE);
        View book = findViewById(R.id.btnBook);
        book.setEnabled(reason == null);
        book.setAlpha(reason == null ? 1f : 0.4f);
    }

    // Quay lại màn này (vd sau khi đặt xong) thì kiểm tra lại ngày còn trống
    @Override
    protected void onResume() {
        super.onResume();
        if (listing != null) updateBooking();
    }

    private String shortDate(String date) {
        return date.substring(8, 10) + "/" + date.substring(5, 7);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != Constants.REQ_SEARCH || resultCode != RESULT_OK || data == null) return;
        checkIn = data.getStringExtra(Constants.EXTRA_CHECK_IN);
        checkOut = data.getStringExtra(Constants.EXTRA_CHECK_OUT);
        guests = data.getIntExtra(Constants.EXTRA_GUESTS, guests);
        children = data.getIntExtra(Constants.EXTRA_CHILDREN, 0);
        updateBooking();
    }

    private void showListing() {
        ((TextView) findViewById(R.id.tvName)).setText(listing.name);
        ((TextView) findViewById(R.id.tvLocation)).setText(ViText.location(listing.location));
        ((TextView) findViewById(R.id.tvInfo)).setText(listing.maxAdults + " người lớn"
                + (listing.maxChildren > 0 ? ", " + listing.maxChildren + " trẻ em" : "") + " · "
                + listing.bedrooms + " phòng ngủ · " + listing.beds + " giường · " + listing.baths + " phòng tắm");
        ((TextView) findViewById(R.id.tvAmenities)).setText(ViText.amenities(listing.amenities));
        ((TextView) findViewById(R.id.tvDescription)).setText(listing.description);
        ((TextView) findViewById(R.id.tvPrice)).setText(getString(R.string.detail_price_from, PricingUtil.money(listing.price)));
    }

    private void setupGallery() {
        String[] names = GalleryActivity.photoNames(this, listing);
        ViewPager2 pager = findViewById(R.id.viewPagerImages);
        TextView count = findViewById(R.id.tvImageCount);
        pager.setAdapter(new ImageSliderAdapter(this, names.length == 0 ? new String[]{""} : names));
        count.setText(getString(R.string.photo_count, names.length));
        count.setOnClickListener(view -> openGallery());
    }

    public void openGallery() {
        startActivity(new Intent(this, GalleryActivity.class).putExtra(Constants.EXTRA_LISTING_ID, listing.id));
    }

    // Tạo chuỗi sao, ví dụ 4 -> "★★★★"
    private String stars(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append("★");
        return sb.toString();
    }

    // Vẽ lại phần đánh giá. Gọi lần đầu và sau khi người dùng gửi đánh giá mới.
    private void showReviews() {
        // Một lần tải: chỗ ở mới nhất (điểm sao), danh sách đánh giá, và có được viết đánh giá không
        Net.run(this, () -> {
            Object[] r = new Object[3];
            r[0] = api.getListing(listing.id);
            r[1] = api.getReviews(listing.id);
            r[2] = api.canReview(listing.id);
            return r;
        }, r -> {
            @SuppressWarnings("unchecked")
            ArrayList<Review> reviews = (ArrayList<Review>) r[1];
            LinearLayout box = findViewById(R.id.llReviews);
            box.removeAllViews();                  // xoá nội dung cũ trước khi vẽ lại
            double rating = ((Listing) r[0]).rating;
            ((TextView) findViewById(R.id.tvRating)).setText(reviews.isEmpty()
                    ? "Chưa có đánh giá" : "★ " + rating + " (" + reviews.size() + " đánh giá)");
            if (reviews.isEmpty()) {
                TextView none = new TextView(this);
                none.setText("Chưa có đánh giá nào cho chỗ ở này.");
                box.addView(none);
            }

            // Số review ít nên tạo TextView bằng code, tránh lồng ListView trong ScrollView
            for (Review rv : reviews) {
                TextView tv = new TextView(this);
                // Tên người đánh giá in đậm, sao màu vàng, nội dung ở dòng dưới
                SpannableStringBuilder line = new SpannableStringBuilder(rv.userName + "  ");
                line.setSpan(new StyleSpan(Typeface.BOLD), 0, rv.userName.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                int from = line.length();
                line.append(stars(rv.rating));
                line.setSpan(new ForegroundColorSpan(0xFFFFB400), from, line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                line.append("\n").append(rv.content);
                tv.setText(line);
                tv.setPadding(0, 16, 0, 16);
                box.addView(tv);
            }
            // Chỉ hiện nút khi: có đơn đã hoàn tất ở chỗ này VÀ chưa từng đánh giá
            findViewById(R.id.btnWriteReview).setVisibility((Boolean) r[2] ? View.VISIBLE : View.GONE);
        });
    }

    private void showReviewDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_review, null);
        final RatingBar rbStars = dialogView.findViewById(R.id.rbStars);
        final EditText edReview = dialogView.findViewById(R.id.edReview);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.review_title, listing.name))
                .setView(dialogView)
                .setPositiveButton(getString(R.string.btn_send), null)   // gán sự kiện sau show()
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .create();
        dialog.show();

        // Gán click SAU show() để thiếu nội dung/sao thì hộp thoại không đóng, giữ chữ đã gõ
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String content = edReview.getText().toString().trim();
            if (content.isEmpty()) {
                edReview.setError(getString(R.string.err_review_empty));
                return;
            }
            int stars = (int) rbStars.getRating();
            if (stars < 1) {
                Toast.makeText(this, getString(R.string.err_review_stars), Toast.LENGTH_SHORT).show();
                return;
            }
            Net.run(this, () -> {
                api.addReview(listing.id, stars, content);
                return true;
            }, ok -> {
                dialog.dismiss();
                Toast.makeText(this, getString(R.string.review_thanks), Toast.LENGTH_SHORT).show();
                showReviews();   // vẽ lại danh sách, nút đánh giá tự ẩn
            }, e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());   // hộp thoại giữ nguyên
        });
    }
}
