package io.github.clintghosn.viewany;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Files the user opened, newest first: name, kind, size, where they stopped, pinned or not, and a small
 * thumbnail. Kept only on the phone (app-private storage). Files inside archives aren't listed.
 */
final class Recents {
    static final int MAX = 60;

    static final class Entry {
        String uri, name, kind, mime;
        long size = -1, opened;
        int page = -1, pages = -1;          // PDFs: where the reader stopped
        long position = -1, duration = -1;  // audio/video: where playback stopped (ms)
        boolean pinned;
        boolean reopenable = true;          // false when another app granted access only while open

        float progress() {
            if (pages > 0 && page >= 0) return Math.min(1f, (page + 1f) / pages);
            if (duration > 0 && position >= 0) return Math.min(1f, (float) position / duration);
            return -1;
        }

        JSONObject json() throws Exception {
            JSONObject o = new JSONObject();
            o.put("uri", uri).put("name", name).put("kind", kind).put("mime", mime == null ? "" : mime)
             .put("size", size).put("opened", opened).put("page", page).put("pages", pages)
             .put("position", position).put("duration", duration).put("pinned", pinned).put("reopenable", reopenable);
            return o;
        }

        static Entry from(JSONObject o) {
            Entry e = new Entry();
            e.uri = o.optString("uri");
            e.name = o.optString("name");
            e.kind = o.optString("kind");
            e.mime = o.optString("mime");
            e.size = o.optLong("size", -1);
            e.opened = o.optLong("opened");
            e.page = o.optInt("page", -1);
            e.pages = o.optInt("pages", -1);
            e.position = o.optLong("position", -1);
            e.duration = o.optLong("duration", -1);
            e.pinned = o.optBoolean("pinned");
            e.reopenable = o.optBoolean("reopenable", true);
            return e;
        }
    }

    private final Context ctx;
    private final SharedPreferences prefs;
    private List<Entry> cache;

    Recents(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        prefs = this.ctx.getSharedPreferences("recents", Context.MODE_PRIVATE);
    }

    synchronized List<Entry> all() {
        if (cache == null) {
            cache = new ArrayList<>();
            try {
                JSONArray a = new JSONArray(prefs.getString("list", "[]"));
                for (int i = 0; i < a.length(); i++) cache.add(Entry.from(a.getJSONObject(i)));
            } catch (Exception ignored) { }
        }
        return new ArrayList<>(cache);
    }

    synchronized Entry find(String uri) {
        for (Entry e : all()) if (e.uri.equals(uri)) return e;
        return null;
    }

    private synchronized void save() {
        try {
            JSONArray a = new JSONArray();
            for (Entry e : cache) a.put(e.json());
            prefs.edit().putString("list", a.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Remembers (or moves to the top) a file just opened. Returns its entry. */
    synchronized Entry opened(Source src, String kind) {
        all();
        String key = src.uri.toString();
        Entry e = null;
        for (Entry x : cache) if (x.uri.equals(key)) { e = x; break; }
        if (e == null) {
            e = new Entry();
            e.uri = key;
        } else cache.remove(e);
        e.name = src.name;
        e.kind = kind;
        e.mime = src.mime;
        if (src.size >= 0) e.size = src.size;
        e.opened = System.currentTimeMillis();
        e.reopenable = canReopen(src.uri);
        cache.add(0, e);
        // Keep pinned files; drop the oldest others beyond MAX.
        int unpinned = 0;
        for (int i = 0; i < cache.size(); i++) {
            if (cache.get(i).pinned) continue;
            if (++unpinned > MAX) { deleteThumb(cache.get(i).uri); cache.remove(i--); }
        }
        save();
        return e;
    }

    /** Keeps lasting read access where the providing app allows it (files picked inside viewAny). */
    private boolean canReopen(Uri uri) {
        if ("file".equals(uri.getScheme())) return true;
        try {
            ctx.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return true;
        } catch (SecurityException e) {
            // Our own test provider, or a grant that lasts only while the file is open.
            return uri.getAuthority() != null && uri.getAuthority().startsWith(ctx.getPackageName());
        }
    }

    synchronized void setPage(String uri, int page, int pages) {
        Entry e = find(uri);
        if (e == null) return;
        e.page = page;
        e.pages = pages;
        save();
    }

    synchronized void setPosition(String uri, long position, long duration) {
        Entry e = find(uri);
        if (e == null) return;
        e.position = position;
        e.duration = duration;
        save();
    }

    synchronized void setPinned(String uri, boolean pinned) {
        Entry e = find(uri);
        if (e == null) return;
        e.pinned = pinned;
        save();
    }

    synchronized void remove(String uri) {
        Entry e = find(uri);
        if (e == null) return;
        cache.remove(e);
        deleteThumb(uri);
        save();
    }

    /** Clears the recent list; pinned files stay. */
    synchronized void clearUnpinned() {
        all();
        for (int i = 0; i < cache.size(); i++) {
            if (!cache.get(i).pinned) { deleteThumb(cache.get(i).uri); cache.remove(i--); }
        }
        save();
    }

    // ---------- Thumbnails ----------

    File thumbFile(String uri) {
        File dir = new File(ctx.getFilesDir(), "thumbs");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, Integer.toHexString(uri.hashCode()) + "-" + Integer.toHexString(uri.length()) + ".jpg");
    }

    void saveThumb(String uri, Bitmap bmp) {
        if (bmp == null) return;
        try (FileOutputStream out = new FileOutputStream(thumbFile(uri))) {
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, out);
        } catch (Exception ignored) { }
    }

    private void deleteThumb(String uri) {
        //noinspection ResultOfMethodCallIgnored
        thumbFile(uri).delete();
    }
}
