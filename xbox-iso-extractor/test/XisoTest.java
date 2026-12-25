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
    }
    static class FileChannelOf { static Path f; static FileChannel of(byte[] b) throws IOException { if (f == null) { f = Files.createTempFile("y", ".iso"); f.toFile().deleteOnExit(); } Files.write(f, b); return FileChannel.open(f); } }
}
