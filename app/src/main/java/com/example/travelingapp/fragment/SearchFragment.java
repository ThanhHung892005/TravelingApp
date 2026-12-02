package com.example.travelingapp.fragment;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.os.Bundle;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.DetailActivity;
import com.example.travelingapp.activity.FilterActivity;
import com.example.travelingapp.activity.SearchActivity;
import com.example.travelingapp.adapter.ListingAdapter;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;

// Tab Search: thanh tìm kiếm + 3 danh mục + sắp xếp + danh sách chỗ ở.
public class SearchFragment extends Fragment {

    // Điều kiện tìm kiếm hiện tại (giữ trong Fragment, truyền sang Detail/Confirm khi cần)
    private String category = "";        // "" = mọi danh mục (chip Tất cả)
    private String location = "Anywhere";
    private String checkIn = DateUtil.addDays(1);
    private String checkOut = DateUtil.addDays(2);
    private int guests = 2;
    private int maxPrice = 0;        // 0 = không giới hạn
    private String type = "";        // "" = mọi loại
    private String amenities = "";   // "" = không lọc tiện nghi
    private String orderBy = "rating DESC";

    // Nhãn hiển thị trong Spinner và câu SQL ORDER BY tương ứng (cùng thứ tự)
    private final String[] sortLabels = {"Đánh giá cao nhất", "Giá: thấp đến cao", "Giá: cao đến thấp"};
    private final String[] sortSql = {"rating DESC", "price ASC", "price DESC"};

