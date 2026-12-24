package com.safi.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Environment;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;

/** قسم المخلفات: «فارغ 0 بايت» وحده، و«يوم» للباقي. لا يحدد شيئًا من نفسه. */
public class LeftoversActivity extends Activity {
    private static final int RED = Color.rgb(211, 47, 47);
    private File root;
    private TextView remove;
    private CheckBox pick;
    private TextView byEmpty, byDay, status;
    private Runnable finished;   // يُستدعى بعد إعادة الفحص
    private boolean daily, busy, folders;   // folders = قسم «المجلدات الفارغة»
    private Leftovers.Found found = new Leftovers.Found();
    private final Set<File> selected = new LinkedHashSet<>();
    private final Set<File> orphans = new HashSet<>(), empties = new HashSet<>();
    private final List<File> shown = new ArrayList<>();
    private final List<Object> rows = new ArrayList<>();   // File أو Day
    private final BaseAdapter adapter = new Rows();

    private static final class Day {
        final String title; final List<File> files = new ArrayList<>();
        Day(String title) { this.title = title; }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = Environment.getExternalStorageDirectory();
        folders = getIntent().getBooleanExtra("folders", false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        Ui.paper(this, page);
        // لا عنوان: زر التحديث يحمل اسم الصفحة
        LinearLayout updates = Updater.bar(this, folders ? "المجلدات الفارغة" : "المخلفات", R.drawable.sync, done -> {
            finished = done;
            if (!busy) search();
        });
        ((LinearLayout.LayoutParams) updates.getLayoutParams()).topMargin = Ui.dp(updates, 8);
        Updater.atFirst(this, updates, folders ? "EMPTY" : "LEFT");
        page.addView(updates);

        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(Ui.dp(tools, 8), 0, Ui.dp(tools, 8), 0);
        pick = new CheckBox(this);
        Ui.tick(pick);
        pick.setText("تحديد");
        pick.setOnClickListener(v -> {
            selected.clear();
            if (pick.isChecked()) selected.addAll(shown);
            refresh();
        });
        tools.addView(pick);
        byEmpty = Ui.chip(this, "فارغ 0 بايت", false, () -> choose(false));
        byDay = Ui.chip(this, "يوم", false, () -> choose(true));
        tools.addView(byEmpty);
        tools.addView(byDay);
        if (folders) {
            byEmpty.setVisibility(View.GONE);
            byDay.setVisibility(View.GONE);
        }
        page.addView(tools);
        status = Ui.text(this, "", 13);
        status.setTextColor(Ui.ORANGE);
        page.addView(status);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        remove = Ui.action(this, R.drawable.act_delete, "حذف", Ui.ROSE, this::ask);
        LinearLayout bottom = new LinearLayout(this);
        bottom.setPadding(Ui.dp(bottom, 8), 0, Ui.dp(bottom, 8), Ui.dp(bottom, 6));
        bottom.addView(remove);
        page.addView(bottom);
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
        rows.clear();
        shown.clear();
        refresh();
        status.setText("جارٍ الفحص…");
        new Thread(() -> {
            Leftovers.Found result;
            if (folders) {
                result = new Leftovers.Found();
                result.empty.addAll(Leftovers.emptyFolders(root));
                for (File card : Cards.find(this)) result.empty.addAll(Leftovers.emptyFolders(card));
            } else result = Leftovers.find(root, this::installed);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                busy = false;
                found = result;
                orphans.clear();
                orphans.addAll(found.orphans);
                empties.clear();
                empties.addAll(found.empty);
                show();
                if (finished != null) finished.run();
                finished = null;
            });
        }).start();
    }

    private void choose(boolean day) {
        daily = day;
        selected.clear();
        show();
    }

    private void show() {
        rows.clear();
        shown.clear();
        if (!daily) {
            shown.addAll(found.zero);
            shown.addAll(found.empty);
            rows.addAll(shown);
        } else {
            List<Core.Item> items = new ArrayList<>();
            for (List<File> group : Arrays.asList(found.apks, found.temp, found.orphans))
                for (File f : group) items.add(new Core.Item(f));
            items.sort((a, b) -> Long.compare(b.time, a.time));
            for (Map.Entry<Long, List<Core.Item>> d : Core.periods(items, false, false).entrySet()) {
                Day day = new Day(name(d.getKey()));
                for (Core.Item i : d.getValue()) day.files.add(i.file);
                rows.add(day);
                rows.addAll(day.files);
                shown.addAll(day.files);
            }
        }
        status.setText(shown.isEmpty() ? "لا يوجد شيء هنا"
                : daily ? "راجع قبل الحذف، فقد يكون فيه ما تحتاجه." : shown.size() + " فارغ");
        refresh();
    }

    private String name(long time) {
        if (DateUtils.isToday(time)) return "اليوم";
        if (DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS)) return "أمس";
        return new SimpleDateFormat("d MMMM yyyy", new Locale("ar")).format(new Date(time));
    }

    private void refresh() {
        for (TextView chip : new TextView[]{byEmpty, byDay}) {
            boolean on = chip == (daily ? byDay : byEmpty);
            int ink = chip == byEmpty ? RED : on ? Ui.BLUE : Color.DKGRAY;
            chip.setTextColor(ink);
            chip.setTypeface(on || chip == byEmpty ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            chip.setBackground(Ui.box(chip, Color.WHITE, 18, on ? ink : Color.LTGRAY));
        }
        pick.setChecked(!shown.isEmpty() && selected.containsAll(shown));
        remove.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        remove.setText("حذف المحدد (" + selected.size() + ")");
        adapter.notifyDataSetChanged();
    }

    /** المربع ونصه داخل بطاقة بيضاء كبقية الصفحات. */
    private View card(CheckBox box) {
        LinearLayout line = new LinearLayout(this);
        line.addView(box, new LinearLayout.LayoutParams(-1, -2));
        Ui.card(line);
        return line;
    }

    private class Rows extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int p, View old, ViewGroup parent) {
            Object row = rows.get(p);
            CheckBox box = new CheckBox(LeftoversActivity.this);
            Ui.tick(box);
            box.setPadding(Ui.dp(box, 8), Ui.dp(box, 8), Ui.dp(box, 8), Ui.dp(box, 8));
            if (row instanceof Day) {
                Day day = (Day) row;
                box.setText(day.title);
                box.setTextColor(Color.GRAY);
                box.setChecked(selected.containsAll(day.files));
                box.setOnClickListener(v -> {
                    if (box.isChecked()) selected.addAll(day.files); else selected.removeAll(day.files);
                    refresh();
                });
                return card(box);
            }
            File f = (File) row;
            String detail = empties.contains(f) || !orphans.contains(f) && f.length() == 0 ? Ui.ZERO
                    : orphans.contains(f) ? Leftovers.files(f).size() + " ملف • قد يكون لتطبيق محذوف (تخمين)"
                    : Formatter.formatFileSize(LeftoversActivity.this, f.length());
            String where = f.getPath().startsWith(root.getPath() + File.separator)
                    ? f.getPath().substring(root.getPath().length() + 1) : f.getPath();
            box.setText(Ui.red("\u200E" + where + "\n" + detail));
            box.setChecked(selected.contains(f));
            box.setOnClickListener(v -> {
                if (box.isChecked()) selected.add(f); else selected.remove(f);
                refresh();
            });
            return card(box);
        }
    }

    private void ask() {
        if (busy) return;
        new AlertDialog.Builder(this)
                .setMessage("حذف " + selected.size() + "؟\nالملفات تنتقل إلى الأرشيف. أما المجلدات الفارغة فتُحذف." + Core.warning(selected))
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
                    Leftovers.prune(f);   // لا يُحذف ما امتلأ منذ الفحص
                    if (f.exists()) failed++; else removed++;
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
            boolean any = moved + removed > 0;
            runOnUiThread(() -> {
                if (any) Sounds.deleted(this);
                ArchiveActivity.changed = true;
                if (isDestroyed()) return;
                Toast.makeText(this, done, Toast.LENGTH_LONG).show();
                remove.setEnabled(true);
                search();
            });
        }).start();
    }
}
