package io.github.clintghosn.viewany;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Disc images (.iso): the ISO 9660 file system (with Joliet and Rock Ridge long names) and UDF
 * (DVDs, Blu-ray discs, Windows install images). Files are read from the image only when opened.
 */
final class Iso extends Packed {
    private static final int MAX_ENTRIES = 200_000;

    private final Reader r;
    private final Map<String, long[][]> pieces = new HashMap<>();
    String volume = "", system = "", publisher = "", application = "", created = "", format = "";
    long volumeBytes;

    Iso(Reader r) { this.r = r; }

    static boolean looksLikeIso(Reader r) throws IOException {
        byte[] b = new byte[6];
        for (int s = 16; s < 20; s++) {
            if (r.read(s * 2048L, b, 0, 6) < 6) return false;
            String id = new String(b, 1, 5, StandardCharsets.US_ASCII);
            if (id.equals("CD001") || id.equals("BEA01") || id.equals("NSR02") || id.equals("NSR03")) return true;
        }
        return false;
    }

    @Override
    InputStream open(String key) throws IOException {
        long[][] p = pieces.get(key);
        if (p == null) throw new IOException("Not found");
        return extents(r, p, sizes.get(key));
    }

    /** Reads both file systems and keeps the one that shows more (hybrid discs carry both). */
    void read() throws IOException {
        LinkedHashMap<String, Long> isoSizes = new LinkedHashMap<>();
        Map<String, long[][]> isoPieces = new HashMap<>();
        String isoFormat = null;
        try { isoFormat = iso9660(isoSizes, isoPieces); } catch (Exception ignored) { }
        LinkedHashMap<String, Long> udfSizes = new LinkedHashMap<>();
        Map<String, long[][]> udfPieces = new HashMap<>();
        String udfFormat = null;
        try { udfFormat = udf(udfSizes, udfPieces); } catch (Exception ignored) { }
        if (udfFormat != null && udfSizes.size() > isoSizes.size()) {
            sizes.putAll(udfSizes); pieces.putAll(udfPieces); format = udfFormat;
        } else if (isoFormat != null) {
            sizes.putAll(isoSizes); pieces.putAll(isoPieces); format = isoFormat;
        } else throw new IOException("This disc image looks damaged.");
    }

    private byte[] sector(long lba, int size) throws IOException {
        byte[] b = new byte[size];
        int got = 0;
        while (got < size) {
            int n = r.read(lba * 2048 + got, b, got, size - got);
            if (n <= 0) break;
            got += n;
        }
        if (got < size) throw new IOException("short read");
        return b;
    }

    // ---------- ISO 9660 ----------

    private String iso9660(Map<String, Long> outSizes, Map<String, long[][]> outPieces) throws IOException {
        byte[] pvd = null, joliet = null;
        for (int s = 16; s < 64; s++) {
            byte[] v = sector(s, 2048);
            if (v[1] != 'C' || v[2] != 'D' || v[3] != '0') break;
            int type = v[0] & 0xff;
            if (type == 1 && pvd == null) pvd = v;
            if (type == 2 && v[88] == 0x25 && v[89] == 0x2F && (v[90] == 0x40 || v[90] == 0x43 || v[90] == 0x45)) joliet = v;
            if (type == 255) break;
        }
        if (pvd == null) return null;
        volume = text(pvd, 40, 32);
        system = text(pvd, 8, 32);
        publisher = text(pvd, 318, 128);
        application = text(pvd, 574, 128);
        created = date17(pvd, 813);
        volumeBytes = (Cfb.le32(pvd, 80) & 0xffffffffL) * Cfb.u16(pvd, 128);
        if (joliet != null) {
            String jv = ucs2(joliet, 40, 32);
            if (!jv.isEmpty()) volume = jv;
        }
        byte[] root = joliet != null ? joliet : pvd;
        boolean[] rockRidge = {false};
        walkIso(root, joliet != null, outSizes, outPieces, rockRidge);
        return "ISO 9660" + (joliet != null ? " + Joliet" : rockRidge[0] ? " + Rock Ridge" : "");
    }

