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

    /** مربع الصح في ركن الصورة: الزر نفسه بحجم الإصبع، والمربع الظاهر صغير في ركنه بعيدًا قليلًا عن الحافة. */
    static void corner(android.widget.CheckBox box, int size) {
        int away = dp(box, 6), touch = size + dp(box, 20), mark = dp(box, 22);
        android.graphics.drawable.LayerDrawable face = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{
                        new android.graphics.drawable.ColorDrawable(0x6E000000),
                        box.getContext().getDrawable(R.drawable.box_small).mutate()});
        int[] sides = {size, mark};
        for (int i = 0; i < 2; i++) {
            int in = away + (size - sides[i]) / 2;
            face.setLayerSize(i, sides[i], sides[i]);
            face.setLayerGravity(i, Gravity.TOP | Gravity.RIGHT);
            face.setLayerInset(i, 0, in, in, 0);
        }
        box.setButtonDrawable((android.graphics.drawable.Drawable) null);
        box.setBackground(face);   // الخلفية تتبع حالة الصح
        box.setPadding(0, 0, 0, 0);
        box.setLayoutParams(new android.widget.FrameLayout.LayoutParams(touch, touch, Gravity.TOP | Gravity.RIGHT));
    }

    /** نافذة الاسم: يظهر مظللًا كله ومعه لوحة المفاتيح، ولمسه يظلله من جديد. */
    static void askName(android.app.AlertDialog dialog, android.widget.EditText input) {
        input.setSelectAllOnFocus(true);
        input.setOnClickListener(v -> input.selectAll());
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        input.requestFocus();
        input.selectAll();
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

    /** زر الأرشيف بجوار التحديث: الاسم، ثم الحذف والاستيراد والتصدير، ثم العدد. */
    static LinearLayout archiveButton(Activity a, LinearLayout bar) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setBackground(box(row, Color.WHITE, 20, BLUE));
        row.addView(word(a, "أرشيف"));
        for (int picture : new int[]{R.drawable.act_delete, R.drawable.act_import, R.drawable.act_export}) {
            android.widget.ImageView icon = new android.widget.ImageView(a);
            icon.setImageResource(picture);
            icon.setImageTintList(ColorStateList.valueOf(BLUE));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(row, 18), dp(row, 18));
            size.setMarginStart(dp(row, 6));
            row.addView(icon, size);
        }
        row.addView(word(a, ""));
        row.setOnClickListener(v -> a.startActivity(new android.content.Intent(a, ArchiveActivity.class)));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1.3f);
        p.setMargins(dp(row, 4), 0, dp(row, 4), 0);
        bar.addView(row, p);
        count(row);
        return row;
    }

    private static TextView word(Activity a, String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(BLUE);
        return t;
    }

    static void count(LinearLayout row) {
        int n = Archive.count(android.os.Environment.getExternalStorageDirectory());
        TextView number = (TextView) row.getChildAt(row.getChildCount() - 1);
        number.setText(n > 0 ? String.valueOf(n) : "");
        number.setPadding(dp(row, 6), 0, 0, 0);
    }

    /** زر «المكررة» بين زري التحديث: ضغطة تعرض المكرر، وأخرى ترجع الكل. */
    static TextView duplicates(Activity a, LinearLayout bar, Runnable click) {
        TextView t = new TextView(a);
        t.setText("المكررة");
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12);
        t.setSingleLine(true);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 0.65f);
        p.setMargins(dp(t, 4), 0, dp(t, 4), 0);
        bar.addView(t, 1, p);
        mark(t, false);
        return t;
    }

    static void mark(TextView t, boolean on) {
        t.setTextColor(on ? Color.WHITE : BLUE);
        t.setBackground(on ? fade(t, DROP, GradientDrawable.Orientation.LEFT_RIGHT, 20) : box(t, Color.WHITE, 20, BLUE));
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
        java.util.List<String> keys = NavPrefs.slots(a);
        boolean elsewhere = !keys.contains(current);   // صفحة ليست في الأسفل: «المزيد»
        keys.add("MORE");
        for (String key : keys) {
            boolean on = key.equals(current) || elsewhere && key.equals("MORE");
            TextView t = text(a, NavPrefs.label(key), 14);
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12.5f);   // خط الجوال الكبير كان يقطع الكلمة
            t.setSingleLine(true);
            t.setGravity(Gravity.CENTER);
            int color = on ? BLUE : MUTED;
            t.setTextColor(color);
            if (on) t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setCompoundDrawablesWithIntrinsicBounds(0,
                    key.equals("MORE") ? R.drawable.nav_more : MainActivity.icon(key), 0, 0);
            t.setCompoundDrawableTintList(ColorStateList.valueOf(color));
            t.setPadding(0, 0, 0, 0);
            t.setOnClickListener(v -> go.accept(key));
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return bar;
    }
}
