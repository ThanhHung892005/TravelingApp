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
    private int guests = 2;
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
    private TextView tvSearchBar, tvSearchSub, tvNoResult;
    private TextView chipBeach, chipMountain, chipCamping;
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

        tvSearchBar = view.findViewById(R.id.tvSearchBar);
        tvNoResult = view.findViewById(R.id.tvNoResult);
        tvSearchSub = view.findViewById(R.id.tvSearchSub);
        lvListings = view.findViewById(R.id.lvListings);
        adapter = new ListingAdapter(requireActivity(), api);
        lvListings.setAdapter(adapter);
        lvListings.setOnItemClickListener((parent, v, position, id) ->
                openDetail((Listing) adapter.getItem(position)));

        chipBeach = view.findViewById(R.id.chipBeach);
        chipMountain = view.findViewById(R.id.chipMountain);
        chipCamping = view.findViewById(R.id.chipCamping);
        chipBeach.setOnClickListener(v -> pickCategory(v, "Beach"));
        chipMountain.setOnClickListener(v -> pickCategory(v, "Mountain"));
        chipCamping.setOnClickListener(v -> pickCategory(v, "Camping"));

        tvCount = view.findViewById(R.id.tvCount);
        btnSort = view.findViewById(R.id.btnSort);
        btnSort.setOnClickListener(v -> showSortSheet());

        // Mở màn hình chọn nơi/ngày/khách, nhận kết quả bằng onActivityResult
        view.findViewById(R.id.searchBox).setOnClickListener(v ->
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

        // Ô tìm kiếm và từng thẻ danh mục trượt lên lần lượt
        Anim.riseIn(view.findViewById(R.id.searchBox), 0);
        Anim.riseIn(chipBeach, 1);
        Anim.riseIn(chipMountain, 2);
        Anim.riseIn(chipCamping, 3);
        return view;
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
    }

    // Dòng trên: nơi muốn đến; dòng dưới: ngày và số khách
    private void paintSearchBar() {
        if (!searched) {
            tvSearchBar.setText(R.string.where_do_you_want_to_stay);
            tvSearchSub.setText(R.string.search_hint_sub);
            return;
        }
        tvSearchBar.setText(query.isEmpty() ? ViText.region(location)
                : query + " · " + ViText.region(location));
        tvSearchSub.setText(shortDate(checkIn) + " → " + shortDate(checkOut) + " · " + guests + " khách");
    }

    // "2026-12-05" -> "05/12"
    private String shortDate(String date) {
        return date.substring(8, 10) + "/" + date.substring(5, 7);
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
        paintTabs();
        paintSearchBar();
        btnSort.setText(getString(R.string.sort_button, sortLabels[sortIndex]));
        // Chụp điều kiện lúc gọi để luồng nền dùng đúng giá trị (chưa chọn ngày/khách thì không lọc theo chúng)
        final String cat = category, loc = location, ty = type, am = amenities, ord = orderBy, q = query;
        final int price = maxPrice, g = searched ? guests : 0;
        final String in = searched ? checkIn : "", out = searched ? checkOut : "";
        Net.run(this, () -> {
            Object[] r = new Object[2];
            r[0] = api.getListings(cat, loc, price, ty, am, g, in, out, ord, q);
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
            guests = data.getIntExtra(Constants.EXTRA_GUESTS, 2);
        } else if (requestCode == Constants.REQ_FILTER) {
            maxPrice = data.getIntExtra(Constants.EXTRA_MAX_PRICE, 0);
            type = data.getStringExtra(Constants.EXTRA_TYPE);
            amenities = data.getStringExtra(Constants.EXTRA_AMENITIES);
        }
        loadData();
    }
}
