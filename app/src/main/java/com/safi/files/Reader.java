package com.safi.files;

import java.io.*;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/** يقرأ ملفات أوفيس والكتب وجهات الاتصال ويحولها إلى صفحة للعرض. لا يغيّر الملف. */
final class Reader {
    private static final int OUT_LIMIT = 1_500_000, ROW_LIMIT = 2000, COL_LIMIT = 60;
    private static final long ENTRY_LIMIT = 300L * 1024 * 1024;

    static String ext(String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    static boolean page(String name) {
        switch (ext(name)) {
            case "docx": case "docm": case "dotx": case "odt": case "rtf":
            case "xlsx": case "xlsm": case "ods": case "csv": case "tsv":
            case "pptx": case "pptm": case "ppsx": case "odp":
            case "vcf": case "ics": return true;
            default: return false;
        }
    }

    static String html(File f) throws Exception {
        String e = ext(f.getName());
        StringBuilder out = new StringBuilder();
        switch (e) {
            case "docx": case "docm": case "dotx": word(f, out); break;
            case "xlsx": case "xlsm": sheets(f, out); break;
            case "pptx": case "pptm": case "ppsx": slides(f, out); break;
            case "odt": case "ods": case "odp": open(f, out); break;
            case "rtf": paragraphs(out, rtf(text(f))); break;
            case "csv": case "tsv": table(out, text(f), e.equals("tsv")); break;
            case "vcf": contacts(out, text(f)); break;
            case "ics": events(out, text(f)); break;
            default: throw new IOException("unsupported");
        }
        if (out.length() >= OUT_LIMIT) out.append("<p>… (عُرض أول جزء من الملف)</p>");
        return "<!doctype html><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<style>body{font-size:16px;line-height:1.7;margin:12px;color:#222}"
                + "p{margin:0 0 8px;white-space:pre-wrap}h3{color:#4c7a2c}table{border-collapse:collapse;margin-bottom:16px}"
                + "td{border:1px solid #ccc;padding:4px 8px;vertical-align:top;white-space:pre-wrap;min-width:40px}"
                + ".card{border:1px solid #ddd;border-radius:10px;padding:8px 12px;margin-bottom:8px}</style>"
                + "<body dir=\"auto\">" + out + "</body>";
    }

    /** النص وحده من صفحة، لإرساله إلى الترجمة. */
    static String plain(String html) {
        return html.replaceAll("(?is)<(style|script|head)\\b.*?</\\1\\s*>", " ")
                .replaceAll("(?i)<br\\s*/?>|</(p|tr|h[1-6]|div|li)\\s*>", "\n")
                .replaceAll("(?i)</td\\s*>", " ")
                .replaceAll("<[^>]*>", "")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&amp;", "&")
                .replaceAll("[ \\t]+", " ").replaceAll("\\s*\n\\s*", "\n").trim();
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    // ---------------- ZIP ----------------

    static ZipFile zip(File f) throws IOException {
        try {
            ZipFile z = new ZipFile(f, StandardCharsets.UTF_8);
            try {
                for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) e.nextElement();
                return z;
            } catch (RuntimeException badName) { z.close(); }
        } catch (IOException | RuntimeException badName) { }
        return new ZipFile(f, Charset.forName("windows-1256"));
    }

    /** يخرج ملفًا واحدًا من داخل ZIP إلى مجلد مؤقت باسمه فقط، فلا يخرج عن المجلد. */
    static File extract(File archive, String name, File dir) throws IOException {
        String base = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        if (base.isEmpty() || base.equals(".") || base.equals("..")) throw new IOException("name");
        if (base.length() > 80) base = base.substring(base.length() - 80);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("dir");
        File to = new File(dir, base);
        try (ZipFile z = zip(archive)) {
            ZipEntry entry = z.getEntry(name);
            if (entry == null) throw new IOException("missing");
            try (InputStream in = z.getInputStream(entry); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[65536];
                long total = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    if ((total += n) > ENTRY_LIMIT) throw new IOException("large");
                    out.write(buf, 0, n);
                }
            }
        }
        return to;
    }

    // ---------------- XML ----------------

    private static final class Full extends SAXException { Full() { super("full"); } }

