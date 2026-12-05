package com.example.travelingapp.fragment;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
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
        b.setTextColor(selected ? 0xFFFFFFFF : b.getContext().getColor(R.color.tv_text));
    }

    private void loadData() {
        bookings = db.getBookings(userId, currentStatus);
        lv.setAdapter(new BookingAdapter());
        lv.scheduleLayoutAnimation();   // thẻ trượt vào lại khi đổi nhóm
        tvEmpty.setVisibility(bookings.isEmpty() ? View.VISIBLE : View.GONE);
    }

    // Đổ từng đơn vào thẻ item_booking
    private class BookingAdapter extends BaseAdapter {
        @Override public int getCount() { return bookings.size(); }
        @Override public Object getItem(int position) { return bookings.get(position); }
        @Override public long getItemId(int position) { return bookings.get(position).id; }

        @Override
        public View getView(int position, View view, ViewGroup parent) {
            if (view == null) {
                view = getLayoutInflater().inflate(R.layout.item_booking, parent, false);
            }
            Booking b = bookings.get(position);

            Listing l = db.getListing(b.listingId);
            int image = l == null ? 0 : getResources().getIdentifier(l.image, "drawable",
                    requireContext().getPackageName());
            ((ImageView) view.findViewById(R.id.imgBooking)).setImageResource(image);

            text(view, R.id.tvBookingName, b.listingName);
            text(view, R.id.tvBookingDates, getString(R.string.booking_nights,
                    shortDate(b.checkIn), shortDate(b.checkOut), DateUtil.nights(b.checkIn, b.checkOut)));
            text(view, R.id.tvBookingGuests, getString(R.string.booking_guests, b.guests));
            text(view, R.id.tvBookingRef, getString(R.string.booking_ref, b.refCode));
            text(view, R.id.tvBookingTotal, PricingUtil.money(b.total));

            // Huy hiệu trạng thái và dòng gợi ý thao tác
            int label = R.string.booking_status_paid;
            int color = 0xFF00838F;
            int action = R.string.booking_tap_cancel;
            if (b.status.equals(Constants.STATUS_COMPLETED)) {
                label = R.string.booking_status_done;
                color = 0xFF2E7D32;
                action = R.string.booking_tap_review;
            } else if (b.status.equals(Constants.STATUS_CANCELLED)) {
                label = R.string.booking_status_cancelled;
                color = 0xFFC62828;
                action = 0;
            }
            TextView badge = view.findViewById(R.id.tvStatus);
            badge.setText(label);
            badge.setTextColor(color);
            badge.setBackgroundTintList(ColorStateList.valueOf((color & 0x00FFFFFF) | 0x1F000000));

            TextView hint = view.findViewById(R.id.tvBookingAction);
            hint.setVisibility(action == 0 ? View.GONE : View.VISIBLE);
            if (action != 0) hint.setText(action);
            return view;
        }

        private void text(View root, int id, String value) {
            ((TextView) root.findViewById(id)).setText(value);
        }
    }

    // "2026-12-05" -> "05/12/2026"
    private String shortDate(String date) {
        String[] p = date.split("-");
        return p.length == 3 ? p[2] + "/" + p[1] + "/" + p[0] : date;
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
