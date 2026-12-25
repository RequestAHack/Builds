package com.requestahack.questpad;

import android.content.Context;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The quest files kept in the app's own folder. */
final class Quests {
    private Quests() {}

    static File dir(Context c) {
        File d = new File(c.getExternalFilesDir(null), "quests");
        d.mkdirs();
        return d;
    }

    static List<File> all(Context c) {
        List<File> out = new ArrayList<>();
        File[] files = dir(c).listFiles((d, n) -> n.toLowerCase().endsWith(".qst"));
        if (files != null) out.addAll(List.of(files));
        out.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return out;
    }

    /** A name that is safe as a file and in a web address. */
    static String clean(String name) {
        String n = name.replaceAll("[^A-Za-z0-9._-]+", "_");
        if (!n.toLowerCase().endsWith(".qst")) n += ".qst";
        return n;
    }

    static String title(File f) {
        return f.getName().replaceAll("(?i)\\.qst$", "").replace('_', ' ').trim();
    }
}