    private static void parse(ZipFile z, String name, DefaultHandler handler) throws Exception {
        ZipEntry entry = z.getEntry(name);
        if (entry == null) throw new IOException("missing " + name);
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XMLReader reader = factory.newSAXParser().getXMLReader();
        reader.setContentHandler(handler);
        reader.setEntityResolver((p, s) -> new InputSource(new StringReader("")));
        try (InputStream in = z.getInputStream(entry)) {
            reader.parse(new InputSource(in));
        } catch (Full enough) { }
    }

    private static String attr(Attributes a, String local) {
        for (int k = 0; k < a.getLength(); k++)
            if (a.getLocalName(k).equals(local)) return a.getValue(k);
        return null;
    }

    private static void check(CharSequence out) throws Full {
        if (out.length() >= OUT_LIMIT) throw new Full();
    }

    private static int number(String s, int otherwise) {
        try { return Integer.parseInt(s); } catch (Exception e) { return otherwise; }
    }

    // ---------------- Word ----------------

    private static void word(File f, StringBuilder out) throws Exception {
        try (ZipFile z = zip(f)) {
            parse(z, "word/document.xml", new DefaultHandler() {
                final StringBuilder p = new StringBuilder();
                boolean text, heading;
                @Override public void startElement(String u, String n, String q, Attributes a) {
                    if (n.equals("t")) text = true;
                    else if (n.equals("tab") && q.startsWith("w:") && a.getLength() == 0) p.append("\t");
                    else if (n.equals("br")) p.append("<br>");
                    else if (n.equals("pStyle")) heading = String.valueOf(attr(a, "val")).startsWith("Heading");
                    else if (n.equals("tbl")) out.append("<table>");
                    else if (n.equals("tr")) out.append("<tr>");
                    else if (n.equals("tc")) out.append("<td>");
                }
                @Override public void characters(char[] c, int s, int l) {
                    if (text) p.append(escape(new String(c, s, l)));
                }
                @Override public void endElement(String u, String n, String q) throws SAXException {
                    if (n.equals("t")) text = false;
                    else if (n.equals("p")) {
                        if (p.length() > 0) {
                            String tag = heading ? "h3" : "p";
                            out.append('<').append(tag).append(" dir=\"auto\">").append(p).append("</").append(tag).append('>');
                        }
                        p.setLength(0);
                        heading = false;
                        check(out);
                    } else if (n.equals("tbl")) out.append("</table>");
                    else if (n.equals("tr")) out.append("</tr>");
                    else if (n.equals("tc")) out.append("</td>");
                }
            });
        }
    }

    // ---------------- Excel ----------------

    /** أسماء العلاقات ومساراتها من ملف rels، نسبةً إلى المجلد base. */
    private static Map<String, String> rels(ZipFile z, String name, String base) throws Exception {
        Map<String, String> out = new HashMap<>();
        parse(z, name, new DefaultHandler() {
            @Override public void startElement(String u, String n, String q, Attributes a) {
                if (!n.equals("Relationship")) return;
                String target = String.valueOf(attr(a, "Target"));
                out.put(attr(a, "Id"), target.startsWith("/") ? target.substring(1) : base + target);
            }
        });
        return out;
    }

    /** أسماء العناصر ومعرفات علاقاتها بترتيبها داخل المصنف أو العرض. */
    private static List<String[]> ordered(ZipFile z, String name, String element) throws Exception {
        List<String[]> out = new ArrayList<>();
        parse(z, name, new DefaultHandler() {
            @Override public void startElement(String u, String n, String q, Attributes a) {
                if (!n.equals(element)) return;
                String id = null;
                for (int k = 0; k < a.getLength(); k++)
                    if (a.getLocalName(k).equals("id") && a.getURI(k).endsWith("relationships")) id = a.getValue(k);
                out.add(new String[]{attr(a, "name"), id});
            }
        });
        return out;
    }

    /** أرقام تنسيقات الخلايا التي تعني تاريخًا. */
    private static Set<Integer> dateStyles(ZipFile z) throws Exception {
        Set<Integer> dates = new HashSet<>();
        if (z.getEntry("xl/styles.xml") == null) return dates;
        Set<Integer> formats = new HashSet<>(Arrays.asList(14, 15, 16, 17, 22));
        parse(z, "xl/styles.xml", new DefaultHandler() {
            boolean cells;
            int index;
            @Override public void startElement(String u, String n, String q, Attributes a) {
                if (n.equals("numFmt")) {
                    String code = String.valueOf(attr(a, "formatCode")).replaceAll("\\[[^\\]]*\\]|\"[^\"]*\"", "")
                            .toLowerCase(Locale.ROOT);
                    if (code.contains("y") || code.contains("d")) formats.add(number(attr(a, "numFmtId"), -1));
                } else if (n.equals("cellXfs")) cells = true;
                else if (cells && n.equals("xf")) {
                    if (formats.contains(number(attr(a, "numFmtId"), 0))) dates.add(index);
                    index++;
                }
            }
            @Override public void endElement(String u, String n, String q) {
                if (n.equals("cellXfs")) cells = false;
            }
        });
        return dates;
    }

