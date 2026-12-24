package com.safi.files;

import android.Manifest;
import android.app.Activity;
import android.graphics.Bitmap;
import android.util.LruCache;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** الأرشيف مقسمًا بأصنافه: تحديد، إرسال إلى تليجرام، استيراد، استرجاع. */
public class ArchiveActivity extends Activity {
    /** تطلب من صفحة الملفات إعادة الفحص بعد الاسترجاع. */
    static boolean changed;
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Map<String, List<File>> kinds = new LinkedHashMap<>();
    private final Set<String> expanded = new HashSet<>();
    private final Set<File> selected = new HashSet<>();
    private final List<Object> rows = new ArrayList<>();   // String رمز الصنف، أو File، أو File[] لصف شبكة
    private int order;                                      // 0 الأحدث، 1 الأقدم، 2 الأصغر، 3 الأكبر
    private LinearLayout sorts;
    private final ExecutorService thumbs = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private final BaseAdapter adapter = new Rows();
    private File root;
    private Uri incoming;          // ملف أرشيف ينتظر الاستيراد
    private boolean busy;
    private TextView status;
    private String full;          // ملف أرشيف صافي في الجوال ينتظر الاستعادة
    private CheckBox everything;
    private LinearLayout actions;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = Environment.getExternalStorageDirectory();
        String open = getIntent().getStringExtra("open");
        if (open != null) expanded.add(open);
        if (b == null) {
            incoming = shared(getIntent());
            full = getIntent().getStringExtra("full");
        }

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        Ui.paper(this, page);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(top, 8);
        top.setPadding(pad, pad, pad, pad / 2);
        TextView title = Ui.text(this, "الأرشيف", 24);
        Ui.gradientText(title);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setVisibility(View.INVISIBLE);   // زر التحديث يحمل الاسم
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(Ui.chip(this, "استيراد", false, this::pick));
        page.addView(top);
        LinearLayout updates = Updater.bar(this, "الأرشيف", R.drawable.nav_more, done -> {
            reload();
            changed = true;
            done.run();
        });
        page.addView(updates);

        LinearLayout info = new LinearLayout(this);
        info.setGravity(Gravity.CENTER_VERTICAL);
        everything = new CheckBox(this);
        Ui.tick(everything);
        everything.setText("تحديد الكل");
        everything.setOnClickListener(v -> {
            selected.clear();
            if (everything.isChecked())
                for (List<File> files : kinds.values()) selected.addAll(files);
            refresh();
        });
        info.addView(everything);
        status = Ui.text(this, "", 14);
        info.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(info);

        sorts = new LinearLayout(this);
        sorts.setGravity(Gravity.CENTER);
        page.addView(sorts);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        page.addView(actions);
        page.addView(Ui.nav(this, "MORE", next -> {
            startActivity(next.equals("NUM") ? new Intent(this, ContactsActivity.class)
                    : new Intent(this, MainActivity.class).putExtra("page", next)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        }));
        setContentView(page);
        if (!allowed()) askPermission();
    }

    /** الملف القادم من «فتح بواسطة» أو «مشاركة». */
    private static Uri shared(Intent i) {
        Uri uri = null;
        if (Intent.ACTION_VIEW.equals(i.getAction())) uri = i.getData();
        else if (Intent.ACTION_SEND.equals(i.getAction())) uri = i.getParcelableExtra(Intent.EXTRA_STREAM);
        return uri != null && "content".equals(uri.getScheme()) ? uri : null;
    }

    private boolean allowed() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void askPermission() {
        if (Build.VERSION.SDK_INT < 30) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (!allowed()) { status.setText("امنح إذن الملفات ثم ارجع"); return; }
        if (!busy) reload();
        Uri uri = incoming;
        if (full != null) uri = inStorage(full);
        incoming = null;
        full = null;
        if (uri != null && !busy) offer(uri);
    }

    /** لا يقرأ إلا من ذاكرة الجوال المشتركة. */
    private Uri inStorage(String path) {
        try {
            File f = new File(path).getCanonicalFile();
            return f.getPath().startsWith(root.getCanonicalPath() + File.separator) && f.isFile()
                    ? Uri.fromFile(f) : null;
        } catch (IOException e) { return null; }
    }

    private void offer(Uri uri) {
        new AlertDialog.Builder(this)
                .setMessage("أرشيف صافي. ماذا تريد؟\n\nالاستعادة الكاملة ترجع كل ملف إلى مكانه الأصلي.")
                .setPositiveButton("استعادة كاملة", (d, w) -> importFrom(uri, true))
                .setNeutralButton("إلى الأرشيف فقط", (d, w) -> importFrom(uri, false))
                .setNegativeButton("إلغاء", null).show();
    }

