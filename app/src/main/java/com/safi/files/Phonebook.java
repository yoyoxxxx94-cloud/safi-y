package com.safi.files;

import android.Manifest;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.*;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.PhoneLookup;
import android.provider.ContactsContract.RawContacts;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** يكتب بطاقات vcf في جهات اتصال الجوال مباشرة، دون تطبيق آخر. */
final class Phonebook {
    static final String[] PERMISSIONS = {Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS};
    private static final int LIMIT = 30 << 20;

    static final class Result {
        int added, same, failed;
    }

    static boolean permitted(Context c) {
        for (String p : PERMISSIONS)
            if (c.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    static List<List<VCard.Field>> read(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            all.write(buf, 0, n);
            if (all.size() > LIMIT) throw new IOException("too big");
        }
        return VCard.parse(new String(all.toByteArray(), StandardCharsets.UTF_8));
    }

    /** skipSame: لا يكرر جهة موجودة بالاسم والأرقام نفسها (للاستيراد). */
    static Result add(ContentResolver resolver, List<List<VCard.Field>> cards, boolean skipSame) {
        Result r = new Result();
        for (List<VCard.Field> card : cards) {
            if (skipSame && exists(resolver, card)) r.same++;
            else if (insert(resolver, card, true)) r.added++;
            else {
                insert(resolver, card, false);   // بلا صورة، ويبقى الأصل في الأرشيف
                r.failed++;
            }
        }
        return r;
    }

    static String name(List<VCard.Field> card) {
        String spare = "";
        for (VCard.Field f : card) {
            if (f.name.equals("FN") && !f.text().isEmpty()) return f.text();
            if (f.name.equals("N")) spare = (f.part(1) + " " + f.part(2) + " " + f.part(0)).replaceAll(" +", " ").trim();
        }
        return spare;
    }

    private static boolean exists(ContentResolver resolver, List<VCard.Field> card) {
        String name = name(card);
        int numbers = 0;
        for (VCard.Field f : card) {
            if (!f.name.equals("TEL") || f.text().isEmpty()) continue;
            numbers++;
            Uri uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(f.text()));
            boolean found = false;
            try (Cursor c = resolver.query(uri, new String[]{PhoneLookup.DISPLAY_NAME}, null, null, null)) {
                while (c != null && c.moveToNext()) found |= name.equals(c.getString(0));
            } catch (Exception unknown) { }
            if (!found) return false;
        }
        return numbers > 0;
    }

    /** يغير الاسم (إن لم يكن فارغًا) والأرقام بكل أشكال كتابتها. */
    static boolean change(ContentResolver resolver, long contact, String name, Map<String, String> numbers) {
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        String[] columns = {Data._ID, Data.MIMETYPE, Phone.NUMBER, Data.IS_READ_ONLY};
        boolean first = true;
        try (Cursor c = resolver.query(Data.CONTENT_URI, columns, Data.CONTACT_ID + "=?",
                new String[]{String.valueOf(contact)}, null)) {
            while (c != null && c.moveToNext()) {
                if (c.getInt(3) != 0) continue;
                Uri row = android.content.ContentUris.withAppendedId(Data.CONTENT_URI, c.getLong(0));
                String type = c.getString(1);
                if (!name.isEmpty() && StructuredName.CONTENT_ITEM_TYPE.equals(type)) {
                    ContentProviderOperation.Builder b = ContentProviderOperation.newUpdate(row)
                            .withValue(StructuredName.DISPLAY_NAME, name)
                            .withValue(StructuredName.GIVEN_NAME, name)
                            .withValue(StructuredName.FAMILY_NAME, null)
                            .withValue(StructuredName.MIDDLE_NAME, null)
                            .withValue(StructuredName.PREFIX, null)
                            .withValue(StructuredName.SUFFIX, null);
                    if (first) b.withValue(Data.IS_SUPER_PRIMARY, 1);
                    first = false;
                    ops.add(b.build());
                } else if (Phone.CONTENT_ITEM_TYPE.equals(type) && c.getString(2) != null) {
                    String key = Core.phoneKey(c.getString(2));
                    for (Map.Entry<String, String> n : numbers.entrySet()) {
                        boolean this_ = key.isEmpty() ? n.getKey().equals(c.getString(2).trim())
                                : key.equals(Core.phoneKey(n.getKey()));
                        if (this_) ops.add(ContentProviderOperation.newUpdate(row)
                                .withValue(Phone.NUMBER, n.getValue()).build());
                    }
                }
            }
            if (ops.isEmpty()) return false;
            resolver.applyBatch(ContactsContract.AUTHORITY, ops);
            return true;
        } catch (Exception failed) { return false; }
    }

