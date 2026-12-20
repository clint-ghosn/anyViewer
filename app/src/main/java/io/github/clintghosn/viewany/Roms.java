package io.github.clintghosn.viewany;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Game cartridge ROMs: what the cartridge header says (title, console, region, size, save type).
 * Nothing is run or emulated.
 */
final class Roms {
    private Roms() { }

    static final String NES = "nes", SNES = "snes", GB = "gb", GBA = "gba", N64 = "n64", GENESIS = "genesis", NDS = "nds";

    private static final int[] NINTENDO_LOGO = {0xCE, 0xED, 0x66, 0x66, 0xCC, 0x0D, 0x00, 0x0B};
    private static final int[] GBA_LOGO = {0x24, 0xFF, 0xAE, 0x51, 0x69, 0x9A, 0xA2, 0x21};

    /** Which console a file is for, from its first 8 KB and its name; null if it isn't a ROM. */
    static String detect(byte[] h, String ext) {
        if (h.length >= 16 && h[0] == 'N' && h[1] == 'E' && h[2] == 'S' && h[3] == 0x1A) return NES;
        if (h.length >= 0x40) {
            int m = Cfb.le32(h, 0);
            if (m == 0x40123780 || m == 0x12408037 || m == 0x80371240) return N64;
        }
        if (h.length >= 0x180 && match(h, 0xC0, GBA_LOGO) && (ext.equals("nds") || ext.equals("dsi") || ext.equals("srl") || (h[0x12] & 0xff) <= 3 && Cfb.u16(h, 0x15C) == 0xCF56))
            return NDS;
        if (h.length >= 0xC0 && match(h, 0x04, GBA_LOGO)) return GBA;
        if (h.length >= 0x150 && match(h, 0x104, NINTENDO_LOGO)) return GB;
        if (h.length >= 0x200 && (startsAt(h, 0x100, "SEGA") || startsAt(h, 0x101, "SEGA"))) return GENESIS;
        switch (ext) {
            case "sfc": case "smc": case "swc": case "fig": return SNES;
            default: return null;
        }
    }

