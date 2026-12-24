package com.safi.files;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.content.res.ColorStateList;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.Consumer;

/** يفحص آخر إصدار منشور في GitHub وينزله، والتثبيت يؤكده المستخدم في شاشة أندرويد. */
final class Updater {
    private static boolean downloading;

    private static final int BLUE = 0, PEACH = 1, ROSE = 2;   // أزرق قبل، برتقالي خفيف بعد، وردي لإصدار جديد

    /** زر فيه دائرة تدور ونص: كل النتيجة تظهر داخله. */
    static final class Btn extends LinearLayout {
        private final ProgressBar spin;
        private final TextView label;
        private Runnable later;

        Btn(Activity a) {
            super(a);
            setGravity(Gravity.CENTER);
            setMinimumHeight(Ui.dp(this, 40));
            spin = new ProgressBar(a);
            addView(spin, new LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
            label = new TextView(a);
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 11.5f);   // لا يكبر مع خط الجوال فينقطع
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setSingleLine(true);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setPadding(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            addView(label);
            LayoutParams half = new LayoutParams(0, -1, 1.15f);
            half.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
            setLayoutParams(half);
        }

        void show(String text, int color, boolean spinning) {
            if (later != null) removeCallbacks(later);
            later = null;
            int ink = Color.WHITE;
            label.setCompoundDrawables(null, null, null, null);
            label.setText(text);
            label.setTextColor(ink);
            spin.setIndeterminateTintList(ColorStateList.valueOf(ink));
            spin.setVisibility(spinning ? VISIBLE : GONE);
            setBackground(Ui.fade(this, color == PEACH ? Ui.PEACH : color == ROSE ? Ui.ROSE : Ui.SKY,
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, 20));
            setEnabled(!spinning);
        }

        /** أيقونة الصفحة نفسها التي في الأسفل، بجوار الكلمة. */
        void icon(int id) {
            android.graphics.drawable.Drawable d = getContext().getDrawable(id).mutate();
            d.setBounds(0, 0, Ui.dp(this, 18), Ui.dp(this, 18));
            d.setTint(label.getCurrentTextColor());
            label.setCompoundDrawablePadding(Ui.dp(this, 6));
            label.setCompoundDrawablesRelative(d, null, null, null);
        }

        private String name;
        private int picture;

        /** اسم الصفحة وأيقونتها على زر التحديث. */
        void page(String name, int picture) {
            this.name = name;
            this.picture = picture;
            if (isEnabled()) idle();
        }

        void idle() {
            show("تحديث " + name, BLUE, false);
            icon(picture);
        }

        void then(Runnable next) { later = next; postDelayed(next, 3000); }
    }

    /** «تحديث» باسم الصفحة: reload يستدعي done عند انتهائه. و«تحديث التطبيق» في الصفحة الأولى فقط. */
    static LinearLayout bar(Activity a, String name, int picture, Consumer<Runnable> reload) {
        LinearLayout row = new LinearLayout(a);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, Ui.dp(row, 40));
        size.setMargins(Ui.dp(row, 8), 0, Ui.dp(row, 12), Ui.dp(row, 8));
        row.setLayoutParams(size);
        Btn page = new Btn(a);
        page.page(name, picture);
        page.setOnClickListener(v -> {
            page.show("جارٍ التحديث…", BLUE, true);
            long began = System.currentTimeMillis();
            reload.accept(() -> page.postDelayed(() -> {
                page.show("✓ تم التحديث", PEACH, false);
                page.then(page::idle);
            }, Math.max(0, 700 - (System.currentTimeMillis() - began))));
        });
        row.addView(page);
        return row;
    }

