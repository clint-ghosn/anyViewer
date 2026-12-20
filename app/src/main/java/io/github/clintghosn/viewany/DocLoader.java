package io.github.clintghosn.viewany;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Works out what a file is and turns it into a Doc. Runs on a background thread. */
final class DocLoader {
    private DocLoader() { }

    private static final int MAX_TEXT_CHARS = 3_000_000;

    private static final java.util.Set<String> RAW = new java.util.HashSet<>(java.util.Arrays.asList(
        "cr2", "cr3", "crw", "nef", "nrw", "arw", "srf", "sr2", "orf", "rw2", "raf", "pef", "dng", "srw", "3fr",
        "iiq", "rwl", "x3f", "erf", "mrw", "kdc", "dcr", "mos", "mef", "raw", "gpr"));

    static Doc load(Source src, int renderWidth) throws Exception {
        String name = src.name, mime = src.mime, ext = src.ext();
        byte[] head = src.head(8192);

        Doc d = new Doc();
        d.title = name;
        d.renderWidth = renderWidth;

        // ---- Recognised by their first bytes ----
        if (Formats.startsWith(head, "%PDF") || ext.equals("pdf") || "application/pdf".equals(mime)) {
            openPdf(src, d);
            if (ext.equals("ai")) d.subtitle = "Illustrator \u00b7 " + d.subtitle;
            return d;
        }
        if (Psd.isPsd(head)) { Pictures.psd(d, src.readAll()); return d; }
        if (Formats.isSqlite(head)) {
            File tmp = src.toTempFile("db-");
            try { d.html = Html.page(Formats.sqlite(tmp, d), ""); }
            finally { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); }
            return d;
        }
        if (Archives.isZip(head)) return zipBased(src, d);
        if (Archives.isGzip(head)) {
            byte[] inner = Archives.gunzip(src.readAll());
            if (Archives.isTar(inner)) return listing(d, Archives.untar(inner), "TAR archive (compressed)");
            String innerName = name.replaceFirst("(?i)\\.t?gz$", ext.equals("tgz") ? ".tar" : "");
            if (innerName.equals(name)) innerName = name + ".out";
            Doc inner2 = load(Source.fromBytes(src.ctx, innerName, inner), renderWidth);
            if (inner2.subtitle == null) inner2.subtitle = "Unpacked from " + name;
            return inner2;
        }
        if (Archives.isTar(head) || ext.equals("tar")) return listing(d, Archives.untar(src.readAll()), "TAR archive");
        if (Cfb.is(head)) {
            Doc office = oldOffice(src, d);
            if (office != null) return office;
        }
        if (DISC.contains(ext) || "application/x-iso9660-image".equals(mime)) {
            Doc disc = disc(src, d);
            if (disc != null) return disc;
        }
        String rom = Roms.detect(head, ext);
        if (rom != null) {
            try { d.html = Html.page(Roms.render(src, rom, d), ""); return d; }
            catch (IOException notRom) { if (!Roms.SNES.equals(rom)) throw notRom; }
        }
        if (RAW.contains(ext)) { Pictures.raw(d, src.readAll()); return d; }
        if (Tiff.isTiff(head) || ext.equals("tif") || ext.equals("tiff")) {
            byte[] all = src.readAll();
            if (Tiff.isTiff(all)) { Pictures.tiff(d, all); return d; }
        }
        if (head.length >= 4 && (head[0] & 0xff) == 0xC5 && (head[1] & 0xff) == 0xD0 && (head[2] & 0xff) == 0xD3 && (head[3] & 0xff) == 0xC6) {
            return epsPreview(src.readAll(), d);
        }
        String imgMime = imageMime(head, ext, mime);
        if (imgMime != null && !imgMime.equals("image/tiff")) {
            openImage(src, d, imgMime);
            return d;
        }
        String media = mediaKind(head, ext, mime);
        if (media != null) {
            if (src.uri != null) d.media = src.uri;
            else {
                File tmp = src.toTempFile("media-");
                d.media = Uri.fromFile(tmp);
                d.tempFiles.add(tmp);
            }
            d.audio = media.equals("audio");
            d.subtitle = d.audio ? "Audio" : "Video";
            return d;
        }
        if (Formats.isFont(head, ext)) { d.html = Html.page(Formats.font(src.readAll(), d), ""); return d; }
        if (Formats.isRtf(head)) { d.subtitle = "Rich text"; d.html = Html.page(Formats.rtf(src.readAll()), ""); return d; }

