package com.example.travelingapp.fragment;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.AccountActivity;
import com.example.travelingapp.activity.ChatActivity;
import com.example.travelingapp.activity.HostHomeActivity;
import com.example.travelingapp.activity.HostRequestActivity;
import com.example.travelingapp.activity.MainActivity;
import com.example.travelingapp.activity.NotificationsActivity;
import com.example.travelingapp.activity.LoginActivity;
import com.example.travelingapp.activity.SettingsActivity;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.ProfileDetails;
import com.example.travelingapp.model.HostRequest;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.BookingAlerts;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.ProfileFields;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ProfileFragment extends Fragment {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService reader;
    private SpecScreen screen;
    private int revision;
    private int restoredScroll;

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent, @Nullable Bundle state) {
        if (state != null) restoredScroll = state.getInt("scroll");
        screen = new SpecScreen(requireContext(), "", null);
        reader = Executors.newSingleThreadExecutor();
        return screen.root;
    }

    @Override public void onResume() {
        super.onResume();
        refresh();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        state.putInt("scroll", screen == null ? restoredScroll : screen.scroll.getScrollY());
        super.onSaveInstanceState(state);
    }

    @Override public void onDestroyView() {
        restoredScroll = screen.scroll.getScrollY();
        revision++;
        reader.shutdownNow();
        screen = null;
        super.onDestroyView();
    }

    private void refresh() {
        int request = ++revision;
        Context context = requireContext().getApplicationContext();
        int userId = new SessionManager(context).getUserId();
        int scrollY = Math.max(restoredScroll, screen.scroll.getScrollY());
        restoredScroll = 0;
        screen.body.removeAllViews();
        screen.heading("Hồ sơ của bạn");
        if (userId < 1) {
            showGuest();
            return;
        }
        ProgressBar progress = new ProgressBar(requireContext());
        progress.setContentDescription("Đang tải hồ sơ");
        screen.body.addView(progress, screen.dp(32), screen.dp(32));
        reader.execute(() -> {
            try (ApiClient db = new ApiClient(context)) {
                User user = db.getUser(userId);
                if (user == null || user.locked) {
                    ui.post(() -> {
                        if (showResult(request, userId)) showGuest();
                    });
                    return;
                }
                ProfileDetails details = db.getProfileDetails(userId);
                HostRequest hostRequest = Constants.ROLE_GUEST.equals(user.role) ? db.getLatestRequest(userId) : null;
                int unread = db.unreadFeedCount(userId);
                int listings = Constants.ROLE_HOST.equals(user.role) ? db.getListingsByHost().size() : 0;
                Bitmap decoded = null;
                if (details.hasAvatar) {
                    byte[] raw = android.util.Base64.decode(db.getAvatarBase64(), android.util.Base64.DEFAULT);
                    decoded = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                }
                Bitmap photo = decoded;
                ui.post(() -> {
                    if (showResult(request, userId)) render(user, details, hostRequest, unread, listings, photo, scrollY);
                });
            } catch (ApiException error) {
                ui.post(() -> {
                    if (error.status == 401 && isAdded()) {
                        Net.defaultFail(requireActivity(), error);
                        return;
                    }
                    if (!showResult(request, userId)) return;
                    screen.paragraph("Không tải được hồ sơ.");
                    screen.body.addView(screen.button("Thử lại", this::refresh, false));
                });
            }
        });
    }

    private boolean showResult(int request, int userId) {
        if (screen == null || request != revision) return false;
        if (new SessionManager(requireContext()).getUserId() != userId) {
            refresh();
            return false;
        }
        screen.body.removeAllViews();
        screen.heading("Hồ sơ của bạn");
        return true;
    }

    private void showGuest() {
        screen.paragraph("Đăng nhập để xem hồ sơ và chuyến đi.");
        screen.body.addView(screen.button("Đăng nhập", () ->
                startActivity(new Intent(requireContext(), LoginActivity.class)), true));
    }

    private void render(User user, ProfileDetails details, HostRequest hostRequest,
                        int unread, int listings, Bitmap photo, int scrollY) {
        identityCard(user, photo);
        if (Constants.ROLE_HOST.equals(user.role)) hostCard(listings);   // chủ nhà: đặt ngay dưới hồ sơ

        LinearLayout trips = menuGroup("Chuyến đi");
        menuRow(trips, R.drawable.ic_tab_bookings, "Đặt chỗ của tôi", 0,
                () -> ((MainActivity) requireActivity()).openTab(2));

        LinearLayout account = menuGroup("Tài khoản");
        menuRow(account, R.drawable.ic_bell, "Thông báo", unread,
                () -> startActivity(new Intent(requireContext(), NotificationsActivity.class)));
        menuRow(account, R.drawable.ic_sliders, "Cài đặt", 0,
                () -> startActivity(new Intent(requireContext(), SettingsActivity.class)));
        menuRow(account, R.drawable.ic_tab_inbox, "Liên hệ hỗ trợ", 0,
                () -> startActivity(ChatActivity.open(requireContext(), 0)));
        hostActions(user, hostRequest);
        com.google.android.material.button.MaterialButton logout =
                screen.button("Đăng xuất", () -> confirmLogout(user.id), true);
        logout.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                requireContext().getColor(R.color.tv_danger)));
        LinearLayout.LayoutParams logoutParams = new LinearLayout.LayoutParams(-1, -2);
        logoutParams.setMargins(0, screen.dp(16), 0, screen.dp(8));
        screen.body.addView(logout, logoutParams);
        SpecScreen active = screen;
        active.scroll.post(() -> active.scroll.scrollTo(0, scrollY));
    }

    // Thẻ đầu trang: ảnh đại diện ở giữa, tên, email, vai trò và nút sửa
    private void identityCard(User user, Bitmap photo) {
        LinearLayout card = screen.column();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xffd3f3f7, 0xfff4fcfd});
        background.setCornerRadius(screen.dp(24));
        card.setBackground(background);
        card.setPadding(screen.dp(20), screen.dp(22), screen.dp(20), screen.dp(18));

        View avatar;
        if (photo != null) {
            ImageView image = new ImageView(requireContext());
            image.setImageBitmap(photo);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setContentDescription("Ảnh đại diện");
            image.setBackground(screen.shape(0xffffffff, 0, 48));
            image.setClipToOutline(true);
            avatar = image;
        } else {
            TextView initials = screen.text(ProfileFields.initials(user.name), 30, SpecScreen.TEAL, true);
            initials.setBackground(screen.shape(0xffffffff, 0, 48));
            initials.setGravity(Gravity.CENTER);
            initials.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            avatar = initials;
        }
        avatar.setElevation(screen.dp(4));
        card.addView(avatar, screen.dp(96), screen.dp(96));

        TextView name = screen.text(user.name, 22, SpecScreen.INK, true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, screen.dp(12), 0, screen.dp(2));
        card.addView(name);
        TextView email = screen.text(user.email, 14, SpecScreen.MUTED, false);
        email.setGravity(Gravity.CENTER);
        card.addView(email);

        TextView role = screen.text(Constants.ROLE_HOST.equals(user.role) ? "Chủ nhà" : "Khách", 12,
                0xffffffff, true);
        role.setBackground(screen.shape(SpecScreen.TEAL, 0, 20));
        role.setPadding(screen.dp(12), screen.dp(4), screen.dp(12), screen.dp(4));
        LinearLayout.LayoutParams roleParams = new LinearLayout.LayoutParams(-2, -2);
        roleParams.setMargins(0, screen.dp(10), 0, screen.dp(10));
        card.addView(role, roleParams);

        com.google.android.material.button.MaterialButton edit = screen.button("Sửa hồ sơ", () ->
                startActivity(new Intent(requireContext(), AccountActivity.class)
                        .putExtra(AccountActivity.PAGE, AccountActivity.EDIT)), false);
        edit.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffffffff));
        card.addView(edit, -1, -2);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, screen.dp(12), 0, screen.dp(4));
        screen.body.addView(card, params);
    }

    // Nhóm mục: tiêu đề nhỏ + khung trắng chứa các dòng
    private LinearLayout menuGroup(String title) {
        TextView label = screen.text(title, 14, SpecScreen.MUTED, true);
        label.setPadding(screen.dp(4), screen.dp(16), 0, screen.dp(6));
        androidx.core.view.ViewCompat.setAccessibilityHeading(label, true);
        screen.body.addView(label);
        LinearLayout group = screen.column();
        group.setBackground(screen.shape(0xffffffff, 0xffdce4e7, 18));
        group.setClipToOutline(true);
        screen.body.addView(group, new LinearLayout.LayoutParams(-1, -2));
        return group;
    }

    // Một dòng: icon trong vòng tròn, tên mục, số chưa đọc (nếu có), mũi tên
    private void menuRow(LinearLayout group, int icon, String label, int badge, Runnable open) {
        if (group.getChildCount() > 0) {
            View line = new View(requireContext());
            line.setBackgroundColor(0xffeef1f3);
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, screen.dp(1));
            lineParams.setMarginStart(screen.dp(66));
            group.addView(line, lineParams);
        }
        LinearLayout row = new LinearLayout(requireContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(screen.dp(60));
        row.setPadding(screen.dp(14), screen.dp(8), screen.dp(14), screen.dp(8));
        android.util.TypedValue ripple = new android.util.TypedValue();
        requireContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        row.setBackgroundResource(ripple.resourceId);

        ImageView image = new ImageView(requireContext());
        image.setImageResource(icon);
        image.setColorFilter(SpecScreen.TEAL);
        image.setBackground(screen.shape(SpecScreen.PALE, 0, 20));
        image.setPadding(screen.dp(9), screen.dp(9), screen.dp(9), screen.dp(9));
        row.addView(image, screen.dp(40), screen.dp(40));

        TextView name = screen.text(label, 16, SpecScreen.INK, false);
        name.setPadding(screen.dp(12), 0, screen.dp(8), 0);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));

        if (badge > 0) {
            TextView count = screen.text(String.valueOf(badge), 12, 0xffffffff, true);
            count.setGravity(Gravity.CENTER);
            count.setMinWidth(screen.dp(22));
            count.setPadding(screen.dp(6), screen.dp(2), screen.dp(6), screen.dp(2));
            count.setBackground(screen.shape(requireContext().getColor(R.color.tv_danger), 0, 12));
            count.setContentDescription(badge + " chưa đọc");
            row.addView(count);
        }
        ImageView arrow = new ImageView(requireContext());
        arrow.setImageResource(R.drawable.ic_chevron);
        arrow.setColorFilter(0xff9aa4ad);
        row.addView(arrow);
        row.setOnClickListener(view -> open.run());
        group.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    // Thẻ nổi bật nền xanh đậm dẫn vào trang quản lý chỗ ở; chạm đâu trên thẻ cũng mở
    private void hostCard(int listings) {
        Runnable open = () -> startActivity(new Intent(requireContext(), HostHomeActivity.class));
        LinearLayout card = screen.column();
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0xff005f68, 0xff00838f});
        background.setCornerRadius(screen.dp(18));
        card.setBackground(background);
        card.setElevation(screen.dp(6));
        card.setPadding(screen.dp(18), screen.dp(18), screen.dp(18), screen.dp(14));
        card.addView(screen.text("Chỗ ở của tôi", 22, 0xffffffff, true));
        TextView detail = screen.text(listings > 0
                ? "Bạn đang có " + listings + " chỗ ở. Xem đơn đặt, doanh thu và đánh giá."
                : "Đăng chỗ ở đầu tiên để bắt đầu đón khách.", 14, 0xffffffff, false);
        detail.setPadding(0, screen.dp(6), 0, screen.dp(12));
        card.addView(detail);
        com.google.android.material.button.MaterialButton button =
                screen.button(getString(R.string.host_manage_btn), open, false);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffffffff));
        card.addView(button, -1, -2);
        card.setOnClickListener(view -> open.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, screen.dp(12), 0, screen.dp(8));
        screen.body.addView(card, params);
    }

    private void confirmLogout(int userId) {
        new AlertDialog.Builder(requireContext())
                .setTitle("Đăng xuất?")
                .setNegativeButton("Giữ đăng nhập", null)
                .setPositiveButton("Đăng xuất", (dialog, which) -> {
                    Context context = requireContext();
                    SessionManager session = new SessionManager(context);
                    if (session.getUserId() == userId) {
                        session.logout();
                        ChatActivity.drafts(context, userId).edit().clear().apply();
                        BookingAlerts.clear(context);
                    }
                    startActivity(new Intent(context, LoginActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                }).show()
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setTextColor(requireContext().getColor(R.color.tv_danger));
    }

    private void hostActions(User user, HostRequest request) {
        if (!Constants.ROLE_GUEST.equals(user.role)) return;
        if (request != null && Constants.REQ_PENDING.equals(request.status)) {
            screen.paragraph(getString(R.string.host_status_pending));
            return;
        }
        boolean reapplying = request != null && Constants.REQ_REJECTED.equals(request.status);
        if (reapplying) screen.paragraph(getString(R.string.host_status_rejected, request.reason));
        menuRow(menuGroup("Cho thuê chỗ ở"), R.drawable.ic_cat_rural,
                getString(reapplying ? R.string.host_reapply_btn : R.string.host_apply_btn), 0,
                () -> startActivity(new Intent(requireContext(), HostRequestActivity.class)));
    }
}
