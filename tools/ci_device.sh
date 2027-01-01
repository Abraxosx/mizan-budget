#!/bin/bash
# Runs one part of the emulator checks on GitHub Actions: tests, screens, data, modules, smart, together, scan, family, random or profile.
set -e
case "$1" in
  tests)
    adb shell settings put global hide_error_dialogs 1
    adb logcat -c
    timeout 600 ./gradlew :app:connectedDebugAndroidTest --stacktrace || {
      grep -rhA60 '<failure' app/build/outputs/androidTest-results --include=*.xml | head -120 || true
      adb logcat -d | grep -E "ANR in|FATAL EXCEPTION|app.mizan.budget" | tail -60
      exit 1
    } ;;
  screens | data | modules | smart | together | scan | family | upgrade | looks | locked | control | balance | loans | apart | figures | random)
    python3 -u tools/device_tour.py app/build/outputs/apk/release/app-universal-release.apk app/build/device-screenshots "$1" ;;
  profile)
    timeout 1500 ./gradlew :app:generateReleaseBaselineProfile --stacktrace
    tar cz app/schemas app/src/release/generated | base64 -w 4000 | sed 's/^/GEN /' ;;
esac
