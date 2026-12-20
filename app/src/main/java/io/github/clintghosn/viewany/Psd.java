package io.github.clintghosn.viewany;

import java.io.IOException;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads the flattened ("composite") image that Photoshop stores at the end of every .psd/.psb
 * file. Layers aren't drawn one by one; this is the same picture Photoshop shows when every layer is
 * merged. Pure Java with no Android classes, so it can be tested on any computer.
 */
final class Psd {
    private Psd() { }

    static final class Image {
        int width, height;   // after any down-sampling
        int[] argb;          // width * height pixels
        boolean probablyBlank; // file saved without "Maximize compatibility": composite is empty
    }

    static boolean isPsd(byte[] h) {
        return h.length >= 6 && h[0] == '8' && h[1] == 'B' && h[2] == 'P' && h[3] == 'S'
                && h[4] == 0 && (h[5] == 1 || h[5] == 2);
    }

    private static final class In {
        final byte[] b; int p;
        In(byte[] b) { this.b = b; }
        int u8() throws IOException { need(1); return b[p++] & 0xff; }
        int u16() throws IOException { need(2); int v = ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff); p += 2; return v; }
        long u32() throws IOException { need(4); long v = ((long) (b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff); p += 4; return v; }
        long u64() throws IOException { long hi = u32(); return (hi << 32) | u32(); }
        void skip(long n) throws IOException { if (n < 0 || p + n > b.length) throw new IOException("The Photoshop file is damaged or incomplete."); p += (int) n; }
        void need(int n) throws IOException { if (p + n > b.length) throw new IOException("The Photoshop file is damaged or incomplete."); }
    }

    /** Embedded JPEG preview (small, about 160 px), or null. */
    static byte[] thumbnail(byte[] data) {
        try {
            In in = new In(data);
            in.skip(26);
            in.skip(in.u32());                       // color mode data
            long resLen = in.u32();
            int end = (int) Math.min(data.length, in.p + resLen);
            while (in.p + 12 <= end) {
                if (in.u32() != 0x3842494DL) break;  // "8BIM"
                int id = in.u16();
                int nameLen = in.u8();
                in.skip(nameLen + ((nameLen + 1) % 2));
                int size = (int) in.u32();
                if ((id == 1036 || id == 1033) && size > 28) {
                    byte[] jpg = new byte[size - 28];
                    System.arraycopy(data, in.p + 28, jpg, 0, jpg.length);
                    return jpg;
                }
                in.skip(size + (size % 2));
            }
        } catch (Exception ignored) { }
        return null;
    }

