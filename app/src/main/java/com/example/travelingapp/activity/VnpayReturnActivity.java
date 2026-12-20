package com.example.travelingapp.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import com.example.travelingapp.util.VnpayReturnLink;

public class VnpayReturnActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent link = getIntent();
        if (Intent.ACTION_VIEW.equals(link.getAction())) {
            String reference = VnpayReturnLink.referenceFrom(link.getDataString());
            if (reference != null) {
                startActivity(VnpayPaymentActivity.open(this, reference, false).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
        }
        finish();
    }
}
