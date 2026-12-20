package io.github.clintghosn.viewany;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Microsoft compound files (the container inside .doc, .xls, .ppt and .msg): a small file system of
 * "storages" (folders) and "streams" (files). Streams are returned by path, e.g. "__attach_version1.0_#00000000/__substg1.0_3701000D".
 */
final class Cfb {
    private static final int FREE = -1, END = -2;

    final Map<String, byte[]> streams = new LinkedHashMap<>();
    /** Storages (folders), by path. */
    final List<String> storages = new ArrayList<>();

    private final byte[] f;
    private final int secSize, miniSize;
    private final long miniCutoff;
    private int[] fat, minifat;
    private byte[] ministream;

    static boolean is(byte[] h) {
        return h.length >= 8 && (h[0] & 0xff) == 0xD0 && (h[1] & 0xff) == 0xCF && (h[2] & 0xff) == 0x11 && (h[3] & 0xff) == 0xE0
            && (h[4] & 0xff) == 0xA1 && (h[5] & 0xff) == 0xB1 && (h[6] & 0xff) == 0x1A && (h[7] & 0xff) == 0xE1;
    }

    Cfb(byte[] file) throws IOException {
        f = file;
        if (!is(f) || f.length < 512) throw new IOException("This file looks damaged.");
        int shift = u16(0x1E);
        if (shift != 9 && shift != 12) throw new IOException("This file looks damaged.");
        secSize = 1 << shift;
        miniSize = 1 << u16(0x20);
        miniCutoff = u32(0x38) & 0xffffffffL;
        int nFat = i32(0x2C);
        int dirStart = i32(0x30);
        int miniFatStart = i32(0x3C);
        int difatStart = i32(0x44);
        int nDifat = i32(0x48);

        // The FAT's own sectors are listed in the header (first 109) and in a chain of DIFAT sectors.
        List<Integer> fatSecs = new ArrayList<>();
        for (int i = 0; i < 109 && fatSecs.size() < nFat; i++) {
            int s = i32(0x4C + i * 4);
            if (s >= 0) fatSecs.add(s);
        }
        int d = difatStart;
        for (int guard = 0; d >= 0 && guard < nDifat + 1 && fatSecs.size() < nFat; guard++) {
            int off = secOff(d);
            int per = secSize / 4 - 1;
            for (int i = 0; i < per && fatSecs.size() < nFat; i++) {
                int s = i32(off + i * 4);
                if (s >= 0) fatSecs.add(s);
            }
            d = i32(off + per * 4);
        }
        int per = secSize / 4;
        fat = new int[fatSecs.size() * per];
        for (int i = 0; i < fatSecs.size(); i++) {
            int off = secOff(fatSecs.get(i));
            for (int j = 0; j < per; j++) fat[i * per + j] = off + j * 4 + 4 <= f.length ? i32(off + j * 4) : FREE;
        }
        byte[] mf = chain(miniFatStart, -1);
        minifat = new int[mf.length / 4];
        for (int i = 0; i < minifat.length; i++) minifat[i] = le32(mf, i * 4);

        byte[] dir = chain(dirStart, -1);
        int n = dir.length / 128;
        if (n == 0) throw new IOException("This file looks damaged.");
        // Root entry: its stream is the "mini stream" that holds all small streams.
        ministream = chain(le32(dir, 0x74), -1);
        walk(dir, le32(dir, 0x4C), "", n, 0);
    }

    private void walk(byte[] dir, int id, String prefix, int n, int depth) {
        if (depth > 64) return;
        // Siblings form a red-black tree; walk it in order with an explicit stack.
        java.util.ArrayDeque<Integer> stack = new java.util.ArrayDeque<>();
        java.util.HashSet<Integer> seen = new java.util.HashSet<>();
        int cur = id;
        while ((cur >= 0 && cur < n) || !stack.isEmpty()) {
            while (cur >= 0 && cur < n && seen.add(cur)) { stack.push(cur); cur = le32(dir, cur * 128 + 0x44); }
            if (stack.isEmpty()) break;
            int e = stack.pop();
            int o = e * 128;
            int nameLen = Math.min(64, u16(dir, o + 0x40));
            String name = nameLen >= 2 ? new String(dir, o, nameLen - 2, StandardCharsets.UTF_16LE) : "";
            int type = dir[o + 0x42];
            if (type == 1) {
                storages.add(prefix + name);
                walk(dir, le32(dir, o + 0x4C), prefix + name + "/", n, depth + 1);
            } else if (type == 2) {
                long size = (le32(dir, o + 0x78) & 0xffffffffL);
                if (secSize == 512) size &= 0xffffffffL;
                int start = le32(dir, o + 0x74);
                try {
                    streams.put(prefix + name, size < miniCutoff ? mini(start, (int) size) : chain(start, size));
                } catch (Exception ignored) { /* skip a damaged stream */ }
            }
            cur = le32(dir, o + 0x48);
        }
    }

    byte[] get(String path) {
        byte[] b = streams.get(path);
        if (b != null) return b;
        for (Map.Entry<String, byte[]> e : streams.entrySet()) if (e.getKey().equalsIgnoreCase(path)) return e.getValue();
        return null;
    }

    private byte[] chain(int start, long size) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int s = start, guard = 0;
        while (s >= 0 && s < fat.length && guard++ < fat.length + 1) {
            int off = secOff(s);
            int len = Math.min(secSize, f.length - off);
            if (len <= 0) break;
            out.write(f, off, len);
            if ((size >= 0 && out.size() >= size) || out.size() > f.length) break;
            s = fat[s];
        }
        byte[] b = out.toByteArray();
        if (size >= 0 && b.length > size) {
            byte[] t = new byte[(int) size];
            System.arraycopy(b, 0, t, 0, t.length);
            return t;
        }
        return b;
    }

    private byte[] mini(int start, int size) {
        byte[] out = new byte[size];
        int s = start, p = 0, guard = 0;
        while (p < size && s >= 0 && s < minifat.length && guard++ < minifat.length + 1) {
            int off = s * miniSize;
            int len = Math.min(miniSize, size - p);
            if (off + len > ministream.length) break;
            System.arraycopy(ministream, off, out, p, len);
            p += len;
            s = minifat[s];
        }
        return out;
    }

    private int secOff(int s) { return (s + 1) * secSize; }
    private int u16(int o) { return u16(f, o); }
    private int i32(int o) { return le32(f, o); }
    private long u32(int o) { return le32(f, o) & 0xffffffffL; }

    static int u16(byte[] b, int o) { return o + 1 < b.length && o >= 0 ? (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) : 0; }
    static int le32(byte[] b, int o) {
        return o + 3 < b.length && o >= 0
            ? (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24) : -1;
    }
    static long le64(byte[] b, int o) {
        return (le32(b, o) & 0xffffffffL) | ((long) le32(b, o + 4) << 32);
    }
}
