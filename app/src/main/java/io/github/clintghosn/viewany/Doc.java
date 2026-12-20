package io.github.clintghosn.viewany;

import java.io.Closeable;
import java.util.HashMap;
import java.util.Map;

/** A file turned into one HTML page plus the pictures/pages that page refers to. */
final class Doc implements Closeable {
    String title = "viewAny";
    String subtitle;
    String html = "";
    Map<String, byte[]> res = new HashMap<>();
    PdfPages pdf;
    /** Temporary copies (e.g. a video inside a ZIP) deleted when the file is closed. */
    final java.util.List<java.io.File> tempFiles = new java.util.ArrayList<>();
    /** Audio/video files are played natively instead of shown as a page. */
    android.net.Uri media;
    boolean audio;
    /** JavaScript is switched on only for HTML files and viewAny's own PDF page. */
    boolean scripts;
    /** What the screen shows, for toolbars and the recent list. */
    boolean image, archive, problem;
    /** Archives: the name shown in the breadcrumb and the folder being shown. */
    String archiveName, dir = "";
    /** A card shown above an archive's top folder (disc details, firmware details). */
    String intro;
    /** Text can be searched with Find (pages that are words, not pictures). */
    boolean findable;
    /** A locked PDF: ask for its password as soon as the screen shows. */
    boolean askPassword, wrongPassword;
    int renderWidth = 1440;

    static Doc message(String heading, String escapedText) {
        return problem(heading, escapedText, false);
    }

    /**
     * The "can't open" screen (design C2): a greyed eye, what happened, and two ways forward:
     * another app, or a different file.
     */
    static Doc problem(String heading, String escapedText, boolean locked) {
        return problem(heading, escapedText, locked, null, null);
    }

    /** With {@code firstHref}, a first button (e.g. "Enter password") comes before the usual two. */
    static Doc problem(String heading, String escapedText, boolean locked, String firstHref, String firstLabel) {
        Doc d = new Doc();
        d.problem = true;
        d.html = Html.page("<div class=\"problem\"><div class=\"eye\"><img src=\"/ui/emblem.png\" alt=\"\">"
            + (locked ? "<span class=\"badge\" aria-hidden=\"true\"><svg width=\"24\" height=\"24\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#e9c46a\" stroke-width=\"2\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><rect x=\"5\" y=\"11\" width=\"14\" height=\"9\" rx=\"1.5\"/><path d=\"M8 11V8a4 4 0 0 1 8 0v3\"/></svg></span>" : "")
            + "</div><h1>" + Html.esc(heading) + "</h1><p>" + escapedText + "</p>"
            + (firstHref != null ? "<a class=\"brass\" href=\"" + firstHref + "\">" + Html.esc(firstLabel) + "</a>"
               + "<a class=\"plain\" href=\"/do/openwith\">Open with another app</a>"
               : "<a class=\"brass\" href=\"/do/openwith\">Open with another app</a>")
            + "<a class=\"plain\" href=\"viewany://open\">Choose a different file</a></div>", "");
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
