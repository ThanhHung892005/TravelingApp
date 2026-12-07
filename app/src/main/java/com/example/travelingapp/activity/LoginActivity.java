package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.os.CancellationSignal;
import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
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
import com.example.travelingapp.util.PasswordUtil;
import com.example.travelingapp.util.RoleUtil;
import com.example.travelingapp.util.SessionManager;

import java.util.Random;

// Đăng ký / Đăng nhập trên cùng 1 màn hình (xem LoginSharePreference.pdf).
//
// Luồng ĐĂNG KÝ : nhập Gmail + tên + mật khẩu -> kiểm tra -> hộp thoại OTP -> tạo tài khoản -> vào app
// Luồng ĐĂNG NHẬP: nhập Gmail + mật khẩu -> kiểm tra -> so khớp trong DB -> vào app
public class LoginActivity extends AppCompatActivity {

    private EditText edEmail, edName, edPassword, edConfirm;
    private TextView tvTitle, tvSwitch, tvForgot;
    private boolean isRegisterMode = false;  // true: Đăng ký, false: Đăng nhập (mặc định là đăng nhập)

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
        edConfirm = findViewById(R.id.edConfirm);
        tvSwitch = findViewById(R.id.tvSwitch);
        tvForgot = findViewById(R.id.tvForgot);

        updateMode();

        // Chuyển qua lại giữa Đăng ký và Đăng nhập
        tvSwitch.setOnClickListener(v -> {
            isRegisterMode = !isRegisterMode;
            updateMode();
        });

        findViewById(R.id.btnContinue).setOnClickListener(v -> submit());

        // Đăng nhập Google
        findViewById(R.id.btnGoogle).setOnClickListener(v -> signInWithGoogle());

