#!/bin/bash
# Runs inside the emulator job: installs the debug app, opens every file in testdata/, takes screenshots.
set -x
PKG=com.anyviewer.app
OUT=results
mkdir -p $OUT
adb install -r app/build/outputs/apk/debug/app-debug.apk
cp app/build/outputs/apk/debug/app-debug.apk testdata/app.apk   # an APK to inspect
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put system screen_off_timeout 1800000
adb shell settings put global hide_error_dialogs 1          # no ANR pop-ups from other apps over our screenshots
adb shell settings put global anr_show_background 0
adb shell getprop ro.build.version.release > $OUT/device.txt
adb shell dumpsys webviewupdate | grep -i "current webview" >> $OUT/device.txt
adb shell wm size >> $OUT/device.txt

for f in testdata/*; do
  n=$(basename "$f")
  adb push "$f" "/data/local/tmp/$n" > /dev/null
  adb shell "run-as $PKG sh -c 'mkdir -p files/test && cp /data/local/tmp/$n files/test/$n'"
done
adb shell "run-as $PKG ls -la files/test" > $OUT/files.txt
adb logcat -c

shot() {
  sleep "${2:-7}"
  # Close any system "isn't responding" dialog (the emulator's launcher sometimes stalls on CI).
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1
  sleep 0.5
  adb exec-out screencap -p > "$OUT/$1.png"
}
open_uri() {
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -d "$1" -n $PKG/.MainActivity
}

adb shell am start -W -n $PKG/.MainActivity
shot 00-home 4

for f in testdata/*; do
  n=$(basename "$f")
  open_uri "content://$PKG.testfiles/$n"
  case "$n" in
    video.*|song.*)
      shot "$n-a" 3
      adb shell dumpsys audio | grep "AudioPlaybackConfiguration" | tail -4 > "$OUT/$n.playing.txt"
      shot "$n-b" 3
      ;;
    *.nef|*.psd|*.epub|*.ipynb|*.apk)
      shot "$n" 11
      ;;
    *)
      shot "$n"
      ;;
  esac
done

# HTML scripts: tap the button twice.
open_uri "content://$PKG.testfiles/buttons.html"
sleep 6
# The web page isn't visible to uiautomator, so tap the button's position (Pixel 6 screen, 1080x2400).
adb shell input tap 255 730
sleep 1
adb shell input tap 255 730
shot buttons.html-tapped 2

# Files inside a ZIP: tap the second row (docs/multi.pdf), then Back to the list.
open_uri "content://$PKG.testfiles/inner.zip"
sleep 6
adb shell input tap 540 660
shot inner-zip-tapped 8
adb shell input keyevent KEYCODE_BACK
shot inner-zip-back 6

# Email attachment: tap the first attachment (the PDF), then Back to the email.
open_uri "content://$PKG.testfiles/meeting.eml"
sleep 6
adb shell input tap 540 872
shot eml-attachment-tapped 8
adb shell input keyevent KEYCODE_BACK
shot eml-back 6

# Leaving the player must stop the sound.
open_uri "content://$PKG.testfiles/song.mp3"
sleep 4
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell dumpsys audio | grep "AudioPlaybackConfiguration" | tail -4 > "$OUT/after-home.txt"

# Multi-page PDF: scroll to later pages; then the same file as a non-seekable stream.
open_uri "content://$PKG.testfiles/multi.pdf"
sleep 6
adb shell input swipe 540 2000 540 400 400
adb shell input swipe 540 2000 540 400 400
shot multi.pdf-scrolled 4
open_uri "content://$PKG.testfiles/pipe/multi.pdf"
shot multi.pdf-stream

# A few files again in dark mode, to check the night colours.
adb shell cmd uimode night yes
for n in sample.xlsx readme.md meeting.eml inner.zip book.epub song.mp3 multi.pdf events.ics; do
  open_uri "content://$PKG.testfiles/$n"
  shot "dark-$n"
done
adb shell cmd uimode night no

# Home screen in dark mode, and tapping "Open file".
adb shell cmd uimode night yes
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity
shot 98-home-dark 4
adb shell cmd uimode night no
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity
sleep 3
adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null
adb shell cat /data/local/tmp/ui.xml > $OUT/home-ui.xml
B=$(grep -o 'text="Open file"[^>]*' $OUT/home-ui.xml | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
echo "Open file button bounds: $B" >> $OUT/device.txt
if [ -n "$B" ]; then
  read x1 y1 x2 y2 <<< "$B"
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
fi
shot 99-open-file-tapped 5

adb logcat -d > $OUT/logcat-full.txt
grep -E "anyViewer|AndroidRuntime|FATAL|PdfRenderer|chromium" $OUT/logcat-full.txt > $OUT/logcat.txt
exit 0
