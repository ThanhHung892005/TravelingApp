package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.LoginActivity;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.AuthUtil;
import com.example.travelingapp.util.SessionManager;

// Tab Profile: xem Gmail, sửa tên, đăng xuất.
public class ProfileFragment extends Fragment {

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_profile, container, false);

        final SessionManager session = new SessionManager(requireContext());
        final DatabaseHelper db = new DatabaseHelper(requireContext());
        final int userId = session.getUserId();

        TextView tvEmail = view.findViewById(R.id.tvEmail);
        final EditText edName = view.findViewById(R.id.edName);

        // Điền thông tin hiện tại từ SQLite
        User u = db.getUser(userId);
        if (u != null) {
            tvEmail.setText("Gmail: " + u.email);
            edName.setText(u.name);
        }

        // Lưu thay đổi (chỉ tên; Gmail là tên đăng nhập nên không sửa)
        view.findViewById(R.id.btnSave).setOnClickListener(v -> {
            String name = edName.getText().toString().trim();
            if (!AuthUtil.isValidName(name)) {
                edName.setError(getString(R.string.login_err_name));
                return;
            }
            db.updateName(userId, name);
            session.saveLogin(userId, name);     // cập nhật tên đang lưu trong phiên
            Toast.makeText(requireContext(), "Đã lưu hồ sơ", Toast.LENGTH_SHORT).show();
        });

        view.findViewById(R.id.btnLogout).setOnClickListener(v -> {
            session.logout();
            Intent i = new Intent(getActivity(), LoginActivity.class);
            // Xoá hết các màn hình cũ để Back không quay lại được
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        });
        return view;
    }
}
