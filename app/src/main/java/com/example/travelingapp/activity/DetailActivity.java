package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RatingBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.fragment.ImageSliderAdapter;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;

// Màn chi tiết chỗ ở. Nhận listing_id + ngày + số khách qua Intent.
public class DetailActivity extends AppCompatActivity {

    private DatabaseHelper db;
    private Listing listing;
    private int userId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);

        db = new DatabaseHelper(this);
        userId = new SessionManager(this).getUserId();

        // Nhận dữ liệu từ màn trước
        int listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);
        final String checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
        final String checkOut = getIntent().getStringExtra(Constants.EXTRA_CHECK_OUT);
        final int guests = getIntent().getIntExtra(Constants.EXTRA_GUESTS, 1);

        listing = db.getListing(listingId);
        if (listing == null) {
            Toast.makeText(this, getString(R.string.err_listing_not_found), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        db.completePastBookings(userId);   // đơn đã qua ngày trả phòng -> COMPLETED, để nút đánh giá hiện đúng
        showListing();
        setupGallery();
        showReviews();
        ViewGroup content = findViewById(R.id.detailContent);
        for (int i = 0; i < 6; i++) Anim.riseIn(content.getChildAt(i), i);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        View.OnClickListener map = v -> startActivity(StayInformationActivity.open(this, listing.id, null, true));
        findViewById(R.id.btnViewMap).setOnClickListener(map);
        findViewById(R.id.btnDescriptionMap).setOnClickListener(map);
        findViewById(R.id.btnDetailPolicies).setOnClickListener(v ->
                startActivity(StayInformationActivity.open(this, listing.id, checkIn, false)));

        // "Write a review": mở hộp thoại đánh giá
        findViewById(R.id.btnWriteReview).setOnClickListener(v -> showReviewDialog());

        // "Book now": sang màn xác nhận, mang theo mọi thông tin cần thiết
        findViewById(R.id.btnBook).setOnClickListener(v -> {
            if (listing.hostId == userId) {   // chủ nhà không được đặt chỗ ở của chính mình
                Toast.makeText(this, getString(R.string.err_own_listing), Toast.LENGTH_SHORT).show();
                return;
            }
            if (listing.hidden) {   // chủ nhà đã ẩn: khách cũ mở lại từ đơn đã qua cũng không đặt được
                Toast.makeText(this, getString(R.string.err_listing_hidden), Toast.LENGTH_SHORT).show();
                return;
            }
            if (guests > listing.guestsMax) {
                Toast.makeText(this, getString(R.string.err_max_guests, listing.guestsMax),
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (!db.isAvailable(listing.id, checkIn, checkOut)) {
                Toast.makeText(this, getString(R.string.err_date_booked), Toast.LENGTH_SHORT).show();
                return;
            }
            if (db.hasOverlappingBooking(userId, checkIn, checkOut)) {
                Toast.makeText(this, getString(R.string.err_overlap_other_booking), Toast.LENGTH_SHORT).show();
                return;
            }
            Intent i = new Intent(this, ConfirmActivity.class);
            i.putExtra(Constants.EXTRA_LISTING_ID, listing.id);
            i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
            i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
            i.putExtra(Constants.EXTRA_GUESTS, guests);
            startActivity(i);
        });
    }

    private void showListing() {
        ((TextView) findViewById(R.id.tvName)).setText(listing.name);
        ((TextView) findViewById(R.id.tvLocation)).setText(ViText.location(listing.location));
        ((TextView) findViewById(R.id.tvInfo)).setText(listing.guestsMax + " khách · "
                + listing.bedrooms + " phòng ngủ · " + listing.beds + " giường · " + listing.baths + " phòng tắm");
        ((TextView) findViewById(R.id.tvAmenities)).setText(ViText.amenities(listing.amenities));
        ((TextView) findViewById(R.id.tvDescription)).setText(listing.description);
        com.example.travelingapp.util.CancellationPolicy.Terms terms =
                com.example.travelingapp.util.CancellationPolicy.forStay(listing);
        ((TextView) findViewById(R.id.tvPolicy)).setText(terms == null ? "Booking policy unavailable"
                : terms.hours() + "\n" + terms.timeline(getIntent().getStringExtra(Constants.EXTRA_CHECK_IN)));
        ((TextView) findViewById(R.id.tvPrice)).setText(getString(R.string.detail_price_from, listing.price));
    }

    private void setupGallery() {
        String[] names = GalleryActivity.photoNames(this, listing);
        ViewPager2 pager = findViewById(R.id.viewPagerImages);
        TextView count = findViewById(R.id.tvImageCount);
        pager.setAdapter(new ImageSliderAdapter(this, names.length == 0 ? new String[]{""} : names));
        count.setText(names.length + (names.length == 1 ? " photo" : " photos"));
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
        listing = db.getListing(listing.id);   // nạp lại để lấy điểm mới nhất
        LinearLayout box = findViewById(R.id.llReviews);
        box.removeAllViews();                  // xoá nội dung cũ trước khi vẽ lại

        ArrayList<Review> reviews = db.getReviews(listing.id);
        ((TextView) findViewById(R.id.tvRating)).setText(
                "★ " + listing.rating + " (" + reviews.size() + " đánh giá)");

        // Số review ít nên tạo TextView bằng code, tránh lồng ListView trong ScrollView
        for (Review r : reviews) {
            TextView tv = new TextView(this);
            tv.setText(r.userName + "  " + stars(r.rating) + "\n" + r.content);
            tv.setPadding(0, 16, 0, 16);
            box.addView(tv);
        }

        // Chỉ hiện nút khi: có đơn đã hoàn tất ở chỗ này VÀ chưa từng đánh giá
        boolean canReview = db.hasCompletedBooking(userId, listing.id)
                && !db.hasReviewed(userId, listing.id);
        findViewById(R.id.btnWriteReview).setVisibility(canReview ? View.VISIBLE : View.GONE);
    }

    private void showReviewDialog() {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_review, null);
        final RatingBar rbStars = dialogView.findViewById(R.id.rbStars);
        final EditText edReview = dialogView.findViewById(R.id.edReview);

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.review_title, listing.name))
                .setView(dialogView)
                .setPositiveButton(getString(R.string.btn_send), (d, which) -> {
                    String content = edReview.getText().toString().trim();
                    if (content.isEmpty()) {
                        Toast.makeText(this, getString(R.string.err_review_empty), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    int stars = (int) rbStars.getRating();
                    if (stars < 1) {
                        Toast.makeText(this, getString(R.string.err_review_stars), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!db.insertReview(userId, listing.id, stars, content)) {
                        Toast.makeText(this, getString(R.string.err_review_failed), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Toast.makeText(this, getString(R.string.review_thanks), Toast.LENGTH_SHORT).show();
                    showReviews();   // vẽ lại danh sách, nút đánh giá tự ẩn
                })
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .show();
    }
}
