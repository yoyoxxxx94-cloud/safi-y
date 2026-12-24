package com.safi.files;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** يبحث عن المخلفات. لا يحذف شيئًا، وبلا أي اعتماد على أندرويد. */
final class Leftovers {
    static final class Found {
        final List<File> empty = new ArrayList<>(), apks = new ArrayList<>(),
                temp = new ArrayList<>(), orphans = new ArrayList<>(), zero = new ArrayList<>();
        int count() { return empty.size() + apks.size() + temp.size() + orphans.size() + zero.size(); }
    }

    private static final Pattern PACKAGE =
            Pattern.compile("(com|org|net|io|co|me|app|sa)(\\.[A-Za-z][A-Za-z0-9_]*)+");

    private static boolean skipped(File root, File dir) {
        String n = dir.getName();
        if (n.startsWith(".") || Files.isSymbolicLink(dir.toPath())) return true;
        return root.equals(dir.getParentFile())
                && (n.equals("Android") || n.equals(Core.TRASH) || n.equals(Archive.DIR));
    }

    static Found find(File root, Predicate<String> installed) {
        Found out = new Found();
        walk(root, root, out);
        File[] top = root.listFiles();
        if (top != null)
            for (File d : top)
                if (d.isDirectory() && !skipped(root, d) && PACKAGE.matcher(d.getName()).matches()
                        && !installed.test(d.getName()) && !files(d).isEmpty())
                    out.orphans.add(d);
        return out;
    }

    private static void walk(File root, File dir, Found out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        // المجلدات الأساسية (DCIM وDownload وغيرها) لا تُقترح للحذف ولو كانت فارغة
        if (kids.length == 0) {
            if (!dir.equals(root) && !root.equals(dir.getParentFile())) out.empty.add(dir);
            return;
        }
        for (File f : kids) {
            if (f.isDirectory()) {
                if (!skipped(root, f)) walk(root, f, out);
                continue;
            }
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.startsWith(".")) continue;
            if (f.length() == 0) out.zero.add(f);
            else if (Core.type(n).equals("APK")) out.apks.add(f);
            else if (n.endsWith(".log") || n.endsWith(".tmp") || n.endsWith(".temp")) out.temp.add(f);
        }
    }

    /** الملفات الظاهرة داخل مجلد. المخفية تبقى في مكانها. */
    static List<File> files(File dir) {
        List<File> out = new ArrayList<>();
        for (Core.Item i : Core.scan(dir)) out.add(i.file);
        return out;
    }

    /** يحذف المجلدات الفارغة داخل dir ثم dir نفسه. delete لا يحذف مجلدًا فيه شيء. */
    static void prune(File dir) {
        File[] kids = dir.listFiles();
        if (kids != null)
            for (File f : kids) if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) prune(f);
        dir.delete();
    }
}
