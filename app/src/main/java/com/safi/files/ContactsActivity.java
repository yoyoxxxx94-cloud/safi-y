package com.safi.files;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Contacts;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.util.*;

/** الأرقام المكررة: تُنقل جهة الاتصال إلى أرشيف (ملف vcf) ثم تزال من الدليل. */
public class ContactsActivity extends Activity {
    private static final class Entry {
        String name = "", lookup = "";
        final Set<String> numbers = new LinkedHashSet<>();
    }

    private final Map<Long, Entry> people = new HashMap<>();
    private final Map<String, Set<Long>> duplicates = new LinkedHashMap<>();
    private final Set<Long> selected = new HashSet<>();
    private LinearLayout list;
    private File archive;
    private boolean inArchive;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        archive = new File(Environment.getExternalStorageDirectory(), Core.TRASH + "/Contacts");

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout top = new LinearLayout(this);
        top.addView(button("المكررة", v -> load()));
        top.addView(button("الأرشيف", v -> showArchive()));
        top.addView(button("تصدير الكل", v -> exportAll()));
        top.addView(button("استيراد", v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("text/*"), 3)));
        HorizontalScrollView bar = new HorizontalScrollView(this);
        bar.addView(top);
        page.addView(bar);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(button("نقل المحدد إلى الأرشيف", v -> ask()));
        setContentView(page);

        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED)
            load();
        else requestPermissions(new String[]{Manifest.permission.READ_CONTACTS,
                Manifest.permission.WRITE_CONTACTS}, 2);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (r.length == 2 && r[0] == PackageManager.PERMISSION_GRANTED
                && r[1] == PackageManager.PERMISSION_GRANTED) load();
        else line("لم يُمنح إذن جهات الاتصال");
    }

    private void load() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return;
        inArchive = false;
        people.clear();
        duplicates.clear();
        selected.clear();
        list.removeAllViews();
        Map<String, Set<Long>> byNumber = new LinkedHashMap<>();
        String[] columns = {Phone.CONTACT_ID, Phone.LOOKUP_KEY, Phone.DISPLAY_NAME, Phone.NUMBER};
        try (Cursor c = getContentResolver().query(Phone.CONTENT_URI, columns, null, null, Phone.DISPLAY_NAME)) {
            while (c != null && c.moveToNext()) {
                String number = c.getString(3);
                if (number == null) continue;
                long id = c.getLong(0);
                Entry e = people.computeIfAbsent(id, k -> new Entry());
                e.lookup = c.getString(1);
                e.name = String.valueOf(c.getString(2));
                e.numbers.add(number);
                String key = Core.phoneKey(number);
                if (!key.isEmpty()) byNumber.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(id);
            }
        }
        for (Map.Entry<String, Set<Long>> g : byNumber.entrySet())
            if (g.getValue().size() > 1) duplicates.put(g.getKey(), g.getValue());

        if (duplicates.isEmpty()) line("لا توجد أرقام مكررة بين جهات الاتصال");
        Map<Long, List<CheckBox>> boxes = new HashMap<>();
        for (Set<Long> ids : duplicates.values()) {
            line("— رقم مكرر في " + ids.size() + " جهات —");
            for (long id : ids) {
                Entry e = people.get(id);
                CheckBox box = new CheckBox(this);
                box.setText(e.name + "\n" + joined(e.numbers));
                box.setChecked(selected.contains(id));
                boxes.computeIfAbsent(id, k -> new ArrayList<>()).add(box);
                box.setOnCheckedChangeListener((v, on) -> {
                    if (on) selected.add(id); else selected.remove(id);
                    for (CheckBox other : boxes.get(id)) other.setChecked(on);
                });
                list.addView(box);
            }
        }
    }

    private static String joined(Set<String> numbers) {
        return "\u200E" + String.join("  |  ", numbers);
    }

    private void ask() {
        if (selected.isEmpty()) return;
        if (!Core.keepsOne(duplicates.values(), selected)) {
            toast("اترك جهة واحدة على الأقل من كل رقم مكرر");
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("نقل " + selected.size() + " جهة إلى الأرشيف؟\n"
                        + "ستختفي من الدليل بكل بياناتها وأرقامها، وقد تختفي من حسابك المتزامن مثل Google.")
                .setPositiveButton("نعم", (d, w) -> move())
                .setNegativeButton("إلغاء", null).show();
    }

    private void move() {
        if (!archive.isDirectory() && !archive.mkdirs()) {
            toast("امنح إذن الملفات من الشاشة الرئيسية أولًا");
            return;
        }
        int done = 0;
        for (long id : selected) {
            Entry e = people.get(id);
            if (!save(e)) continue;   // لا نحذف ما لم تُحفظ نسخته
            Uri contact = Uri.withAppendedPath(Contacts.CONTENT_LOOKUP_URI, e.lookup);
            if (getContentResolver().delete(contact, null, null) > 0) done++;
        }
        toast("نُقل " + done + " من " + selected.size());
        load();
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

    @Override public void onBackPressed() {
        if (inArchive) load();
        else super.onBackPressed();
    }

    private void exportAll() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return;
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
            toast("تعذر التصدير، امنح إذن الملفات من الشاشة الرئيسية");
            return;
        }
        toast("صُدّر " + done + " إلى التنزيلات/" + to.getName() + (failed > 0 ? " وتعذر " + failed : ""));
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code != 3 || result != RESULT_OK || data == null) return;
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(data.getData(), "text/x-vcard")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(i); } catch (Exception e) { toast("لا يوجد تطبيق يستورد جهات الاتصال"); }
    }

    private void showArchive() {
        inArchive = true;
        list.removeAllViews();
        selected.clear();
        duplicates.clear();
        File[] files = archive.listFiles();
        if (files == null || files.length == 0) { line("الأرشيف فارغ"); return; }
        line("اضغط على الاسم لإعادته إلى جهات الاتصال");
        for (File f : files)
            list.addView(button(f.getName().replace(".vcf", ""), v -> {
                Intent i = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(OpenProvider.uriFor(f), "text/x-vcard")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(i); } catch (Exception e) { toast("لا يوجد تطبيق يستورد جهة الاتصال"); }
            }));
    }

    private void line(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setPadding(24, 24, 24, 12);
        list.addView(t);
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
