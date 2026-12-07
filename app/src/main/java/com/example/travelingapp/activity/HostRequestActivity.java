package com.example.travelingapp.activity;

import android.os.Bundle;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.SessionManager;

// Khách nộp đơn xin làm chủ nhà. Đơn có trạng thái PENDING, Admin sẽ duyệt hoặc từ chối.
public class HostRequestActivity extends AppCompatActivity {

    private EditText edFullName, edPhone, edAddress, edDesc;
    private CheckBox cbTerms;
    private ApiClient api;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_host_request);

        api = new ApiClient(this);

        edFullName = findViewById(R.id.edFullName);
        edPhone = findViewById(R.id.edPhone);
        edAddress = findViewById(R.id.edAddress);
        edDesc = findViewById(R.id.edDesc);
        cbTerms = findViewById(R.id.cbTerms);

        // Điền sẵn tên và số điện thoại đã có trong hồ sơ
        Net.run(this, () -> api.getMe(), u -> {
            edFullName.setText(u.name);
            edPhone.setText(u.phone);
        });

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnSubmit).setOnClickListener(v -> submit());
        findViewById(R.id.tvReadTerms).setOnClickListener(v -> showTerms());
    }

    // Hộp thoại đọc điều khoản (nội dung dài nên đặt trong ScrollView)
    private void showTerms() {
        TextView tv = new TextView(this);
        tv.setText(R.string.host_terms_body);
        tv.setTextSize(14);
        tv.setPadding(48, 24, 48, 24);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(R.string.host_terms_title)
                .setView(sv)
                .setPositiveButton(R.string.host_terms_close, null)
                .show();
    }

    private void submit() {
        String fullName = edFullName.getText().toString().trim();
        String phone = edPhone.getText().toString().trim();
        String address = edAddress.getText().toString().trim();
        String desc = edDesc.getText().toString().trim();

        // Lỗi ở ô nào hiện ở ô đó, giống màn đăng ký
        if (fullName.length() < 2 || fullName.length() > 50) {
            edFullName.setError(getString(R.string.login_err_name));
            edFullName.requestFocus();
            return;
        }
        if (!HostUtil.isValidPhone(phone)) {
            edPhone.setError(getString(R.string.err_phone));
            edPhone.requestFocus();
            return;
        }
        if (!HostUtil.isValidAddress(address)) {
            edAddress.setError(getString(R.string.err_address));
            edAddress.requestFocus();
            return;
        }
        if (!HostUtil.isValidDescription(desc)) {
            edDesc.setError(getString(R.string.err_host_desc));
            edDesc.requestFocus();
            return;
        }
        if (!cbTerms.isChecked()) {
            Toast.makeText(this, R.string.err_terms, Toast.LENGTH_SHORT).show();
            return;
        }

        // Server kiểm tra lại quyền nộp đơn (đúng vai trò, chưa có đơn chờ)
        Net.run(this, () -> {
            api.submitHostRequest(fullName, phone, address, desc);
            return true;
        }, ok -> {
            Toast.makeText(this, R.string.host_req_sent, Toast.LENGTH_LONG).show();
            finish();
        }, e -> Toast.makeText(this, e.status == 409 ? getString(R.string.host_req_cannot) : e.getMessage(),
                Toast.LENGTH_LONG).show());
    }
}
