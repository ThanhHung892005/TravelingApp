package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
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
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.CancellationPolicy;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.Images;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Màn chi tiết chỗ ở. Nhận listing_id + ngày + số khách qua Intent.
public class DetailActivity extends AppCompatActivity {
    private static final String ACTION_REVIEW = "com.example.travelingapp.REVIEW_BOOKING";
    private static final String ACTION_REBOOK = "com.example.travelingapp.REBOOK";
    private static final String STATE_BOOKING_ACTION = "pendingBookingAction";

    private ApiClient api;
    private Listing listing;
    private String bookingAction;
    private int userId;
    private String checkIn, checkOut;   // đổi được ngay tại màn này
    private int guests;
    private int children;

    public static Intent openForReview(Context context, Booking booking) {
        return openFromBooking(context, booking, ACTION_REVIEW);
    }

    public static Intent openForRebooking(Context context, Booking booking) {
        return openFromBooking(context, booking, ACTION_REBOOK);
    }

    private static Intent openFromBooking(Context context, Booking booking, String action) {
        return new Intent(context, DetailActivity.class).setAction(action)
                .putExtra(Constants.EXTRA_LISTING_ID, booking.listingId)
                .putExtra(Constants.EXTRA_GUESTS, booking.guests);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);

        api = new ApiClient(this);
        userId = new SessionManager(this).getUserId();
        bookingAction = savedInstanceState == null ? getIntent().getAction()
                : savedInstanceState.getString(STATE_BOOKING_ACTION);

