package com.requestahack.xisoextract;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Makes little images and reads them back. */
public class XisoTest {
    static final byte[] M = "MICROSOFT*XBOX*MEDIA".getBytes(StandardCharsets.US_ASCII);
    static void ok(boolean b, String s) { if (!b) throw new AssertionError(s); System.out.println("ok  " + s); }
    static void ent(ByteBuffer b, int o, int l, int r, int sec, int size, int attr, String n) {
        b.putShort(o, (short) l).putShort(o + 2, (short) r).putInt(o + 4, sec).putInt(o + 8, size).put(o + 12, (byte) attr).put(o + 13, (byte) n.length());
        for (int i = 0; i < n.length(); i++) b.put(o + 14 + i, (byte) n.charAt(i));
    }
    static byte[] image(int start, byte[] xbe, byte[] big) {
        byte[] d = new byte[start + 2048 * 2100];
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        int v = start + 32 * 2048;
        System.arraycopy(M, 0, d, v, 20); System.arraycopy(M, 0, d, v + 0x7EC, 20);
        b.putInt(v + 0x14, 40).putInt(v + 0x18, 2048);
        int r = start + 40 * 2048;
        Arrays.fill(d, r, r + 2048, (byte) 0xFF);
        ent(b, r, 8, 16, 50, xbe.length, 0x80, "default.xbe");
        ent(b, r + 32, 0, 24, 41, 2048, 0x10, "Data");
        ent(b, r + 64, 0, 0, 60, big.length, 0x80, "media.bin");
        ent(b, r + 96, 0, 0, 0, 0, 0x10, "Empty");
        int s = start + 41 * 2048;
        Arrays.fill(d, s, s + 2048, (byte) 0xFF);
        ent(b, s, 0, 12, 50, xbe.length, 0x80, "Second.XBE");
        ent(b, s + 48, 0, 0, 0, 0, 0x80, "../evil");
        System.arraycopy(xbe, 0, d, start + 50 * 2048, xbe.length);
        System.arraycopy(big, 0, d, start + 60 * 2048, big.length);
        return d;
    }
    static FileChannel ch(byte[]... p) throws IOException {
        Path f = Files.createTempFile("x", ".iso"); f.toFile().deleteOnExit();
        for (byte[] b : p) Files.write(f, b, StandardOpenOption.APPEND);
        return FileChannel.open(f);
    }
    static byte[] get(Xiso x, Xiso.Entry e) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); long[] n = {0};
        x.copy(e, o, k -> n[0] += k); ok(n[0] == e.size, "progress adds up: " + e.name); return o.toByteArray();
    }
    static void check(Xiso x, byte[] xbe, byte[] big, String what) throws IOException {
        List<String> names = new ArrayList<>(); for (Xiso.Entry e : x.root.children) names.add(e.name);
        ok(names.equals(Arrays.asList("Data", "Empty", "default.xbe", "media.bin")), what + ": list " + names);
        ok("Test Game".equals(x.title), what + ": title");
        ok(Arrays.equals(get(x, x.root.children.get(2)), xbe) && Arrays.equals(get(x, x.root.children.get(3)), big), what + ": contents");
        List<Xiso.Entry> f = new ArrayList<>(); List<String> p = new ArrayList<>(); Xiso.xbes(x.root, "", f, p);
        ok(p.equals(Arrays.asList("Data/Second.XBE", "default.xbe")), what + ": xbes " + p);
        ok(x.root.children.get(0).children.get(0).name.equals(".._evil"), what + ": a name can't leave the folder");
        ok(Xiso.files(x.root) == 4 && Xiso.total(x.root) == 2L * xbe.length + big.length, what + ": totals");
    }
    static void fails(byte[] d, String what) { try { new Xiso(ch(d)); } catch (IOException e) { ok(true, what + " -> " + e.getMessage()); return; } throw new AssertionError(what); }
    static void fill(byte[] xbe, byte[] big) {
        Random r = new Random(1); r.nextBytes(xbe); r.nextBytes(big);
        ByteBuffer b = ByteBuffer.wrap(xbe).order(ByteOrder.LITTLE_ENDIAN);
        b.put(0, (byte) 'X').put(1, (byte) 'B').put(2, (byte) 'E').put(3, (byte) 'H').putInt(0x104, 0x10000).putInt(0x118, 0x10200);
        byte[] t = Arrays.copyOf("Test Game".getBytes(StandardCharsets.UTF_16LE), 80); System.arraycopy(t, 0, xbe, 0x20C, 80);
    }
    public static void main(String[] a) throws Exception {
        if (a.length > 2) { Xiso x = new Xiso(FileChannel.open(Paths.get(a[2]))); StringBuilder s = new StringBuilder(); Xiso.listing(x.root, "", s); System.out.print(s); return; }
        if (a.length > 1) { byte[] x = new byte[5000], y = new byte[3 << 20]; fill(x, y); Files.write(Paths.get(a[1]), image(0, x, y)); Files.write(Paths.get(a[1] + ".xbe"), x); return; }
        if (a.length > 0) { Xiso x = new Xiso(FileChannel.open(Paths.get(a[0]))); System.out.println(x.title + " " + Xiso.files(x.root) + " " + Xiso.total(x.root)); return; }
        Random r = new Random(1); byte[] xbe = new byte[5000], big = new byte[3 << 20]; fill(xbe, big);
        byte[] img = image(0, xbe, big);
        check(new Xiso(ch(img)), xbe, big, "trimmed");
        check(new Xiso(ch(Arrays.copyOf(img, 1000000), new byte[0]), ch(Arrays.copyOfRange(img, 1000000, img.length))), xbe, big, "split");
        check(new Xiso(ch(image(0x18300000, xbe, big))), xbe, big, "full disc");
        fails(new byte[1000], "tiny"); fails(new byte[200000], "zeros"); fails(Arrays.copyOf(img, 34 * 2048), "cut short");
        byte[] loop = img.clone(); ByteBuffer.wrap(loop).order(ByteOrder.LITTLE_ENDIAN).putInt(40 * 2048 + 32 + 4, 40); fails(loop, "folder inside itself");
        byte[] cyc = img.clone(); ByteBuffer.wrap(cyc).order(ByteOrder.LITTLE_ENDIAN).putShort(40 * 2048 + 32, (short) 16); new Xiso(ch(cyc)); ok(true, "looping links end");
        for (int i = 0; i < 3000; i++) { byte[] z = Arrays.copyOf(img, 70 * 2048); for (int k = 0; k < 8; k++) z[(k % 2 == 0 ? 40 : 41) * 2048 + r.nextInt(120)] = (byte) r.nextInt(); 
            try { new Xiso(FileChannelOf.of(z)); } catch (IOException e) { } }
        ok(true, "3000 damaged images: no crash");
        packing(xbe, big, img, r);
    }
    static Pack.Node file(String n, byte[] b) { return new Pack.Node(n, b.length, (o, p) -> o.write(b)); }
    static byte[] write(Pack.Node root) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); long[] n = {0}; Pack k = new Pack(root); k.write(o, c -> n[0] += c);
        ok(o.size() == k.size && n[0] == k.size && k.size % 0x10000 == 0, "image is as long as said: " + k.size); return o.toByteArray();
    }
    static void same(Pack.Node a, Xiso x, Xiso.Entry b, String at) throws IOException {
        if (a.children.size() != b.children.size()) throw new AssertionError(at + " " + a.children.size() + " " + b.children.size());
        for (Pack.Node c : a.children) {
            Xiso.Entry f = null; for (Xiso.Entry e : b.children) if (e.raw.equals(c.name)) f = e;
            if (f == null || f.dir != c.dir) throw new AssertionError(at + "/" + c.name);
            if (c.dir) { same(c, x, f, at + "/" + c.name); continue; }
            ByteArrayOutputStream p = new ByteArrayOutputStream(), q = new ByteArrayOutputStream(); c.source.copy(p, n -> { }); x.copy(f, q, n -> { });
            if (!Arrays.equals(p.toByteArray(), q.toByteArray())) throw new AssertionError(at + "/" + c.name + " differs");
        }
    }
    static void grow(Pack.Node d, Random r, int depth) {
        int n = r.nextInt(depth == 0 ? 400 : 60);
        for (int i = 0; i < n; i++) {
            StringBuilder s = new StringBuilder(); for (int k = 1 + r.nextInt(r.nextInt(10) == 0 ? 200 : 14); k > 0; k--) s.append("abcXYZ019_-. []~\u00e9".charAt(r.nextInt(17)));
            if (Pack.find(d, s.toString()) != null) continue;
            if (depth < 3 && r.nextInt(16) == 0) { Pack.Node c = new Pack.Node(s.toString(), 0, null); d.children.add(c); grow(c, r, depth + 1); }
            else { byte[] b = new byte[r.nextInt(6) == 0 ? 0 : r.nextInt(5000)]; r.nextBytes(b); d.children.add(file(s.toString(), b)); }
        }
    }
    static void packing(byte[] xbe, byte[] big, byte[] img, Random r) throws IOException {
        Xiso x = new Xiso(ch(img)); Pack.Node t = Pack.of(x, x.root); byte[] out = write(t); Xiso y = new Xiso(ch(out)); same(t, y, y.root, ""); ok("Test Game".equals(y.title), "repacked: the same files");
        byte[] mod = {1, 2, 3}; t = Pack.of(x, x.root); Pack.put(t, "DATA/second.xbe", 3, (o, p) -> o.write(mod)); Pack.put(t, "Data/New/one.txt", 3, (o, p) -> o.write(mod));
        y = new Xiso(ch(write(t))); same(t, y, y.root, ""); StringBuilder s = new StringBuilder(); Xiso.listing(y.root, "", s);
        ok(s.toString().contains("3\tData/Second.XBE\n") && s.toString().contains("3\tData/New/one.txt\n") && s.toString().contains("0\tData/../evil\n"), "replaced and added files");
        for (int i = 0; i < 25; i++) { Pack.Node g = new Pack.Node("", 0, null); g.children.add(file("default.xbe", xbe)); grow(g, r, 0); out = new byte[0]; ByteArrayOutputStream o = new ByteArrayOutputStream(); new Pack(g).write(o, n -> { }); y = new Xiso(ch(o.toByteArray())); same(g, y, y.root, "");
            if (i == 0 && System.getenv("OUT") != null) { Files.write(Paths.get(System.getenv("OUT")), o.toByteArray()); s = new StringBuilder(); Xiso.listing(y.root, "", s); Files.write(Paths.get(System.getenv("OUT") + ".txt"), s.toString().getBytes(StandardCharsets.ISO_8859_1)); } }
        ok(true, "25 random discs come back the same");
        Pack.Node e = new Pack.Node("", 0, null); try { new Pack(e); throw new AssertionError(); } catch (IOException q) { ok(true, "no default.xbe -> " + q.getMessage()); }
        e.children.add(file("default.xbe", xbe)); e.children.add(file("A", xbe)); e.children.add(file("a", xbe)); try { new Pack(e); throw new AssertionError(); } catch (IOException q) { ok(true, "two alike -> " + q.getMessage()); }
        e.children.remove(2); e.children.add(new Pack.Node("short", 9, (o, p) -> o.write(mod))); try { new Pack(e).write(new ByteArrayOutputStream(), n -> { }); throw new AssertionError(); } catch (IOException q) { ok(true, "a file that shrank -> " + q.getMessage()); }
    }
    static class FileChannelOf { static Path f; static FileChannel of(byte[] b) throws IOException { if (f == null) { f = Files.createTempFile("y", ".iso"); f.toFile().deleteOnExit(); } Files.write(f, b); return FileChannel.open(f); } }
}
