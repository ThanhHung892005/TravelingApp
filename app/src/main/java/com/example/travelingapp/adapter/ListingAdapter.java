package com.example.travelingapp.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;

// Adapter tuỳ biến cho ListView (xem DemoListViewNangCao.pdf).
// Dùng chung cho tab Search và tab Favorites.
public class ListingAdapter extends BaseAdapter {

    private final Context context;
    private final DatabaseHelper db;
    private final int userId;
    private ArrayList<Listing> data = new ArrayList<>();

    public ListingAdapter(Context context, DatabaseHelper db, int userId) {
        this.context = context;
        this.db = db;
        this.userId = userId;
    }

    // Đổi dữ liệu và vẽ lại danh sách
    public void setData(ArrayList<Listing> newData) {
        data = newData;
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
        TextView tvInfo = convertView.findViewById(R.id.tvInfo);
        TextView tvPrice = convertView.findViewById(R.id.tvPrice);
        final ImageButton btnHeart = convertView.findViewById(R.id.btnHeart);

        tvName.setText(l.name);
        tvRating.setText(context.getString(R.string.listing_rating, String.valueOf(l.rating)));
        tvInfo.setText(context.getString(R.string.listing_info, l.bedrooms, ViText.type(l.type)));
        tvPrice.setText(context.getString(R.string.listing_price, l.price));

        // Tìm ảnh trong drawable theo tên; không có thì dùng ảnh mặc định
        int resId = context.getResources().getIdentifier(l.image, "drawable", context.getPackageName());
        img.setImageResource(resId != 0 ? resId : android.R.drawable.ic_menu_gallery);

        // Biểu tượng tim: sáng nếu đã yêu thích
        setHeart(btnHeart, db.isFavorite(userId, l.id));
        btnHeart.setOnClickListener(v -> {
            boolean nowFav = db.toggleFavorite(userId, l.id);
            setHeart(btnHeart, nowFav);
        });
        return convertView;
    }

    private void setHeart(ImageButton btn, boolean fav) {
        btn.setImageResource(fav ? R.drawable.ic_heart_on
                                 : R.drawable.ic_heart_off);
    }
}