    @Override public void onBackPressed() {
        if (!selected.isEmpty()) { selected.clear(); refresh(); }
        else super.onBackPressed();
    }

    private void reload() {
        if (!allowed()) return;
        Archive.adopt(root, getSharedPreferences("bin", MODE_PRIVATE).getAll());
        if (Archive.rescue(root, downloads()) > 0) {
            changed = true;
            message("وجدت ملف أرشيف جهّزته سابقًا، ونقلته إلى «التنزيلات».");
        }
        kinds.clear();
        for (String[] k : Archive.KINDS) {
            List<File> files = Archive.list(root, k[0]);
            if (!files.isEmpty()) kinds.put(k[0], files);
        }
        Set<File> still = new HashSet<>();
        for (List<File> files : kinds.values()) still.addAll(files);
        selected.retainAll(still);
        refresh();
    }

    private List<File> chosen() {
        List<File> out = new ArrayList<>();
        for (List<File> files : kinds.values())
            for (File f : files) if (selected.contains(f)) out.add(f);
        return out;
    }

    private String size(List<File> files) {
        long total = 0;
        for (File f : files) total += f.length();
        return Formatter.formatShortFileSize(this, total);
    }

    private void refresh() {
        rows.clear();
        int total = 0;
        boolean whole = !kinds.isEmpty();
        for (Map.Entry<String, List<File>> k : kinds.entrySet()) {
            rows.add(k.getKey());
            if (expanded.contains(k.getKey())) {
                List<File> files = new ArrayList<>(k.getValue());
                files.sort(sorting());
                String kind = k.getKey();
                int n = columns(kind);
                if (MainActivity.gridded(kind) && (n > 1 || !kind.equals("AUDIO")))
                    for (int at = 0; at < files.size(); at += n)
                        rows.add(files.subList(at, Math.min(at + n, files.size())).toArray(new File[0]));
                else rows.addAll(files);
            }
            total += k.getValue().size();
            whole &= selected.containsAll(k.getValue());
        }
        showSorts();
        adapter.notifyDataSetChanged();
        everything.setVisibility(kinds.isEmpty() ? View.GONE : View.VISIBLE);
        everything.setChecked(whole);
        if (!busy)
            status.setText(kinds.isEmpty() ? "الأرشيف فارغ. كل ما تحذفه يظهر هنا."
                    : selected.isEmpty() ? total + " ملف. اضغط الصنف لعرضه"
                    : "تم تحديد " + selected.size() + " • " + size(chosen()));
        actions.removeAllViews();
        if (kinds.isEmpty()) return;
        actions.addView(button(R.drawable.act_export, "تصدير", Ui.SKY, this::export));
        actions.addView(button(R.drawable.act_restore, "استرجاع", Ui.SKY, this::restore));
        actions.addView(button(R.drawable.act_delete, "حذف نهائي", Ui.ROSE, this::delete));
    }

    private Comparator<File> sorting() {
        if (order == 1) return Comparator.comparingLong(File::lastModified);
        if (order == 2) return Comparator.comparingLong(File::length);
        if (order == 3) return Comparator.comparingLong(File::length).reversed();
        return Comparator.comparingLong(File::lastModified).reversed();
    }

    private void showSorts() {
        sorts.removeAllViews();
        if (kinds.isEmpty()) return;
        String[] names = {"الأحدث", "الأقدم", "الأصغر", "الأكبر"};
        for (int k = 0; k < names.length; k++) {
            int which = k;
            sorts.addView(Ui.chip(this, names[k], order == k, () -> { order = which; refresh(); }));
        }
    }

    private int columns(String kind) {
        int first = kind.equals("IMG") ? 4 : kind.equals("PDF") ? 3 : 1;
        return getSharedPreferences("view", MODE_PRIVATE).getInt("arch_cols_" + kind, first);
    }

    private void view(File f) {
        startActivity(new Intent(this, ViewerActivity.class).putExtra("path", f.getPath()));
    }

    private void toggle(File f) {
        if (!selected.remove(f)) selected.add(f);
        refresh();
    }

