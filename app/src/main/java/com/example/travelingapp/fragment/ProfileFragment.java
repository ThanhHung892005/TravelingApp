package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.HostHomeActivity;
import com.example.travelingapp.activity.HostRequestActivity;
import com.example.travelingapp.activity.LoginActivity;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.HostRequest;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.AuthUtil;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.SessionManager;

// Tab Profile: xem Gmail, sửa tên, đăng xuất.
public class ProfileFragment extends Fragment {

    private ApiClient api;
    private TextView tvHostStatus;
    private Button btnHostAction;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_profile, container, false);

        final SessionManager session = new SessionManager(requireContext());
        api = new ApiClient(requireContext());
        tvHostStatus = view.findViewById(R.id.tvHostStatus);
        btnHostAction = view.findViewById(R.id.btnHostAction);

        TextView tvEmail = view.findViewById(R.id.tvEmail);
        final EditText edName = view.findViewById(R.id.edName);

        // Điền thông tin hiện tại từ SQLite
        Net.run(this, () -> api.getMe(), u -> {
            tvEmail.setText(getString(R.string.profile_email, u.email));
            edName.setText(u.name);
        });

        // Lưu thay đổi (chỉ tên; Gmail là tên đăng nhập nên không sửa)
        view.findViewById(R.id.btnSave).setOnClickListener(v -> {
            String name = edName.getText().toString().trim();
            if (!AuthUtil.isValidName(name)) {
                edName.setError(getString(R.string.login_err_name));
                return;
            }
            Net.run(this, () -> api.updateName(name), me -> {
                session.saveLogin(me.id, me.name);     // cập nhật tên đang lưu trong phiên
                Toast.makeText(requireContext(), getString(R.string.profile_saved), Toast.LENGTH_SHORT).show();
            });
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

    @Override
    public void onResume() {
        super.onResume();
        refreshHostSection();   // trạng thái đơn / vai trò có thể vừa đổi (Admin duyệt)
    }

    // Khu vực chủ nhà theo vai trò:
    //  Khách chưa nộp đơn -> nút đăng ký; đang chờ -> chữ "chờ duyệt"; bị từ chối -> lý do + nộp lại;
    //  Chủ nhà -> nút vào trang quản lý chỗ ở; Admin -> không hiện gì.
    private void refreshHostSection() {
        tvHostStatus.setVisibility(View.GONE);
        btnHostAction.setVisibility(View.GONE);
        // Hỏi server vai trò + đơn mới nhất trong một lần
        Net.run(this, () -> {
            User u = api.getMe();
            HostRequest r = Constants.ROLE_GUEST.equals(u.role) ? api.getLatestRequest() : null;
            return new Object[]{u, r};
        }, res -> {
            User u = (User) res[0];
            HostRequest r = (HostRequest) res[1];
            if (Constants.ROLE_HOST.equals(u.role)) {
                tvHostStatus.setText(R.string.host_status_host);
                tvHostStatus.setVisibility(View.VISIBLE);
                showAction(R.string.host_manage_btn, HostHomeActivity.class);
            } else if (Constants.ROLE_GUEST.equals(u.role)) {
                if (r != null && Constants.REQ_PENDING.equals(r.status)) {
                    tvHostStatus.setText(R.string.host_status_pending);
                    tvHostStatus.setVisibility(View.VISIBLE);
                } else if (r != null && Constants.REQ_REJECTED.equals(r.status)) {
                    tvHostStatus.setText(getString(R.string.host_status_rejected, r.reason));
                    tvHostStatus.setVisibility(View.VISIBLE);
                    showAction(R.string.host_reapply_btn, HostRequestActivity.class);
                } else {
                    showAction(R.string.host_apply_btn, HostRequestActivity.class);
                }
            }
        });
    }

    private void showAction(int textRes, final Class<?> target) {
        btnHostAction.setText(textRes);
        btnHostAction.setVisibility(View.VISIBLE);
        btnHostAction.setOnClickListener(v -> startActivity(new Intent(getActivity(), target)));
    }
}
