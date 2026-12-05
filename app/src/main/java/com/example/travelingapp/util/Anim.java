package com.example.travelingapp.util;

import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

// Vài hiệu ứng nhỏ dùng chung (ViewPropertyAnimator)
public final class Anim {

    private Anim() { }

    // Phóng to rồi nảy về: dùng cho nút tim, dấu tích thành công
    public static void pop(View v) {
        v.setScaleX(0.6f);
        v.setScaleY(0.6f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(380)
                .setInterpolator(new OvershootInterpolator(3f)).start();
    }

    // Trượt lên + hiện dần; index càng lớn thì vào càng trễ
    public static void riseIn(View v, int index) {
        float dp = v.getResources().getDisplayMetrics().density;
        v.setAlpha(0f);
        v.setTranslationY(24 * dp);
        v.animate().alpha(1f).translationY(0f).setDuration(450)
                .setStartDelay(index * 70L).setInterpolator(new DecelerateInterpolator(2f)).start();
    }
}
