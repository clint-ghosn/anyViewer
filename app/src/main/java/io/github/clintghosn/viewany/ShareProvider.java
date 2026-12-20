package io.github.clintghosn.viewany;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;

/**
 * Hands one file to another app (share, open with) when the file only exists inside viewAny,
 * e.g. a photo inside a ZIP. Read-only; other apps get access to that one link only.
 */
public class ShareProvider extends ContentProvider {
    static String authority(Context c) { return c.getPackageName() + ".share"; }

    /** Writes the bytes to a private share folder and returns a content:// link to them. */
    static Uri publish(Context c, String name, byte[] data) throws IOException {
        File dir = new File(c.getCacheDir(), "share/" + System.nanoTime());
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        File f = new File(dir, safe.isEmpty() ? "file" : safe);
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(data); }
        return new Uri.Builder().scheme("content").authority(authority(c))
                .appendPath(dir.getName()).appendPath(f.getName()).build();
    }

    static String mimeOf(String name) {
        String ext = Html.ext(name);
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
        return m != null ? m : "application/octet-stream";
    }

    private File file(Uri uri) throws FileNotFoundException {
        if (uri.getPathSegments().size() != 2) throw new FileNotFoundException();
        File root = new File(getContext().getCacheDir(), "share");
        File f = new File(new File(root, uri.getPathSegments().get(0)), uri.getPathSegments().get(1));
        try {
            if (!f.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) throw new FileNotFoundException();
        } catch (IOException e) {
            throw new FileNotFoundException();
        }
        if (!f.isFile()) throw new FileNotFoundException();
        return f;
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        try {
            File f = file(uri);
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{f.getName(), f.length()});
            return c;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override public String getType(Uri uri) { return mimeOf(uri.getLastPathSegment()); }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
