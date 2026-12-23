package com.safi.files;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;

/** يفحص آخر إصدار منشور في GitHub وينزله، والتثبيت يؤكده المستخدم في شاشة أندرويد. */
final class Updater {
    private static boolean downloading;

    /** زران: «تحديث الصفحة»، و«تحديث التطبيق» وفيه رقم الإصدار (أحمر عند وجود أحدث). */
    static LinearLayout bar(Activity a, Runnable reloadPage) {
        LinearLayout row = new LinearLayout(a);
        row.setPadding(Ui.dp(row, 9), 0, Ui.dp(row, 9), 0);
        TextView page = make(a);
        page.setText("⟳ تحديث الصفحة");
        page.setTextColor(Color.BLACK);
        page.setBackground(Ui.box(page, Color.rgb(228, 228, 228), 6, 0));
        page.setOnClickListener(v -> {
            reloadPage.run();
            toast(a, "حُدّثت الصفحة");
        });
        TextView app = make(a);
        paint(app, Ui.GREEN, BuildConfig.VERSION_CODE);
        app.setOnClickListener(v -> check(a, app, true));
        row.addView(page);
        row.addView(app);
        return row;
    }

    /** زر «تحديث التطبيق» داخل الشريط. */
    static TextView appButton(LinearLayout bar) { return (TextView) bar.getChildAt(1); }

    private static TextView make(Activity a) {
        TextView t = new TextView(a);
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(t, 10), 0, Ui.dp(t, 10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(Ui.dp(t, 3), Ui.dp(t, 2), Ui.dp(t, 3), Ui.dp(t, 4));
        t.setLayoutParams(p);
        return t;
    }

    private static void paint(TextView t, int color, int number) {
        t.setTextColor(Color.WHITE);
        t.setBackground(Ui.box(t, color, 6, 0));
        t.setText("⬇ تحديث التطبيق " + number);
    }

    /** tap = ضغط المستخدم الزر: إن وُجد إصدار أحدث نُزّل مباشرة. */
    static void check(Activity a, TextView button, boolean tap) {
        if (BuildConfig.REPO.isEmpty()) return;
        if (tap) toast(a, "جارٍ البحث عن إصدار جديد…");
        new Thread(() -> {
            try {
                int latest = latest();
                a.runOnUiThread(() -> {
                    if (latest <= BuildConfig.VERSION_CODE) {
                        paint(button, Ui.GREEN, BuildConfig.VERSION_CODE);
                        if (tap) toast(a, "التطبيق على آخر إصدار");
                        return;
                    }
                    paint(button, Color.rgb(200, 30, 30), latest);
                    if (tap && !a.isFinishing())
                        download(a, "https://github.com/" + BuildConfig.REPO
                                + "/releases/download/v" + latest + "/app-debug.apk");
                });
            } catch (Exception e) {
                if (tap) a.runOnUiThread(() -> toast(a, "تعذر الاتصال بـ GitHub. تأكد من الإنترنت ثم أعد الضغط."));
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

    private static void download(Activity a, String url) {
        if (downloading) return;
        downloading = true;
        toast(a, "يوجد إصدار جديد، جارٍ تنزيله…");
        new Thread(() -> {
            File apk = new File(a.getExternalCacheDir(), "update.apk");
            try (InputStream in = connect(url).getInputStream();
                 OutputStream out = new FileOutputStream(apk)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            } catch (Exception e) {
                apk.delete();
                downloading = false;
                a.runOnUiThread(() -> toast(a, "تعذر التنزيل"));
                return;
            }
            downloading = false;
            a.runOnUiThread(() -> a.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(OpenProvider.uriFor(apk), "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
        }).start();
    }

    private static void toast(Activity a, String s) { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); }
}
