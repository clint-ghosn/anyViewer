package com.anyviewer.app;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads the first page of a TIFF image (no Android classes, so it can be tested anywhere).
 * Supports uncompressed, LZW, Deflate and PackBits; 1/2/4/8/16-bit; grayscale, RGB(A), palette,
 * CMYK; strips or tiles; chunky or planar. JPEG-compressed and fax (CCITT) TIFFs are not supported.
 */
final class Tiff {
    private Tiff() { }

    static final class Image {
        int width, height, pages;
        int[] argb;
    }

    static boolean isTiff(byte[] h) {
        return h.length >= 4 && ((h[0] == 'I' && h[1] == 'I' && h[2] == 42 && h[3] == 0)
                || (h[0] == 'M' && h[1] == 'M' && h[2] == 0 && h[3] == 42));
    }

    private static final class R {
        final byte[] b; final boolean le;
        R(byte[] b, boolean le) { this.b = b; this.le = le; }
        int u8(long p) { return b[(int) p] & 0xff; }
        int u16(long p) { int a = u8(p), c = u8(p + 1); return le ? a | (c << 8) : (a << 8) | c; }
        long u32(long p) { long a = u16(p), c = u16(p + 2); return le ? a | (c << 16) : (a << 16) | c; }
    }

    private static long[] values(R r, long entry) throws IOException {
        int type = r.u16(entry + 2);
        long count = r.u32(entry + 4);
        int size;
        switch (type) {
            case 1: case 2: case 6: case 7: size = 1; break;
            case 3: case 8: size = 2; break;
            case 4: case 9: case 11: size = 4; break;
            case 5: case 10: case 12: size = 8; break;
            default: return new long[0];
        }
        if (count > 50_000_000L) throw new IOException("Damaged TIFF.");
        long off = count * size <= 4 ? entry + 8 : r.u32(entry + 8);
        if (off + count * size > r.b.length) throw new IOException("Damaged TIFF.");
        long[] v = new long[(int) count];
        for (int i = 0; i < count; i++) {
            long p = off + (long) i * size;
            switch (size) {
                case 1: v[i] = r.u8(p); break;
                case 2: v[i] = r.u16(p); break;
                case 4: v[i] = r.u32(p); break;
                default: v[i] = r.u32(p); break;   // rationals: numerator only
            }
        }
        return v;
    }

    private static long one(Map<Integer, long[]> t, int tag, long def) {
        long[] v = t.get(tag);
        return v == null || v.length == 0 ? def : v[0];
    }

