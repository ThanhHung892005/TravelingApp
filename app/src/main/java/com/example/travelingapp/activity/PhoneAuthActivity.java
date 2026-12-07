package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DemoOtp;
import com.example.travelingapp.util.DemoPhoneNumber;
import com.example.travelingapp.util.ProfileFields;
import com.example.travelingapp.util.RoleUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.example.travelingapp.view.VerificationCodeInput;
import com.google.android.material.button.MaterialButton;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PhoneAuthActivity extends AppCompatActivity {
    public static final String REGISTER = "register";

    public static final class Flow extends ViewModel {
        final DemoOtp otp = new DemoOtp();
        final MutableLiveData<OpenResult> result = new MutableLiveData<>();
        private final ExecutorService reader = Executors.newSingleThreadExecutor();
        String number = "";
        String entered = "";
        String feedback;
        boolean registering;
        boolean openingProfile;
        DemoOtp.Challenge challenge;

        void openProfile(Context context, DemoOtp.Challenge verified) {
            if (openingProfile || !verified.verified() || challenge != verified) return;
            openingProfile = true;
            Context app = context.getApplicationContext();
            reader.execute(() -> {
                User user = null;
                try (DatabaseHelper db = new DatabaseHelper(app)) {
                    user = db.getUser(db.openVerifiedDemoProfile(verified.number));
                } catch (SQLiteException ignored) {
                    // Leave the verified demo challenge on screen for a local retry.
                }
                result.postValue(new OpenResult(user));
            });
        }

        @Override protected void onCleared() { reader.shutdownNow(); }
    }

    private static final class OpenResult {
        final User user;
        boolean handled;

        OpenResult(User user) { this.user = user; }
    }

    private Flow flow;
    private CountDownTimer timer;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SessionManager session = new SessionManager(this);
        if (session.isLoggedIn()) {
            try (DatabaseHelper db = new DatabaseHelper(this)) {
                User user = db.getUser(session.getUserId());
                if (user != null && !user.locked) {
                    route(user);
                    return;
                }
            }
            session.logout();
        }
        flow = new ViewModelProvider(this).get(Flow.class);
        if (state == null) flow.registering = getIntent().getBooleanExtra(REGISTER, false);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (flow.openingProfile) return;
                if (flow.challenge != null) {
                    flow.challenge = null;
                    flow.entered = "";
                    flow.feedback = null;
                    showPhone();
                } else if (flow.registering) {
                    flow.registering = false;
                    showPhone();
                } else finish();
            }
        });
        if (flow.challenge == null) showPhone(); else showVerification();
        flow.result.observe(this, result -> {
            if (result.handled) return;
            result.handled = true;
            flow.openingProfile = false;
            User user = result.user;
            if (user == null || user.locked) {
                if (flow.challenge != null && flow.challenge.verified()) {
                    flow.feedback = "This demo session could not be opened. Try again or use Gmail.";
                    showVerification();
                }
                return;
            }
            new SessionManager(this).saveLogin(user.id, user.name);
            route(user);
        });
    }

    private void showPhone() {
        stopTimer();
        SpecScreen screen = new SpecScreen(this, flow.registering ? "Create an account" : "Log in",
                () -> getOnBackPressedDispatcher().onBackPressed());
        screen.heading(flow.registering ? "Create an account" : "Welcome back");
        screen.paragraph("Try the local demo with +1 202 555 0101. No SMS is sent.");
        TextView label = screen.text("Mobile number", 14, SpecScreen.INK, true);
        label.setLabelFor(201);
        screen.body.addView(label);
        LinearLayout phone = new LinearLayout(this);
        phone.setGravity(Gravity.CENTER_VERTICAL);
        TextView prefix = screen.text("+1", 16, SpecScreen.TEAL, true);
        prefix.setGravity(Gravity.CENTER);
        prefix.setContentDescription("Country code plus one");
        phone.addView(prefix, screen.dp(48), -2);
        EditText number = new EditText(this);
        number.setId(201);
        number.setHint("202 555 0101");
        number.setInputType(InputType.TYPE_CLASS_PHONE);
        number.setSingleLine(true);
        number.setSaveEnabled(false);
        number.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        number.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        number.setMinHeight(screen.dp(52));
        number.setText(flow.number);
        phone.addView(number, new LinearLayout.LayoutParams(0, -2, 1));
        screen.body.addView(phone);
        TextView feedback = feedback(screen);

        MaterialButton next = screen.action("Continue", null, true);
        Runnable update = () -> {
            flow.number = number.getText().toString();
            prefix.setVisibility(flow.number.startsWith("+") ? View.GONE : View.VISIBLE);
            String normalized = DemoPhoneNumber.normalize(flow.number);
            next.setEnabled(DemoPhoneNumber.SAMPLE.equals(normalized));
            feedback.setText(normalized != null && !next.isEnabled()
                    ? "Use the sample number shown above." : "");
        };
        watch(number, update);
        update.run();
        next.setOnClickListener(view -> {
            DemoOtp.Purpose purpose = flow.registering ? DemoOtp.Purpose.REGISTER : DemoOtp.Purpose.LOGIN;
            long now = SystemClock.elapsedRealtime();
            DemoOtp.Challenge challenge = flow.otp.begin(DemoPhoneNumber.normalize(flow.number), purpose, now);
            if (challenge == null) {
                feedback.setText(flow.otp.resendWait(now) > 0
                        ? "Please wait " + seconds(flow.otp.resendWait(now)) + " s before requesting another code."
                        : "Use the sample number shown above.");
                return;
            }
            flow.challenge = challenge;
            flow.entered = "";
            flow.feedback = null;
            showVerification();
        });
        screen.body.addView(screen.button(flow.registering ? "Log in" : "Create an account", () -> {
            flow.registering = !flow.registering;
            showPhone();
        }, false));
        screen.body.addView(screen.button("Use Gmail", () ->
                startActivity(new Intent(this, LoginActivity.class).putExtra(Constants.EXTRA_OPEN_TAB,
                        getIntent().getIntExtra(Constants.EXTRA_OPEN_TAB, 0))), false));
        setContentView(screen.root);
    }

    private void showVerification() {
        stopTimer();
        DemoOtp.Challenge challenge = flow.challenge;
        SpecScreen screen = new SpecScreen(this, "Verification", () -> getOnBackPressedDispatcher().onBackPressed());
        screen.heading("Verify your number");
        screen.paragraph("Enter the 6-digit code for " + ProfileFields.maskedMobile(challenge.number) + ".");
        screen.body.addView(screen.button("Edit number", () -> getOnBackPressedDispatcher().onBackPressed(), false));
        VerificationCodeInput code = new VerificationCodeInput(this);
        code.setText(flow.entered);
        code.setTextSize(25);
        screen.body.addView(code, -1, screen.dp(54));
        if (!challenge.verified()) screen.card("Demo verification code", challenge.demoCode);
        TextView feedback = feedback(screen);
        MaterialButton verify = screen.action("Verify", null, true);
        MaterialButton resend = screen.button("Resend code", () -> {
            DemoOtp.Challenge renewed = flow.otp.resend(challenge, SystemClock.elapsedRealtime());
            if (renewed == null) return;
            flow.challenge = renewed;
            flow.entered = "";
            flow.feedback = null;
            showVerification();
        }, false);
        screen.body.addView(resend);
        Runnable refresh = () -> refreshVerification(challenge, code, feedback, verify, resend);
        verify.setOnClickListener(view -> {
            if (flow.openingProfile || flow.challenge != challenge) return;
            if (challenge.verified()) {
                flow.openProfile(this, challenge);
                showVerification();
                return;
            }
            DemoOtp.Result result = flow.otp.verify(challenge, code.getText().toString(), SystemClock.elapsedRealtime());
            if (result == DemoOtp.Result.VERIFIED) {
                flow.feedback = null;
                flow.openProfile(this, challenge);
                showVerification();
            } else {
                flow.feedback = result == DemoOtp.Result.WRONG_CODE ? "Incorrect code. Try again." : null;
                code.invalidate();
                refresh.run();
            }
        });
        watch(code, () -> {
            flow.entered = code.getText().toString();
            flow.feedback = null;
            refresh.run();
        });
        refresh.run();
        timer = new CountDownTimer(Math.max(1, challenge.issuedAt + DemoOtp.TTL_MS - SystemClock.elapsedRealtime()), 1000) {
            @Override public void onTick(long left) { refresh.run(); }
            @Override public void onFinish() { refresh.run(); }
        }.start();
        setContentView(screen.root);
    }

    private void refreshVerification(DemoOtp.Challenge challenge, EditText code, TextView feedback,
                                     MaterialButton verify, MaterialButton resend) {
        long now = SystemClock.elapsedRealtime();
        boolean usable = !challenge.expired(now) && !challenge.locked() && !challenge.verified();
        code.setEnabled(usable);
        verify.setEnabled(!flow.openingProfile && (challenge.verified() || (usable && code.length() == 6)));
        verify.setText(flow.openingProfile ? "Opening your profile…" : challenge.verified() ? "Try again" : "Verify");
        long wait = flow.otp.resendWait(now);
        resend.setVisibility(challenge.verified() ? View.GONE : View.VISIBLE);
        resend.setEnabled(wait == 0);
        resend.setText(wait == 0 ? "Resend code" : "Resend in " + seconds(wait) + " s");
        String message = flow.feedback;
        if (!challenge.verified()) {
            if (challenge.expired(now)) message = "Code expired. Request a new code.";
            else if (challenge.locked()) message = "Too many attempts. Request a new code.";
        }
        feedback.setText(message == null ? "" : message);
    }

    private static long seconds(long millis) { return (millis + 999) / 1000; }

    private TextView feedback(SpecScreen screen) {
        TextView label = screen.text("", 14, SpecScreen.INK, false);
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        screen.body.addView(label);
        return label;
    }

    public static void watch(EditText field, Runnable action) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { action.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private void route(User user) {
        Intent target = RoleUtil.sessionHome(this, user, getIntent().getIntExtra(Constants.EXTRA_OPEN_TAB, 0));
        startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    private void stopTimer() {
        if (timer != null) timer.cancel();
    }

    @Override protected void onDestroy() {
        stopTimer();
        super.onDestroy();
    }
}
