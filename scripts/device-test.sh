#!/bin/bash
# Runs inside the emulator job: installs the debug app, opens every file in testdata/, takes screenshots.
set -x
PKG=io.github.clintghosn.mreye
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
# Mr. Eye's animations follow the system setting; the CI emulator switches them off, so switch them on.
adb shell settings put global animator_duration_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global window_animation_scale 1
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
ui_dump() { adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml > /tmp/ui.xml; }
tap_label() {
  ui_dump
  local P
  if P=$(python3 scripts/tap.py /tmp/ui.xml "$1"); then adb shell input tap $P; else echo "NOT FOUND: $1" >> $OUT/device.txt; fi
}
hold_label() {
  ui_dump
  local P
  if P=$(python3 scripts/tap.py /tmp/ui.xml "$1"); then
    read hx hy <<< "$P"
    adb shell input swipe $hx $hy $hx $hy 900
  else echo "NOT FOUND (hold): $1" >> $OUT/device.txt; fi
}
open_uri() {
  adb shell am force-stop $PKG
  adb shell am start -W -a android.intent.action.VIEW -d "$1" -n $PKG/.MainActivity
}

burst() { for i in 1 2 3 4 5 6; do adb exec-out screencap -p > "$OUT/$1-$i.png"; done; }

# First ever open is a file from another app: the file, and no guide.
adb shell am start -a android.intent.action.VIEW -d "content://$PKG.testfiles/multi.pdf" -n $PKG/.MainActivity
shot 00-first-open-from-app 7
adb shell input keyevent KEYCODE_BACK
sleep 2
# First time opened directly: the guide, three steps.
adb shell am start -W -n $PKG/.MainActivity
shot 00-guide-1 4
tap_label "Next"
shot 00-guide-2 2
tap_label "Next"
shot 00-guide-3a 1
shot 00-guide-3b 1
tap_label "Got it"
shot 00-home 3
# Mr. Eye: pick a kind and he stares at it; tap it again and he lets go.
tap_label "PDF files"
shot 01-stare-pdf 2
tap_label "Office files"
shot 02-stare-office 2
tap_label "Office files"
shot 03-let-go 2
# The "..." turns the ring a step at a time: more kinds come out of it.
tap_label "More kinds of file"
sleep 1
tap_label "More kinds of file"
shot 04-ring-turned 2
tap_label "Certificates"
shot 04b-stare-certificates 2
tap_label "Certificates"
# Dragging turns it too: up the right side, anticlockwise.
adb shell input swipe 980 1500 980 760 600
shot 04c-ring-dragged 3
# The "What files can you view?" sheet, top and bottom (the home screen is still empty here).
tap_label "What files can you view?"
shot 34-formats-sheet 3
adb shell input swipe 540 2000 540 700 300
shot 35-formats-sheet-end 2
adb shell input keyevent KEYCODE_BACK
sleep 1

# Opened from another app: the eye opens, looks at you, the camera dives through the pupil (frames).
adb shell am force-stop $PKG
adb shell am start -a android.intent.action.VIEW -d "content://$PKG.testfiles/multi.pdf" -n $PKG/.MainActivity
burst 05-opening-cold
adb shell "screenrecord --time-limit 6 /sdcard/open-warm.mp4" &
REC2=$!
sleep 1
adb shell am start -a android.intent.action.VIEW -d "content://$PKG.testfiles/readme.md" -n $PKG/.MainActivity
wait $REC2
adb pull /sdcard/open-warm.mp4 "$OUT/opening-from-app.mp4" > /dev/null
shot 05-opening-cold-done 3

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


# ================= New design: recents, PDF tools, archives, photos, find, errors, loading =================
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity
shot 10-home-recents 4
# Select a recent file (he stares at it, the card shows it), Back lets go.
tap_label "song.mp3*"
shot 10c-recent-selected 2
adb shell input keyevent KEYCODE_BACK
shot 10d-recent-let-go 2
# Select it again and tap the eye: it opens, with the opening animation from the home screen's eye.
tap_label "song.mp3*"
sleep 1
tap_label "*song.mp3"
sleep 0.2
burst 10e-opening-warm
# Back is ignored while it plays.
adb shell input keyevent KEYCODE_BACK
shot 10f-opened 3
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell am start -W -n $PKG/.MainActivity
sleep 2
tap_label "All files"
shot 11-all-files 3
hold_label "multi.pdf"
shot 12-recent-menu 2
tap_label "Pin to home"
shot 13-home-pinned 3
tap_label "multi.pdf"
shot 14-pdf-tools 6
tap_label "Go to"
sleep 2
adb shell input text 3
tap_label "Go"
shot 15-pdf-page3 4
tap_label "Pages"
shot 16-pdf-grid 5
adb shell input keyevent KEYCODE_BACK
shot 17-pdf-back-from-grid 4
tap_label "Details"
shot 18-pdf-details 3
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
sleep 2
tap_label "All files"
sleep 1
tap_label "multi.pdf"
shot 19-pdf-resumed 5