        // Nhận dữ liệu từ màn trước
        int listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);
        checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
        checkOut = getIntent().getStringExtra(Constants.EXTRA_CHECK_OUT);
        guests = getIntent().getIntExtra(Constants.EXTRA_GUESTS, 1);
        children = getIntent().getIntExtra(Constants.EXTRA_CHILDREN, 0);
        if (savedInstanceState != null) {
            checkIn = savedInstanceState.getString(Constants.EXTRA_CHECK_IN, checkIn);
            checkOut = savedInstanceState.getString(Constants.EXTRA_CHECK_OUT, checkOut);
            guests = savedInstanceState.getInt(Constants.EXTRA_GUESTS, guests);
            children = savedInstanceState.getInt(Constants.EXTRA_CHILDREN, children);
        }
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

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putString(STATE_BOOKING_ACTION, bookingAction);
        state.putString(Constants.EXTRA_CHECK_IN, checkIn);
        state.putString(Constants.EXTRA_CHECK_OUT, checkOut);
        state.putInt(Constants.EXTRA_GUESTS, guests);
        state.putInt(Constants.EXTRA_CHILDREN, children);
        super.onSaveInstanceState(state);
    }

    // Phần còn lại của onCreate, chạy sau khi đã có dữ liệu chỗ ở
    private void setup() {
        showListing();
        setupGallery();
        showReviews();
        setupFavorite();
        View.OnClickListener openReviews = view -> startActivity(StayReviewsActivity.open(this, listing.id));
        findViewById(R.id.detailRatingSummary).setOnClickListener(openReviews);
        findViewById(R.id.btnAllReviews).setOnClickListener(openReviews);

        // Đổi ngày / số khách: mở SearchActivity (điền sẵn) rồi nhận kết quả
        updateBooking();
        findViewById(R.id.tvTripDates).setOnClickListener(v -> editTrip());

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
        if (ACTION_REBOOK.equals(bookingAction)) {
            bookingAction = null;
            editTrip();
        }
    }

    private void editTrip() {
        Intent intent = SearchActivity.editTrip(this, listing, checkIn, checkOut, guests, children);
        startActivityForResult(intent, Constants.REQ_SEARCH);
    }

    // Nút tim trên ảnh: hỏi server trạng thái rồi bật/tắt khi chạm
    private void setupFavorite() {
        ImageButton heart = findViewById(R.id.btnFavorite);
        paintHeart(heart, false);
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
        if (fav) heart.clearColorFilter();
        else heart.setColorFilter(getColor(android.R.color.white));
    }

    // Cập nhật thanh đặt phòng và chính sách theo ngày, số khách đang chọn
    private void updateBooking() {
        ((TextView) findViewById(R.id.tvTripDates)).setText(getString(R.string.detail_trip,
                shortDate(checkIn), shortDate(checkOut), guests));
        CancellationPolicy.Terms terms = CancellationPolicy.forStay(listing);
        ((TextView) findViewById(R.id.tvHouseRules)).setText(terms == null
                ? getString(R.string.detail_no_policy) : terms.hours().replace(" · ", "\n"));
        ((TextView) findViewById(R.id.tvPolicyPreview)).setText(terms == null
                ? getString(R.string.detail_no_policy) : terms.summary(checkIn, Instant.now()));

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
        if (guests > listing.guestsMax) return getString(R.string.err_max_guests, listing.guestsMax);
        if (children < 0 || children >= guests) return getString(R.string.trip_requires_adult);
        if (guests - children > listing.maxAdults) return getString(R.string.trip_adult_limit, listing.maxAdults);
        if (children > listing.maxChildren) return getString(R.string.trip_child_limit, listing.maxChildren);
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
        if (listing != null) updateBooking();
    }

    private void showListing() {
        ((TextView) findViewById(R.id.tvName)).setText(listing.name);
        ((TextView) findViewById(R.id.tvLocation)).setText(listing.locality);
        String capacity = listing.sharedGuestCapacity ? getString(R.string.stay_capacity_summary, listing.guestsMax)
                : listing.maxAdults + " người lớn" + (listing.maxChildren > 0 ? ", " + listing.maxChildren + " trẻ em" : "");
        ((TextView) findViewById(R.id.tvInfo)).setText(capacity + " · "
                + listing.bedrooms + " phòng ngủ · " + listing.beds + " giường · " + listing.baths + " phòng tắm");
        showAmenities();
        showDescription();
        ((TextView) findViewById(R.id.tvPrice)).setText(getString(R.string.detail_price_from, PricingUtil.money(listing.price)));
    }

    private void showAmenities() {
        List<String> amenities = ViText.amenityNames(listing.amenities);
        LinearLayout rows = findViewById(R.id.llAmenities);
        if (amenities.isEmpty()) rows.addView(detailText(getString(R.string.detail_no_amenities), 14, R.color.tv_hint));
        for (String amenity : amenities.subList(0, Math.min(4, amenities.size()))) {
            TextView row = detailText("✓   " + ViText.amenity(amenity), 14, R.color.tv_text);
            row.setPadding(0, dp(5), 0, dp(5));
            rows.addView(row);
        }
        View more = findViewById(R.id.btnAllAmenities);
        more.setVisibility(View.VISIBLE);
        more.setOnClickListener(view -> startActivity(StayDetailsActivity.openFacilities(this, listing.id)));
    }

    private void showDescription() {
        TextView text = findViewById(R.id.tvDescription);
        String description = listing.description;
        text.setText(TextUtils.isEmpty(description) ? getString(R.string.detail_no_description) : description);
        View more = findViewById(R.id.btnDescriptionMore);
        more.setVisibility(View.VISIBLE);
        more.setOnClickListener(view -> startActivity(StayDetailsActivity.openDescription(this, listing.id)));
    }

    private void setupGallery() {
        String[] names = GalleryActivity.photoNames(this, listing);
        ViewPager2 pager = findViewById(R.id.viewPagerImages);
        TextView count = findViewById(R.id.tvImageCount);
        pager.setAdapter(new ImageSliderAdapter(this, names.length == 0 ? new String[]{""} : names));
        count.setText(getString(R.string.photo_count, names.length));
        count.setVisibility(names.length > 0 ? View.VISIBLE : View.GONE);
        count.setOnClickListener(view -> openGallery());
        ImageView descriptionImage = findViewById(R.id.imgDescription);
        if (names.length == 0) descriptionImage.setVisibility(View.GONE);
        else {
            Images.show(descriptionImage, names[names.length > 1 ? 1 : 0]);
            descriptionImage.setOnClickListener(view -> openGallery());
        }
        if (names.length < 2) return;
        LinearLayout dots = findViewById(R.id.photoDots);
        for (String ignored : names) {
            View dot = new View(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(6), dp(6));
            params.setMargins(dp(2), 0, dp(2), 0);
            dots.addView(dot, params);
        }
        showPhotoPage(dots, pager.getCurrentItem());
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int position) {
                showPhotoPage(dots, position);
            }
        });
    }

    private void showPhotoPage(LinearLayout dots, int page) {
        for (int i = 0; i < dots.getChildCount(); i++) {
            dots.getChildAt(i).setBackground(circle(i == page ? 0xFFFFFFFF : 0x99FFFFFF));
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable circle(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(color);
        return shape;
    }

    private TextView detailText(String text, int size, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(getColor(color));
        return label;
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
            String score = ViText.rating(rating) + "/5";
            SpannableStringBuilder ratingLabel = new SpannableStringBuilder(reviews.isEmpty()
                    ? getString(R.string.detail_no_reviews) : "★ " + score);
            if (!reviews.isEmpty()) ratingLabel.setSpan(new ForegroundColorSpan(0xFFB97800), 0, 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ((TextView) findViewById(R.id.tvRating)).setText(ratingLabel);
            TextView reviewCount = findViewById(R.id.tvReviewCount);
            reviewCount.setText(getString(R.string.detail_review_count, reviews.size()));
            reviewCount.setVisibility(reviews.isEmpty() ? View.GONE : View.VISIBLE);
            ((TextView) findViewById(R.id.tvReviewScore)).setText(reviews.isEmpty() ? "" : score);
            View all = findViewById(R.id.btnAllReviews);
            all.setVisibility(reviews.isEmpty() ? View.GONE : View.VISIBLE);
            if (reviews.isEmpty()) box.addView(detailText(getString(R.string.detail_no_reviews), 14, R.color.tv_hint));
            int cardWidth = Math.min(dp(270), getResources().getDisplayMetrics().widthPixels - dp(64));
            for (Review review : reviews.subList(0, Math.min(6, reviews.size()))) {
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(cardWidth, -2);
                params.setMarginEnd(dp(10));
                box.addView(reviewCard(review), params);
            }
            // Chỉ hiện nút khi: có đơn đã hoàn tất ở chỗ này VÀ chưa từng đánh giá
            boolean canReview = (Boolean) r[2];
            findViewById(R.id.btnWriteReview).setVisibility(canReview ? View.VISIBLE : View.GONE);
            if (ACTION_REVIEW.equals(bookingAction)) {
                bookingAction = null;
                if (canReview) {
                    showReviewDialog();
                } else {
                    Toast.makeText(this, R.string.review_unavailable, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private LinearLayout reviewCard(Review review) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.setBackgroundResource(R.drawable.bg_confirm_stay);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);

        String name = review.userName == null ? "" : review.userName.trim();
        String initial = name.isEmpty() ? "?" : new String(Character.toChars(name.codePointAt(0)));
        TextView avatar = detailText(initial.toUpperCase(Locale.ROOT), 14, R.color.tv_accent);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(circle(getColor(R.color.tv_header)));
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(avatar, new LinearLayout.LayoutParams(dp(32), dp(32)));

        LinearLayout author = new LinearLayout(this);
        author.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams authorParams = new LinearLayout.LayoutParams(0, -2, 1);
        authorParams.setMargins(dp(8), 0, dp(6), 0);
        TextView authorName = detailText(name, 13, R.color.tv_text);
        authorName.setTypeface(null, Typeface.BOLD);
        author.addView(authorName);
        if (!TextUtils.isEmpty(review.createdAt)) {
            String date = review.createdAt.length() >= 10
                    ? review.createdAt.substring(0, 10) : review.createdAt;
            author.addView(detailText(date, 12, R.color.tv_hint));
        }
        header.addView(author, authorParams);

        TextView rating = detailText(stars(review.rating), 14, R.color.tv_text);
        rating.setTextColor(0xFFB97800);
        rating.setContentDescription(getString(R.string.detail_review_stars, review.rating));
        header.addView(rating);
        card.addView(header);
        TextView body = detailText(review.content, 13, R.color.tv_text);
        body.setPadding(0, dp(8), 0, 0);
        body.setMaxLines(3);
        body.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(body);
        return card;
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
