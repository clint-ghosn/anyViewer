package io.github.clintghosn.viewany;

/** A short label and seal colour for each kind of file (PDF, XLS, IMG…), used in lists. */
final class Kinds {
    private Kinds() { }

    static String of(Doc d, String ext) {
        if (d.pdf != null) return "PDF";
        if (d.media != null) return d.audio ? "AUD" : "VID";
        if (d.image) return "IMG";
        if (d.archive) return d.res instanceof Iso ? "DISC" : "ZIP";
        return ofExt(ext);
    }

    /** By file extension alone (files inside archives). */
    static String ofExt(String ext) {
        switch (ext) {
            case "pdf": case "ai": return "PDF";
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp": case "heic": case "heif": case "avif":
            case "svg": case "tif": case "tiff": case "psd": case "dng": case "cr2": case "nef": case "arw": return "IMG";
            case "mp4": case "mkv": case "webm": case "mov": case "3gp": case "m4v": return "VID";
            case "mp3": case "m4a": case "aac": case "ogg": case "opus": case "flac": case "wav": case "mid": return "AUD";
            case "zip": case "tar": case "gz": case "tgz": return "ZIP";
            case "doc": case "docx": case "odt": case "rtf": case "md": case "markdown": case "pages": return "DOC";
            case "xls": case "xlsx": case "ods": case "csv": case "tsv": case "numbers": case "sqlite": case "db": return "XLS";
            case "ppt": case "pptx": case "odp": case "key": return "PPT";
            case "epub": return "BOOK";
            case "eml": case "msg": return "MAIL";
            case "iso": case "udf": case "cdr": case "toast": return "DISC";
            case "nes": case "sfc": case "smc": case "gb": case "gbc": case "gba": case "n64": case "z64": case "v64":
            case "gen": case "smd": case "nds": return "ROM";
            case "html": case "htm": case "xhtml": return "WEB";
            case "vcf": return "CARD";
            case "ics": return "CAL";
            case "ttf": case "otf": case "woff": case "woff2": return "FONT";
            case "apk": return "APP";
            case "ipynb": return "NB";
            default: return ext.isEmpty() || ext.length() > 4 ? "FILE" : ext.toUpperCase(java.util.Locale.ROOT);
        }
    }

    static int color(String kind) {
        switch (kind) {
            case "PDF": return 0xFF8B2E1F;
            case "XLS": return 0xFF2F6B3A;
            case "DOC": case "WEB": return 0xFF1F5F8B;
            case "PPT": return 0xFFA8551F;
            case "IMG": return 0xFF7B5A14;
            case "VID": case "AUD": return 0xFF6B3A5A;
            case "ZIP": case "DISC": return 0xFF5A4A6B;
            case "ROM": return 0xFF4A5A2A;
            case "BOOK": return 0xFF3B2A1A;
            case "MAIL": case "CAL": case "CARD": return 0xFF2F5F6B;
            default: return 0xFF5A4A3A;
        }
    }
}
