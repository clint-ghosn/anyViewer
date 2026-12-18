package com.anyviewer.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Pictures that need decoding first: Photoshop, camera RAW, TIFF, and previews inside design files. */
final class Pictures {
    private Pictures() { }

    static final int MAX_SIDE = 4096;

    /** Shows ready-to-display image bytes (PNG/JPEG/...) with an optional note underneath. */
    static void show(Doc d, byte[] bytes, String ext, String noteHtml) {
        String key = "image." + ext;
        d.res = new HashMap<>();
        d.res.put(key, bytes);
        d.image = true;
        String cap = noteHtml == null ? "" : "<div class=\"cap\">" + noteHtml + "</div>";
        d.html = Html.page("<img src=\"" + Html.resUrl(key) + "\" alt=\"\">" + cap, "img");
    }

    static void showPixels(Doc d, int[] argb, int w, int h, String noteHtml) {
        boolean opaque = true;
        for (int i = 0; i < argb.length && opaque; i += 7) if ((argb[i] >>> 24) != 255) opaque = false;
        Bitmap bmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        show(d, encode(bmp, opaque), opaque ? "jpg" : "png", noteHtml);
        bmp.recycle();
    }

    private static byte[] encode(Bitmap bmp, boolean opaque) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (opaque) bmp.compress(Bitmap.CompressFormat.JPEG, 95, out);
        else bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    // ---------- Photoshop ----------

    static void psd(Doc d, byte[] data) throws IOException {
        Psd.Image img = Psd.decode(data, MAX_SIDE);
        d.subtitle = "Photoshop \u00b7 flattened image";
        if (img.probablyBlank) {
            byte[] thumb = Psd.thumbnail(data);
            String note = "This file was saved without Photoshop's \u201cMaximize compatibility\u201d option, "
                    + "so it only contains a small preview.";
            if (thumb != null) { show(d, thumb, "jpg", note); return; }
            throw new IOException("This Photoshop file was saved without \u201cMaximize compatibility\u201d, "
                    + "so it has no stored picture that anyViewer can show.");
        }
        showPixels(d, img.argb, img.width, img.height, null);
    }

    // ---------- TIFF ----------

    static void tiff(Doc d, byte[] data) throws IOException {
        Tiff.Image img = Tiff.decode(data, MAX_SIDE);
        if (img.pages > 1) d.subtitle = "Page 1 of " + img.pages;
        showPixels(d, img.argb, img.width, img.height,
                img.pages > 1 ? "Showing the first of " + img.pages + " pages." : null);
    }

    // ---------- Camera RAW ----------

