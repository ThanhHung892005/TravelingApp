package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.AuthUtil;
import com.example.travelingapp.util.SessionManager;

import java.util.Random;

// Đăng ký / Đăng nhập trên cùng 1 màn hình (xem LoginSharePreference.pdf).
//
// Luồng ĐĂNG KÝ : nhập Gmail + tên + mật khẩu -> kiểm tra -> hộp thoại OTP -> tạo tài khoản -> vào app
// Luồng ĐĂNG NHẬP: nhập Gmail + mật khẩu -> kiểm tra -> so khớp trong DB -> vào app
public class LoginActivity extends AppCompatActivity {

    private EditText edEmail, edName, edPassword;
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
        edEmail = findViewById(R.id.edEmail);
        edName = findViewById(R.id.edName);
        edPassword = findViewById(R.id.edPassword);
        tvSwitch = findViewById(R.id.tvSwitch);

        updateMode();

        // Chuyển qua lại giữa Đăng ký và Đăng nhập
        tvSwitch.setOnClickListener(v -> {
            isRegisterMode = !isRegisterMode;
            updateMode();
        });

        findViewById(R.id.btnContinue).setOnClickListener(v -> submit());

        // Nút mạng xã hội chỉ là giao diện (đăng nhập thật cần SDK ngoài môn học)
        View.OnClickListener notSupported = v ->
                Toast.makeText(this, R.string.login_not_supported, Toast.LENGTH_SHORT).show();
        findViewById(R.id.btnApple).setOnClickListener(notSupported);
        findViewById(R.id.btnFacebook).setOnClickListener(notSupported);
        findViewById(R.id.btnGoogle).setOnClickListener(notSupported);
    }

    // Đổi chữ và ẩn/hiện ô "tên" theo chế độ; xoá lỗi cũ để không còn dấu chấm than đỏ.
    private void updateMode() {
        tvTitle.setText(isRegisterMode ? R.string.create_an_account : R.string.login_title_login);
        edName.setVisibility(isRegisterMode ? View.VISIBLE : View.GONE);
        tvSwitch.setText(isRegisterMode ? R.string.login_switch_to_login
                                        : R.string.login_switch_to_register);
        edEmail.setError(null);
        edName.setError(null);
        edPassword.setError(null);
    }

    // Hiện lỗi ngay trên ô nhập (dấu chấm than + nội dung) và đưa con trỏ về ô đó.
    private void showError(EditText field, int messageRes) {
        field.setError(getString(messageRes));
        field.requestFocus();
    }

    private void submit() {
        String email = AuthUtil.normalizeEmail(edEmail.getText().toString());
        String name = edName.getText().toString().trim();
        String password = edPassword.getText().toString();

        // 1) Kiểm tra dữ liệu nhập, lỗi ở ô nào hiện ở ô đó
        if (!AuthUtil.isValidEmail(email)) {
            showError(edEmail, R.string.login_err_email);
            return;
        }
        if (isRegisterMode && !AuthUtil.isValidName(name)) {
            showError(edName, R.string.login_err_name);
            return;
        }
        if (!AuthUtil.isValidPassword(password)) {
            showError(edPassword, R.string.login_err_password);
            return;
        }

        if (isRegisterMode) {
            // 2a) Đăng ký: báo trùng SĐT sớm, rồi mới gửi OTP
            if (db.isEmailRegistered(email)) {
                showError(edEmail, R.string.login_err_email_exists);
                return;
            }
            showOtpDialog(email, name, password);
        } else {
            // 2b) Đăng nhập: DatabaseHelper băm mật khẩu rồi so với giá trị đã lưu
            User u = db.login(email, password);
            if (u == null) {
                Toast.makeText(this, R.string.login_err_wrong, Toast.LENGTH_SHORT).show();
                return;
            }
            session.saveLogin(u.id, u.name);
            goHome();
        }
    }

    // OTP mô phỏng: không có email thật được gửi, mã được hiện bằng Toast thay cho hộp thư.
    private void showOtpDialog(final String email, final String name, final String password) {
        final String otp = AuthUtil.newOtp(new Random());
        Toast.makeText(this, getString(R.string.otp_toast, otp), Toast.LENGTH_LONG).show();

        View view = getLayoutInflater().inflate(R.layout.dialog_otp, null);
        ((TextView) view.findViewById(R.id.tvOtpMessage))
                .setText(getString(R.string.otp_message, email));
        final EditText edOtp = view.findViewById(R.id.edOtp);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.otp_title)
                .setView(view)
                .setPositiveButton(R.string.otp_confirm, null)   // gán sự kiện ở dưới
                .setNegativeButton(R.string.otp_cancel, null)
                .create();
        dialog.show();

        // Gán click SAU khi show() để khi nhập sai hộp thoại không tự đóng.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!otp.equals(edOtp.getText().toString().trim())) {
                edOtp.setError(getString(R.string.otp_wrong));
                return;
            }
            dialog.dismiss();
            createAccount(email, name, password);
        });
    }

    // Bước cuối của đăng ký: ghi vào DB, lưu phiên rồi vào màn chính.
    private void createAccount(String email, String name, String password) {
        long id = db.registerUser(email, name, password);
        if (id == -1) {   // hiếm gặp: email vừa bị đăng ký trong lúc nhập OTP
            showError(edEmail, R.string.login_err_email_exists);
            return;
        }
        db.insertNotification((int) id, "Chào mừng đến với Traveling",
                "Tài khoản của bạn đã sẵn sàng. Hãy thử đặt phòng!");
        session.saveLogin((int) id, name);
        goHome();
    }

    private void goHome() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }
}
