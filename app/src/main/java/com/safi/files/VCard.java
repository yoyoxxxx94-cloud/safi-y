package com.safi.files;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** قراءة بطاقات vCard 2.1 و3.0 إلى حقولها. */
final class VCard {
    static final class Field {
        String name = "", params = "", value = "";
        /** أجزاء القيمة المفصولة بفاصلة منقوطة. */
        List<String> parts() {
            List<String> out = new ArrayList<>();
            StringBuilder part = new StringBuilder();
            for (int k = 0; k < value.length(); k++) {
                char c = value.charAt(k);
                if (c == '\\' && k + 1 < value.length()) {
                    char next = value.charAt(++k);
                    if (next == 'n' || next == 'N') part.append('\n');
                    else if (next == ';' || next == ',' || next == ':' || next == '\\') part.append(next);
                    else part.append('\\').append(next);
                } else if (c == ';') { out.add(part.toString()); part.setLength(0); }
                else part.append(c);
            }
            out.add(part.toString());
            return out;
        }
        String text() { return String.join(";", parts()).trim(); }
        String part(int k) { List<String> p = parts(); return k < p.size() ? p.get(k).trim() : ""; }
        byte[] binary() {
            try { return Base64.getMimeDecoder().decode(value.trim()); }
            catch (IllegalArgumentException bad) { return null; }
        }
    }

    static List<List<Field>> parse(String text) {
        List<String> lines = new ArrayList<>();
        StringBuilder last = null;
        boolean soft = false;   // سطر quoted-printable ينتهي بـ =
        for (String raw : text.split("\r?\n")) {
            if (soft) {
                last.setLength(last.length() - 1);
                last.append(raw);
            } else if (last != null && (raw.startsWith(" ") || raw.startsWith("\t"))) {
                last.append(raw, 1, raw.length());
            } else {
                if (last != null) lines.add(last.toString());
                last = new StringBuilder(raw);
            }
            soft = last.length() > 0 && last.charAt(last.length() - 1) == '='
                    && last.substring(0, Math.max(0, last.indexOf(":"))).toUpperCase(Locale.ROOT).contains("QUOTED-PRINTABLE");
        }
        if (last != null) lines.add(last.toString());

        List<List<Field>> cards = new ArrayList<>();
        List<Field> card = null;
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String head = line.substring(0, colon), value = line.substring(colon + 1);
            int semi = head.indexOf(';');
            Field f = new Field();
            f.name = (semi < 0 ? head : head.substring(0, semi)).toUpperCase(Locale.ROOT).trim();
            f.name = f.name.substring(f.name.indexOf('.') + 1);   // item1.TEL
            f.params = semi < 0 ? "" : head.substring(semi + 1).toUpperCase(Locale.ROOT);
            f.value = f.params.contains("QUOTED-PRINTABLE") ? decode(value, f.params) : value;
            if (f.name.equals("BEGIN") && value.trim().equalsIgnoreCase("VCARD")) card = new ArrayList<>();
            else if (f.name.equals("END") && value.trim().equalsIgnoreCase("VCARD")) {
                if (card != null && !card.isEmpty()) cards.add(card);
                card = null;
            } else if (card != null) card.add(f);
        }
        return cards;
    }

    private static String decode(String value, String params) {
        Charset set = StandardCharsets.UTF_8;
        int at = params.indexOf("CHARSET=");
        if (at >= 0) {
            String name = params.substring(at + 8).split(";")[0];
            try { set = Charset.forName(name); } catch (Exception unknown) { }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int k = 0; k < value.length(); k++) {
            char c = value.charAt(k);
            int hi = k + 2 < value.length() ? Character.digit(value.charAt(k + 1), 16) : -1;
            int lo = k + 2 < value.length() ? Character.digit(value.charAt(k + 2), 16) : -1;
            if (c == '=' && hi >= 0 && lo >= 0) { bytes.write(hi * 16 + lo); k += 2; }
            else {
                byte[] b = String.valueOf(c).getBytes(set);
                bytes.write(b, 0, b.length);
            }
        }
        return new String(bytes.toByteArray(), set);
    }
}
