package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.Images;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class StayDetailsActivity extends AppCompatActivity {
    private static final String EXTRA_FACILITIES = "showFacilities";

    private LinearLayout body;
    private int listingId;
    private boolean facilities;

    public static Intent openFacilities(Context context, int listingId) {
        return openDescription(context, listingId).putExtra(EXTRA_FACILITIES, true);
    }

    public static Intent openDescription(Context context, int listingId) {
        return new Intent(context, StayDetailsActivity.class).putExtra(Constants.EXTRA_LISTING_ID, listingId);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_stay_details);
        body = findViewById(R.id.stayDetailsBody);
        listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);
        facilities = getIntent().getBooleanExtra(EXTRA_FACILITIES, false);
        ((TextView) findViewById(R.id.stayDetailsTitle)).setText(
                facilities ? R.string.facilities_amp_services : R.string.description);
        findViewById(R.id.btnBack).setOnClickListener(view -> finish());
        loadStay();
    }

    private void loadStay() {
        body.removeAllViews();
        TextView status = text(getString(R.string.detail_loading), 14, R.color.tv_hint);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);
        Net.run(this, () -> {
            try (ApiClient api = new ApiClient(this)) {
                return api.getListing(listingId);
            }
        }, listing -> {
            body.removeAllViews();
            if (facilities) showFacilities(listing);
            else showDescription(listing);
        }, error -> {
            status.setText(error.status == 404 ? R.string.err_listing_not_found : R.string.detail_load_failed);
            if (error.status != 404) {
                Button retry = new Button(this);
                retry.setText(R.string.detail_retry);
                retry.setOnClickListener(view -> loadStay());
                body.addView(retry);
            }
        });
    }

    private void showFacilities(Listing listing) {
        heading(R.string.stay_facilities, 24, 0);
        LinearLayout facts = new LinearLayout(this);
        facts.setPadding(0, dp(14), 0, dp(12));
        for (String fact : new String[]{getString(R.string.checkout_guest_count, listing.guestsMax),
                getString(R.string.stay_bedrooms, listing.bedrooms),
                getString(R.string.stay_beds, listing.beds), getString(R.string.stay_baths, listing.baths)}) {
            TextView value = text(fact, 13, R.color.tv_text);
            value.setGravity(Gravity.CENTER);
            facts.addView(value, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        body.addView(facts, -1, -2);

        List<String> facilitiesList = new ArrayList<>();
        List<String> laundry = new ArrayList<>();
        List<String> bathroom = new ArrayList<>();
        for (String amenity : ViText.amenityNames(listing.amenities)) {
            String name = ViText.stripAccents(amenity).toLowerCase(Locale.ROOT);
            switch (name) {
                case "washer": case "may giat": case "iron": case "ban ui":
                case "dryer": case "free dryer - in unit": case "may say quan ao":
                    laundry.add(amenity);
                    break;
                case "bathtub": case "bon tam": case "hair dryer": case "may say toc":
                    bathroom.add(amenity);
                    break;
                default:
                    facilitiesList.add(amenity);
            }
        }

        if (facilitiesList.isEmpty() && laundry.isEmpty() && bathroom.isEmpty()) {
            body.addView(text(getString(R.string.detail_no_amenities), 14, R.color.tv_hint));
        }
        for (String amenity : facilitiesList) {
            int icon = "wifi".equalsIgnoreCase(amenity) ? R.drawable.ic_stay_wifi : R.drawable.ic_stay_check;
            addRow(ViText.amenity(amenity), icon, true);
        }
        if (!laundry.isEmpty() || !bathroom.isEmpty()) {
            heading(R.string.stay_services, 24, 22);
            showServiceGroup(R.string.stay_laundry, laundry, R.drawable.ic_stay_laundry);
            showServiceGroup(R.string.stay_bathroom, bathroom, R.drawable.ic_stay_bath);
        }
    }

    private void showServiceGroup(int title, List<String> items, int icon) {
        if (items.isEmpty()) return;
        heading(title, 15, 16);
        for (String item : items) {
            String label = "Free dryer - In unit".equalsIgnoreCase(item)
                    ? getString(R.string.stay_free_dryer) : ViText.amenity(item);
            addRow(label, icon, true);
        }
    }

    private void showDescription(Listing listing) {
        String[] photos = GalleryActivity.photoNames(this, listing);
        if (photos.length > 0) {
            ImageView photo = new ImageView(this);
            photo.setBackgroundResource(R.drawable.bg_confirm_stay);
            photo.setClipToOutline(true);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setContentDescription(getString(R.string.detail_open_gallery));
            Images.show(photo, photos[photos.length > 1 ? 1 : 0]);
            photo.setOnClickListener(view -> startActivity(new Intent(this, GalleryActivity.class)
                    .putExtra(Constants.EXTRA_LISTING_ID, listing.id)));
            body.addView(photo, -1, dp(210));
        }

        String description = TextUtils.isEmpty(listing.description)
                ? getString(R.string.detail_no_description) : listing.description;
        TextView copy = text(description, 14, R.color.tv_text);
        copy.setLineSpacing(dp(4), 1f);
        addWithTopMargin(copy, photos.length > 0 ? 14 : 0);

        LinearLayout location = new LinearLayout(this);
        location.setGravity(Gravity.CENTER_VERTICAL);
        TextView address = text(listing.locality, 14, R.color.tv_text);
        address.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_stay_location, 0, 0, 0);
        address.setCompoundDrawablePadding(dp(6));
        location.addView(address, new LinearLayout.LayoutParams(0, -2, 1f));
        Button map = new Button(this, null, android.R.attr.borderlessButtonStyle);
        map.setText(R.string.view_map);
        map.setAllCaps(false);
        map.setTextSize(14);
        map.setTextColor(getColor(R.color.tv_accent));
        map.setPaintFlags(map.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        map.setOnClickListener(view -> startActivity(StayInformationActivity.open(this, listing.id, null, true)));
        location.addView(map, -2, -2);
        addWithTopMargin(location, 16);

        if (!TextUtils.isEmpty(listing.type)) {
            addRow(getString(R.string.stay_type_summary, ViText.type(listing.type)), R.drawable.ic_stay_check, false);
        }
        addRow(getString(R.string.stay_capacity_summary, listing.guestsMax), R.drawable.ic_stay_check, false);
        addRow(getString(R.string.stay_rooms_summary, listing.bedrooms, listing.beds, listing.baths),
                R.drawable.ic_stay_check, false);
    }

    private void addRow(String label, int icon, boolean divider) {
        TextView row = text(label, 15, R.color.tv_text);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(divider ? 48 : 37));
        row.setPadding(dp(4), dp(6), 0, dp(6));
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        row.setCompoundDrawablePadding(dp(9));
        body.addView(row, -1, -2);
        if (divider) {
            View line = new View(this);
            line.setBackgroundColor(getColor(R.color.tv_border));
            body.addView(line, -1, dp(1));
        }
    }

    private void heading(int title, int size, int topMargin) {
        TextView label = text(getString(title), size, R.color.tv_text);
        label.setTypeface(null, Typeface.BOLD);
        androidx.core.view.ViewCompat.setAccessibilityHeading(label, true);
        addWithTopMargin(label, topMargin);
    }

    private void addWithTopMargin(View view, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(margin);
        body.addView(view, params);
    }

    private TextView text(String value, int size, int color) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(getColor(color));
        return label;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