    static Image decode(byte[] b, int maxSide) throws IOException {
        if (!isTiff(b)) throw new IOException("Not a TIFF image.");
        R r = new R(b, b[0] == 'I');
        long ifd = r.u32(4);

        // Count pages.
        int pages = 0;
        long p = ifd;
        while (p != 0 && p + 2 <= b.length && pages < 10000) {
            pages++;
            int n = r.u16(p);
            if (p + 2 + n * 12L + 4 > b.length) break;
            p = r.u32(p + 2 + n * 12L);
        }

        Map<Integer, long[]> t = new HashMap<>();
        int n = r.u16(ifd);
        for (int i = 0; i < n; i++) {
            long e = ifd + 2 + i * 12L;
            t.put(r.u16(e), values(r, e));
        }

        int width = (int) one(t, 256, 0), height = (int) one(t, 257, 0);
        if (width <= 0 || height <= 0) throw new IOException("This TIFF has no image.");
        int compression = (int) one(t, 259, 1);
        int photometric = (int) one(t, 262, 2);
        int spp = (int) one(t, 277, 1);
        long[] bpsArr = t.get(258);
        int bps = bpsArr == null || bpsArr.length == 0 ? 1 : (int) bpsArr[0];
        int planar = (int) one(t, 284, 1);
        int predictor = (int) one(t, 317, 1);
        int sampleFormat = (int) one(t, 339, 1);
        long[] colorMap = t.get(320);
        long[] extra = t.get(338);

        if (compression == 6 || compression == 7)
            throw new IOException("This TIFF uses JPEG compression, which anyViewer can't read yet.");
        if (compression == 2 || compression == 3 || compression == 4)
            throw new IOException("This is a fax-style (CCITT) TIFF, which anyViewer can't read yet.");
        if (compression != 1 && compression != 5 && compression != 8 && compression != 32946 && compression != 32773)
            throw new IOException("This TIFF uses a compression anyViewer doesn't know (" + compression + ").");
        if (sampleFormat == 3 || (bps != 1 && bps != 2 && bps != 4 && bps != 8 && bps != 16))
            throw new IOException("This TIFF's colour depth isn't supported yet.");
        if (photometric == 6) photometric = 2;   // uncompressed YCbCr is rare; treat as RGB

        boolean tiled = t.containsKey(322);
        int tw = tiled ? (int) one(t, 322, width) : width;
        int th = tiled ? (int) one(t, 323, height) : (int) Math.min(height, one(t, 278, height));
        if (tw <= 0 || th <= 0) throw new IOException("Damaged TIFF.");
        long[] offsets = tiled ? t.get(324) : t.get(273);
        long[] counts = tiled ? t.get(325) : t.get(279);
        if (offsets == null) throw new IOException("Damaged TIFF.");

        int step = 1;
        while ((width + step - 1) / step > maxSide || (height + step - 1) / step > maxSide) step++;
        int ow = (width + step - 1) / step, oh = (height + step - 1) / step;
        int[] out = new int[ow * oh];

        int planes = planar == 2 ? spp : 1;
        int chunkSpp = planar == 2 ? 1 : spp;
        int across = (width + tw - 1) / tw, down = (height + th - 1) / th;
        int rowBytes = (tw * chunkSpp * bps + 7) / 8;
        int perPlane = across * down;
        // For planar files, keep the decoded value of each sample before combining.
        int[][] samples = planar == 2 ? new int[spp][ow * oh] : null;

        for (int plane = 0; plane < planes; plane++) {
            for (int ty = 0; ty < down; ty++) {
                for (int tx = 0; tx < across; tx++) {
                    int idx = plane * perPlane + ty * across + tx;
                    if (idx >= offsets.length) continue;
                    long off = offsets[idx];
                    long len = counts != null && idx < counts.length ? counts[idx] : b.length - off;
                    if (off < 0 || off >= b.length) continue;
                    len = Math.min(len, b.length - off);
                    byte[] chunk = decompress(b, (int) off, (int) len, compression, rowBytes * th);
                    if (predictor == 2) unpredict(chunk, rowBytes, th, chunkSpp, bps, r.le);
                    for (int y = 0; y < th; y++) {
                        int gy = ty * th + y;
                        if (gy >= height) break;
                        if (gy % step != 0) continue;
                        int oy = gy / step;
                        int rowOff = y * rowBytes;
                        if (rowOff >= chunk.length) break;
                        for (int x = 0; x < tw; x++) {
                            int gx = tx * tw + x;
                            if (gx >= width) break;
                            if (gx % step != 0) continue;
                            int o = oy * ow + gx / step;
                            if (planar == 2) {
                                samples[plane][o] = sample(chunk, rowOff, x, 0, 1, bps, r.le);
                            } else {
                                out[o] = pixel(chunk, rowOff, x, spp, bps, r.le, photometric, colorMap, extra);
                            }
                        }
                    }
                }
            }
        }
        if (planar == 2) {
            int[] tmp = new int[spp];
            for (int i = 0; i < out.length; i++) {
                for (int s = 0; s < spp; s++) tmp[s] = samples[s][i];
                out[i] = combine(tmp, spp, bps, photometric, colorMap, extra);
            }
        }
        Image img = new Image();
        img.width = ow;
        img.height = oh;
        img.pages = Math.max(1, pages);
        img.argb = out;
        return img;
    }

    /** Raw sample value (0..2^bps-1) of sample s of pixel x in a chunky row. */
    private static int sample(byte[] c, int rowOff, int x, int s, int spp, int bps, boolean le) {
        long bit = ((long) x * spp + s) * bps;
        int byteIdx = rowOff + (int) (bit >> 3);
        if (byteIdx >= c.length) return 0;
        switch (bps) {
            case 8: return c[byteIdx] & 0xff;
            case 16: {
                if (byteIdx + 1 >= c.length) return 0;
                int a = c[byteIdx] & 0xff, d = c[byteIdx + 1] & 0xff;
                return le ? a | (d << 8) : (a << 8) | d;
            }
            default: {
                int shift = 8 - bps - (int) (bit & 7);
                return ((c[byteIdx] & 0xff) >> shift) & ((1 << bps) - 1);
            }
        }
    }

    private static int pixel(byte[] c, int rowOff, int x, int spp, int bps, boolean le, int pm, long[] cmap, long[] extra) {
        int[] v = new int[spp];
        for (int s = 0; s < spp; s++) v[s] = sample(c, rowOff, x, s, spp, bps, le);
        return combine(v, spp, bps, pm, cmap, extra);
    }

    private static int to8(int v, int bps) {
        if (bps == 8) return v;
        if (bps == 16) return v >> 8;
        int max = (1 << bps) - 1;
        return v * 255 / max;
    }

