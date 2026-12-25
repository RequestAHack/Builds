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

import java.io.BufferedOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class MainActivity extends Activity {
    private static final int OPEN = 1, SAVE_XBES = 2, SAVE_FOLDER = 3, SAVE_FILE = 4;
    private static final int GREEN = 0xFF8FD14F, TEXT = 0xFFE8EDE4, DIM = 0xFFA3AD9C, CARD = 0xFF1C221A;

    /* Kept outside the screen, so a rebuilt one finds them again. */
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static MainActivity shown;
    private static Xiso iso;
    private static List<ParcelFileDescriptor> open = new ArrayList<>();
    private static String file = "";
    private static final ArrayList<Xiso.Entry> path = new ArrayList<>();
    private static Xiso.Entry chosen;
    private static volatile boolean busy, stop;
    private static volatile String doing = "", status = "";
    private static volatile long done, all;

    private static final class Stopped extends IOException { }
    private interface Work { String run() throws Exception; }

    private TextView title, sub, where, note;
    private Button pick, xbes, extract, cancel;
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
        xbes = button(v, "Save .xbe files (.zip)", x -> saveXbes());
        extract = button(v, "", x -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), SAVE_FOLDER));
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
        style(pick, !have);
        style(xbes, true);
        style(extract, false);
        style(cancel, false);
        boolean inside = path.size() > 1;
        extract.setText(inside ? "Extract \"" + path.get(path.size() - 1).name + "\"" : "Extract everything");
        pick.setVisibility(busy ? View.GONE : View.VISIBLE);
        xbes.setVisibility(have && !busy ? View.VISIBLE : View.GONE);
        extract.setVisibility(have && !busy ? View.VISIBLE : View.GONE);
        cancel.setVisibility(busy && all > 0 ? View.VISIBLE : View.GONE);
        cancel.setEnabled(!stop);
        cancel.setText(stop ? "Stopping…" : "Stop");
        bar.setVisibility(busy ? View.VISIBLE : View.GONE);
        tick();
        where.setVisibility(have ? View.VISIBLE : View.GONE);
        if (have) {
            StringBuilder s = new StringBuilder(inside ? "Disc" : "Files on the disc (tap one to save just that file)");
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
            ((TextView) r.getChildAt(1)).setText(e.dir ? e.children.size() + (e.children.size() == 1 ? " item" : " items") : size(e.size));
            return r;
        }
    }

    /* ---- the buttons ---- */

    private void tap(Xiso.Entry e) {
        if (e.dir) {
            path.add(e);
            show();
            list.setSelection(0);
        } else if (!busy) {
            chosen = e;
            create(SAVE_FILE, "application/octet-stream", e.name);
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
        if (iso == null) {      /* Android closed the app while its file picker was open */
            alert("Android closed the app in the meantime. Choose the ISO again.");
            return;
        }
        if (what == SAVE_XBES) saveZip(to);
        else if (what == SAVE_FILE && chosen != null) saveOne(to, chosen);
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
                bad = m.contains("ENOSPC") || m.toLowerCase(Locale.ROOT).contains("no space") ? "There isn't enough free space there."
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
}
