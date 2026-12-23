package com.safi.files;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** يسمح لتطبيق آخر بقراءة الملف الذي اخترت فتحه فقط. */
public class OpenProvider extends ContentProvider {
    static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority("com.safi.files.open")
                .appendPath(f.getAbsolutePath()).build();
    }

    static String mime(String name) {
        String e = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e);
        return m != null ? m : "*/*";
    }

    private File file(Uri uri) throws FileNotFoundException {
        try {
            File f = new File(uri.getLastPathSegment()).getCanonicalFile();
            List<File> roots = new ArrayList<>(Cards.find(getContext()));
            roots.add(Environment.getExternalStorageDirectory());
            for (File r : roots)
                if (f.getPath().startsWith(r.getCanonicalPath() + File.separator) && f.isFile()) return f;
        } catch (IOException ignored) { }
        throw new FileNotFoundException();
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return mime(uri.getLastPathSegment()); }

    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        try {
            File f = file(uri);
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{f.getName(), f.length()});
            return c;
        } catch (FileNotFoundException e) { return null; }
    }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
