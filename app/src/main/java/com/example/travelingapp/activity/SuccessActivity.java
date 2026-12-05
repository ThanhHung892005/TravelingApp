package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PricingUtil;

import java.io.FileOutputStream;

// Màn "Thanh toán thành công!": hiện mã tham chiếu, lưu biên lai vào Internal Storage
// (xem Chương 5 + DemoLesson5.pdf).
public class SuccessActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_success);
        Anim.pop(findViewById(R.id.imgSuccess));
        int[] rows = {R.id.tvRef, R.id.tvTime, R.id.tvMethod, R.id.tvAmount, R.id.btnReceipt, R.id.btnViewBooking};
        for (int i = 0; i < rows.length; i++) Anim.riseIn(findViewById(rows[i]), i + 3);

        final String ref = getIntent().getStringExtra(Constants.EXTRA_REF);
        final double amount = getIntent().getDoubleExtra(Constants.EXTRA_AMOUNT, 0);

        ((TextView) findViewById(R.id.tvRef)).setText(getString(R.string.success_ref, ref));
        ((TextView) findViewById(R.id.tvTime)).setText(getString(R.string.success_time, DateUtil.nowText()));
        ((TextView) findViewById(R.id.tvMethod)).setText(getString(R.string.success_method));
        ((TextView) findViewById(R.id.tvAmount)).setText(getString(R.string.success_amount, PricingUtil.money(amount)));

        // Biên lai: ghi file .txt (tạo PDF thật nằm ngoài nội dung môn học)
        findViewById(R.id.btnReceipt).setOnClickListener(v -> {
            String content = "BIÊN LAI\nMã: " + ref + "\nSố tiền: " + PricingUtil.money(amount)
                    + "\nThời gian: " + DateUtil.nowText();
            try {
                FileOutputStream fos = openFileOutput("receipt_" + ref + ".txt", Context.MODE_PRIVATE);
                fos.write(content.getBytes());
                fos.close();
                Toast.makeText(this, getString(R.string.receipt_saved), Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, getString(R.string.receipt_error), Toast.LENGTH_SHORT).show();
            }
        });

        // "Xem đơn đặt": về MainActivity và mở tab Bookings (vị trí 2)
        findViewById(R.id.btnViewBooking).setOnClickListener(v -> {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra(Constants.EXTRA_OPEN_TAB, 2);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        });
    }
}