    private static int column(String ref) {
        int c = 0;
        for (int k = 0; k < ref.length() && ref.charAt(k) >= 'A' && ref.charAt(k) <= 'Z'; k++)
            c = c * 26 + ref.charAt(k) - 'A' + 1;
        return c - 1;
    }

    private static void sheets(File f, StringBuilder out) throws Exception {
        try (ZipFile z = zip(f)) {
            List<String> shared = new ArrayList<>();
            if (z.getEntry("xl/sharedStrings.xml") != null)
                parse(z, "xl/sharedStrings.xml", new DefaultHandler() {
                    final StringBuilder s = new StringBuilder();
                    boolean text, phonetic;
                    long total;
                    @Override public void startElement(String u, String n, String q, Attributes a) {
                        if (n.equals("t")) text = !phonetic;
                        else if (n.equals("rPh")) phonetic = true;
                    }
                    @Override public void characters(char[] c, int from, int l) { if (text) s.append(c, from, l); }
                    @Override public void endElement(String u, String n, String q) throws SAXException {
                        if (n.equals("t")) text = false;
                        else if (n.equals("rPh")) phonetic = false;
                        else if (n.equals("si")) {
                            if ((total += s.length()) > 4L * OUT_LIMIT) throw new Full();
                            shared.add(s.toString());
                            s.setLength(0);
                        }
                    }
                });
            Set<Integer> dates = dateStyles(z);
            Map<String, String> paths = rels(z, "xl/_rels/workbook.xml.rels", "xl/");
            for (String[] sheet : ordered(z, "xl/workbook.xml", "sheet")) {
                String path = paths.get(sheet[1]);
                if (path == null || z.getEntry(path) == null) continue;
                out.append("<h3 dir=\"auto\">").append(escape(String.valueOf(sheet[0]))).append("</h3><table dir=\"auto\">");
                parse(z, path, new DefaultHandler() {
                    final StringBuilder value = new StringBuilder();
                    String type;
                    boolean text;
                    int rows, at, style;
                    @Override public void startElement(String u, String n, String q, Attributes a) {
                        if (n.equals("row")) { out.append("<tr>"); at = 0; }
                        else if (n.equals("c")) {
                            String ref = attr(a, "r");
                            int col = ref == null ? at : column(ref);
                            for (; at < col && at < COL_LIMIT; at++) out.append("<td></td>");
                            type = attr(a, "t");
                            style = number(attr(a, "s"), 0);
                            value.setLength(0);
                        } else if (n.equals("v") || n.equals("t")) text = true;
                    }
                    @Override public void characters(char[] c, int s, int l) { if (text) value.append(c, s, l); }
                    @Override public void endElement(String u, String n, String q) throws SAXException {
                        if (n.equals("v") || n.equals("t")) text = false;
                        else if (n.equals("c")) {
                            if (at++ >= COL_LIMIT) return;
                            String v = value.toString();
                            if ("s".equals(type)) {
                                int k = number(v, -1);
                                v = k >= 0 && k < shared.size() ? shared.get(k) : "";
                            } else if ((type == null || type.equals("n")) && dates.contains(style) && !v.isEmpty()) {
                                try {
                                    v = LocalDate.of(1899, 12, 30).plusDays((long) Double.parseDouble(v)).toString();
                                } catch (Exception keep) { }
                            }
                            out.append("<td>").append(escape(v)).append("</td>");
                        } else if (n.equals("row")) {
                            out.append("</tr>");
                            check(out);
                            if (++rows >= ROW_LIMIT) throw new Full();
                        }
                    }
                });
                out.append("</table>");
                if (out.length() >= OUT_LIMIT) break;
            }
        }
    }

    // ---------------- PowerPoint ----------------