    static String render(Source src, String kind, Doc d) throws IOException {
        long size = src.size >= 0 ? src.size : -1;
        StringBuilder rows = new StringBuilder();
        String title = null, console, icon = null;
        switch (kind) {
            case NES: {
                byte[] h = src.head(16);
                console = "NES / Famicom";
                boolean nes2 = (h[7] & 0x0C) == 0x08;
                int mapper = ((h[6] & 0xff) >> 4) | (h[7] & 0xF0) | (nes2 ? (h[8] & 0x0F) << 8 : 0);
                int prg = (h[4] & 0xff) | (nes2 ? (h[9] & 0x0F) << 8 : 0);
                int chr = (h[5] & 0xff) | (nes2 ? (h[9] & 0xF0) << 4 : 0);
                if ((h[7] & 0x03) == 1) console = "Nintendo VS. System";
                rows.append(row("Mapper", mapper + nesMapper(mapper)))
                    .append(row("Program ROM", Html.size(prg * 16384L)))
                    .append(row("Graphics", chr == 0 ? "RAM on the cartridge" : Html.size(chr * 8192L) + " ROM"))
                    .append(row("Screen mirroring", (h[6] & 0x08) != 0 ? "Four-screen" : (h[6] & 1) != 0 ? "Vertical" : "Horizontal"))
                    .append(row("Battery save", (h[6] & 0x02) != 0 ? "Yes" : "No"));
                if (nes2) {
                    int t = h[12] & 0x03;
                    rows.append(row("Region", t == 0 ? "NTSC" : t == 1 ? "PAL" : t == 2 ? "NTSC and PAL" : "Dendy"));
                }
                rows.append(row("Header format", nes2 ? "NES 2.0" : "iNES"));
                break;
            }
            case GB: {
                byte[] h = src.head(0x150);
                int cgb = h[0x143] & 0xff;
                boolean newLic = (h[0x14B] & 0xff) == 0x33;
                title = ascii(h, 0x134, cgb == 0x80 || cgb == 0xC0 ? (newLic ? 11 : 15) : 16);
                console = cgb == 0xC0 ? "Game Boy Color" : cgb == 0x80 ? "Game Boy Color (also plays on Game Boy)" : "Game Boy";
                if ((h[0x146] & 0xff) == 0x03) console += " \u00b7 Super Game Boy features";
                int rom = h[0x148] & 0xff, ram = h[0x149] & 0xff;
                String maker = newLic ? ascii(h, 0x144, 2) : String.format(Locale.ROOT, "%02X", h[0x14B] & 0xff);
                int sum = 0;
                for (int i = 0x134; i <= 0x14C; i++) sum = sum - (h[i] & 0xff) - 1;
                rows.append(row("Cartridge", Html.esc(gbCart(h[0x147] & 0xff))))
                    .append(row("ROM size", rom <= 8 ? Html.size(32768L << rom) : "Unknown"))
                    .append(row("Save memory", ram == 0 ? "None" : ram == 1 ? "2 KB" : ram == 2 ? "8 KB" : ram == 3 ? "32 KB" : ram == 4 ? "128 KB" : ram == 5 ? "64 KB" : "Unknown"))
                    .append(row("Region", (h[0x14A] & 0xff) == 0 ? "Japan" : "Outside Japan"))
                    .append(row("Publisher", Html.esc(publisher(maker))))
                    .append(row("Version", "1." + (h[0x14C] & 0xff)))
                    .append(row("Header check", ((sum & 0xff) == (h[0x14D] & 0xff)) ? "Valid" : "Doesn't match (modified or damaged)"));
                break;
            }
            case GBA: {
                byte[] h = src.head(0xC0);
                title = ascii(h, 0xA0, 12);
                String code = ascii(h, 0xAC, 4);
                console = "Game Boy Advance";
                int chk = 0;
                for (int i = 0xA0; i <= 0xBC; i++) chk -= h[i] & 0xff;
                chk = (chk - 0x19) & 0xff;
                rows.append(row("Game code", Html.esc(code)))
                    .append(row("Region", code.length() == 4 ? region(code.charAt(3)) : "Unknown"))
                    .append(row("Publisher", Html.esc(publisher(ascii(h, 0xB0, 2)))))
                    .append(row("Version", "1." + (h[0xBC] & 0xff)));
                if (size > 0 && size <= 64L * 1024 * 1024) rows.append(row("Save type", gbaSave(src.readAll())));
                rows.append(row("Header check", chk == (h[0xBD] & 0xff) ? "Valid" : "Doesn't match (modified or damaged)"));
                break;
            }
            case N64: {
                byte[] h = src.head(0x40);
                int m = Cfb.le32(h, 0);
                String order = m == 0x40123780 ? "Big-endian (.z64)" : m == 0x12408037 ? "Byte-swapped (.v64)" : "Little-endian (.n64)";
                h = normalizeN64(h, m);
                title = new String(h, 0x20, 20, Charset.forName("windows-31j")).trim();
                String code = ascii(h, 0x3B, 4);
                console = "Nintendo 64";
                rows.append(row("Game code", Html.esc(code)))
                    .append(row("Region", code.length() == 4 ? region(code.charAt(3)) : "Unknown"))
                    .append(row("Media", code.isEmpty() ? "Unknown" : code.charAt(0) == 'N' ? "Cartridge" : code.charAt(0) == 'D' ? "64DD disk" : code.charAt(0) == 'C' ? "Cartridge with 64DD expansion" : String.valueOf(code.charAt(0))))
                    .append(row("Version", "1." + (h[0x3F] & 0xff)))
                    .append(row("Byte order", order))
                    .append(row("Checksums", String.format(Locale.ROOT, "%08X %08X", be32(h, 0x10), be32(h, 0x14))));
                break;
            }
            case GENESIS: {
                byte[] h = src.head(0x200);
                String sys = ascii(h, 0x100, 16);
                console = sys.contains("32X") ? "Sega 32X" : sys.contains("GENESIS") ? "Sega Genesis" : "Sega Mega Drive";
                String overseas = jis(h, 0x150, 48), domestic = jis(h, 0x120, 48);
                title = !overseas.isEmpty() ? overseas : domestic;
                if (!domestic.isEmpty() && !domestic.equalsIgnoreCase(overseas)) rows.append(row("Japanese title", Html.esc(domestic)));
                String reg = ascii(h, 0x1F0, 3);
                rows.append(row("Serial", Html.esc(ascii(h, 0x180, 14))))
                    .append(row("Released", Html.esc(ascii(h, 0x110, 16))))
                    .append(row("Region", Html.esc(genesisRegion(reg))))
                    .append(row("Controllers", Html.esc(ascii(h, 0x190, 16).replace("J", "3-button ").replace("6", "6-button ").trim())))
                    .append(row("Checksum", String.format(Locale.ROOT, "%04X", ((h[0x18E] & 0xff) << 8) | (h[0x18F] & 0xff))));
                break;
            }
            case SNES: {
                int copier = size > 0 && size % 1024 == 512 ? 512 : 0;
                int best = -1, bestScore = -1;
                byte[] best_h = null;
                for (int base : new int[]{0x7FC0, 0xFFC0, 0x40FFC0}) {
                    byte[] h = src.range(copier + base, 32);
                    if (h.length < 32) continue;
                    int score = 0;
                    int cmp = Cfb.u16(h, 0x1C), sum = Cfb.u16(h, 0x1E);
                    if ((cmp ^ sum) == 0xFFFF) score += 4;
                    int map = h[0x15] & 0xff;
                    if ((map & 0xE0) == 0x20) score += 2;
                    if (printable(h, 0, 21)) score += 2;
                    if (score > bestScore) { bestScore = score; best = base; best_h = h; }
                }
                if (best_h == null || bestScore < 4) throw new IOException("This file doesn't look like a Super Nintendo ROM.");
                byte[] h = best_h;
                title = jis(h, 0, 21);
                console = "Super Nintendo / Super Famicom";
                int map = h[0x15] & 0xff, type = h[0x16] & 0xff, rom = h[0x17] & 0xff, ram = h[0x18] & 0xff;
                String layout = (map & 0x0F) == 0 ? "LoROM" : (map & 0x0F) == 1 ? "HiROM" : (map & 0x0F) == 5 ? "ExHiROM" : (map & 0x0F) == 2 ? "SA-1" : String.format(Locale.ROOT, "%02X", map);
                rows.append(row("Region", snesRegion(h[0x19] & 0xff)))
                    .append(row("Layout", layout + ((map & 0x10) != 0 ? ", fast" : "")))
                    .append(row("Chips", Html.esc(snesChips(type))))
                    .append(row("ROM size", rom > 0 && rom < 16 ? Html.size(1024L << rom) : "Unknown"))
                    .append(row("Save memory", ram == 0 ? "None" : ram < 12 ? Html.size(1024L << ram) : "Unknown"))
                    .append(row("Version", "1." + (h[0x1B] & 0xff)))
                    .append(row("Copier header", copier > 0 ? "Yes (512 bytes)" : "No"));
                break;
            }
            case NDS: {
                byte[] h = src.head(0x180);
                title = ascii(h, 0, 12);
                String code = ascii(h, 0x0C, 4);
                int unit = h[0x12] & 0xff;
                console = unit == 3 ? "Nintendo DSi" : unit == 2 ? "Nintendo DS (with DSi features)" : "Nintendo DS";
                long banner = Cfb.le32(h, 0x68) & 0xffffffffL;
                if (banner > 0) {
                    byte[] b = src.range(banner, 0x840);
                    if (b.length >= 0x440) {
                        String en = utf16(b, 0x340, 0x100), jp = utf16(b, 0x240, 0x100);
                        if (!en.isEmpty()) {
                            String[] lines = en.split("\n");
                            title = lines[0];
                            if (lines.length > 1) rows.append(row("Subtitle", Html.esc(String.join(" \u00b7 ", java.util.Arrays.copyOfRange(lines, 1, lines.length)))));
                        }
                        if (!jp.isEmpty() && !jp.equals(en)) rows.append(row("Japanese title", Html.esc(jp.replace('\n', ' '))));
                        byte[] png = ndsIcon(b);
                        if (png != null) { d.res.put("icon.png", png); icon = "icon.png"; }
                    }
                }
                rows.append(row("Game code", Html.esc(code)))
                    .append(row("Region", code.length() == 4 ? region(code.charAt(3)) : "Unknown"))
                    .append(row("Publisher", Html.esc(publisher(ascii(h, 0x10, 2)))))
                    .append(row("Version", "1." + (h[0x1E] & 0xff)))
                    .append(row("Cartridge size", (h[0x14] & 0xff) < 16 ? Html.size(131072L << (h[0x14] & 0xff)) : "Unknown"));
                break;
            }
            default: throw new IOException("This file type can't be shown.");
        }
        if (title == null || title.trim().isEmpty()) title = src.name.replaceFirst("\\.[^.]+$", "");
        d.subtitle = shortName(kind) + " ROM";
        StringBuilder sb = new StringBuilder("<div class=\"card contact\">");
        if (icon != null) sb.append("<img class=\"avatar pixel\" src=\"").append(Html.resUrl(icon)).append("\" alt=\"\">");
        sb.append("<h3>").append(Html.esc(title.trim())).append("</h3>")
          .append(row("Console", Html.esc(console)))
          .append(rows);
        if (size >= 0) sb.append(row("File size", Html.size(size)));
        sb.append("</div><p class=\"muted center\">Showing what the cartridge header says. Nothing is run.</p>");
        return sb.toString();
    }

