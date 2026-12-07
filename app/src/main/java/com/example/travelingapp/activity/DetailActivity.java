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
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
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

    private ApiClient api;
    private Listing listing;
    private int userId;
    private String checkIn, checkOut;   // đổi được ngay tại màn này
    private int guests;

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
        ViewGroup content = findViewById(R.id.detailContent);
        for (int i = 0; i < 6; i++) Anim.riseIn(content.getChildAt(i), i);

        // Đổi ngày / số khách: mở SearchActivity (điền sẵn) rồi nhận kết quả
        showTrip();
        findViewById(R.id.tvTripDates).setOnClickListener(v -> {
            Intent i = new Intent(this, SearchActivity.class);
            i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
            i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
            i.putExtra(Constants.EXTRA_GUESTS, guests);
            startActivityForResult(i, Constants.REQ_SEARCH);
        });

        View.OnClickListener map = v -> startActivity(StayInformationActivity.open(this, listing.id, null, true));
        findViewById(R.id.btnViewMap).setOnClickListener(map);
        findViewById(R.id.btnDescriptionMap).setOnClickListener(map);
        findViewById(R.id.btnDetailPolicies).setOnClickListener(v ->
                startActivity(StayInformationActivity.open(this, listing.id, checkIn, false)));

        // "Viết đánh giá": mở hộp thoại đánh giá
        findViewById(R.id.btnWriteReview).setOnClickListener(v -> showReviewDialog());

        // "Đặt ngay": sang màn xác nhận, mang theo mọi thông tin cần thiết
        findViewById(R.id.btnBook).setOnClickListener(v -> {
            if (listing.hostId == userId) {   // chủ nhà không được đặt chỗ ở của chính mình
                Toast.makeText(this, getString(R.string.err_own_listing), Toast.LENGTH_SHORT).show();
                return;
            }
            if (!listing.bookable) {   // đã ẩn hoặc chủ bị khoá: mở từ đơn cũ cũng không đặt được
                Toast.makeText(this, getString(R.string.err_listing_hidden), Toast.LENGTH_SHORT).show();
                return;
            }
            if (guests > listing.guestsMax) {
                Toast.makeText(this, getString(R.string.err_max_guests, listing.guestsMax),
                        Toast.LENGTH_SHORT).show();
                return;
            }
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
                startActivity(i);
            });
        });
    }

    // "Ngày 07/12 → 08/12 · 2 khách"
    private void showTrip() {
        ((TextView) findViewById(R.id.tvTripDates)).setText(getString(R.string.detail_trip,
                shortDate(checkIn), shortDate(checkOut), guests));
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
        showTrip();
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
        ((TextView) findViewById(R.id.tvPolicy)).setText(terms == null ? "Chưa có chính sách đặt chỗ"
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
        // Một lần tải: chỗ ở mới nhất (điểm sao), danh sách đánh giá, và có được viết đánh giá không
        Net.run(this, () -> {
            Object[] r = new Object[3];
            r[0] = api.getListing(listing.id);
            r[1] = api.getReviews(listing.id);
            r[2] = api.canReview(listing.id);
            return r;
        }, r -> {
            listing = (Listing) r[0];
            @SuppressWarnings("unchecked")
            ArrayList<Review> reviews = (ArrayList<Review>) r[1];
            LinearLayout box = findViewById(R.id.llReviews);
            box.removeAllViews();                  // xoá nội dung cũ trước khi vẽ lại
            ((TextView) findViewById(R.id.tvRating)).setText(
                    "★ " + listing.rating + " (" + reviews.size() + " đánh giá)");

            // Số review ít nên tạo TextView bằng code, tránh lồng ListView trong ScrollView
            for (Review rv : reviews) {
                TextView tv = new TextView(this);
                tv.setText(rv.userName + "  " + stars(rv.rating) + "\n" + rv.content);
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
