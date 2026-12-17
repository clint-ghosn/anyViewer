package com.anyviewer.app;

import java.io.Closeable;
import java.util.HashMap;
import java.util.Map;

/** A file turned into one HTML page plus the pictures/pages that page refers to. */
final class Doc implements Closeable {
    String title = "anyViewer";
    String subtitle;
    String html = "";
    Map<String, byte[]> res = new HashMap<>();
    PdfPages pdf;
    /** Temporary copies (e.g. a video inside a ZIP) deleted when the file is closed. */
    final java.util.List<java.io.File> tempFiles = new java.util.ArrayList<>();
    /** Audio/video files are played natively instead of shown as a page. */
    android.net.Uri media;
    boolean audio;
    /** JavaScript is switched on only for HTML files. */
    boolean scripts;
    int renderWidth = 1440;

    static Doc message(String heading, String escapedText) {
        Doc d = new Doc();
        d.html = Html.page("<div class=\"card msg\"><h2><img src=\"/ui/asterisk.png\" alt=\"\">" + Html.esc(heading) + "</h2><p>" + escapedText + "</p></div>", "");
        return d;
    }

    @Override
    public void close() {
        if (pdf != null) pdf.close();
        pdf = null;
        for (java.io.File f : tempFiles) //noinspection ResultOfMethodCallIgnored
            f.delete();
        tempFiles.clear();
    }
}