    private void walkIso(byte[] vd, boolean joliet, Map<String, Long> outSizes, Map<String, long[][]> outPieces, boolean[] rr) throws IOException {
        ArrayDeque<Object[]> todo = new ArrayDeque<>();
        todo.add(new Object[]{"", (long) (Cfb.le32(vd, 156 + 2) & 0xffffffffL), (long) (Cfb.le32(vd, 156 + 10) & 0xffffffffL), 0});
        java.util.HashSet<Long> seen = new java.util.HashSet<>();
        while (!todo.isEmpty() && outSizes.size() < MAX_ENTRIES) {
            Object[] t = todo.poll();
            String path = (String) t[0];
            long lba = (Long) t[1], len = (Long) t[2];
            int depth = (Integer) t[3];
            if (depth > 32 || !seen.add(lba) || len > 64L * 1024 * 1024) continue;
            byte[] dir = sector(lba, (int) ((len + 2047) / 2048 * 2048));
            int p = 0;
            while (p < len) {
                int recLen = dir[p] & 0xff;
                if (recLen == 0) { p = (p / 2048 + 1) * 2048; continue; }
                if (p + recLen > dir.length || recLen < 34) break;
                int nameLen = dir[p + 32] & 0xff;
                boolean isDir = (dir[p + 25] & 0x02) != 0;
                long extent = Cfb.le32(dir, p + 2) & 0xffffffffL;
                long size = Cfb.le32(dir, p + 10) & 0xffffffffL;
                if (!(nameLen == 1 && (dir[p + 33] == 0 || dir[p + 33] == 1))) {
                    String name = joliet ? ucs2(dir, p + 33, nameLen) : new String(dir, p + 33, nameLen, StandardCharsets.ISO_8859_1);
                    if (!joliet) {
                        int su = p + 33 + nameLen + ((nameLen & 1) == 0 ? 1 : 0);
                        String nm = rockRidgeName(dir, su, p + recLen);
                        if (nm != null) { name = nm; rr[0] = true; }
                    }
                    int semi = name.lastIndexOf(';');
                    if (semi > 0) name = name.substring(0, semi);
                    if (name.endsWith(".") && !isDir) name = name.substring(0, name.length() - 1);
                    name = name.replace('/', '_');
                    if (isDir) todo.add(new Object[]{path + name + "/", extent, size, depth + 1});
                    else {
                        String key = path + name;
                        long[][] prev = outPieces.get(key);
                        if (prev != null && (dir[p + 25] & 0x80) == 0 && outSizes.get(key) != null) {
                            // The last part of a file stored in several pieces.
                            long[][] more = java.util.Arrays.copyOf(prev, prev.length + 1);
                            more[prev.length] = new long[]{extent * 2048, size};
                            outPieces.put(key, more);
                            outSizes.put(key, outSizes.get(key) + size);
                        } else {
                            outPieces.put(key, new long[][]{{extent * 2048, size}});
                            outSizes.put(key, size);
                        }
                    }
                }
                p += recLen;
            }
        }
    }

    private static String rockRidgeName(byte[] d, int p, int end) {
        StringBuilder nm = null;
        while (p + 4 <= end) {
            int len = d[p + 2] & 0xff;
            if (len < 4 || p + len > end) break;
            if (d[p] == 'N' && d[p + 1] == 'M') {
                if (nm == null) nm = new StringBuilder();
                nm.append(new String(d, p + 5, len - 5, StandardCharsets.UTF_8));
            }
            p += len;
        }
        return nm == null || nm.length() == 0 ? null : nm.toString();
    }

    // ---------- UDF ----------

    private int blockSize = 2048;
    private long[] partStart;              // by partition reference: start block on the disc (-1 = metadata)
    private long[][] metadataMap;          // metadata partition: {logical block, physical block, count}
    private int metadataPhysRef = -1;

