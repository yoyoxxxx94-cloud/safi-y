package com.safi.files;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.zip.*;

/**
 * الأرشيف: مجلد SafiArchive/الصنف/الملف، وملف أرشيف صافي (ZIP) للإرسال والاستيراد.
 * بلا أي اعتماد على أندرويد.
 */
final class Archive {
    static final String DIR = "SafiArchive";
    /** أول ملف داخل كل أرشيف مرسل: يميّزه، ويحفظ المكان الأصلي لكل ملف. */
    static final String INDEX = "safi-index.tsv";
    static final String OUT = ".out";
    /** أقل من حد تليجرام (2 جيجابايت) بهامش. */
    static final long PART = 1900L * 1000 * 1000;

    static final String[][] KINDS = {
            {"IMG", "الصور"}, {"SHOT", "لقطات الشاشة"}, {"VID", "الفيديو"}, {"NUM", "الأرقام"}, {"PDF", "PDF"}, {"AUDIO", "الصوتيات"},
            {"DOC", "ملفات Word"}, {"XLS", "ملفات Excel"}, {"PPT", "عروض PowerPoint"}, {"HTML", "ملفات HTML"},
            {"MHT", "صفحات MHT"}, {"TXT", "ملفات نصية"}, {"ZIP", "ملفات مضغوطة"}, {"BACKUP", "نسخ احتياطية"}, {"APK", "تطبيقات APK"},
            {"JSON", "ملفات JSON"}, {"CODE", "ملفات برمجة"}, {"SVG", "رسومات SVG"}, {"D3", "مجسمات"},
            {"SKILL", "مهارات SKILL"}, {"OFD", "ملفات OFD"}, {"EBOOK", "كتب إلكترونية"},
            {"CARD", "جهات ومواعيد"}, {"DESIGN", "ملفات تصميم"}, {"FONT", "خطوط"}, {"OTHER", "ملفات أخرى"}};

    private static boolean known(String kind) {
        for (String[] k : KINDS) if (k[0].equals(kind)) return true;
        return false;
    }

    private static File folder(File root, String kind) throws IOException {
        File dir = new File(new File(root, DIR), kind);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("mkdir");
        new File(new File(root, DIR), ".nomedia").createNewFile();
        return dir;
    }

    /** مفتاح الملف في الفهرس: الصنف/الاسم. */
    static String key(File archived) { return archived.getParentFile().getName() + "/" + archived.getName(); }

    /** ينسخ ثم يحذف الأصل. إن تعذر أي منهما بقي الأصل وحده. */
    static boolean move(File from, File to) {
        if (!from.isFile() || to.exists() || to.getParentFile().getUsableSpace() < from.length() + (50L << 20))
            return false;
        try {
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
            if (to.length() == from.length() && Core.hash(to).equals(Core.hash(from)) && from.delete())
                return true;
        } catch (IOException ignored) { }
        to.delete();
        return false;
    }

    private static final String AWAY = ".away.tsv";

    private static void forgetAway(File root, String key) throws IOException {
        Map<String, String> away = read(root, AWAY);
        if (away.remove(key) != null) write(root, AWAY, away);
    }

    static Map<String, String> index(File root) { return read(root, ".index.tsv"); }

