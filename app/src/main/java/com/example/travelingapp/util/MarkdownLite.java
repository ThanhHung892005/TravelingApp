package com.example.travelingapp.util;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Hiển thị markdown đơn giản trong chat: **đậm**, *nghiêng*, "- " thành "• ", bỏ dấu # đầu dòng.
public class MarkdownLite {

    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*");
    private static final Pattern ITALIC = Pattern.compile("(?<![\\*\\w])\\*(?!\\s)([^*\\n]+?)\\*(?![\\*\\w])");

    // Bỏ dấu markdown, giữ chữ (dùng cho bản xem trước và đọc màn hình)
    public static String toPlain(String text) {
        return clean(text).replaceAll("\\*\\*(.+?)\\*\\*", "$1")
                .replaceAll("(?<![\\*\\w])\\*(?!\\s)([^*\\n]+?)\\*(?![\\*\\w])", "$1");
    }

    // Chữ có định dạng: đậm, nghiêng
    public static CharSequence toSpannable(String text) {
        SpannableStringBuilder out = new SpannableStringBuilder(clean(text));
        apply(out, BOLD, Typeface.BOLD);
        apply(out, ITALIC, Typeface.ITALIC);
        return out;
    }

    // Đổi gạch đầu dòng, bỏ dấu # tiêu đề
    private static String clean(String text) {
        if (text == null) return "";
        return text.replaceAll("(?m)^\\s*#{1,6}\\s+", "").replaceAll("(?m)^(\\s*)[-*]\\s+", "$1• ");
    }

    // Tìm cặp dấu, xoá dấu, rồi gán kiểu cho phần chữ ở giữa (lặp lại vì mỗi lần xoá làm lệch vị trí)
    private static void apply(SpannableStringBuilder s, Pattern pattern, int style) {
        Matcher m = pattern.matcher(s);
        while (m.find()) {
            int mark = style == Typeface.BOLD ? 2 : 1;
            s.delete(m.end() - mark, m.end());
            s.delete(m.start(), m.start() + mark);
            s.setSpan(new StyleSpan(style), m.start(), m.end() - 2 * mark, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            m = pattern.matcher(s);
        }
    }
}
