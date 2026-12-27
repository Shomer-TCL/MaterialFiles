#!/usr/bin/env bash
# Made-up files for the pictures.
set -euo pipefail
pkg=$1
adb shell appops set --uid "$pkg" MANAGE_EXTERNAL_STORAGE allow
adb shell mkdir -p /sdcard/Download/Papers/Letters /sdcard/Download/Papers/Photos
adb shell "echo 'first line of a list' > /sdcard/Download/Papers/list.txt; cp /system/etc/hosts /sdcard/Download/Papers/hosts.pdf; echo x > /sdcard/Download/Papers/song.mp3; echo x > /sdcard/Download/Papers/old.zip"
adb exec-out screencap -p > "$RUNNER_TEMP/photo.png"
adb push "$RUNNER_TEMP/photo.png" /sdcard/Download/Papers/photo.png