    private void thumbnail(ImageView image, File f, int width) {
        String key = f.getPath() + ":" + f.lastModified() + ":" + width;
        image.setTag(key);
        Bitmap have = cache.get(key);
        if (have != null) { image.setImageBitmap(have); return; }
        image.setImageDrawable(null);
        if (Core.type(f.getName()).equals("AUDIO")) {
            image.setImageResource(R.drawable.nav_audio);
            return;
        }
        thumbs.execute(() -> {
            if (!key.equals(image.getTag())) return;
            Bitmap b = MainActivity.picture(f, width);
            if (b == null) return;
            cache.put(key, b);
            runOnUiThread(() -> { if (key.equals(image.getTag())) image.setImageBitmap(b); });
        });
    }

    /** صف من الشبكة: اللمس يحدد، وزر ⤢ يعرض. */
    private View tiles(File[] files, String kind, int width) {
        if (width <= 0) width = getResources().getDisplayMetrics().widthPixels;
        int n = columns(kind), side = width / n;
        LinearLayout line = new LinearLayout(this);
        for (File f : files) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            int gap = Ui.dp(cell, 2), inner = side - 2 * gap;
            cell.setPadding(gap, gap, gap, gap);
            FrameLayout frame = new FrameLayout(this);
            ImageView image = new ImageView(this);
            image.setBackgroundColor(0xFFE1E1E1);
            image.setScaleType(kind.equals("AUDIO") ? ImageView.ScaleType.CENTER_INSIDE
                    : n == 1 || kind.equals("PDF") ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
            thumbnail(image, f, Math.min(inner, 720));
            int corner = Ui.dp(cell, n >= 3 ? 28 : 36);
            CheckBox box = new CheckBox(this);
            box.setButtonDrawable(R.drawable.box_tick);
            box.setClickable(false);
            box.setFocusable(false);
            box.setMinWidth(0);
            box.setMinimumWidth(0);
            box.setMinHeight(0);
            box.setMinimumHeight(0);
            box.setBackgroundColor(Color.argb(110, 0, 0, 0));
            box.setChecked(selected.contains(f));
            FrameLayout.LayoutParams beside = new FrameLayout.LayoutParams(corner, corner, Gravity.TOP | Gravity.END);
            beside.setMarginEnd(corner + gap);
            frame.addView(box, beside);
            TextView expand = Ui.text(this, "⤢", 16);
            expand.setPadding(0, 0, 0, 0);
            expand.setGravity(Gravity.CENTER);
            expand.setTextColor(Color.WHITE);
            expand.setBackgroundColor(Color.argb(110, 0, 0, 0));
            expand.setOnClickListener(v -> view(f));
            frame.addView(expand, new FrameLayout.LayoutParams(corner, corner, Gravity.TOP | Gravity.END));
            boolean tall = n == 1 && !kind.equals("PDF");
            cell.addView(frame, new LinearLayout.LayoutParams(inner, tall
                    ? getResources().getDisplayMetrics().heightPixels * 2 / 5
                    : kind.equals("PDF") ? inner * 4 / 3 : inner));
            String size = Formatter.formatShortFileSize(this, f.length());
            TextView name = Ui.text(this, "", 12);
            name.setText(Ui.red(f.length() == 0 ? Ui.ZERO : n == 1 ? size + " • " + f.getName()
                    : kind.equals("AUDIO") || kind.equals("PDF") ? f.getName() : size));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, 0, 0, 0);
            cell.addView(name, new LinearLayout.LayoutParams(inner, -2));
            cell.setOnClickListener(v -> toggle(f));
            line.addView(cell, new LinearLayout.LayoutParams(side, -2));
        }
        return line;
    }

    private TextView button(int picture, String label, int[] colors, Runnable click) {
        TextView b = Ui.action(this, picture, label, colors, () -> {
            if (selected.isEmpty()) message("حدد أولًا: علامة صح على «تحديد الكل» أو على صنف.");
            else click.run();
        });
        b.setEnabled(!busy);   // ثابتة لا تختفي
        b.setAlpha(busy ? 0.5f : 1f);
        return b;
    }

    private void confirm(String message, Runnable yes) {
        new AlertDialog.Builder(this).setMessage(message)
                .setPositiveButton("نعم", (d, w) -> yes.run())
                .setNegativeButton("إلغاء", null).show();
    }

    private void message(String text) {
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton("حسنًا", null).show();
    }

    private void start(String doing) {
        busy = true;
        refresh();
        status.setText(doing);
    }

    private File downloads() {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
    }

    /** يحفظ نسخة في التنزيلات، ثم يفتح شاشة المشاركة مباشرة. */
    private void export() { prepare(true); }

    /** يحفظ الملف في التنزيلات دائمًا، ثم يشاركه إن طلبت. */
    private void prepare(boolean share) {
        List<File> files = chosen();
        long total = 0;
        for (File f : files) total += f.length();
        if (total + (50L << 20) > root.getUsableSpace()) {
            message("المساحة لا تكفي لتجهيز الملف. حدد عددًا أقل.");
            return;
        }
        String name = "أرشيف صافي " + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        start("جارٍ تجهيز الملف…");
        AlertDialog wait = new AlertDialog.Builder(this)
                .setMessage("جارٍ التجهيز 0%\nلا تغلق التطبيق.")
                .setCancelable(false).show();
        wait.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        work.execute(() -> {
            Archive.Packed packed = null;
            try {
                packed = Archive.pack(root, files, name, Archive.PART, downloads(), n -> runOnUiThread(() ->
                        wait.setMessage("جارٍ التجهيز " + n + "%\nلا تغلق التطبيق.")));
            } catch (Exception failed) { }
            Archive.Packed done = packed;
            if (done != null)
                for (File f : done.parts)
                    MediaScannerConnection.scanFile(getApplicationContext(), new String[]{f.getAbsolutePath()}, null, null);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                wait.dismiss();
                busy = false;
                changed = true;
                refresh();
                if (done == null) { message("تعذر تجهيز الملف."); return; }
                if (done.parts.isEmpty()) { message("كل ملف محدد أكبر من 2 جيجابايت."); return; }
                StringBuilder note = new StringBuilder("حُفظ في «التنزيلات»:");
                for (File f : done.parts) note.append("\n").append(f.getName());
                if (!done.tooBig.isEmpty())
                    note.append("\n\n").append(done.tooBig.size()).append(" ملف أكبر من 2 جيجابايت لم يدخل، فلا تحذفه.");
                if (share && done.tooBig.isEmpty()) deliver(done.parts);
                else if (share)
                    new AlertDialog.Builder(this).setMessage(note)
                            .setPositiveButton("مشاركة", (d, w) -> deliver(done.parts))
                            .setNegativeButton("إغلاق", null).show();
                else message(note.toString());
            });
        });
    }

    /** قائمة المشاركة في الجوال: تختار التطبيق الذي تريد. */
    private void deliver(List<File> parts) {
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : parts) uris.add(OpenProvider.uriFor(f));
        Intent i;
        if (uris.size() == 1) i = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0));
        else i = new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        ClipData clip = ClipData.newRawUri("", uris.get(0));
        for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
        i.setClipData(clip);
        i.setType("application/zip").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(i, "مشاركة")); } catch (Exception e) { message("تعذرت المشاركة."); }
    }

    private void restore() {
        List<File> picked = chosen();
        boolean numbers = false;
        for (File f : picked) numbers |= f.getParentFile().getName().equals("NUM");
        confirm("استرجاع " + picked.size() + "؟"
                + (numbers ? "\nالأرقام تُفتح في تطبيق جهات الاتصال لتستوردها." : ""), () -> {
            start("جارٍ الاسترجاع…");
            work.execute(() -> {
                String text = bringBack(picked);
                runOnUiThread(() -> {
                    busy = false;
                    selected.clear();
                    reload();
                    finishRestore(text);
                });
            });
        });
    }

    private File pendingCards;

    /** يرجع الملفات إلى أماكنها ويجمع الأرقام. يعمل في الخلفية. */
    private String bringBack(List<File> picked) {
        List<File> numbers = new ArrayList<>();
        int done = 0, files = 0;
        for (File f : picked) {
            if (f.getParentFile().getName().equals("NUM")) { numbers.add(f); continue; }
            files++;
            File to = Archive.restore(root, f);
            if (to == null) continue;
            done++;
            MediaScannerConnection.scanFile(getApplicationContext(), new String[]{to.getAbsolutePath()}, null, null);
        }
        if (done > 0) changed = true;
        pendingCards = numbers.isEmpty() ? null : join(numbers);
        String text = files > 0 ? "استُرجع " + done + " من " + files : "";
        if (!numbers.isEmpty() && pendingCards == null) text += "\nتعذر تجهيز الأرقام.";
        return text;
    }

    private void finishRestore(String text) {
        if (!text.isEmpty()) Toast.makeText(this, text, Toast.LENGTH_LONG).show();
        if (pendingCards != null) openCards(pendingCards);
        pendingCards = null;
    }

    /** يجمع بطاقات vcf في ملف واحد. تبقى في الأرشيف حتى تحذفها. */
    private File join(List<File> cards) {
        File dir = new File(root, Archive.DIR + "/" + Archive.OUT);
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        File to = new File(dir, "numbers.vcf");
        try (OutputStream out = new FileOutputStream(to)) {
            for (File f : cards) {
                Files.copy(f.toPath(), out);
                out.write('\n');
            }
            return to;
        } catch (IOException e) { return null; }
    }

    private void openCards(File f) {
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(OpenProvider.uriFor(f), "text/x-vcard")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(i); } catch (Exception e) { message("لا يوجد تطبيق يستورد جهات الاتصال."); }
    }

    private void delete() {
        List<File> files = chosen();
        confirm("حذف " + files.size() + " من الأرشيف نهائيًا؟ لا يمكن التراجع.\n"
                + "إن كنت أرسلتها إلى تليجرام فتأكد أولًا أنها وصلت.", () -> {
            for (File f : files) f.delete();
            selected.clear();
            reload();
        });
    }

    private void pick() {
        if (busy) return;
        if (!allowed()) { askPermission(); return; }
        startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 4);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code == 4 && result == RESULT_OK && data != null) offer(data.getData());
    }

    private void importFrom(Uri uri, boolean everythingBack) {
        start("جارٍ الاستيراد…");
        work.execute(() -> {
            String text;
            List<File> imported = new ArrayList<>();
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                Archive.Unpacked u = Archive.unpack(root, in);
                imported.addAll(u.files);
                text = "استُورد " + u.added + (u.same > 0 ? "\nموجود من قبل: " + u.same : "")
                        + (u.skipped > 0 ? "\nتُجوهل: " + u.skipped : "");
            } catch (Archive.NotSafi e) {
                text = "هذا ليس ملف «أرشيف صافي».";
            } catch (Exception e) {
                text = "تعذر إكمال الاستيراد. تأكد من المساحة ومن سلامة الملف.";
            }
            if (everythingBack && !imported.isEmpty()) text = bringBack(imported);
            String done = text;
            runOnUiThread(() -> {
                busy = false;
                reload();
                if (isFinishing()) return;
                if (everythingBack) finishRestore(done);
                else message(done);
            });
        });
    }

    private class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int p, View old, ViewGroup parent) {
            Object row = rows.get(p);
            if (row instanceof File[]) {
                File[] files = (File[]) row;
                return tiles(files, files[0].getParentFile().getName(), parent.getWidth());
            }
            LinearLayout line = new LinearLayout(ArchiveActivity.this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            int pad = Ui.dp(line, 8);
            line.setPadding(pad, pad / 2, pad, pad / 2);
            CheckBox box = new CheckBox(ArchiveActivity.this);
            Ui.tick(box);
            box.setFocusable(false);
            line.addView(box);
            if (row instanceof String) {
                String kind = (String) row;
                List<File> files = kinds.get(kind);
                String label = kind;
                for (String[] k : Archive.KINDS) if (k[0].equals(kind)) label = k[1];
                TextView t = Ui.text(ArchiveActivity.this, (expanded.contains(kind) ? "▾ " : "◂ ")
                        + label + " (" + files.size() + ") • " + size(files), 17);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                line.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
                if (MainActivity.gridded(kind) && expanded.contains(kind))   // ضغطة: 1 ثم 2 ثم 3 ثم 4
                    line.addView(Ui.chip(ArchiveActivity.this, "▦ " + columns(kind), false, () -> {
                        getSharedPreferences("view", MODE_PRIVATE).edit()
                                .putInt("arch_cols_" + kind, columns(kind) % 4 + 1).apply();
                        refresh();
                    }));
                Ui.card(line);
                box.setChecked(selected.containsAll(files));
                box.setOnClickListener(v -> {
                    if (box.isChecked()) selected.addAll(files); else selected.removeAll(files);
                    refresh();
                });
                line.setOnClickListener(v -> {
                    if (!expanded.remove(kind)) expanded.add(kind);
                    refresh();
                });
                return line;
            }
            File f = (File) row;
            TextView t = Ui.text(ArchiveActivity.this,
                    "", 15);
            t.setText(Ui.red(f.getName() + "\n" + (f.length() == 0 ? Ui.ZERO
                    : Formatter.formatShortFileSize(ArchiveActivity.this, f.length()))));
            t.setSingleLine(false);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            Ui.card(line);
            box.setChecked(selected.contains(f));
            View.OnClickListener toggle = v -> {
                if (!selected.remove(f)) selected.add(f);
                refresh();
            };
            box.setOnClickListener(toggle);
            line.setOnClickListener(toggle);
            line.addView(Ui.chip(ArchiveActivity.this, "عرض", false, () -> startActivity(
                        new Intent(ArchiveActivity.this, ViewerActivity.class).putExtra("path", f.getPath()))));
            return line;
        }
    }
}
