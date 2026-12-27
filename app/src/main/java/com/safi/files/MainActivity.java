package com.safi.files;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import java.util.Objects;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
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
    /** تظهر في «المزيد» حين تُخرج من الأسفل. */
    private static final String[][] MAIN = {
            {"VID", "الفيديو", "كل مقاطع الفيديو."}, {"IMG", "الصور", "كل الصور عدا لقطات الشاشة."},
            {"AUDIO", "الصوتيات", "الأغاني والتسجيلات."}, {"NUM", "الأرقام", "جهات الاتصال والمكرر منها."}};
    private static final String[] PREFS = {"PREFS", "تفضيلات", "اختر الأيقونات الأربع التي تظهر في الأسفل."};

    /** أقسام «المزيد»: الرمز، الاسم، شرح مبسط. */
    private static final String[][] MORE = {
            {"SAVED", "أرقامي المحفوظة", "نسخ من جهات اتصال اخترت حفظها."},
            {"LEFT", "المخلفات", "مجلدات فارغة وملفات تثبيت ومؤقتة، وبقايا قد تكون لتطبيقات محذوفة."},
            {"EMPTY", "المجلدات الفارغة", "مجلدات لا شيء فيها. مجلدات الجوال الأساسية وواتساب وتليجرام لا تظهر."},
            {"SHOT", "لقطات الشاشة", "صور التقطتها لشاشة الجوال. كثير منها مؤقت."},
            {"PDF", "PDF", "مستندات ثابتة التنسيق."},
            {"OFFICE", "أوفيس", "ملفات Word وExcel وPowerPoint."},
            {"HTML", "ملفات HTML", "صفحات ويب أو برامج صغيرة تفتح في المتصفح."},
            {"MHT", "صفحات محفوظة MHT", "صفحات من الإنترنت حفظتها من كروم لقراءتها دون اتصال."},
            {"TXT", "ملفات نصية TXT وMD", "ملاحظات ونصوص بسيطة. وملفات MD مثل README تشرح البرامج والمشاريع."},
            {"ZIP", "ملفات مضغوطة ZIP", "حقيبة تجمع عدة ملفات. قد تكون مشروعًا أو نسخة احتياطية، فافتحها قبل حذفها."},
            {"BACKUP", "نسخ احتياطية", "ملفات لاسترجاع إعداداتك أو بياناتك. تأكد أنك لا تحتاجها قبل حذفها."},
            {"APK", "تطبيقات APK", "ملفات تثبيت التطبيقات. بعد التثبيت لا تحتاجها غالبًا."},
            {"JSON", "ملفات JSON", "بيانات تحفظها التطبيقات، وكثير منها نسخ احتياطية. انتبه قبل حذفها."},
            {"CODE", "ملفات برمجة", "أكواد برمجية (js وpy وغيرها). تهم من يبرمج أو يصنع تطبيقًا."},
            {"SVG", "رسومات SVG", "رسوم وشعارات تكبر دون أن تتشوه."},
            {"D3", "مجسمات ثلاثية الأبعاد", "نماذج مثل الطائرات (glb وstl) للعرض أو الطباعة ثلاثية الأبعاد."},
            {"SKILL", "مهارات SKILL", "تعليمات جاهزة تُضاف إلى مساعد ذكي مثل Claude."},
            {"OFD", "ملفات OFD", "مستند ثابت التنسيق يشبه PDF، وأصله صيني."},
            {"EBOOK", "كتب إلكترونية", "كتب بصيغة epub وmobi."},
            {"CARD", "جهات ومواعيد", "ملفات vcf لجهات الاتصال، وics للمواعيد."},
            {"DESIGN", "ملفات تصميم", "ملفات psd وai وcdr."},
            {"FONT", "خطوط", "ملفات ttf وotf."},
            {"OTHER", "ملفات أخرى", "أنواع غير معروفة أو بلا امتداد. اضغط الملف لتختار تطبيقًا يفتحه."}};

    /** رسمة القسم، في «المزيد» وفي الأرشيف. */
    static int icon(String section) {
        switch (section) {
            case "IMG": return R.drawable.nav_img;
            case "VID": return R.drawable.nav_vid;
            case "AUDIO": return R.drawable.nav_audio;
            case "NUM": return R.drawable.nav_num;
            case "SAVED": return R.drawable.cat_saved;
            case "PREFS": return R.drawable.cat_prefs;
            case "DOC": case "XLS": case "PPT": return R.drawable.cat_office;
            case "LEFT": return R.drawable.cat_left;
            case "EMPTY": return R.drawable.cat_empty;
            case "SHOT": return R.drawable.nav_shot;
            case "PDF": return R.drawable.cat_pdf;
            case "OFFICE": return R.drawable.cat_office;
            case "HTML": return R.drawable.cat_html;
            case "MHT": return R.drawable.cat_mht;
            case "TXT": return R.drawable.cat_txt;
            case "ZIP": return R.drawable.cat_zip;
            case "BACKUP": return R.drawable.cat_backup;
            case "APK": return R.drawable.cat_apk;
            case "JSON": return R.drawable.cat_json;
            case "CODE": return R.drawable.cat_code;
            case "SVG": return R.drawable.cat_svg;
            case "D3": return R.drawable.cat_d3;
            case "SKILL": return R.drawable.cat_skill;
            case "OFD": return R.drawable.cat_ofd;
            case "EBOOK": return R.drawable.cat_ebook;
            case "CARD": return R.drawable.cat_card;
            case "DESIGN": return R.drawable.cat_design;
            case "FONT": return R.drawable.cat_font;
            default: return R.drawable.cat_other;
        }
    }

    private final Map<String, Integer> counts = new HashMap<>();
    private int leftovers, emptyFolders;           // أعداد لصفحة المزيد
    private String office = "";                    // فرز أوفيس: "" الكل، أو DOC أو XLS أو PPT
    private static final String[][] OFFICE = {{"", "الكل"}, {"DOC", "Word"}, {"XLS", "Excel"}, {"PPT", "PowerPoint"}};
    private final Map<String, String> inside = new HashMap<>();   // ملخص محتوى كل ZIP

    private static boolean isZip(File f) { return f.getName().toLowerCase(Locale.ROOT).endsWith(".zip"); }

    /** مثل: بداخله: صوت 3، صور 2 */
    private static String summary(List<String> names) {
        if (names == null) return "تعذرت قراءة محتواه";
        if (names.isEmpty()) return "فارغ";
        String[][] kinds = {{"AUDIO", "صوت"}, {"VID", "فيديو"}, {"IMG", "صور"}, {"PDF", "PDF"}, {"HTML", "HTML"}};
        Map<String, Integer> found = new HashMap<>();
        for (String n : names) found.merge(Core.type(n), 1, Integer::sum);
        StringBuilder out = new StringBuilder("بداخله: ");
        int rest = names.size();
        for (String[] k : kinds)
            if (found.containsKey(k[0])) {
                out.append(k[1]).append(' ').append(found.get(k[0])).append("، ");
                rest -= found.get(k[0]);
            }
        if (rest > 0) out.append("ملفات أخرى ").append(rest);
        else out.setLength(out.length() - 2);
        return out.toString();
    }

    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbs = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    private File root;
    private SharedPreferences bin;                 // اسم الملف في السلة -> مساره الأصلي
    private SharedPreferences view;                // تفضيلات العرض
    /** كم مرة فُتح كل ملف ومتى: في الذاكرة فقط، تزول بإزالة التطبيق من الخلفية. */
    private static final Map<String, Integer> opened = new HashMap<>();
    private static final Map<String, Long> openedAt = new HashMap<>();
    private List<Core.Item> all = new ArrayList<>();
    private final Set<String> originals = new HashSet<>();   // صور لها نسخة مخففة بجوارها
    private final Map<String, List<List<Core.Item>>> found = new HashMap<>();   // المكرر لكل نوع
    /** صف في القائمة: Core.Item، أو Header، أو Core.Item[] لصف من الشبكة، أو String[] لقسم. */
    private final List<Object> rows = new ArrayList<>();
    private final List<Core.Item> visible = new ArrayList<>();
    private final Set<File> selected = new HashSet<>();
    private final Deque<String> history = new ArrayDeque<>();
    private String tab = "VID";
    private int order;                             // 0 الأحدث، 1 الأقدم، 2 الأصغر، 3 الأكبر
    private boolean dups, busy, scanned;
    private boolean picking, weekly;               // مربع «تحديد»، ويوم أو أسبوع
    private File card;                             // بطاقة الذاكرة إن وُجدت
    private boolean onCard;
    private LinearLayout selectRow;
    private TextView byDay, byWeek;
    private LinearLayout filters, actions, navHolder;
    private TextView title, status, cancel;
    private LinearLayout archiveButton;
    private LinearLayout top;
    private Updater.Btn update, refreshButton;
    private TextView dupButton;
    private final List<Runnable> waiting = new ArrayList<>();   // تنتظر انتهاء الفحص
    private CheckBox pick;
    private final BaseAdapter adapter = new Rows();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = Environment.getExternalStorageDirectory();
        bin = getSharedPreferences("bin", Context.MODE_PRIVATE);
        view = getSharedPreferences("view", Context.MODE_PRIVATE);
        getSharedPreferences("opened", Context.MODE_PRIVATE).edit().clear().apply();   // علامات الإصدارات السابقة
        if (b == null && Intent.ACTION_MAIN.equals(getIntent().getAction())) {
            opened.clear();
            openedAt.clear();
        }
        String asked = getIntent().getStringExtra("page");
        List<String> slots = NavPrefs.slots(this);
        tab = "MORE";
        for (String key : slots)
            if (!outside(key)) { tab = key; break; }
        if (asked != null && !outside(asked)) tab = asked;
        else if (asked != null) tab = "MORE";

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        Ui.paper(this, page);

        top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(8), dp(8), dp(4));
        title = text("", 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        Ui.gradientText(title);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(top);
        LinearLayout updates = Updater.bar(this, "الفيديو", R.drawable.nav_vid, this::refreshAll);
        refreshButton = Updater.pageButton(updates);
        update = Updater.appButton(this, updates);
        dupButton = Ui.duplicates(this, updates, () -> { dups = !dups; selected.clear(); show(); });
        page.addView(updates);
        archiveButton = Ui.archiveButton(this, updates);

        filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.VERTICAL);
        page.addView(filters);

        LinearLayout info = new LinearLayout(this);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setPadding(dp(8), 0, dp(8), 0);
        selectRow = new LinearLayout(this);
        selectRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView word = text("تحديد", 15);
        word.setTypeface(Typeface.DEFAULT_BOLD);
        word.setPadding(dp(4), 0, 0, 0);
        selectRow.addView(word);
        pick = new CheckBox(this);
        Ui.tick(pick);
        pick.setOnClickListener(v -> {
            picking = pick.isChecked();
            weekly = false;
            if (!picking) selected.clear();
            show();
        });
        selectRow.addView(pick);
        byDay = Ui.chip(this, "يوم", false, () -> choose(false));
        byWeek = Ui.chip(this, "أسبوع", false, () -> choose(true));
        selectRow.addView(byDay);
        selectRow.addView(byWeek);
        info.addView(selectRow);
        status = text("", 14);
        info.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        cancel = Ui.chip(this, "إلغاء", false, () -> { selected.clear(); refresh(); });
        info.addView(cancel);
        page.addView(info);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setDividerHeight(0);
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        page.addView(actions);
        navHolder = new LinearLayout(this);
        page.addView(navHolder);
        setContentView(page);
        show();
        if (b == null && asked != null && outside(asked)) go(asked);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String asked = i.getStringExtra("page");
        if (asked != null) go(asked);
    }

    /** أقسام تفتح في صفحة مستقلة. */
    private static boolean outside(String key) {
        return key.equals("NUM") || key.equals("SAVED") || key.equals("LEFT") || key.equals("EMPTY");
    }

    private void go(String next) {
        if (next.equals("PREFS")) { preferences(); return; }
        if (next.equals("NUM") || next.equals("SAVED")) {
            startActivity(new Intent(this, ContactsActivity.class).putExtra("saved", next.equals("SAVED")));
            overridePendingTransition(0, 0);
            return;
        }
        if (next.equals("LEFT") || next.equals("EMPTY")) {
            startActivity(new Intent(this, LeftoversActivity.class).putExtra("folders", next.equals("EMPTY")));
            return;
        }
        if (!next.equals(tab)) history.push(tab);
        tab = next;
        dups = false;
        picking = false;
        selected.clear();
        show();
    }

    /** الأيقونات الأربع بالعرض كما في الأسفل. اضغط إحداها لتغييرها. */
    private void preferences() {
        android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout sheet = sheet("أيقونات الأسفل", "اضغط الأيقونة التي تريد تغييرها");
        List<String> slots = NavPrefs.slots(this);
        LinearLayout line = new LinearLayout(this);
        for (int k = 0; k < 4; k++) {
            int slot = k;
            line.addView(tile(slots.get(k), String.valueOf(k + 1), 0, () -> {
                dialog.dismiss();
                replace(slot);
            }));
        }
        sheet.addView(line);
        LinearLayout sound = new LinearLayout(this);
        sound.setPadding(0, dp(12), 0, 0);
        sound.addView(pill(Sounds.on(this) ? "صوت الحذف: يعمل" : "صوت الحذف: متوقف", false, () -> {
            Sounds.set(this, !Sounds.on(this));
            Sounds.deleted(this);   // يسمعه عند تشغيله
            dialog.dismiss();
            preferences();
        }));
        sheet.addView(sound);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, dp(12), 0, 0);
        buttons.addView(pill("تم", true, dialog::dismiss));
        buttons.addView(pill("الترتيب الأصلي", false, () -> {
            NavPrefs.reset(this);
            dialog.dismiss();
            show();
            preferences();
        }));
        sheet.addView(buttons);
        open(dialog, sheet);
    }

    /** كل الأقسام مربعات برسماتها. المحدد بإطار، وما في الأسفل باهت. */
    private void replace(int slot) {
        android.app.Dialog dialog = new android.app.Dialog(this);
        List<String> slots = NavPrefs.slots(this);
        LinearLayout sheet = sheet("ضع في المكان " + (slot + 1), "المحددة الآن: " + NavPrefs.label(slots.get(slot)));
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line = null;
        for (int k = 0; k < NavPrefs.ALL.length; k++) {
            if (k % 4 == 0) grid.addView(line = new LinearLayout(this));
            String key = NavPrefs.ALL[k][0];
            int look = key.equals(slots.get(slot)) ? 1 : slots.contains(key) ? 2 : 0;
            line.addView(tile(key, "", look, () -> {
                NavPrefs.put(this, slot, key);
                dialog.dismiss();
                show();
                preferences();
            }));
        }
        for (int k = NavPrefs.ALL.length; k % 4 != 0; k++)
            line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(grid);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1,
                getResources().getDisplayMetrics().heightPixels * 3 / 5));
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, dp(12), 0, 0);
        buttons.addView(pill("رجوع", false, () -> { dialog.dismiss(); preferences(); }));
        sheet.addView(buttons);
        open(dialog, sheet);
    }

    private LinearLayout sheet(String title, String note) {
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(Ui.box(sheet, 0xFFEDF4FC, 24, 0));
        sheet.setPadding(dp(10), dp(12), dp(10), dp(14));
        TextView head = text(title, 18);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setGravity(Gravity.CENTER);
        head.setPadding(0, 0, 0, 0);
        sheet.addView(head);
        TextView under = text(note, 13);
        under.setTextColor(Color.GRAY);
        under.setGravity(Gravity.CENTER);
        sheet.addView(under);
        return sheet;
    }

    /** look: 0 عادي، 1 المحدد، 2 موجود في الأسفل. */
    private View tile(String key, String number, int look, Runnable click) {
        int ink = look == 2 ? Color.rgb(138, 147, 166) : Ui.BLUE;
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.box(box, look == 1 ? 0xFFE5EEFA : look == 2 ? 0xFFEEF1F6 : Color.WHITE,
                16, look == 1 ? Ui.BLUE : 0));
        TextView t = text(NavPrefs.label(key), 12);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(ink);
        t.setPadding(0, dp(12), 0, dp(10));
        t.setCompoundDrawablesWithIntrinsicBounds(0, icon(key), 0, 0);
        t.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(ink));
        t.setCompoundDrawablePadding(dp(4));
        box.addView(t, new FrameLayout.LayoutParams(-1, -2));
        if (!number.isEmpty()) {
            TextView n = text(number, 11);
            n.setTextColor(Color.GRAY);
            n.setPadding(dp(8), dp(2), dp(8), 0);
            box.addView(n, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
        }
        box.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(3), dp(3), dp(3), dp(3));
        box.setLayoutParams(p);
        return box;
    }

    private TextView pill(String label, boolean full, Runnable click) {
        TextView t = text(label, 14);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        Ui.mark(t, false);
        if (full) {
            t.setTextColor(Color.WHITE);
            t.setBackground(Ui.fade(t, Ui.SKY, android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, 20));
        }
        t.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(p);
        return t;
    }

    private void open(android.app.Dialog dialog, LinearLayout sheet) {
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(sheet);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        dialog.show();
        dialog.getWindow().setLayout(getResources().getDisplayMetrics().widthPixels - dp(24), -2);
    }

    /** بطاقات «المزيد»: ما ليس في الأسفل، ثم «تفضيلات». */
    private List<String[]> moreRows() {
        List<String> slots = NavPrefs.slots(this);
        List<String[]> out = new ArrayList<>();
        for (String[] m : MAIN) if (!slots.contains(m[0])) out.add(m);
        for (String[] m : MORE) if (!slots.contains(m[0])) out.add(m);
        out.add(PREFS);
        return out;
    }

    private int contacts() {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return -1;
        try (android.database.Cursor c = getContentResolver().query(
                android.provider.ContactsContract.Contacts.CONTENT_URI,
                new String[]{android.provider.ContactsContract.Contacts._ID},
                android.provider.ContactsContract.Contacts.HAS_PHONE_NUMBER + "=1", null, null)) {
            return c == null ? -1 : c.getCount();
        } catch (Exception e) { return -1; }
    }

    /** زر رجوع الجوال: يلغي التحديد أولًا، ثم يعود صفحة صفحة، ثم يخرج. */
    @Override public void onBackPressed() {
        if (picking || !selected.isEmpty()) {
            picking = false;
            selected.clear();
            show();
        } else if (dups) {
            dups = false;
            show();
        } else if (!history.isEmpty()) {
            tab = history.pop();
            show();
        } else super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        Updater.check(this, update, false);
        markSwiped();
        adapter.notifyDataSetChanged();
        Ui.count(archiveButton);
        List<File> cards = Cards.find(this);
        File now = cards.isEmpty() ? null : cards.get(0);
        if (!Objects.equals(now, card)) {
            card = now;
            if (onCard) { onCard = false; scanned = false; }
            show();
        }
        if (!allowed()) status.setText("اضغط «تحديث» لمنح إذن الملفات");
        else if (!scanned || ArchiveActivity.changed) {
            ArchiveActivity.changed = false;
            scan();
        }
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

    private void refreshAll(Runnable done) {
        waiting.add(done);
        if (dups) {   // التحديث يفصل «المكررة»
            dups = false;
            selected.clear();
            show();
        }
        if (allowed() && busy) return;
        scan();
        if (!busy) finishWaiting();
    }

    private void finishWaiting() {
        for (Runnable r : waiting) r.run();
        waiting.clear();
    }

    private void scan() {
        if (!allowed()) { askPermission(); return; }
        if (busy) return;
        busy = true;
        status.setText("جارٍ الفحص…");
        boolean fromCard = onCard;
        File source = fromCard ? card : root;
        work.execute(() -> {
            Archive.adopt(root, bin.getAll());   // ما في السلة القديمة يصير في الأرشيف
            List<Core.Item> files = Core.scan(source);
            int left = Leftovers.find(root, name -> {
                try { getPackageManager().getPackageInfo(name, 0); return true; }
                catch (PackageManager.NameNotFoundException no) { return false; }
            }).count();
            int hollow = Leftovers.emptyFolders(root).size() + (card == null ? 0 : Leftovers.emptyFolders(card).size());
            runOnUiThread(() -> {
                if (fromCard != onCard) { busy = false; scan(); return; }
                leftovers = left;
                emptyFolders = hollow;
                all = files; found.clear(); scanned = true; busy = false;
                selected.clear();
                Ui.count(archiveButton);
                show();
                finishWaiting();
            });
        });
    }

    private void findDuplicates(String type) {
        if (busy) return;
        busy = true;
        status.setText("جارٍ مقارنة المحتوى…");
        List<Core.Item> copy = ofType(type);
        work.execute(() -> {
            List<List<Core.Item>> g = Core.duplicates(copy);
            runOnUiThread(() -> { found.put(type, g); busy = false; show(); });
        });
    }

    private List<Core.Item> ofType(String type) {
        List<Core.Item> out = new ArrayList<>();
        for (Core.Item i : all) {
            String kind = Core.kind(i.file);
            if (type.equals("OFFICE") ? (office.isEmpty()
                    ? kind.equals("DOC") || kind.equals("XLS") || kind.equals("PPT") : kind.equals(office))
                    : kind.equals(type)) out.add(i);
        }
        return out;
    }

    private Comparator<Core.Item> sorting() {
        if (order == 1) return (a, b) -> Long.compare(a.time, b.time);
        if (order == 2) return (a, b) -> Long.compare(a.size, b.size);
        if (order == 3) return (a, b) -> Long.compare(b.size, a.size);
        return (a, b) -> Long.compare(b.time, a.time);
    }

    private String name(String type) {
        if (type.equals("IMG")) return "الصور";
        if (type.equals("VID")) return "الفيديو";
        if (type.equals("AUDIO")) return "الصوتيات";
        if (type.equals("MORE")) return "المزيد";
        if (type.equals("NUM")) return "الأرقام";
        for (String[] m : MORE) if (m[0].equals(type)) return m[1];
        return type;
    }

    /** يعيد بناء العنوان والمرشحات والقائمة. */
    private void show() {
        originals.clear();
        for (Core.Item i : all) {
            String path = i.file.getPath();
            int at = path.indexOf(Shrink.MARK, path.lastIndexOf('/') + 1);
            if (at > 0) originals.add(path.substring(0, at));
        }
        title.setText(name(tab));
        // لا عنوان: زر التحديث يحمل اسم الصفحة وأيقونتها
        top.setVisibility(View.GONE);
        ((View) top.getParent()).setPadding(0, dp(8), 0, 0);
        dupButton.setVisibility(tab.equals("MORE") ? View.GONE : View.VISIBLE);
        Ui.mark(dupButton, dups);
        update.setVisibility(tab.equals(NavPrefs.slots(this).get(0)) ? View.VISIBLE : View.GONE);
        refreshButton.page(tab.equals("MORE") ? "أخرى" : name(tab), tab.equals("MORE") ? R.drawable.sync : icon(tab));
        archiveButton.setVisibility(tab.equals("MORE") ? View.VISIBLE : View.GONE);
        navHolder.removeAllViews();
        navHolder.addView(Ui.nav(this, tab, this::go), new LinearLayout.LayoutParams(-1, -2));

        filters.removeAllViews();
        if (!tab.equals("MORE")) {
            if (tab.equals("OFFICE")) {
                LinearLayout sorts = new LinearLayout(this);
                sorts.setPadding(dp(8), 0, dp(8), 0);
                for (String[] kind : OFFICE)
                    sorts.addView(Ui.chip(this, kind[1], office.equals(kind[0]), () -> {
                        office = kind[0];
                        found.remove("OFFICE");
                        selected.clear();
                        show();
                    }));
                filters.addView(sorts);
            }
            LinearLayout chips = new LinearLayout(this);
            chips.setGravity(Gravity.CENTER_VERTICAL);
            chips.setPadding(dp(8), 0, dp(8), 0);
            String[] orders = {"الأحدث", "الأقدم", "الأصغر", "الأكبر"};
            for (int k = 0; k < orders.length; k++) {   // كلها في سطر واحد دون سحب
                int which = k;
                TextView chip = Ui.chip(this, orders[k], order == k, () -> { order = which; show(); });
                chip.setPadding(dp(2), 0, dp(2), 0);
                chip.setSingleLine(true);
                chip.setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1, TypedValue.COMPLEX_UNIT_SP);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(34), 1);
                p.setMargins(dp(2), dp(4), dp(2), dp(4));
                chips.addView(chip, p);
            }
            // ضغطة: 1 ثم 2 ثم 3 ثم 4، ولكل صفحة اختيارها
            if (gridded(tab))
                chips.addView(icon(R.drawable.ic_grid, String.valueOf(columns()), false, () -> {
                    view.edit().putInt("cols_" + tab, columns() % 4 + 1).apply();
                    show();
                }));
            if (card != null)
                chips.addView(icon(R.drawable.ic_sd, "ذاكرة", onCard, () -> {
                    if (busy) return;
                    onCard = !onCard;
                    selected.clear();
                    all = new ArrayList<>();
                    found.clear();
                    scanned = false;
                    show();
                    scan();
                }));
            filters.addView(chips);
            if (onCard) {
                TextView space = text("الذاكرة: المتبقي " + size(card.getUsableSpace())
                        + " من " + size(card.getTotalSpace()), 13);
                space.setTextColor(Color.GRAY);
                space.setPadding(dp(14), 0, dp(14), 0);
                filters.addView(space);
            }
        }

        rows.clear();
        visible.clear();
        if (tab.equals("MORE")) {
            counts.clear();
            for (Core.Item i : all) counts.merge(Core.kind(i.file), 1, Integer::sum);
            int people = contacts();
            if (people >= 0) counts.put("NUM", people);
            rows.addAll(moreRows());   // كلها ثابتة، ولو كانت 0
            counts.put("OFFICE", counts.getOrDefault("DOC", 0) + counts.getOrDefault("XLS", 0)
                    + counts.getOrDefault("PPT", 0));
            counts.put("LEFT", leftovers);
            counts.put("EMPTY", emptyFolders);
            String[] copies = new File(Environment.getExternalStorageDirectory(), Archive.DIR + "/SAVED")
                    .list((d, n) -> n.endsWith(".vcf"));
            counts.put("SAVED", copies == null ? 0 : copies.length);
        } else if (dups) {
            List<List<Core.Item>> groups = found.get(tab);
            if (groups == null) {
                if (scanned) findDuplicates(tab);
            } else {
                List<List<Core.Item>> sorted = new ArrayList<>(groups);
                Comparator<Core.Item> by = sorting();
                sorted.sort((a, b) -> by.compare(a.get(0), b.get(0)));
                for (List<Core.Item> g : sorted) {
                    rows.add(new Header(g.size() + " نسخ متطابقة • " + size(g.get(0).size), null));
                    visible.addAll(g);
                    addRows(g);
                }
            }
        } else {
            visible.addAll(ofType(tab));
            visible.sort(sorting());
            boolean week = picking && weekly;
            for (Map.Entry<Long, List<Core.Item>> d : Core.periods(visible, week, order == 1).entrySet()) {
                rows.add(new Header(week ? week(d.getKey()) : day(d.getKey()), d.getValue()));
                addRows(d.getValue());
            }
        }
        refresh();
    }

    /** الشبكة في أيقونات الصور والفيديو والصوتيات وPDF فقط، وكذلك في الأرشيف. */
    static boolean gridded(String type) {
        return type.equals("IMG") || type.equals("SHOT") || type.equals("VID") || type.equals("AUDIO")
                || type.equals("PDF");
    }

    /** عدد الأعمدة في الصفحة الحالية. */
    private int columns() {
        if (!gridded(tab)) return 1;
        int first = tab.equals("IMG") || tab.equals("SHOT") ? 4 : tab.equals("PDF") ? view.getInt("columns", 3) : 1;
        return view.getInt("cols_" + tab, first);
    }

    private void addRows(List<Core.Item> items) {
        // عمود واحد لما لا صورة له يعني القائمة المفصلة
        if (columns() > 1 || tab.equals("IMG") || tab.equals("SHOT") || tab.equals("PDF") || tab.equals("VID")) addGrid(items);
        else rows.addAll(items);
    }

    private void addGrid(List<Core.Item> items) {
        int n = columns();
        for (int k = 0; k < items.size(); k += n)
            rows.add(items.subList(k, Math.min(k + n, items.size())).toArray(new Core.Item[0]));
    }

    private String day(long time) {
        if (DateUtils.isToday(time)) return "اليوم";
        if (DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS)) return "أمس";
        return new SimpleDateFormat("d MMMM yyyy", new Locale("ar")).format(new Date(time));
    }

    private String week(long start) {
        long current = Core.period(System.currentTimeMillis(), true);
        if (start == current) return "هذا الأسبوع";
        if (start == Core.period(current - 1, true)) return "الأسبوع الماضي";
        return "أسبوع " + day(start);
    }

    private void choose(boolean week) {
        picking = true;
        weekly = week;
        show();
    }

    /** أيقونة صغيرة تحتها كلمة، في آخر سطر الترتيب. */
    private TextView icon(int picture, String label, boolean on, Runnable click) {
        TextView t = Ui.chip(this, label, false, click);
        int ink = on ? Color.WHITE : Color.DKGRAY;
        t.setTextSize(10);
        t.setTextColor(ink);
        t.setPadding(0, dp(3), 0, dp(1));
        t.setBackground(Ui.box(t, on ? Ui.BLUE : Color.WHITE, 9, on ? Ui.BLUE : Color.LTGRAY));
        t.setCompoundDrawablesWithIntrinsicBounds(0, picture, 0, 0);
        t.setCompoundDrawableTintList(ColorStateList.valueOf(ink));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(42), -2);
        p.setMargins(dp(2), dp(2), dp(2), dp(2));
        t.setLayoutParams(p);
        return t;
    }

    /** يحدّث القائمة والعداد وأزرار الأسفل دون إعادة بناء الصفحة. */
    private void refresh() {
        adapter.notifyDataSetChanged();
        boolean selecting = !selected.isEmpty();
        cancel.setVisibility(selecting && dups ? View.VISIBLE : View.GONE);
        if (!allowed()) status.setText("اضغط «تحديث» لمنح إذن الملفات");
        else if (!busy && scanned)
            status.setText(selecting ? "تم تحديد " + selected.size()
                    : tab.equals("MORE") ? "" : visible.size() + " ملف");

        // في المكرر يُستعمل «حدد النسخ الزائدة» حتى تبقى نسخة
        selectRow.setVisibility(tab.equals("MORE") || dups || visible.isEmpty() ? View.GONE : View.VISIBLE);
        boolean on = picking;   // تحديد صورة بمفردها لا يفعّل «تحديد» ولا «يوم»
        pick.setChecked(on);
        paintChoice(byDay, on && !weekly);
        paintChoice(byWeek, on && weekly);

        actions.removeAllViews();
        if (tab.equals("MORE")) return;
        if (dups) actions.addView(Ui.chip(this, "حدد النسخ الزائدة", true, () -> {
            selected.clear();
            List<List<Core.Item>> groups = found.get(tab);
            if (groups != null)
                for (List<Core.Item> g : groups)
                    for (int k = 1; k < g.size(); k++) selected.add(g.get(k).file);
            refresh();
        }));
        if (!selecting) return;
        List<Core.Item> picked = chosen();
        boolean images = !picked.isEmpty();
        for (Core.Item i : picked) images &= Core.type(i.file.getName()).equals("IMG");
        actions.addView(Ui.action(this, R.drawable.act_share, "مشاركة", Ui.SKY, this::share));
        actions.addView(Ui.action(this, R.drawable.act_delete, "حذف", Ui.ROSE, this::moveToBin));
        if (picked.size() == 1) actions.addView(Ui.action(this, R.drawable.act_rename, "تسمية", Ui.SKY, this::rename));
        if (images) actions.addView(Ui.action(this, R.drawable.act_shrink, "تخفيف", Ui.SKY, this::shrink));
        if (picked.size() == 1 && ViewerActivity.canTranslate(picked.get(0).file.getName()))
            actions.addView(Ui.action(this, R.drawable.act_translate, "ترجمة", Ui.SKY, () ->
                    startActivity(new Intent(this, ViewerActivity.class)
                            .putExtra("path", picked.get(0).file.getPath()).putExtra("translate", true))));
        actions.addView(Ui.action(this, R.drawable.act_info, "معلومات", Ui.SKY, this::info));
    }

    private void paintChoice(TextView t, boolean on) {
        t.setTextColor(on ? Color.WHITE : Ui.BLUE);
        t.setBackground(Ui.box(t, on ? Ui.BLUE : Color.WHITE, 18, Ui.BLUE));
    }

    private void info() {
        long total = 0;
        for (Core.Item i : chosen()) total += i.size;
        String text = "العدد: " + chosen().size() + "\nالحجم: " + size(total);
        if (chosen().size() == 1) text += "\n" + chosen().get(0).file.getPath();
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton("إغلاق", null).show();
    }

    private void shrink() {
        List<Core.Item> picked = chosen();
        if (busy || picked.isEmpty()) return;
        busy = true;
        AlertDialog wait = new AlertDialog.Builder(this).setMessage("جارٍ التخفيف…").setCancelable(false).show();
        work.execute(() -> {
            long before = 0, after = 0;
            int made = 0, n = 0;
            for (Core.Item i : picked) {
                String progress = "جارٍ التخفيف " + (++n) + " من " + picked.size();
                runOnUiThread(() -> wait.setMessage(progress));
                File small = Shrink.copy(i.file);
                if (small == null) continue;
                made++;
                before += i.size;
                after += small.length();
                rescan(small);
            }
            String done = made == 0 ? "لم تُنشأ نسخة: الصورة خفيفة أصلًا أو تعذرت قراءتها."
                    : "أُضيفت " + made + " نسخة مخففة بجوار الأصل.\nالأصل: " + size(before) + "\nالمخففة: " + size(after)
                    + (made < picked.size() ? "\nلم تُخفَّف: " + (picked.size() - made) : "");
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                wait.dismiss();
                busy = false;
                selected.clear();
                scan();
                new AlertDialog.Builder(this).setMessage(done).setPositiveButton("حسنًا", null).show();
            });
        });
    }

    private void share() {
        ArrayList<Uri> uris = new ArrayList<>();
        for (Core.Item i : chosen()) uris.add(OpenProvider.uriFor(i.file));
        if (uris.isEmpty()) return;
        if (uris.size() > 100) { toast("شارك 100 ملف على الأكثر في المرة"); return; }
        ClipData clip = ClipData.newRawUri("", uris.get(0));
        for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE)
                .setType(tab.equals("IMG") || tab.equals("SHOT") ? "image/*" : tab.equals("VID") ? "video/*"
                        : tab.equals("AUDIO") ? "audio/*" : "*/*")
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
        boolean dup = dups;
        confirm("حذف " + picked.size() + " ملف؟\nينتقل إلى الأرشيف، وترجعه متى شئت."
                + Core.warning(selected), () -> {
            busy = true;
            status.setText("جارٍ النقل…");
            Set<File> marked = new HashSet<>(selected);
            List<List<Core.Item>> g = found.get(tab);
            work.execute(() -> {
                Set<File> gone = new HashSet<>();
                for (Core.Item i : picked) {
                    if (dup) {   // لا نحذف آخر نسخة أبدًا
                        boolean safe = false;
                        for (List<Core.Item> group : g)
                            if (group.contains(i)) safe = Core.safeToRemove(i, group, marked);
                        if (!safe) continue;
                    }
                    if (Archive.add(root, i.file) == null) continue;
                    gone.add(i.file);
                    rescan(i.file);
                }
                runOnUiThread(() -> {
                    busy = false;
                    if (!gone.isEmpty()) Sounds.deleted(this);
                    forget(gone);
                    Ui.count(archiveButton);
                    selected.clear();
                    picking = false;
                    show();
                    int kept = picked.size() - gone.size();
                    toast("نُقل إلى الأرشيف " + gone.size() + (kept > 0 ? " وبقي " + kept + " (آخر نسخة أو تعذر نقله)" : ""));
                });
            });
        });
    }

    private void forget(Set<File> gone) {
        all.removeIf(i -> gone.contains(i.file));
        for (List<List<Core.Item>> groups : found.values()) {
            for (List<Core.Item> g : groups) g.removeIf(i -> gone.contains(i.file));
            groups.removeIf(g -> g.size() < 2);
        }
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
        AlertDialog ask = new AlertDialog.Builder(this).setTitle("الاسم الجديد").setView(input)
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
                .setNegativeButton("إلغاء", null).create();
        Ui.askName(ask, input);
    }

    private void rescan(File f) {
        MediaScannerConnection.scanFile(getApplicationContext(), new String[]{f.getAbsolutePath()}, null, null);
    }

    /** الصورة نفسها أو الصفحة الأولى من PDF، بعرض تقريبي. يعيد null إن تعذر. */
    static Bitmap picture(File f, int width) {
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
            if (type.equals("VID")) {
                MediaMetadataRetriever video = new MediaMetadataRetriever();
                try {
                    video.setDataSource(f.getPath());
                    Bitmap frame = video.getFrameAtTime();
                    if (frame == null) return null;
                    int height = Math.max(1, width * frame.getHeight() / frame.getWidth());
                    return Bitmap.createScaledBitmap(frame, width, height, true);
                } finally {
                    video.release();
                }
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

    /** يسجل أنك فتحت الملف، ثم يعرضه داخل التطبيق إن أمكن. */
    private void preview(Core.Item item) {
        String key = item.file.getPath() + ":" + item.size;
        opened.merge(key, 1, Integer::sum);
        openedAt.put(key, System.currentTimeMillis());
        adapter.notifyDataSetChanged();
        if (Archive.isSafi(item.file))
            startActivity(new Intent(this, ArchiveActivity.class).putExtra("full", item.file.getPath()));
        else {
            List<String> order = new ArrayList<>();   // كما تراها في القائمة
            for (Object row : rows) {
                if (row instanceof Core.Item) order.add(((Core.Item) row).file.getPath());
                else if (row instanceof Core.Item[])
                    for (Core.Item i : (Core.Item[]) row) order.add(i.file.getPath());
            }
            ViewerActivity.around = order;
            ViewerActivity.seen.clear();
            startActivity(new Intent(this, ViewerActivity.class).putExtra("path", item.file.getPath()));
        }
    }

    private void markSwiped() {
        if (ViewerActivity.seen.isEmpty()) return;
        Set<String> paths = new HashSet<>(ViewerActivity.seen);
        ViewerActivity.seen.clear();
        for (Core.Item item : all) {
            if (!paths.contains(item.file.getPath())) continue;
            String key = item.file.getPath() + ":" + item.size;
            opened.merge(key, 1, Integer::sum);
            openedAt.put(key, System.currentTimeMillis());
        }
    }

    private int times(Core.Item item) { return opened.getOrDefault(item.file.getPath() + ":" + item.size, 0); }

    /** مثل: ✓✓ فتحته • قبل قليل. "" إن لم يُفتح. */
    private String mark(Core.Item item) {
        int n = times(item);
        if (n == 0) return "";
        String text = (n == 1 ? "✓" : "✓✓") + " فتحته";
        long last = openedAt.getOrDefault(item.file.getPath() + ":" + item.size, 0L);
        return System.currentTimeMillis() - last < 10 * 60 * 1000 ? text + " • قبل قليل" : text;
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
        boolean drawable = type.equals("IMG") || type.equals("PDF") || type.equals("VID");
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
        @Override public int getViewTypeCount() { return 4; }
        @Override public int getItemViewType(int p) {
            Object r = rows.get(p);
            return r instanceof Header ? 0 : r instanceof Core.Item ? 1 : r instanceof Core.Item[] ? 2 : 3;
        }

        @Override public View getView(int p, View old, ViewGroup parent) {
            Object row = rows.get(p);
            if (row instanceof Header) return header((Header) row, (LinearLayout) old);
            if (row instanceof Core.Item) return line((Core.Item) row, (LinearLayout) old);
            if (row instanceof Core.Item[]) return grid((Core.Item[]) row, (LinearLayout) old, parent.getWidth());
            return section((String[]) row, (TextView) old);
        }

        /** رقم القسم في دائرة رمادية يمينًا، وبعده رسمة تدل على القسم. */
        private android.graphics.drawable.Drawable badge(String n, String section) {
            int side = dp(28), gap = dp(10), width = side * 2 + gap;
            Bitmap b = Bitmap.createBitmap(width, side, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(b);
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            android.graphics.drawable.Drawable picture = getDrawable(icon(section)).mutate();
            picture.setTint(Ui.BLUE);
            picture.setBounds(0, 0, side, side);
            picture.draw(canvas);
            float middle = width - side / 2f;
            p.setColor(Color.rgb(236, 237, 239));
            canvas.drawCircle(middle, side / 2f, side / 2f, p);
            p.setColor(Color.BLACK);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(dp(13));
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            canvas.drawText(n, middle, side / 2f - (p.ascent() + p.descent()) / 2, p);
            return new android.graphics.drawable.BitmapDrawable(getResources(), b);
        }

        private View section(String[] m, TextView t) {
            if (t == null) {
                t = text("", 18);
                Ui.card(t);
            }
            boolean uncounted = m[0].equals("PREFS") || m[0].equals("NUM") && !counts.containsKey("NUM");
            String head = uncounted ? m[1] : m[1] + "  (" + counts.getOrDefault(m[0], 0) + ")";
            SpannableString both = new SpannableString(head + "\n" + m[2]);
            t.setCompoundDrawablesRelativeWithIntrinsicBounds(badge(String.valueOf(rows.indexOf(m) + 1), m[0]), null, null, null);
            t.setCompoundDrawablePadding(dp(12));
            both.setSpan(new RelativeSizeSpan(0.72f), head.length(), both.length(), 0);
            both.setSpan(new ForegroundColorSpan(Color.GRAY), head.length(), both.length(), 0);
            t.setText(both);
            t.setOnClickListener(v -> go(m[0]));
            return t;
        }

        private View header(Header h, LinearLayout line) {
            if (line == null) {
                line = new LinearLayout(MainActivity.this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.addView(text("", 18), new LinearLayout.LayoutParams(0, -2, 1));
                CheckBox all_ = new CheckBox(MainActivity.this);
                Ui.tick(all_);
                line.addView(all_);
            }
            ((TextView) line.getChildAt(0)).setText(h.title);
            CheckBox box = (CheckBox) line.getChildAt(1);
            box.setOnCheckedChangeListener(null);
            box.setVisibility(h.items == null || !(picking || !selected.isEmpty()) ? View.GONE : View.VISIBLE);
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
            boolean video = tab.equals("VID");
            boolean doc = !video && !tab.equals("IMG") && !tab.equals("SHOT");   // ورقة بإطار وتحتها اسمها
            int n = columns();
            int side = width / n;
            if (line != null && line.getChildCount() != n) line = null;
            if (line == null) {
                line = new LinearLayout(MainActivity.this);
                for (int k = 0; k < n; k++) {
                    LinearLayout cell = new LinearLayout(MainActivity.this);
                    cell.setOrientation(LinearLayout.VERTICAL);
                    FrameLayout frame = new FrameLayout(MainActivity.this);
                    ImageView image = new ImageView(MainActivity.this);
                    frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
                    CheckBox box = new CheckBox(MainActivity.this);
                    Ui.tick(box);
                    box.setFocusable(false);
                    box.setBackgroundColor(Color.argb(110, 0, 0, 0));
                    box.setButtonDrawable(R.drawable.box_small);   // صح أبيض صريح، بلا صبغ الثيم
                    box.setButtonTintList(null);
                    box.setMinWidth(0);
                    box.setMinimumWidth(0);
                    box.setMinHeight(0);
                    box.setMinimumHeight(0);
                    frame.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));   // أقصى اليمين
                    ImageView seen = new ImageView(MainActivity.this);
                    seen.setBackground(Ui.box(seen, Color.WHITE, 11, 0));
                    seen.setPadding(dp(3), dp(3), dp(3), dp(3));
                    FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.END);
                    corner.setMargins(dp(4), dp(4), dp(4), dp(4));
                    frame.addView(seen, corner);
                    TextView light = text("مخففة", 11);
                    light.setTextColor(Color.WHITE);
                    light.setBackground(Ui.box(light, Ui.ORANGE, 5, 0));
                    light.setPadding(dp(6), dp(1), dp(6), dp(1));
                    frame.addView(light, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));
                    cell.addView(frame);
                    TextView name = text("", 12);
                    name.setGravity(Gravity.CENTER);
                    name.setLines(2);
                    name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    name.setPadding(dp(2), dp(2), dp(2), dp(6));
                    cell.addView(name, new LinearLayout.LayoutParams(-1, -2));
                    line.addView(cell);
                }
            }
            for (int k = 0; k < n; k++) {
                LinearLayout cell = (LinearLayout) line.getChildAt(k);
                cell.setLayoutParams(new LinearLayout.LayoutParams(side, -2));
                int gap = doc ? dp(5) : dp(1);
                cell.setPadding(gap, gap, gap, gap);
                FrameLayout frame = (FrameLayout) cell.getChildAt(0);
                int inner = side - 2 * gap;
                boolean big = n == 1 && !tab.equals("PDF");   // نحو نصف الشاشة
                frame.setLayoutParams(new LinearLayout.LayoutParams(inner,
                        big ? getResources().getDisplayMetrics().heightPixels * 2 / 5 : doc ? inner * 4 / 3 : inner));
                TextView name = (TextView) cell.getChildAt(1);
                name.setLines(doc ? 2 : 1);
                ImageView image = (ImageView) frame.getChildAt(0);
                if (k >= items.length) {
                    cell.setVisibility(View.INVISIBLE);
                    image.setTag(null);
                    continue;
                }
                Core.Item item = items[k];
                cell.setVisibility(View.VISIBLE);
                String about = (video ? "▶ " : "") + size(item.size) + (n == 1 ? " • " + item.file.getName() : "");
                name.setText(Ui.red(!doc ? about
                        : item.size == 0 ? Ui.ZERO + "\n" + item.file.getName() : item.file.getName()));
                TextView badge = (TextView) frame.getChildAt(3);
                String path = item.file.getPath();
                int dot = path.lastIndexOf('.');
                boolean lighter = item.file.getName().contains(Shrink.MARK);
                boolean source = !lighter && dot > 0 && originals.contains(path.substring(0, dot));
                badge.setText(lighter ? "مخففة" : "الأصل");
                badge.setBackground(Ui.box(badge, lighter ? Ui.ORANGE : Ui.GREEN, 5, 0));
                badge.setVisibility(!doc && !video && (lighter || source) ? View.VISIBLE : View.GONE);
                String form = Core.type(item.file.getName());
                image.setScaleType(!(form.equals("IMG") || form.equals("VID") || form.equals("PDF"))
                        ? ImageView.ScaleType.CENTER_INSIDE   // أيقونة عامة لا تُمط
                        : doc || big ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
                image.setBackground(doc ? Ui.box(image, Color.WHITE, 6, Color.LTGRAY)
                        : Ui.box(image, Color.rgb(225, 225, 225), 0, 0));
                image.setPadding(doc ? dp(3) : 0, doc ? dp(3) : 0, doc ? dp(3) : 0, doc ? dp(3) : 0);
                thumbnail(image, item, Math.min(inner, 720));
                ImageView seen = (ImageView) frame.getChildAt(2);
                int count = times(item);
                seen.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
                seen.setImageResource(count > 1 ? R.drawable.tick2 : R.drawable.tick1);
                CheckBox box = (CheckBox) frame.getChildAt(1);
                box.setChecked(selected.contains(item.file));
                int corner = dp(n >= 3 ? 24 : 28);   // أصغر في الشبكة الضيقة
                Ui.corner(box, corner);
                box.setOnClickListener(v -> toggle(item.file));
                cell.setOnClickListener(v -> preview(item));   // اللمس يفتح، والتحديد من المربع
                cell.setOnLongClickListener(v -> { toggle(item.file); return true; });
            }
            return line;
        }

        private View line(Core.Item item, LinearLayout line) {
            if (line == null) {
                line = new LinearLayout(MainActivity.this);
                line.setGravity(Gravity.CENTER_VERTICAL);
                Ui.card(line);
                CheckBox box = new CheckBox(MainActivity.this);
                Ui.tick(box);
                box.setFocusable(false);
                line.addView(box);
                ImageView small = new ImageView(MainActivity.this);
                small.setScaleType(ImageView.ScaleType.CENTER_CROP);
                small.setBackground(Ui.box(small, Color.rgb(233, 238, 247), 12, 0));
                small.setClipToOutline(true);
                LinearLayout.LayoutParams square = new LinearLayout.LayoutParams(dp(48), dp(48));
                square.setMarginEnd(dp(8));
                line.addView(small, square);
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
            line.setOnClickListener(v -> preview(item));
            line.setOnLongClickListener(v -> { toggle(item.file); return true; });

            String where = item.file.getParent();
            String name = item.file.getName();
            if (tab.equals("BIN")) {
                where = bin.getString(name, where);
                name = name.replaceFirst("^\\d+__", "");
            }
            String kind = "";
            if (tab.equals("OFFICE"))
                for (String[] k : OFFICE) if (k[0].equals(Core.type(name))) kind = k[1] + " • ";
            String details = name + "\n" + kind + size(item.size) + "\n" + (card != null && where.startsWith(card.getPath())
                    ? where.replace(card.getPath(), "الذاكرة") : where.replace(root.getPath(), "الجهاز"));
            if (Core.kind(item.file).equals("BACKUP")) details = "💾 نسخة احتياطية\n" + details;
            if (!mark(item).isEmpty()) details = mark(item) + "\n" + details;
            TextView label = (TextView) line.getChildAt(2);
            label.setMaxLines(7);
            label.setTag(item.file.getPath());
            if (isZip(item.file)) {
                String known = inside.get(item.file.getPath() + item.time);
                if (known != null) details = known + "\n" + details;
                else {
                    String plain = details;
                    thumbs.execute(() -> {
                        if (!item.file.getPath().equals(label.getTag())) return;
                        String text = Archive.isSafi(item.file) ? SAFI : summary(Core.zipNames(item.file));
                        runOnUiThread(() -> {
                            inside.put(item.file.getPath() + item.time, text);
                            if (item.file.getPath().equals(label.getTag())) label.setText(Ui.red(paint(text + "\n" + plain)));
                        });
                    });
                }
            }
            label.setText(Ui.red(paint(details)));
            ImageView small = (ImageView) line.getChildAt(1);
            String form = Core.type(item.file.getName());
            small.setScaleType(form.equals("IMG") || form.equals("VID") || form.equals("PDF")
                    ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.CENTER_INSIDE);
            thumbnail(small, item, dp(48));
            return line;
        }
    }

    private static final String SAFI = "✅ أرشيف صافي: اضغط للاستعادة";

    /** يلوّن علامة الفتح وسطرها بالعشبي. */
    private static CharSequence paint(String details) {
        CharSequence base = paintSafi(details);
        int at = details.indexOf('✓');
        if (at < 0) return base;
        int stop = details.indexOf('\n', at);
        SpannableString s = new SpannableString(base);
        s.setSpan(new ForegroundColorSpan(Ui.GREEN), at, stop < 0 ? details.length() : stop, 0);
        return s;
    }

    private static CharSequence paintSafi(String details) {
        int at = details.indexOf(SAFI);
        if (at < 0) return details;
        SpannableString s = new SpannableString(details);
        s.setSpan(new ForegroundColorSpan(Ui.GREEN), at, at + SAFI.length(), 0);
        s.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), at, at + SAFI.length(), 0);
        return s;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private String size(long n) { return n == 0 ? Ui.ZERO : Formatter.formatFileSize(this, n); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        return t;
    }

}
