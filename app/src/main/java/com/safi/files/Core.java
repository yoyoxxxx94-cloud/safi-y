package com.safi.files;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** منطق الفحص والمكرر والسلة، بلا أي اعتماد على أندرويد. */
final class Core {
    static final String TRASH = "SafiTrash";

    static final class Item {
        final File file; final long size, time;
        Item(File f) { file = f; size = f.length(); time = f.lastModified(); }
    }

    static String type(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) return "OTHER";
        String e = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        switch (e) {
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp": case "heic": case "tif": case "tiff": case "avif": case "jfif": case "ico": return "IMG";
            case "mp4": case "mkv": case "mov": case "avi": case "3gp": case "webm": case "m4v": case "wmv": case "flv": case "mpg": case "mpeg": return "VID";
            case "pdf": return "PDF";
            case "doc": case "docx": case "rtf": case "odt": case "dotx": case "docm": return "DOC";
            case "xls": case "xlsx": case "csv": case "ods": case "tsv": case "xlsm": return "XLS";
            case "ppt": case "pptx": case "odp": case "ppsx": case "pptm": return "PPT";
            case "epub": case "mobi": case "azw3": return "EBOOK";
            case "vcf": case "ics": return "CARD";
            case "psd": case "ai": case "cdr": return "DESIGN";
            case "ttf": case "otf": return "FONT";
            case "html": case "htm": return "HTML";
            case "txt": case "md": return "TXT";
            case "ofd": return "OFD";
            case "mp3": case "m4a": case "wav": case "ogg": case "opus": case "aac": case "amr": case "flac": case "wma": case "mid": case "midi": case "m4b": return "AUDIO";
            case "zip": case "rar": case "7z": case "tar": case "gz": return "ZIP";
            case "apk": case "apks": case "xapk": return "APK";
            case "mht": case "mhtml": return "MHT";
            case "json": return "JSON";
            case "js": case "py": case "java": case "kt": case "css": case "sh": case "xml": case "php": return "CODE";
            case "svg": return "SVG";
            case "glb": case "gltf": case "stl": case "obj": case "fbx": return "D3";
            case "skill": return "SKILL";
            default: return "OTHER";
        }
    }

    /** تخمين من الاسم والامتداد: نسخة لاسترجاع إعدادات أو بيانات. */
    static boolean isBackup(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.matches(".*\\.(bak|backup|k9s|crypt12|crypt14|crypt15)")) return true;
        String type = type(name);   // الكلمة وحدها لا تكفي في الصور والمستندات
        if (!(type.equals("ZIP") || type.equals("JSON") || type.equals("CODE") || type.equals("TXT") || type.equals("OTHER")))
            return false;
        return n.contains("backup") || n.contains("export") || n.contains("نسخة احتياطية")
                || n.contains("نسخه احتياطيه") || n.contains("نسخة_احتياطية") || n.contains("أرشيف صافي");
    }

    private static final Map<String, Boolean> SAFI_ZIPS = new java.util.concurrent.ConcurrentHashMap<>();

    /** لقطة شاشة: صورة اسمها كذلك أو في مجلد اللقطات. */
    static boolean isShot(File f) {
        if (!type(f.getName()).equals("IMG")) return false;
        String n = f.getName().toLowerCase(Locale.ROOT);
        File dir = f.getParentFile();
        return n.startsWith("screenshot") || n.startsWith("screen_shot") || n.startsWith("لقطة شاشة")
                || dir != null && dir.getName().equalsIgnoreCase("Screenshots");
    }

    /** قسم الملف: «نسخ احتياطية» تسبق نوعه. ويُعرف أرشيف صافي من محتواه ولو تغير اسمه. */
    static String kind(File f) {
        String name = f.getName();
        if (isBackup(name)) return "BACKUP";
        if (isShot(f)) return "SHOT";
        if (name.toLowerCase(Locale.ROOT).endsWith(".zip") && SAFI_ZIPS.computeIfAbsent(
                f.getPath() + ":" + f.length() + ":" + f.lastModified(), k -> Archive.isSafi(f))) return "BACKUP";
        return type(name);
    }

    /** سطر تنبيه يضاف إلى سؤال الحذف. */
    static String warning(Iterable<File> files) {
        int n = 0;
        for (File f : files) if (kind(f).equals("BACKUP")) n++;
        return n == 0 ? "" : "\n\n⚠️ منها " + n + " نسخة احتياطية. تأكد أنك لا تحتاجها.";
    }

    /** كل الملفات. تُتجاوز المجلدات المخفية والروابط ومجلد Android والسلة. */
    static List<Item> scan(File root) {
        List<Item> out = new ArrayList<>();
        Deque<File> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            File[] kids = stack.pop().listFiles();
            if (kids == null) continue;
            for (File f : kids) {
                String n = f.getName();
                if (n.startsWith(".") || Files.isSymbolicLink(f.toPath())) continue;
                if (f.isDirectory()) {
                    boolean atRoot = root.equals(f.getParentFile());
                    if (!(atRoot && (n.equals("Android") || n.equals(TRASH) || n.equals(Archive.DIR)))) stack.push(f);
                } else out.add(new Item(f));
            }
        }
        return out;
    }

    /** بداية اليوم، أو بداية الأسبوع (الأحد)، للوقت المعطى. */
    static long period(long time, boolean week) {
        Calendar c = new GregorianCalendar();
        c.setTimeInMillis(time);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (week) c.add(Calendar.DAY_OF_MONTH, -(c.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY));
        return c.getTimeInMillis();
    }

    /** يقسم قائمة مرتبة إلى أيام أو أسابيع، ويبقي ترتيبها داخل كل قسم. */
    static Map<Long, List<Item>> periods(List<Item> sorted, boolean week, boolean oldestFirst) {
        Map<Long, List<Item>> out = new TreeMap<>(oldestFirst
                ? Comparator.<Long>naturalOrder() : Comparator.<Long>reverseOrder());
        for (Item i : sorted) out.computeIfAbsent(period(i.time, week), k -> new ArrayList<>()).add(i);
        return out;
    }

    static String hash(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            StringBuilder s = new StringBuilder();
            for (byte b : md.digest()) s.append(String.format("%02x", b & 0xff));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }

    /** مجموعات الملفات المتطابقة محتوى. الأقدم أولًا في كل مجموعة. */
    static List<List<Item>> duplicates(List<Item> items) {
        Map<Long, List<Item>> bySize = new HashMap<>();
        for (Item i : items)
            if (i.size > 0) bySize.computeIfAbsent(i.size, k -> new ArrayList<>()).add(i);
        List<List<Item>> out = new ArrayList<>();
        for (List<Item> same : bySize.values()) {
            if (same.size() < 2) continue;
            Map<String, List<Item>> byHash = new HashMap<>();
            for (Item i : same) {
                try { byHash.computeIfAbsent(hash(i.file), k -> new ArrayList<>()).add(i); }
                catch (IOException unreadable) { /* لا نحكم على ملف لا يُقرأ */ }
            }
            for (List<Item> g : byHash.values())
                if (g.size() > 1) {
                    g.sort(Comparator.<Item>comparingLong(i -> i.time)
                            .thenComparingInt(i -> i.file.getPath().length()));
                    out.add(g);
                }
        }
        out.sort((a, b) -> Long.compare(b.get(0).size * (b.size() - 1), a.get(0).size * (a.size() - 1)));
        return out;
    }

    /** يتأكد لحظة الحذف أن نسخة مطابقة غير محددة ما زالت موجودة. */
    static boolean safeToRemove(Item item, List<Item> group, Set<File> selected) {
        try {
            String h = hash(item.file);
            for (Item other : group)
                if (!selected.contains(other.file) && other.file.isFile() && hash(other.file).equals(h))
                    return true;
        } catch (IOException e) { return false; }
        return false;
    }

    /** يوحد كتابة الرقم: 0501234567 و +966501234567 و ٠٥٠١٢٣٤٥٦٧ رقم واحد. "" إن كان قصيرًا. */
    static String phoneKey(String number) {
        StringBuilder d = new StringBuilder();
        for (char c : number.toCharArray())
            if (Character.isDigit(c)) d.append(Character.digit(c, 10));
        if (d.length() < 7) return "";
        return d.length() > 9 ? d.substring(d.length() - 9) : d.toString();
    }

    /** الرقم صافيًا: بلا شرطات ولا مسافات، والسعودي يبدأ بالصفر. غيره يبقى بمفتاح دولته. */
    static String clean(String number) {
        StringBuilder d = new StringBuilder();
        for (char c : number.toCharArray()) {
            if (Character.isDigit(c)) d.append(Character.digit(c, 10));
            else if (c == '*' || c == '#' || c == ',' || c == ';' || c == '+' && d.length() == 0) d.append(c);
        }
        String n = d.toString();
        if (n.matches("(\\+|00)?966(5\\d{8}|1[1-7]\\d{7})")) return "0" + n.substring(n.indexOf("966") + 3);
        return n.isEmpty() ? number.trim() : n;
    }

    /** كل رقم مرة واحدة مهما اختلفت كتابته، وصافيًا. */
    static List<String> uniqueNumbers(Collection<String> numbers) {
        Map<String, String> one = new LinkedHashMap<>();
        for (String n : numbers) {
            String tidy = clean(n), key = phoneKey(tidy);
            one.putIfAbsent(key.isEmpty() ? tidy : key, tidy);
        }
        return new ArrayList<>(one.values());
    }

    /** بطاقات vcf بأرقام صافية، ولا يتكرر الرقم في البطاقة الواحدة. */
    static String cleanCards(String vcf) {
        StringBuilder out = new StringBuilder();
        Set<String> seen = new HashSet<>();
        for (String line : vcf.split("\r?\n")) {
            if (line.startsWith("BEGIN:VCARD")) seen.clear();
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).matches("(?i)([\\w-]+\\.)?TEL(;.*)?")) {
                String tidy = clean(line.substring(colon + 1));
                if (!seen.add(tidy)) continue;
                line = line.substring(0, colon + 1) + tidy;
            }
            out.append(line).append("\r\n");
        }
        return out.toString();
    }

    /** للبحث: بلا تشكيل، والهمزات ألف، والتاء المربوطة هاء. */
    static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[\\u064B-\\u0652\\u0640]", "")
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي').trim();
    }

    /** جدول Excel من عمودين، والأرقام فيه نصوص حتى لا يضيع صفرها. كل صف: الاسم ثم الرقم. */
    static void xlsx(OutputStream to, List<String[]> rows) throws IOException {
        StringBuilder sheet = new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<sheetViews><sheetView workbookViewId=\"0\" rightToLeft=\"1\"/></sheetViews>"
                + "<cols><col min=\"1\" max=\"1\" width=\"40\" customWidth=\"1\"/>"
                + "<col min=\"2\" max=\"2\" width=\"22\" customWidth=\"1\"/></cols><sheetData>");
        List<String[]> all = new ArrayList<>();
        all.add(new String[]{"الاسم", "الرقم"});
        all.addAll(rows);
        for (String[] row : all) {
            sheet.append("<row>");
            for (String cell : row)
                sheet.append("<c t=\"inlineStr\"><is><t>").append(xml(cell)).append("</t></is></c>");
            sheet.append("</row>");
        }
        sheet.append("</sheetData></worksheet>");
        String office = "application/vnd.openxmlformats-officedocument.spreadsheetml.";
        String rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
        String pack = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";
        String[][] parts = {
                {"[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                        + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                        + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + office + "sheet.main+xml\"/>"
                        + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"" + office + "worksheet+xml\"/></Types>"},
                {"_rels/.rels", pack + "<Relationship Id=\"rId1\" Type=\"" + rel + "/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"},
                {"xl/workbook.xml", "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"" + rel + "\">"
                        + "<sheets><sheet name=\"الأرقام\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"},
                {"xl/_rels/workbook.xml.rels", pack + "<Relationship Id=\"rId1\" Type=\"" + rel + "/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>"},
                {"xl/worksheets/sheet1.xml", sheet.toString()}};
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(to)) {
            for (String[] part : parts) {
                zip.putNextEntry(new ZipEntry(part[0]));
                zip.write(part[1].getBytes("UTF-8"));
                zip.closeEntry();
            }
        }
    }

    private static String xml(String s) {
        return s.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "")
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** هل يبدأ الاسم نفسه بالمكتوب؟ */
    static boolean begins(String query, String name) { return plain(name).startsWith(plain(query)); }

    /** يبدأ الاسم أو إحدى كلماته بالمكتوب، أو يحوي الرقم المكتوب. */
    static boolean found(String query, String name, Collection<String> numbers) {
        String q = plain(query);
        String all = plain(name);
        if (q.isEmpty() || all.startsWith(q)) return true;
        for (int i = 1; i < all.length(); i++) {
            if (Character.isLetterOrDigit(all.charAt(i - 1)) || !all.startsWith(q, i)) continue;
            // «ا» وحدها لا تجلب كل كلمة فيها «ال» التعريف
            if (q.length() > 2 || !all.startsWith("ال", i)) return true;
        }
        if (!q.matches("[\\p{Nd} +()-]+")) return false;
        String digits = digits(q).replaceFirst("^0+", "");
        if (digits.isEmpty()) return false;
        for (String n : numbers) if (digits(n).contains(digits)) return true;
        return false;
    }

    private static String digits(String s) {
        StringBuilder d = new StringBuilder();
        for (char c : s.toCharArray()) if (Character.isDigit(c)) d.append(Character.digit(c, 10));
        return d.toString();
    }

    /** true إن بقيت في كل مجموعة مكررة جهة اتصال واحدة على الأقل غير محددة. */
    static boolean keepsOne(Collection<? extends Set<Long>> groups, Set<Long> selected) {
        for (Set<Long> g : groups)
            if (selected.containsAll(g)) return false;
        return true;
    }

    /** رقم الإصدار من وسم مثل v12، أو 0 إن لم يكن صالحًا. */
    static int release(String tag) {
        return tag.matches("v\\d{1,9}") ? Integer.parseInt(tag.substring(1)) : 0;
    }

    /** أسماء الملفات داخل ZIP دون فك الضغط، أو null إن تعذرت قراءته. */
    static List<String> zipNames(File f) {
        for (String encoding : new String[]{"UTF-8", "windows-1256"}) {   // أسماء عربية قديمة
            try (ZipFile zip = new ZipFile(f, Charset.forName(encoding))) {
                List<String> out = new ArrayList<>();
                for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                    ZipEntry entry = e.nextElement();
                    if (!entry.isDirectory()) out.add(entry.getName());
                }
                return out;
            } catch (Exception tryNext) { }
        }
        return null;
    }

    /** اسم غير مستعمل، حتى لا يُكتب فوق ملف موجود. */
    static File free(File wanted) {
        File f = wanted;
        String n = wanted.getName();
        int dot = n.lastIndexOf('.');
        String base = dot > 0 ? n.substring(0, dot) : n, ext = dot > 0 ? n.substring(dot) : "";
        for (int k = 2; f.exists(); k++) f = new File(wanted.getParentFile(), base + " (" + k + ")" + ext);
        return f;
    }

    /** ينقل إلى السلة ويعيد الملف الجديد، أو null إن تعذر. */
    static File trash(File root, File f) {
        File dir = new File(root, TRASH);
        if (!dir.isDirectory() && !dir.mkdirs()) return null;
        try { new File(dir, ".nomedia").createNewFile(); } catch (IOException ignored) { }
        String name = f.getName();
        if (name.length() > 80) name = name.substring(name.length() - 80);
        File to = free(new File(dir, System.currentTimeMillis() + "__" + name));
        return f.renameTo(to) ? to : null;
    }

    static File restore(File trashed, File original) {
        File parent = original.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) return null;
        File to = free(original);
        return trashed.renameTo(to) ? to : null;
    }
}
