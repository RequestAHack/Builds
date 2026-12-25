package com.requestahack.xisoextract;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStat;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {
    private static final int OPEN = 1, SAVE_XBES = 2, SAVE_FOLDER = 3, SAVE_FILE = 4,
        REPLACE = 5, MOD = 6, SAVE_ISO = 7, SAVE_ZIP = 8, PICK_PACK = 9, SAVE_PACK = 10;
    private static final String LIST = "file list.txt";
    private static final int GREEN = 0xFF8FD14F, TEXT = 0xFFE8EDE4, DIM = 0xFFA3AD9C, CARD = 0xFF1C221A;

    /* Kept outside the screen, so a rebuilt one finds them again. */
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static MainActivity shown;
    private static Xiso iso;
    private static List<ParcelFileDescriptor> open = new ArrayList<>();
    private static String file = "";
    private static final ArrayList<Xiso.Entry> path = new ArrayList<>();
    private static Xiso.Entry chosen;
    private static String chosenPath;
    /** What the modded ISO has instead: by path on the disc, in lower case. */
    private static final TreeMap<String, Change> changes = new TreeMap<>();
    /** The ISO's files: never written over. */
    private static List<Uri> sources = new ArrayList<>();
    /** A folder's files, waiting for the ISO's name. */
    private static Pack pack;
    private static String packName;
    private static volatile boolean busy, stop;
    private static volatile String doing = "", status = "";
    private static volatile long done, all;

    private static final class Change {
        final String path;
        final long size;
        final Pack.Source source;
        Change(String path, long size, Pack.Source source) { this.path = path; this.size = size; this.source = source; }
    }

    private static final class Stopped extends IOException { }
    private interface Work { String run() throws Exception; }

    private TextView title, sub, where, note;
    private Button pick, folder, build, xbes, extract, zip, mod, undo, cancel;
    private ProgressBar bar;
    private ListView list;
    private final Rows rows = new Rows();

    static boolean working() { return busy; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(0, dp(12), 0, 0);
        title = text(v, 22, TEXT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        sub = text(v, 14, DIM);
        pick = button(v, "Choose ISO", x -> pickIso());
        folder = button(v, "Pack a folder into an ISO", x -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_PACK));
        build = button(v, "", x -> create(SAVE_ISO, "application/octet-stream", name() + " (modded).iso"));
        undo = button(v, "Undo all changes", x -> { changes.clear(); show(); });
        xbes = button(v, "Save .xbe files (.zip)", x -> saveXbes());
        extract = button(v, "", x -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), SAVE_FOLDER));
        zip = button(v, "", x -> create(SAVE_ZIP, "application/zip", name() + " " + here().name + ".zip"));
        mod = button(v, "Add a mod (.zip)", x -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), MOD));
        note = text(v, 14, TEXT);
        note.setPadding(0, dp(10), 0, 0);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        v.addView(bar, new LinearLayout.LayoutParams(-1, dp(24)));
        cancel = button(v, "Stop", x -> { stop = true; show(); });
        where = text(v, 13, DIM);
        where.setPadding(0, dp(12), 0, dp(4));
        list = new ListView(this);
        list.setPadding(dp(16), 0, dp(16), dp(12));
        list.setClipToPadding(false);
        list.addHeaderView(v, null, false);     /* all of it scrolls: a phone on its side is short */
        list.setHeaderDividersEnabled(false);
        list.setAdapter(rows);
        list.setDivider(null);
        list.setOnItemClickListener((p, x, i, id) -> { if (id >= 0) tap(rows.getItem((int) id)); });
        setContentView(list);
        shown = this;
        show();
    }

    @Override protected void onResume() { super.onResume(); shown = this; show(); }

    @Override protected void onDestroy() {
        if (shown == this) shown = null;
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (path.size() > 1) {
            path.remove(path.size() - 1);
            show();
            list.setSelection(0);
        } else super.onBackPressed();
    }

    /* ---- what's on screen ---- */

    private int dp(float n) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, n, getResources().getDisplayMetrics())); }

    private TextView text(LinearLayout to, int size, int color) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(color);
        to.addView(t);
        return t;
    }

    private Button button(LinearLayout to, String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(50));
        p.topMargin = dp(10);
        to.addView(b, p);
        return b;
    }

    private void style(Button b, boolean main) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(main ? GREEN : CARD);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), g, null));
        b.setTextColor(main ? 0xFF10180B : TEXT);
    }

    private String size(long n) { return Formatter.formatShortFileSize(this, n); }

    private static String name() {
        String t = iso != null && iso.title != null ? iso.title : file.replaceAll("(?i)\\.(xiso|iso)$", "");
        return Xiso.safe(t.isEmpty() ? "Xbox game" : t);
    }

    private void show() {
        boolean have = iso != null;
        title.setText(have ? (iso.title != null ? iso.title : file) : "Xbox ISO Extractor");
        sub.setText(have ? file + "  •  " + Xiso.files(iso.root) + " files, " + size(Xiso.total(iso.root))
            : "Original Xbox games. If a game is split into parts, select all of them.");
        pick.setText(have ? "Choose another ISO" : "Choose ISO");
        boolean modded = have && !changes.isEmpty();
        style(pick, !have);
        style(folder, false);
        style(build, true);
        style(xbes, have && !modded);
        for (Button b : new Button[] {extract, zip, mod, undo, cancel}) style(b, false);
        build.setText("Save modded ISO (" + changes.size() + (changes.size() == 1 ? " file changed)" : " files changed)"));
        boolean inside = path.size() > 1;
        extract.setText(inside ? "Extract \"" + path.get(path.size() - 1).name + "\"" : "Extract everything");
        pick.setVisibility(busy ? View.GONE : View.VISIBLE);
        xbes.setVisibility(have && !busy ? View.VISIBLE : View.GONE);
        extract.setVisibility(have && !busy ? View.VISIBLE : View.GONE);
        folder.setVisibility(!have && !busy ? View.VISIBLE : View.GONE);
        build.setVisibility(modded && !busy ? View.VISIBLE : View.GONE);
        undo.setVisibility(modded && !busy ? View.VISIBLE : View.GONE);
        mod.setVisibility(have && !busy ? View.VISIBLE : View.GONE);
        zip.setVisibility(inside && !busy ? View.VISIBLE : View.GONE);
        if (inside) zip.setText("Save \"" + here().name + "\" as a .zip");
        cancel.setVisibility(busy && all > 0 ? View.VISIBLE : View.GONE);
        cancel.setEnabled(!stop);
        cancel.setText(stop ? "Stopping…" : "Stop");
        bar.setVisibility(busy ? View.VISIBLE : View.GONE);
        tick();
        where.setVisibility(have ? View.VISIBLE : View.GONE);
        if (have) {
            StringBuilder s = new StringBuilder(inside ? "Disc" : "Files on the disc (tap one to save or replace it)");
            for (int i = 1; i < path.size(); i++) s.append(" / ").append(path.get(i).name);
            where.setText(s);
        }
        rows.notifyDataSetChanged();
    }

    private void tick() {
        String s = busy ? doing : status;
        if (busy && all > 0) s += "\n" + size(done) + " of " + size(all);
        note.setText(s);
        note.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        bar.setIndeterminate(busy && all <= 0);
        if (all > 0) bar.setProgress((int) (done * 1000 / all));
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return path.isEmpty() ? 0 : path.get(path.size() - 1).children.size(); }
        @Override public Xiso.Entry getItem(int i) { return path.get(path.size() - 1).children.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View old, ViewGroup parent) {
            LinearLayout r = (LinearLayout) old;
            if (r == null) {
                r = new LinearLayout(MainActivity.this);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setMinimumHeight(dp(48));
                TextView n = text(r, 16, TEXT);
                n.setSingleLine(true);
                n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                n.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
                text(r, 13, DIM).setPadding(dp(12), 0, 0, 0);
            }
            Xiso.Entry e = getItem(i);
            TextView n = (TextView) r.getChildAt(0);
            n.setText(e.dir ? "📁  " + e.name : e.name);
            n.setTextColor(!e.dir && e.name.toLowerCase(Locale.ROOT).endsWith(".xbe") ? GREEN : TEXT);
            ((TextView) r.getChildAt(1)).setText(!e.dir && changes.containsKey((where() + e.raw).toLowerCase(Locale.ROOT)) ? "changed" : e.dir ? e.children.size() + (e.children.size() == 1 ? " item" : " items") : size(e.size));
            return r;
        }
    }

    /* ---- the buttons ---- */

    private static Xiso.Entry here() { return path.get(path.size() - 1); }

    /** The open folder's path on the disc: "" or "Media/Player/". */
    private static String where() {
        StringBuilder s = new StringBuilder();
        for (int i = 1; i < path.size(); i++) s.append(path.get(i).raw).append('/');
        return s.toString();
    }

    private void tap(Xiso.Entry e) {
        if (e.dir) {
            path.add(e);
            show();
            list.setSelection(0);
        } else if (!busy) {
            chosen = e;
            chosenPath = where() + e.raw;
            final String key = chosenPath.toLowerCase(Locale.ROOT);
            String[] what = changes.containsKey(key) ? new String[] {"Save the original file", "Replace with another file", "Undo the change"}
                : new String[] {"Save this file", "Replace this file"};
            new AlertDialog.Builder(this).setTitle(e.name).setItems(what, (d, i) -> {
                if (i == 0) create(SAVE_FILE, "application/octet-stream", e.name);
                else if (i == 1) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REPLACE);
                else { changes.remove(key); show(); }
            }).show();
        }
    }

    private void pickIso() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), OPEN);
    }

    private void saveXbes() {
        List<Xiso.Entry> f = new ArrayList<>();
        Xiso.xbes(iso.root, "", f, new ArrayList<>());
        if (f.isEmpty()) alert("There are no .xbe files on this disc.");
        else create(SAVE_XBES, "application/zip", name() + " xbe.zip");
    }

    private void create(int what, String type, String name) {
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(type).putExtra(Intent.EXTRA_TITLE, name), what);
    }

    private void alert(String s) {
        if (!isFinishing()) new AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK", null).show();
    }

    @Override protected void onActivityResult(int what, int result, Intent data) {
        super.onActivityResult(what, result, data);
        if (result != RESULT_OK || data == null || busy) return;
        if (what == OPEN) {
            List<Uri> u = new ArrayList<>();
            ClipData c = data.getClipData();
            if (c != null) for (int i = 0; i < c.getItemCount(); i++) u.add(c.getItemAt(i).getUri());
            else if (data.getData() != null) u.add(data.getData());
            if (!u.isEmpty()) openIso(u);
            return;
        }
        Uri to = data.getData();
        if (to == null) return;
        if (what == PICK_PACK) {
            readFolder(to);
            return;
        }
        if (what == SAVE_PACK && pack != null) {
            saveIso(to, pack);
            return;
        }
        if (iso == null) {      /* Android closed the app while its file picker was open */
            alert("Android closed the app in the meantime. Please start again.");
            return;
        }
        if (what == SAVE_XBES) saveZip(to);
        else if (what == SAVE_FILE && chosen != null) saveOne(to, chosen);
        else if (what == REPLACE && chosenPath != null) replace(to, chosenPath);
        else if (what == MOD) addMod(to);
        else if (what == SAVE_ZIP) zipFolder(to, here());
        else if (what == SAVE_ISO) saveModded(to);
        else if (what == SAVE_FOLDER) saveFolder(to, path.get(path.size() - 1));
    }

    /* ---- the work ---- */

    /** Off the screen's thread, one at a time. total: bytes to save, 0 when there's nothing to count. */
    private void start(String what, long total, Work w) {
        busy = true;
        stop = false;
        doing = what;
        status = "";
        done = 0;
        all = total;
        final Context app = getApplicationContext();
        if (total > 0) {
            try {
                app.startForegroundService(new Intent(app, WorkService.class));
            } catch (RuntimeException ignored) { }      /* it still works with the app open */
        }
        show();
        MAIN.postDelayed(TICK, 200);
        new Thread(() -> {
            String s, bad = null;
            try {
                s = w.run();
            } catch (Stopped e) {
                s = "Stopped.";
            } catch (OutOfMemoryError e) {
                s = "";
                bad = "The phone ran out of memory.";
            } catch (Exception e) {
                s = "";
                String m = String.valueOf(e.getMessage());
                bad = m.contains("EFBIG") || m.contains("File too large") ? "That drive can't hold files over 4 GB. Save it somewhere else, like the phone's own storage."
                    : m.contains("ENOSPC") || m.toLowerCase(Locale.ROOT).contains("no space") ? "There isn't enough free space there."
                    : e.getMessage() == null ? e.toString() : m;
            }
            final String end = s, error = bad;
            MAIN.post(() -> {
                busy = false;
                status = end;
                WorkService.end();
                if (shown != null) {
                    shown.show();
                    if (error != null) shown.alert(error);
                } else if (error != null) status = error;
            });
        }, "work").start();
    }

    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            if (!busy) return;
            if (shown != null) shown.tick();
            MAIN.postDelayed(this, 200);
        }
    };

    private static void count(long n) throws IOException {
        done += n;
        if (stop) throw new Stopped();
    }

    private void openIso(List<Uri> uris) {
        final Context app = getApplicationContext();
        final ContentResolver r = getContentResolver();
        start("Reading the ISO…", 0, () -> {
            List<String[]> f = new ArrayList<>();       /* name, uri: the parts in order */
            for (Uri u : uris) f.add(new String[] {displayName(r, u), u.toString()});
            Collections.sort(f, (a, b) -> a[0].compareToIgnoreCase(b[0]));
            List<ParcelFileDescriptor> now = new ArrayList<>();
            FileChannel[] ch = new FileChannel[f.size()];
            boolean ok = false;
            try {
                for (int i = 0; i < ch.length; i++) {
                    ParcelFileDescriptor p = r.openFileDescriptor(Uri.parse(f.get(i)[1]), "r");
                    if (p == null) throw new IOException("That file can't be opened.");
                    now.add(p);
                    if (p.getStatSize() < 0) throw new IOException("Copy the ISO onto the phone first. It can't be read straight from there.");
                    ch[i] = new FileInputStream(p.getFileDescriptor()).getChannel();
                }
                final Xiso x = new Xiso(ch);
                ok = true;
                final String n = f.get(0)[0];
                MAIN.post(() -> {
                    close(open);
                    open = now;
                    iso = x;
                    sources = uris;
                    changes.clear();
                    clean(app);
                    file = n;
                    path.clear();
                    path.add(x.root);
                    if (shown != null) shown.show();
                });
            } finally {
                if (!ok) close(now);
            }
            return "";
        });
    }

    private static void close(List<ParcelFileDescriptor> l) {
        for (ParcelFileDescriptor p : l) try { p.close(); } catch (IOException ignored) { }
    }

    private static String displayName(ContentResolver r, Uri u) {
        try (Cursor c = r.query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) { }
        return "ISO";
    }

    private static OutputStream out(ContentResolver r, Uri to) throws IOException {
        OutputStream o = r.openOutputStream(to, "w");
        if (o == null) throw new IOException("That place can't be written to.");
        return o;
    }

    /** Stops before a save goes over the ISO that is open: it is still being read. */
    private static void guard(ContentResolver r, Uri to) throws IOException {
        boolean same = iso != null && sources.contains(to);
        if (!same && iso != null) {
            try (ParcelFileDescriptor p = r.openFileDescriptor(to, "r")) {
                if (p != null) {
                    StructStat a = Os.fstat(p.getFileDescriptor());
                    for (ParcelFileDescriptor q : open) {
                        StructStat b = Os.fstat(q.getFileDescriptor());
                        same |= a.st_ino == b.st_ino && a.st_dev == b.st_dev;
                    }
                }
            } catch (ErrnoException | IOException | RuntimeException ignored) { }
        }
        if (same) throw new IOException("That's the ISO you have open. Save under another name.");
    }

    /** Half a file is no use to anyone. */
    private static void drop(ContentResolver r, Uri u) {
        try { DocumentsContract.deleteDocument(r, u); } catch (Exception ignored) { }
    }

    private void saveZip(Uri to) {
        final ContentResolver r = getContentResolver();
        final Xiso x = iso;
        final List<Xiso.Entry> f = new ArrayList<>();
        final List<String> p = new ArrayList<>();
        Xiso.xbes(x.root, "", f, p);
        long n = 0;
        for (Xiso.Entry e : f) n += e.size;
        start("Saving the .xbe files…", Math.max(1, n), () -> {
            guard(r, to);
            boolean ok = false;
            try {
                try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(out(r, to), 1 << 16))) {
                    Set<String> used = new HashSet<>();
                    for (int i = 0; i < f.size(); i++) {
                        String s = p.get(i);
                        while (!used.add(s.toLowerCase(Locale.ROOT))) s = "_" + s;
                        z.putNextEntry(new ZipEntry(s));
                        x.copy(f.get(i), z, MainActivity::count);
                        z.closeEntry();
                    }
                    /* the disc's file list: what else there is to ask for */
                    StringBuilder all = new StringBuilder(x.title + "\n" + file + "\n\n");
                    Xiso.listing(x.root, "", all);
                    z.putNextEntry(new ZipEntry(LIST));
                    z.write(all.toString().getBytes(StandardCharsets.UTF_8));
                    z.closeEntry();
                }
                ok = true;
            } finally {
                if (!ok) drop(r, to);
            }
            return "Saved " + f.size() + (f.size() == 1 ? " .xbe file" : " .xbe files") + " in " + displayName(r, to) + ".";
        });
    }

    private void saveOne(Uri to, Xiso.Entry e) {
        final ContentResolver r = getContentResolver();
        final Xiso x = iso;
        start("Saving " + e.name + "…", Math.max(1, e.size), () -> {
            guard(r, to);
            boolean ok = false;
            try {
                try (OutputStream o = out(r, to)) { x.copy(e, o, MainActivity::count); }
                ok = true;
            } finally {
                if (!ok) drop(r, to);
            }
            return "Saved " + displayName(r, to) + ".";
        });
    }

    private void saveFolder(Uri tree, Xiso.Entry d) {
        final ContentResolver r = getContentResolver();
        final Xiso x = iso;
        final String top = d == x.root ? name() : d.name;
        start("Extracting…", Math.max(1, Xiso.total(d)), () -> {
            Uri at = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
            Uri made = make(r, at, DocumentsContract.Document.MIME_TYPE_DIR, top);
            extract(r, x, d, made);
            return "Extracted " + Xiso.files(d) + " files to " + displayName(r, made) + ".";
        });
    }

    private static Uri make(ContentResolver r, Uri in, String type, String name) throws IOException {
        Uri u = DocumentsContract.createDocument(r, in, type, name);
        if (u == null) throw new IOException("\"" + name + "\" can't be made there.");
        return u;
    }

    private static void extract(ContentResolver r, Xiso x, Xiso.Entry d, Uri to) throws IOException {
        for (Xiso.Entry e : d.children) {
            count(0);
            if (e.dir) {
                extract(r, x, e, make(r, to, DocumentsContract.Document.MIME_TYPE_DIR, e.name));
                continue;
            }
            doing = "Extracting " + e.name;
            Uri u = make(r, to, "application/octet-stream", e.name);
            boolean ok = false;
            try {
                try (OutputStream o = out(r, u)) { x.copy(e, o, MainActivity::count); }
                ok = true;
            } finally {
                if (!ok) drop(r, u);
            }
        }
    }

    /* ---- modding ---- */

    private static File modDir(Context c) { return new File(c.getCacheDir(), "mod"); }

    private static void clean(Context c) {
        File[] f = modDir(c).listFiles();
        if (f != null) for (File x : f) x.delete();
    }

    private static Pack.Source from(ContentResolver r, Uri u) {
        return (out, p) -> {
            try (InputStream in = r.openInputStream(u)) {
                if (in == null) throw new IOException("A file can't be read any more.");
                pipe(in, out, p);
            }
        };
    }

    private static long pipe(InputStream in, OutputStream out, Xiso.Progress p) throws IOException {
        byte[] b = new byte[1 << 18];
        long all = 0;
        for (int n; (n = in.read(b)) > 0; all += n) {
            out.write(b, 0, n);
            p.add(n);
        }
        return all;
    }

    private void replace(Uri with, String at) {
        final ContentResolver r = getContentResolver();
        start("Looking at the file…", 0, () -> {
            long n;
            try (ParcelFileDescriptor p = r.openFileDescriptor(with, "r")) {
                n = p == null ? -1 : p.getStatSize();
            }
            if (n < 0) throw new IOException("Copy that file onto the phone first. It can't be read straight from there.");
            final Change c = new Change(at, n, from(r, with));
            MAIN.post(() -> { changes.put(at.toLowerCase(Locale.ROOT), c); if (shown != null) shown.show(); });
            return at + " will be " + displayName(r, with) + ". Now save the modded ISO.";
        });
    }

    /** A zip's files, over the disc's by their paths. */
    private void addMod(Uri zip) {
        final ContentResolver r = getContentResolver();
        final Context app = getApplicationContext();
        final Xiso x = iso;
        start("Reading the mod…", 0, () -> {
            File dir = modDir(app);
            dir.mkdirs();
            List<String> names = new ArrayList<>();
            List<File> files = new ArrayList<>();
            try (InputStream in = r.openInputStream(zip); ZipInputStream z = new ZipInputStream(new BufferedInputStream(in))) {
                for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                    if (e.isDirectory()) continue;
                    StringBuilder n = new StringBuilder();
                    for (String s : e.getName().replace('\\', '/').split("/")) {
                        if (s.isEmpty() || s.equals(".")) continue;
                        if (s.equals("..")) throw new IOException("That zip isn't safe to use.");
                        n.append(n.length() > 0 ? "/" : "").append(s);
                    }
                    String s = n.toString(), low = s.toLowerCase(Locale.ROOT);
                    if (s.isEmpty() || low.startsWith("__macosx/") || low.endsWith(".ds_store")) continue;
                    File f = File.createTempFile("mod", null, dir);
                    files.add(f);
                    names.add(s);
                    try (OutputStream o = new FileOutputStream(f)) { pipe(z, o, k -> { }); }
                }
            }
            if (names.isEmpty()) throw new IOException("That isn't a zip with files in it.");
            Pack.Node root = Pack.of(x, x.root);
            /* all of it in one folder that the disc doesn't have: that's only the mod's name */
            int cut = names.get(0).indexOf('/') + 1;
            String first = names.get(0).substring(0, cut);
            for (String s : names) if (!s.startsWith(first)) cut = 0;
            if (cut > 0 && Pack.find(root, first.substring(0, cut - 1)) != null) cut = 0;
            final List<Change> add = new ArrayList<>();
            int over = 0;
            StringBuilder fresh = new StringBuilder();
            for (int i = 0; i < names.size(); i++) {
                String s = names.get(i).substring(cut), low = s.toLowerCase(Locale.ROOT);
                Pack.Node at = root;
                for (String part : s.split("/")) at = at == null ? null : Pack.find(at, part);
                final File f = files.get(i);
                if (at == null && !s.contains("/") && low.endsWith(".txt")) { f.delete(); continue; }      /* a readme */
                if (at != null && !at.dir) over++;
                else fresh.append("\n").append(s);
                Change c = new Change(s, f.length(), (out, p) -> { try (InputStream in = new FileInputStream(f)) { pipe(in, out, p); } });
                Pack.put(root, s, c.size, c.source);
                add.add(c);
            }
            if (add.isEmpty()) throw new IOException("There's nothing for the disc in that zip.");
            MAIN.post(() -> { for (Change c : add) changes.put(c.path.toLowerCase(Locale.ROOT), c); if (shown != null) shown.show(); });
            return "Mod added: " + over + (over == 1 ? " file" : " files") + " replaced"
                + (fresh.length() > 0 ? ", and new on the disc:" + fresh : "") + ".\nNow save the modded ISO.";
        });
    }

    private void saveModded(Uri to) {
        final Pack p;
        try {
            Pack.Node root = Pack.of(iso, iso.root);
            for (Change c : changes.values()) Pack.put(root, c.path, c.size, c.source);
            p = new Pack(root);
        } catch (IOException e) {
            alert(e.getMessage());
            return;
        }
        saveIso(to, p);
    }

    private void saveIso(Uri to, Pack p) {
        final ContentResolver r = getContentResolver();
        start("Making the ISO…", p.size, () -> {
            guard(r, to);
            boolean ok = false;
            try {
                try (OutputStream o = new BufferedOutputStream(out(r, to), 1 << 20)) { p.write(o, MainActivity::count); }
                try (ParcelFileDescriptor q = r.openFileDescriptor(to, "r"); FileInputStream in = new FileInputStream(q.getFileDescriptor())) {
                    if (in.getChannel().size() != p.size) throw new IOException("The ISO wasn't saved in full. Is there enough free space?");
                    new Xiso(in.getChannel());      /* it opens */
                }
                ok = true;
            } finally {
                if (!ok) drop(r, to);
            }
            return "Saved " + displayName(r, to) + ".";
        });
    }

    private void zipFolder(Uri to, Xiso.Entry d) {
        final ContentResolver r = getContentResolver();
        final Xiso x = iso;
        final String at = where();
        start("Zipping " + d.name + "…", Math.max(1, Xiso.total(d)), () -> {
            guard(r, to);
            boolean ok = false;
            try {
                try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(out(r, to), 1 << 16))) { zip(z, x, d, at); }
                ok = true;
            } finally {
                if (!ok) drop(r, to);
            }
            return "Saved " + Xiso.files(d) + " files in " + displayName(r, to) + ".";
        });
    }

    private static void zip(ZipOutputStream z, Xiso x, Xiso.Entry d, String at) throws IOException {
        for (Xiso.Entry e : d.children) {
            if (e.dir) {
                zip(z, x, e, at + e.name + "/");
                continue;
            }
            z.putNextEntry(new ZipEntry(at + e.name));
            x.copy(e, z, MainActivity::count);
            z.closeEntry();
        }
    }

    /* ---- a folder into an ISO ---- */

    private void readFolder(Uri tree) {
        final ContentResolver r = getContentResolver();
        pack = null;
        start("Looking through the folder…", 0, () -> {
            String id = DocumentsContract.getTreeDocumentId(tree);
            Pack.Node root = new Pack.Node("", 0, null);
            children(r, tree, id, root, 0);
            final Pack p = new Pack(root);
            final String n = Xiso.safe(displayName(r, DocumentsContract.buildDocumentUriUsingTree(tree, id)));
            MAIN.post(() -> {
                pack = p;
                packName = n;
                /* once this is over */
                MAIN.post(() -> { if (shown != null) shown.create(SAVE_PACK, "application/octet-stream", packName + ".iso"); });
            });
            return "";
        });
    }

    private static void children(ContentResolver r, Uri tree, String id, Pack.Node to, int depth) throws IOException {
        if (depth > 60) throw new IOException("There are too many folders inside each other.");
        List<String[]> dirs = new ArrayList<>();
        try (Cursor c = r.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), new String[] {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE}, null, null, null)) {
            if (c == null) throw new IOException("That folder can't be read.");
            while (c.moveToNext()) {
                String name = c.getString(1);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2))) dirs.add(new String[] {c.getString(0), name});
                else if (!name.equals(".nomedia")) to.children.add(new Pack.Node(name, c.getLong(3), from(r, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)))));
            }
        }
        for (String[] d : dirs) {
            Pack.Node n = new Pack.Node(d[1], 0, null);
            to.children.add(n);
            children(r, tree, d[0], n, depth + 1);
        }
    }
}
