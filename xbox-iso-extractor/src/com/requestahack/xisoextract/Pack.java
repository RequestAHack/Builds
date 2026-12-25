package com.requestahack.xisoextract;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Writes an Xbox disc image (XISO) from start to end, laid out as extract-xiso does: the volume
 * descriptor at 0x10000, the root folder at sector 0x108, each folder's table, its files, then its
 * folders. A table is a binary tree by upper-cased name. No Android in here.
 */
final class Pack {
    private static final int SECTOR = Xiso.SECTOR;
    private static final int ROOT = 0x108;

    interface Source {
        /** All of the file's bytes, each step told to p. */
        void copy(OutputStream out, Xiso.Progress p) throws IOException;
    }

    static final class Node {
        final String name;
        final boolean dir;
        int attr;
        long size;
        Source source;
        final List<Node> children = new ArrayList<>();
        private byte[] bytes;
        private Node left, right;
        private int at, table;
        private long sector;
        private List<Node> order;

        /** source null: a folder. */
        Node(String name, long size, Source source) {
            this.name = name;
            this.size = size;
            this.source = source;
            dir = source == null;
            attr = dir ? 0x10 : 0x20;
        }
    }

    /** A disc's files, as they are on it. */
    static Node of(Xiso x, Xiso.Entry e) {
        Node n = new Node(e.raw, e.size, e.dir ? null : (out, p) -> x.copy(e, out, p));
        if (e.attr != 0) n.attr = e.attr;
        for (Xiso.Entry c : e.children) n.children.add(of(x, c));
        return n;
    }

    static Node find(Node dir, String name) {
        for (Node c : dir.children) if (c.name.equalsIgnoreCase(name)) return c;
        return null;
    }

    /** A file at path ("Media/x.bin"): in place of the one there, or a new one with its folders. */
    static void put(Node root, String path, long size, Source s) throws IOException {
        String[] p = path.split("/");
        Node d = root;
        for (int i = 0; i < p.length - 1; i++) {
            Node c = find(d, p[i]);
            if (c == null) d.children.add(c = new Node(p[i], 0, null));
            if (!c.dir) throw new IOException("\"" + p[i] + "\" is a file on the disc, not a folder.");
            d = c;
        }
        Node old = find(d, p[p.length - 1]);
        if (old == null) d.children.add(new Node(p[p.length - 1], size, s));
        else if (old.dir) throw new IOException("\"" + path + "\" is a folder on the disc, not a file.");
        else {
            old.size = size;
            old.source = s;
        }
    }