    private DatabaseHelper db;
    private int userId;
    private TextView tvSearchBar, tvNoResult;
    private View headWeekend;   // cả hàng "Cuối tuần này" + ô sắp xếp
    private TextView chipAll, chipBeach, chipMountain, chipCamping, chipVietnam, chipAsia, chipEurope, chipUsa, chipAfrica;
    private String query = "";                          // chữ gõ ở ô tìm kiếm (màn Search)
    private LinearLayout rowFeatured, listWeekend;
    private View scrollFeatured;
    private LayoutInflater inflater;
    private float density;
    private boolean searched = false;                      // chưa chọn nơi/ngày thì thanh tìm kiếm hiện gợi ý
    private boolean firstLoad = true;                       // chỉ chạy hiệu ứng vào cho lần nạp đầu
    private final ArrayList<Animator> loops = new ArrayList<>(); // animation lặp vô hạn, dừng khi đóng màn

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_search, container, false);
        this.inflater = inflater;
        density = getResources().getDisplayMetrics().density;

        db = new DatabaseHelper(requireContext());
        userId = new SessionManager(requireContext()).getUserId();

        tvSearchBar = view.findViewById(R.id.tvSearchBar);
        tvNoResult = view.findViewById(R.id.tvNoResult);
        headWeekend = view.findViewById(R.id.headWeekendRow);
        rowFeatured = view.findViewById(R.id.rowFeatured);
        listWeekend = view.findViewById(R.id.listWeekend);
        scrollFeatured = view.findViewById(R.id.scrollFeatured);

        // Lời chào + chữ cái đầu tên trong vòng tròn
        String name = new SessionManager(requireContext()).getUserName();
        ((TextView) view.findViewById(R.id.tvGreetName)).setText(name);
        ((TextView) view.findViewById(R.id.tvAvatar)).setText(
                name == null || name.isEmpty() ? "?"
                        : name.substring(0, 1).toUpperCase(java.util.Locale.getDefault()));

        // Chip lọc: Tất cả / 3 danh mục / 2 vùng
        chipAll = view.findViewById(R.id.chipAll);
        chipBeach = view.findViewById(R.id.chipBeach);
        chipMountain = view.findViewById(R.id.chipMountain);
        chipCamping = view.findViewById(R.id.chipCamping);
        chipVietnam = view.findViewById(R.id.chipVietnam);
        chipUsa = view.findViewById(R.id.chipUsa);
        chipAfrica = view.findViewById(R.id.chipAfrica);
        chipAsia = view.findViewById(R.id.chipAsia);
        chipEurope = view.findViewById(R.id.chipEurope);
        chipAll.setOnClickListener(v -> { bounce(v); category = ""; location = "Anywhere"; query = ""; loadData(); });
        chipBeach.setOnClickListener(v -> { bounce(v); category = "Beach"; loadData(); });
        chipMountain.setOnClickListener(v -> { bounce(v); category = "Mountain"; loadData(); });
        chipCamping.setOnClickListener(v -> { bounce(v); category = "Camping"; loadData(); });
        // bấm lại chip vùng đang chọn thì bỏ lọc vùng
        chipVietnam.setOnClickListener(v -> { bounce(v); location = location.equals("Vietnam") ? "Anywhere" : "Vietnam"; loadData(); });
        chipUsa.setOnClickListener(v -> { bounce(v); location = location.equals("USA") ? "Anywhere" : "USA"; loadData(); });
        chipAfrica.setOnClickListener(v -> { bounce(v); location = location.equals("Africa") ? "Anywhere" : "Africa"; loadData(); });
        chipAsia.setOnClickListener(v -> { bounce(v); location = location.equals("Asia") ? "Anywhere" : "Asia"; loadData(); });
        chipEurope.setOnClickListener(v -> { bounce(v); location = location.equals("Europe") ? "Anywhere" : "Europe"; loadData(); });

        // Sắp xếp bằng Spinner
        Spinner spSort = view.findViewById(R.id.spSort);
        spSort.setAdapter(new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_dropdown_item, sortLabels));
        spSort.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                orderBy = sortSql[position];
                loadData();
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) { }
        });

        // Mở màn hình chọn nơi/ngày/khách, nhận kết quả bằng onActivityResult
        tvSearchBar.setOnClickListener(v ->
                startActivityForResult(new Intent(getActivity(), SearchActivity.class),
                        Constants.REQ_SEARCH));

        // Mở màn hình bộ lọc, gửi kèm giá trị hiện tại để màn lọc hiển thị đúng
        view.findViewById(R.id.btnFilter).setOnClickListener(v -> {
            Intent i = new Intent(getActivity(), FilterActivity.class);
            i.putExtra(Constants.EXTRA_MAX_PRICE, maxPrice);
            i.putExtra(Constants.EXTRA_TYPE, type);
            i.putExtra(Constants.EXTRA_AMENITIES, amenities);
            startActivityForResult(i, Constants.REQ_FILTER);
        });

        // "Xem tất cả": cuộn xuống danh sách đầy đủ bên dưới
        final View seeAllTarget = view.findViewById(R.id.headWeekendRow);
        TextView tvSeeAll = view.findViewById(R.id.tvSeeAll);
        tvSeeAll.setPaintFlags(tvSeeAll.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        tvSeeAll.setOnClickListener(v ->
                ((androidx.core.widget.NestedScrollView) view.findViewById(R.id.homeScroll))
                        .smoothScrollTo(0, seeAllTarget.getTop() - (int) dp(8)));

        startHeroAnimations(view);
        return view;
    }

    // ---------- Animation ----------

    private float dp(float v) { return v * density; }

    // Nảy nhẹ khi bấm chip
    private void bounce(View v) {
        v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(new OvershootInterpolator(3f)).start()).start();
    }

    // Trượt lên + hiện dần, mỗi phần tử trễ hơn một chút (hiệu ứng vào trang)
    private void riseIn(View v, int index) {
        v.setAlpha(0f);
        v.setTranslationY(dp(26));
        v.animate().alpha(1f).translationY(0f).setDuration(750)
                .setStartDelay(index * 85L).setInterpolator(new DecelerateInterpolator(2.5f)).start();
    }

    private ObjectAnimator loop(ObjectAnimator a, long duration, boolean reverse) {
        a.setDuration(duration);
        a.setRepeatCount(ValueAnimator.INFINITE);
        if (reverse) a.setRepeatMode(ValueAnimator.REVERSE);
        loops.add(a);
        a.start();
        return a;
    }

    private void startHeroAnimations(View root) {
        // Mặt trời mọc lên
        View sun = root.findViewById(R.id.sun);
        sun.setAlpha(0f);
        sun.setTranslationY(dp(120));
        sun.animate().alpha(1f).translationY(0f).setDuration(2200)
                .setInterpolator(new DecelerateInterpolator(2.5f)).start();
        // Quầng sáng thở
        View glow = root.findViewById(R.id.sunGlow);
        loop(ObjectAnimator.ofFloat(glow, View.SCALE_X, 0.9f, 1.15f), 1800, true);
        loop(ObjectAnimator.ofFloat(glow, View.SCALE_Y, 0.9f, 1.15f), 1800, true);
        loop(ObjectAnimator.ofFloat(glow, View.ALPHA, 0.8f, 1f), 1800, true);
        // Sóng trôi vô tận (dịch đúng 340dp = một chu kỳ lặp của hình sóng)
        ObjectAnimator front = ObjectAnimator.ofFloat(root.findViewById(R.id.waveFront), View.TRANSLATION_X, 0f, -dp(340));
        front.setInterpolator(new LinearInterpolator());
        loop(front, 9000, false);
        ObjectAnimator back = ObjectAnimator.ofFloat(root.findViewById(R.id.waveBack), View.TRANSLATION_X, -dp(340), 0f);
        back.setInterpolator(new LinearInterpolator());
        loop(back, 14000, false);
        // Vệt sáng quét thanh tìm kiếm: đứng yên 60% thời gian rồi quét nhanh qua
        View box = root.findViewById(R.id.searchBox);
        box.setClipToOutline(true);
        ObjectAnimator shine = ObjectAnimator.ofFloat(root.findViewById(R.id.shine), View.TRANSLATION_X, -dp(90), dp(420));
        shine.setInterpolator(t -> t < 0.6f ? 0f : (t - 0.6f) / 0.4f);
        loop(shine, 4500, false);
        // Hiệu ứng vào trang cho từng khối
        riseIn(root.findViewById(R.id.rowGreet), 0);
        riseIn(root.findViewById(R.id.tvHeroTitle), 1);
        riseIn(box, 2);
        riseIn(root.findViewById(R.id.chipScroll), 3);
        riseIn(root.findViewById(R.id.headFeatured), 4);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        for (Animator a : loops) a.cancel();   // dừng animation lặp để không rò bộ nhớ
        loops.clear();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadData(); // quay lại màn này thì nạp lại (cập nhật trạng thái tim, điểm đánh giá)
    }

    // Tô chip đang chọn (nền vàng, chữ tím đậm)
    private void paint(TextView chip, boolean on) {
        chip.setBackgroundResource(on ? R.drawable.chip_on : R.drawable.chip_off);
        chip.setTextColor(on ? 0xFF3B1A52 : 0xFFFFFFFF);
    }

    private void paintChips() {
        paint(chipAll, category.isEmpty() && location.equals("Anywhere"));
        paint(chipBeach, category.equals("Beach"));
        paint(chipMountain, category.equals("Mountain"));
        paint(chipCamping, category.equals("Camping"));
        paint(chipVietnam, location.equals("Vietnam"));
        paint(chipUsa, location.equals("USA"));
        paint(chipAfrica, location.equals("Africa"));
        paint(chipAsia, location.equals("Asia"));
        paint(chipEurope, location.equals("Europe"));
    }

    private void loadData() {
        paintChips();
        ArrayList<Listing> result = db.getListings(category, location, maxPrice, type,
                amenities, guests, checkIn, checkOut, orderBy, query);
        tvNoResult.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
        tvSearchBar.setText(searched
                ? (query.isEmpty() ? "" : query + " · ") + ViText.region(location) + ", " + checkIn + " → " + checkOut + ", " + guests + " khách"
                : getString(R.string.where_to));

        // 4 chỗ đầu vào hàng "Nổi bật" cuộn ngang, phần còn lại vào "Cuối tuần này"
        rowFeatured.removeAllViews();
        listWeekend.removeAllViews();
        int split = Math.min(4, result.size());
        for (int i = 0; i < result.size(); i++) {
            Listing l = result.get(i);
            View card = i < split ? makeFeatured(l) : makeRow(l);
            (i < split ? rowFeatured : listWeekend).addView(card);
            if (firstLoad) riseIn(card, 5 + i);
        }
        scrollFeatured.setVisibility(split == 0 ? View.GONE : View.VISIBLE);
        boolean hasRows = result.size() > split;
        headWeekend.setVisibility(hasRows ? View.VISIBLE : View.GONE);
        listWeekend.setVisibility(hasRows ? View.VISIBLE : View.GONE);
        firstLoad = false;
    }

    private int imageOf(Listing l) {
        int resId = getResources().getIdentifier(l.image, "drawable", requireContext().getPackageName());
        return resId != 0 ? resId : android.R.drawable.ic_menu_gallery;
    }

    private void openDetail(Listing l) {
        Intent i = new Intent(getActivity(), DetailActivity.class);
        i.putExtra(Constants.EXTRA_LISTING_ID, l.id);
        i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
        i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
        i.putExtra(Constants.EXTRA_GUESTS, guests);
        startActivity(i);
    }

    // Thẻ lớn trong hàng "Nổi bật"
    private View makeFeatured(Listing l) {
        View v = inflater.inflate(R.layout.item_featured, rowFeatured, false);
        ((ImageView) v.findViewById(R.id.imgFeat)).setImageResource(imageOf(l));
        ((TextView) v.findViewById(R.id.tvFeatName)).setText(l.name);
        ((TextView) v.findViewById(R.id.tvFeatLoc)).setText(ViText.location(l.location));
        ((TextView) v.findViewById(R.id.tvFeatRating)).setText(getString(R.string.listing_rating, String.valueOf(l.rating)));
        ((TextView) v.findViewById(R.id.tvFeatPrice)).setText(getString(R.string.listing_price, l.price));
        ImageButton heart = v.findViewById(R.id.btnHeartF);
        setHeart(heart, db.isFavorite(userId, l.id));
        heart.setOnClickListener(h -> {
            setHeart(heart, db.toggleFavorite(userId, l.id));
            // tim "bật" lên rồi về lại kích thước cũ
            heart.animate().scaleX(1.5f).scaleY(1.5f).setDuration(120).withEndAction(() ->
                    heart.animate().scaleX(1f).scaleY(1f).setDuration(260)
                            .setInterpolator(new OvershootInterpolator(3f)).start()).start();
        });
        v.setOnClickListener(c -> openDetail(l));
        return v;
    }

    // Dòng nhỏ trong "Cuối tuần này"
    private View makeRow(Listing l) {
        View v = inflater.inflate(R.layout.item_row, listWeekend, false);
        ((ImageView) v.findViewById(R.id.imgRow)).setImageResource(imageOf(l));
        ((TextView) v.findViewById(R.id.tvRowName)).setText(l.name);
        ((TextView) v.findViewById(R.id.tvRowInfo)).setText(
                ViText.location(l.location) + " · " + l.guestsMax + " khách");
        ((TextView) v.findViewById(R.id.tvRowPrice)).setText("$" + l.price);
        v.setOnClickListener(c -> openDetail(l));
        return v;
    }

    private void setHeart(ImageButton btn, boolean fav) {
        btn.setImageResource(fav ? R.drawable.ic_heart_on : R.drawable.ic_heart_off);
    }

    // Nhận kết quả trả về từ SearchActivity / FilterActivity
    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != android.app.Activity.RESULT_OK || data == null) return;

        if (requestCode == Constants.REQ_SEARCH) {
            searched = true;
            String q = data.getStringExtra(Constants.EXTRA_QUERY);
            query = q == null ? "" : q;
            location = data.getStringExtra(Constants.EXTRA_LOCATION);
            checkIn = data.getStringExtra(Constants.EXTRA_CHECK_IN);
            checkOut = data.getStringExtra(Constants.EXTRA_CHECK_OUT);
            guests = data.getIntExtra(Constants.EXTRA_GUESTS, 2);
        } else if (requestCode == Constants.REQ_FILTER) {
            maxPrice = data.getIntExtra(Constants.EXTRA_MAX_PRICE, 0);
            type = data.getStringExtra(Constants.EXTRA_TYPE);
            amenities = data.getStringExtra(Constants.EXTRA_AMENITIES);
        }
        loadData();
    }
}