    private static ContentProviderOperation.Builder row(String type) {
        return ContentProviderOperation.newInsert(Data.CONTENT_URI)
                .withValueBackReference(Data.RAW_CONTACT_ID, 0)
                .withValue(Data.MIMETYPE, type);
    }

    private static boolean insert(ContentResolver resolver, List<VCard.Field> card, boolean photo) {
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        ops.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, null)
                .withValue(RawContacts.ACCOUNT_NAME, null).build());

        String display = name(card);
        VCard.Field n = null;
        String org = "", title = "";
        for (VCard.Field f : card) {
            if (f.name.equals("N")) n = f;
            if (f.name.equals("ORG")) org = f.text().replaceAll(";+$", "").replace(";", " - ");
            if (f.name.equals("TITLE")) title = f.text();
        }
        if (!display.isEmpty()) {
            ContentProviderOperation.Builder b = row(StructuredName.CONTENT_ITEM_TYPE);
            boolean parts = n != null && !(n.part(0) + n.part(1) + n.part(2)).isEmpty();
            if (parts)
                b.withValue(StructuredName.FAMILY_NAME, n.part(0))
                        .withValue(StructuredName.GIVEN_NAME, n.part(1))
                        .withValue(StructuredName.MIDDLE_NAME, n.part(2))
                        .withValue(StructuredName.PREFIX, n.part(3))
                        .withValue(StructuredName.SUFFIX, n.part(4));
            else b.withValue(StructuredName.DISPLAY_NAME, display);
            ops.add(b.build());
        }
        if (!org.isEmpty() || !title.isEmpty())
            ops.add(row(Organization.CONTENT_ITEM_TYPE).withValue(Organization.COMPANY, org)
                    .withValue(Organization.TITLE, title).build());

        for (VCard.Field f : card) {
            String p = f.params;
            boolean home = p.contains("HOME"), work = p.contains("WORK");
            if (f.name.equals("PHOTO")) {
                byte[] picture = photo && (p.contains("BASE64") || p.contains("ENCODING=B")) ? f.binary() : null;
                if (picture != null) ops.add(row(Photo.CONTENT_ITEM_TYPE).withValue(Photo.PHOTO, picture).build());
                continue;
            }
            String value = f.text();
            if (value.replace(";", "").trim().isEmpty()) continue;
            switch (f.name) {
                case "TEL": {
                    int type = p.contains("CELL") ? Phone.TYPE_MOBILE
                            : p.contains("FAX") ? (home ? Phone.TYPE_FAX_HOME : Phone.TYPE_FAX_WORK)
                            : home ? Phone.TYPE_HOME : work ? Phone.TYPE_WORK : Phone.TYPE_OTHER;
                    ops.add(row(Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, value)
                            .withValue(Phone.TYPE, type).build());
                    break;
                }
                case "EMAIL":
                    ops.add(row(Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, value)
                            .withValue(Email.TYPE, home ? Email.TYPE_HOME : work ? Email.TYPE_WORK : Email.TYPE_OTHER)
                            .build());
                    break;
                case "ADR":
                    ops.add(row(StructuredPostal.CONTENT_ITEM_TYPE)
                            .withValue(StructuredPostal.POBOX, f.part(0))
                            .withValue(StructuredPostal.STREET, f.part(2))
                            .withValue(StructuredPostal.CITY, f.part(3))
                            .withValue(StructuredPostal.REGION, f.part(4))
                            .withValue(StructuredPostal.POSTCODE, f.part(5))
                            .withValue(StructuredPostal.COUNTRY, f.part(6))
                            .withValue(StructuredPostal.TYPE, home ? StructuredPostal.TYPE_HOME
                                    : work ? StructuredPostal.TYPE_WORK : StructuredPostal.TYPE_OTHER).build());
                    break;
                case "NOTE":
                    ops.add(row(Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, value).build());
                    break;
                case "URL":
                    ops.add(row(Website.CONTENT_ITEM_TYPE).withValue(Website.URL, value).build());
                    break;
                case "NICKNAME":
                    ops.add(row(Nickname.CONTENT_ITEM_TYPE).withValue(Nickname.NAME, value).build());
                    break;
                case "BDAY":
                    ops.add(row(Event.CONTENT_ITEM_TYPE).withValue(Event.START_DATE, value)
                            .withValue(Event.TYPE, Event.TYPE_BIRTHDAY).build());
                    break;
            }
        }
        if (ops.size() == 1) return false;
        try {
            resolver.applyBatch(ContactsContract.AUTHORITY, ops);
            return true;
        } catch (Exception failed) { return false; }
    }
}