        tvForgot.setOnClickListener(v -> showForgotDialog());

    }

    // Đổi chữ và ẩn/hiện ô "tên" theo chế độ; xoá lỗi cũ để không còn dấu chấm than đỏ.
    private void updateMode() {
        tvTitle.setText(isRegisterMode ? R.string.create_an_account : R.string.login_title_login);
        edName.setVisibility(isRegisterMode ? View.VISIBLE : View.GONE);
        tvForgot.setVisibility(isRegisterMode ? View.GONE : View.VISIBLE);   // "Quên mật khẩu?" chỉ ở chế độ đăng nhập
        edConfirm.setVisibility(isRegisterMode ? View.VISIBLE : View.GONE);   // chỉ đăng ký mới nhập lại mật khẩu
        tvSwitch.setText(isRegisterMode ? R.string.login_switch_to_login
                                        : R.string.login_switch_to_register);
        edEmail.setError(null);
        edName.setError(null);
        edPassword.setError(null);
        edConfirm.setError(null);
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
        // Đăng ký: mật khẩu nhập lại phải giống mật khẩu ở trên
        if (isRegisterMode && !password.equals(edConfirm.getText().toString())) {
            showError(edConfirm, R.string.login_err_confirm);
            return;
        }

        if (isRegisterMode) {
            // 2a) Đăng ký: báo trùng Gmail sớm, rồi mới gửi OTP
            if (db.isEmailRegistered(email)) {
                showError(edEmail, R.string.login_err_email_exists);
                return;
            }
            showOtpDialog(email, () -> createAccount(email, name, password));
        } else {
            // 2b) Đăng nhập: DatabaseHelper băm mật khẩu rồi so với giá trị đã lưu
            User u = db.login(email, password);
            if (u == null) {
                Toast.makeText(this, R.string.login_err_wrong, Toast.LENGTH_SHORT).show();
                return;
            }
            if (u.locked) {   // tài khoản bị Admin khoá
                Toast.makeText(this, R.string.login_err_locked, Toast.LENGTH_LONG).show();
                return;
            }
            session.saveLogin(u.id, u.name);
            goHome();
        }
    }

    // OTP mô phỏng: không có email thật được gửi, mã được hiện bằng Toast thay cho hộp thư.
    // Xác thực đúng mã thì chạy onSuccess (đăng ký / quên mật khẩu / đăng nhập mạng xã hội dùng chung).
    private void showOtpDialog(final String email, final Runnable onSuccess) {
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
            onSuccess.run();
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

    // ----- Đăng nhập Google THẬT (Credential Manager) -----
    // Google trả về email + tên đã được xác thực, nên không cần OTP.
    // App không có server, nên chỉ tin thông tin Google trả về rồi tạo/đăng nhập tài khoản SQLite.
    private void signInWithGoogle() {
        GetSignInWithGoogleOption option = new GetSignInWithGoogleOption.Builder(
                getString(R.string.google_web_client_id)).build();
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(option).build();

        CredentialManager.create(this).getCredentialAsync(this, request,
                new CancellationSignal(), ContextCompat.getMainExecutor(this),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse result) {
                        Credential c = result.getCredential();
                        if (c instanceof CustomCredential && GoogleIdTokenCredential
                                .TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) {
                            GoogleIdTokenCredential g = GoogleIdTokenCredential.createFrom(c.getData());
                            String email = AuthUtil.normalizeEmail(g.getId());
                            if (!AuthUtil.isValidEmail(email)) {
                                Toast.makeText(LoginActivity.this, R.string.google_no_email,
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            String name = g.getDisplayName();
                            if (name == null || !AuthUtil.isValidName(name)) {
                                name = email.substring(0, email.indexOf('@'));
                            }
                            if (name.length() > 50) name = name.substring(0, 50);
                            finishSocialLogin(email, name.trim());
                        }
                    }

                    @Override
                    public void onError(GetCredentialException e) {
                        // Người dùng bấm huỷ cũng vào đây; chỉ hiện câu ngắn gọn, không hiện tên lớp lỗi
                        Toast.makeText(LoginActivity.this, R.string.google_failed,
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void finishSocialLogin(String email, String name) {
        User u = db.getUserByEmail(email);
        if (u == null) {
            // Tài khoản mạng xã hội không có mật khẩu: đặt mật khẩu ngẫu nhiên
            // (muốn đăng nhập bằng mật khẩu thì dùng "Quên mật khẩu?")
            long id = db.registerUser(email, name, PasswordUtil.newSalt());
            if (id == -1) return;
            db.insertNotification((int) id, "Chào mừng đến với Traveling",
                    "Tài khoản của bạn đã sẵn sàng. Hãy thử đặt phòng!");
            session.saveLogin((int) id, name);
        } else {
            if (u.locked) {
                Toast.makeText(this, R.string.login_err_locked, Toast.LENGTH_LONG).show();
                return;
            }
            session.saveLogin(u.id, u.name);
        }
        goHome();
    }

    // ----- Quên mật khẩu: nhập Gmail -> OTP -> đặt mật khẩu mới -----
    private void showForgotDialog() {
        View view = getLayoutInflater().inflate(R.layout.dialog_forgot, null);
        final EditText edForgotEmail = view.findViewById(R.id.edForgotEmail);
        edForgotEmail.setText(edEmail.getText().toString().trim());   // điền sẵn nếu đã gõ Gmail

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.forgot_title)
                .setView(view)
                .setPositiveButton(R.string.otp_confirm, null)
                .setNegativeButton(R.string.otp_cancel, null)
                .create();
        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            final String email = AuthUtil.normalizeEmail(edForgotEmail.getText().toString());
            if (!AuthUtil.isValidEmail(email)) {
                edForgotEmail.setError(getString(R.string.login_err_email));
                return;
            }
            if (!db.isEmailRegistered(email)) {
                edForgotEmail.setError(getString(R.string.login_err_email_not_found));
                return;
            }
            dialog.dismiss();
            showOtpDialog(email, () -> showResetDialog(email));
        });
    }

    private void showResetDialog(final String email) {
        View view = getLayoutInflater().inflate(R.layout.dialog_reset, null);
        final EditText edNew = view.findViewById(R.id.edNewPassword);
        final EditText edNewConfirm = view.findViewById(R.id.edNewConfirm);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.reset_title)
                .setView(view)
                .setCancelable(false)
                .setPositiveButton(R.string.otp_confirm, null)
                .setNegativeButton(R.string.otp_cancel, null)
                .create();
        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String newPass = edNew.getText().toString();
            if (!AuthUtil.isValidPassword(newPass)) {
                edNew.setError(getString(R.string.login_err_password));
                return;
            }
            if (!newPass.equals(edNewConfirm.getText().toString())) {
                edNewConfirm.setError(getString(R.string.login_err_confirm));
                return;
            }
            db.updatePassword(email, newPass);
            dialog.dismiss();
            Toast.makeText(this, R.string.reset_done, Toast.LENGTH_LONG).show();
            edEmail.setText(email);
            edPassword.setText("");
        });
    }

    // Admin vào màn quản trị riêng; Khách và Chủ nhà vào MainActivity (xem RoleUtil)
    private void goHome() {
        User me = db.getUser(session.getUserId());
        int tab = getIntent().getIntExtra(com.example.travelingapp.util.Constants.EXTRA_OPEN_TAB, 0);
        Intent destination = me == null ? new Intent(this, MainActivity.class) : RoleUtil.sessionHome(this, me, tab);
        startActivity(destination.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }
}
