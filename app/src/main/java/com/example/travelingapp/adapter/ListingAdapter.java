package com.example.travelingapp.adapter;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import com.example.travelingapp.util.Images;
import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;
import java.util.HashSet;

// Adapter tuỳ biến cho ListView (xem DemoListViewNangCao.pdf).
// Dùng chung cho tab Search và tab Favorites.
public class ListingAdapter extends BaseAdapter {

    private final Activity context;
    private final ApiClient api;
    private ArrayList<Listing> data = new ArrayList<>();
    private HashSet<Integer> favorites = new HashSet<>();   // id các chỗ ở đã thích (tải 1 lần, không hỏi từng dòng)

    public ListingAdapter(Activity context, ApiClient api) {
        this.context = context;
        this.api = api;
    }

    // Đổi dữ liệu và vẽ lại danh sách
    public void setData(ArrayList<Listing> newData, HashSet<Integer> favoriteIds) {
        data = newData;
        favorites = favoriteIds;
        notifyDataSetChanged();
    }

    @Override public int getCount() { return data.size(); }
    @Override public Object getItem(int position) { return data.get(position); }
    @Override public long getItemId(int position) { return data.get(position).id; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(context).inflate(R.layout.item_listing, parent, false);
        }
        final Listing l = data.get(position);

        ImageView img = convertView.findViewById(R.id.imgListing);
        TextView tvName = convertView.findViewById(R.id.tvName);
        TextView tvRating = convertView.findViewById(R.id.tvRating);
        TextView tvType = convertView.findViewById(R.id.tvType);
        TextView tvLocation = convertView.findViewById(R.id.tvLocation);
        TextView tvBedrooms = convertView.findViewById(R.id.tvBedrooms);
        TextView tvGuests = convertView.findViewById(R.id.tvGuests);
        TextView tvPrice = convertView.findViewById(R.id.tvPrice);
        final ImageButton btnHeart = convertView.findViewById(R.id.btnHeart);

        tvName.setText(l.name);
        // Chưa ai chấm (0) thì ghi "Mới", đừng hiện 0.0 như bị chấm rất tệ
        tvRating.setText(l.rating > 0 ? context.getString(R.string.listing_rating, String.valueOf(l.rating))
                : context.getString(R.string.listing_new));
        tvType.setText(ViText.type(l.type));
        tvLocation.setText(context.getString(R.string.listing_location, ViText.location(l.location)));
        tvBedrooms.setText(context.getString(R.string.listing_bedrooms, l.bedrooms));
        tvGuests.setText(context.getString(R.string.listing_guests, l.guestsMax));
        tvPrice.setText(com.example.travelingapp.util.PricingUtil.money(l.price));

        // Tìm ảnh trong drawable theo tên; không có thì dùng ảnh mặc định
        Images.show(img, l.image);

        // Biểu tượng tim: sáng nếu đã yêu thích
        setHeart(btnHeart, favorites.contains(l.id));
        btnHeart.setOnClickListener(v -> {
            // Đổi ngay trên màn hình cho mượt, rồi báo server; lỗi thì trả lại như cũ
            final boolean wasFav = favorites.contains(l.id);
            if (wasFav) favorites.remove(l.id); else favorites.add(l.id);
            setHeart(btnHeart, !wasFav);
            Anim.pop(btnHeart);
            Net.run(context, () -> api.toggleFavorite(l.id), nowFav -> onToggled(l, nowFav),
                    e -> {
                        if (wasFav) favorites.add(l.id); else favorites.remove(l.id);
                        notifyDataSetChanged();
                        Net.defaultFail(context, e);
                    });
        });
        return convertView;
    }

    // Tab Yêu thích ghi đè để bỏ thẻ khỏi danh sách
    protected void onToggled(Listing l, boolean nowFavorite) { }

    private void setHeart(ImageButton btn, boolean fav) {
        btn.setImageResource(fav ? R.drawable.ic_heart_on
                                 : R.drawable.ic_heart_off);
    }
}
