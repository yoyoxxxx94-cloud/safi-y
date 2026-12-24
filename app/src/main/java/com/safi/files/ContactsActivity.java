package com.safi.files;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Contacts;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.*;
import java.util.*;

/** كل الأرقام، والمكررة منها، ونقلها إلى الأرشيف (ملفات vcf). ومعها «أرقامي المحفوظة»: نسخ vcf. */
public class ContactsActivity extends Activity {
    private static final class Entry {
        long id, changed;
        String name = "", lookup = "";
        final Set<String> numbers = new LinkedHashSet<>();
        File file;   // في المحفوظة
    }

    private final Map<Long, Entry> people = new HashMap<>();
    private final Map<String, Set<Long>> duplicates = new LinkedHashMap<>();
    private final Set<Long> repeated = new HashSet<>();
    private final Set<Long> selected = new HashSet<>();
    private final List<Object> rows = new ArrayList<>();   // Entry أو عنوان
    private LinearLayout filters, actions;
    private TextView title, status, dupButton;
    private boolean dups, oldest;
    private File archive, kept;
    private boolean saved;   // صفحة «أرقامي المحفوظة»
    private boolean busy;
    private ListView list;
    private String query = "";
    private final BaseAdapter adapter = new Rows();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        archive = new File(Environment.getExternalStorageDirectory(), Archive.DIR + "/NUM");
        kept = new File(Environment.getExternalStorageDirectory(), Archive.DIR + "/SAVED");
        saved = getIntent().getBooleanExtra("saved", false);
        String here = saved ? "SAVED" : "NUM";

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        Ui.paper(this, page);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(top, 8);
        top.setPadding(pad, pad, pad, pad / 2);
        title = Ui.text(this, "الأرقام", 24);
        Ui.gradientText(title);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setVisibility(View.INVISIBLE);   // زر التحديث يحمل الاسم
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        top.setVisibility(View.GONE);   // الأيقونة السفلية تكفي
        page.addView(top);
        page.setPadding(0, pad, 0, 0);
        LinearLayout updates = Updater.bar(this, saved ? "المحفوظة" : "الأرقام", saved ? R.drawable.cat_saved : R.drawable.nav_num, done -> {
            dups = false;
            reload();
            ArchiveActivity.changed = true;   // صفحات الملفات تُفحص عند العودة
            done.run();
        });
        dupButton = Ui.duplicates(this, updates, () -> { dups = !dups; selected.clear(); show(); });
        if (saved) dupButton.setVisibility(View.GONE);
        Updater.atFirst(this, updates, here);
        page.addView(updates);

        filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.VERTICAL);
        page.addView(filters);
        LinearLayout finder = new LinearLayout(this);
        finder.setGravity(Gravity.CENTER_VERTICAL);
        status = Ui.text(this, "", 14);
        finder.addView(status);
        EditText search = new EditText(this);
        search.setHint("🔍 بحث بالاسم أو الرقم");
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setBackground(Ui.box(search, Color.WHITE, 20, Color.LTGRAY));
        search.setPadding(Ui.dp(search, 14), Ui.dp(search, 8), Ui.dp(search, 14), Ui.dp(search, 8));
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) {
                query = s.toString();
                show();
                list.setSelection(0);
            }
        });
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        wide.setMargins(Ui.dp(search, 6), Ui.dp(search, 4), Ui.dp(search, 10), Ui.dp(search, 4));
        finder.addView(search, wide);
        page.addView(finder);
        page.setFocusableInTouchMode(true);   // لا تقفز لوحة المفاتيح عند فتح الصفحة

        list = new ListView(this);
        list.setAdapter(adapter);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        page.addView(actions);
        page.addView(Ui.nav(this, here, next -> {
            if (next.equals(here)) return;
            startActivity(new Intent(this, MainActivity.class).putExtra("page", next)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
            overridePendingTransition(0, 0);
        }));
        setContentView(page);

        if (!saved && !permitted()) requestPermissions(new String[]{Manifest.permission.READ_CONTACTS,
                Manifest.permission.WRITE_CONTACTS}, 2);
    }

    private boolean permitted() {
        return checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override protected void onResume() {
        super.onResume();
        if (selected.isEmpty()) reload();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { reload(); }

    @Override public void onBackPressed() {
        if (!selected.isEmpty()) { selected.clear(); show(); }
        else if (dups) { dups = false; show(); }
        else super.onBackPressed();
    }

    /** يعيد القراءة ويبقيك عند الجهة نفسها. */
    private void reload() {
        List<Long> below = new ArrayList<>();   // الظاهر الآن وما بعده
        int top = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop();
        int first = list.getFirstVisiblePosition();
        for (int i = first; i < rows.size() && below.size() < 200; i++)
            if (rows.get(i) instanceof Entry && !selected.contains(((Entry) rows.get(i)).id))
                below.add(((Entry) rows.get(i)).id);
        selected.clear();
        people.clear();
        duplicates.clear();
        repeated.clear();
        if (saved) readSaved();
        else if (permitted()) {
            Map<String, Set<Long>> byNumber = new LinkedHashMap<>();
            String[] columns = {Phone.CONTACT_ID, Phone.LOOKUP_KEY, Phone.DISPLAY_NAME, Phone.NUMBER,
                    Phone.CONTACT_LAST_UPDATED_TIMESTAMP};
            try (Cursor c = getContentResolver().query(Phone.CONTENT_URI, columns, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    String number = c.getString(3);
                    if (number == null) continue;
                    long id = c.getLong(0);
                    Entry e = people.computeIfAbsent(id, k -> new Entry());
                    e.id = id;
                    e.lookup = c.getString(1);
                    e.name = String.valueOf(c.getString(2));
                    e.changed = c.getLong(4);
                    e.numbers.add(number);
                    String key = Core.phoneKey(number);
                    if (!key.isEmpty()) byNumber.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(id);
                }
            }
            for (Map.Entry<String, Set<Long>> g : byNumber.entrySet())
                if (g.getValue().size() > 1) {
                    duplicates.put(g.getKey(), g.getValue());
                    repeated.addAll(g.getValue());
                }
        }
        show();
        for (long id : below)
            for (int i = 0; i < rows.size(); i++)
                if (rows.get(i) instanceof Entry && ((Entry) rows.get(i)).id == id) {
                    list.setSelectionFromTop(i, top);
                    return;
                }
        if (first > 0) list.setSelection(Math.min(first, rows.size() - 1));
    }

    private void readSaved() {
        File[] files = kept.listFiles();
        if (files == null) return;
        Arrays.sort(files);
        for (File f : files) {
            if (!f.getName().endsWith(".vcf")) continue;
            List<List<VCard.Field>> cards = cards(f);
            if (cards.isEmpty()) continue;
            Entry e = new Entry();
            e.id = f.getName().hashCode();
            e.file = f;
            e.changed = f.lastModified();
            e.name = Phonebook.name(cards.get(0));
            for (VCard.Field field : cards.get(0))
                if (field.name.equals("TEL")) e.numbers.add(field.text());
            people.put(e.id, e);
        }
    }

    private static List<List<VCard.Field>> cards(File f) {
        try (InputStream in = new FileInputStream(f)) {
            return Phonebook.read(in);
        } catch (Exception unreadable) { return Collections.emptyList(); }
    }

    private void show() {
        filters.removeAllViews();
        Ui.mark(dupButton, dups);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(Ui.dp(chips, 8), 0, Ui.dp(chips, 8), 0);
        chips.addView(Ui.chip(this, "تحديد الكل", false, this::selectAll));
        chips.addView(Ui.chip(this, "الأحدث", !oldest, () -> { oldest = false; show(); }));
        chips.addView(Ui.chip(this, "الأقدم", oldest, () -> { oldest = true; show(); }));
        if (!saved) {
            chips.addView(Ui.chip(this, "استيراد", false, () -> startActivityForResult(
                    new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/*"), 3)));
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.addView(chips);
        filters.addView(scroll);

        Comparator<Long> time = (a, b) -> Long.compare(people.get(a).changed, people.get(b).changed);
        Comparator<Long> by = oldest ? time : time.reversed();
        rows.clear();
        if (dups) {
            List<List<Long>> groups = new ArrayList<>();
            for (Set<Long> g : duplicates.values()) {
                List<Long> ids = new ArrayList<>(g);
                ids.sort(by);
                boolean match = false;
                for (long id : ids) match |= matches(people.get(id));
                if (match) groups.add(ids);
            }
            groups.sort((a, b) -> by.compare(a.get(0), b.get(0)));
            for (List<Long> ids : groups) {
                rows.add("رقم مكرر في " + ids.size() + " جهات");
                for (long id : ids) rows.add(people.get(id));
            }
            status.setText(rows.isEmpty() ? "لا توجد أرقام مكررة" : groups.size() + " رقم مكرر");
        } else {
            List<Long> ids = new ArrayList<>(people.keySet());
            ids.sort(by);
            for (long id : ids) if (matches(people.get(id))) rows.add(people.get(id));
            if (!query.trim().isEmpty())   // ما يبدأ به الاسم من أوله في الأعلى
                rows.sort((a, b) -> Boolean.compare(!Core.begins(query, ((Entry) a).name),
                        !Core.begins(query, ((Entry) b).name)));
            status.setText(!saved && !permitted() ? "لم يُمنح إذن جهات الاتصال"
                    : query.trim().isEmpty() ? rows.size() + " جهة" : rows.size() + " من " + ids.size());
        }
        refresh();
    }

    /** يحدد الظاهر أمامك (ونتائج البحث فقط إن بحثت)، وضغطة ثانية تلغي. */
    private void selectAll() {
        Set<Long> shown = new LinkedHashSet<>();
        for (Object row : rows) if (row instanceof Entry) shown.add(((Entry) row).id);
        if (selected.containsAll(shown)) selected.clear();
        else selected.addAll(shown);
        refresh();
    }

    private void refresh() {
        adapter.notifyDataSetChanged();
        actions.removeAllViews();
        if (selected.isEmpty() || busy) return;
        if (saved) {
            actions.addView(Ui.action(this, R.drawable.act_import, "استرجاع", Ui.SKY, this::bringBack));
            actions.addView(Ui.action(this, R.drawable.act_export, "تصدير", Ui.SKY, this::exportPicked));
            actions.addView(Ui.action(this, R.drawable.act_delete, "حذف " + selected.size(), Ui.ROSE, this::forget));
        } else {
            actions.addView(Ui.action(this, R.drawable.act_save, "حفظ " + selected.size(), Ui.SKY, this::keep));
            actions.addView(Ui.action(this, R.drawable.act_export, "تصدير", Ui.SKY, this::exportPicked));
            actions.addView(Ui.action(this, R.drawable.act_delete, "حذف " + selected.size(), Ui.ROSE, this::ask));
        }
    }

    private boolean matches(Entry e) { return Core.found(query, e.name, e.numbers); }

    /** ينسخ المحدد إلى «أرقامي المحفوظة»، ويبقى الأصل في الجوال. */
    private void keep() {
        if (!kept.isDirectory() && !kept.mkdirs()) {
            toast("امنح إذن الملفات من صفحة الصور أولًا");
            return;
        }
        List<Entry> these = chosen();
        inBackground("جارٍ الحفظ…", () -> {
            int done = 0;
            for (Entry e : these) if (save(e, kept, true)) done++;
            return "حُفظ في «أرقامي المحفوظة» " + done + " من " + these.size();
        }, false);
    }

    private List<Entry> chosen() {
        List<Entry> out = new ArrayList<>();
        for (long id : selected) if (people.containsKey(id)) out.add(people.get(id));
        return out;
    }

    /** العمل الطويل لا يجمد الشاشة، ولا تبدأ غيره حتى ينتهي. */
    private void inBackground(String doing, java.util.function.Supplier<String> job, boolean removes) {
        busy = true;
        refresh();
        status.setText(doing);
        new Thread(() -> {
            String done = job.get();
            runOnUiThread(() -> {
                busy = false;
                if (isDestroyed()) return;
                if (removes) reload();
                else { selected.clear(); show(); }
                toast(done);
            });
        }).start();
    }

    private List<File> picked() {
        List<File> out = new ArrayList<>();
        for (long id : selected) if (people.containsKey(id)) out.add(people.get(id).file);
        return out;
    }

    private void bringBack() {
        if (!permitted()) { requestPermissions(Phonebook.PERMISSIONS, 2); return; }
        List<List<VCard.Field>> all = new ArrayList<>();
        for (File f : picked()) all.addAll(cards(f));
        Phonebook.Result r = Phonebook.add(getContentResolver(), all, true);
        selected.clear();
        show();
        toast("رجع إلى الجوال " + r.added + (r.same > 0 ? " • موجود من قبل " + r.same : "")
                + (r.failed > 0 ? " • تعذر " + r.failed : ""));
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) all.write(buf, 0, n);
        return all.toString("UTF-8");
    }

    private void forget() {
        new AlertDialog.Builder(this)
                .setMessage("حذف " + selected.size() + " من «أرقامي المحفوظة»؟ لا يمكن التراجع.\n"
                        + "لا يتأثر ما في دليل الجوال.")
                .setPositiveButton("نعم", (d, w) -> {
                    int gone = 0;
                    for (File f : picked()) if (f.delete()) gone++;
                    if (gone > 0) Sounds.deleted(this);
                    reload();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    private class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int p, View old, ViewGroup parent) {
            Object row = rows.get(p);
            LinearLayout line = new LinearLayout(ContactsActivity.this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            int pad = Ui.dp(line, 10);
            line.setPadding(pad, pad / 2, pad, pad / 2);
            if (row instanceof String) {
                TextView t = Ui.text(ContactsActivity.this, (String) row, 14);
                Ui.card(line);
                line.addView(t);
                return line;
            }
            Entry e = (Entry) row;
            Ui.card(line);
            CheckBox box = new CheckBox(ContactsActivity.this);
            Ui.tick(box);
            box.setFocusable(false);
            box.setChecked(selected.contains(e.id));
            box.setOnCheckedChangeListener((v, on) -> {
                if (on) selected.add(e.id); else selected.remove(e.id);
                refresh();
            });
            line.addView(box);
            TextView t = Ui.text(ContactsActivity.this,
                    e.name + "\n\u200E" + String.join("\n\u200E", Core.uniqueNumbers(e.numbers)), 16);
            line.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            if (!dups && repeated.contains(e.id)) {
                TextView tag = Ui.text(ContactsActivity.this, "مكرر", 13);
                tag.setTextColor(Ui.PINK);
                line.addView(tag);
            }
            line.setOnClickListener(v -> {
                if (saved) box.toggle();
                else edit(e);
            });
            return line;
        }
    }

    /** نافذة تعديل الاسم والأرقام داخل صافي. */
    private void edit(Entry e) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Ui.dp(form, 20), 0, Ui.dp(form, 20), 0);
        EditText name = new EditText(this);
        name.setText(e.name);
        name.setSingleLine(true);
        form.addView(name);
        List<String> old = Core.uniqueNumbers(e.numbers);
        List<EditText> fields = new ArrayList<>();
        for (String number : old) {
            EditText f = new EditText(this);
            f.setText(number);
            f.setSingleLine(true);
            f.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
            f.setTextDirection(View.TEXT_DIRECTION_LTR);
            f.setSelectAllOnFocus(true);
            form.addView(f);
            fields.add(f);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("تعديل").setView(scroll)
                .setPositiveButton("حفظ", (d, w) -> {
                    Map<String, String> changes = new HashMap<>();
                    for (int i = 0; i < old.size(); i++) {
                        String now = fields.get(i).getText().toString().trim();
                        if (!now.isEmpty() && !now.equals(old.get(i))) changes.put(old.get(i), now);
                    }
                    String title = name.getText().toString().trim();
                    if (title.equals(e.name)) title = "";
                    if (title.isEmpty() && changes.isEmpty()) return;
                    toast(Phonebook.change(getContentResolver(), e.id, title, changes) ? "حُفظ" : "تعذر التعديل");
                    reload();
                })
                .setNeutralButton("فتح في الجهات", (d, w) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, e.lookup)));
                    } catch (Exception none) { toast("تعذر فتح جهة الاتصال"); }
                })
                .setNegativeButton("إلغاء", null).create();
        Ui.askName(dialog, name);
    }

    /** يقرأ الملف ويسأل، ثم يضيف الأسماء إلى الجوال مباشرة. */
    private void importCards(Uri uri) {
        if (!permitted()) { requestPermissions(Phonebook.PERMISSIONS, 2); return; }
        List<List<VCard.Field>> cards;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            cards = Phonebook.read(in);
        } catch (Exception e) { toast("تعذر قراءة الملف"); return; }
        if (cards.isEmpty()) { toast("لا توجد أسماء في هذا الملف"); return; }
        new AlertDialog.Builder(this)
                .setMessage("استيراد " + cards.size() + " جهة إلى الجوال؟")
                .setPositiveButton("نعم", (d, w) -> {
                    status.setText("جارٍ الاستيراد…");
                    new Thread(() -> {
                        Phonebook.Result r = Phonebook.add(getContentResolver(), cards, true);
                        runOnUiThread(() -> {
                            if (isDestroyed()) return;
                            toast("استُورد " + r.added + (r.same > 0 ? " • موجود من قبل " + r.same : "")
                                    + (r.failed > 0 ? " • تعذر " + r.failed : ""));
                            reload();
                        });
                    }).start();
                })
                .setNegativeButton("إلغاء", null).show();
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code == 3 && result == RESULT_OK && data != null) importCards(data.getData());
    }

    private void ask() {
        if (dups && !Core.keepsOne(duplicates.values(), selected)) {
            toast("اترك جهة واحدة على الأقل من كل رقم مكرر");
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("حذف " + selected.size() + " جهة؟ تنتقل إلى الأرشيف.\n"
                        + "ستختفي من الدليل بكل بياناتها وأرقامها، وقد تختفي من حسابك المتزامن مثل Google.")
                .setPositiveButton("نعم", (d, w) -> move())
                .setNegativeButton("إلغاء", null).show();
    }

    private void move() {
        if (!archive.isDirectory() && !archive.mkdirs()) {
            toast("امنح إذن الملفات من صفحة الصور أولًا");
            return;
        }
        List<Entry> these = chosen();
        inBackground("جارٍ الحذف…", () -> {
            int done = 0;
            for (Entry e : these) {
                if (!save(e)) continue;   // لا نحذف ما لم تُحفظ نسخته
                Uri contact = Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, e.lookup);
                if (getContentResolver().delete(contact, null, null) > 0) done++;
            }
            if (done > 0) runOnUiThread(() -> Sounds.deleted(this));
            return "نُقل إلى الأرشيف " + done + " من " + these.size();
        }, true);
    }

    private boolean save(Entry e) { return save(e, archive, false); }

    /** replace: نسخة أحدث للاسم والأرقام نفسها تحل محل القديمة. */
    private boolean save(Entry e, File dir, boolean replace) {
        String safe = e.name.replaceAll("[\\\\/:*?\"<>|\\n]", "_");
        if (safe.length() > 40) safe = safe.substring(0, 40);
        File to = new File(dir, safe + ".vcf");
        if (!replace || !same(to, e)) to = Core.free(to);
        File part = new File(dir, ".part");
        Uri vcard = Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, e.lookup);
        try (AssetFileDescriptor fd = getContentResolver().openAssetFileDescriptor(vcard, "r");
             InputStream in = fd.createInputStream();
             FileOutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            out.getFD().sync();
        } catch (Exception failed) {
            part.delete();
            return false;
        }
        if (part.length() > 0 && part.renameTo(to)) return true;
        part.delete();
        return false;
    }

    private boolean same(File f, Entry e) {
        List<List<VCard.Field>> cards = f.isFile() ? cards(f) : Collections.emptyList();
        if (cards.isEmpty()) return false;
        Set<String> there = new HashSet<>(), here = new HashSet<>();
        for (VCard.Field field : cards.get(0))
            if (field.name.equals("TEL")) there.add(Core.phoneKey(field.text()));
        for (String n : e.numbers) here.add(Core.phoneKey(n));
        return there.equals(here);
    }

    /** يختار الصيغة، ثم يحفظ الملف في التنزيلات ويفتح قائمة المشاركة. */
    private void exportPicked() {
        List<Entry> these = chosen();
        if (these.isEmpty() || busy) return;
        String[] formats = {"جهات اتصال VCF (للاسترجاع)", "جدول Excel", "نص"};
        new AlertDialog.Builder(this).setTitle("اختر صيغة التصدير")
                .setItems(formats, (d, which) -> export(these, which))
                .setNegativeButton("إلغاء", null).show();
    }

    private void export(List<Entry> these, int format) {
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        dir.mkdirs();
        String ext = new String[]{".vcf", ".xlsx", ".txt"}[format];
        File to = Core.free(new File(dir, (saved ? "saved-contacts" : "contacts") + ext));
        int[] failed = {0};
        inBackground("جارٍ التصدير…", () -> {
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(to))) {
                if (format == 0) writeCards(these, out, failed);
                else {
                    List<String[]> table = new ArrayList<>();
                    StringBuilder lines = new StringBuilder();
                    for (Entry e : these) {
                        List<String> numbers = Core.uniqueNumbers(e.numbers);
                        for (String n : numbers) table.add(new String[]{e.name, n});
                        lines.append(e.name).append('\n');
                        for (String n : numbers) lines.append(n).append('\n');
                        lines.append('\n');
                    }
                    if (format == 1) Core.xlsx(out, table);
                    else out.write(lines.toString().getBytes("UTF-8"));
                }
            } catch (IOException e) {
                to.delete();
                return "تعذر التصدير، امنح إذن الملفات من صفحة الصور";
            }
            runOnUiThread(() -> { if (!isDestroyed()) deliver(to); });
            return "صُدّر " + (these.size() - failed[0]) + " إلى التنزيلات/" + to.getName()
                    + (failed[0] > 0 ? " وتعذر " + failed[0] : "");
        }, false);
    }

    /** البطاقات على دفعات لتكون أسرع، ومعها العدّاد. */
    private void writeCards(List<Entry> these, OutputStream out, int[] failed) throws IOException {
        for (int from = 0; from < these.size(); from += 50) {
            List<Entry> part = these.subList(from, Math.min(from + 50, these.size()));
            String progress = "جارٍ التصدير " + from + " من " + these.size();
            runOnUiThread(() -> status.setText(progress));
            if (!saved) {
                List<String> keys = new ArrayList<>();
                for (Entry e : part) keys.add(e.lookup);
                String all = vcard(Uri.withAppendedPath(Contacts.CONTENT_MULTI_VCARD_URI,
                        Uri.encode(String.join(":", keys))));
                if (all != null && all.split("BEGIN:VCARD", -1).length - 1 == part.size()) {
                    out.write(Core.cleanCards(all).getBytes("UTF-8"));
                    continue;
                }
            }
            for (Entry e : part) {   // واحدة واحدة إن لم تنجح الدفعة
                String one = null;
                if (!saved) one = vcard(Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, e.lookup));
                else try (InputStream in = new FileInputStream(e.file)) { one = text(in); }
                catch (IOException unreadable) { }
                if (one == null) failed[0]++;
                else out.write(Core.cleanCards(one).getBytes("UTF-8"));
            }
        }
    }

    private String vcard(Uri uri) {
        try (AssetFileDescriptor fd = getContentResolver().openAssetFileDescriptor(uri, "r");
             InputStream in = fd.createInputStream()) {
            return text(in);
        } catch (Exception failed) { return null; }
    }

    private void deliver(File file) {
        Uri uri = OpenProvider.uriFor(file);
        Intent send = new Intent(Intent.ACTION_SEND).setType(OpenProvider.mime(file.getName()))
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(android.content.ClipData.newRawUri("", uri));
        try { startActivity(Intent.createChooser(send, "مشاركة")); } catch (Exception e) { toast("تعذرت المشاركة"); }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
