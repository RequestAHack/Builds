package com.requestahack.xisoextract;

import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Reads the file system of an original Xbox disc image (XDVDFS). No Android in here. */
final class Xiso {
    static final int SECTOR = 2048;
    static final byte[] MAGIC = "MICROSOFT*XBOX*MEDIA".getBytes(StandardCharsets.US_ASCII);
    /** Where the game's part starts: a trimmed image (XISO), or a full disc image. */
    private static final long[] STARTS = {0L, 0x18300000L};
    private static final int MAX_DIR = 16 << 20, MAX_DEPTH = 64, MAX_ENTRIES = 500_000;

    static final class Entry {
        /** name: safe to save under; raw: as the disc has it. */
        String name, raw;
        boolean dir;
        int attr;
        long offset, size;
        final List<Entry> children = new ArrayList<>();
    }

    interface Progress {
        /** More bytes done; throws to stop. */
        void add(long bytes) throws IOException;
    }

    private final FileChannel[] parts;
    private final long[] from;
    private final long size, start;
    private int entries;
    final Entry root;
    /** The game's name from default.xbe, or null. */
    final String title;

    /** parts: the image, or its pieces in order when it was split. */
    Xiso(FileChannel... parts) throws IOException {
        this.parts = parts;
        from = new long[parts.length];
        long at = 0;
        for (int i = 0; i < parts.length; i++) {
            from[i] = at;
            at += parts[i].size();
        }
        size = at;
        long found = -1;
        byte[] head = new byte[SECTOR];
        for (long s : STARTS) {
            if (s + 33L * SECTOR > size) continue;
            read(s + 32L * SECTOR, head, 0, SECTOR);
            if (magic(head, 0) && magic(head, 0x7EC)) {
                found = s;
                break;
            }
        }
        if (found < 0) {
            throw new IOException("This isn't an original Xbox ISO. Xbox 360 images and compressed ones (.cso, .cci) don't work here.");
        }
        start = found;
        ByteBuffer b = le(head);
        root = new Entry();
        root.name = root.raw = "";
        root.dir = true;
        root.offset = at(u32(b, 0x14));
        root.size = u32(b, 0x18);
        list(root, 0, new HashSet<Long>());
        title = readTitle();
    }

    private static boolean magic(byte[] b, int at) {
        return Arrays.equals(Arrays.copyOfRange(b, at, at + MAGIC.length), MAGIC);
    }

