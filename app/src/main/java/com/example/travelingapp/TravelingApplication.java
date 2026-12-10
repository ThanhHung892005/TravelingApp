package com.example.travelingapp;

import android.app.Application;

import com.example.travelingapp.util.CurrencyPrefs;

// Chạy đầu tiên khi mở app: nạp tiền tệ hiển thị.
public class TravelingApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CurrencyPrefs.load(this);
    }
}
