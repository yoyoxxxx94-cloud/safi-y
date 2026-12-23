package com.safi.files;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.File;
import java.text.SimpleDateFormat;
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
    private static final int COLUMNS = 4;
    /** صف في القائمة: Core.Item، أو Header، أو Core.Item[] لصف من شبكة الصور. */
    private final List<Object> rows = new ArrayList<>();
    private final List<Core.Item> visible = new ArrayList<>();   // كل ملفات الصفحة الحالية
    private Button cancel;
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
        cancel = button("إلغاء", v -> { selected.clear(); refresh(); });
        top.addView(cancel);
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
        list.setDividerHeight(0);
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
        visible.clear();
        if (tab.equals("DUP")) {
            if (groups != null)
                for (List<Core.Item> g : groups) {
                    rows.add(new Header(g.size() + " نسخ متطابقة • حجم الواحدة " + size(g.get(0).size), null));
                    visible.addAll(g);
                    boolean images = true;
                    for (Core.Item i : g) images &= Core.type(i.file.getName()).equals("IMG");
                    if (images) addGrid(g);
                    else rows.addAll(g);
                }
        } else {
            if (tab.equals("BIN")) {
                File[] kids = new File(root, Core.TRASH).listFiles();
                if (kids != null)
                    for (File f : kids) if (f.isFile() && !f.getName().equals(".nomedia")) visible.add(new Core.Item(f));
            } else {
                for (Core.Item i : all)
                    if (tab.equals("ALL") || Core.type(i.file.getName()).equals(tab)) visible.add(i);
            }
            visible.sort(bySize ? (a, b) -> Long.compare(b.size, a.size) : (a, b) -> Long.compare(b.time, a.time));
            if (!tab.equals("IMG")) rows.addAll(visible);
            else {   // معرض: عنوان لكل يوم ثم شبكة
                Map<String, List<Core.Item>> days = new LinkedHashMap<>();
                for (Core.Item i : visible)
                    days.computeIfAbsent(bySize ? "الأكبر أولًا" : day(i.time), k -> new ArrayList<>()).add(i);
                for (Map.Entry<String, List<Core.Item>> d : days.entrySet()) {
                    rows.add(new Header(d.getKey(), d.getValue()));
                    addGrid(d.getValue());
                }
            }
        }
        refresh();
    }

    private void addGrid(List<Core.Item> items) {
        for (int k = 0; k < items.size(); k += COLUMNS)
            rows.add(items.subList(k, Math.min(k + COLUMNS, items.size())).toArray(new Core.Item[0]));
    }

    private String day(long time) {
        if (DateUtils.isToday(time)) return "اليوم";
        if (DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS)) return "أمس";
        return new SimpleDateFormat("d MMMM yyyy", new Locale("ar")).format(new Date(time));
    }

    /** يحدّث القائمة والعداد وأزرار الأسفل دون إعادة بناء الصفحة. */
    private void refresh() {
        adapter.notifyDataSetChanged();
        boolean selecting = !selected.isEmpty();
        cancel.setVisibility(selecting ? View.VISIBLE : View.GONE);
        if (!busy && scanned)
            status.setText(selecting ? "تم تحديد " + selected.size() : visible.size() + " ملف");

        actions.removeAllViews();
        if (tab.equals("DUP")) actions.addView(button("حدد النسخ الزائدة", v -> {
            selected.clear();
            if (groups != null)
                for (List<Core.Item> g : groups)
                    for (int k = 1; k < g.size(); k++) selected.add(g.get(k).file);
            refresh();
        }));
        if (!selecting) return;
        if (tab.equals("BIN")) {
            actions.addView(button("استرجاع", v -> restore()));
            actions.addView(button("حذف نهائي", v -> deleteForever()));
        } else {
            actions.addView(button("مشاركة", v -> share()));
            actions.addView(button("حذف", v -> moveToBin()));
            actions.addView(button("المزيد", v -> more()));
        }
    }

    private void more() {
        new AlertDialog.Builder(this)
                .setItems(new String[]{"تحديد الكل", "إعادة تسمية", "معلومات"}, (d, which) -> {
                    if (which == 0) {
                        for (Core.Item i : visible) selected.add(i.file);
                        refresh();
                    } else if (which == 1) rename();
                    else {
                        long total = 0;
                        for (Core.Item i : chosen()) total += i.size;
                        String info = "العدد: " + chosen().size() + "\nالحجم: " + size(total);
                        if (chosen().size() == 1) info += "\n" + chosen().get(0).file.getPath();
                        new AlertDialog.Builder(this).setMessage(info).setPositiveButton("إغلاق", null).show();
                    }
                }).show();
    }

    private void share() {
        ArrayList<Uri> uris = new ArrayList<>();
        for (Core.Item i : chosen()) uris.add(OpenProvider.uriFor(i.file));
        if (uris.isEmpty()) return;
        if (uris.size() > 100) { toast("شارك 100 ملف على الأكثر في المرة"); return; }
        ClipData clip = ClipData.newRawUri("", uris.get(0));
        for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE)
                .setType(tab.equals("IMG") ? "image/*" : "*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(clip);
        startActivity(Intent.createChooser(send, "مشاركة"));
    }

    private List<Core.Item> chosen() {
        List<Core.Item> out = new ArrayList<>();
        for (Core.Item i : visible)
            if (selected.contains(i.file)) out.add(i);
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
                Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                if (b == null) return null;
                int turn = new ExifInterface(f.getPath())
                        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                int degrees = turn == ExifInterface.ORIENTATION_ROTATE_90 ? 90
                        : turn == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                        : turn == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
                if (degrees == 0) return b;
                Matrix m = new Matrix();
                m.postRotate(degrees);
                return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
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

    private static final class Header {
        final String title; final List<Core.Item> items;   // null = بلا مربع تحديد
        Header(String title, List<Core.Item> items) { this.title = title; this.items = items; }
    }

    private void toggle(File f) {
        if (!selected.remove(f)) selected.add(f);
        refresh();
    }

    /** يضع الصورة المصغرة، ويحملها في الخلفية إن لم تكن محفوظة. */
    private void thumbnail(ImageView image, Core.Item item, int width) {
        String key = item.file.getPath() + item.time + ":" + width;
        image.setTag(key);
        Bitmap have = cache.get(key);
        if (have != null) { image.setImageBitmap(have); return; }
        String type = Core.type(item.file.getName());
        boolean drawable = type.equals("IMG") || type.equals("PDF");
        if (drawable) image.setImageDrawable(null);
        else image.setImageResource(android.R.drawable.ic_menu_agenda);
        if (drawable)
            thumbs.execute(() -> {
                if (!key.equals(image.getTag())) return;
                Bitmap b = picture(item.file, width);
                if (b == null) return;
                cache.put(key, b);
                runOnUiThread(() -> { if (key.equals(image.getTag())) image.setImageBitmap(b); });
            });
    }

    private class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return 3; }
        @Override public int getItemViewType(int p) {
            return rows.get(p) instanceof Header ? 0 : rows.get(p) instanceof Core.Item ? 1 : 2;
        }

        @Override public View getView(int p, View old, ViewGroup parent) {
            Object row = rows.get(p);
            if (row instanceof Header) return header((Header) row, (LinearLayout) old);
            if (row instanceof Core.Item) return line((Core.Item) row, (LinearLayout) old);
            return grid((Core.Item[]) row, (LinearLayout) old, parent.getWidth());
        }

        private View header(Header h, LinearLayout line) {
            if (line == null) {
                line = new LinearLayout(MainActivity.this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.addView(text("", 18), new LinearLayout.LayoutParams(0, -2, 1));
                line.addView(new CheckBox(MainActivity.this));
            }
            ((TextView) line.getChildAt(0)).setText(h.title);
            CheckBox box = (CheckBox) line.getChildAt(1);
            box.setOnCheckedChangeListener(null);
            box.setVisibility(h.items == null || selected.isEmpty() ? View.GONE : View.VISIBLE);
            boolean whole = h.items != null;
            if (h.items != null)
                for (Core.Item i : h.items) whole &= selected.contains(i.file);
            box.setChecked(whole);
            box.setOnCheckedChangeListener((v, on) -> {
                for (Core.Item i : h.items)
                    if (on) selected.add(i.file); else selected.remove(i.file);
                refresh();
            });
            return line;
        }

        private View grid(Core.Item[] items, LinearLayout line, int width) {
            if (width <= 0) width = getResources().getDisplayMetrics().widthPixels;
            int side = width / COLUMNS;
            if (line == null) {
                line = new LinearLayout(MainActivity.this);
                for (int k = 0; k < COLUMNS; k++) {
                    FrameLayout cell = new FrameLayout(MainActivity.this);
                    cell.setPadding(dp(1), dp(1), dp(1), dp(1));
                    ImageView image = new ImageView(MainActivity.this);
                    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    image.setBackgroundColor(Color.rgb(225, 225, 225));
                    cell.addView(image, new FrameLayout.LayoutParams(-1, -1));
                    CheckBox box = new CheckBox(MainActivity.this);
                    box.setClickable(false);
                    box.setFocusable(false);
                    cell.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END));
                    TextView expand = text("⤢", 18);
                    expand.setTextColor(Color.WHITE);
                    expand.setBackgroundColor(Color.argb(110, 0, 0, 0));
                    expand.setPadding(dp(8), dp(2), dp(8), dp(2));
                    cell.addView(expand, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
                    line.addView(cell);
                }
            }
            for (int k = 0; k < COLUMNS; k++) {
                FrameLayout cell = (FrameLayout) line.getChildAt(k);
                cell.setLayoutParams(new LinearLayout.LayoutParams(side, side));
                if (k >= items.length) {
                    cell.setVisibility(View.INVISIBLE);
                    cell.getChildAt(0).setTag(null);
                    continue;
                }
                Core.Item item = items[k];
                cell.setVisibility(View.VISIBLE);
                thumbnail((ImageView) cell.getChildAt(0), item, side);
                boolean selecting = !selected.isEmpty();
                CheckBox box = (CheckBox) cell.getChildAt(1);
                box.setVisibility(selecting ? View.VISIBLE : View.GONE);
                box.setChecked(selected.contains(item.file));
                cell.getChildAt(2).setVisibility(selecting ? View.VISIBLE : View.GONE);
                cell.getChildAt(2).setOnClickListener(v -> preview(item));
                cell.setOnClickListener(v -> {
                    if (selected.isEmpty()) preview(item); else toggle(item.file);
                });
                cell.setOnLongClickListener(v -> { toggle(item.file); return true; });
            }
            return line;
        }

        private View line(Core.Item item, LinearLayout line) {
            if (line == null) {
                line = new LinearLayout(MainActivity.this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(dp(8), dp(6), dp(8), dp(6));
                CheckBox box = new CheckBox(MainActivity.this);
                box.setFocusable(false);
                line.addView(box);
                line.addView(new ImageView(MainActivity.this), new LinearLayout.LayoutParams(dp(72), dp(80)));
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
                refresh();
            });
            line.setOnClickListener(v -> {
                if (selected.isEmpty()) preview(item); else toggle(item.file);
            });
            line.setOnLongClickListener(v -> { toggle(item.file); return true; });

            String where = item.file.getParent();
            String name = item.file.getName();
            if (tab.equals("BIN")) {
                where = bin.getString(name, where);
                name = name.replaceFirst("^\\d+__", "");
            }
            ((TextView) line.getChildAt(2)).setText(name + "\n" + size(item.size) + "\n"
                    + where.replace(root.getPath(), "الذاكرة"));
            thumbnail((ImageView) line.getChildAt(1), item, dp(72));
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