    private static ByteBuffer le(byte[] b) { return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); }
    private static long u32(ByteBuffer b, int at) { return b.getInt(at) & 0xFFFFFFFFL; }
    private long at(long sector) { return start + sector * SECTOR; }

    private void read(long pos, byte[] to, int off, int len) throws IOException {
        while (len > 0) {
            int p = parts.length - 1;
            while (p > 0 && from[p] > pos) p--;
            int n = len;
            if (p + 1 < parts.length) n = (int) Math.min(n, from[p + 1] - pos);
            n = n <= 0 ? -1 : parts[p].read(ByteBuffer.wrap(to, off, n), pos - from[p]);
            if (n <= 0) {
                throw new EOFException("The ISO ends too early. It may be damaged, or one part of a split game (pick all its parts together).");
            }
            pos += n;
            off += n;
            len -= n;
        }
    }

    /** A folder's entries: a binary tree, its links in 4-byte steps from the table's start. */
    private void list(Entry d, int depth, Set<Long> above) throws IOException {
        if (d.size == 0) return;
        if (depth > MAX_DEPTH || d.size > MAX_DIR || !above.add(d.offset)) {
            throw new IOException("The ISO's file list is damaged.");
        }
        byte[] t = new byte[(int) d.size];
        read(d.offset, t, 0, t.length);
        ByteBuffer b = le(t);
        Set<Integer> seen = new HashSet<>();
        ArrayList<Integer> todo = new ArrayList<>();
        todo.add(0);
        while (!todo.isEmpty()) {
            int o = todo.remove(todo.size() - 1);
            if (o + 14 > t.length || !seen.add(o)) continue;
            int left = b.getShort(o) & 0xFFFF, right = b.getShort(o + 2) & 0xFFFF;
            if (left == 0xFFFF && right == 0xFFFF) continue;    /* an empty folder's padding */
            int n = t[o + 13] & 0xFF;
            if (n == 0 || o + 14 + n > t.length) continue;
            if (left != 0 && left != 0xFFFF) todo.add(left * 4);
            if (right != 0 && right != 0xFFFF) todo.add(right * 4);
            Entry e = new Entry();
            e.raw = new String(t, o + 14, n, StandardCharsets.ISO_8859_1);
            e.name = safe(e.raw);
            e.attr = t[o + 12] & 0xFF;
            e.dir = (t[o + 12] & 0x10) != 0;
            e.offset = at(u32(b, o + 4));
            e.size = u32(b, o + 8);
            if (++entries > MAX_ENTRIES) throw new IOException("The ISO's file list is damaged.");
            d.children.add(e);
        }
        Collections.sort(d.children, (x, y) -> x.dir != y.dir ? (x.dir ? -1 : 1) : x.name.compareToIgnoreCase(y.name));
        for (Entry e : d.children) if (e.dir) list(e, depth + 1, above);
        above.remove(d.offset);
    }

    /** A name from the disc can't lead out of the folder it is saved in. */
    static String safe(String s) {
        String r = s.replaceAll("[\\x00-\\x1F\\x7F/\\\\:*?\"<>|]", "_").trim();
        return r.isEmpty() || r.equals(".") || r.equals("..") ? "_" : r;
    }

    private String readTitle() {
        try {
            for (Entry e : root.children) {
                if (e.dir || !e.name.equalsIgnoreCase("default.xbe") || e.size < 0x178) continue;
                byte[] h = new byte[(int) Math.min(e.size, 0x10000)];
                read(e.offset, h, 0, h.length);
                ByteBuffer b = le(h);
                if (h[0] != 'X' || h[1] != 'B' || h[2] != 'E' || h[3] != 'H') return null;
                long c = u32(b, 0x118) - u32(b, 0x104) + 12;
                if (c < 0 || c + 80 > h.length) return null;
                String s = new String(h, (int) c, 80, StandardCharsets.UTF_16LE);
                int z = s.indexOf(0);
                s = (z < 0 ? s : s.substring(0, z)).trim();
                return s.isEmpty() ? null : s;
            }
        } catch (IOException ignored) { }
        return null;
    }

    void copy(Entry e, OutputStream out, Progress p) throws IOException {
        byte[] buf = new byte[1 << 20];
        for (long done = 0; done < e.size; ) {
            int n = (int) Math.min(buf.length, e.size - done);
            read(e.offset + done, buf, 0, n);
            out.write(buf, 0, n);
            done += n;
            p.add(n);
        }
    }

    static long total(Entry e) {
        if (!e.dir) return e.size;
        long n = 0;
        for (Entry c : e.children) n += total(c);
        return n;
    }

    static int files(Entry e) {
        if (!e.dir) return 1;
        int n = 0;
        for (Entry c : e.children) n += files(c);
        return n;
    }

    /** Every file's size and path, a line each. */
    static void listing(Entry d, String path, StringBuilder to) {
        for (Entry c : d.children) {
            if (c.dir) listing(c, path + c.raw + "/", to);
            else to.append(c.size).append('\t').append(path).append(c.raw).append('\n');
        }
    }

    /** Every .xbe with its path in the disc ("a/b.xbe"). */
    static void xbes(Entry d, String path, List<Entry> found, List<String> paths) {
        for (Entry c : d.children) {
            if (c.dir) xbes(c, path + c.name + "/", found, paths);
            else if (c.name.toLowerCase(Locale.ROOT).endsWith(".xbe")) {
                found.add(c);
                paths.add(path + c.name);
            }
        }
    }
}