    private static void slides(File f, StringBuilder out) throws Exception {
        try (ZipFile z = zip(f)) {
            Map<String, String> paths = rels(z, "ppt/_rels/presentation.xml.rels", "ppt/");
            int n = 0;
            for (String[] slide : ordered(z, "ppt/presentation.xml", "sldId")) {
                String path = paths.get(slide[1]);
                if (path == null || z.getEntry(path) == null) continue;
                out.append("<div class=\"card\"><h3>شريحة ").append(++n).append("</h3>");
                parse(z, path, new DefaultHandler() {
                    final StringBuilder p = new StringBuilder();
                    boolean text;
                    @Override public void startElement(String u, String name, String q, Attributes a) {
                        if (name.equals("t")) text = true;
                    }
                    @Override public void characters(char[] c, int s, int l) {
                        if (text) p.append(escape(new String(c, s, l)));
                    }
                    @Override public void endElement(String u, String name, String q) {
                        if (name.equals("t")) text = false;
                        else if (name.equals("p") && p.length() > 0) {
                            out.append("<p dir=\"auto\">").append(p).append("</p>");
                            p.setLength(0);
                        }
                    }
                });
                out.append("</div>");
                if (out.length() >= OUT_LIMIT) break;
            }
        }
    }

    // ---------------- OpenDocument ----------------

    private static void open(File f, StringBuilder out) throws Exception {
        try (ZipFile z = zip(f)) {
            parse(z, "content.xml", new DefaultHandler() {
                int inText;
                @Override public void startElement(String u, String n, String q, Attributes a) {
                    if (q.equals("text:p") || q.equals("text:h")) {
                        out.append(q.equals("text:h") ? "<h3 dir=\"auto\">" : "<p dir=\"auto\">");
                        inText++;
                    } else if (q.equals("text:tab")) out.append('\t');
                    else if (q.equals("text:line-break")) out.append("<br>");
                    else if (q.equals("text:s")) out.append(' ');
                    else if (q.equals("table:table")) out.append("<table dir=\"auto\">");
                    else if (q.equals("table:table-row")) out.append("<tr>");
                    else if (q.equals("table:table-cell")) out.append("<td>");
                    else if (q.equals("draw:page")) out.append("<div class=\"card\">");
                }
                @Override public void characters(char[] c, int s, int l) {
                    if (inText > 0) out.append(escape(new String(c, s, l)));
                }
                @Override public void endElement(String u, String n, String q) throws SAXException {
                    if (q.equals("text:p") || q.equals("text:h")) {
                        out.append(q.equals("text:h") ? "</h3>" : "</p>");
                        inText--;
                        check(out);
                    } else if (q.equals("table:table")) out.append("</table>");
                    else if (q.equals("table:table-row")) out.append("</tr>");
                    else if (q.equals("table:table-cell")) out.append("</td>");
                    else if (q.equals("draw:page")) out.append("</div>");
                }
            });
        }
    }

    // ---------------- نصوص ----------------

