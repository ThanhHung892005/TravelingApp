package com.example.travelingapp.net;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.fragment.app.Fragment;

import com.example.travelingapp.activity.LoginActivity;
import com.example.travelingapp.util.SessionManager;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Chạy việc gọi mạng ở luồng nền rồi trả kết quả về luồng giao diện (Android cấm gọi mạng ở luồng chính).
// Nếu màn hình đã đóng trước khi có kết quả thì bỏ qua, không crash.
public class Net {

    public interface Ok<T> {
        void run(T result);
    }

    public interface Fail {
        void run(ApiException error);
    }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // Lỗi mặc định: hiện Toast với lời nhắn của server
    public static <T> void run(Activity a, Callable<T> work, Ok<T> ok) {
        run(a, work, ok, e -> defaultFail(a, e));
    }

    // Hết phiên / tài khoản bị khoá (401): đăng xuất và về màn đăng nhập. Lỗi khác: hiện Toast.
    public static void defaultFail(Activity a, ApiException e) {
        Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show();
        if (e.status == 401) {
            new SessionManager(a).logout();
            Intent i = new Intent(a, LoginActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            a.startActivity(i);
            a.finish();
        }
    }

    public static <T> void run(Activity a, Callable<T> work, Ok<T> ok, Fail fail) {
        run(work, result -> {
            if (!a.isFinishing() && !a.isDestroyed()) ok.run(result);
        }, error -> {
            if (!a.isFinishing() && !a.isDestroyed()) fail.run(error);
        });
    }

    // Kết quả vẫn được xử lý trên UI thread nếu cần lưu dữ liệu sau khi người dùng rời màn hình.
    public static <T> void run(Callable<T> work, Ok<T> ok, Fail fail) {
        POOL.execute(() -> {
            T result = null;
            ApiException error = null;
            try {
                result = work.call();
            } catch (ApiException e) {
                error = e;
            } catch (Exception e) {
                error = new ApiException(0, "Không kết nối được máy chủ");
            }
            final T r = result;
            final ApiException err = error;
            MAIN.post(() -> {
                if (err != null) fail.run(err);
                else ok.run(r);
            });
        });
    }

    public static <T> void run(Fragment f, Callable<T> work, Ok<T> ok) {
        run(f, work, ok, null);
    }

    // fail = null: dùng xử lý lỗi mặc định (Toast, hoặc đăng xuất khi 401)
    public static <T> void run(Fragment f, Callable<T> work, Ok<T> ok, Fail fail) {
        POOL.execute(() -> {
            T result = null;
            ApiException error = null;
            try {
                result = work.call();
            } catch (ApiException e) {
                error = e;
            } catch (Exception e) {
                error = new ApiException(0, "Không kết nối được máy chủ");
            }
            final T r = result;
            final ApiException err = error;
            MAIN.post(() -> {
                if (!f.isAdded() || f.getContext() == null) return;
                if (err == null) ok.run(r);
                else if (fail != null) fail.run(err);
                else defaultFail(f.requireActivity(), err);
            });
        });
    }
}
