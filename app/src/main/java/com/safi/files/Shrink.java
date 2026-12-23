package com.safi.files;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;

/** نسخة مخففة من صورة بجوار الأصل. الأصل لا يُلمس. */
final class Shrink {
    static final String MARK = " (مخففة)";
    private static final int SIDE = 2048, QUALITY = 80;

    /** يعيد النسخة الجديدة، أو null إن تعذر أو لم تكن أصغر من الأصل. */
    static File copy(File from) {
        String name = from.getName();
        int dot = name.lastIndexOf('.');
        if (name.toLowerCase(Locale.ROOT).endsWith(".gif")) return null;   // حتى لا تضيع الحركة
        File to = null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(from.getPath(), o);
            int longest = Math.max(o.outWidth, o.outHeight);
            if (longest <= 0) return null;
            o.inSampleSize = 1;
            while (longest / (o.inSampleSize * 2) >= SIDE) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            Bitmap source = BitmapFactory.decodeFile(from.getPath(), o);
            if (source == null) return null;

            ExifInterface old = new ExifInterface(from.getPath());
            int turn = old.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix m = new Matrix();
            float scale = Math.min(1f, SIDE / (float) Math.max(source.getWidth(), source.getHeight()));
            m.postScale(scale, scale);
            if (turn == ExifInterface.ORIENTATION_ROTATE_90) m.postRotate(90);
            else if (turn == ExifInterface.ORIENTATION_ROTATE_180) m.postRotate(180);
            else if (turn == ExifInterface.ORIENTATION_ROTATE_270) m.postRotate(270);
            Bitmap small = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), m, true);
            Bitmap flat = Bitmap.createBitmap(small.getWidth(), small.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(flat);
            canvas.drawColor(Color.WHITE);   // خلفية للصور الشفافة
            canvas.drawBitmap(small, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));

            to = Core.free(new File(from.getParentFile(),
                    (dot > 0 ? name.substring(0, dot) : name) + MARK + ".jpg"));
            try (FileOutputStream out = new FileOutputStream(to)) {
                if (!flat.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) throw new java.io.IOException();
            }
            String date = old.getAttribute(ExifInterface.TAG_DATETIME);
            if (date != null) {   // ليبقى تاريخ التصوير في المعرض
                ExifInterface fresh = new ExifInterface(to.getPath());
                fresh.setAttribute(ExifInterface.TAG_DATETIME, date);
                fresh.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, date);
                fresh.saveAttributes();
            }
            if (to.length() >= from.length()) { to.delete(); return null; }
            to.setLastModified(from.lastModified() - 1000);   // تظهر بجوار الأصل
            return to;
        } catch (Exception | OutOfMemoryError failed) {
            if (to != null) to.delete();
            return null;
        }
    }
}
