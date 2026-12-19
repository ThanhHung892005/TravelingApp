package com.example.travelingapp.fragment;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.MainActivity;

// Bảng Hộp thư nhỏ nổi từ đáy màn hình (không phủ kín): bấm bong bóng chat thì mở, bấm ra ngoài thì đóng
public class InboxSheetFragment extends DialogFragment {

    private static final int FRAME_ID = 0x7f0ab001;   // id cho khung chứa InboxFragment

    @NonNull @Override public Dialog onCreateDialog(@Nullable Bundle state) {
        Dialog dialog = super.onCreateDialog(state);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dialog;
    }

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent, @Nullable Bundle state) {
        FrameLayout frame = new FrameLayout(requireContext());
        frame.setId(FRAME_ID);
        frame.setBackgroundResource(R.drawable.bg_sheet_top);
        frame.setClipToOutline(true);
        if (state == null) {
            getChildFragmentManager().beginTransaction().replace(FRAME_ID, new InboxFragment()).commit();
        }
        return frame;
    }

    @Override public void onStart() {
        super.onStart();
        Window window = getDialog() == null ? null : getDialog().getWindow();
        if (window == null) return;
        // Cao khoảng 65% màn hình, dính đáy; phần trên vẫn thấy màn phía sau (làm tối nhẹ)
        int height = (int) (requireContext().getResources().getDisplayMetrics().heightPixels * 0.65f);
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, height);
        window.setGravity(android.view.Gravity.BOTTOM);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0.35f);
    }

    @Override public void onDismiss(@NonNull android.content.DialogInterface dialog) {
        super.onDismiss(dialog);
        // Đóng bảng: cập nhật lại số tin chưa đọc trên bong bóng
        if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).refreshBadges();
    }
}
