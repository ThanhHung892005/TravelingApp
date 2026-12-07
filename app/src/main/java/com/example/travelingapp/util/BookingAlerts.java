package com.example.travelingapp.util;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.example.travelingapp.activity.BookingDetailsActivity;

public final class BookingAlerts {
    public static final String ENABLED = "booking_alerts";
    private static final String CHANNEL = "booking_updates";

    private BookingAlerts() {}

    public static SharedPreferences preferences(Context context, int user) {
        return context.getSharedPreferences("account_preferences_" + user, Context.MODE_PRIVATE);
    }

    public static boolean canPost(Context context) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false;
        NotificationChannel channel = context.getSystemService(NotificationManager.class).getNotificationChannel(CHANNEL);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    public static void clear(Context context) {
        NotificationManagerCompat.from(context).cancelAll();
    }

    public static void show(Context context, int user, int booking, String event, String title) {
        if (!preferences(context, user).getBoolean(ENABLED, false) || !canPost(context)) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Cập nhật đặt chỗ",
                NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent target = PendingIntent.getActivity(context, booking,
                BookingDetailsActivity.open(context, booking).putExtra(BookingDetailsActivity.ALERT_EVENT, event),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder alert = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(target)
                .setAutoCancel(true);
        try {
            NotificationManagerCompat.from(context).notify(booking, alert.build());
        } catch (SecurityException ignored) {
            // Notification permission can change while a booking is confirmed.
        }
    }
}
