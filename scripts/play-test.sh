#!/bin/bash
# Android 16 emulator: system bars, back navigation, the minified release build, and the store screenshots.
set -x
PKG=io.github.clintghosn.mreye
OUT=results36
mkdir -p $OUT/store
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put system screen_off_timeout 1800000
adb shell settings put global hide_error_dialogs 1
for s in animator_duration_scale transition_animation_scale window_animation_scale; do adb shell settings put global $s 1; done
adb shell getprop ro.build.version.sdk > $OUT/device.txt
shot() { sleep "${2:-5}"; adb exec-out screencap -p > "$OUT/$1.png"; }
ui_dump() { adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml > /tmp/ui.xml; }
tap_label() { ui_dump; local P; if P=$(python3 scripts/tap.py /tmp/ui.xml "$1"); then adb shell input tap $P; else echo "NOT FOUND: $1" >> $OUT/device.txt; fi; }
where() { echo "$1: $(adb shell dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity' | grep -o '[a-z.]*/[A-Za-z.]*')" >> $OUT/device.txt; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 2; }
push() { adb push "$1" /data/local/tmp/f > /dev/null; adb shell "run-as $PKG sh -c 'mkdir -p files/test && cp /data/local/tmp/f \"files/test/$(basename "$1")\"'"; }
open_file() { adb shell am force-stop $PKG; adb shell "am start -W -a android.intent.action.VIEW -d 'content://$PKG.testfiles/${1// /%20}' -n $PKG/.MainActivity"; }

# ---------- 1. the release build, as Play would ship it (minified) ----------
adb logcat -c
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -W -n $PKG/.MainActivity
shot r1-release-guide 6
tap_label "Skip"
shot r2-release-home 3
for f in "Field guide to clouds.pdf" "Shortbread recipe.docx" "Walking trip budget.xlsx" "Dawn ridge.jpg" "Hiking photos.zip"; do
  adb push "store/samples/$f" "/sdcard/Download/${f// /_}" > /dev/null
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Download/${f// /_}" > /dev/null
done
adb push testdata/sample.ppt /sdcard/Download/sample.ppt; adb push testdata/outlook.msg /sdcard/Download/outlook.msg
adb shell content call --uri content://media/ --method scan_volume --arg external_primary > /dev/null
sleep 5
adb shell content query --uri content://media/external/file --projection _id:_display_name | grep -E "clouds|recipe|budget|ridge|Hiking|sample|outlook" | tee $OUT/media.txt
i=0
while read -r id name; do
  i=$((i+1))
  adb shell am force-stop $PKG < /dev/null
  adb shell am start -W -a android.intent.action.VIEW -d "content://media/external/file/$id" --grant-read-uri-permission -n $PKG/.MainActivity < /dev/null
  shot "r3-release-$i-${name%.*}" 7 < /dev/null
done < <(sed -E 's/.*_id=([0-9]+), _display_name=(.*)/\1 \2/' $OUT/media.txt | tr -d '\r')
adb logcat -d > $OUT/logcat-release.txt
adb uninstall $PKG

# ---------- 2. bars and back, debug build ----------
adb install -r app/build/outputs/apk/debug/app-debug.apk
for f in store/samples/*; do push "$f"; done
for f in multi.pdf photos.zip locked-pw.pdf meeting.eml buttons.html; do push "testdata/$f"; done
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity
sleep 5; tap_label "Skip"
where "home open"
for nav in gestural threebutton; do
  adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.$nav
  sleep 4
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity
  shot b1-$nav-home 5
  tap_label "What files can you view?"
  shot b2-$nav-sheet 3
  back; where "$nav: back closed the sheet"
  open_file "multi.pdf"; shot b3-$nav-pdf 7
  open_file "Dawn ridge.jpg"; shot b4-$nav-photo 6
  adb shell input tap 540 1200; shot b5-$nav-photo-full 3
  back; shot b6-$nav-photo-back 2
  open_file "Evening waltz.mp3"; shot b7-$nav-audio 6
  open_file "Shortbread recipe.docx"; shot b8-$nav-docx 6
done
# back inside the app: zip > folder > photo, then out again; finally leaves the app
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4
tap_label "All files"; shot k0-all-files 2
back; where "back closed All files"
tap_label "PDF files"; sleep 1; back; where "back let go of PDF"
back; where "back from home (should have left the app)"
open_file "Hiking photos.zip"; sleep 6
adb shell input tap 540 513; shot k1-folder 3
back; shot k2-back-to-root 3; where "back from folder to root"
back; where "back from a file opened by another app (should have left)"
# privacy, keyboard, landscape, dark
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4
tap_label "What files can you view?"; sleep 2
adb shell input swipe 540 1900 540 500 200; adb shell input swipe 540 1900 540 500 200; shot k3-sheet-end 2
tap_label "Privacy"; shot k4-privacy 2
back
open_file "locked-pw.pdf"; shot k5-password 7
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; shot k6-landscape-home 6
tap_label "Videos"; shot k6b-landscape-stare 2
open_file "multi.pdf"; sleep 5; adb shell settings put system user_rotation 0; sleep 2; adb shell settings put system user_rotation 1; shot k7-landscape-pdf 4
adb shell settings put system user_rotation 0; sleep 3
adb shell cmd uimode night yes
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; shot k8-dark-home 6
adb shell cmd uimode night no

# ---------- 3. store screenshots: clean status bar, sample files only ----------
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
adb shell pm clear $PKG; for f in store/samples/*; do push "$f"; done
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" > /dev/null; }
demo enter; demo clock -e hhmm 0900; demo battery -e level 100 -e plugged false; demo network -e wifi show -e level 4 -e mobile hide; demo notifications -e visible false
adb shell am start -W -n $PKG/.MainActivity; sleep 5; tap_label "Skip"
for f in "Walking trip budget.xlsx" "Hiking photos.zip" "Shortbread recipe.docx" "Evening waltz.mp3" "Dawn ridge.jpg" "Field guide to clouds.pdf"; do open_file "$f"; sleep 6; done
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; shot store/1-home 6
tap_label "Images"; shot store/2-stare 2
open_file "Field guide to clouds.pdf"; shot store/3-pdf 7
open_file "Shortbread recipe.docx"; shot store/4-document 6
open_file "Walking trip budget.xlsx"; shot store/5-spreadsheet 6
open_file "Dawn ridge.jpg"; shot store/6-picture 6
open_file "Hiking photos.zip"; sleep 5; adb shell input tap 540 513; shot store/7-archive 3
adb shell cmd uimode night yes; open_file "Evening waltz.mp3"; shot store/8-audio-dark 6
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; shot store/9-home-dark 5
adb shell cmd uimode night no; demo exit
adb logcat -d > $OUT/logcat-debug.txt
echo "crashes: $(grep -h -c "Process: $PKG" $OUT/logcat-*.txt | tr '\n' ' ')" >> $OUT/device.txt
exit 0
