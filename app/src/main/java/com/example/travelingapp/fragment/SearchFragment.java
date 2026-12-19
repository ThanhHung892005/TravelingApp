package com.example.travelingapp.fragment;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.DetailActivity;
import com.example.travelingapp.activity.FilterActivity;
import com.example.travelingapp.activity.SearchActivity;
import com.example.travelingapp.adapter.ListingAdapter;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.TripState;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;
import java.util.HashSet;

// Tab Search: thanh tìm kiếm + 3 thẻ danh mục + sắp xếp + danh sách chỗ ở.
public class SearchFragment extends Fragment {

    // Điều kiện tìm kiếm hiện tại (giữ trong Fragment, truyền sang Detail/Confirm khi cần)
    private String category = "";        // "" = mọi danh mục (không chọn tab)
    private String location = "Anywhere";
    private String checkIn = DateUtil.addDays(1);
    private String checkOut = DateUtil.addDays(2);
    private int guests = 1;
    private int children = 0;
    private int maxPrice = 0;        // 0 = không giới hạn
    private String type = "";        // "" = mọi loại
    private String amenities = "";   // "" = không lọc tiện nghi
    private String orderBy = "rating_desc";

    // Nhãn trong bảng sắp xếp và khoá sắp xếp gửi cho server (cùng thứ tự)
    private final String[] sortLabels = {"Đánh giá cao nhất", "Giá: thấp đến cao", "Giá: cao đến thấp"};
    private final String[] sortSql = {"rating_desc", "price_asc", "price_desc"};

