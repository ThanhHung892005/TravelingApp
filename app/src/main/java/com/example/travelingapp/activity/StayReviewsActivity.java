package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RatingBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.ViText;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Locale;

public class StayReviewsActivity extends AppCompatActivity {
    private static final int STAR_COLOR = 0xFFF1B931;
    private static final int TRACK_COLOR = 0xFFCFD5DC;

    private final ArrayList<Review> reviews = new ArrayList<>();
    private final ReviewAdapter adapter = new ReviewAdapter();
    private View header;
    private int listingId;

    public static Intent open(Context context, int listingId) {
        return new Intent(context, StayReviewsActivity.class).putExtra(Constants.EXTRA_LISTING_ID, listingId);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_stay_reviews);
        findViewById(R.id.btnBack).setOnClickListener(view -> finish());
        ((TextView) findViewById(R.id.stayDetailsTitle)).setText(R.string.reviews);
        listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);

        ListView list = findViewById(R.id.stayReviewList);
        header = getLayoutInflater().inflate(R.layout.header_stay_reviews, list, false);
        list.addHeaderView(header, null, false);
        list.setAdapter(adapter);
        header.findViewById(R.id.stayReviewRetry).setOnClickListener(view -> loadReviews());
        loadReviews();
    }

    private void loadReviews() {
        setStatus(R.string.detail_loading, false);
        Net.run(this, () -> {
            try (ApiClient api = new ApiClient(this)) {
                return api.getReviews(listingId);
            }
        }, loaded -> {
            reviews.clear();
            reviews.addAll(loaded);
            showSummary();
            adapter.notifyDataSetChanged();
        }, error -> setStatus(R.string.stay_review_error, true));
    }

    private void setStatus(int message, boolean retry) {
        TextView status = header.findViewById(R.id.stayReviewStatus);
        status.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) status.setText(message);
        header.findViewById(R.id.stayReviewRetry).setVisibility(retry ? View.VISIBLE : View.GONE);
    }

    private void showSummary() {
        TextView count = header.findViewById(R.id.stayReviewCount);
        count.setText(getString(R.string.detail_review_count, reviews.size()));
        if (reviews.isEmpty()) {
            header.findViewById(R.id.stayReviewSummary).setVisibility(View.GONE);
            setStatus(R.string.detail_no_reviews, false);
            return;
        }

        int[] distribution = new int[6];
        int totalStars = 0;
        int rated = 0;
        for (Review review : reviews) {
            if (review.rating < 1 || review.rating > 5) continue;
            distribution[review.rating]++;
            totalStars += review.rating;
            rated++;
        }
        if (rated == 0) {
            header.findViewById(R.id.stayReviewSummary).setVisibility(View.GONE);
            setStatus(0, false);
            return;
        }

        double average = (double) totalStars / rated;
        String score = ViText.rating(average) + "/5";
        ((TextView) header.findViewById(R.id.stayReviewAverage)).setText(score);
        setStars(header.findViewById(R.id.stayReviewAverageStars), (float) average);

        LinearLayout chart = header.findViewById(R.id.stayReviewDistribution);
        chart.removeAllViews();
        for (int stars = 5; stars >= 1; stars--) {
            chart.addView(distributionRow(stars, distribution[stars], rated), -1, dp(22));
        }
        header.findViewById(R.id.stayReviewSummary).setVisibility(View.VISIBLE);
        setStatus(0, false);
    }

    private LinearLayout distributionRow(int stars, int count, int total) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setContentDescription(getString(R.string.stay_review_distribution, stars, count));

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressDrawable(getDrawable(R.drawable.bg_stay_review_bar));
        bar.setMax(total);
        bar.setProgress(count);
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(bar, new LinearLayout.LayoutParams(0, dp(6), 1f));

        TextView label = new TextView(this);
        label.setText(String.valueOf(stars));
        label.setTextSize(12);
        label.setTextColor(getColor(R.color.tv_hint));
        label.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(label, new LinearLayout.LayoutParams(dp(16), -2));
        return row;
    }

    private void setStars(RatingBar rating, float value) {
        rating.setProgressTintList(ColorStateList.valueOf(STAR_COLOR));
        rating.setSecondaryProgressTintList(ColorStateList.valueOf(TRACK_COLOR));
        rating.setProgressBackgroundTintList(ColorStateList.valueOf(TRACK_COLOR));
        rating.setRating(value);
    }

    private String reviewDate(String createdAt) {
        if (createdAt == null || createdAt.length() < 10) return "";
        String day = createdAt.substring(0, 10);
        try {
            long days = ChronoUnit.DAYS.between(LocalDate.parse(day), LocalDate.now());
            if (days == 0) return getString(R.string.stay_review_today);
            if (days > 0 && days < 7) return getString(R.string.stay_review_days_ago, days);
            return DateUtil.display(day);
        } catch (DateTimeParseException ignored) {
            return "";
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class ReviewAdapter extends BaseAdapter {
        @Override public int getCount() { return reviews.size(); }

        @Override public Review getItem(int position) { return reviews.get(position); }

        @Override public long getItemId(int position) { return getItem(position).id; }

        @Override public boolean isEnabled(int position) { return false; }

        @Override public boolean areAllItemsEnabled() { return false; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView == null ? getLayoutInflater().inflate(R.layout.item_stay_review, parent, false)
                    : convertView;
            Review review = getItem(position);
            String name = review.userName == null ? "" : review.userName.trim();
            if (name.isEmpty()) name = getString(R.string.stay_review_guest);
            String initial = new String(Character.toChars(name.codePointAt(0))).toUpperCase(Locale.ROOT);
            ((TextView) row.findViewById(R.id.stayReviewAvatar)).setText(initial);
            ((TextView) row.findViewById(R.id.stayReviewAuthor)).setText(name);

            TextView date = row.findViewById(R.id.stayReviewDate);
            String dateLabel = reviewDate(review.createdAt);
            date.setText(dateLabel);
            date.setVisibility(dateLabel.isEmpty() ? View.GONE : View.VISIBLE);

            RatingBar rating = row.findViewById(R.id.stayReviewStars);
            boolean validRating = review.rating >= 1 && review.rating <= 5;
            rating.setVisibility(validRating ? View.VISIBLE : View.GONE);
            if (validRating) {
                setStars(rating, review.rating);
                rating.setContentDescription(getString(R.string.detail_review_stars, review.rating));
            }

            TextView content = row.findViewById(R.id.stayReviewContent);
            content.setText(review.content);
            content.setVisibility(review.content == null || review.content.trim().isEmpty() ? View.GONE : View.VISIBLE);
            return row;
        }
    }
}
