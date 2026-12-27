package com.safi.files;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.app.AlertDialog;
import android.content.ClipData;
import android.text.format.Formatter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.webkit.WebResourceResponse;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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

/** عارض داخلي لكل ما يمكن عرضه، وأسفله: إبقاء، تغيير الاسم، حذف. */
public class ViewerActivity extends Activity {
    private static final int TEXT_LIMIT = 500 * 1024, HTML_LIMIT = 8 * 1024 * 1024;
    private final ExecutorService render = Executors.newSingleThreadExecutor();
    private ParcelFileDescriptor descriptor;
    private PdfRenderer pdf;
    private WebView web;
    private VideoView player;
    private LinearLayout content, top, bar;
    private boolean wantsTranslation;
    private Supplier<String> words;   // نص الصفحة المعروضة، للترجمة
    private static final int TRANSLATE_LIMIT = 5000;
    private ZipFile zip;
    private File file;
    /** ترتيب القائمة التي فُتح منها الملف، للسحب بين الصور والفيديو. */
    static List<String> around = Collections.emptyList();
    /** ما مررت عليه بالسحب، لتضع القائمة علامة «فتحته». */
    static final List<String> seen = new java.util.ArrayList<>();
    private final List<String> media = new java.util.ArrayList<>();
    private MediaController controls;
    private MediaPager pager;
    private TextView heading, counter;
    private String videoPath;      // لنكمل من موضعه إن رجعت إليه
    private int videoAt;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = b != null && b.getString("path") != null ? b.getString("path") : getIntent().getStringExtra("path");
        file = new File(String.valueOf(path));
        if (media(file) && around.contains(file.getPath()))
            for (String p : around)
                if (media(new File(p)) && new File(p).isFile()) media.add(p);
        if (media.isEmpty() && media(file) && file.isFile()) media.add(file.getPath());
        build(b == null && getIntent().getBooleanExtra("translate", false));
    }

    private static boolean media(File f) {
        String type = Core.type(f.getName());
        return type.equals("VID") || type.equals("IMG") && !Reader.ext(f.getName()).startsWith("tif");
    }

    private void build(boolean translate) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setBackgroundColor(Color.WHITE);
        top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        heading = Ui.text(this, "", 14);
        heading.setMaxLines(3);
        heading.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        counter = Ui.text(this, "", 14);
        top.addView(counter);
        title();
        boolean temp = getIntent().getBooleanExtra("temp", false);   // ملف أُخرج من داخل ZIP
        page.addView(top);
        setContentView(page);

        String type = Core.type(file.getName()), name2 = file.getName(), ext = Reader.ext(name2);
        wantsTranslation = translate;
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        page.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        if (media.contains(file.getPath())) {
            showMedia(page);
            return;
        }
        if (!temp && file.isFile() && !file.getPath().contains("/" + Archive.DIR + "/")) actions(page);
        try {
            if (!file.isFile()) throw new IOException("missing");
            if (type.equals("PDF")) showPdf(content);
            else if (type.equals("VID") || type.equals("AUDIO")) play(content);
            else if (Reader.page(name2)) showDocument(content);
            else if (ext.equals("epub")) showBook(content);
            else if (ext.equals("zip") || ext.equals("skill") && isZip()) showZip(content);
            else if (type.equals("TXT") || type.equals("JSON") || type.equals("CODE") || type.equals("SKILL")
                    || ext.matches("log|ini|srt|vtt|yml|yaml|stacktrace")) showText(content);
            else if (type.equals("FONT")) showFont(content);
            else if (ext.equals("apk")) showApk(content);
            else if (ext.equals("heic") || ext.equals("avif")) showPicture(content);
            else if (ext.startsWith("tif")) unsupported(content, "لا أستطيع عرض صور TIFF داخل صافي.", temp);
            else if (type.equals("IMG") || type.equals("SVG") || type.equals("HTML") || type.equals("MHT")) showWeb(content, type);
            else unsupported(content, "لا أستطيع عرض هذا النوع داخل صافي.", temp);
        } catch (Exception | OutOfMemoryError e) {
            content.removeAllViews();
            unsupported(content, "تعذر عرض الملف هنا.", temp);
        }
    }

    private void title() {
        heading.setText((Core.kind(file).equals("BACKUP") ? "💾 نسخة احتياطية\n" : "") + file.getName());
        int at = media.indexOf(file.getPath());
        counter.setText(at >= 0 && media.size() > 1 ? (at + 1) + " من " + media.size() : "");
    }

    /** الصور والفيديو: الأعلى والأزرار ثابتة، وما بينهما ينسحب. */
    private void showMedia(LinearLayout page) {
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.VERTICAL);
        pager = new MediaPager(this, media, render, new MediaPager.Listener() {
            @Override public void settled(File now, FrameLayout holder, MediaPager.Zoom image) {
                if (!now.equals(file)) seen.add(now.getPath());
                file = now;
                title();
                buttons.removeAllViews();
                bar = null;
                if (!getIntent().getBooleanExtra("temp", false) && !file.getPath().contains("/" + Archive.DIR + "/"))
                    actions(buttons);
                if (Core.type(file.getName()).equals("VID")) video(holder, image);
            }

            @Override public void leaving() { stopVideo(); }
        });
        content.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(buttons);
        pager.show(media.indexOf(file.getPath()));
    }

    /** يشغّل الفيديو تحت لقطته الأولى، وتُخفى اللقطة حين تظهر الحركة. */
    private void video(FrameLayout holder, MediaPager.Zoom still) {
        VideoView video = new VideoView(this);
        holder.addView(video, 0, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        player = video;
        MediaController mine = new MediaController(this);
        controls = mine;
        mine.setAnchorView(holder);
        video.setMediaController(mine);
        String path = file.getPath();
        video.setOnPreparedListener(p -> {
            if (player != video) return;   // انتقلت عنه قبل أن يجهز
            p.setOnInfoListener((m, what, extra) -> {
                if (what == android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && player == video)
                    still.setVisibility(View.INVISIBLE);
                return false;
            });
            if (path.equals(videoPath)) video.seekTo(videoAt);
            video.start();
            video.postDelayed(() -> { if (player == video) still.setVisibility(View.INVISIBLE); }, 600);
            mine.show(0);
        });
        video.setOnErrorListener((p, what, extra) -> {
            if (!getIntent().getBooleanExtra("temp", false)) offerOther();
            Toast.makeText(this, "تعذر التشغيل", Toast.LENGTH_LONG).show();
            return true;
        });
        video.setVideoPath(path);
    }

    private void stopVideo() {
        if (controls != null) controls.hide();
        controls = null;
        if (player == null) return;
        VideoView video = player;
        player = null;
        videoPath = file.getPath();
        videoAt = video.getCurrentPosition();
        ViewGroup holder = (ViewGroup) video.getParent();
        if (holder == null) return;
        for (int i = 0; i < holder.getChildCount(); i++) holder.getChildAt(i).setVisibility(View.VISIBLE);
        video.stopPlayback();
        holder.removeView(video);
    }

    /** هل يُستخرج من هذا الملف نص يُترجم؟ PDF لا. */
    static boolean canTranslate(String name) {
        return Reader.page(name)
                || Reader.ext(name).matches("txt|md|json|xml|js|py|java|kt|css|sh|php|log|ini|srt|vtt|yml|yaml|stacktrace|html|htm|epub");
    }

    private void translatable(Supplier<String> source) {
        if (words == null) {
            if (bar == null) top.addView(Ui.chip(this, "ترجمة", false, this::translate));
            else bar.addView(Ui.action(this, R.drawable.act_translate, "ترجمة", Ui.SKY, this::translate),
                    bar.getChildCount() - 1);   // قبل «معلومات»
        }
        words = source;
        if (wantsTranslation) {   // ضُغط «ترجمة» من القائمة
            wantsTranslation = false;
            getWindow().getDecorView().post(this::translate);
        }
    }

    /** يرسل النص إلى تطبيق «ترجمة Google»، ولا يُرسل شيء إلا بضغطك. */
    private void translate() {
        String text;
        try {
            text = words.get().trim();
        } catch (Exception | OutOfMemoryError e) {
            text = "";
        }
        if (text.isEmpty()) { toast("لا يوجد نص للترجمة"); return; }
        if (text.length() > TRANSLATE_LIMIT) {
            text = text.substring(0, TRANSLATE_LIMIT);
            toast("أُرسل أول " + TRANSLATE_LIMIT + " حرف فقط");
        }
        try {
            startActivity(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .setPackage("com.google.android.apps.translate").putExtra(Intent.EXTRA_TEXT, text));
        } catch (ActivityNotFoundException e) {
            toast("ثبّت تطبيق «ترجمة Google» أولًا");
        }
    }

    private boolean offered;

    /** «تطبيق آخر» يظهر فقط حين يتعذر العرض هنا. */
    private void offerOther() {
        if (offered) return;
        offered = true;
        top.addView(Ui.chip(this, "تطبيق آخر", false, this::external));
    }

    private void unsupported(LinearLayout page, String why, boolean temp) {
        TextView t = Ui.text(this, why, 16);
        t.setGravity(Gravity.CENTER);
        page.addView(t, new LinearLayout.LayoutParams(-1, 0, 1));
        if (!temp) { offerOther(); suggestions(page); }
    }

    /** تطبيقات على الجوال تفتح الملف، وإلا رابط تنزيل من Google Play. */
    private void suggestions(LinearLayout page) {
        String ext = Reader.ext(file.getName()), mime = OpenProvider.mime(file.getName());
        String name = null, pack = null;   // التطبيق المقترح لهذه الصيغة
        if (ext.matches("rar|7z|tar|gz")) { name = "ZArchiver"; pack = "ru.zdevs.zarchiver"; }
        else if (ext.matches("doc|mobi|azw3")) { name = "ReadEra"; pack = "org.readera"; }

        Intent view = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(OpenProvider.uriFor(file), mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Map<String, ResolveInfo> apps = new LinkedHashMap<>();
        PackageManager packages = getPackageManager();
        if (pack != null)
            for (ResolveInfo r : packages.queryIntentActivities(new Intent(view).setPackage(pack), 0))
                apps.put(r.activityInfo.packageName, r);
        if (!mime.equals("*/*"))   // النوع المجهول يدّعي فتحه كثير من التطبيقات بلا فائدة
            for (ResolveInfo r : packages.queryIntentActivities(view, 0))
                if (!r.activityInfo.packageName.equals(getPackageName())) apps.putIfAbsent(r.activityInfo.packageName, r);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setGravity(Gravity.CENTER_HORIZONTAL);
        int shown = 0;
        for (ResolveInfo r : apps.values()) {
            if (shown++ == 4) break;
            Intent open = new Intent(view).setClassName(r.activityInfo.packageName, r.activityInfo.name);
            list.addView(Ui.chip(this, "افتح بـ " + r.loadLabel(packages), true, () -> start(open)));
        }
        if (pack != null && !apps.containsKey(pack)) {
            String link = "https://play.google.com/store/apps/details?id=" + pack;
            list.addView(Ui.chip(this, "تنزيل " + name + " من Google Play", false, () -> web(link)));
        } else if (apps.isEmpty()) {
            String link = "https://play.google.com/store/search?c=apps&q=" + Uri.encode(ext + " file viewer");
            list.addView(Ui.chip(this, "بحث عن تطبيق في Google Play", false, () -> web(link)));
        }
        page.addView(list);
    }

    private void web(String link) { start(new Intent(Intent.ACTION_VIEW, Uri.parse(link))); }

    private void start(Intent i) {
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("تعذر الفتح");
        }
    }

    /** أزرار أسفل الملف، وهي نفسها أزرار القائمة ومعها «إبقاء». */
    private void actions(LinearLayout page) {
        bar = new LinearLayout(this);
        bar.setPadding(Ui.dp(bar, 6), 0, Ui.dp(bar, 6), Ui.dp(bar, 4));
        bar.addView(Ui.action(this, R.drawable.act_keep, "إبقاء", Ui.PEACH, this::finish));
        bar.addView(Ui.action(this, R.drawable.act_share, "مشاركة", Ui.SKY, this::share));
        bar.addView(Ui.action(this, R.drawable.act_delete, "حذف", Ui.ROSE, this::delete));
        bar.addView(Ui.action(this, R.drawable.act_rename, "تسمية", Ui.SKY, this::rename));
        if (Core.type(file.getName()).equals("IMG"))
            bar.addView(Ui.action(this, R.drawable.act_shrink, "تخفيف", Ui.SKY, this::shrink));
        bar.addView(Ui.action(this, R.drawable.act_info, "معلومات", Ui.SKY, this::info));
        page.addView(bar);
    }

    private void share() {
        Uri uri = OpenProvider.uriFor(file);
        Intent send = new Intent(Intent.ACTION_SEND).setType(OpenProvider.mime(file.getName()))
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("", uri));
        startActivity(Intent.createChooser(send, "مشاركة"));
    }

    /** نسخة مخففة بجوار الأصل، والأصل لا يتغير. */
    private void shrink() {
        toast("جارٍ التخفيف…");
        render.execute(() -> {
            File small = Shrink.copy(file);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (small == null) {
                    toast("لم تُنشأ نسخة: الصورة خفيفة أصلًا أو تعذرت قراءتها");
                    return;
                }
                changed(small);
                new AlertDialog.Builder(this).setMessage("أُضيفت نسخة مخففة بجوار الأصل.\nالأصل: "
                        + Formatter.formatShortFileSize(this, file.length()) + "\nالمخففة: "
                        + Formatter.formatShortFileSize(this, small.length())).setPositiveButton("حسنًا", null).show();
            });
        });
    }

    private void info() {
        new AlertDialog.Builder(this).setMessage("الحجم: " + Formatter.formatShortFileSize(this, file.length())
                + "\n" + file.getPath()).setPositiveButton("إغلاق", null).show();
    }

    private void rename() {
        String old = file.getName();
        int dot = old.lastIndexOf('.');
        String ext = dot > 0 ? old.substring(dot) : "";
        EditText input = new EditText(this);
        input.setText(dot > 0 ? old.substring(0, dot) : old);
        AlertDialog ask = new AlertDialog.Builder(this).setTitle("الاسم الجديد").setView(input)
                .setPositiveButton("حفظ", (d, w) -> {
                    String s = input.getText().toString().trim();
                    File to = new File(file.getParentFile(), s + ext);
                    if (s.isEmpty() || s.contains("/") || s.startsWith(".") || to.exists() || !file.renameTo(to)) {
                        toast("تعذرت التسمية");
                        return;
                    }
                    changed(file, to);
                    int at = media.indexOf(file.getPath());
                    if (at >= 0) {
                        media.set(at, to.getPath());
                        around = new java.util.ArrayList<>(media);
                    }
                    file = to;
                    recreate();
                })
                .setNegativeButton("إلغاء", null).create();
        Ui.askName(ask, input);
    }

    private void delete() {
        new AlertDialog.Builder(this).setMessage("حذف هذا الملف؟\nينتقل إلى الأرشيف، وترجعه متى شئت."
                + Core.warning(Collections.singletonList(file)))
                .setPositiveButton("نعم", (d, w) -> {
                    if (player != null) player.stopPlayback();
                    if (Archive.add(Environment.getExternalStorageDirectory(), file) == null) {
                        toast("تعذر الحذف");
                        return;
                    }
                    Sounds.deleted(this);
                    changed(file);
                    toast("نُقل إلى الأرشيف");
                    int at = media.indexOf(file.getPath());
                    if (at >= 0) media.remove(at);
                    if (at < 0 || media.isEmpty()) finish();
                    else {
                        stopVideo();
                        pager.show(Math.min(at, media.size() - 1));
                        seen.add(file.getPath());
                    }
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void changed(File... files) {
        for (File f : files)
            MediaScannerConnection.scanFile(getApplicationContext(), new String[]{f.getAbsolutePath()}, null, null);
        ArchiveActivity.changed = true;   // لتعيد الصفحة الرئيسية الفحص
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private WebView reading(LinearLayout page) {
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkLoads(true);
        s.setJavaScriptEnabled(false);
        page.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        return web;
    }

    /** أوفيس وRTF وCSV وجهات الاتصال: النص والجداول. */
    private void showDocument(LinearLayout page) {
        WebView view = reading(page);
        render.execute(() -> {
            String html;
            try {
                html = Reader.html(file);
            } catch (Exception | OutOfMemoryError e) {
                html = null;
            }
            String done = html;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (done == null) {
                    page.removeAllViews();
                    unsupported(page, "تعذر عرض الملف هنا.", getIntent().getBooleanExtra("temp", false));
                } else {
                    view.loadDataWithBaseURL("https://doc.safi.invalid/", done, "text/html", "UTF-8", null);
                    translatable(() -> Reader.plain(done));
                }
            });
        });
    }

    private void showBook(LinearLayout page) throws Exception {
        Reader.Book book = Reader.book(file);
        zip = Reader.zip(file);
        TextView head = Ui.text(this, (book.title.isEmpty() ? file.getName() : book.title)
                + (book.author.isEmpty() ? "" : "\n" + book.author), 15);
        head.setGravity(Gravity.CENTER);
        head.setMaxLines(3);
        page.addView(head);
        WebView view = reading(page);
        view.getSettings().setBlockNetworkLoads(false);   // كل الطلبات تُلبّى من داخل الكتاب فقط، انظر أدناه
        view.getSettings().setLayoutAlgorithm(WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING);
        String host = "https://book.safi.invalid/";
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                try {
                    String path = String.valueOf(r.getUrl().getPath()).substring(1);
                    ZipEntry entry = "book.safi.invalid".equals(r.getUrl().getHost()) ? zip.getEntry(path) : null;
                    if (entry != null) {
                        String mime = path.endsWith("html") || path.endsWith(".htm") ? "application/xhtml+xml"
                                : OpenProvider.mime(path);
                        if (path.endsWith(".htm") || path.endsWith(".html")) mime = "text/html";
                        return new WebResourceResponse(mime, null, zip.getInputStream(entry));
                    }
                } catch (Exception ignored) { }
                return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
            }
        });
        SharedPreferences places = getSharedPreferences("books", MODE_PRIVATE);   // آخر فصل قرأته
        String key = file.getName() + ":" + file.length();
        int[] at = {Math.min(places.getInt(key, 0), book.chapters.size() - 1)};
        int[] zoom = {places.getInt("zoom", 110)};
        TextView count = Ui.text(this, "", 14);
        Runnable load = () -> {
            view.getSettings().setTextZoom(zoom[0]);
            view.loadUrl(host + Uri.encode(book.chapters.get(at[0]), "/"));
            count.setText(" " + (at[0] + 1) + " / " + book.chapters.size() + " ");
            places.edit().putInt(key, at[0]).putInt("zoom", zoom[0]).apply();
        };
        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER);
        tools.addView(Ui.chip(this, "السابق", false, () -> { if (at[0] > 0) { at[0]--; load.run(); } }));
        tools.addView(count);
        tools.addView(Ui.chip(this, "التالي", false, () -> {
            if (at[0] < book.chapters.size() - 1) { at[0]++; load.run(); }
        }));
        tools.addView(Ui.chip(this, "خط +", false, () -> {
            zoom[0] = Math.min(220, zoom[0] + 15);
            view.getSettings().setTextZoom(zoom[0]);
            places.edit().putInt("zoom", zoom[0]).apply();
        }));
        tools.addView(Ui.chip(this, "خط −", false, () -> {
            zoom[0] = Math.max(80, zoom[0] - 15);
            view.getSettings().setTextZoom(zoom[0]);
            places.edit().putInt("zoom", zoom[0]).apply();
        }));
        page.addView(tools);
        load.run();
        translatable(() -> {   // الفصل المعروض
            try (InputStream in = zip.getInputStream(zip.getEntry(book.chapters.get(at[0])))) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; out.size() < HTML_LIMIT && (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                return Reader.plain(new String(out.toByteArray(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                return "";
            }
        });
    }

    private boolean isZip() {
        try (ZipFile ignored = Reader.zip(file)) { return true; } catch (Exception e) { return false; }
    }

    /** محتوى ZIP: اضغط أي ملف ليُعرض دون فك الباقي. */
    private void showZip(LinearLayout page) throws IOException {
        List<String> names = Core.zipNames(file);
        if (names == null) throw new IOException("zip");
        page.addView(Ui.text(this, names.isEmpty() ? "فارغ" : names.size() + " ملف، اضغط أيها لعرضه", 14));
        ListView list = new ListView(this);
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));
        list.setOnItemClickListener((parent, v, p, id) -> render.execute(() -> {
            File out;
            try {
                File dir = new File(getCacheDir(), "peek");
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                out = Reader.extract(file, names.get(p), dir);
            } catch (Exception e) {
                runOnUiThread(() -> toast("تعذر فتحه (قد يكون محميًا بكلمة سر أو كبيرًا جدًا)"));
                return;
            }
            runOnUiThread(() -> startActivity(new Intent(this, ViewerActivity.class)
                    .putExtra("path", out.getPath()).putExtra("temp", true)));
        }));
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void showPicture(LinearLayout page) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), o);
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 2048) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), o);
        if (bitmap == null) throw new IOException("image");
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap);
        page.addView(image, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void showFont(LinearLayout page) {
        Typeface font = Typeface.createFromFile(file);
        String sample = "أبجد هوز حطي كلمن سعفص قرشت ثخذ ضظغ\nبسم الله الرحمن الرحيم\n\n"
                + "ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789 ٠١٢٣٤٥٦٧٨٩";
        ScrollView scroll = new ScrollView(this);
        LinearLayout lines = new LinearLayout(this);
        lines.setOrientation(LinearLayout.VERTICAL);
        for (int size : new int[]{32, 22, 16}) {
            TextView t = Ui.text(this, sample, size);
            t.setTypeface(font);
            lines.addView(t);
        }
        scroll.addView(lines);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void showApk(LinearLayout page) throws Exception {
        PackageManager packages = getPackageManager();
        PackageInfo info = packages.getPackageArchiveInfo(file.getPath(), 0);
        info.applicationInfo.sourceDir = info.applicationInfo.publicSourceDir = file.getPath();
        String installed = "غير مثبت";
        try {
            installed = "مثبت، الإصدار " + packages.getPackageInfo(info.packageName, 0).versionName;
        } catch (PackageManager.NameNotFoundException notInstalled) { }
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(info.applicationInfo.loadIcon(packages));
        page.addView(icon, new LinearLayout.LayoutParams(Ui.dp(icon, 96), Ui.dp(icon, 96)));
        TextView t = Ui.text(this, info.applicationInfo.loadLabel(packages) + "\nالإصدار: " + info.versionName
                + "\n" + info.packageName + "\n" + installed, 16);
        page.addView(t, new LinearLayout.LayoutParams(-1, 0, 1));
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
            String html = read(HTML_LIMIT);
            web.loadDataWithBaseURL(base, html, "text/html", "UTF-8", null);
            translatable(() -> Reader.plain(html));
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
        if (Reader.ext(file.getName()).matches("json|xml|ini|yml|yaml")) {
            TextView about = Ui.text(this, "ملف بيانات أو إعدادات يقرؤه برنامج. حذفه قد يعيد ضبط ذلك البرنامج.", 14);
            about.setTextColor(Ui.ORANGE);
            page.addView(about);
        }
        if (Reader.ext(file.getName()).matches("log|stacktrace")) {
            TextView about = Ui.text(this, "سجل أخطاء أو أحداث نصي كتبه برنامج ما.", 14);
            about.setTextColor(Ui.ORANGE);
            page.addView(about);
        }
        translatable(() -> {   // المحدد إن حددت شيئًا، وإلا النص كله
            int from = t.getSelectionStart(), to = t.getSelectionEnd();
            CharSequence all = t.getText();
            return (from >= 0 && to > from ? all.subSequence(from, to) : all).toString();
        });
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
        controls = new MediaController(this);
        controls.setAnchorView(holder);
        player.setMediaController(controls);
        MediaController mine = controls;
        VideoView video = player;
        player.setOnPreparedListener(p -> {
            if (player != video) return;   // انتقلت عنه قبل أن يجهز
            video.start();
            mine.show(0);
        });
        player.setOnErrorListener((p, what, extra) -> {
            if (!getIntent().getBooleanExtra("temp", false)) offerOther();
            Toast.makeText(this, "تعذر التشغيل", Toast.LENGTH_LONG).show();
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
        sideways.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);   // في اتجاه اليمين تنزاح الورقة خارج الشاشة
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

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("path", file.getPath());   // يبقى الاسم الجديد بعد إعادة التسمية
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
        try { if (zip != null) zip.close(); } catch (IOException ignored) { }
        super.onDestroy();
    }
}