    static void raw(Doc d, byte[] data) throws IOException {
        d.subtitle = "Camera RAW \u00b7 built-in preview";
        int[] best = largestJpeg(data);
        Bitmap bmp = null;
        int orientation = 0;
        if (best != null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sampleFor(best[1], best[2]);
            bmp = BitmapFactory.decodeByteArray(data, best[0], data.length - best[0], o);
            orientation = exifOrientation(new ByteArrayInputStream(data, best[0], data.length - best[0]));
        }
        if (orientation <= 1) orientation = exifOrientation(new ByteArrayInputStream(data));
        if (bmp == null) {
            // No preview inside (some DNGs): let Android develop the RAW itself.
            BitmapFactory.Options b = new BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, b);
            if (b.outWidth > 0) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = sampleFor(b.outWidth, b.outHeight);
                bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                d.subtitle = "Camera RAW";
            }
        }
        if (bmp == null) throw new IOException("Couldn't find a picture inside this RAW file.");
        bmp = rotate(bmp, orientation);
        show(d, encode(bmp, true), "jpg", null);
        bmp.recycle();
    }

    private static int sampleFor(int w, int h) {
        int s = 1;
        while (Math.max(w, h) / s > MAX_SIDE) s *= 2;
        return s;
    }

    /** Finds the biggest ordinary (baseline/progressive) JPEG inside a file: {offset, width, height}. */
    static int[] largestJpeg(byte[] d) {
        int[] best = null;
        long bestArea = 0;
        for (int i = 0; i + 4 < d.length; i++) {
            if (d[i] != (byte) 0xFF || d[i + 1] != (byte) 0xD8 || d[i + 2] != (byte) 0xFF) continue;
            if (!ordinaryJpeg(d, i)) continue;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, i, d.length - i, o);
            long area = (long) o.outWidth * o.outHeight;
            if (o.outWidth > 0 && area > bestArea) {
                bestArea = area;
                best = new int[]{i, o.outWidth, o.outHeight};
            }
        }
        return best;
    }

    /** True if the JPEG at p uses a normal frame type (not the lossless kind RAW sensors use). */
    private static boolean ordinaryJpeg(byte[] d, int p) {
        int i = p + 2;
        for (int guard = 0; guard < 64 && i + 4 < d.length; guard++) {
            if (d[i] != (byte) 0xFF) return false;
            int m = d[i + 1] & 0xff;
            if (m == 0xFF) { i++; continue; }
            if (m == 0xC0 || m == 0xC1 || m == 0xC2) return true;
            if (m >= 0xC3 && m <= 0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) return false;
            if (m == 0xD9 || m == 0xDA) return false;
            int len = ((d[i + 2] & 0xff) << 8) | (d[i + 3] & 0xff);
            if (len < 2) return false;
            i += 2 + len;
        }
        return false;
    }

    private static int exifOrientation(java.io.InputStream in) {
        try {
            return new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static Bitmap rotate(Bitmap b, int orientation) {
        Matrix m = new Matrix();
        switch (orientation) {
            case 2: m.setScale(-1, 1); break;
            case 3: m.setRotate(180); break;
            case 4: m.setScale(1, -1); break;
            case 5: m.setRotate(90); m.postScale(-1, 1); break;
            case 6: m.setRotate(90); break;
            case 7: m.setRotate(-90); m.postScale(-1, 1); break;
            case 8: m.setRotate(-90); break;
            default: return b;
        }
        Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        if (r != b) b.recycle();
        return r;
    }

    // ---------- Previews inside design / Apple files ----------

    private static final String[] PREVIEWS = {
        "mergedimage.png", "previews/preview.png", "preview.jpg", "preview.png", "preview-web.jpg",
        "QuickLook/Preview.jpg", "QuickLook/Preview.png", "QuickLook/Thumbnail.png", "QuickLook/Thumbnail.jpg",
        "Thumbnails/thumbnail.png", "preview.webp",
    };

    /** App name for ZIP-based files that carry a ready-made preview picture, or null. */
    static String previewKind(Map<String, byte[]> z, String ext) {
        byte[] mt = z.get("mimetype");
        String mime = mt == null ? "" : new String(mt, java.nio.charset.StandardCharsets.US_ASCII).trim();
        if (ext.equals("kra") || mime.equals("application/x-krita")) return "Krita";
        if (ext.equals("ora") || mime.equals("image/openraster")) return "OpenRaster";
        if (ext.equals("sketch")) return "Sketch";
        if (ext.equals("procreate")) return "Procreate";
        if (ext.equals("pages")) return "Pages";
        if (ext.equals("numbers")) return "Numbers";
        if (ext.equals("key")) return "Keynote";
        if (ext.equals("xd")) return "Adobe XD";
        return null;
    }

    /** Shows the stored preview; returns false if the file has none. */
    static boolean zipPreview(Doc d, Map<String, byte[]> z, String kind) {
        for (String p : PREVIEWS) {
            byte[] img = z.get(p);
            if (img == null || img.length == 0) continue;
            d.subtitle = kind + " \u00b7 stored preview";
            boolean small = kind.equals("Procreate") || p.contains("Thumbnail") || p.contains("thumbnail");
            String note = small ? "This is the small preview " + kind + " saves inside the file." : null;
            show(d, img, Html.ext(p), note);
            return true;
        }
        return false;
    }
}
