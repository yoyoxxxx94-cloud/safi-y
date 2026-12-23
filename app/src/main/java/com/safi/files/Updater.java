package com.safi.files;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;

/** يفحص آخر إصدار منشور في GitHub وينزله، والتثبيت يؤكده المستخدم في شاشة أندرويد. */
final class Updater {
    private static boolean downloading;

    /** زر «تحديث» وفيه رقم الإصدار: أخضر، ويصير أحمر عند وجود إصدار أحدث. */
    static TextView button(Activity a, Runnable reloadPage) {
        TextView t = new TextView(a);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        int side = Ui.dp(t, 14);
        t.setPadding(side, Ui.dp(t, 8), side, Ui.dp(t, 8));
        paint(t, Ui.GREEN, BuildConfig.VERSION_CODE);
        t.setOnClickListener(v -> {
            reloadPage.run();
            check(a, t, true);
        });
        return t;
    }

    private static void paint(TextView t, int color, int number) {
        t.setBackground(Ui.box(t, color, 22, 0));
        t.setText("⟳ تحديث  " + number);
    }

    /** tap = ضغط المستخدم الزر: إن وُجد إصدار أحدث نُزّل مباشرة. */
    static void check(Activity a, TextView button, boolean tap) {
        if (BuildConfig.REPO.isEmpty()) return;
        new Thread(() -> {
            try (InputStream in = connect("https://api.github.com/repos/" + BuildConfig.REPO
                    + "/releases/latest").getInputStream()) {
                JSONObject release = new JSONObject(new String(bytes(in), "UTF-8"));
                int latest = Core.release(release.getString("tag_name"));
                if (latest == 0) throw new IOException("tag");
                String url = latest > BuildConfig.VERSION_CODE ? release.getJSONArray("assets")
                        .getJSONObject(0).getString("browser_download_url") : null;
                a.runOnUiThread(() -> {
                    if (url == null) {
                        paint(button, Ui.GREEN, BuildConfig.VERSION_CODE);
                        if (tap) toast(a, "حُدّثت الصفحة، والبرنامج على آخر إصدار");
                        return;
                    }
                    paint(button, Color.rgb(200, 30, 30), latest);
                    if (tap && !a.isFinishing()) download(a, url);
                });
            } catch (Exception e) {
                if (tap) a.runOnUiThread(() -> toast(a, "حُدّثت الصفحة، وتعذر التحقق من البرنامج"));
            }
        }).start();
    }

    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c;
    }

    static void check(Activity a, TextView badge, boolean tell) {
        if (BuildConfig.REPO.isEmpty()) {
            if (tell) toast(a, "التحديث يعمل بعد بناء التطبيق على GitHub");
            return;
        }
        new Thread(() -> {
            try (InputStream in = connect("https://api.github.com/repos/" + BuildConfig.REPO
                    + "/releases/latest").getInputStream()) {
                JSONObject release = new JSONObject(new String(bytes(in), "UTF-8"));
                int latest = Core.release(release.getString("tag_name"));
                if (latest == 0) throw new IOException("tag");
                String url = latest > BuildConfig.VERSION_CODE ? release.getJSONArray("assets")
                        .getJSONObject(0).getString("browser_download_url") : null;
                a.runOnUiThread(() -> {
                    newUrl = url;
                    if (url != null) paint(badge, Color.rgb(200, 30, 30), latest);
                    else paint(badge, Color.rgb(20, 140, 60), BuildConfig.VERSION_CODE);
                    if (tell) toast(a, url != null ? "يوجد تحديث، اضغط المربع الأحمر" : "أنت على آخر إصدار");
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> {
                    paint(badge, Color.GRAY, BuildConfig.VERSION_CODE);
                    if (tell) toast(a, "تعذر التحقق، تأكد من الإنترنت");
                });
            }
        }).start();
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

    private static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static void toast(Activity a, String s) { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); }
}