        // ---- Text-based formats, recognised by name or content ----
        if (ext.equals("csv") || ext.equals("tsv") || "text/csv".equals(mime)
                || "text/tab-separated-values".equals(mime) || "text/comma-separated-values".equals(mime)) {
            String text = decode(src.readAll());
            char delim = ext.equals("tsv") ? '\t' : guessDelimiter(text);
            Grid g = csv(text, delim);
            StringBuilder sb = new StringBuilder();
            g.toHtml(sb, true);
            d.html = Html.page(sb.toString(), "");
            return d;
        }
        if (ext.equals("html") || ext.equals("htm") || ext.equals("xhtml") || "text/html".equals(mime)) {
            // Scripts run (internet stays blocked).
            String html = decode(src.readAll());
            if (!html.toLowerCase(Locale.ROOT).contains("name=\"viewport\"")) {
                html = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" + html;
            }
            d.html = html;
            d.scripts = true;
            return d;
        }
        if (ext.equals("eml") || "message/rfc822".equals(mime) || (ext.isEmpty() || ext.equals("txt") || ext.equals("msg")) && Mail.looksLikeEmail(head)) {
            d.html = Html.page(Mail.render(src.readAll(), d), "");
            return d;
        }
        if (ext.equals("md") || ext.equals("markdown") || ext.equals("mdown") || ext.equals("mkd") || "text/markdown".equals(mime)) {
            d.subtitle = "Markdown";
            d.html = Html.page("<div class=\"doc md\">" + Markdown.toHtml(decode(src.readAll())) + "</div>", "");
            return d;
        }
        String headText = new String(head, StandardCharsets.ISO_8859_1).trim();
        if (ext.equals("vcf") || ext.equals("vcard") || headText.regionMatches(true, 0, "BEGIN:VCARD", 0, 11)) {
            d.html = Html.page(Formats.vcard(decode(src.readAll()), d), "");
            return d;
        }
        if (ext.equals("ics") || ext.equals("ical") || ext.equals("vcs") || headText.regionMatches(true, 0, "BEGIN:VCALENDAR", 0, 15)) {
            d.html = Html.page(Formats.calendar(decode(src.readAll()), d), "");
            return d;
        }
        if (ext.equals("ipynb")) {
            try { d.html = Html.page(Formats.notebook(decode(src.readAll()), d), ""); return d; }
            catch (org.json.JSONException ignored) { /* not a notebook after all: show as text */ }
        }
        if (Formats.looksLikeCert(head, ext)) {
            try { d.html = Html.page(Formats.certificates(src.readAll(), d), ""); return d; }
            catch (Exception ignored) { /* fall through to text/hex */ }
        }
        if (looksLikeText(head)) {
            String text = decode(src.readAll());
            if (ext.equals("json") || "application/json".equals(mime)) text = prettyJson(text);
            String note = "";
            if (text.length() > MAX_TEXT_CHARS) {
                text = text.substring(0, MAX_TEXT_CHARS);
                note = "<p class=\"muted\">File is very long; showing the beginning only.</p>";
            }
            d.html = Html.page("<div class=\"card\"><pre>" + Html.esc(text) + "</pre></div>" + note, "");
            return d;
        }
        // Anything else: a hex view, so every file shows something.
        d.subtitle = "Binary file \u00b7 " + Html.size(src.size >= 0 ? src.size : head.length);
        d.html = Html.page("<div class=\"card\">This file type isn't recognised"
            + (ext.isEmpty() ? "" : " (." + Html.esc(ext) + ")") + ", so here are its raw bytes.</div>"
            + Formats.hex(src.head(64 * 1024), src.size), "");
        return d;
    }

    /** Word, Excel and PowerPoint 97–2003, and Outlook messages: all are Microsoft compound files. */
    private static Doc oldOffice(Source src, Doc d) throws Exception {
        Cfb cfb = new Cfb(src.readAll());
        String body;
        if (cfb.get("WordDocument") != null) body = OldWord.render(cfb, d);
        else if (cfb.get("Workbook") != null || cfb.get("Book") != null) body = OldExcel.render(cfb, d);
        else if (cfb.get("PowerPoint Document") != null || cfb.get("PP40") != null) body = OldPowerPoint.render(cfb, d);
        else if (OutlookMsg.looksLikeMsg(cfb)) {
            d.html = Html.page(Mail.render(OutlookMsg.toEml(cfb), d), "");
            return d;
        } else if (cfb.get("EncryptedPackage") != null) {
            throw new IOException("This file is password-protected. Protected Office files can't be opened yet.");
        } else return null;   // some other compound file: falls through to the raw view
        d.html = Html.page(body, "");
        return d;
    }

    /** Everything that is a ZIP inside: Office, OpenDocument, EPUB, APK, design files, plain archives. */
    private static Doc zipBased(Source src, Doc d) throws Exception {
        String ext = src.ext();
        if (ext.equals("apk") || ext.equals("apks") || ext.equals("xapk")) {
            File tmp = src.toTempFile("apk-");
            try {
                String body = ext.equals("apk") ? Formats.apk(src.ctx, tmp, d) : null;
                if (body != null) { d.html = Html.page(body, ""); return d; }
            } finally { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); }
        }
        Map<String, byte[]> zip = src.size > BIG_ZIP ? bigZip(src) : Archives.unzip(src.readAll());
        d.res = zip;
        String firmware = Roms.firmware(zip, d);
        if (firmware != null) { d.intro = firmware; return listing(d, zip, null); }
        if (Book.isEpub(zip)) {
            d.html = Book.render(zip, d);
            return d;
        }
        String kind = Pictures.previewKind(zip, ext);
        if (kind != null) {
            byte[] pdf = zip.get("QuickLook/Preview.pdf");
            if (Pictures.zipPreview(d, zip, kind)) return d;
            if (pdf != null) {
                Doc p = load(Source.fromBytes(src.ctx, src.name + ".pdf", pdf), d.renderWidth);
                p.title = src.name;
                p.subtitle = kind + " \u00b7 stored preview";
                return p;
            }
        }
        if (!(zip instanceof Packed) && Formats.looksLikeApk(zip)) {
            File tmp = src.toTempFile("apk-");
            try {
                String body = Formats.apk(src.ctx, tmp, d);
                if (body != null) { d.res = new HashMap<>(d.res); d.html = Html.page(body, ""); return d; }
            } finally { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); }
        }
        String body = Office.render(zip, d);
        if (body != null) { d.html = Html.page(body, ""); return d; }
        return listing(d, zip, "ZIP archive");
    }

    private static Doc listing(Doc d, Map<String, byte[]> files, String what) {
        d.res = files;
        d.archive = true;
        d.archiveName = d.title;
        d.dir = Archives.soleFolder(files);
        if (what != null) {
            int n = 0;
            for (String k : files.keySet()) if (!k.startsWith("__MACOSX/") && !k.endsWith(".DS_Store")) n++;
            d.subtitle = what + " \u00b7 " + n + (n == 1 ? " file" : " files");
        }
        d.html = Archives.page(d, d.dir);
        return d;
    }

    // ---------- Large containers, read piece by piece ----------

    private static final long BIG_ZIP = 160L * 1024 * 1024;

    /** A random-access view of the file (a temporary copy only when the other app can't seek). */
    private static Packed.Reader reader(Source src, Packed into) throws IOException {
        File[] temp = new File[1];
        ParcelFileDescriptor fd = src.openFd(temp);
        java.io.FileInputStream in = new java.io.FileInputStream(fd.getFileDescriptor());
        java.nio.channels.FileChannel ch = in.getChannel();
        into.owned.add(ch);
        into.owned.add(in);
        into.owned.add(fd);
        into.tempFile = temp[0];
        return (pos, b, off, len) -> ch.read(ByteBuffer.wrap(b, off, len), pos);
    }

    private static final java.util.Set<String> DISC = new java.util.HashSet<>(java.util.Arrays.asList(
        "iso", "udf", "cdr", "toast", "img"));

    /** Disc images: null if it isn't one after all. */
    private static Doc disc(Source src, Doc d) throws IOException {
        Iso iso = new Iso(null);
        Iso real;
        try {
            Packed.Reader r = reader(src, iso);
            if (!Iso.looksLikeIso(r)) { iso.close(); return null; }
            real = new Iso(r);
            real.owned.addAll(iso.owned);
            real.tempFile = iso.tempFile;
            iso.owned.clear();
            iso.tempFile = null;
            real.read();
        } catch (IOException e) {
            iso.close();
            throw e;
        }
        d.intro = real.intro(d, src.name, src.size);
        return listing(d, real, null);
    }

    /** ZIP files too big to hold in memory: entries are read when opened. */
    private static Packed bigZip(Source src) throws IOException {
        Packed[] holder = new Packed[1];
        java.util.zip.ZipFile[] zf = new java.util.zip.ZipFile[1];
        Packed p = new Packed() {
            @Override java.io.InputStream open(String key) throws IOException {
                java.util.zip.ZipEntry e = zf[0].getEntry(key);
                if (e == null) throw new IOException("Not found");
                return zf[0].getInputStream(e);
            }
        };
        holder[0] = p;
        File[] temp = new File[1];
        ParcelFileDescriptor fd = src.openFd(temp);
        p.owned.add(fd);
        p.tempFile = temp[0];
        File f = temp[0] != null ? temp[0] : new File("/proc/self/fd/" + fd.getFd());
        try {
            try {
                zf[0] = new java.util.zip.ZipFile(f, StandardCharsets.UTF_8);
                list(zf[0], p);
            } catch (IllegalArgumentException badName) {
                zf[0].close();
                p.sizes.clear();
                zf[0] = new java.util.zip.ZipFile(f, Charset.forName("windows-31j"));
                list(zf[0], p);
            }
        } catch (IOException e) {
            p.close();
            throw new IOException("This ZIP file looks damaged.");
        }
        p.owned.add(0, zf[0]);
        return p;
    }

    private static void list(java.util.zip.ZipFile zf, Packed p) {
        java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
        while (en.hasMoreElements()) {
            java.util.zip.ZipEntry e = en.nextElement();
            if (!e.isDirectory()) p.sizes.put(e.getName(), Math.max(0, e.getSize()));
        }
    }

    /** EPS files with a binary header carry a TIFF preview picture. */
    private static Doc epsPreview(byte[] b, Doc d) throws IOException {
        long tiffOff = (b[20] & 0xff) | ((b[21] & 0xff) << 8) | ((b[22] & 0xff) << 16) | ((long) (b[23] & 0xff) << 24);
        long tiffLen = (b[24] & 0xff) | ((b[25] & 0xff) << 8) | ((b[26] & 0xff) << 16) | ((long) (b[27] & 0xff) << 24);
        if (tiffOff > 0 && tiffLen > 0 && tiffOff + tiffLen <= b.length) {
            byte[] tiff = new byte[(int) tiffLen];
            System.arraycopy(b, (int) tiffOff, tiff, 0, tiff.length);
            Tiff.Image img = Tiff.decode(tiff, Pictures.MAX_SIDE);
            d.subtitle = "EPS \u00b7 stored preview";
            Pictures.showPixels(d, img.argb, img.width, img.height, "This is the preview picture stored in the EPS file.");
            return d;
        }
        throw new IOException("This EPS file has no preview picture, and PostScript drawings can't be shown.");
    }

    // ---------- PDF ----------

    private static void openPdf(Source src, Doc d) throws Exception {
        File[] temp = new File[1];
        ParcelFileDescriptor fd = src.openFd(temp);
        try {
            d.pdf = new PdfPages(fd, temp[0], src.password);
        } catch (SecurityException e) {
            try { fd.close(); } catch (Exception ignored) { }
            if (temp[0] != null) //noinspection ResultOfMethodCallIgnored
                temp[0].delete();
            if (PdfPages.passwordsSupported()) throw new PdfPasswordNeeded(src.password != null);
            throw new IOException("This PDF is password-protected. Protected PDFs can be opened on Android 15 and later.");
        } catch (Exception e) {
            try { fd.close(); } catch (Exception ignored) { }
            if (temp[0] != null) //noinspection ResultOfMethodCallIgnored
                temp[0].delete();
            throw new IOException(src.ext().equals("ai")
                ? "This Illustrator file wasn't saved with PDF compatibility, so it can't be shown."
                : "This PDF looks damaged or isn't a real PDF.");
        }
        PdfPages p = d.pdf;
        d.subtitle = p.count + (p.count == 1 ? " page" : " pages");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.count; i++) {
            sb.append("<img class=\"pg\" loading=\"lazy\" src=\"/pdf/").append(i).append(".png\" width=\"").append(p.width[i])
              .append("\" height=\"").append(p.height[i]).append("\" alt=\"Page ").append(i + 1).append("\">")
              .append("<div class=\"pn\">").append(i + 1).append(" / ").append(p.count).append("</div>");
        }
        // Reports the page in view through the page title, and lets the app jump to a page. No bridge to the app.
        sb.append("<script>var pages=document.querySelectorAll('img.pg'),last=-1;"
            + "function upd(){var y=window.scrollY+window.innerHeight*0.35,n=0;"
            + "for(var i=0;i<pages.length;i++){if(pages[i].offsetTop<=y)n=i;else break;}"
            + "if(n!=last){last=n;document.title='page:'+n;}}"
            + "function go(n){var e=pages[n];if(e){window.scrollTo(0,e.offsetTop-6);upd();}}"
            + "window.addEventListener('scroll',upd,{passive:true});upd();</script>");
        d.html = Html.page(sb.toString(), "pdf");
        d.scripts = true;
    }

    /** A locked PDF that this device can open once the password is typed. */
    static final class PdfPasswordNeeded extends IOException {
        final boolean wrong;
        PdfPasswordNeeded(boolean wrong) {
            super(wrong ? "That password didn't work." : "This PDF is password-protected.");
            this.wrong = wrong;
        }
    }

    /** The page grid (design A2 "Pages"): small pictures of every page; tapping one jumps there. */
    static String pageGrid(PdfPages p, int current) {
        StringBuilder sb = new StringBuilder("<div class=\"pagegrid\">");
        for (int i = 0; i < p.count; i++) {
            sb.append("<a href=\"/goto/").append(i).append("\"").append(i == current ? " class=\"here\"" : "").append(">")
              .append("<img loading=\"lazy\" src=\"/thumb/").append(i).append(".png\" width=\"").append(p.width[i])
              .append("\" height=\"").append(p.height[i]).append("\" alt=\"Page ").append(i + 1).append("\"><span>")
              .append(i + 1).append("</span></a>");
        }
        return Html.page(sb.append("</div>").toString(), "pdf grid");
    }

    // ---------- Images ----------

    private static String imageMime(byte[] h, String ext, String mime) {
        if (h.length >= 8 && (h[0] & 0xff) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') return "image/png";
        if (h.length >= 3 && (h[0] & 0xff) == 0xFF && (h[1] & 0xff) == 0xD8 && (h[2] & 0xff) == 0xFF) return "image/jpeg";
        if (startsWith(h, "GIF8")) return "image/gif";
        if (h.length >= 12 && startsWith(h, "RIFF") && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "image/webp";
        if (h.length >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            String brand = new String(h, 8, 4, StandardCharsets.US_ASCII);
            if (brand.startsWith("avi")) return "image/avif";
            if (brand.startsWith("hei") || brand.startsWith("hev") || brand.equals("mif1") || brand.equals("msf1")) return "image/heic";
        }
        if (startsWith(h, "BM") && (ext.equals("bmp") || ext.equals("dib"))) return "image/bmp";
        switch (ext) {
            case "png": return "image/png";
            case "jpg": case "jpeg": case "jpe": case "jfif": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "bmp": case "dib": return "image/bmp";
            case "svg": return "image/svg+xml";
            case "ico": return "image/x-icon";
            case "avif": return "image/avif";
            case "heic": case "heif": return "image/heic";
            case "tif": case "tiff": return "image/tiff";
            case "dng": return "image/x-adobe-dng";
        }
        if (mime != null && mime.startsWith("image/")) return mime;
        return null;
    }

    private static void openImage(Source src, Doc d, String mime) throws IOException {
        byte[] data = src.readAll();
        String key;
        switch (mime) {
            case "image/png": key = "image.png"; break;
            case "image/jpeg": key = "image.jpg"; break;
            case "image/gif": key = "image.gif"; break;
            case "image/webp": key = "image.webp"; break;
            case "image/bmp": key = "image.bmp"; break;
            case "image/svg+xml": key = "image.svg"; break;
            case "image/x-icon": case "image/vnd.microsoft.icon": key = "image.ico"; break;
            case "image/avif": key = "image.avif"; break;
            default: {
                // HEIC and others: let Android decode it, then hand the WebView a JPEG.
                data = toJpeg(data);
                if (data == null) throw new IOException("This image format can't be shown on this device.");
                key = "image.jpg";
            }
        }
        d.res = new HashMap<>();
        d.res.put(key, data);
        d.image = true;
        d.html = Html.page("<img src=\"" + Html.resUrl(key) + "\" alt=\"\">", "img");
    }

    private static byte[] toJpeg(byte[] data) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / sample > 4096) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
        if (bmp == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out);
        bmp.recycle();
        return out.toByteArray();
    }

    // ---------- Audio / video ----------

    private static String mediaKind(byte[] h, String ext, String mime) {
        if (mime != null) {
            if (mime.startsWith("video/")) return "video";
            if (mime.startsWith("audio/") || mime.equals("application/ogg")) return "audio";
        }
        switch (ext) {
            case "mp4": case "m4v": case "mov": case "3gp": case "3g2": case "mkv": case "webm": case "ts":
            case "avi":
                return "video";
            case "mp3": case "m4a": case "aac": case "ogg": case "oga": case "opus": case "flac": case "wav":
            case "amr": case "mid": case "midi": case "xmf": case "mxmf": case "rtttl": case "imy": case "ota":
                return "audio";
        }
        if (h.length >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            String brand = new String(h, 8, 4, StandardCharsets.US_ASCII);
            return brand.startsWith("M4A") || brand.startsWith("M4B") ? "audio" : "video";
        }
        if (h.length >= 4 && (h[0] & 0xff) == 0x1A && (h[1] & 0xff) == 0x45 && (h[2] & 0xff) == 0xDF && (h[3] & 0xff) == 0xA3)
            return "video";                                       // Matroska / WebM
        if (startsWith(h, "ID3") || startsWith(h, "OggS") || startsWith(h, "fLaC") || startsWith(h, "MThd")
                || startsWith(h, "#!AMR")) return "audio";
        if (h.length >= 12 && startsWith(h, "RIFF") && h[8] == 'W' && h[9] == 'A' && h[10] == 'V' && h[11] == 'E')
            return "audio";
        if (h.length >= 2 && (h[0] & 0xff) == 0xFF && (h[1] & 0xE0) == 0xE0) return "audio";  // MP3/AAC frame
        return null;
    }

    // ---------- Text ----------

    static String decode(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xff) == 0xEF && (b[1] & 0xff) == 0xBB && (b[2] & 0xff) == 0xBF)
            return new String(b, 3, b.length - 3, StandardCharsets.UTF_8);
        if (b.length >= 2 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xFE)
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
        if (b.length >= 2 && (b[0] & 0xff) == 0xFE && (b[1] & 0xff) == 0xFF)
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        String s = strict(b, StandardCharsets.UTF_8);
        if (s != null) return s;
        try {
            s = strict(b, Charset.forName("windows-31j")); // Japanese Shift_JIS files
            if (s != null) return s;
        } catch (Exception ignored) { }
        try {
            return new String(b, Charset.forName("windows-1252"));
        } catch (Exception e) {
            return new String(b, StandardCharsets.ISO_8859_1);
        }
    }

    private static String strict(byte[] b, Charset cs) {
        try {
            return cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static boolean looksLikeText(byte[] h) {
        if (h.length >= 2 && (((h[0] & 0xff) == 0xFF && (h[1] & 0xff) == 0xFE) || ((h[0] & 0xff) == 0xFE && (h[1] & 0xff) == 0xFF)))
            return true;
        int odd = 0;
        for (byte x : h) {
            int c = x & 0xff;
            if (c == 0) return false;
            if (c < 0x09 || (c > 0x0D && c < 0x20 && c != 0x1B)) odd++;
        }
        return odd <= h.length / 20;
    }

    private static String prettyJson(String text) {
        try {
            String t = text.trim();
            if (t.startsWith("{")) return new JSONObject(t).toString(2);
            if (t.startsWith("[")) return new JSONArray(t).toString(2);
        } catch (Exception ignored) { }
        return text;
    }

    private static char guessDelimiter(String text) {
        int end = text.indexOf('\n');
        String line = end < 0 ? text : text.substring(0, end);
        char best = ',';
        int bestCount = -1;
        for (char c : new char[]{',', '\t', ';'}) {
            int n = 0;
            for (int i = 0; i < line.length(); i++) if (line.charAt(i) == c) n++;
            if (n > bestCount) { best = c; bestCount = n; }
        }
        return best;
    }

    static Grid csv(String s, char delim) {
        Grid g = new Grid();
        int row = 1, col = 1;
        StringBuilder f = new StringBuilder();
        boolean quoted = false, any = false;
        for (int i = 0; i < s.length() && row <= 5000; i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; }
                    else quoted = false;
                } else f.append(c);
                continue;
            }
            if (c == '"' && f.length() == 0) { quoted = true; any = true; }
            else if (c == delim) { put(g, row, col++, f); any = true; }
            else if (c == '\n') { put(g, row, col, f); row++; col = 1; any = false; }
            else if (c != '\r') { f.append(c); any = true; }
        }
        if (any || f.length() > 0) put(g, row, col, f);
        return g;
    }

    private static void put(Grid g, int row, int col, StringBuilder f) {
        String v = f.toString();
        f.setLength(0);
        g.put(row, col, v, v.trim().matches("[-+]?[\\d,]*\\.?\\d+([eE][-+]?\\d+)?%?"));
    }

    private static boolean startsWith(byte[] b, String prefix) {
        if (b.length < prefix.length()) return false;
        for (int i = 0; i < prefix.length(); i++) if (b[i] != prefix.charAt(i)) return false;
        return true;
    }
}
