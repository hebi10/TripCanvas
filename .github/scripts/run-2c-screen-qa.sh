#!/usr/bin/env bash
set -euo pipefail

resolution="${1:?Missing resolution}"
density="${2:?Missing density}"

mkdir -p qa-output/screenshots

adb shell wm size "$resolution"
adb shell wm density "$density"
adb shell settings put system font_scale 1.0

target=com.hebi.tripcanvas.qa.TripCanvas2CScreenshotTest
minimum=27
if [[ "${JEJU_PREVIEW:-false}" == true ]]; then
  target+='#captureJejuJourney'
  minimum=13
fi
ANDROID_QA_OUTPUT_DIR=qa-output bash .github/scripts/run-android-instrumentation.sh \
  "-Pandroid.testInstrumentationRunnerArguments.class=$target"
git rev-parse HEAD > qa-output/source-sha.txt

for screen in 01-summary 02-schedule 03-map 04-bookings 05-live 06-expenses 07-settlement 08-report; do
  test -s "qa-output/screenshots/qa/jeju-$screen.png"
done
for screen in review-01-home review-05-checklist review-07-pending compare-03-schedule compare-07-expenses; do
  test -s "qa-output/screenshots/qa/$screen.png"
done
for screen in 01-backup 02-trips 03-originals 04-excluded 05-exclusion-confirm 06-share 07-moment-actions 08-memo 09-check-files 10-add-file 11-legs; do
  test -s "qa-output/screenshots/qa/tc04-$screen.png"
done

find qa-output -type f -print | sort > qa-output/files.txt
find qa-output/screenshots -type f -name '*.png' -print0 | sort -z | xargs -0 -r sha256sum > qa-output/screenshots-sha256.txt
count=$(find qa-output/screenshots -type f -name '*.png' | wc -l | tr -d ' ')

echo "Screenshot count: $count"
cat qa-output/files.txt

if [ "$count" -lt "$minimum" ]; then
  echo "Missing real Android screen captures: expected at least $minimum, got $count."
  exit 1
fi
