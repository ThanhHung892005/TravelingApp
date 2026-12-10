package com.example.travelingapp.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.LruCache;
import android.widget.ImageView;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Hiện ảnh chỗ ở: "room1".. là ảnh có sẵn trong app, "img:<id>" là ảnh chủ nhà tải lên server.
public final class Images {
    private Images() {}

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 8)) {
                @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
            };

    public static boolean isUploaded(String name) {
        return name != null && name.startsWith("img:");
    }

    public static void show(ImageView view, String name) {
        view.setTag(R.id.tag_image, name);   // dòng ListView được dùng lại: chỉ nhận ảnh đúng tên
        Context app = view.getContext().getApplicationContext();
        if (!isUploaded(name)) {
            int res = name == null || name.isEmpty() ? 0
                    : app.getResources().getIdentifier(name, "drawable", app.getPackageName());
            view.setImageResource(res != 0 ? res : android.R.drawable.ic_menu_gallery);
            return;
        }
        Bitmap cached = CACHE.get(name);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageResource(android.R.drawable.ic_menu_gallery);
        POOL.execute(() -> {
            try (ApiClient api = new ApiClient(app)) {
                byte[] raw = Base64.decode(api.getImageBase64(name), Base64.DEFAULT);
                Bitmap bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                if (bitmap == null) return;
                CACHE.put(name, bitmap);
                MAIN.post(() -> {
                    if (name.equals(view.getTag(R.id.tag_image))) view.setImageBitmap(bitmap);
                });
            } catch (Exception ignored) {
                // mất mạng: giữ ảnh chờ, lần hiện sau tải lại
            }
        });
    }
}
