package com.example.travelingapp.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;

import androidx.appcompat.widget.AppCompatEditText;

/** One accessible numeric editor with six visually separated code cells. */
public final class VerificationCodeInput extends AppCompatEditText {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public VerificationCodeInput(Context context) {
        super(context);
        setInputType(InputType.TYPE_CLASS_NUMBER);
        setSingleLine(true);
        setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        setSaveEnabled(false);
        setBackground(null);
        setPadding(0, 0, 0, 0);
        setCursorVisible(false);
        setContentDescription("6-digit verification code");
        setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    }

    @Override protected void onDraw(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float gap = 5 * density;
        float cell = (getWidth() - gap * 5) / 6;
        if (cell <= 0) return;
        float inset = density;
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(Math.min(cell * 0.6f, getTextSize()));
        float baseline = (getHeight() - paint.ascent() - paint.descent()) / 2;
        CharSequence value = getText();
        int digits = TextUtils.isEmpty(value) ? 0 : value.length();
        int selected = Math.min(Math.max(getSelectionStart(), 0), 5);
        for (int index = 0; index < 6; index++) {
            float left = index * (cell + gap);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xfff7fbfc);
            canvas.drawRoundRect(left + inset, inset, left + cell - inset,
                    getHeight() - inset, 9 * density, 9 * density, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(density);
            paint.setColor(hasFocus() && selected == index ? SpecScreen.TEAL : 0xffb9d3d8);
            canvas.drawRoundRect(left + inset, inset, left + cell - inset,
                    getHeight() - inset, 9 * density, 9 * density, paint);
            if (index < digits) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(SpecScreen.INK);
                canvas.drawText(value, index, index + 1, left + cell / 2, baseline, paint);
            }
        }
    }

    @Override protected void onSelectionChanged(int start, int end) {
        super.onSelectionChanged(start, end);
        invalidate();
    }
}
