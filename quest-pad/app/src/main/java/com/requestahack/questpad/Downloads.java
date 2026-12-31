package com.requestahack.questpad;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The site's quests kept on the phone: each file under the path it has at data.zquestclassic.com, and
 * beside them quest.json, the site's entry for it. Without quest.json it isn't whole.
 */
final class Downloads {
    private static final String DATA = "https://data.zquestclassic.com/", TAG = "QuestPad";
    private static final ExecutorService WORK = Executors.newFixedThreadPool(2);
    private static final Map<String, Job> JOBS = new ConcurrentHashMap<>();

    private static final class Job {
        volatile int done, of;
        volatile long bytes;
        volatile boolean stop;
        volatile String error;
    }

    private Downloads() {}

    private static File root(Context c) {
        return new File(c.getExternalFilesDir(null), "online");
    }

    private static File parts(Context c) {
        return new File(c.getExternalFilesDir(null), "online-part");
    }

    private static File under(File dir, String path) throws IOException {
        File f = new File(dir, path).getCanonicalFile();
        if (!f.getPath().startsWith(dir.getCanonicalPath() + File.separator)) throw new IOException("bad path " + path);
        return f;
    }

    static boolean good(String id) {
        return id != null && id.matches("quests/[a-z0-9]+/[0-9]+");
    }

    /** A kept file by its path on the site, or null. */
    static File file(Context c, String path) {
        try {
            String[] p = path.split("/", 4);
            if (p.length < 4 || !good(p[0] + "/" + p[1] + "/" + p[2]) || !new File(root(c), p[0] + "/" + p[1] + "/" + p[2] + "/quest.json").exists()) return null;
            File f = under(root(c), path);
            return f.isFile() ? f : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** The kept quests as the site's list has them: by their id. */
    static JSONObject all(Context c, boolean sizes) {
        JSONObject out = new JSONObject();
        File[] sites = new File(root(c), "quests").listFiles();
        if (sites != null) for (File site : sites) {
            File[] quests = site.listFiles();
            if (quests != null) for (File q : quests) {
                try {
                    JSONObject o = new JSONObject(new String(Files.readAllBytes(new File(q, "quest.json").toPath()), StandardCharsets.UTF_8));
                    if (sizes) o.put("keptBytes", size(q));
                    out.put("quests/" + site.getName() + "/" + q.getName(), o);
                } catch (IOException | JSONException e) {
                    Log.w(TAG, "not whole: " + q);
                }
            }
        }
        return out;
    }

    private static long size(File f) {
        File[] in = f.listFiles();
        if (in == null) return f.length();
        long n = 0;
        for (File x : in) n += size(x);
        return n;
    }

    private static void delete(File f) {
        File[] in = f.listFiles();
        if (in != null) for (File x : in) delete(x);
        f.delete();
    }

    /** What a download is doing, or null: {done, of, bytes} or {error}. */
    static String progress(String id) {
        Job j = JOBS.get(id);
        if (j == null) return null;
        try {
            return (j.error != null ? new JSONObject().put("error", j.error)
                    : new JSONObject().put("done", j.done).put("of", j.of).put("bytes", j.bytes)).toString();
        } catch (JSONException e) {
            return null;
        }
    }

    static void cancel(Context c, String id) {
        Job j = JOBS.remove(id);
        if (j != null) j.stop = true;
        if (j != null && j.error != null && good(id)) delete(new File(parts(c), id));
    }

    static void remove(Context c, String id) {
        if (!good(id)) return;
        File dir = new File(root(c), id);
        new File(dir, "quest.json").delete();
        delete(dir);
    }

    static void start(Context c, JSONObject quest) {
        String id = quest.optString("id");
        if (!good(id)) return;
        Job j = new Job(), had = JOBS.get(id);
        if (had != null && had.error == null) return;
        JOBS.put(id, j);
        WORK.execute(() -> { synchronized (id.intern()) { // a cancelled one tidies up before the next begins
            try {
                get(c, id, quest, j);
                JOBS.remove(id, j);
                Log.i(TAG, "download: " + id + " whole, " + j.done + " files, " + j.bytes + " bytes");
            } catch (IOException | JSONException | RuntimeException e) {
                if (j.stop) delete(new File(parts(c), id));
                Log.w(TAG, "download: " + id + ": " + e);
                j.error = c.getExternalFilesDir(null) != null && c.getExternalFilesDir(null).getUsableSpace() < 20_000_000
                        ? "The phone is out of space. Free some up, then try again."
                        : "The download stopped. Check your internet connection, then try again.";
            }
        } });
    }

    private static void names(Set<String> to, String before, JSONArray a) {
        if (a != null) for (int i = 0; i < a.length(); i++) to.add(before + a.optString(i));
    }

    private static void get(Context c, String id, JSONObject quest, Job j) throws IOException, JSONException {
        JSONObject release = quest.getJSONArray("releases").getJSONObject(0);
        Set<String> needed = new LinkedHashSet<>(), nice = new LinkedHashSet<>();
        names(needed, release.getString("name") + "/", release.getJSONArray("resources"));
        names(needed, "music/", quest.optJSONArray("music"));
        names(nice, "", quest.optJSONArray("images"));
        j.of = needed.size() + nice.size();
        File part = new File(parts(c), id);
        for (String f : needed) {
            one(id, f, under(part, f), j, !f.toLowerCase().endsWith(".qst"));
            j.done++;
        }
        for (String f : nice) {
            one(id, f, under(part, f), j, true);
            j.done++;
        }
        if (j.stop) throw new IOException("stopped");
        Files.write(new File(part, "quest.json").toPath(), quest.toString().getBytes(StandardCharsets.UTF_8));
        File to = new File(root(c), id);
        delete(to);
        to.getParentFile().mkdirs();
        if (!part.renameTo(to)) throw new IOException("couldn't move it");
    }

    /** One file. What an earlier try got whole is there already. mayLack: the site itself hasn't got every one it lists. */
    private static void one(String id, String name, File to, Job j, boolean mayLack) throws IOException {
        if (j.stop) throw new IOException("stopped");
        if (to.isFile()) {
            j.bytes += to.length();
            return;
        }
        boolean qst = name.endsWith(".qst"); // the site has these packed; the connection unpacks them, as a browser does
        HttpURLConnection h = (HttpURLConnection) new URL(DATA + Uri.encode(id + "/" + name, "/") + (qst ? ".gz" : "")).openConnection();
        h.setConnectTimeout(20000);
        h.setReadTimeout(30000);
        try {
            int code = h.getResponseCode();
            if (code == 404 || code == 403) {
                if (!mayLack) throw new FileNotFoundException(name);
                Log.w(TAG, "download: the site has no " + name);
                return;
            }
            if (code != 200) throw new IOException(code + " for " + name);
            to.getParentFile().mkdirs();
            File tmp = new File(to.getPath() + ".tmp");
            long all = h.getContentLengthLong(), n = 0;
            try (InputStream in = new BufferedInputStream(h.getInputStream()); OutputStream out = new FileOutputStream(tmp)) {
                byte[] b = new byte[65536];
                for (int r; (r = in.read(b)) > 0; ) {
                    if (j.stop) throw new IOException("stopped");
                    out.write(b, 0, r);
                    n += r;
                    j.bytes += r;
                }
            }
            if (n == 0 || all > 0 && h.getContentEncoding() == null && n != all) throw new IOException("cut short: " + name);
            if (!tmp.renameTo(to)) throw new IOException("couldn't keep " + name);
        } finally {
            h.disconnect();
        }
    }
}