    private static String row(String k, String v) { return Formats.row(k, v); }

    private static String shortName(String kind) {
        switch (kind) {
            case NES: return "NES";
            case SNES: return "Super Nintendo";
            case GB: return "Game Boy";
            case GBA: return "Game Boy Advance";
            case N64: return "Nintendo 64";
            case GENESIS: return "Genesis / Mega Drive";
            case NDS: return "Nintendo DS";
            default: return "Game";
        }
    }

    // ---------- Android firmware packages ----------

    /** Android update (OTA) and factory-image ZIPs: what the package says it is for. Null if it isn't one. */
    static String firmware(java.util.Map<String, byte[]> zip, Doc d) {
        byte[] meta = zip.containsKey("META-INF/com/android/metadata") ? zip.get("META-INF/com/android/metadata") : null;
        byte[] info = zip.containsKey("android-info.txt") ? zip.get("android-info.txt") : null;
        if (meta == null && info == null) return null;
        StringBuilder sb = new StringBuilder("<div class=\"card contact\">");
        if (meta != null) {
            java.util.Map<String, String> m = props(new String(meta, StandardCharsets.UTF_8), '=');
            String device = first(m.get("pre-device"), m.get("post-device"));
            String fp = first(m.get("post-build"), "");
            String[] f = fp.split("/");
            String version = f.length >= 3 && f[2].contains(":") ? f[2].substring(f[2].indexOf(':') + 1) : null;
            boolean incremental = m.containsKey("pre-build") || m.containsKey("pre-build-incremental");
            sb.append("<h3>Android ").append(incremental ? "update" : "system image").append(device != null ? " for " + Html.esc(device) : "").append("</h3>");
            if (device != null) sb.append(row("Device", Html.esc(device.replace("|", ", "))));
            if (version != null) sb.append(row("Android version", Html.esc(version)));
            if (m.containsKey("post-security-patch-level")) sb.append(row("Security patch", Html.esc(m.get("post-security-patch-level"))));
            if (m.containsKey("post-build-incremental")) sb.append(row("Build number", Html.esc(m.get("post-build-incremental"))));
            if (!fp.isEmpty()) sb.append(row("Build", Html.esc(fp)));
            String type = m.get("ota-type");
            sb.append(row("Package", Html.esc((incremental ? "Incremental update" + (m.containsKey("pre-build-incremental") ? " from " + m.get("pre-build-incremental") : "") : "Full update")
                + (type != null ? " (" + (type.equals("AB") ? "A/B" : type.toLowerCase(Locale.ROOT)) + ")" : ""))));
            if ("yes".equals(m.get("ota-wipe"))) sb.append(row("Erases data", "Yes"));
            String ts = m.get("post-timestamp");
            if (ts != null) {
                try {
                    java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
                    df.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                    sb.append(row("Built", df.format(new java.util.Date(Long.parseLong(ts.trim()) * 1000))));
                } catch (NumberFormatException ignored) { }
            }
            d.subtitle = "Android update package";
        } else {
            java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
            for (String line : new String(info, StandardCharsets.UTF_8).split("\n")) {
                String t = line.trim().replaceFirst("^require\\s+", "");
                int eq = t.indexOf('=');
                if (eq > 0) m.put(t.substring(0, eq).trim(), t.substring(eq + 1).trim());
            }
            sb.append("<h3>Android factory image").append(m.containsKey("board") ? " for " + Html.esc(m.get("board").replace("|", ", ")) : "").append("</h3>");
            for (java.util.Map.Entry<String, String> e : m.entrySet()) {
                String k = e.getKey().equals("board") ? "Device" : e.getKey().equals("version-bootloader") ? "Bootloader"
                    : e.getKey().equals("version-baseband") ? "Radio" : e.getKey();
                sb.append(row(k, Html.esc(e.getValue().replace("|", ", "))));
            }
            d.subtitle = "Android factory image";
        }
        int n = zip.size();
        d.subtitle += " \u00b7 " + n + (n == 1 ? " file" : " files");
        sb.append("</div><p class=\"muted center\">Showing what the package says. Nothing is installed.</p>");
        return sb.toString();
    }