    static Image decode(byte[] data, int maxSide) throws IOException {
        In in = new In(data);
        if (!isPsd(data)) throw new IOException("Not a Photoshop file.");
        in.skip(4);
        int version = in.u16();
        boolean psb = version == 2;
        in.skip(6);
        int channels = in.u16();
        int height = (int) in.u32();
        int width = (int) in.u32();
        int depth = in.u16();
        int mode = in.u16();
        if (width <= 0 || height <= 0) throw new IOException("This Photoshop file has no image.");

        long cmLen = in.u32();
        byte[] palette = null;
        if (mode == 2 && cmLen >= 768) { palette = new byte[768]; System.arraycopy(data, in.p, palette, 0, 768); }
        in.skip(cmLen);
        in.skip(in.u32());                           // image resources
        in.skip(psb ? in.u64() : in.u32());          // layers and masks
        int compression = in.u16();

        int step = 1;
        while ((width + step - 1) / step > maxSide || (height + step - 1) / step > maxSide) step++;
        int ow = (width + step - 1) / step, oh = (height + step - 1) / step;

        int used = Math.min(channels, channelsFor(mode));
        boolean alpha = channels > channelsFor(mode) && (mode == 1 || mode == 3 || mode == 4 || mode == 9);
        if (alpha) used++;
        int bytesPerSample = depth == 16 ? 2 : depth == 32 ? 4 : 1;
        int rowBytes = depth == 1 ? (width + 7) / 8 : width * bytesPerSample;

        byte[][] planes = new byte[used][ow * oh];   // 8-bit, down-sampled
        byte[] row = new byte[rowBytes];

        if (compression == 0) {
            for (int c = 0; c < channels; c++) {
                for (int y = 0; y < height; y++) {
                    in.need(rowBytes);
                    if (c < used && y % step == 0) store(planes[c], data, in.p, y / step, ow, width, step, depth);
                    in.p += rowBytes;
                }
            }
        } else if (compression == 1) {
            long[] counts = new long[channels * height];
            for (int i = 0; i < counts.length; i++) counts[i] = psb ? in.u32() : in.u16();
            int i = 0;
            for (int c = 0; c < channels; c++) {
                for (int y = 0; y < height; y++, i++) {
                    int start = in.p;
                    in.skip(counts[i]);
                    if (c >= used || y % step != 0) continue;
                    unpackBits(data, start, (int) counts[i], row);
                    store(planes[c], row, 0, y / step, ow, width, step, depth);
                }
            }
        } else if (compression == 2 || compression == 3) {
            Inflater inf = new Inflater();
            inf.setInput(data, in.p, data.length - in.p);
            byte[] all = new byte[(int) Math.min(Integer.MAX_VALUE - 8, (long) rowBytes * height * channels)];
            try { inf.inflate(all); } catch (DataFormatException e) { throw new IOException("The Photoshop file is damaged."); }
            if (compression == 3) unpredict(all, rowBytes, height * channels, bytesPerSample);
            for (int c = 0; c < used; c++)
                for (int y = 0; y < height; y += step)
                    store(planes[c], all, (c * height + y) * rowBytes, y / step, ow, width, step, depth);
        } else {
            throw new IOException("This Photoshop file uses an unknown compression.");
        }

        Image img = new Image();
        img.width = ow;
        img.height = oh;
        img.argb = toArgb(planes, mode, alpha, palette, ow * oh);
        img.probablyBlank = isUniform(img.argb);
        return img;
    }

    private static int channelsFor(int mode) {
        switch (mode) {
            case 3: case 9: return 3;   // RGB, Lab
            case 4: return 4;           // CMYK
            default: return 1;          // bitmap, gray, indexed, duotone, multichannel
        }
    }

    /** Copies one row into an 8-bit plane, keeping every step-th pixel. */
    private static void store(byte[] plane, byte[] src, int off, int oy, int ow, int width, int step, int depth) {
        int base = oy * ow;
        for (int ox = 0, x = 0; ox < ow && x < width; ox++, x += step) {
            int v;
            switch (depth) {
                case 1: v = ((src[off + (x >> 3)] >> (7 - (x & 7))) & 1) == 1 ? 0 : 255; break;
                case 16: v = src[off + x * 2] & 0xff; break;
                case 32: {
                    int bits = ((src[off + x * 4] & 0xff) << 24) | ((src[off + x * 4 + 1] & 0xff) << 16)
                            | ((src[off + x * 4 + 2] & 0xff) << 8) | (src[off + x * 4 + 3] & 0xff);
                    float f = Float.intBitsToFloat(bits);
                    if (!(f > 0)) f = 0; else if (f > 1) f = 1;
                    v = Math.round((float) Math.pow(f, 1 / 2.2) * 255);   // linear -> display
                    break;
                }
                default: v = src[off + x] & 0xff;
            }
            plane[base + ox] = (byte) v;
        }
    }

    private static void unpackBits(byte[] src, int p, int len, byte[] out) {
        int end = p + len, o = 0;
        while (p < end && o < out.length) {
            int n = src[p++];
            if (n >= 0) {
                int c = Math.min(n + 1, Math.min(out.length - o, end - p));
                System.arraycopy(src, p, out, o, c);
                p += n + 1; o += c;
            } else if (n != -128) {
                if (p >= end) break;
                byte v = src[p++];
                for (int k = 0; k < 1 - n && o < out.length; k++) out[o++] = v;
            }
        }
    }

