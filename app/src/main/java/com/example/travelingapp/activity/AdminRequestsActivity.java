package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.HostRequest;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;

// Màn hình chính của Admin: 2 nhóm
//  - Đơn chờ duyệt : bấm 1 đơn -> xem chi tiết -> Duyệt hoặc Từ chối (bắt buộc nhập lý do)
//  - Tài khoản     : bấm 1 tài khoản -> khoá / mở khoá
public class AdminRequestsActivity extends AppCompatActivity {

    private DatabaseHelper db;
    private SessionManager session;
    private ListView lv;
    private TextView tvEmpty;
    private Button btnTabRequests, btnTabAccounts;

    private boolean showRequests = true;                 // đang xem nhóm nào
    private ArrayList<HostRequest> requests = new ArrayList<>();
    private ArrayList<User> users = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin_requests);

        db = new DatabaseHelper(this);
        session = new SessionManager(this);

        // Chỉ Admin được vào màn này (kiểm tra theo vai trò thật trong DB, không tin giao diện)
        User me = db.getUser(session.getUserId());
        if (me == null || !Constants.ROLE_ADMIN.equals(me.role)) {
            logout();
            return;
        }

        lv = findViewById(R.id.lvItems);
        tvEmpty = findViewById(R.id.tvEmpty);
        btnTabRequests = findViewById(R.id.btnTabRequests);
        btnTabAccounts = findViewById(R.id.btnTabAccounts);

        btnTabRequests.setOnClickListener(v -> { showRequests = true; loadData(); });
        btnTabAccounts.setOnClickListener(v -> { showRequests = false; loadData(); });
        findViewById(R.id.btnLogout).setOnClickListener(v -> logout());

        lv.setOnItemClickListener((parent, v, position, id) -> {
            if (showRequests) showRequestDialog(requests.get(position));
            else showLockDialog(users.get(position));
        });
        loadData();
    }

    private void loadData() {
        style(btnTabRequests, showRequests);
        style(btnTabAccounts, !showRequests);
        ArrayList<String> lines = new ArrayList<>();
        if (showRequests) {
            requests = db.getPendingRequests();
            for (HostRequest r : requests) {
                lines.add(getString(R.string.admin_req_line, r.fullName, r.phone, r.createdAt));
            }
            tvEmpty.setText(R.string.admin_no_requests);
        } else {
            users = db.getManageableUsers();
            for (User u : users) {
                lines.add(getString(R.string.account_line, u.name, ViText.role(u.role), u.email,
                        getString(u.locked ? R.string.account_locked : R.string.account_active)));
            }
            tvEmpty.setText(R.string.admin_no_accounts);
        }
        lv.setAdapter(new ArrayAdapter<>(this, R.layout.item_text_card, lines));
        tvEmpty.setVisibility(lines.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void style(Button b, boolean selected) {
        b.setBackgroundResource(selected ? R.drawable.btn_solid : R.drawable.btn_outline);
        b.setTextColor(selected ? 0xFFFFFFFF : b.getContext().getColor(R.color.tv_text));
    }

    // ----- Duyệt / từ chối đơn -----
    private void showRequestDialog(final HostRequest r) {
        String detail = getString(R.string.admin_req_detail, r.userEmail, r.fullName, r.phone,
                r.address, r.description, r.createdAt);
        new AlertDialog.Builder(this)
                .setTitle(R.string.admin_request_title)
                .setMessage(detail)
                .setPositiveButton(R.string.admin_approve, (d, w) -> {
                    boolean ok = db.approveRequest(r.id, session.getUserId());
                    Toast.makeText(this, ok ? R.string.admin_approved_done : R.string.admin_req_changed,
                            Toast.LENGTH_SHORT).show();
                    loadData();
                })
                .setNegativeButton(R.string.admin_reject, (d, w) -> showRejectDialog(r))
                .setNeutralButton(R.string.btn_close, null)
                .show();
    }

    // Từ chối: bắt buộc nhập lý do, nhập thiếu thì hộp thoại không đóng
    private void showRejectDialog(final HostRequest r) {
        final EditText edReason = new EditText(this);
        edReason.setHint(R.string.admin_reason_hint);
        edReason.setPadding(40, 30, 40, 30);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.admin_reject_title)
                .setView(edReason)
                .setPositiveButton(R.string.admin_reject, null)   // gán sự kiện sau show()
                .setNegativeButton(R.string.otp_cancel, null)
                .create();
        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String reason = edReason.getText().toString().trim();
            if (!HostUtil.isValidReason(reason)) {
                edReason.setError(getString(R.string.err_reason));
                return;
            }
            boolean ok = db.rejectRequest(r.id, session.getUserId(), reason);
            dialog.dismiss();
            Toast.makeText(this, ok ? R.string.admin_rejected_done : R.string.admin_req_changed,
                    Toast.LENGTH_SHORT).show();
            loadData();
        });
    }

    // ----- Khoá / mở khoá tài khoản -----
    private void showLockDialog(final User u) {
        final boolean willLock = !u.locked;
        new AlertDialog.Builder(this)
                .setTitle(willLock ? R.string.admin_lock_title : R.string.admin_unlock_title)
                .setMessage(getString(!willLock ? R.string.admin_unlock_msg
                        : Constants.ROLE_HOST.equals(u.role) ? R.string.admin_lock_host_msg
                        : R.string.admin_lock_msg, u.email))
                .setPositiveButton(willLock ? R.string.btn_lock : R.string.btn_unlock, (d, w) -> {
                    db.setLocked(u.id, willLock);
                    loadData();
                })
                .setNegativeButton(R.string.otp_cancel, null)
                .show();
    }

    private void logout() {
        session.logout();
        Intent i = new Intent(this, LoginActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }
}
