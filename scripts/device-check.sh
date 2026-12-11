#!/usr/bin/env bash
set -euo pipefail
variant="${1:-preview}"
if [ "$variant" = "preview" ]; then
  task_variant=Preview
  test_package=kr.local.settlement.preview
else
  task_variant=Debug
  test_package=kr.local.settlement
fi
collect_screens() {
  mkdir -p ui-screenshots
  adb pull /sdcard/Android/data/$test_package/files/screenshots ui-screenshots || true
}
# android-emulator-runner shuts the emulator down when this script exits.
trap collect_screens EXIT
gradle --no-daemon "test${task_variant}UnitTest" "lint${task_variant}" "connected${task_variant}AndroidTest"