    private String udf(Map<String, Long> outSizes, Map<String, long[][]> outPieces) throws IOException {
        byte[] avdp = sector(256, 2048);
        if (Cfb.u16(avdp, 0) != 2) return null;
        long vdsLen = Cfb.le32(avdp, 16) & 0xffffffffL, vdsLoc = Cfb.le32(avdp, 20) & 0xffffffffL;
        Map<Integer, Long> partitions = new HashMap<>();
        byte[] lvd = null;
        String rev = "";
        for (long s = vdsLoc; s < vdsLoc + Math.min(64, vdsLen / 2048); s++) {
            byte[] v = sector(s, 2048);
            int tag = Cfb.u16(v, 0);
            if (tag == 5) partitions.put(Cfb.u16(v, 22), Cfb.le32(v, 188) & 0xffffffffL);
            else if (tag == 6 && lvd == null) lvd = v;
            else if (tag == 1 && volume.isEmpty()) volume = dstring(v, 24, 32);
            else if (tag == 8) break;
        }
        if (lvd == null || partitions.isEmpty()) return null;
        String lvName = dstring(lvd, 84, 128);
        if (!lvName.isEmpty() && (volume.isEmpty() || volume.equals("CDROM"))) volume = lvName;
        blockSize = Cfb.le32(lvd, 212);
        if (blockSize != 2048) return null;
        int nMaps = Cfb.le32(lvd, 268);
        partStart = new long[nMaps];
        int mp = 440;
        long metadataFile = -1;
        for (int i = 0; i < nMaps && mp < 2048; i++) {
            int type = lvd[mp] & 0xff, len = lvd[mp + 1] & 0xff;
            if (type == 1) {
                Long st = partitions.get(Cfb.u16(lvd, mp + 4));
                partStart[i] = st == null ? 0 : st;
            } else if (type == 2) {
                String id = new String(lvd, mp + 5, 23, StandardCharsets.ISO_8859_1);
                Long st = partitions.get(Cfb.u16(lvd, mp + 38));
                if (id.startsWith("*UDF Metadata Partition")) {
                    partStart[i] = -1;
                    metadataFile = (Cfb.le32(lvd, mp + 40) & 0xffffffffL) + (st == null ? 0 : st);
                    metadataPhysRef = -2;
                    metaStart = st == null ? 0 : st;
                    rev = " 2.5";
                } else partStart[i] = st == null ? 0 : st;   // sparable/virtual: treat as plain
            }
            if (len == 0) break;
            mp += len;
        }
        if (metadataFile >= 0) {
            byte[] fe = sector(metadataFile, 2048);
            List<long[]> map = new ArrayList<>();
            long logical = 0;
            for (long[] ad : allocations(fe, -1)) {
                long blocks = (ad[1] + 2047) / 2048;
                map.add(new long[]{logical, ad[0], blocks});
                logical += blocks;
            }
            metadataMap = map.toArray(new long[0][]);
        }
        // File set descriptor -> root directory.
        long fsdLen = Cfb.le32(lvd, 248) & 0xffffffffL;
        long fsdBlock = Cfb.le32(lvd, 252) & 0xffffffffL;
        int fsdRef = Cfb.u16(lvd, 256);
        if (fsdLen == 0) return null;
        byte[] fsd = sector(block(fsdRef, fsdBlock), 2048);
        if (Cfb.u16(fsd, 0) != 256) return null;
        long rootBlock = Cfb.le32(fsd, 404) & 0xffffffffL;
        int rootRef = Cfb.u16(fsd, 408);

        ArrayDeque<Object[]> todo = new ArrayDeque<>();
        todo.add(new Object[]{"", rootRef, rootBlock, 0});
        java.util.HashSet<Long> seen = new java.util.HashSet<>();
        while (!todo.isEmpty() && outSizes.size() < MAX_ENTRIES) {
            Object[] t = todo.poll();
            String path = (String) t[0];
            int ref = (Integer) t[1];
            long blk = (Long) t[2];
            int depth = (Integer) t[3];
            long abs = block(ref, blk);
            if (depth > 32 || !seen.add(abs)) continue;
            byte[] fe = sector(abs, 2048);
            byte[] dir = readAll(fe, ref, 64L * 1024 * 1024);
            int p = 0;
            while (p + 38 <= dir.length) {
                if (Cfb.u16(dir, p) != 257) break;
                int chars = dir[p + 18] & 0xff;
                int lfi = dir[p + 19] & 0xff;
                long icbBlock = Cfb.le32(dir, p + 24) & 0xffffffffL;
                int icbRef = Cfb.u16(dir, p + 28);
                int liu = Cfb.u16(dir, p + 36);
                int nameAt = p + 38 + liu;
                boolean isDir = (chars & 0x02) != 0, parent = (chars & 0x08) != 0, deleted = (chars & 0x04) != 0;
                if (!parent && !deleted && lfi > 0) {
                    String name = cs0(dir, nameAt, lfi).replace('/', '_');
                    if (isDir) todo.add(new Object[]{path + name + "/", icbRef, icbBlock, depth + 1});
                    else {
                        try {
                            byte[] f = sector(block(icbRef, icbBlock), 2048);
                            int tag = Cfb.u16(f, 0);
                            long size = Cfb.le64(f, 56);
                            List<long[]> ads = allocations(f, icbRef);
                            String key = path + name;
                            if (ads == null) {   // data stored inside the entry itself
                                int at = tag == 266 ? 216 + Cfb.le32(f, 208) : 176 + Cfb.le32(f, 168);
                                long abs2 = block(icbRef, icbBlock) * 2048 + at;
                                outPieces.put(key, new long[][]{{abs2, size}});
                            } else {
                                outPieces.put(key, ads.toArray(new long[0][]));
                            }
                            outSizes.put(key, size);
                        } catch (Exception ignored) { /* skip an unreadable entry */ }
                    }
                }
                p += (38 + liu + lfi + 3) & ~3;
            }
        }
        String ver = rev.isEmpty() ? "" : rev;
        return "UDF" + ver;
    }

