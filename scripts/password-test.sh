#!/bin/bash
# Android 15 emulator: opening a password-protected PDF with a wrong, then the right password.
set -x
PKG=io.github.clintghosn.viewany
OUT=results/api35
mkdir -p $OUT
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put global hide_error_dialogs 1
adb shell getprop ro.build.version.release > $OUT/device.txt
for n in locked-pw.pdf multi.pdf sample.doc disc.iso; do
  adb push "testdata/$n" "/data/local/tmp/$n" > /dev/null
  adb shell "run-as $PKG sh -c 'mkdir -p files/test && cp /data/local/tmp/$n files/test/$n'"
done
adb logcat -c
shot() { sleep "${2:-6}"; adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1; sleep 0.5; adb exec-out screencap -p > "$OUT/$1.png"; }
dump() { adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml > "$OUT/$1.xml"; }
open_uri() { adb shell am force-stop $PKG; adb shell am start -W -a android.intent.action.VIEW -d "$1" -n $PKG/.MainActivity; }

open_uri "content://$PKG.testfiles/locked-pw.pdf"
shot p1-locked-with-sheet 7
dump p1-sheet            # the sheet itself is kept out of screenshots on purpose; its text shows here
adb shell input text "wrongpass"
adb shell input keyevent KEYCODE_ENTER
shot p2-after-wrong 7
dump p2-sheet
adb shell input text "anyviewer"
adb shell input keyevent KEYCODE_ENTER
shot p3-opened 9
dump p3-opened
shot p3b-opened-later 5
open_uri "content://$PKG.testfiles/multi.pdf"
shot p4-normal-pdf 6
open_uri "content://$PKG.testfiles/sample.doc"
shot p5-doc 6
adb logcat -d > $OUT/logcat-full.txt
exit 0
