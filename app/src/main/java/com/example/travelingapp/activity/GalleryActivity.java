package com.example.travelingapp.activity;

import com.example.travelingapp.R;

import android.content.Context;
import android.os.Bundle;
import android.content.res.Resources;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;

import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.view.SpecScreen;

import java.util.LinkedHashSet;
import java.util.Set;

public class GalleryActivity extends AppCompatActivity {
    private String[] photos;
    private String stayName;
    private int position;
    private int firstThumbnail;
    private boolean viewer;

    public static String[] photoNames(Context context, Listing listing) {
        Set<String> names = new LinkedHashSet<>();
        if (listing == null) return new String[0];
        addPhoto(context, names, listing.image);
        if (listing.galleryImages != null) {
            for (String name : listing.galleryImages.split(",")) addPhoto(context, names, name.trim());
        }
        return names.toArray(new String[0]);
    }

    private static void addPhoto(Context context, Set<String> photos, String name) {
        if (name != null && !name.isEmpty()
                && context.getResources().getIdentifier(name, "drawable", context.getPackageName()) != 0) {
            photos.add(name);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        photos = new String[0];
        if (state != null) {
            position = state.getInt("position");
            firstThumbnail = state.getInt("firstThumbnail");
            viewer = state.getBoolean("viewer");
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (viewer) showGrid(); else finish();
            }
        });
        showLoading();
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return db.getListing(getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1));
            }
        }, stay -> {
            photos = photoNames(this, stay);
            stayName = stay == null ? "Không có chỗ ở" : stay.name;
            if (viewer && photos.length > 0) showViewer(position); else showGrid();
        }, error -> {
            Net.defaultFail(this, error);
            if (error.status != 401) finish();
        });
    }

    private void showLoading() {
        android.widget.ProgressBar bar = new android.widget.ProgressBar(this);
        setContentView(bar);
    }

    private void showGrid() {
        viewer = false;
        SpecScreen screen = new SpecScreen(this, "Ảnh", this::finish);
        screen.heading(stayName);
        screen.paragraph(photos.length == 0 ? "Chưa có ảnh" : photos.length + (photos.length == 1 ? " photo" : " photos"));
        if (photos.length > 0) {
            GridView grid = new GridView(this);
            grid.setNumColumns(2);
            grid.setHorizontalSpacing(screen.dp(12));
            grid.setVerticalSpacing(screen.dp(12));
            grid.setAdapter(new BaseAdapter() {
                @Override public int getCount() { return photos.length; }
                @Override public String getItem(int index) { return photos[index]; }
                @Override public long getItemId(int index) { return index; }
                @Override public View getView(int index, View previous, ViewGroup parent) {
                    LinearLayout tile = previous == null ? screen.column() : (LinearLayout) previous;
                    if (previous == null) {
                        ImageView image = new ImageView(GalleryActivity.this);
                        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        image.setBackground(screen.shape(SpecScreen.PALE, 0, 12));
                        image.setClipToOutline(true);
                        tile.addView(image, -1, screen.dp(140));
                        tile.addView(screen.text("", 14, SpecScreen.MUTED, false));
                    }
                    ImageView image = (ImageView) tile.getChildAt(0);
                    showPhoto(image, getItem(index), index);
                    image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    tile.setContentDescription("Mở ảnh " + (index + 1) + " of " + stayName);
                    ((TextView) tile.getChildAt(1)).setText("Ảnh " + (index + 1));
                    return tile;
                }
            });
            grid.setOnItemClickListener((parent, view, index, id) -> {
                firstThumbnail = grid.getFirstVisiblePosition();
                showViewer(index);
            });
            screen.scroll.removeView(screen.body);
            screen.root.removeView(screen.scroll);
            screen.root.addView(screen.body, new LinearLayout.LayoutParams(-1, -2));
            screen.root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
            grid.setPadding(screen.dp(20), 0, screen.dp(20), screen.dp(12));
            grid.setSelection(firstThumbnail);
        }
        setContentView(screen.root);
    }

    private void showViewer(int index) {
        viewer = true;
        position = Math.min(index, photos.length - 1);
        SpecScreen screen = new SpecScreen(this, "Ảnh", this::showGrid);
        ViewPager2 pager = new ViewPager2(this);
        pager.setId(R.id.gallery_pager);
        pager.setBackgroundColor(0xff171e24);
        pager.setAdapter(new RecyclerView.Adapter<ViewerPhoto>() {
            @NonNull @Override public ViewerPhoto onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                ImageView image = new ImageView(parent.getContext());
                image.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                return new ViewerPhoto(image);
            }

            @Override public void onBindViewHolder(@NonNull ViewerPhoto holder, int index) {
                showPhoto(holder.image, photos[index], index);
            }

            @Override public int getItemCount() {
                return photos.length;
            }
        });
        screen.root.removeView(screen.scroll);
        screen.root.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView count = screen.text("", 16, SpecScreen.INK, true);
        count.setGravity(Gravity.CENTER);
        count.setPadding(0, screen.dp(12), 0, screen.dp(12));
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        screen.root.addView(count, -1, -2);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int index) {
                position = index;
                count.setText((index + 1) + "/" + photos.length);
            }
        });
        pager.setCurrentItem(position, false);
        count.setText((position + 1) + "/" + photos.length);
        setContentView(screen.root);
    }

    private void showPhoto(ImageView image, String drawable, int index) {
        String label = stayName + " · Ảnh " + (index + 1);
        image.setOnClickListener(null);
        image.setClickable(false);
        image.setContentDescription(label);
        try {
            int resId = getResources().getIdentifier(drawable, "drawable", getPackageName());
            if (resId == 0) throw new Resources.NotFoundException();
            image.setImageResource(resId);
        } catch (Resources.NotFoundException error) {
            image.setImageResource(android.R.drawable.ic_menu_gallery);
            image.setContentDescription(label + " không tải được. Chạm để thử lại.");
            image.setOnClickListener(view -> showPhoto(image, drawable, index));
        }
    }

    private static final class ViewerPhoto extends RecyclerView.ViewHolder {
        final ImageView image;

        ViewerPhoto(ImageView image) {
            super(image);
            this.image = image;
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("position", position);
        state.putInt("firstThumbnail", firstThumbnail);
        state.putBoolean("viewer", viewer);
        super.onSaveInstanceState(state);
    }
}