    private static LinearLayout.LayoutParams weighted(Btn b, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, weight);
        p.setMargins(Ui.dp(b, 3), 0, Ui.dp(b, 3), 0);
        return p;
    }

    static Btn pageButton(LinearLayout bar) { return (Btn) bar.getChildAt(0); }

    /** «تحديث التطبيق» في صفحة المكان رقم 1، حين تكون صفحة مستقلة. */
    static void atFirst(Activity a, LinearLayout bar, String key) {
        if (NavPrefs.slots(a).get(0).equals(key)) check(a, appButton(a, bar), false);
    }

    static Btn appButton(Activity a, LinearLayout bar) {
        Btn app = new Btn(a);
        paint(app, BLUE, BuildConfig.VERSION_CODE);
        app.setOnClickListener(v -> check(a, app, true));
        app.setLayoutParams(weighted(app, 1.3f));
        bar.addView(app);
        return app;
    }

    private static void paint(Btn b, int color, int number) {
        b.show("⬇ تحديث التطبيق " + number, color, false);
    }

    /** tap = ضغط المستخدم الزر: إن وُجد إصدار أحدث نُزّل مباشرة. */
    static void check(Activity a, Btn button, boolean tap) {
        if (BuildConfig.REPO.isEmpty() || downloading) return;
        if (tap) button.show("جارٍ البحث…", BLUE, true);
        new Thread(() -> {
            try {
                int latest = latest();
                a.runOnUiThread(() -> {
                    if (downloading) return;
                    if (latest <= BuildConfig.VERSION_CODE) {
                        if (tap) {
                            button.show("✓ على آخر إصدار", PEACH, false);
                            button.then(() -> paint(button, BLUE, BuildConfig.VERSION_CODE));
                        } else paint(button, BLUE, BuildConfig.VERSION_CODE);
                        return;
                    }
                    paint(button, ROSE, latest);
                    if (tap && !a.isFinishing())
                        download(a, button, latest, "https://github.com/" + BuildConfig.REPO
                                + "/releases/download/v" + latest + "/app-debug.apk");
                });
            } catch (Exception e) {
                if (tap) a.runOnUiThread(() -> {
                    button.show("تعذر الاتصال", ROSE, false);
                    button.then(() -> paint(button, BLUE, BuildConfig.VERSION_CODE));
                });
            }
        }).start();
    }

    /** رقم آخر إصدار من تحويلة صفحة الإصدارات: لا حد لعدد مرات السؤال كما في واجهة API. */
    private static int latest() throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                        "https://github.com/" + BuildConfig.REPO + "/releases/latest").openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                c.setInstanceFollowRedirects(false);
                String to = c.getHeaderField("Location");
                c.disconnect();
                int n = to == null ? 0 : Core.release(to.substring(to.lastIndexOf('/') + 1));
                if (n > 0) return n;
                last = new IOException("no release");
            } catch (IOException e) { last = e; }
        }
        throw last;
    }

    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c;
    }

    private static void download(Activity a, Btn button, int number, String url) {
        if (downloading) return;
        downloading = true;
        button.show("جارٍ التنزيل…", BLUE, true);
        new Thread(() -> {
            File apk = new File(a.getExternalCacheDir(), "update.apk");
            try {
                HttpURLConnection c = connect(url);
                long total = c.getContentLength(), done = 0;
                int shown = -1;
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                    byte[] buf = new byte[1 << 14];
                    for (int n; (n = in.read(buf)) > 0; ) {
                        out.write(buf, 0, n);
                        done += n;
                        int percent = total > 0 ? (int) (done * 100 / total) : -1;
                        if (percent != shown) {
                            shown = percent;
                            a.runOnUiThread(() -> button.show("جارٍ التنزيل " + percent + "%", BLUE, true));
                        }
                    }
                }
            } catch (Exception e) {
                apk.delete();
                downloading = false;
                a.runOnUiThread(() -> {
                    button.show("تعذر التنزيل، أعد الضغط", ROSE, false);
                    button.then(() -> paint(button, ROSE, number));
                });
                return;
            }
            downloading = false;
            a.runOnUiThread(() -> {
                paint(button, ROSE, number);
                a.startActivity(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(OpenProvider.uriFor(apk), "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            });
        }).start();
    }

}