    private int sortIndex = 0;
    private TextView tvCount, btnSort;
    private ApiClient api;
    private TextView tvSearchBar, tvSearchSub, tvNoResult, tvFilterBadge, btnReset;
    private TextView chipBeach, chipMountain, chipCamping, chipCity, chipRural;
    private ListView lvListings;
    private ListingAdapter adapter;
    private String query = "";                          // chữ gõ ở ô tìm kiếm (màn Search)
    private boolean searched = false;                      // chưa chọn nơi/ngày thì thanh tìm kiếm hiện gợi ý

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_search, container, false);

        api = new ApiClient(requireContext());

        lvListings = view.findViewById(R.id.lvListings);
        View header = inflater.inflate(R.layout.header_search, lvListings, false);
        lvListings.addHeaderView(header, null, false);
        tvSearchBar = header.findViewById(R.id.tvSearchBar);
        tvSearchSub = header.findViewById(R.id.tvSearchSub);
        tvNoResult = header.findViewById(R.id.tvNoResult);
        tvFilterBadge = header.findViewById(R.id.tvFilterBadge);
        btnReset = header.findViewById(R.id.btnReset);
        btnReset.setOnClickListener(v -> resetSearch());
        // Thẻ chỗ ở tự chừa lề, để phần đầu trang vẫn rộng hết màn hình
        final int side = Math.round(16 * getResources().getDisplayMetrics().density);
        adapter = new ListingAdapter(requireActivity(), api) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                row.setPadding(side, row.getPaddingTop(), side, row.getPaddingBottom());
                return row;
            }
        };
        lvListings.setAdapter(adapter);
        lvListings.setOnItemClickListener((parent, v, position, id) -> {
            Object item = parent.getItemAtPosition(position);   // vị trí đã tính cả phần đầu
            if (item instanceof Listing) openDetail((Listing) item);
        });

        chipBeach = header.findViewById(R.id.chipBeach);
        chipMountain = header.findViewById(R.id.chipMountain);
        chipCamping = header.findViewById(R.id.chipCamping);
        chipCity = header.findViewById(R.id.chipCity);
        chipRural = header.findViewById(R.id.chipRural);
        chipCity.setOnClickListener(v -> pickCategory(v, "City"));
        chipRural.setOnClickListener(v -> pickCategory(v, "Rural"));
        chipBeach.setOnClickListener(v -> pickCategory(v, "Beach"));
        chipMountain.setOnClickListener(v -> pickCategory(v, "Mountain"));
        chipCamping.setOnClickListener(v -> pickCategory(v, "Camping"));

        tvCount = header.findViewById(R.id.tvCount);
        btnSort = header.findViewById(R.id.btnSort);
        btnSort.setOnClickListener(v -> showSortSheet());

        // Mở màn hình chọn nơi/ngày/khách, nhận kết quả bằng onActivityResult
        header.findViewById(R.id.searchBox).setOnClickListener(v ->
                openSearch());

        // Mở màn hình bộ lọc, gửi kèm giá trị hiện tại để màn lọc hiển thị đúng
        header.findViewById(R.id.btnFilter).setOnClickListener(v -> {
            Intent i = new Intent(getActivity(), FilterActivity.class);
            i.putExtra(Constants.EXTRA_MAX_PRICE, maxPrice);
            i.putExtra(Constants.EXTRA_CATEGORY, category);
            i.putExtra(Constants.EXTRA_TYPE, type);
            i.putExtra(Constants.EXTRA_AMENITIES, amenities);
            startActivityForResult(i, Constants.REQ_FILTER);
        });

        // Ô tìm kiếm và từng thẻ danh mục trượt lên lần lượt
        Anim.riseIn(header.findViewById(R.id.searchBox), 0);
        Anim.riseIn(chipBeach, 1);
        Anim.riseIn(chipMountain, 2);
        Anim.riseIn(chipCamping, 3);
        Anim.riseIn(chipCity, 4);
        Anim.riseIn(chipRural, 5);
        return view;
    }

    // Mở màn tìm kiếm kèm điều kiện hiện tại để khỏi phải chọn lại
    private void openSearch() {
        Intent i = new Intent(getActivity(), SearchActivity.class);
        i.putExtra(Constants.EXTRA_FULL_SEARCH, true);
        i.putExtra(Constants.EXTRA_QUERY, query);
        i.putExtra(Constants.EXTRA_LOCATION, location);
        i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
        i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
        i.putExtra(Constants.EXTRA_GUESTS, guests);
        i.putExtra(Constants.EXTRA_CHILDREN, children);
        startActivityForResult(i, Constants.REQ_SEARCH);
    }

    // Bỏ hết điều kiện tìm và lọc (giữ cách sắp xếp)
    private void resetSearch() {
        searched = false;
        query = category = type = amenities = "";
        location = "Anywhere";
        checkIn = DateUtil.addDays(1);
        checkOut = DateUtil.addDays(2);
        guests = 1;
        children = 0;
        maxPrice = 0;
        loadData();
        lvListings.scheduleLayoutAnimation();
    }

    // Bấm danh mục đang chọn lần nữa thì bỏ lọc (hiện tất cả)
    private void pickCategory(View v, String value) {
        Anim.pop(v);
        category = category.equals(value) ? "" : value;
        loadData();
        lvListings.scheduleLayoutAnimation();   // danh sách trượt vào lại
    }

    @Override
    public void onResume() {
        super.onResume();
        loadData(); // quay lại màn này thì nạp lại (cập nhật trạng thái tim, điểm đánh giá)
    }

    // Đánh dấu thẻ danh mục đang chọn (màu đổi theo bg_category, category_text)
    private void paintTabs() {
        chipBeach.setSelected(category.equals("Beach"));
        chipMountain.setSelected(category.equals("Mountain"));
        chipCamping.setSelected(category.equals("Camping"));
        chipCity.setSelected(category.equals("City"));
        chipRural.setSelected(category.equals("Rural"));
    }

    // Dòng trên: nơi muốn đến; dòng dưới: ngày và số khách. Kèm số bộ lọc và nút xoá lọc
    private void paintSearchBar() {
        int filters = (maxPrice > 0 ? 1 : 0) + (type.isEmpty() ? 0 : 1)
                + (amenities.isEmpty() ? 0 : amenities.split(",").length);
        tvFilterBadge.setText(String.valueOf(filters));
        tvFilterBadge.setVisibility(filters > 0 ? View.VISIBLE : View.GONE);
        btnReset.setVisibility(searched || filters > 0 || !category.isEmpty() ? View.VISIBLE : View.GONE);
        // Chưa tìm: dòng phụ nhắc 3 thứ cần chọn; đã tìm: hiện ngày và số khách
        tvSearchSub.setVisibility(View.VISIBLE);
        if (!searched) {
            tvSearchBar.setText(R.string.where_do_you_want_to_stay);
            tvSearchSub.setText(R.string.search_hint_sub);
            return;
        }
        tvSearchBar.setText(query.isEmpty() ? ViText.region(location)
                : query + " · " + ViText.region(location));
        tvSearchSub.setText(shortDate(checkIn) + " – " + shortDate(checkOut) + " · " + guests + " khách");
    }

    // "2026-12-11" -> "11/12"
    private static String shortDate(String ymd) {
        return ymd.substring(8, 10) + "/" + ymd.substring(5, 7);
    }


    // Bảng chọn cách sắp xếp, hiện ở đáy màn hình
    private void showSortSheet() {
        Dialog dialog = new Dialog(requireContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_sort);
        int[] ids = {R.id.sort0, R.id.sort1, R.id.sort2};
        for (int i = 0; i < ids.length; i++) {
            final int index = i;
            TextView row = dialog.findViewById(ids[i]);
            boolean on = i == sortIndex;
            row.setText(on ? sortLabels[i] + "  ✓" : sortLabels[i]);
            if (on) {   // dòng đang chọn được tô nền
                row.setBackgroundResource(R.drawable.bg_sheet_row);
                row.setTextColor(requireContext().getColor(R.color.tv_accent));
                row.setTypeface(null, Typeface.BOLD);
            }
            row.setOnClickListener(v -> {
                sortIndex = index;
                orderBy = sortSql[index];
                dialog.dismiss();
                loadData();
                lvListings.scheduleLayoutAnimation();
            });
        }
        dialog.show();
        Window window = dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        window.setGravity(Gravity.BOTTOM);
        window.setWindowAnimations(R.style.Anim_Dialog);
    }

    private void loadData() {
        TripState.set(checkIn, checkOut, guests, children);
        paintTabs();
        paintSearchBar();
        btnSort.setText(getString(R.string.sort_button, sortLabels[sortIndex]));
        // Chụp điều kiện lúc gọi để luồng nền dùng đúng giá trị (chưa chọn ngày/khách thì không lọc theo chúng)
        final String cat = category, loc = location, ty = type, am = amenities, ord = orderBy, q = query;
        final int price = maxPrice, g = searched ? guests : 0, kids = searched ? children : 0;
        final String in = searched ? checkIn : "", out = searched ? checkOut : "";
        Net.run(this, () -> {
            Object[] r = new Object[2];
            r[0] = api.getListings(cat, loc, price, ty, am, g, kids, in, out, ord, q);
            HashSet<Integer> fav = new HashSet<>();
            for (Listing f : api.getFavorites()) fav.add(f.id);
            r[1] = fav;
            return r;
        }, r -> {
            @SuppressWarnings("unchecked")
            ArrayList<Listing> result = (ArrayList<Listing>) r[0];
            @SuppressWarnings("unchecked")
            HashSet<Integer> fav = (HashSet<Integer>) r[1];
            tvNoResult.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
            tvCount.setText(getString(R.string.result_count, result.size()));
            adapter.setData(result, fav);
        });
    }

    private void openDetail(Listing l) {
        Intent i = new Intent(getActivity(), DetailActivity.class);
        i.putExtra(Constants.EXTRA_LISTING_ID, l.id);
        i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
        i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
        i.putExtra(Constants.EXTRA_GUESTS, guests);
        i.putExtra(Constants.EXTRA_CHILDREN, children);
        startActivity(i);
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
            guests = data.getIntExtra(Constants.EXTRA_GUESTS, 1);
            children = data.getIntExtra(Constants.EXTRA_CHILDREN, 0);
        } else if (requestCode == Constants.REQ_FILTER) {
            maxPrice = data.getIntExtra(Constants.EXTRA_MAX_PRICE, 0);
            category = data.getStringExtra(Constants.EXTRA_CATEGORY);
            type = data.getStringExtra(Constants.EXTRA_TYPE);
            amenities = data.getStringExtra(Constants.EXTRA_AMENITIES);
        }
        loadData();
    }
}
