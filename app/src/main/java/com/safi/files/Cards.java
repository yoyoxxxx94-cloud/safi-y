package com.safi.files;

import android.content.Context;
import android.os.Environment;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** بطاقات الذاكرة المركبة. */
final class Cards {
    static List<File> find(Context c) {
        List<File> out = new ArrayList<>();
        for (File dir : c.getExternalFilesDirs(null)) {
            if (dir == null) continue;
            int at = dir.getPath().indexOf("/Android/");
            if (at > 0 && Environment.isExternalStorageRemovable(dir)) out.add(new File(dir.getPath().substring(0, at)));
        }
        return out;
    }
}
