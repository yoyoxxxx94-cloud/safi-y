package com.safi.files;

import android.content.Context;
import java.util.*;

/** الأماكن الأربعة في شريط الأسفل كما اختارها المستخدم. «المزيد» ثابت. */
final class NavPrefs {
    /** الرمز، ثم الاسم القصير تحت الأيقونة. */
    static final String[][] ALL = {
            {"VID", "الفيديو"}, {"IMG", "الصور"}, {"AUDIO", "الصوتيات"}, {"NUM", "الأرقام"}, {"SAVED", "المحفوظة"},
            {"SHOT", "اللقطات"}, {"PDF", "PDF"}, {"OFFICE", "أوفيس"}, {"HTML", "HTML"}, {"ZIP", "ZIP"},
            {"BACKUP", "النسخ"}, {"APK", "APK"}, {"LEFT", "المخلفات"}, {"EMPTY", "الفارغة"}, {"MHT", "MHT"},
            {"TXT", "نصوص"}, {"JSON", "JSON"}, {"CODE", "برمجة"}, {"SVG", "SVG"}, {"D3", "مجسمات"},
            {"SKILL", "SKILL"}, {"OFD", "OFD"}, {"EBOOK", "الكتب"}, {"CARD", "الجهات"},
            {"DESIGN", "تصميم"}, {"FONT", "خطوط"}, {"OTHER", "أخرى"}};
    private static final String FIRST = "VID,IMG,AUDIO,NUM";

    static String label(String key) {
        for (String[] a : ALL) if (a[0].equals(key)) return a[1];
        return "المزيد";
    }

    static List<String> slots(Context c) {
        String saved = c.getSharedPreferences("view", Context.MODE_PRIVATE).getString("nav", FIRST);
        List<String> out = new ArrayList<>();
        for (String key : saved.split(","))
            if (!out.contains(key) && !label(key).equals("المزيد")) out.add(key);
        return out.size() == 4 ? out : new ArrayList<>(Arrays.asList(FIRST.split(",")));
    }

    /** يضع القسم في المكان. وإن كان في مكان آخر تبادلا. */
    static void put(Context c, int slot, String key) {
        List<String> now = slots(c);
        int other = now.indexOf(key);
        if (other >= 0) now.set(other, now.get(slot));
        now.set(slot, key);
        save(c, String.join(",", now));
    }

    static void reset(Context c) { save(c, FIRST); }

    private static void save(Context c, String value) {
        c.getSharedPreferences("view", Context.MODE_PRIVATE).edit().putString("nav", value).apply();
    }
}
