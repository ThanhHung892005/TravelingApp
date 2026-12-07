package com.example.travelingapp.fragment;

import android.content.Context;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.activity.BookingDetailsActivity;
import com.example.travelingapp.activity.MainActivity;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BookingsFragment extends Fragment {
    private static final int PAGE_SIZE = 12;
    private String status = Constants.STATUS_PAID;
    private final ArrayList<Booking> bookings = new ArrayList<>();
    private SpecScreen screen;
    private LinearLayout cards;
    private ExecutorService reader;
    private int revision;
    private boolean loading;
    private boolean more;
    private int restoredScroll;
    private int requestedCount = PAGE_SIZE;

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent, @Nullable Bundle state) {
        if (state != null) {
            status = state.getString("tab", Constants.STATUS_PAID);
            requestedCount = state.getInt("count", PAGE_SIZE);
            restoredScroll = state.getInt("scroll");
        }
        Context context = requireContext();
        screen = new SpecScreen(context, "", null, new RefreshScroll(context));
        reader = Executors.newSingleThreadExecutor();
        return screen.root;
    }

    @Override public void onResume() {
        super.onResume();
        int scrollY = restoredScroll == 0 ? screen.scroll.getScrollY() : restoredScroll;
        restoredScroll = 0;
        refresh(scrollY);
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        state.putString("tab", status);
        state.putInt("count", requestedCount);
        state.putInt("scroll", screen == null ? restoredScroll : screen.scroll.getScrollY());
        super.onSaveInstanceState(state);
    }

    @Override public void onDestroyView() {
        restoredScroll = screen.scroll.getScrollY();
        revision++;
        reader.shutdownNow();
        screen = null;
        cards = null;
        super.onDestroyView();
    }

    private void refresh(int scrollY) {
        bookings.clear();
        screen.body.removeAllViews();
        screen.heading("Your trips");
        LinearLayout tabs = new LinearLayout(requireContext());
        addTab(tabs, "Upcoming", Constants.STATUS_PAID);
        addTab(tabs, "Past", Constants.STATUS_COMPLETED);
        addTab(tabs, "Cancelled", Constants.STATUS_CANCELLED);
        screen.body.addView(tabs, -1, -2);
        screen.body.addView(screen.button("Refresh bookings", () -> refresh(screen.scroll.getScrollY()), false));
        cards = screen.column();
        screen.body.addView(cards, -1, -2);
        load(scrollY);
    }

    private void load(int scrollY) {
        int request = ++revision;
        Context context = requireContext().getApplicationContext();
        int user = new SessionManager(context).getUserId();
        String tab = status;
        int offset = bookings.size();
        int limit = requestedCount;
        loading = true;
        render(null);
        SpecScreen activeScreen = screen;
        reader.execute(() -> {
            ArrayList<Booking> loaded = new ArrayList<>();
            boolean hasMore = false;
            boolean failed = false;
            try (DatabaseHelper db = new DatabaseHelper(context)) {
                while (offset + loaded.size() < limit) {
                    ArrayList<Booking> page = db.getBookingsPage(user, tab, offset + loaded.size(), PAGE_SIZE + 1);
                    hasMore = page.size() > PAGE_SIZE;
                    loaded.addAll(hasMore ? page.subList(0, PAGE_SIZE) : page);
                    if (!hasMore) break;
                }
            } catch (SQLiteException error) {
                failed = true;
            }
            boolean next = hasMore;
            String failure = failed ? "Bookings could not be loaded." : null;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (screen != activeScreen || request != revision) return;
                if (user != new SessionManager(context).getUserId()) {
                    refresh(0);
                    return;
                }
                loading = false;
                bookings.addAll(loaded);
                more = next;
                render(failure);
                activeScreen.scroll.post(() -> activeScreen.scroll.scrollTo(0, scrollY));
            });
        });
    }

    private void render(String error) {
        cards.removeAllViews();
        for (Booking booking : bookings) {
            LinearLayout card = screen.card(cards, booking.listingName,
                    BookingDetailsActivity.status(booking) + "\n" + BookingDetailsActivity.dates(booking)
                            + "\n#" + Booking.displayId(booking.id) + " · " + PricingUtil.money(booking.total));
            if (booking.image != null) {
                int resource = getResources().getIdentifier(booking.image, "drawable", requireContext().getPackageName());
                if (resource != 0) {
                    ImageView photo = new ImageView(requireContext());
                    photo.setImageResource(resource);
                    photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    photo.setBackground(screen.shape(SpecScreen.PALE, 0, 9));
                    photo.setClipToOutline(true);
                    photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    card.addView(photo, 0, new LinearLayout.LayoutParams(-1, screen.dp(120)));
                }
            }
            Runnable open = () -> startActivity(BookingDetailsActivity.open(requireContext(), booking.id));
            card.setOnClickListener(view -> open.run());
            MaterialButton details = screen.button("View details", open, false);
            details.setContentDescription("View details for " + Booking.displayId(booking.id));
            card.addView(details, -1, -2);
        }
        if (loading) {
            ProgressBar progress = new ProgressBar(requireContext());
            progress.setContentDescription("Loading bookings");
            cards.addView(progress, screen.dp(32), screen.dp(32));
        } else if (error != null) {
            cards.addView(screen.text(error, 15, SpecScreen.MUTED, false));
            cards.addView(screen.button("Retry", () -> load(screen.scroll.getScrollY()), false));
        } else if (bookings.isEmpty()) {
            String group = Constants.STATUS_PAID.equals(status) ? "upcoming"
                    : Constants.STATUS_COMPLETED.equals(status) ? "past" : "cancelled";
            cards.addView(screen.text("No " + group + " bookings.", 15, SpecScreen.MUTED, false));
            cards.addView(screen.button("Explore stays", () -> ((MainActivity) requireActivity()).openTab(0), true));
        } else if (more) {
            cards.addView(screen.button("Load more bookings", () -> {
                requestedCount = bookings.size() + PAGE_SIZE;
                load(screen.scroll.getScrollY());
            }, false));
        }
    }

    private void addTab(LinearLayout tabs, String label, String value) {
        MaterialButton button = screen.button(label, () -> {
            if (status.equals(value)) return;
            status = value;
            requestedCount = PAGE_SIZE;
            refresh(0);
        }, status.equals(value));
        button.setSelected(status.equals(value));
        button.setPadding(screen.dp(4), 0, screen.dp(4), 0);
        tabs.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private final class RefreshScroll extends ScrollView {
        private boolean armed;
        private float downX;
        private float downY;

        RefreshScroll(Context context) { super(context); }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                armed = !canScrollVertically(-1);
                downX = event.getX();
                downY = event.getY();
            } else if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                armed = false;
            }
            if (armed && event.getActionMasked() == MotionEvent.ACTION_UP && !loading) {
                float pull = event.getY() - downY;
                if (pull >= screen.dp(72) && pull > Math.abs(event.getX() - downX) * 2) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    refresh(0);
                    return true;
                }
            }
            return super.dispatchTouchEvent(event);
        }
    }
}
