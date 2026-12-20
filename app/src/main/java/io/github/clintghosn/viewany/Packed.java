package io.github.clintghosn.viewany;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The files inside a large container (a disc image, a multi-gigabyte ZIP) that are read only when
 * needed, instead of all at once. Looks like the in-memory map used for small archives.
 */
abstract class Packed extends AbstractMap<String, byte[]> implements Closeable {
    /** Reads bytes at an absolute position of the container. */
    interface Reader { int read(long pos, byte[] b, int off, int len) throws IOException; }

    protected final LinkedHashMap<String, Long> sizes = new LinkedHashMap<>();
    private final Map<String, byte[]> extra = new HashMap<>();
    final java.util.List<Closeable> owned = new java.util.ArrayList<>();
    File tempFile;

    abstract InputStream open(String key) throws IOException;

    long sizeOf(String key) {
        Long s = sizes.get(key);
        return s == null ? (extra.containsKey(key) ? extra.get(key).length : -1) : s;
    }

    @Override public boolean containsKey(Object k) { return sizes.containsKey(k) || extra.containsKey(k); }
    @Override public int size() { return sizes.size(); }
    @Override public Set<String> keySet() { return Collections.unmodifiableSet(sizes.keySet()); }
    @Override public byte[] put(String k, byte[] v) { return extra.put(k, v); }

    @Override
    public byte[] get(Object key) {
        byte[] e = extra.get(key);
        if (e != null) return e;
        Long size = sizes.get(key);
        if (size == null || size > Source.MAX_BYTES) return null;
        try (InputStream in = open((String) key)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(16, Math.min(size, 1 << 26)));
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } catch (IOException ex) {
            return null;
        }
    }

    @Override
    public Set<Entry<String, byte[]>> entrySet() {
        return new AbstractSet<Entry<String, byte[]>>() {
            @Override public int size() { return sizes.size(); }
            @Override public Iterator<Entry<String, byte[]>> iterator() {
                Iterator<String> keys = sizes.keySet().iterator();
                return new Iterator<Entry<String, byte[]>>() {
                    @Override public boolean hasNext() { return keys.hasNext(); }
                    @Override public Entry<String, byte[]> next() {
                        String k = keys.next();
                        return new AbstractMap.SimpleImmutableEntry<String, byte[]>(k, null) {
                            @Override public byte[] getValue() { return get(k); }
                        };
                    }
                };
            }
        };
    }

    @Override
    public void close() {
        for (Closeable c : owned) { try { c.close(); } catch (IOException ignored) { } }
        owned.clear();
        if (tempFile != null) //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
        tempFile = null;
    }

    /** A stream over a list of {offset, length} pieces of the container. */
    static InputStream extents(Reader r, long[][] pieces, long total) {
        return new InputStream() {
            int idx;
            long inPiece, done;
            @Override public int read() throws IOException {
                byte[] one = new byte[1];
                int n = read(one, 0, 1);
                return n <= 0 ? -1 : one[0] & 0xff;
            }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (len == 0) return 0;
                while (idx < pieces.length && inPiece >= pieces[idx][1]) { idx++; inPiece = 0; }
                if (idx >= pieces.length || done >= total) return -1;
                long[] p = pieces[idx];
                int want = (int) Math.min(len, Math.min(p[1] - inPiece, total - done));
                if (p[0] < 0) {   // a hole: zeros
                    java.util.Arrays.fill(b, off, off + want, (byte) 0);
                    inPiece += want; done += want;
                    return want;
                }
                int n = r.read(p[0] + inPiece, b, off, want);
                if (n <= 0) return -1;
                inPiece += n; done += n;
                return n;
            }
            @Override public long skip(long n) throws IOException {
                long left = n;
                while (left > 0 && idx < pieces.length) {
                    long room = pieces[idx][1] - inPiece;
                    long k = Math.min(room, left);
                    inPiece += k; done += k; left -= k;
                    if (inPiece >= pieces[idx][1]) { idx++; inPiece = 0; }
                }
                return n - left;
            }
        };
    }
}
