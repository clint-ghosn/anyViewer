# Mr. Eye

A small, ad-free Android file viewer. It opens files and shows them; it doesn't edit anything.

- **No ads, no tracking, no permissions.** The app doesn't even ask for internet access.
- **No third-party libraries.** It uses only what's built into Android, so the APK stays tiny.
- Pinch to zoom on everything. Follows your phone's dark mode.

## What it opens

PDF, Office files old and new (Word, Excel, PowerPoint, OpenDocument), EPUB, Markdown, RTF, email (EML, MSG), pictures including PSD and camera RAW, audio and video, web pages with scripts, code and data, archives and disc images, fonts, contacts, calendars, certificates, databases, game ROM and Android app details. The app's "What files can you view?" lists them all.

Word and PowerPoint files show their content (text, headings, lists, tables, pictures), not the exact page layout.

## Get the APK

### Option A: let GitHub build it (no software to install)
1. Create a new repository on github.com and upload this whole folder (keep the `.github` folder).
2. Open the **Actions** tab. The "Build APK" job runs on every push; it takes about 3 minutes.
3. Open the finished run and download **MrEye-apk** under *Artifacts*. Unzip it to get `app-release.apk`.

### Option B: Android Studio
Open this folder in Android Studio, then choose **Build > Build App Bundle(s) / APK(s) > Build APK(s)**.
From the command line: `./gradlew assembleRelease` (needs JDK 17 and the Android SDK).

## Install
1. Copy the APK to your phone and tap it.
2. Allow "Install unknown apps" for your browser or file manager when Android asks.
3. To use it everywhere: open any PDF, choose **Mr. Eye**, then **Always**.

The release APK is signed with a local debug key, which is fine for your own phones. Publishing to the Play Store would need a proper signing key.

## How it works (for adding formats later)
Each file becomes one small HTML page shown in a WebView with JavaScript off. Pictures and PDF pages
are served from memory through a local-only address (`https://viewany.local/`), and every other
request is blocked.

- `DocLoader.java`: detects the file type and handles PDF, images, text, CSV and ZIP.
- `Office.java`: reads Word, Excel, PowerPoint and OpenDocument files (they're ZIPs of XML).
- `PdfPages.java`: Android's built-in PDF renderer, one page at a time.
- `Html.java`: the page template and styles.

To add a new format, add a branch in `DocLoader.load()` that builds `d.html` for it.
