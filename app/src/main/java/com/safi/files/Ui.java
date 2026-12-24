package com.safi.files;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;

/** عناصر الواجهة المشتركة بين الشاشتين. */
final class Ui {
    static final int GREEN = Color.rgb(106, 159, 53);   // عشبي
    static final int PINK = Color.rgb(228, 103, 155);
    static final int ORANGE = Color.rgb(240, 138, 36);
    private static final String[][] NAV = {{"VID", "الفيديو"}, {"IMG", "الصور"}, {"NUM", "الأرقام"}, {"PDF", "PDF"}, {"MORE", "المزيد"}};
    private static final int[] ICONS = {R.drawable.nav_vid, R.drawable.nav_img, R.drawable.nav_num, R.drawable.nav_pdf, R.drawable.nav_more};

    static final String ZERO = "0 بايت • فارغ";

    /** يلوّن «0 بايت» بالأحمر. */
    static CharSequence red(CharSequence text) {
        int at = text.toString().indexOf(ZERO);
        if (at < 0) return text;
        android.text.SpannableString s = new android.text.SpannableString(text);
        s.setSpan(new android.text.style.ForegroundColorSpan(Color.rgb(211, 47, 47)), at, at + ZERO.length(), 0);
        s.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), at, at + ZERO.length(), 0);
        return s;
    }

    static int dp(View v, int n) { return Math.round(n * v.getResources().getDisplayMetrics().density); }

    static GradientDrawable box(View v, int fill, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(v, radius));
        if (stroke != 0) d.setStroke(dp(v, 1), stroke);
        return d;
    }

    static TextView text(Activity a, String s, int sp) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.rgb(30, 30, 30));
        t.setPadding(dp(t, 10), dp(t, 8), dp(t, 10), dp(t, 8));
        return t;
    }

    static TextView chip(Activity a, String s, boolean on, Runnable click) {
        TextView t = text(a, s, 14);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(on ? ORANGE : Color.DKGRAY);
        t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setBackground(box(t, Color.WHITE, 18, on ? ORANGE : Color.LTGRAY));
        t.setPadding(dp(t, 14), dp(t, 6), dp(t, 14), dp(t, 6));
        t.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(dp(t, 3), dp(t, 4), dp(t, 3), dp(t, 4));
        t.setLayoutParams(p);
        return t;
    }

    /** شريط الأرشيف البارز أعلى الصفحات. */
    static TextView archiveBar(Activity a) {
        TextView t = text(a, "", 16);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.BLACK);
        t.setBackground(box(t, Color.rgb(214, 214, 214), 0, Color.rgb(90, 90, 90)));
        t.setPadding(dp(t, 12), dp(t, 12), dp(t, 12), dp(t, 12));
        t.setOnClickListener(v -> a.startActivity(new android.content.Intent(a, ArchiveActivity.class)));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(t, 12), dp(t, 2), dp(t, 12), dp(t, 8));
        t.setLayoutParams(p);
        count(t);
        return t;
    }

    static void count(TextView bar) {
        int n = Archive.count(android.os.Environment.getExternalStorageDirectory());
        bar.setText("أرشيف • حذف • استيراد • تصدير" + (n > 0 ? "  (" + n + ")" : ""));
    }

    /** مفتاح من خيارين: الكل | المكررة. */
    static LinearLayout segment(Activity a, String first, String second, boolean secondOn, Consumer<Boolean> pick) {
        LinearLayout bar = new LinearLayout(a);
        bar.setBackground(box(bar, Color.rgb(238, 240, 242), 14, 0));
        bar.setPadding(dp(bar, 4), dp(bar, 4), dp(bar, 4), dp(bar, 4));
        for (int k = 0; k < 2; k++) {
            boolean second_ = k == 1;
            TextView t = text(a, second_ ? second : first, 16);
            t.setGravity(Gravity.CENTER);
            if (second_ == secondOn) {
                t.setTextColor(Color.WHITE);
                t.setBackground(box(t, GREEN, 11, 0));
            }
            t.setOnClickListener(v -> pick.accept(second_));
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(bar, 12), 0, dp(bar, 12), dp(bar, 4));
        bar.setLayoutParams(p);
        return bar;
    }

    static LinearLayout nav(Activity a, String current, Consumer<String> go) {
        LinearLayout bar = new LinearLayout(a);
        bar.setPadding(0, dp(bar, 6), 0, dp(bar, 8));
        for (int k = 0; k < NAV.length; k++) {
            String key = NAV[k][0];
            boolean on = key.equals(current);
            TextView t = text(a, NAV[k][1], 14);
            t.setGravity(Gravity.CENTER);
            int color = on ? GREEN : Color.GRAY;
            t.setTextColor(color);
            if (on) t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setCompoundDrawablesWithIntrinsicBounds(0, ICONS[k], 0, 0);
            t.setCompoundDrawableTintList(ColorStateList.valueOf(color));
            t.setPadding(0, 0, 0, 0);
            t.setOnClickListener(v -> go.accept(key));
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return bar;
    }
}