    private static int compare(byte[] a, byte[] b) {
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            int x = up(a[i]), y = up(b[i]);
            if (x != y) return x - y;
        }
        return a.length - b.length;
    }

    private static int up(byte b) { return b >= 'a' && b <= 'z' ? b - 32 : b & 0xFF; }
    private static long sectors(long n) { return (n + SECTOR - 1) / SECTOR; }

    private final Node root;
    /** The image's bytes. */
    final long size;

    Pack(Node root) throws IOException {
        this.root = root;
        if (find(root, "default.xbe") == null) {
            throw new IOException("There's no default.xbe in there. Pick the game's own folder, the one with default.xbe right inside it.");
        }
        tables(root);
        long end = place(root, ROOT) * SECTOR;
        size = (end + 0xFFFF) / 0x10000 * 0x10000;
    }

    private static void tables(Node d) throws IOException {
        for (Node c : d.children) {
            if (!StandardCharsets.ISO_8859_1.newEncoder().canEncode(c.name)) throw new IOException("The Xbox can't have a file named \"" + c.name + "\".");
            c.bytes = c.name.getBytes(StandardCharsets.ISO_8859_1);
            if (c.bytes.length == 0 || c.bytes.length > 255) throw new IOException("This name is too long: " + c.name);
            if (c.size < 0 || c.size > 0xFFFFFFFFL) throw new IOException("\"" + c.name + "\" is too big for an Xbox disc.");
        }
        Node[] sorted = d.children.toArray(new Node[0]);
        Arrays.sort(sorted, (a, b) -> compare(a.bytes, b.bytes));
        for (int i = 1; i < sorted.length; i++) {
            if (compare(sorted[i - 1].bytes, sorted[i].bytes) == 0) throw new IOException("There are two files named \"" + sorted[i].name + "\" in one folder.");
        }
        d.order = new ArrayList<>();
        tree(sorted, 0, sorted.length - 1, d.order);
        int at = 0;
        for (Node c : d.order) {
            int len = (14 + c.bytes.length + 3) & ~3;
            if (at / SECTOR != (at + len - 1) / SECTOR) at = (at + SECTOR - 1) / SECTOR * SECTOR;
            c.at = at;
            at += len;
        }
        if (at > 0xFFFE * 4) throw new IOException("There are too many files in \"" + d.name + "\".");
        d.table = d.order.isEmpty() ? SECTOR : at;
        for (Node c : d.order) if (c.dir) tables(c);
    }

    private static Node tree(Node[] s, int lo, int hi, List<Node> order) {
        if (lo > hi) return null;
        int mid = (lo + hi) / 2;
        Node n = s[mid];
        order.add(n);
        n.left = tree(s, lo, mid - 1, order);
        n.right = tree(s, mid + 1, hi, order);
        return n;
    }

    private static long place(Node d, long next) {
        d.sector = next;
        next += sectors(d.table);
        for (Node c : d.order) if (!c.dir) {
            c.sector = next;
            next += sectors(c.size);
        }
        for (Node c : d.order) if (c.dir) next = place(c, next);
        return next;
    }

    /** Counts what goes through, and tells of it. */
    private static final class Out extends OutputStream {
        final OutputStream to;
        final Xiso.Progress p;
        long at;
        Out(OutputStream to, Xiso.Progress p) { this.to = to; this.p = p; }
        @Override public void write(int b) throws IOException { write(new byte[] {(byte) b}, 0, 1); }
        @Override public void write(byte[] b, int off, int len) throws IOException {
            to.write(b, off, len);
            at += len;
            p.add(len);
        }
        void fill(long until, int v) throws IOException {
            byte[] b = new byte[0x10000];
            Arrays.fill(b, (byte) v);
            while (at < until) write(b, 0, (int) Math.min(b.length, until - at));
        }
    }

    void write(OutputStream to, Xiso.Progress p) throws IOException {
        Out o = new Out(to, p);
        o.fill(32L * SECTOR, 0);
        ByteBuffer v = ByteBuffer.allocate(SECTOR).order(ByteOrder.LITTLE_ENDIAN);
        v.put(Xiso.MAGIC).putInt((int) root.sector).putInt(root.table);
        v.putLong((System.currentTimeMillis() + 11644473600000L) * 10000L);     /* a Windows file time */
        v.position(SECTOR - Xiso.MAGIC.length);
        v.put(Xiso.MAGIC);
        o.write(v.array(), 0, SECTOR);
        folder(o, root);
        o.fill(size, 0);
    }

    private void folder(Out o, Node d) throws IOException {
        o.fill(d.sector * SECTOR, 0);
        ByteBuffer t = ByteBuffer.allocate((int) (sectors(d.table) * SECTOR)).order(ByteOrder.LITTLE_ENDIAN);
        Arrays.fill(t.array(), (byte) 0xFF);
        for (Node c : d.order) {
            t.position(c.at);
            t.putShort((short) (c.left == null ? 0 : c.left.at / 4)).putShort((short) (c.right == null ? 0 : c.right.at / 4));
            t.putInt((int) c.sector).putInt(c.dir ? (int) (sectors(c.table) * SECTOR) : (int) c.size);
            t.put((byte) c.attr).put((byte) c.bytes.length).put(c.bytes);
        }
        o.write(t.array(), 0, t.capacity());
        for (Node c : d.order) {
            if (c.dir) continue;
            o.fill(c.sector * SECTOR, 0);
            long from = o.at;
            c.source.copy(o, n -> { });
            if (o.at - from != c.size) throw new IOException("\"" + c.name + "\" changed while it was being packed. Try again.");
            o.fill((c.sector + sectors(c.size)) * SECTOR, 0xFF);
        }
        for (Node c : d.order) if (c.dir) folder(o, c);
    }
}
