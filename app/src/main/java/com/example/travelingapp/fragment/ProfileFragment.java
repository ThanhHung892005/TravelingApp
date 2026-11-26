package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.util.Patterns;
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
import com.example.travelingapp.util.SessionManager;

// Tab Profile: xem/sửa tên và email, đăng xuất.
public class ProfileFragment extends Fragment {

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_profile, container, false);

        final SessionManager session = new SessionManager(requireContext());
        final DatabaseHelper db = new DatabaseHelper(requireContext());
        final int userId = session.getUserId();

        TextView tvPhone = view.findViewById(R.id.tvPhone);
        final EditText edName = view.findViewById(R.id.edName);
        final EditText edEmail = view.findViewById(R.id.edEmail);

        // Điền thông tin hiện tại từ SQLite
        User u = db.getUser(userId);
        if (u != null) {
            tvPhone.setText("Phone: " + u.phone);
            edName.setText(u.name);
            edEmail.setText(u.email == null ? "" : u.email);
        }

        // Lưu thay đổi
        view.findViewById(R.id.btnSave).setOnClickListener(v -> {
            String name = edName.getText().toString().trim();
            String email = edEmail.getText().toString().trim();

            if (name.isEmpty()) {
                Toast.makeText(requireContext(), "Tên không được để trống", Toast.LENGTH_SHORT).show();
                return;
            }
            // Email có thể để trống, nhưng nếu nhập thì phải đúng định dạng
            if (!email.isEmpty() && !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                Toast.makeText(requireContext(), "Email không hợp lệ", Toast.LENGTH_SHORT).show();
                return;
            }
            db.updateProfile(userId, name, email);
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