open_uri "content://$PKG.testfiles/photos.zip"
shot 20-zip-root 6
adb shell input tap 540 438
shot 21-zip-day1 5
adb shell input tap 194 614
shot 22-photo-1 5
tap_label "Next picture"
shot 23-photo-2 4
adb shell input tap 540 1200
shot 24-photo-immersive 3
adb shell input tap 540 1200
shot 25-photo-controls-back 3
adb shell input keyevent KEYCODE_BACK
shot 26-zip-back-to-day1 5
adb shell input keyevent KEYCODE_BACK
shot 27-zip-back-to-root 4
adb shell input tap 984 921
shot 28-zip-file-menu 3
adb shell input keyevent KEYCODE_BACK

open_uri "content://$PKG.testfiles/sample.docx"
sleep 6
tap_label "Find"
sleep 1
adb shell input text "bold"
shot 30-find-docx 3

open_uri "content://$PKG.testfiles/locked.pdf"
shot 31-locked-pdf 6

adb shell am force-stop $PKG
# A 120 MB file read through a slow stream, recorded on video so the loading screen can be checked.
adb shell "run-as $PKG sh -c 'cd files/test && for i in 1 2 3 4 5 6 7 8 9 10 11 12; do cat space.nef; done > big.nef'"
adb shell am force-stop $PKG
adb shell "screenrecord --time-limit 12 /sdcard/loading.mp4" &
REC=$!
sleep 1
adb shell am start -a android.intent.action.VIEW -d "content://$PKG.testfiles/pipe/big.nef" -n $PKG/.MainActivity
wait $REC
adb pull /sdcard/loading.mp4 "$OUT/loading.mp4" > /dev/null
shot 33-loaded-nef 2

# ================= v1.3: disc images, big ZIPs, Outlook, firmware =================
# Disc image through a non-seekable stream (copied to a temporary file first).
open_uri "content://$PKG.testfiles/pipe/disc.iso"
shot 40-iso-pipe 7
open_uri "content://$PKG.testfiles/disc.iso"
shot 41-iso-root 6
adb shell input tap 540 1158
shot 41b-iso-documents 5
adb shell input keyevent KEYCODE_BACK
shot 41c-iso-back 4
# A ZIP too big for memory (170 MB), read piece by piece.
python3 - <<'PY'
import zipfile, os
with zipfile.ZipFile('/tmp/big.zip', 'w', zipfile.ZIP_STORED) as z:
    z.write('testdata/readme.md', 'readme.md')
    z.write('testdata/photo.jpg', 'pictures/photo.jpg')
    z.writestr('data/filler.bin', os.urandom(170 * 1024 * 1024))
PY
adb push /tmp/big.zip /data/local/tmp/big.zip > /dev/null
adb shell "run-as $PKG sh -c 'cp /data/local/tmp/big.zip files/test/big.zip'"
open_uri "content://$PKG.testfiles/big.zip"
shot 42-big-zip 12
open_uri "content://$PKG.testfiles/pipe/big.zip"
shot 43-big-zip-pipe 20
adb shell "run-as $PKG sh -c 'ls -la cache'" > $OUT/cache-after-bigzip.txt
open_uri "content://$PKG.testfiles/outlook.msg"
shot 44-msg 6
adb shell input tap 540 888
shot 44b-msg-attached-email 7
adb shell input keyevent KEYCODE_BACK
shot 44c-msg-back 5
open_uri "content://$PKG.testfiles/locked-pw.pdf"
shot 45-locked-pw-api34 6

# A few files again in dark mode, to check the night colours.
adb shell cmd uimode night yes
for n in sample.xlsx readme.md meeting.eml inner.zip book.epub song.mp3 multi.pdf events.ics sample.doc homebrew.nds disc.iso; do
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
B=$(grep -o 'content-desc="Open a file"[^>]*' $OUT/home-ui.xml | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
echo "Open file button bounds: $B" >> $OUT/device.txt
if [ -n "$B" ]; then
  read x1 y1 x2 y2 <<< "$B"
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
fi
shot 99-open-file-tapped 5

adb logcat -d > $OUT/logcat-full.txt
grep -E "MrEye|AndroidRuntime|FATAL|PdfRenderer|chromium" $OUT/logcat-full.txt > $OUT/logcat.txt
exit 0
