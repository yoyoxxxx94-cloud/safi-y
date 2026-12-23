package com.safi.files;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.*;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** عارض داخلي: صور، PDF، فيديو، صوت، نصوص، صفحات ويب. */
public class ViewerActivity extends Activity {
    private static final int TEXT_LIMIT = 500 * 1024, HTML_LIMIT = 8 * 1024 * 1024;
    private final ExecutorService render = Executors.newSingleThreadExecutor();
    private ParcelFileDescriptor descriptor;
    private PdfRenderer pdf;
    private WebView web;
    private VideoView player;
    private File file;

    static boolean handles(String type) {
        switch (type) {
            case "IMG": case "SVG": case "PDF": case "VID": case "AUDIO":
            case "TXT": case "JSON": case "CODE": case "HTML": case "MHT": return true;
            default: return false;
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        file = new File(String.valueOf(getIntent().getStringExtra("path")));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setBackgroundColor(Color.WHITE);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Ui.text(this, file.getName(), 14);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(Ui.chip(this, "تطبيق آخر", false, this::external));
        page.addView(top);
        setContentView(page);

        String type = Core.type(file.getName());
        try {
            if (!file.isFile()) throw new IOException("missing");
            if (type.equals("PDF")) showPdf(page);
            else if (type.equals("VID") || type.equals("AUDIO")) play(page);
            else if (type.equals("TXT") || type.equals("JSON") || type.equals("CODE")) showText(page);
            else showWeb(page, type);
        } catch (Exception | OutOfMemoryError e) {
            page.addView(Ui.text(this, "تعذر عرض الملف هنا. جرّب «تطبيق آخر».", 16));
        }
    }

    private void external() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(OpenProvider.uriFor(file), OpenProvider.mime(file.getName()))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) {
            Toast.makeText(this, "لا يوجد تطبيق يفتح هذا الملف", Toast.LENGTH_SHORT).show();
        }
    }

    private void showWeb(LinearLayout page, String type) throws IOException {
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient() {   // الروابط الخارجية لا تُفتح من داخل العارض
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
        });
        page.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        if (type.equals("HTML")) {
            // الصفحة تعمل ببرمجتها لكن في أصل معزول، فلا تصل إلى ملفات جوالك
            if (file.length() > HTML_LIMIT) throw new IOException("large");
            s.setAllowFileAccess(false);
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            String base = "https://f" + Integer.toHexString(file.getPath().hashCode()) + ".safi.invalid/";
            web.loadDataWithBaseURL(base, read(HTML_LIMIT), "text/html", "UTF-8", null);
        } else {   // صور وSVG وMHT: من الملف مباشرة وبدون JavaScript
            s.setAllowFileAccess(true);
            s.setJavaScriptEnabled(false);
            web.loadUrl(Uri.fromFile(file).toString());
        }
    }

    private String read(int limit) throws IOException {
        byte[] bytes;
        try (InputStream in = Files.newInputStream(file.toPath())) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; out.size() < limit && (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            bytes = out.toByteArray();
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        // ملفات عربية قديمة بترميز ويندوز
        int bad = 0;
        for (int k = 0; k < text.length(); k++) if (text.charAt(k) == '\uFFFD') bad++;
        return bad > 3 ? new String(bytes, Charset.forName("windows-1256")) : text;
    }

    private void showText(LinearLayout page) throws IOException {
        String body = read(TEXT_LIMIT);
        if (file.length() > TEXT_LIMIT) body += "\n\n… (عُرض أول جزء من الملف)";
        TextView t = Ui.text(this, body, 15);
        t.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(t);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void play(LinearLayout page) {
        player = new VideoView(this);
        FrameLayout holder = new FrameLayout(this);
        holder.setBackgroundColor(Color.BLACK);
        holder.addView(player, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        page.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1));
        MediaController controls = new MediaController(this);
        controls.setAnchorView(holder);
        player.setMediaController(controls);
        player.setOnPreparedListener(p -> { player.start(); controls.show(0); });
        player.setOnErrorListener((p, what, extra) -> {
            Toast.makeText(this, "تعذر التشغيل، جرّب «تطبيق آخر»", Toast.LENGTH_LONG).show();
            return true;
        });
        player.setVideoPath(file.getPath());
    }

    private void showPdf(LinearLayout page) throws IOException {
        descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        pdf = new PdfRenderer(descriptor);
        int screen = getResources().getDisplayMetrics().widthPixels;
        float[] zoom = {1f};
        ListView pages = new ListView(this);
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return pdf.getPageCount(); }
            @Override public Object getItem(int p) { return p; }
            @Override public long getItemId(int p) { return p; }
            @Override public View getView(int p, View old, ViewGroup parent) {
                ImageView image = old != null ? (ImageView) old : new ImageView(ViewerActivity.this);
                image.setAdjustViewBounds(true);
                image.setPadding(0, 0, 0, Ui.dp(image, 8));
                image.setMinimumHeight(screen);
                image.setImageDrawable(null);
                image.setTag(p);
                int width = Math.min(1600, Math.round(screen * zoom[0]));
                render.execute(() -> {
                    if (!Integer.valueOf(p).equals(image.getTag())) return;
                    try (PdfRenderer.Page one = pdf.openPage(p)) {
                        int height = Math.max(1, Math.min(width * 3, width * one.getHeight() / one.getWidth()));
                        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                        bitmap.eraseColor(Color.WHITE);
                        one.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        runOnUiThread(() -> {
                            if (!Integer.valueOf(p).equals(image.getTag())) return;
                            image.setMinimumHeight(0);
                            image.setImageBitmap(bitmap);
                        });
                    } catch (Exception | OutOfMemoryError ignored) { }
                });
                return image;
            }
        };
        pages.setAdapter(adapter);
        pages.setBackgroundColor(Color.LTGRAY);
        HorizontalScrollView sideways = new HorizontalScrollView(this);
        sideways.addView(pages, new FrameLayout.LayoutParams(screen, -1));
        page.addView(sideways, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER);
        Runnable apply = () -> {
            ViewGroup.LayoutParams p = pages.getLayoutParams();
            p.width = Math.round(screen * zoom[0]);
            pages.setLayoutParams(p);
            adapter.notifyDataSetChanged();
        };
        tools.addView(Ui.chip(this, "  تكبير +  ", false, () -> { zoom[0] = Math.min(3f, zoom[0] + 0.5f); apply.run(); }));
        tools.addView(Ui.chip(this, "  تصغير −  ", false, () -> { zoom[0] = Math.max(1f, zoom[0] - 0.5f); apply.run(); }));
        tools.addView(Ui.text(this, pdf.getPageCount() + " صفحة", 14));
        page.addView(tools);
    }

    @Override protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
        if (web != null) web.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override protected void onDestroy() {
        render.execute(() -> {
            try {
                if (pdf != null) pdf.close();
                if (descriptor != null) descriptor.close();
            } catch (Exception ignored) { }
        });
        render.shutdown();
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
