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

/** كل الأرقام، والمكررة منها، ونقلها إلى الأرشيف (ملفات vcf). */
public class ContactsActivity extends Activity {
    private static final class Entry {
        long id, changed;
        String name = "", lookup = "";
        final Set<String> numbers = new LinkedHashSet<>();
    }

    private final Map<Long, Entry> people = new HashMap<>();
    private final Map<String, Set<Long>> duplicates = new LinkedHashMap<>();
    private final Set<Long> repeated = new HashSet<>();
    private final Set<Long> selected = new HashSet<>();
    private final List<Object> rows = new ArrayList<>();   // Entry أو عنوان
    private LinearLayout filters, actions;
    private TextView title, status, dupButton;
    private boolean dups, oldest;
    private File archive;
    private final BaseAdapter adapter = new Rows();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        archive = new File(Environment.getExternalStorageDirectory(), Archive.DIR + "/NUM");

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
        LinearLayout updates = Updater.bar(this, "الأرقام", R.drawable.nav_num, done -> {
            dups = false;
            reload();
            ArchiveActivity.changed = true;   // صفحات الملفات تُفحص عند العودة
            done.run();
        });
        dupButton = Ui.duplicates(this, updates, () -> { dups = !dups; selected.clear(); show(); });
        Updater.atFirst(this, updates, "NUM");
        page.addView(updates);

        filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.VERTICAL);
        page.addView(filters);
        status = Ui.text(this, "", 14);
        page.addView(status);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        page.addView(actions);
        page.addView(Ui.nav(this, "NUM", next -> {
            if (next.equals("NUM")) return;
            startActivity(new Intent(this, MainActivity.class).putExtra("page", next)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
            overridePendingTransition(0, 0);
        }));
        setContentView(page);

        if (!permitted()) requestPermissions(new String[]{Manifest.permission.READ_CONTACTS,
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

    private void reload() {
        selected.clear();
        people.clear();
        duplicates.clear();
        repeated.clear();
        if (permitted()) {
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
    }

    private void show() {
        filters.removeAllViews();
        Ui.mark(dupButton, dups);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(Ui.dp(chips, 8), 0, Ui.dp(chips, 8), 0);
        chips.addView(Ui.chip(this, "الأحدث", !oldest, () -> { oldest = false; show(); }));
        chips.addView(Ui.chip(this, "الأقدم", oldest, () -> { oldest = true; show(); }));
        chips.addView(Ui.chip(this, "تصدير الكل", false, this::exportAll));
        chips.addView(Ui.chip(this, "استيراد", false, () -> startActivityForResult(
                new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/*"), 3)));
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
                groups.add(ids);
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
            for (long id : ids) rows.add(people.get(id));
            status.setText(permitted() ? ids.size() + " جهة" : "لم يُمنح إذن جهات الاتصال");
        }
        refresh();
    }

    private void refresh() {
        adapter.notifyDataSetChanged();
        actions.removeAllViews();
        if (selected.isEmpty()) return;
        actions.addView(Ui.action(this, R.drawable.act_delete, "حذف " + selected.size(), Ui.ROSE, this::ask));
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
            {
                CheckBox box = new CheckBox(ContactsActivity.this);
                Ui.tick(box);
                box.setFocusable(false);
                box.setChecked(selected.contains(e.id));
                box.setOnCheckedChangeListener((v, on) -> {
                    if (on) selected.add(e.id); else selected.remove(e.id);
                    refresh();
                });
                line.addView(box);
            }
            TextView t = Ui.text(ContactsActivity.this,
                    e.name + "\n\u200E" + String.join("  |  ", e.numbers), 16);
            line.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            if (!dups && repeated.contains(e.id)) {
                TextView tag = Ui.text(ContactsActivity.this, "مكرر", 13);
                tag.setTextColor(Ui.PINK);
                line.addView(tag);
            }
            line.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, e.lookup)));
                } catch (Exception none) { toast("تعذر فتح جهة الاتصال"); }
            });
            return line;
        }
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
        int done = 0, total = selected.size();
        for (long id : selected) {
            Entry e = people.get(id);
            if (!save(e)) continue;   // لا نحذف ما لم تُحفظ نسخته
            Uri contact = Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, e.lookup);
            if (getContentResolver().delete(contact, null, null) > 0) done++;
        }
        if (done > 0) Sounds.deleted(this);
        toast("نُقل إلى الأرشيف " + done + " من " + total);
        reload();
    }

    private boolean save(Entry e) {
        String safe = e.name.replaceAll("[\\\\/:*?\"<>|\\n]", "_");
        if (safe.length() > 40) safe = safe.substring(0, 40);
        File to = Core.free(new File(archive, safe + ".vcf"));
        Uri vcard = Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, e.lookup);
        try (AssetFileDescriptor fd = getContentResolver().openAssetFileDescriptor(vcard, "r");
             InputStream in = fd.createInputStream();
             FileOutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            out.getFD().sync();
        } catch (Exception failed) {
            to.delete();
            return false;
        }
        return to.length() > 0;
    }

    private void exportAll() {
        if (!permitted()) return;
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        dir.mkdirs();
        File to = Core.free(new File(dir, "contacts.vcf"));
        int done = 0, failed = 0;
        try (FileOutputStream out = new FileOutputStream(to);
             Cursor c = getContentResolver().query(Contacts.CONTENT_URI,
                     new String[]{Contacts.LOOKUP_KEY}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                Uri vcard = Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, c.getString(0));
                try (AssetFileDescriptor fd = getContentResolver().openAssetFileDescriptor(vcard, "r");
                     InputStream in = fd.createInputStream()) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    done++;
                } catch (Exception one) { failed++; }
            }
        } catch (IOException e) {
            toast("تعذر التصدير، امنح إذن الملفات من صفحة الصور");
            return;
        }
        toast("صُدّر " + done + " إلى التنزيلات/" + to.getName() + (failed > 0 ? " وتعذر " + failed : ""));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
