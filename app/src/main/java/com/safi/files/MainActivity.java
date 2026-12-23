package com.safi.files;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String[][] TABS = {
            {"ALL", "الكل"}, {"DUP", "المكرر"}, {"IMG", "الصور"}, {"PDF", "PDF"}, {"DOC", "DOC"},
            {"XLS", "XLS"}, {"PPT", "PPT"}, {"HTML", "HTML"}, {"TXT", "TXT"}, {"OFD", "OFD"}, {"BIN", "السلة"}};

    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbs = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    private File root;
    private SharedPreferences bin;                 // اسم الملف في السلة -> مساره الأصلي
    private List<Core.Item> all = new ArrayList<>();
    private List<List<Core.Item>> groups;          // null = لم يُفحص المكرر بعد
    private final List<Object> rows = new ArrayList<>();   // Core.Item أو عنوان مجموعة
    private final Set<File> selected = new HashSet<>();
    private String tab = "ALL";
    private boolean bySize, busy, scanned;
    private LinearLayout tabBar, actions;
    private TextView status, badge;
    private final Deque<String> history = new ArrayDeque<>();   // للرجوع إلى الصفحة السابقة
    private final BaseAdapter adapter = new Rows();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = Environment.getExternalStorageDirectory();
        bin = getSharedPreferences("bin", Context.MODE_PRIVATE);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout top = new LinearLayout(this);
        status = text("", 16);
        top.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(button("ترتيب", v -> {
            bySize = !bySize;
            toast(bySize ? "الأكبر أولًا" : "الأحدث أولًا");
            show();
        }));
        top.addView(button("تحديث", v -> scan()));
        top.addView(button("الأرقام", v -> startActivity(new Intent(this, ContactsActivity.class))));
        badge = Updater.badge(this);
        top.addView(badge, new LinearLayout.LayoutParams(dp(44), dp(44)));
        page.addView(top);

        tabBar = new LinearLayout(this);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.addView(tabBar);
        page.addView(scroll);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            if (rows.get(pos) instanceof Core.Item) preview((Core.Item) rows.get(pos));
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        page.addView(actions);
        setContentView(page);
        show();
    }

    /** زر رجوع الجوال: يلغي التحديد أولًا، ثم يعود صفحة صفحة، ثم يخرج. */
    @Override public void onBackPressed() {
        if (!selected.isEmpty()) {
            selected.clear();
            show();
        } else if (!history.isEmpty()) {
            tab = history.pop();
            show();
            if (tab.equals("DUP") && groups == null && scanned) findDuplicates();
        } else super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        Updater.check(this, badge, false);
        if (!allowed()) status.setText("اضغط «تحديث» لمنح إذن الملفات");
        else if (!scanned) scan();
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

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        if (allowed()) scan();
    }

    private void scan() {
        if (!allowed()) { askPermission(); return; }
        if (busy) return;
        busy = true;
        status.setText("جارٍ الفحص…");
        work.execute(() -> {
            List<Core.Item> found = Core.scan(root);
            runOnUiThread(() -> {
                all = found; groups = null; scanned = true; busy = false;
                selected.clear();
                show();
                if (tab.equals("DUP")) findDuplicates();
            });
        });
    }

    private void findDuplicates() {
        if (busy) return;
        busy = true;
        status.setText("جارٍ مقارنة المحتوى…");
        List<Core.Item> copy = new ArrayList<>(all);
        work.execute(() -> {
            List<List<Core.Item>> g = Core.duplicates(copy);
            runOnUiThread(() -> { groups = g; busy = false; show(); });
        });
    }

    /** يعيد بناء التبويبات والقائمة والأزرار. */
    private void show() {
        tabBar.removeAllViews();
        for (String[] t : TABS) {
            Button b = button(t[1], v -> {
                if (!tab.equals(t[0])) history.push(tab);
                tab = t[0];
                selected.clear();
                show();
                if (tab.equals("DUP") && groups == null && scanned) findDuplicates();
            });
            b.setTextColor(t[0].equals(tab) ? Color.rgb(0, 90, 200) : Color.DKGRAY);
            tabBar.addView(b);
        }

        rows.clear();
        if (tab.equals("DUP")) {
            if (groups != null)
                for (List<Core.Item> g : groups) {
                    rows.add(g.size() + " نسخ متطابقة • حجم الواحدة " + size(g.get(0).size));
                    rows.addAll(g);
                }
        } else {
            List<Core.Item> items = new ArrayList<>();
            if (tab.equals("BIN")) {
                File[] kids = new File(root, Core.TRASH).listFiles();
                if (kids != null)
                    for (File f : kids) if (f.isFile() && !f.getName().equals(".nomedia")) items.add(new Core.Item(f));
            } else {
                for (Core.Item i : all)
                    if (tab.equals("ALL") || Core.type(i.file.getName()).equals(tab)) items.add(i);
            }
            items.sort(bySize ? (a, b) -> Long.compare(b.size, a.size) : (a, b) -> Long.compare(b.time, a.time));
            rows.addAll(items);
        }
        adapter.notifyDataSetChanged();

        actions.removeAllViews();
        if (tab.equals("BIN")) {
            actions.addView(button("استرجاع", v -> restore()));
            actions.addView(button("حذف نهائي", v -> deleteForever()));
        } else {
            if (tab.equals("DUP")) actions.addView(button("حدد النسخ الزائدة", v -> {
                selected.clear();
                if (groups != null)
                    for (List<Core.Item> g : groups)
                        for (int k = 1; k < g.size(); k++) selected.add(g.get(k).file);
                counts();
                adapter.notifyDataSetChanged();
            }));
            actions.addView(button("نقل للسلة", v -> moveToBin()));
            actions.addView(button("إعادة تسمية", v -> rename()));
        }
        if (!busy && scanned) counts();
    }

    private void counts() {
        int n = 0;
        for (Object r : rows) if (r instanceof Core.Item) n++;
        status.setText(n + " ملف • المحدد " + selected.size());
    }

    private List<Core.Item> chosen() {
        List<Core.Item> out = new ArrayList<>();
        for (Object r : rows)
            if (r instanceof Core.Item && selected.contains(((Core.Item) r).file)) out.add((Core.Item) r);
        return out;
    }

    private void confirm(String message, Runnable yes) {
        new AlertDialog.Builder(this).setMessage(message)
                .setPositiveButton("نعم", (d, w) -> yes.run())
                .setNegativeButton("إلغاء", null).show();
    }

    private void moveToBin() {
        List<Core.Item> picked = chosen();
        if (busy || picked.isEmpty()) return;
        boolean dup = tab.equals("DUP");
        confirm("نقل " + picked.size() + " ملف إلى السلة؟", () -> {
            busy = true;
            status.setText("جارٍ النقل…");
            Set<File> marked = new HashSet<>(selected);
            List<List<Core.Item>> g = groups;
            work.execute(() -> {
                Set<File> gone = new HashSet<>();
                for (Core.Item i : picked) {
                    if (dup) {   // لا نحذف آخر نسخة أبدًا
                        boolean safe = false;
                        for (List<Core.Item> group : g)
                            if (group.contains(i)) safe = Core.safeToRemove(i, group, marked);
                        if (!safe) continue;
                    }
                    File to = Core.trash(root, i.file);
                    if (to == null) continue;
                    bin.edit().putString(to.getName(), i.file.getAbsolutePath()).commit();
                    gone.add(i.file);
                    rescan(i.file);
                }
                runOnUiThread(() -> {
                    busy = false;
                    forget(gone);
                    selected.clear();
                    show();
                    int kept = picked.size() - gone.size();
                    toast("نُقل " + gone.size() + (kept > 0 ? " وبقي " + kept + " (آخر نسخة أو تعذر نقله)" : ""));
                });
            });
        });
    }

    private void forget(Set<File> gone) {
        all.removeIf(i -> gone.contains(i.file));
        if (groups != null) {
            for (List<Core.Item> g : groups) g.removeIf(i -> gone.contains(i.file));
            groups.removeIf(g -> g.size() < 2);
        }
    }

    private void restore() {
        if (busy) return;
        int done = 0;
        for (Core.Item i : chosen()) {
            String path = bin.getString(i.file.getName(), null);
            if (path == null)   // ضاع السجل: يعاد إلى مجلد التنزيلات باسمه
                path = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        i.file.getName().replaceFirst("^\\d+__", "")).getPath();
            File to = Core.restore(i.file, new File(path));
            if (to == null) continue;
            bin.edit().remove(i.file.getName()).apply();
            rescan(to);
            done++;
        }
        toast("استُرجع " + done);
        selected.clear();
        scan();
    }

    private void deleteForever() {
        List<Core.Item> picked = chosen();
        if (picked.isEmpty()) return;
        confirm("حذف " + picked.size() + " ملف نهائيًا؟ لا يمكن التراجع.", () -> {
            for (Core.Item i : picked)
                if (i.file.delete()) bin.edit().remove(i.file.getName()).apply();
            selected.clear();
            show();
        });
    }

    private void rename() {
        List<Core.Item> picked = chosen();
        if (busy || picked.size() != 1) { toast("حدد ملفًا واحدًا"); return; }
        File from = picked.get(0).file;
        String name = from.getName();
        int dot = name.lastIndexOf('.');
        String ext = dot > 0 ? name.substring(dot) : "";
        EditText input = new EditText(this);
        input.setText(dot > 0 ? name.substring(0, dot) : name);
        new AlertDialog.Builder(this).setTitle("الاسم الجديد").setView(input)
                .setPositiveButton("حفظ", (d, w) -> {
                    String s = input.getText().toString().trim();
                    File to = new File(from.getParentFile(), s + ext);
                    if (s.isEmpty() || s.contains("/") || s.startsWith(".") || to.exists() || !from.renameTo(to)) {
                        toast("تعذرت التسمية");
                        return;
                    }
                    rescan(from);
                    rescan(to);
                    selected.clear();
                    scan();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private void rescan(File f) {
        MediaScannerConnection.scanFile(getApplicationContext(), new String[]{f.getAbsolutePath()}, null, null);
    }

    /** الصورة نفسها أو الصفحة الأولى من PDF، بعرض تقريبي. يعيد null إن تعذر. */
    private static Bitmap picture(File f, int width) {
        try {
            String type = Core.type(f.getName());
            if (type.equals("IMG")) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(f.getPath(), o);
                o.inSampleSize = 1;
                while (o.outWidth / (o.inSampleSize * 2) >= width || o.outHeight / o.inSampleSize > 4096)
                    o.inSampleSize *= 2;
                o.inJustDecodeBounds = false;
                return BitmapFactory.decodeFile(f.getPath(), o);
            }
            if (type.equals("PDF")) {
                try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                     PdfRenderer pdf = new PdfRenderer(fd);
                     PdfRenderer.Page page = pdf.openPage(0)) {
                    int height = Math.max(1, Math.min(width * 3, width * page.getHeight() / page.getWidth()));
                    Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    b.eraseColor(Color.WHITE);
                    page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    return b;
                }
            }
        } catch (Exception | OutOfMemoryError damagedOrLocked) { }
        return null;
    }

    private void preview(Core.Item item) {
        String type = Core.type(item.file.getName());
        if (tab.equals("BIN") || !(type.equals("IMG") || type.equals("PDF"))) {
            if (tab.equals("BIN")) toast("استرجع الملف لفتحه");
            else open(item.file);
            return;
        }
        int width = Math.min(1200, getResources().getDisplayMetrics().widthPixels);
        thumbs.execute(() -> {
            Bitmap b = picture(item.file, width);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (b == null) { toast("تعذرت المعاينة (قد يكون محميًا أو تالفًا)"); return; }
                ImageView v = new ImageView(this);
                v.setImageBitmap(b);
                v.setAdjustViewBounds(true);
                ScrollView s = new ScrollView(this);
                s.addView(v);
                new AlertDialog.Builder(this).setTitle(item.file.getName()).setView(s)
                        .setPositiveButton("فتح", (d, w) -> open(item.file))
                        .setNegativeButton("إغلاق", null).show();
            });
        });
    }

    private void open(File f) {
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(OpenProvider.uriFor(f), OpenProvider.mime(f.getName()))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(i); } catch (Exception e) { toast("لا يوجد تطبيق يفتح هذا الملف"); }
    }

    private class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int p) { return rows.get(p) instanceof String ? 0 : 1; }

        @Override public View getView(int p, View old, ViewGroup parent) {
            Object row = rows.get(p);
            if (row instanceof String) {
                TextView t = old != null ? (TextView) old : text("", 14);
                t.setBackgroundColor(Color.rgb(232, 238, 248));
                t.setText((String) row);
                return t;
            }
            Core.Item item = (Core.Item) row;
            LinearLayout line = (LinearLayout) old;
            if (line == null) {
                line = new LinearLayout(MainActivity.this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(dp(8), dp(6), dp(8), dp(6));
                CheckBox box = new CheckBox(MainActivity.this);
                box.setFocusable(false);
                line.addView(box);
                line.addView(new ImageView(MainActivity.this), new LinearLayout.LayoutParams(dp(56), dp(72)));
                TextView t = text("", 14);
                t.setMaxLines(4);
                t.setEllipsize(TextUtils.TruncateAt.END);
                line.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            }
            CheckBox box = (CheckBox) line.getChildAt(0);
            box.setOnCheckedChangeListener(null);
            box.setChecked(selected.contains(item.file));
            box.setOnCheckedChangeListener((v, on) -> {
                if (on) selected.add(item.file); else selected.remove(item.file);
                counts();
            });

            String where = item.file.getParent();
            if (tab.equals("BIN")) where = bin.getString(item.file.getName(), where);
            ((TextView) line.getChildAt(2)).setText(item.file.getName().replaceFirst(
                    tab.equals("BIN") ? "^\\d+__" : "^$", "")
                    + "\n" + size(item.size) + "\n" + where.replace(root.getPath(), "الذاكرة"));

            ImageView image = (ImageView) line.getChildAt(1);
            String key = item.file.getPath() + item.time;
            image.setTag(key);
            Bitmap have = cache.get(key);
            String type = Core.type(item.file.getName());
            if (have != null) image.setImageBitmap(have);
            else {
                image.setImageResource(android.R.drawable.ic_menu_agenda);
                if (type.equals("IMG") || type.equals("PDF"))
                    thumbs.execute(() -> {
                        if (!key.equals(image.getTag())) return;
                        Bitmap b = picture(item.file, dp(56));
                        if (b == null) return;
                        cache.put(key, b);
                        runOnUiThread(() -> { if (key.equals(image.getTag())) image.setImageBitmap(b); });
                    });
            }
            return line;
        }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private String size(long n) { return Formatter.formatFileSize(this, n); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }
}
