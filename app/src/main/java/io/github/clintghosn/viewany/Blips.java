package io.github.clintghosn.viewany;

/** Pictures stored inside old Office files ("blips"). JPEG, PNG and DIB bitmaps are shown; metafiles are not. */
final class Blips {
    private Blips() { }

    /** Finds a JPEG or PNG inside [from, to): returns {start, end, 0=jpeg 1=png} or null. */
    static int[] findImage(byte[] b, int from, int to) {
        to = Math.min(to, b.length);
        for (int i = from; i + 8 < to; i++) {
            if ((b[i] & 0xff) == 0xFF && (b[i + 1] & 0xff) == 0xD8 && (b[i + 2] & 0xff) == 0xFF) {
                int end = to;
                for (int j = to - 2; j > i; j--) if ((b[j] & 0xff) == 0xFF && (b[j + 1] & 0xff) == 0xD9) { end = j + 2; break; }
                return new int[]{i, end, 0};
            }
            if ((b[i] & 0xff) == 0x89 && b[i + 1] == 'P' && b[i + 2] == 'N' && b[i + 3] == 'G') return new int[]{i, to, 1};
        }
        return null;
    }

    /** A blip record at {@code at}: returns {"png"/"jpg"/"bmp", bytes} or null if it can't be shown. */
    static Object[] read(byte[] b, int at) {
        if (at < 0 || at + 8 > b.length) return null;
        int inst = Cfb.u16(b, at) >> 4, type = Cfb.u16(b, at + 2);
        int len = Cfb.le32(b, at + 4);
        int start = at + 8, end = (int) Math.min(b.length, (long) start + (len & 0xffffffffL));
        switch (type) {
            case 0xF01D: case 0xF02A: case 0xF01E: {
                int[] f = findImage(b, start, end);
                if (f == null) return null;
                return new Object[]{f[2] == 1 ? "png" : "jpg", OldWord.slice(b, f[0], f[1] - f[0])};
            }
            case 0xF01F: {
                int p = start + 16 + ((inst & 1) != 0 ? 16 : 0) + 1;
                if (p + 40 > end) return null;
                int hdr = Cfb.le32(b, p), bits = Cfb.u16(b, p + 14), used = Cfb.le32(b, p + 32);
                int compression = Cfb.le32(b, p + 16);
                int palette = bits <= 8 ? (used > 0 ? used : 1 << bits) * 4 : (compression == 3 ? 12 : 0);
                int dib = end - p;
                byte[] bmp = new byte[14 + dib];
                bmp[0] = 'B'; bmp[1] = 'M';
                put32(bmp, 2, bmp.length);
                put32(bmp, 10, 14 + hdr + palette);
                System.arraycopy(b, p, bmp, 14, dib);
                return new Object[]{"bmp", bmp};
            }
            default: return null;
        }
    }

    private static void put32(byte[] b, int o, int v) {
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24);
    }
}