    /** نص الملف، بترميز UTF-8 أو ويندوز العربي للملفات القديمة. */
    static String text(File f) throws IOException {
        byte[] bytes = new byte[(int) Math.min(f.length(), OUT_LIMIT)];
        try (DataInputStream in = new DataInputStream(Files.newInputStream(f.toPath()))) {
            in.readFully(bytes);
        }
        String s = new String(bytes, StandardCharsets.UTF_8);
        int bad = 0;
        for (int k = 0; k < s.length(); k++) if (s.charAt(k) == '\uFFFD') bad++;
        if (bad > 3) s = new String(bytes, Charset.forName("windows-1256"));
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    private static void paragraphs(StringBuilder out, String s) {
        for (String line : s.split("\n"))
            if (!line.trim().isEmpty()) out.append("<p dir=\"auto\">").append(escape(line)).append("</p>");
    }

    private static final Set<String> SKIP = new HashSet<>(Arrays.asList(
            "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer",
            "listtable", "listoverridetable", "themedata", "datastore", "latentstyles", "generator"));
    private static final Pattern RTF = Pattern.compile(
            "\\\\'([0-9a-fA-F]{2})|\\\\([a-zA-Z]+)(-?\\d{1,9})? ?|\\\\(.)|([{}])|[\\r\\n]+|([^\\\\{}\\r\\n]+)", Pattern.DOTALL);

    static String rtf(String source) {
        Matcher m = RTF.matcher(source);
        StringBuilder out = new StringBuilder();
        Deque<Boolean> groups = new ArrayDeque<>();
        boolean skip = false;
        int fallback = 0;   // أحرف بديلة تأتي بعد رمز يونيكود
        Charset page = Charset.forName(source.contains("\\ansicpg1256") ? "windows-1256" : "windows-1252");
        while (m.find()) {
            String word = m.group(2);
            if (m.group(5) != null) {
                if (m.group(5).equals("{")) groups.push(skip);
                else if (!groups.isEmpty()) skip = groups.pop();
            } else if (word != null) {
                if (SKIP.contains(word)) skip = true;
                else if (skip) continue;
                else if (word.equals("par") || word.equals("line") || word.equals("row")) out.append('\n');
                else if (word.equals("tab") || word.equals("cell")) out.append('\t');
                else if (word.equals("u") && m.group(3) != null) {
                    out.append((char) Integer.parseInt(m.group(3)));
                    fallback = 1;
                }
            } else if (m.group(4) != null) {
                String c = m.group(4);
                if (c.equals("*")) skip = true;
                else if (!skip && "\\{}".contains(c)) out.append(c);
            } else if (skip) {
                continue;
            } else if (m.group(1) != null) {
                if (fallback > 0) fallback--;
                else out.append(new String(new byte[]{(byte) Integer.parseInt(m.group(1), 16)}, page));
            } else if (m.group(6) != null) {
                String run = m.group(6);
                if (fallback > 0) { run = run.substring(1); fallback = 0; }
                out.append(run);
            }
        }
        return out.toString();
    }

    private static void table(StringBuilder out, String s, boolean tabs) {
        int end = s.indexOf('\n');
        String first = end < 0 ? s : s.substring(0, end);
        char split = tabs ? '\t' : first.indexOf(';') >= 0 && first.indexOf(',') < 0 ? ';' : ',';
        StringBuilder cell = new StringBuilder(), row = new StringBuilder();
        boolean quoted = false;
        int rows = 0;
        out.append("<table dir=\"auto\">");
        for (int k = 0; k <= s.length() && rows < ROW_LIMIT && out.length() < OUT_LIMIT; k++) {
            char c = k < s.length() ? s.charAt(k) : '\n';
            if (quoted && k < s.length()) {
                if (c != '"') cell.append(c);
                else if (k + 1 < s.length() && s.charAt(k + 1) == '"') { cell.append('"'); k++; }
                else quoted = false;
            } else if (c == '"' && cell.length() == 0) quoted = true;
            else if (c == split || c == '\n') {
                row.append("<td>").append(escape(cell.toString())).append("</td>");
                cell.setLength(0);
                if (c == '\n') {
                    if (!row.toString().equals("<td></td>")) { out.append("<tr>").append(row).append("</tr>"); rows++; }
                    row.setLength(0);
                }
            } else if (c != '\r') cell.append(c);
        }
        out.append("</table>");
    }

    // ---------------- جهات الاتصال والمواعيد ----------------

    /** أسطر vCard/iCalendar بعد وصل المطوي منها وفك quoted-printable. */
    private static List<String[]> fields(String s) {
        List<String> lines = new ArrayList<>();
        for (String raw : s.split("\r?\n")) {
            int last = lines.size() - 1;
            String before = last < 0 ? "" : lines.get(last);
            if (last >= 0 && before.endsWith("=") && before.toUpperCase(Locale.ROOT).contains("QUOTED-PRINTABLE"))
                lines.set(last, before.substring(0, before.length() - 1) + raw);
            else if (last >= 0 && (raw.startsWith(" ") || raw.startsWith("\t")))
                lines.set(last, before + raw.substring(1));
            else lines.add(raw);
        }
        List<String[]> out = new ArrayList<>();
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String head = line.substring(0, colon).toUpperCase(Locale.ROOT), value = line.substring(colon + 1);
            if (head.contains("QUOTED-PRINTABLE")) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                for (int k = 0; k < value.length(); k++) {
                    char c = value.charAt(k);
                    int hi = k + 2 < value.length() ? Character.digit(value.charAt(k + 1), 16) : -1;
                    int lo = k + 2 < value.length() ? Character.digit(value.charAt(k + 2), 16) : -1;
                    if (c == '=' && hi >= 0 && lo >= 0) { bytes.write(hi * 16 + lo); k += 2; }
                    else {
                        byte[] b = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                        bytes.write(b, 0, b.length);
                    }
                }
                value = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
            int semi = head.indexOf(';');
            String name = semi < 0 ? head : head.substring(0, semi);
            name = name.substring(name.indexOf('.') + 1);   // item1.TEL
            out.add(new String[]{name, value});
        }
        return out;
    }

