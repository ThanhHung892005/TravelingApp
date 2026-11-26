package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.SessionManager;

// Đăng ký / Đăng nhập trên cùng 1 màn hình (xem LoginSharePreference.pdf).
public class LoginActivity extends AppCompatActivity {

    private EditText edPhone, edName, edPassword;
    private Button btnContinue;
    private TextView tvTitle, tvSwitch;
    private boolean isRegisterMode = true;   // true: Đăng ký, false: Đăng nhập

    private DatabaseHelper db;
    private SessionManager session;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        db = new DatabaseHelper(this);
        session = new SessionManager(this);

        tvTitle = findViewById(R.id.tvTitle);
        edPhone = findViewById(R.id.edPhone);
        edName = findViewById(R.id.edName);
        edPassword = findViewById(R.id.edPassword);
        btnContinue = findViewById(R.id.btnContinue);
        tvSwitch = findViewById(R.id.tvSwitch);

        updateMode();

        // Chuyển qua lại giữa Đăng ký và Đăng nhập
        tvSwitch.setOnClickListener(v -> {
            isRegisterMode = !isRegisterMode;
            updateMode();
        });

        btnContinue.setOnClickListener(v -> submit());

        // Nút mạng xã hội chỉ là giao diện (đăng nhập thật cần SDK ngoài môn học)
        View.OnClickListener notSupported = v ->
                Toast.makeText(this, "Chưa hỗ trợ", Toast.LENGTH_SHORT).show();
        findViewById(R.id.btnApple).setOnClickListener(notSupported);
        findViewById(R.id.btnFacebook).setOnClickListener(notSupported);
        findViewById(R.id.btnGoogle).setOnClickListener(notSupported);
    }

    private void updateMode() {
        tvTitle.setText(isRegisterMode ? "Create an account" : "Log in");
        edName.setVisibility(isRegisterMode ? android.view.View.VISIBLE : android.view.View.GONE);
        tvSwitch.setText(isRegisterMode ? "Already had an account? Log in"
                                        : "No account? Create one");
    }

    private void submit() {
        String phone = edPhone.getText().toString().trim();
        String name = edName.getText().toString().trim();
        String password = edPassword.getText().toString();

        // Kiểm tra dữ liệu nhập
        if (!phone.matches("\\d{9,11}")) {
            Toast.makeText(this, "SĐT phải gồm 9-11 chữ số", Toast.LENGTH_SHORT).show();
            return;
        }
        if (password.length() < 4) {
            Toast.makeText(this, "Mật khẩu tối thiểu 4 ký tự", Toast.LENGTH_SHORT).show();
            return;
        }

        if (isRegisterMode) {
            if (name.isEmpty()) {
                Toast.makeText(this, "Nhập tên của bạn", Toast.LENGTH_SHORT).show();
                return;
            }
            long id = db.registerUser(phone, name, password);
            if (id == -1) {
                Toast.makeText(this, "SĐT đã được đăng ký", Toast.LENGTH_SHORT).show();
                return;
            }
            // TODO (tuỳ chọn): màn hình OTP mô phỏng - hiện mã cố định bằng Toast
            session.saveLogin((int) id, name);
            goHome();
        } else {
            User u = db.login(phone, password);
            if (u == null) {
                Toast.makeText(this, "Sai SĐT hoặc mật khẩu", Toast.LENGTH_SHORT).show();
                return;
            }
            session.saveLogin(u.id, u.name);
            goHome();
        }
    }

    private void goHome() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }
}
