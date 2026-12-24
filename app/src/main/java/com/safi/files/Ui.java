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
    static final int BLUE = Color.rgb(61, 101, 145);
    private static final int LINE = Color.rgb(219, 226, 238), MUTED = Color.rgb(138, 147, 166);
    /** تدرجات هادئة: أعلى ثم أسفل، أو يمينًا ثم يسارًا. */
    static final int[] SKY = {0xFF6F96C4, 0xFF416A98}, PEACH = {0xFFF7BD7C, 0xFFE8975A},
            ROSE = {0xFFE79AC0, 0xFFD06A99}, DROP = {0xFF4A6F9E, 0xFF8A6A9C};

    static GradientDrawable fade(View v, int[] colors, GradientDrawable.Orientation way, int radius) {
        GradientDrawable d = new GradientDrawable(way, colors);
        d.setCornerRadius(dp(v, radius));
        return d;
    }

    /** خلفية الصفحة، وشريط الحالة بلونها. */
    static void paper(Activity a, View page) {
        page.setBackground(new Paper(a.getResources().getDisplayMetrics().density));
        a.getWindow().setStatusBarColor(0xFFEEF4FB);
        a.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    }

    /** تدرج «drop» على العنوان: من الداكن يمينًا إلى البنفسجي يسارًا. */
    static void gradientText(TextView t) {
        t.addOnLayoutChangeListener((v, l, top, r, b, ol, ot, or, ob) -> paintTitle(t));
        t.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) { t.post(() -> paintTitle(t)); }
        });
    }

    private static void paintTitle(TextView t) {
        if (t.getLayout() == null || t.length() == 0) return;
        float left = t.getLayout().getLineLeft(0), right = t.getLayout().getLineRight(0);
        t.getPaint().setShader(new android.graphics.LinearGradient(left, 0, Math.max(right, left + 1), 0,
                new int[]{0xFF8A5B8C, 0xFF4A6B98, 0xFF2E3040}, new float[]{0f, .6f, 1f},
                android.graphics.Shader.TileMode.CLAMP));
        t.invalidate();
    }

    /** زر إجراء: أيقونة تحتها اسمها، ويتقاسم الأزرار عرض الشريط. */
    static TextView action(Activity a, int picture, String label, int[] colors, Runnable click) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextSize(11);
        t.setSingleLine(true);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setCompoundDrawablesWithIntrinsicBounds(0, picture, 0, 0);
        t.setPadding(0, dp(t, 8), 0, dp(t, 6));
        t.setBackground(fade(t, colors, GradientDrawable.Orientation.TOP_BOTTOM, 14));
        t.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(t, 3), dp(t, 4), dp(t, 3), dp(t, 4));
        t.setLayoutParams(p);
        return t;
    }

    /** مربع التحديد في كل الصفحات: أخضر بصح أبيض. */
    static void tick(android.widget.CheckBox box) {
        box.setButtonDrawable(R.drawable.box_tick_paper);
        box.setButtonTintList(null);
    }

    /** بطاقة بيضاء لصف في القائمة، بهامش حولها. */
    static void card(View row) {
        GradientDrawable white = box(row, 0xE6FFFFFF, 20, Color.WHITE);
        row.setBackground(new android.graphics.drawable.InsetDrawable(white,
                dp(row, 10), dp(row, 4), dp(row, 10), dp(row, 4)));
        row.setPadding(dp(row, 18), dp(row, 12), dp(row, 18), dp(row, 12));
    }
    private static final String[][] NAV = {{"VID", "الفيديو"}, {"IMG", "الصور"}, {"AUDIO", "الصوتيات"}, {"NUM", "الأرقام"}, {"MORE", "المزيد"}};
    private static final int[] ICONS = {R.drawable.nav_vid, R.drawable.nav_img, R.drawable.nav_audio, R.drawable.nav_num, R.drawable.nav_more};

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
        t.setTextColor(on ? BLUE : Color.DKGRAY);
        t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setBackground(box(t, on ? 0xFFE5EEFA : Color.WHITE, 18, on ? 0xFFE5EEFA : LINE));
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
        t.setTextColor(Color.WHITE);
        t.setBackground(fade(t, SKY, GradientDrawable.Orientation.TOP_BOTTOM, 24));
        t.setPadding(dp(t, 12), dp(t, 12), dp(t, 12), dp(t, 12));
        t.setOnClickListener(v -> a.startActivity(new android.content.Intent(a, ArchiveActivity.class)));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(t, 12), dp(t, 4), dp(t, 12), dp(t, 2));
        t.setLayoutParams(p);
        count(t);
        return t;
    }

    static void count(TextView bar) {
        int n = Archive.count(android.os.Environment.getExternalStorageDirectory());
        bar.setText("حذف • استيراد • تصدير" + (n > 0 ? "  (" + n + ")" : ""));
    }

    /** مفتاح من خيارين: الكل | المكررة. */
    static LinearLayout segment(Activity a, String first, String second, boolean secondOn, Consumer<Boolean> pick) {
        LinearLayout bar = new LinearLayout(a);
        bar.setBackground(box(bar, 0xE6FFFFFF, 22, Color.WHITE));
        bar.setPadding(dp(bar, 4), dp(bar, 4), dp(bar, 4), dp(bar, 4));
        for (int k = 0; k < 2; k++) {
            boolean second_ = k == 1;
            TextView t = text(a, second_ ? second : first, 16);
            t.setGravity(Gravity.CENTER);
            if (second_ == secondOn) {
                t.setTextColor(Color.WHITE);
                t.setBackground(fade(t, DROP, GradientDrawable.Orientation.LEFT_RIGHT, 18));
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
        GradientDrawable white = new GradientDrawable();
        white.setColor(0xF2FFFFFF);
        float round = dp(bar, 24);
        white.setCornerRadii(new float[]{round, round, round, round, 0, 0, 0, 0});
        bar.setBackground(white);
        bar.setElevation(dp(bar, 8));
        bar.setPadding(0, dp(bar, 8), 0, dp(bar, 10));
        for (int k = 0; k < NAV.length; k++) {
            String key = NAV[k][0];
            boolean on = key.equals(current);
            TextView t = text(a, NAV[k][1], 14);
            t.setGravity(Gravity.CENTER);
            int color = on ? BLUE : MUTED;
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