    private static java.util.Map<String, String> props(String text, char sep) {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        for (String line : text.split("\n")) {
            int i = line.indexOf(sep);
            if (i > 0) m.put(line.substring(0, i).trim(), line.substring(i + 1).trim());
        }
        return m;
    }

    private static String first(String a, String b) { return a != null && !a.isEmpty() ? a : b; }

    // ---------- Helpers ----------

    private static boolean match(byte[] b, int at, int[] sig) {
        if (at + sig.length > b.length) return false;
        for (int i = 0; i < sig.length; i++) if ((b[at + i] & 0xff) != sig[i]) return false;
        return true;
    }

    private static boolean startsAt(byte[] b, int at, String s) {
        if (at + s.length() > b.length) return false;
        for (int i = 0; i < s.length(); i++) if (b[at + i] != s.charAt(i)) return false;
        return true;
    }

    private static boolean printable(byte[] b, int at, int n) {
        for (int i = at; i < at + n && i < b.length; i++) {
            int c = b[i] & 0xff;
            if (c != 0 && (c < 0x20 || c == 0x7F) ) return false;
        }
        return true;
    }

    private static String ascii(byte[] b, int at, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = at; i < at + n && i < b.length; i++) {
            int c = b[i] & 0xff;
            if (c == 0) break;
            s.append(c >= 0x20 && c < 0x7F ? (char) c : ' ');
        }
        return s.toString().trim();
    }

    private static String jis(byte[] b, int at, int n) {
        int len = Math.max(0, Math.min(n, b.length - at));
        String s = new String(b, at, len, Charset.forName("windows-31j"));
        int z = s.indexOf('\0');
        if (z >= 0) s = s.substring(0, z);
        return s.replaceAll("\\s+", " ").trim();
    }

    private static String utf16(byte[] b, int at, int n) {
        String s = new String(b, at, Math.min(n, b.length - at), StandardCharsets.UTF_16LE);
        int z = s.indexOf('\0');
        return (z >= 0 ? s.substring(0, z) : s).trim();
    }

    private static int be32(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    private static byte[] normalizeN64(byte[] h, int magic) {
        byte[] o = h.clone();
        if (magic == 0x12408037) {          // byte-swapped pairs
            for (int i = 0; i + 1 < o.length; i += 2) { byte t = o[i]; o[i] = o[i + 1]; o[i + 1] = t; }
        } else if (magic == 0x80371240) {   // little-endian words (.n64)
            for (int i = 0; i + 3 < o.length; i += 4) {
                byte a = o[i], b = o[i + 1];
                o[i] = o[i + 3]; o[i + 1] = o[i + 2]; o[i + 2] = b; o[i + 3] = a;
            }
        }
        return o;
    }

    private static String region(char c) {
        switch (c) {
            case 'E': return "USA";
            case 'J': return "Japan";
            case 'P': return "Europe";
            case 'D': return "Germany";
            case 'F': return "France";
            case 'I': return "Italy";
            case 'S': return "Spain";
            case 'H': return "Netherlands";
            case 'K': return "Korea";
            case 'U': return "Australia";
            case 'C': return "China";
            case 'A': return "All regions";
            case 'O': return "International";
            case 'X': case 'Y': case 'Z': return "Europe";
            default: return String.valueOf(c);
        }
    }

    private static String snesRegion(int r) {
        String[] n = {"Japan", "North America", "Europe", "Sweden", "Finland", "Denmark", "France", "Netherlands", "Spain",
            "Germany", "Italy", "China", "Indonesia", "Korea", "International", "Canada", "Brazil", "Australia"};
        return r < n.length ? n[r] : "Unknown";
    }

    private static String snesChips(int t) {
        int lo = t & 0x0F, hi = t >> 4;
        String base = lo == 0 ? "ROM" : lo == 1 ? "ROM + RAM" : lo == 2 ? "ROM + RAM + battery" : lo >= 3 ? "ROM + coprocessor" : "ROM";
        if (lo >= 3) {
            String co = hi == 0 ? "DSP" : hi == 1 ? "Super FX" : hi == 2 ? "OBC1" : hi == 3 ? "SA-1" : hi == 4 ? "S-DD1" : hi == 5 ? "S-RTC" : hi == 0xE ? "Super Game Boy / Satellaview" : hi == 0xF ? "Custom chip" : "coprocessor";
            base = "ROM + " + co + (lo == 5 || lo == 6 || lo == 9 || lo == 0xA ? " + battery save" : lo == 4 ? " + RAM" : "");
        }
        return base;
    }

    private static String genesisRegion(String r) {
        StringBuilder s = new StringBuilder();
        if (r.contains("J")) s.append("Japan, ");
        if (r.contains("U")) s.append("Americas, ");
        if (r.contains("E")) s.append("Europe, ");
        if (s.length() == 0) return r.isEmpty() ? "Unknown" : r;
        return s.substring(0, s.length() - 2);
    }

    private static String nesMapper(int m) {
        switch (m) {
            case 0: return " (NROM)";
            case 1: return " (MMC1)";
            case 2: return " (UxROM)";
            case 3: return " (CNROM)";
            case 4: return " (MMC3)";
            case 5: return " (MMC5)";
            case 7: return " (AxROM)";
            case 9: return " (MMC2)";
            case 10: return " (MMC4)";
            case 66: return " (GxROM)";
            default: return "";
        }
    }

    private static String gbCart(int t) {
        switch (t) {
            case 0x00: return "ROM only";
            case 0x01: return "MBC1";
            case 0x02: return "MBC1 + RAM";
            case 0x03: return "MBC1 + RAM + battery";
            case 0x05: return "MBC2";
            case 0x06: return "MBC2 + battery";
            case 0x0F: return "MBC3 + clock + battery";
            case 0x10: return "MBC3 + clock + RAM + battery";
            case 0x11: return "MBC3";
            case 0x12: return "MBC3 + RAM";
            case 0x13: return "MBC3 + RAM + battery";
            case 0x19: return "MBC5";
            case 0x1A: return "MBC5 + RAM";
            case 0x1B: return "MBC5 + RAM + battery";
            case 0x1C: return "MBC5 + rumble";
            case 0x1D: return "MBC5 + rumble + RAM";
            case 0x1E: return "MBC5 + rumble + RAM + battery";
            case 0x20: return "MBC6";
            case 0x22: return "MBC7 + sensor + rumble";
            case 0xFC: return "Pocket Camera";
            case 0xFD: return "Bandai TAMA5";
            case 0xFE: return "HuC3";
            case 0xFF: return "HuC1 + RAM + battery";
            default: return String.format(Locale.ROOT, "Type %02X", t);
        }
    }

    private static String publisher(String code) {
        switch (code) {
            case "01": return "Nintendo";
            case "08": return "Capcom";
            case "13": return "Electronic Arts";
            case "18": return "Hudson Soft";
            case "20": return "Destination Software";
            case "41": return "Ubisoft";
            case "4F": return "Eidos";
            case "51": return "Acclaim";
            case "52": return "Activision";
            case "5G": return "Majesco";
            case "64": return "LucasArts";
            case "69": return "Electronic Arts";
            case "6S": return "TDK Mediactive";
            case "70": return "Infogrames";
            case "78": return "THQ";
            case "7D": return "Vivendi";
            case "8P": return "Sega";
            case "A4": return "Konami";
            case "AF": return "Namco";
            case "B2": return "Bandai";
            case "C8": return "Koei";
            case "E9": return "Natsume";
            case "EB": return "Atlus";
            case "GD": return "Square Enix";
            default: return code.isEmpty() ? "Unknown" : "Code " + code;
        }
    }

    private static String gbaSave(byte[] rom) {
        String[] tags = {"EEPROM_V", "SRAM_V", "SRAM_F_V", "FLASH1M_V", "FLASH512_V", "FLASH_V"};
        String[] names = {"EEPROM", "SRAM", "SRAM", "Flash 128 KB", "Flash 64 KB", "Flash 64 KB"};
        for (int t = 0; t < tags.length; t++) {
            byte[] tag = tags[t].getBytes(StandardCharsets.US_ASCII);
            outer:
            for (int i = 0; i + tag.length <= rom.length; i += 4) {
                for (int j = 0; j < tag.length; j++) if (rom[i + j] != tag[j]) continue outer;
                return names[t];
            }
        }
        return "None found";
    }

    /** The DS banner's 32×32 icon: 4×4 tiles of 8×8 pixels, 4 bits per pixel, 16-colour palette. */
    private static byte[] ndsIcon(byte[] b) {
        int[] pal = new int[16];
        for (int i = 0; i < 16; i++) {
            int c = Cfb.u16(b, 0x220 + i * 2);
            int r = (c & 31) * 255 / 31, g = ((c >> 5) & 31) * 255 / 31, bl = ((c >> 10) & 31) * 255 / 31;
            pal[i] = (i == 0 ? 0 : 0xFF000000) | (r << 16) | (g << 8) | bl;
        }
        int[] px = new int[32 * 32];
        boolean any = false;
        for (int tile = 0; tile < 16; tile++) {
            int tx = (tile % 4) * 8, ty = (tile / 4) * 8;
            for (int i = 0; i < 32; i++) {
                int v = b[0x20 + tile * 32 + i] & 0xff;
                int y = ty + i / 4, x = tx + (i % 4) * 2;
                px[y * 32 + x] = pal[v & 0xF];
                px[y * 32 + x + 1] = pal[v >> 4];
                if (v != 0) any = true;
            }
        }
        return any ? png(px, 32, 32) : null;
    }

    /** A minimal RGBA PNG encoder (no Android graphics needed). */
    static byte[] png(int[] argb, int w, int h) {
        try {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            for (int y = 0; y < h; y++) {
                raw.write(0);
                for (int x = 0; x < w; x++) {
                    int c = argb[y * w + x];
                    raw.write(c >> 16); raw.write(c >> 8); raw.write(c); raw.write(c >>> 24);
                }
            }
            Deflater def = new Deflater();
            def.setInput(raw.toByteArray());
            def.finish();
            ByteArrayOutputStream z = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!def.finished()) z.write(buf, 0, def.deflate(buf));
            def.end();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
            byte[] ihdr = new byte[13];
            put(ihdr, 0, w); put(ihdr, 4, h);
            ihdr[8] = 8; ihdr[9] = 6;
            chunk(out, "IHDR", ihdr);
            chunk(out, "IDAT", z.toByteArray());
            chunk(out, "IEND", new byte[0]);
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private static void put(byte[] b, int o, int v) {
        b[o] = (byte) (v >>> 24); b[o + 1] = (byte) (v >>> 16); b[o + 2] = (byte) (v >>> 8); b[o + 3] = (byte) v;
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        byte[] len = new byte[4];
        put(len, 0, data.length);
        out.write(len);
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        out.write(t);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        put(len, 0, (int) crc.getValue());
        out.write(len);
    }
}