    private long metaStart;

    /** Absolute disc block for a block of a partition (through the metadata map if needed). */
    private long block(int ref, long blk) {
        if (ref >= 0 && ref < partStart.length && partStart[ref] == -1 && metadataMap != null) {
            for (long[] m : metadataMap) if (blk >= m[0] && blk < m[0] + m[2]) return m[1] / 2048 + (blk - m[0]);
            return blk;
        }
        return (ref >= 0 && ref < partStart.length ? partStart[ref] : 0) + blk;
    }

    /**
     * A file entry's data pieces as {absolute byte offset, length} (offset -1 = hole), or null when the
     * data is stored inside the entry. ref = -1 means "the physical partition of the metadata file".
     */
    private List<long[]> allocations(byte[] fe, int ref) throws IOException {
        int tag = Cfb.u16(fe, 0);
        int flags = Cfb.u16(fe, 16 + 18) & 7;
        int lea, lad, base;
        if (tag == 266) { lea = Cfb.le32(fe, 208); lad = Cfb.le32(fe, 212); base = 216; }
        else { lea = Cfb.le32(fe, 168); lad = Cfb.le32(fe, 172); base = 176; }
        if (flags == 3) return null;
        List<long[]> out = new ArrayList<>();
        int p = base + lea, end = Math.min(fe.length, base + lea + lad);
        int step = flags == 0 ? 8 : flags == 1 ? 16 : 20;
        while (p + step <= end) {
            long raw = Cfb.le32(fe, p) & 0xffffffffL;
            long len = raw & 0x3FFFFFFF;
            int type = (int) (raw >>> 30);
            if (len == 0) break;
            long blk = Cfb.le32(fe, p + (flags == 2 ? 12 : 4)) & 0xffffffffL;
            int r2 = flags == 0 ? ref : Cfb.u16(fe, p + (flags == 2 ? 16 : 8));
            if (type == 3) {   // the list continues in another block
                byte[] next = sector(ref == -1 ? metaStart + blk : block(r2, blk), 2048);
                p = 24; end = Math.min(next.length, 24 + Cfb.le32(next, 20)); fe = next;
                continue;
            }
            long abs = ref == -1 ? (metaStart + blk) * 2048 : block(r2 < 0 ? 0 : r2, blk) * 2048;
            out.add(new long[]{type == 0 ? abs : -1, len});
            p += step;
        }
        return out;
    }

    private byte[] readAll(byte[] fe, int ref, long cap) throws IOException {
        long size = Math.min(Cfb.le64(fe, 56), cap);
        List<long[]> ads = allocations(fe, ref);
        byte[] out = new byte[(int) size];
        if (ads == null) {
            int tag = Cfb.u16(fe, 0);
            int at = tag == 266 ? 216 + Cfb.le32(fe, 208) : 176 + Cfb.le32(fe, 168);
            System.arraycopy(fe, at, out, 0, (int) Math.min(size, fe.length - at));
            return out;
        }
        try (InputStream in = extents(r, ads.toArray(new long[0][]), size)) {
            int got = 0, n;
            while (got < out.length && (n = in.read(out, got, out.length - got)) > 0) got += n;
        }
        return out;
    }

    // ---------- Text ----------

    private static String text(byte[] b, int at, int n) {
        return new String(b, at, n, StandardCharsets.ISO_8859_1).trim();
    }

    private static String ucs2(byte[] b, int at, int n) {
        return new String(b, at, n & ~1, StandardCharsets.UTF_16BE).replace("\0", "").trim();
    }

    private static String cs0(byte[] b, int at, int n) {
        if (n <= 1) return "";
        int comp = b[at] & 0xff;
        if (comp == 16 || comp == 255) return new String(b, at + 1, (n - 1) & ~1, StandardCharsets.UTF_16BE);
        return new String(b, at + 1, n - 1, StandardCharsets.ISO_8859_1);
    }

    /** A dstring: CS0 text whose used length is in its last byte. */
    private static String dstring(byte[] b, int at, int n) {
        int used = b[at + n - 1] & 0xff;
        if (used == 0 || used > n - 1) return "";
        return cs0(b, at, used).trim();
    }

    private static String date17(byte[] b, int at) {
        String s = new String(b, at, 14, StandardCharsets.US_ASCII);
        if (!s.matches("\\d{14}") || s.startsWith("0000")) return "";
        return s.substring(0, 4) + "-" + s.substring(4, 6) + "-" + s.substring(6, 8) + " " + s.substring(8, 10) + ":" + s.substring(10, 12);
    }

    // ---------- What the disc is ----------