    private static void unpredict(byte[] b, int rowBytes, int rows, int bps) {
        for (int r = 0; r < rows; r++) {
            int off = r * rowBytes;
            if (bps == 2) {
                for (int i = 2; i + 1 < rowBytes; i += 2) {
                    int prev = ((b[off + i - 2] & 0xff) << 8) | (b[off + i - 1] & 0xff);
                    int cur = (((b[off + i] & 0xff) << 8) | (b[off + i + 1] & 0xff)) + prev;
                    b[off + i] = (byte) (cur >> 8); b[off + i + 1] = (byte) cur;
                }
            } else if (bps == 1) {
                for (int i = 1; i < rowBytes; i++) b[off + i] += b[off + i - 1];
            }
            // 32-bit prediction (byte-shuffled floats) is rare in composites; left as is.
        }
    }

    private static int[] toArgb(byte[][] pl, int mode, boolean alpha, byte[] palette, int n) {
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            int r, g, b, a = 255;
            switch (mode) {
                case 3:
                    r = pl[0][i] & 0xff; g = pl[1][i] & 0xff; b = pl[2][i] & 0xff;
                    if (alpha) a = pl[3][i] & 0xff;
                    break;
                case 4: {   // Photoshop stores CMYK inverted: 255 = no ink
                    int c = pl[0][i] & 0xff, m = pl[1][i] & 0xff, y = pl[2][i] & 0xff, k = pl[3][i] & 0xff;
                    r = c * k / 255; g = m * k / 255; b = y * k / 255;
                    if (alpha) a = pl[4][i] & 0xff;
                    break;
                }
                case 2: {
                    int idx = pl[0][i] & 0xff;
                    if (palette != null) { r = palette[idx] & 0xff; g = palette[256 + idx] & 0xff; b = palette[512 + idx] & 0xff; }
                    else { r = g = b = idx; }
                    break;
                }
                case 9: {
                    int[] rgb = lab(pl[0][i] & 0xff, pl[1][i] & 0xff, pl[2][i] & 0xff);
                    r = rgb[0]; g = rgb[1]; b = rgb[2];
                    if (alpha) a = pl[3][i] & 0xff;
                    break;
                }
                default:
                    r = g = b = pl[0][i] & 0xff;
                    if (alpha && pl.length > 1) a = pl[1][i] & 0xff;
            }
            if (a < 255) {
                // Photoshop blends a transparent composite with white; undo that.
                if (a == 0) { r = g = b = 0; }
                else { r = unmatte(r, a); g = unmatte(g, a); b = unmatte(b, a); }
            }
            out[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    private static int unmatte(int c, int a) {
        int v = ((c - (255 - a)) * 255 + a / 2) / a;
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    private static int[] lab(int L8, int a8, int b8) {
        double L = L8 * 100.0 / 255, A = a8 - 128, B = b8 - 128;
        double fy = (L + 16) / 116, fx = fy + A / 500, fz = fy - B / 200;
        double x = 0.95047 * finv(fx), y = finv(fy), z = 1.08883 * finv(fz);
        double r = 3.2406 * x - 1.5372 * y - 0.4986 * z;
        double g = -0.9689 * x + 1.8758 * y + 0.0415 * z;
        double bl = 0.0557 * x - 0.2040 * y + 1.0570 * z;
        return new int[]{gamma(r), gamma(g), gamma(bl)};
    }
    private static double finv(double t) { return t > 6.0 / 29 ? t * t * t : 3 * (6.0 / 29) * (6.0 / 29) * (t - 4.0 / 29); }
    private static int gamma(double c) {
        c = c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
        return (int) Math.max(0, Math.min(255, Math.round(c * 255)));
    }

    private static boolean isUniform(int[] px) {
        if (px.length == 0) return true;
        int first = px[0];
        for (int i = 0; i < px.length; i += Math.max(1, px.length / 4096)) if (px[i] != first) return false;
        return true;
    }
}
