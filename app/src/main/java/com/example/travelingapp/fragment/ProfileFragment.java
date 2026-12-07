package com.example.travelingapp.fragment;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteException;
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
import com.example.travelingapp.activity.PhoneAuthActivity;
import com.example.travelingapp.activity.SettingsActivity;
import com.example.travelingapp.db.DatabaseHelper;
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
        screen.heading("Your profile");
        if (userId < 1) {
            showGuest();
            return;
        }
        ProgressBar progress = new ProgressBar(requireContext());
        progress.setContentDescription("Loading profile");
        screen.body.addView(progress, screen.dp(32), screen.dp(32));
        reader.execute(() -> {
            try (DatabaseHelper db = new DatabaseHelper(context)) {
                User user = db.getUser(userId);
                if (user == null || user.locked) {
                    ui.post(() -> {
                        if (showResult(request, userId)) showGuest();
                    });
                    return;
                }
                DatabaseHelper.ProfileDetails details = db.getProfileDetails(userId);
                HostRequest hostRequest = Constants.ROLE_GUEST.equals(user.role) ? db.getLatestRequest(userId) : null;
                int unread = db.unreadFeedCount(userId);
                Bitmap photo = details.avatar == null ? null
                        : BitmapFactory.decodeFile(new File(context.getFilesDir(), details.avatar).getPath());
                ui.post(() -> {
                    if (showResult(request, userId)) render(user, details, hostRequest, unread, photo, scrollY);
                });
            } catch (SQLiteException error) {
                ui.post(() -> {
                    if (!showResult(request, userId)) return;
                    screen.paragraph("Profile could not be loaded.");
                    screen.body.addView(screen.button("Retry", this::refresh, false));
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
        screen.heading("Your profile");
        return true;
    }

    private void showGuest() {
        screen.paragraph("Log in to see your profile and trips.");
        screen.body.addView(screen.button("Log in", () ->
                startActivity(new Intent(requireContext(), PhoneAuthActivity.class)), true));
    }

    private void render(User user, DatabaseHelper.ProfileDetails details, HostRequest hostRequest,
                        int unread, Bitmap photo, int scrollY) {
        String mobile = ProfileFields.maskedMobile(details.mobile);
        String subtitle = mobile.isEmpty() ? user.email : mobile;
        LinearLayout identity = screen.card(user.name, subtitle);
        if (photo != null) {
            ImageView avatar = new ImageView(requireContext());
            avatar.setImageBitmap(photo);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setContentDescription("Profile photo");
            avatar.setBackground(screen.shape(SpecScreen.PALE, 0, 36));
            avatar.setClipToOutline(true);
            identity.addView(avatar, 0, new LinearLayout.LayoutParams(screen.dp(72), screen.dp(72)));
        } else {
            TextView fallback = screen.text(ProfileFields.initials(user.name), 26, SpecScreen.TEAL, true);
            fallback.setBackground(screen.shape(SpecScreen.PALE, 0, 36));
            fallback.setGravity(Gravity.CENTER);
            fallback.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            identity.addView(fallback, 0, new LinearLayout.LayoutParams(screen.dp(72), screen.dp(72)));
        }
        identity.addView(screen.button("Edit profile", () ->
                startActivity(new Intent(requireContext(), AccountActivity.class).putExtra(AccountActivity.PAGE, AccountActivity.EDIT)), false));
        LinearLayout account = screen.card("Account", null);
        account.addView(screen.button("Settings", () -> startActivity(new Intent(requireContext(), SettingsActivity.class)), false));
        account.addView(screen.button(unread > 0 ? "Notifications (" + unread + ")" : "Notifications",
                () -> startActivity(new Intent(requireContext(), NotificationsActivity.class)), false));
        screen.card("Trips", null).addView(screen.button("My bookings",
                () -> ((MainActivity) requireActivity()).openTab(2), false));
        screen.card("Help", null).addView(screen.button("Contact support",
                () -> startActivity(ChatActivity.open(requireContext(), 0)), false));
        hostActions(user, hostRequest);
        screen.body.addView(screen.button("Log out", () -> confirmLogout(user.id), false));
        SpecScreen active = screen;
        active.scroll.post(() -> active.scroll.scrollTo(0, scrollY));
    }

    private void confirmLogout(int userId) {
        new AlertDialog.Builder(requireContext())
                .setTitle("Log out?")
                .setNegativeButton("Keep me logged in", null)
                .setPositiveButton("Log out", (dialog, which) -> {
                    Context context = requireContext();
                    SessionManager session = new SessionManager(context);
                    if (session.getUserId() == userId) {
                        session.logout();
                        ChatActivity.drafts(context, userId).edit().clear().apply();
                        BookingAlerts.clear(context);
                    }
                    startActivity(new Intent(context, PhoneAuthActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                }).show();
    }

    private void hostActions(User user, HostRequest request) {
        if (Constants.ROLE_HOST.equals(user.role)) {
            screen.body.addView(screen.button(getString(R.string.host_manage_btn), () ->
                    startActivity(new Intent(requireContext(), HostHomeActivity.class)), false));
            return;
        }
        if (!Constants.ROLE_GUEST.equals(user.role)) return;
        if (request != null && Constants.REQ_PENDING.equals(request.status)) {
            screen.paragraph(getString(R.string.host_status_pending));
            return;
        }
        boolean reapplying = request != null && Constants.REQ_REJECTED.equals(request.status);
        if (reapplying) screen.paragraph(getString(R.string.host_status_rejected, request.reason));
        screen.body.addView(screen.button(getString(reapplying ? R.string.host_reapply_btn : R.string.host_apply_btn),
                () -> startActivity(new Intent(requireContext(), HostRequestActivity.class)), false));
    }
}