    /** The card above the file list: volume name, format, and what kind of disc this looks like. */
    String intro(Doc d, String fileName, long fileSize) {
        StringBuilder rows = new StringBuilder();
        String title = volume.isEmpty() ? fileName : volume;
        String kind = null, icon = null;
        byte[] sfo = get("PSP_GAME/PARAM.SFO");
        if (sfo != null) {
            Map<String, String> p = sfo(sfo);
            kind = "PlayStation Portable game";
            if (p.containsKey("TITLE")) title = p.get("TITLE");
            if (p.containsKey("DISC_ID")) rows.append(Formats.row("Game ID", Html.esc(p.get("DISC_ID"))));
            if (p.containsKey("PSP_SYSTEM_VER")) rows.append(Formats.row("Needs firmware", Html.esc(p.get("PSP_SYSTEM_VER"))));
            if (containsKey("PSP_GAME/ICON0.PNG")) icon = "PSP_GAME/ICON0.PNG";
        } else if (containsKey("SYSTEM.CNF")) {
            byte[] cnf = get("SYSTEM.CNF");
            String s = cnf == null ? "" : new String(cnf, StandardCharsets.ISO_8859_1);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\s*(BOOT2?)\\s*=\\s*cdrom0?:\\\\?([^;\\s]+)").matcher(s);
            if (m.find()) {
                kind = m.group(1).equals("BOOT2") ? "PlayStation 2 game" : "PlayStation game";
                rows.append(Formats.row("Game ID", Html.esc(m.group(2).replace('_', '-').replace(".", ""))));
            }
        } else if (containsKey("sources/install.wim") || containsKey("sources/install.esd")) {
            kind = "Windows installation disc";
        } else if (containsKey(".disk/info")) {
            byte[] info = get(".disk/info");
            if (info != null) { kind = "Linux installation disc"; title = new String(info, StandardCharsets.UTF_8).trim(); }
        } else if (containsKey("VIDEO_TS/VIDEO_TS.IFO")) {
            kind = "DVD video";
        } else if (containsKey("BDMV/index.bdmv")) {
            kind = "Blu-ray video";
        }
        StringBuilder sb = new StringBuilder("<div class=\"card contact\">");
        if (icon != null) sb.append("<img class=\"avatar pixel\" src=\"").append(Html.resUrl(icon)).append("\" alt=\"\">");
        sb.append("<h3>").append(Html.esc(title)).append("</h3>");
        if (kind != null) sb.append(Formats.row("Disc", Html.esc(kind)));
        sb.append(rows);
        if (!volume.isEmpty() && !volume.equals(title)) sb.append(Formats.row("Volume name", Html.esc(volume)));
        sb.append(Formats.row("File system", Html.esc(format)));
        if (!created.isEmpty()) sb.append(Formats.row("Created", Html.esc(created)));
        if (!publisher.isEmpty()) sb.append(Formats.row("Publisher", Html.esc(publisher)));
        if (!application.isEmpty() && !application.startsWith("\0")) sb.append(Formats.row("Made with", Html.esc(application)));
        sb.append(Formats.row("Size", Html.size(fileSize >= 0 ? fileSize : volumeBytes)));
        sb.append("</div>");
        d.subtitle = (kind != null ? kind : "Disc image") + " \u00b7 " + sizes.size() + (sizes.size() == 1 ? " file" : " files");
        return sb.toString();
    }

    /** PSP PARAM.SFO: a small key/value table. */
    static Map<String, String> sfo(byte[] b) {
        Map<String, String> out = new LinkedHashMap<>();
        if (b.length < 20 || b[0] != 0 || b[1] != 'P' || b[2] != 'S' || b[3] != 'F') return out;
        int keys = Cfb.le32(b, 8), data = Cfb.le32(b, 12), n = Cfb.le32(b, 16);
        for (int i = 0; i < n && 20 + i * 16 + 16 <= b.length; i++) {
            int e = 20 + i * 16;
            int ko = Cfb.u16(b, e), fmt = Cfb.u16(b, e + 2), len = Cfb.le32(b, e + 4), dof = Cfb.le32(b, e + 12);
            int k0 = keys + ko, k1 = k0;
            while (k1 < b.length && b[k1] != 0) k1++;
            String key = new String(b, k0, k1 - k0, StandardCharsets.US_ASCII);
            int at = data + dof;
            if (at < 0 || at + len > b.length) continue;
            String val = fmt == 0x0404 ? String.valueOf(Cfb.le32(b, at)) : new String(b, at, len, StandardCharsets.UTF_8).replace("\0", "").trim();
            out.put(key, val);
        }
        return out;
    }
}