    private static Map<String, String> read(File root, String name) {
        Map<String, String> map = new HashMap<>();
        File f = new File(new File(root, DIR), name);
        if (!f.isFile()) return map;
        try { parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), map); }
        catch (IOException ignored) { }
        return map;
    }

    private static void parse(String text, Map<String, String> into) {
        for (String line : text.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab > 0) into.put(line.substring(0, tab), line.substring(tab + 1));
        }
    }

    private static String line(String key, String path) {
        return (key + path).contains("\n") || key.contains("\t") || path.contains("\t") ? "" : key + "\t" + path + "\n";
    }

    private static void save(File root, Map<String, String> map) throws IOException {
        write(root, ".index.tsv", map);
    }

    private static void write(File root, String name, Map<String, String> map) throws IOException {
        StringBuilder s = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) s.append(line(e.getKey(), e.getValue()));
        File dir = new File(root, DIR), tmp = new File(dir, ".index.tmp");
        Files.write(tmp.toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), new File(dir, name).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** ينقل ملفًا إلى الأرشيف ويحفظ مكانه الأصلي. يعيد null إن تعذر. */
    static synchronized File add(File root, File f) {
        try {
            File to = Core.free(new File(folder(root, Core.kind(f)), f.getName()));
            String path = f.getAbsolutePath(), base = root.getAbsolutePath() + File.separator;
            if (!f.renameTo(to) && !move(f, to)) return null;
            forgetAway(root, key(to));   // اسم أُعيد استعماله: لا يرث مكان ملف حُذف
            if (!path.startsWith(base)) {   // من بطاقة الذاكرة: يبقى في ملف محلي لا يدخل في التصدير
                Map<String, String> away = read(root, AWAY);
                away.put(key(to), path);
                write(root, AWAY, away);
            } else {
                Map<String, String> map = index(root);
                map.put(key(to), path.substring(base.length()));
                save(root, map);
            }
            return to;
        } catch (IOException e) { return null; }
    }

    /** ينقل محتوى السلة القديمة إلى الأرشيف. originals: اسم الملف في السلة -> مساره الأصلي. */
    static synchronized int adopt(File root, Map<String, ?> originals) {
        File trash = new File(root, Core.TRASH);
        int moved = adoptFolder(root, new File(trash, "Contacts"), "NUM");
        File[] kids = trash.listFiles();
        if (kids == null) return moved;
        String base = root.getAbsolutePath() + File.separator;
        Map<String, String> map = index(root);
        for (File f : kids) {
            if (!f.isFile() || f.getName().startsWith(".")) continue;
            Object known = originals.get(f.getName());
            String path = known instanceof String ? (String) known : null;
            String name = path != null ? new File(path).getName() : f.getName().replaceFirst("^\\d+__", "");
            if (name.startsWith(".") || name.isEmpty()) name = f.getName();
            try {
                File to = Core.free(new File(folder(root, Core.isBackup(name) || isSafi(f) ? "BACKUP"
                        : Core.isShot(new File(path != null ? path : name)) ? "SHOT" : Core.type(name)), name));
                if (!f.renameTo(to)) continue;
                if (path != null && path.startsWith(base)) map.put(key(to), path.substring(base.length()));
                moved++;
            } catch (IOException ignored) { }
        }
        if (!map.isEmpty()) {
            try { save(root, map); } catch (IOException ignored) { }
        }
        return moved;
    }

    private static int adoptFolder(File root, File from, String kind) {
        File[] kids = from.listFiles();
        if (kids == null) return 0;
        int moved = 0;
        for (File f : kids) {
            try { if (f.isFile() && f.renameTo(Core.free(new File(folder(root, kind), f.getName())))) moved++; }
            catch (IOException ignored) { }
        }
        return moved;
    }

    static int count(File root) {
        int n = 0;
        for (String[] k : KINDS) n += list(root, k[0]).size();
        return n;
    }

    /** ملفات صنف واحد، الأحدث أولًا. */
    static List<File> list(File root, String kind) {
        List<File> out = new ArrayList<>();
        File[] kids = new File(new File(root, DIR), kind).listFiles();
        if (kids != null)
            for (File f : kids) if (f.isFile() && !f.getName().startsWith(".")) out.add(f);
        out.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    /** المكان الأصلي إن كان آمنًا، وإلا التنزيلات. الفهرس المستورد لا يُوثق به. */
    static File home(File root, File archived, String original) {
        File fallback = new File(new File(root, "Download"), archived.getName());
        if (original == null || original.startsWith("/")) return fallback;
        String[] parts = original.split("/");
        for (String p : parts) if (p.isEmpty() || p.startsWith(".")) return fallback;
        if (parts[0].equalsIgnoreCase("Android") || parts[0].equalsIgnoreCase(DIR)
                || parts[0].equalsIgnoreCase(Core.TRASH)) return fallback;
        File dir = new File(root, original).getParentFile();
        return new File(dir, archived.getName());
    }

    /** يرجع ملفًا إلى مكانه دون الكتابة فوق غيره. وإن كانت نسخة مطابقة هناك اكتفى بها. */
    static synchronized File restore(File root, File archived) {
        Map<String, String> map = index(root);
        String key = key(archived);
        File home = home(root, archived, map.get(key)), to = null;
        Map<String, String> away = read(root, AWAY);
        String card = away.get(key);
        if (card != null && new File(card).getParentFile().isDirectory()) {   // البطاقة ما زالت مركبة
            File back = Core.free(new File(card));
            if (archived.renameTo(back) || move(archived, back)) {
                away.remove(key);
                try { write(root, AWAY, away); } catch (IOException ignored) { }
                return back;
            }
        }
        try {
            if (home.isFile() && home.length() == archived.length() && Core.hash(home).equals(Core.hash(archived)))
                to = archived.delete() ? home : null;
        } catch (IOException unreadable) { /* نعيده باسم جديد */ }
        if (to == null) to = Core.restore(archived, home);
        if (to != null && map.remove(key) != null) {
            try { save(root, map); } catch (IOException ignored) { }
        }
        return to;
    }

    /** هل هذا ملف «أرشيف صافي»؟ يقرأ أول مدخل فقط. */
    static boolean isSafi(File f) {
        if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) return false;
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            ZipEntry first = z.getNextEntry();
            return first != null && first.getName().equals(INDEX);
        } catch (Exception no) { return false; }
    }

    /** ملفات جهّزها إصدار سابق في مجلد مخفي: تظهر في التنزيلات. */
    static synchronized int rescue(File root, File downloads) {
        File[] old = new File(new File(root, DIR), OUT).listFiles();
        int moved = 0;
        if (old != null && (downloads.isDirectory() || downloads.mkdirs()))
            for (File f : old)
                if (isSafi(f) && f.renameTo(Core.free(new File(downloads, f.getName())))) moved++;
        return moved;
    }

    static final class Packed {
        final List<File> parts = new ArrayList<>();
        final List<File> tooBig = new ArrayList<>();
        int count;
    }

    /** يجمع الملفات في ملف ZIP واحد داخل out، أو أكثر إن تجاوز الحد. progress: النسبة المئوية. */
    static Packed pack(File root, List<File> files, String name, long limit, File out,
            java.util.function.IntConsumer progress) throws IOException {
        if (!out.isDirectory() && !out.mkdirs()) throw new IOException("mkdir");
        Packed result = new Packed();
        List<List<File>> groups = new ArrayList<>();
        List<File> group = new ArrayList<>();
        long size = 0, total = 0, done = 0;
        for (File f : files) {
            long n = f.length() + 1000;   // هامش لترويسة الملف داخل ZIP
            if (n > limit) { result.tooBig.add(f); continue; }
            if (size + n > limit && !group.isEmpty()) { groups.add(group); group = new ArrayList<>(); size = 0; }
            group.add(f);
            size += n;
            total += f.length();
        }
        if (!group.isEmpty()) groups.add(group);
        Map<String, String> map = index(root);
        byte[] buf = new byte[1 << 16];
        int percent = -1;
        try {
            for (int k = 0; k < groups.size(); k++) {
                File zip = Core.free(new File(out, name + (groups.size() > 1 ? " - " + (k + 1) : "") + ".zip"));
                result.parts.add(zip);
                try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zip)))) {
                    z.setLevel(Deflater.NO_COMPRESSION);   // الصور والفيديو مضغوطة أصلًا
                    StringBuilder s = new StringBuilder("safi\t1\n");
                    for (File f : groups.get(k)) {
                        String path = map.get(key(f));
                        if (path != null) s.append(line(key(f), path));
                    }
                    z.putNextEntry(new ZipEntry(INDEX));
                    z.write(s.toString().getBytes(StandardCharsets.UTF_8));
                    for (File f : groups.get(k)) {
                        z.putNextEntry(new ZipEntry(key(f)));
                        try (InputStream in = new FileInputStream(f)) {
                            for (int n; (n = in.read(buf)) > 0; ) {
                                z.write(buf, 0, n);
                                done += n;
                                int now = (int) (done * 100 / Math.max(1, total));
                                if (now != percent) progress.accept(percent = now);
                            }
                        }
                        result.count++;
                    }
                }
            }
        } catch (IOException | RuntimeException failed) {
            for (File half : result.parts) half.delete();   // لا نترك ملفًا ناقصًا
            throw failed;
        }
        return result;
    }

    static final class Unpacked {
        int added, same, skipped;
        /** ملفات الأرشيف المستورد كما صارت في مجلد الأرشيف. */
        final List<File> files = new ArrayList<>();
    }

    static final class NotSafi extends IOException { }

    /** يستورد أرشيف صافي. لا يكتب إلا داخل مجلدات الأصناف، ولا يستبدل ملفًا موجودًا. */
    static synchronized Unpacked unpack(File root, InputStream source) throws IOException {
        Unpacked result = new Unpacked();
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(source))) {
            ZipEntry entry = z.getNextEntry();
            if (entry == null || !entry.getName().equals(INDEX)) throw new NotSafi();
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            for (int n; (n = z.read(buf)) > 0; ) {
                text.write(buf, 0, n);
                if (text.size() > 8 << 20) throw new NotSafi();
            }
            Map<String, String> theirs = new HashMap<>();
            parse(new String(text.toByteArray(), StandardCharsets.UTF_8), theirs);
            Map<String, String> map = index(root);
            try {
                while ((entry = z.getNextEntry()) != null) {
                    if (entry.isDirectory()) continue;
                    String[] p = entry.getName().split("/", -1);
                    if (p.length != 2 || !known(p[0]) || p[1].isEmpty() || p[1].startsWith(".")
                            || p[1].contains("\\")) { result.skipped++; continue; }
                    File dir = folder(root, p[0]), wanted = new File(dir, p[1]);
                    File tmp = new File(dir, ".incoming");
                    try (OutputStream o = new FileOutputStream(tmp)) {
                        for (int n; (n = z.read(buf)) > 0; ) {
                            if (dir.getUsableSpace() < 100L << 20) throw new IOException("space");
                            o.write(buf, 0, n);
                        }
                    } catch (IOException e) { tmp.delete(); throw e; }
                    if (wanted.isFile() && wanted.length() == tmp.length()
                            && Core.hash(wanted).equals(Core.hash(tmp))) {
                        tmp.delete();
                        result.same++;
                        result.files.add(wanted);
                        String known = theirs.get(entry.getName());
                        if (known != null) map.putIfAbsent(key(wanted), known);
                        continue;
                    }
                    File to = Core.free(wanted);
                    if (!tmp.renameTo(to)) { tmp.delete(); result.skipped++; continue; }
                    forgetAway(root, key(to));
                    String path = theirs.get(entry.getName());
                    if (path != null) map.put(key(to), path);
                    result.added++;
                    result.files.add(to);
                }
            } finally {
                if (!result.files.isEmpty()) save(root, map);
            }
        }
        return result;
    }
}
