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
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.AuthUtil;
import com.example.travelingapp.util.RoleUtil;
import com.example.travelingapp.util.SessionManager;

// Đăng ký / Đăng nhập trên cùng 1 màn hình (xem LoginSharePreference.pdf).
//
// Luồng ĐĂNG KÝ : nhập Gmail + tên + mật khẩu -> kiểm tra -> hộp thoại OTP -> tạo tài khoản -> vào app
// Luồng ĐĂNG NHẬP: nhập Gmail + mật khẩu -> kiểm tra -> so khớp trong DB -> vào app
public class LoginActivity extends AppCompatActivity {

    private EditText edEmail, edName, edPassword, edConfirm;
    private TextView tvTitle, tvSwitch, tvForgot;
    private boolean isRegisterMode = false;  // true: Đăng ký, false: Đăng nhập (mặc định là đăng nhập)

    private ApiClient api;
    private SessionManager session;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        api = new ApiClient(this);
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

        // 1) Kiểm tra nhanh dữ liệu nhập ở máy (server kiểm tra lại), lỗi ở ô nào hiện ở ô đó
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
            // 2a) Đăng ký: xin server gửi OTP (trùng Gmail thì server báo ngay), rồi mới hiện hộp thoại
            Net.run(this, () -> api.sendOtp(email, "REGISTER"),
                    devOtp -> showOtpDialog(email, devOtp, (otp, dialog, edOtp) ->
                            Net.run(this, () -> api.register(email, name, password, otp),
                                    u -> {
                                        dialog.dismiss();
                                        goHome(u);
                                    },
                                    e -> edOtp.setError(e.getMessage()))),
                    e -> {
                        if (e.status == 409) showError(edEmail, R.string.login_err_email_exists);
                        else Net.defaultFail(this, e);
                    });
        } else {
            // 2b) Đăng nhập: server băm mật khẩu và so khớp, trả token
            Net.run(this, () -> api.login(email, password), this::goHome, e -> {
                int msg = e.status == 401 ? R.string.login_err_wrong : 0;
                if (msg != 0) Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                else Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();   // gồm "tài khoản bị khoá"
            });
        }
    }

    // Xử lý mã người dùng nhập trong hộp thoại OTP
    private interface OtpConfirm {
        void confirm(String otp, AlertDialog dialog, EditText edOtp);
    }

    // OTP do server sinh và kiểm tra. Chưa có email/SMS thật: server trả mã (chế độ dev) để hiện bằng Toast.
    private void showOtpDialog(final String email, String devOtp, final OtpConfirm handler) {
        if (!devOtp.isEmpty()) {
            Toast.makeText(this, getString(R.string.otp_toast, devOtp), Toast.LENGTH_LONG).show();
        }

        View view = getLayoutInflater().inflate(R.layout.dialog_otp, null);
        ((TextView) view.findViewById(R.id.tvOtpMessage))
                .setText(getString(devOtp.isEmpty() ? R.string.otp_message_server : R.string.otp_message, email));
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
            String code = edOtp.getText().toString().trim();
            if (code.isEmpty()) {
                edOtp.setError(getString(R.string.otp_wrong));
                return;
            }
            handler.confirm(code, dialog, edOtp);
        });
    }

    // ----- Đăng nhập Google THẬT (Credential Manager) -----
    // Gửi ID token cho server; server xác minh với Google (khi đặt GOOGLE_CLIENT_ID) rồi tạo/đăng nhập tài khoản.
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
                            String name = g.getDisplayName() == null ? "" : g.getDisplayName();
                            String idToken = g.getIdToken();
                            Net.run(LoginActivity.this, () -> api.googleLogin(idToken, email, name),
                                    LoginActivity.this::goHome);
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
            Net.run(this, () -> api.sendOtp(email, "RESET"), devOtp -> {
                dialog.dismiss();
                // Server kiểm tra mã OTP cùng lúc đặt mật khẩu mới, nên ở đây chỉ nhận mã rồi sang bước sau
                showOtpDialog(email, devOtp, (otp, otpDialog, edOtp) -> {
                    otpDialog.dismiss();
                    showResetDialog(email, otp);
                });
            }, e -> {
                if (e.status == 404) edForgotEmail.setError(getString(R.string.login_err_email_not_found));
                else Net.defaultFail(this, e);
            });
        });
    }

    private void showResetDialog(final String email, final String otp) {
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
            Net.run(this, () -> {
                api.resetPassword(email, otp, newPass);
                return true;
            }, ok -> {
                dialog.dismiss();
                Toast.makeText(this, R.string.reset_done, Toast.LENGTH_LONG).show();
                edEmail.setText(email);
                edPassword.setText("");
            }, e -> edNew.setError(e.getMessage()));   // vd. mã OTP sai/hết hạn
        });
    }

    // Admin vào màn quản trị riêng; Khách và Chủ nhà vào MainActivity (xem RoleUtil)
    private void goHome(User u) {
        int tab = getIntent().getIntExtra(com.example.travelingapp.util.Constants.EXTRA_OPEN_TAB, 0);
        Intent home = RoleUtil.sessionHome(this, u, tab)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        String paymentReference = getIntent().getStringExtra(VnpayPaymentActivity.REFERENCE);
        if (paymentReference == null) {
            startActivity(home);
        } else {
            startActivities(new Intent[]{home, VnpayPaymentActivity.open(this, paymentReference, false)});
        }
        finish();
    }
}
