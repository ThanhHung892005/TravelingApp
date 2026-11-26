package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;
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

import java.util.ArrayList;

// Tab Search: thanh tìm kiếm + 3 danh mục + sắp xếp + danh sách chỗ ở.
public class SearchFragment extends Fragment {

    // Điều kiện tìm kiếm hiện tại (giữ trong Fragment, truyền sang Detail/Confirm khi cần)
    private String category = "Beach";
    private String location = "Anywhere";
    private String checkIn = DateUtil.addDays(1);
    private String checkOut = DateUtil.addDays(2);
    private int guests = 2;
    private int maxPrice = 0;        // 0 = không giới hạn
    private String type = "";        // "" = mọi loại
    private String amenities = "";   // "" = không lọc tiện nghi
    private String orderBy = "rating DESC";

    // Nhãn hiển thị trong Spinner và câu SQL ORDER BY tương ứng (cùng thứ tự)
    private final String[] sortLabels = {"Top rated", "Price: low to high", "Price: high to low"};
    private final String[] sortSql = {"rating DESC", "price ASC", "price DESC"};

    private DatabaseHelper db;
    private ListingAdapter adapter;
    private TextView tvSearchBar, tvNoResult;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_search, container, false);

        db = new DatabaseHelper(requireContext());
        int userId = new SessionManager(requireContext()).getUserId();

        tvSearchBar = view.findViewById(R.id.tvSearchBar);
        tvNoResult = view.findViewById(R.id.tvNoResult);
        ListView lvListing = view.findViewById(R.id.lvListing);
        adapter = new ListingAdapter(requireContext(), db, userId);
        lvListing.setAdapter(adapter);

        // Chọn danh mục
        view.findViewById(R.id.btnBeach).setOnClickListener(v -> changeCategory("Beach"));
        view.findViewById(R.id.btnMountain).setOnClickListener(v -> changeCategory("Mountain"));
        view.findViewById(R.id.btnCamping).setOnClickListener(v -> changeCategory("Camping"));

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

        // Bấm vào 1 chỗ ở -> sang màn chi tiết, kèm thông tin tìm kiếm
        lvListing.setOnItemClickListener((parent, v, position, id) -> {
            Intent i = new Intent(getActivity(), DetailActivity.class);
            i.putExtra(Constants.EXTRA_LISTING_ID, (int) id);
            i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
            i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
            i.putExtra(Constants.EXTRA_GUESTS, guests);
            startActivity(i);
        });

        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        loadData(); // quay lại màn này thì nạp lại (cập nhật trạng thái tim, điểm đánh giá)
    }

    private void changeCategory(String newCategory) {
        category = newCategory;
        loadData();
    }

    private void loadData() {
        ArrayList<Listing> result = db.getListings(category, location, maxPrice, type,
                amenities, guests, checkIn, checkOut, orderBy);
        adapter.setData(result);
        tvNoResult.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
        tvSearchBar.setText(location + ", " + checkIn + " → " + checkOut + ", " + guests + " guests");
    }

    // Nhận kết quả trả về từ SearchActivity / FilterActivity
    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != android.app.Activity.RESULT_OK || data == null) return;

        if (requestCode == Constants.REQ_SEARCH) {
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