    private static int combine(int[] v, int spp, int bps, int pm, long[] cmap, long[] extra) {
        int r, g, b, a = 255;
        switch (pm) {
            case 0: case 1: {
                int k = to8(v[0], bps);
                r = g = b = pm == 0 ? 255 - k : k;
                if (spp > 1) a = to8(v[1], bps);
                break;
            }
            case 3: {
                int i = v[0];
                int n = cmap == null ? 0 : cmap.length / 3;
                if (i < n) { r = (int) (cmap[i] >> 8); g = (int) (cmap[n + i] >> 8); b = (int) (cmap[2 * n + i] >> 8); }
                else { r = g = b = to8(i, bps); }
                break;
            }
            case 5: {
                int cc = to8(v[0], bps), m = spp > 1 ? to8(v[1], bps) : 0, y = spp > 2 ? to8(v[2], bps) : 0, k = spp > 3 ? to8(v[3], bps) : 0;
                r = (255 - cc) * (255 - k) / 255; g = (255 - m) * (255 - k) / 255; b = (255 - y) * (255 - k) / 255;
                if (spp > 4) a = to8(v[4], bps);
                break;
            }
            default: {
                r = to8(v[0], bps);
                g = spp > 1 ? to8(v[1], bps) : r;
                b = spp > 2 ? to8(v[2], bps) : r;
                if (spp > 3) {
                    a = to8(v[3], bps);
                    // ExtraSamples = 1 means colours were multiplied by alpha.
                    if (extra != null && extra.length > 0 && extra[0] == 1 && a > 0 && a < 255) {
                        r = Math.min(255, r * 255 / a); g = Math.min(255, g * 255 / a); b = Math.min(255, b * 255 / a);
                    }
                }
            }
        }
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static byte[] decompress(byte[] b, int off, int len, int comp, int expected) throws IOException {
        switch (comp) {
            case 1: {
                byte[] o = new byte[len];
                System.arraycopy(b, off, o, 0, len);
                return o;
            }
            case 32773: return packBits(b, off, len, expected);
            case 8: case 32946: {
                Inflater inf = new Inflater();
                inf.setInput(b, off, len);
                byte[] o = new byte[Math.max(expected, 1)];
                try { inf.inflate(o); } catch (DataFormatException e) { throw new IOException("Damaged TIFF."); }
                finally { inf.end(); }
                return o;
            }
            case 5: return lzw(b, off, len, expected);
            default: throw new IOException("Unsupported TIFF compression.");
        }
    }

    private static byte[] packBits(byte[] s, int p, int len, int expected) {
        byte[] out = new byte[expected];
        int end = p + len, o = 0;
        while (p < end && o < out.length) {
            int n = s[p++];
            if (n >= 0) {
                int c = Math.min(n + 1, Math.min(out.length - o, end - p));
                System.arraycopy(s, p, out, o, c);
                p += n + 1; o += c;
            } else if (n != -128) {
                if (p >= end) break;
                byte v = s[p++];
                for (int k = 0; k < 1 - n && o < out.length; k++) out[o++] = v;
            }
        }
        return out;
    }

    /** TIFF LZW: MSB-first codes, 9..12 bits, 256 = clear, 257 = end, "early change". */
    private static byte[] lzw(byte[] s, int off, int len, int expected) {
        byte[] out = new byte[expected];
        int o = 0;
        byte[][] table = new byte[4096][];
        for (int i = 0; i < 256; i++) table[i] = new byte[]{(byte) i};
        int next = 258, width = 9;
        long bitPos = (long) off * 8, bitEnd = (long) (off + len) * 8;
        byte[] prev = null;
        while (bitPos + width <= bitEnd && o < out.length) {
            int code = 0;
            for (int k = 0; k < width; k++, bitPos++) {
                int byteV = s[(int) (bitPos >> 3)] & 0xff;
                code = (code << 1) | ((byteV >> (7 - (int) (bitPos & 7))) & 1);
            }
            if (code == 257) break;
            if (code == 256) {
                next = 258; width = 9; prev = null;
                continue;
            }
            byte[] entry;
            if (code < next && table[code] != null) {
                entry = table[code];
                if (prev != null && next < 4096) {
                    byte[] ne = new byte[prev.length + 1];
                    System.arraycopy(prev, 0, ne, 0, prev.length);
                    ne[prev.length] = entry[0];
                    table[next++] = ne;
                }
            } else if (prev != null) {
                entry = new byte[prev.length + 1];
                System.arraycopy(prev, 0, entry, 0, prev.length);
                entry[prev.length] = prev[0];
                if (next < 4096) table[next++] = entry;
            } else {
                break;
            }
            int c = Math.min(entry.length, out.length - o);
            System.arraycopy(entry, 0, out, o, c);
            o += c;
            prev = entry;
            if (next >= (1 << width) - 1 && width < 12) width++;
        }
        return out;
    }

    private static void unpredict(byte[] c, int rowBytes, int rows, int spp, int bps, boolean le) {
        for (int y = 0; y < rows; y++) {
            int ro = y * rowBytes;
            if (ro + rowBytes > c.length) return;
            if (bps == 8) {
                for (int i = spp; i < rowBytes; i++) c[ro + i] += c[ro + i - spp];
            } else if (bps == 16) {
                for (int i = spp * 2; i + 1 < rowBytes; i += 2) {
                    int pi = ro + i - spp * 2;
                    int prev = le ? (c[pi] & 0xff) | ((c[pi + 1] & 0xff) << 8) : ((c[pi] & 0xff) << 8) | (c[pi + 1] & 0xff);
                    int cur = le ? (c[ro + i] & 0xff) | ((c[ro + i + 1] & 0xff) << 8) : ((c[ro + i] & 0xff) << 8) | (c[ro + i + 1] & 0xff);
                    cur = (cur + prev) & 0xffff;
                    if (le) { c[ro + i] = (byte) cur; c[ro + i + 1] = (byte) (cur >> 8); }
                    else { c[ro + i] = (byte) (cur >> 8); c[ro + i + 1] = (byte) cur; }
                }
            }
        }
    }
}
