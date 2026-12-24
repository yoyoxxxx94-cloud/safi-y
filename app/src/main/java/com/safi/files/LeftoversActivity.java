package com.safi.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Environment;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.*;

/** قسم المخلفات: لا يحدد شيئًا من نفسه. */
public class LeftoversActivity extends Activity {
    private File root;
    private LinearLayout list;
    private Button remove;
    private final Set<File> selected = new LinkedHashSet<>();
    private final Set<File> orphans = new HashSet<>(), empties = new HashSet<>();
    private boolean busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = Environment.getExternalStorageDirectory();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setBackgroundColor(Color.WHITE);
        TextView title = Ui.text(this, "المخلفات", 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(title);
        TextView warn = Ui.text(this, "راجع قبل الحذف، فقد يكون في المجلد ملفات مهمة.", 13);
        warn.setTextColor(Ui.ORANGE);
        page.addView(warn);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        remove = new Button(this);
        remove.setOnClickListener(v -> ask());
        page.addView(remove);
        setContentView(page);
        search();
    }

    private boolean installed(String name) {
        try { getPackageManager().getPackageInfo(name, 0); return true; }
        catch (PackageManager.NameNotFoundException no) { return false; }
    }

    private void search() {
        busy = true;
        selected.clear();
        remove.setVisibility(View.GONE);
        list.removeAllViews();
        list.addView(Ui.text(this, "جارٍ الفحص…", 15));
        new Thread(() -> {
            Leftovers.Found found = Leftovers.find(root, this::installed);
            runOnUiThread(() -> show(found));
        }).start();
    }

    private void show(Leftovers.Found found) {
        busy = false;
        list.removeAllViews();
        orphans.clear();
        orphans.addAll(found.orphans);
        empties.clear();
        empties.addAll(found.empty);
        group("مجلدات فارغة", found.empty);
        group("ملفات تثبيت APK", found.apks);
        group("ملفات مؤقتة", found.temp);
        group("قد تكون لتطبيق محذوف (تخمين)", found.orphans);
        if (list.getChildCount() == 0) list.addView(Ui.text(this, "لا توجد مخلفات", 15));
    }

    private void group(String name, List<File> files) {
        if (files.isEmpty()) return;
        TextView head = Ui.text(this, name + "  (" + files.size() + ")", 16);
        head.setTextColor(Ui.GREEN);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        list.addView(head);
        for (File f : files.subList(0, Math.min(files.size(), 200))) {
            CheckBox box = new CheckBox(this);
            String detail = empties.contains(f) || f.isFile() && f.length() == 0 ? Ui.ZERO
                    : orphans.contains(f) ? Leftovers.files(f).size() + " ملف"
                    : Formatter.formatFileSize(this, f.length());
            box.setText(Ui.red("\u200E" + f.getPath().substring(root.getPath().length() + 1) + "\n" + detail));
            box.setPadding(Ui.dp(box, 8), Ui.dp(box, 8), Ui.dp(box, 8), Ui.dp(box, 8));
            box.setOnCheckedChangeListener((v, on) -> {
                if (on) selected.add(f); else selected.remove(f);
                remove.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
                remove.setText("حذف إلى الأرشيف (" + selected.size() + ")");
            });
            list.addView(box);
        }
    }

    private void ask() {
        if (busy) return;
        new AlertDialog.Builder(this)
                .setMessage("حذف " + selected.size() + "؟\nالملفات تنتقل إلى الأرشيف. أما المجلدات الفارغة فتُحذف.")
                .setPositiveButton("نعم", (d, w) -> clean())
                .setNegativeButton("إلغاء", null).show();
    }

    private void clean() {
        busy = true;
        remove.setEnabled(false);
        List<File> picked = new ArrayList<>(selected);
        new Thread(() -> {
            int moved = 0, removed = 0, failed = 0;
            for (File f : picked) {
                if (empties.contains(f)) {
                    if (f.delete()) removed++; else failed++;   // لا يُحذف إن امتلأ منذ الفحص
                    continue;
                }
                List<File> files = orphans.contains(f) ? Leftovers.files(f) : Collections.singletonList(f);
                for (File one : files) {
                    if (Archive.add(root, one) == null) { failed++; continue; }
                    moved++;
                    MediaScannerConnection.scanFile(getApplicationContext(), new String[]{one.getAbsolutePath()}, null, null);
                }
                if (orphans.contains(f)) Leftovers.prune(f);
            }
            String done = "نُقل إلى الأرشيف " + moved + (removed > 0 ? "، وحُذف " + removed + " مجلد فارغ" : "")
                    + (failed > 0 ? "، وتعذر " + failed : "");
            runOnUiThread(() -> {
                ArchiveActivity.changed = true;
                if (isDestroyed()) return;
                Toast.makeText(this, done, Toast.LENGTH_LONG).show();
                remove.setEnabled(true);
                search();
            });
        }).start();
    }
}
