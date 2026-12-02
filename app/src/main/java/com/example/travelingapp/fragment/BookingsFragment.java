package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.DetailActivity;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;

import java.util.ArrayList;

// Tab Bookings: 3 nhóm Upcoming (PAID) / Past (COMPLETED) / Cancelled (CANCELLED).
//  - Bấm đơn Upcoming  -> hỏi huỷ, hiện số tiền hoàn
//  - Bấm đơn Past      -> mở chi tiết chỗ ở để viết đánh giá
public class BookingsFragment extends Fragment {

    private DatabaseHelper db;
    private int userId;
    private ListView lv;
    private TextView tvEmpty;
    private Button btnUpcoming, btnPast, btnCancelled;

    private String currentStatus = Constants.STATUS_PAID;   // nhóm đang xem
    private ArrayList<Booking> bookings = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_bookings, container, false);

        db = new DatabaseHelper(requireContext());
        userId = new SessionManager(requireContext()).getUserId();

        lv = view.findViewById(R.id.lvItems);
        tvEmpty = view.findViewById(R.id.tvEmpty);
        btnUpcoming = view.findViewById(R.id.btnUpcoming);
        btnPast = view.findViewById(R.id.btnPast);
        btnCancelled = view.findViewById(R.id.btnCancelled);

        btnUpcoming.setOnClickListener(v -> selectTab(Constants.STATUS_PAID));
        btnPast.setOnClickListener(v -> selectTab(Constants.STATUS_COMPLETED));
        btnCancelled.setOnClickListener(v -> selectTab(Constants.STATUS_CANCELLED));

        lv.setOnItemClickListener((parent, v, position, id) -> onBookingClick(bookings.get(position)));
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        db.completePastBookings(userId);   // đơn đã qua ngày trả phòng -> COMPLETED
        selectTab(currentStatus);
    }

    // Đổi nhóm đang xem: tô đậm nút được chọn rồi nạp lại danh sách
    private void selectTab(String status) {
        currentStatus = status;
        style(btnUpcoming, status.equals(Constants.STATUS_PAID));
        style(btnPast, status.equals(Constants.STATUS_COMPLETED));
        style(btnCancelled, status.equals(Constants.STATUS_CANCELLED));
        loadData();
    }

    private void style(Button b, boolean selected) {
        b.setBackgroundResource(selected ? R.drawable.btn_solid : R.drawable.btn_outline);
        b.setTextColor(0xFFFFFFFF);
    }

    private void loadData() {
        bookings = db.getBookings(userId, currentStatus);
        ArrayList<String> lines = new ArrayList<>();
        for (Booking b : bookings) {
            lines.add(b.listingName + "\n" + b.checkIn + " → " + b.checkOut
                    + "\n" + PricingUtil.money(b.total) + " · " + b.guests + " khách\nMã " + b.refCode);
        }
        // Dùng ArrayAdapter đơn giản (xem DemoListViewCoBan.pdf)
        lv.setAdapter(new ArrayAdapter<>(requireContext(),
                R.layout.item_text_card, lines));
        tvEmpty.setVisibility(lines.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void onBookingClick(Booking b) {
        if (b.status.equals(Constants.STATUS_PAID)) {
            if (DateUtil.daysUntil(b.checkIn) < 0) {   // đã qua ngày nhận phòng: đang ở, không huỷ được
                Toast.makeText(requireContext(), getString(R.string.booking_in_progress), Toast.LENGTH_SHORT).show();
                return;
            }
            askCancel(b);
        } else if (b.status.equals(Constants.STATUS_COMPLETED)) {
            // Mở chi tiết chỗ ở: tại đó có nút "Viết đánh giá"
            Intent i = new Intent(getActivity(), DetailActivity.class);
            i.putExtra(Constants.EXTRA_LISTING_ID, b.listingId);
            i.putExtra(Constants.EXTRA_CHECK_IN, DateUtil.addDays(1));
            i.putExtra(Constants.EXTRA_CHECK_OUT, DateUtil.addDays(2));
            i.putExtra(Constants.EXTRA_GUESTS, b.guests);
            startActivity(i);
        }
    }

    private void askCancel(Booking b) {
        double expected = PricingUtil.refund(b.total, DateUtil.daysUntil(b.checkIn));

        new AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.cancel_title))
                .setMessage(getString(R.string.cancel_message, PricingUtil.money(expected), getString(R.string.cancel_policy)))
                .setPositiveButton(getString(R.string.cancel_confirm), (d, which) -> {
                    // DB tự kiểm tra: đúng chủ đơn, còn PAID, chưa qua ngày nhận phòng
                    double refund = db.cancelBooking(userId, b.id);
                    if (refund < 0) {
                        Toast.makeText(requireContext(), getString(R.string.err_cancel_failed), Toast.LENGTH_SHORT).show();
                        loadData();
                        return;
                    }
                    db.insertNotification(userId, getString(R.string.notif_cancel_title),
                            getString(R.string.notif_cancel_msg, b.refCode, PricingUtil.money(refund)));
                    Listing l = db.getListing(b.listingId);
                    if (l != null && l.hostId > 0) {
                        db.insertNotification(l.hostId, getString(R.string.host_cancel_title),
                                getString(R.string.host_cancel_msg, b.listingName, b.refCode));
                    }
                    loadData();
                })
                .setNegativeButton(getString(R.string.cancel_keep), null)
                .show();
    }
}