    private static void contacts(StringBuilder out, String s) {
        String name = "", spare = "";
        StringBuilder body = new StringBuilder();
        for (String[] f : fields(s)) {
            if (f[0].equals("FN")) name = f[1];
            else if (f[0].equals("N")) spare = f[1].replace(';', ' ').trim();
            else if (f[0].equals("TEL") || f[0].equals("EMAIL") || f[0].equals("ORG"))
                body.append("<p dir=\"ltr\">").append(escape(f[1].replace(';', ' ').trim())).append("</p>");
            else if (f[0].equals("END") && f[1].equalsIgnoreCase("VCARD")) {
                out.append("<div class=\"card\"><p dir=\"auto\"><b>").append(escape(name.isEmpty() ? spare : name))
                        .append("</b></p>").append(body).append("</div>");
                name = spare = "";
                body.setLength(0);
                if (out.length() >= OUT_LIMIT) break;
            }
        }
    }

    private static void events(StringBuilder out, String s) {
        StringBuilder body = new StringBuilder();
        boolean inside = false;
        for (String[] f : fields(s)) {
            if (f[0].equals("BEGIN") && f[1].equalsIgnoreCase("VEVENT")) { inside = true; body.setLength(0); }
            else if (f[0].equals("END") && f[1].equalsIgnoreCase("VEVENT")) {
                out.append("<div class=\"card\">").append(body).append("</div>");
                inside = false;
                if (out.length() >= OUT_LIMIT) break;
            } else if (inside && (f[0].equals("SUMMARY") || f[0].equals("LOCATION") || f[0].equals("DESCRIPTION")))
                body.append("<p dir=\"auto\">").append(escape(f[1].replace("\\n", "\n").replace("\\,", ","))).append("</p>");
            else if (inside && f[0].equals("DTSTART") && f[1].length() >= 8)
                body.append("<p><b>").append(escape(f[1].substring(0, 4) + "-" + f[1].substring(4, 6) + "-"
                        + f[1].substring(6, 8))).append("</b></p>");
        }
    }

    // ---------------- كتب EPUB ----------------

    static final class Book {
        String title = "", author = "";
        final List<String> chapters = new ArrayList<>();   // مسارات داخل الملف بترتيب القراءة
    }

    static Book book(File f) throws Exception {
        try (ZipFile z = zip(f)) {
            String[] opf = {null};
            parse(z, "META-INF/container.xml", new DefaultHandler() {
                @Override public void startElement(String u, String n, String q, Attributes a) {
                    if (n.equals("rootfile") && opf[0] == null) opf[0] = attr(a, "full-path");
                }
            });
            String base = opf[0].substring(0, opf[0].lastIndexOf('/') + 1);
            Book book = new Book();
            Map<String, String> items = new HashMap<>();
            parse(z, opf[0], new DefaultHandler() {
                final StringBuilder s = new StringBuilder();
                @Override public void startElement(String u, String n, String q, Attributes a) {
                    s.setLength(0);
                    if (n.equals("item")) items.put(attr(a, "id"), attr(a, "href"));
                    else if (n.equals("itemref")) {
                        String href = items.get(attr(a, "idref"));
                        if (href == null) return;
                        try {
                            href = URLDecoder.decode(href.replace("+", "%2B"), "UTF-8");
                        } catch (Exception keep) { }
                        String path = resolve(base + href);
                        if (z.getEntry(path) != null) book.chapters.add(path);
                    }
                }
                @Override public void characters(char[] c, int from, int l) { s.append(c, from, l); }
                @Override public void endElement(String u, String n, String q) {
                    if (n.equals("title") && book.title.isEmpty()) book.title = s.toString().trim();
                    else if (n.equals("creator") && book.author.isEmpty()) book.author = s.toString().trim();
                }
            });
            if (book.chapters.isEmpty()) throw new IOException("empty book");
            return book;
        }
    }

    private static String resolve(String path) {
        Deque<String> parts = new ArrayDeque<>();
        for (String p : path.split("/"))
            if (p.equals("..")) parts.pollLast();
            else if (!p.equals(".") && !p.isEmpty()) parts.addLast(p);
        return String.join("/", parts);
    }
}
