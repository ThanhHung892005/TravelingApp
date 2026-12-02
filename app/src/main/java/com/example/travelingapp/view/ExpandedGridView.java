package com.example.travelingapp.view;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.GridView;

// GridView nằm trong ScrollView: tự giãn cao đủ để hiện hết mọi hàng (không tự cuộn riêng).
public class ExpandedGridView extends GridView {

    public ExpandedGridView(Context context) { super(context); }
    public ExpandedGridView(Context context, AttributeSet attrs) { super(context, attrs); }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Cho chiều cao tối đa rất lớn để GridView đo đủ tất cả các hàng
        int expanded = MeasureSpec.makeMeasureSpec(Integer.MAX_VALUE >> 2, MeasureSpec.AT_MOST);
        super.onMeasure(widthMeasureSpec, expanded);
    }
}
