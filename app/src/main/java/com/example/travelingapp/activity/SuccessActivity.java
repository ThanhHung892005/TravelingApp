package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PricingUtil;

import java.io.FileOutputStream;

// Màn "Payment success!": hiện mã tham chiếu, lưu biên lai vào Internal Storage
// (xem Chương 5 + DemoLesson5.pdf).
public class SuccessActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_success);

        final String ref = getIntent().getStringExtra(Constants.EXTRA_REF);
        final double amount = getIntent().getDoubleExtra(Constants.EXTRA_AMOUNT, 0);

        ((TextView) findViewById(R.id.tvRef)).setText("Ref number: " + ref);
        ((TextView) findViewById(R.id.tvTime)).setText("Time: " + DateUtil.nowText());
        ((TextView) findViewById(R.id.tvMethod)).setText("Payment method: Credit card (demo)");
        ((TextView) findViewById(R.id.tvAmount)).setText("Amount: " + PricingUtil.money(amount));

        // Biên lai: ghi file .txt (tạo PDF thật nằm ngoài nội dung môn học)
        findViewById(R.id.btnReceipt).setOnClickListener(v -> {
            String content = "RECEIPT\nRef: " + ref + "\nAmount: " + PricingUtil.money(amount)
                    + "\nTime: " + DateUtil.nowText();
            try {
                FileOutputStream fos = openFileOutput("receipt_" + ref + ".txt", Context.MODE_PRIVATE);
                fos.write(content.getBytes());
                fos.close();
                Toast.makeText(this, "Đã lưu biên lai", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Lỗi lưu biên lai", Toast.LENGTH_SHORT).show();
            }
        });

        // "View booking": về MainActivity và mở tab Bookings (vị trí 2)
        findViewById(R.id.btnViewBooking).setOnClickListener(v -> {
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra(Constants.EXTRA_OPEN_TAB, 2);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
        });
    }
}
