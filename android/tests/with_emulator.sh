#!/usr/bin/env bash
# Boots a fresh emulator on a hosted runner, tests the carrier library in it and removes it.
# Usage: MESSAGES_DISPOSABLE_QA=yes android/tests/with_emulator.sh <android version> <test apk>
# It sends and receives SMS, so it refuses to run anywhere else. No real phone and no real network is involved.
# The boot part follows tests/with_emulator.sh in GoreeCloud Spaces.
set -euo pipefail
if [ "${GITHUB_ACTIONS:-}" != true ] || [ "${MESSAGES_DISPOSABLE_QA:-}" != yes ]; then
  echo "Hosted disposable QA opt-in required" >&2
  exit 1
fi
api=$1
apk=$2
package=com.goreecloud.messages.carrier.test
serial=emulator-5554
test -s "$apk"
test -c /dev/kvm
sudo chgrp "$(id -gn)" /dev/kvm
sudo chmod g+rw /dev/kvm
export ANDROID_USER_HOME="$RUNNER_TEMP/messages-android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
printf 'no\n' | avdmanager create avd -n messages -k "system-images;android-$api;default;x86_64" -p "$ANDROID_AVD_HOME/messages.avd"
adb start-server
"$ANDROID_HOME/emulator/emulator" -avd messages -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 2048 > "$RUNNER_TEMP/emulator.log" 2>&1 &
pid=$!
finish() {
  rc=$?
  if [ "$rc" -ne 0 ]; then
    tail -40 "$RUNNER_TEMP/emulator.log" || true
    adb -s "$serial" logcat -d -t 400 '*:W' 2>/dev/null | grep -iE 'goreecloud|sms|role|AndroidRuntime' | tail -80 || true
  fi
  adb -s "$serial" emu kill || true
  kill "$pid" 2>/dev/null || true
}
trap finish EXIT

shell() { adb -s "$serial" shell "$@" | tr -d '\r'; }
wait_for() { # <seconds> <what> <command...>
  local seconds=$1 what=$2; shift 2
  for _ in $(seq 1 "$seconds"); do
    kill -0 "$pid"
    if "$@" >/dev/null 2>&1; then return 0; fi
    sleep 1
  done
  echo "Waited $seconds seconds for: $what" >&2
  return 1
}
booted() { [ "$(shell getprop sys.boot_completed)" = 1 ]; }
in_service() { shell dumpsys telephony.registry | grep -qE 'mServiceState=(0|\{mVoiceRegState=0)'; }
wait_for 300 "the emulator" booted
test "$(shell getprop ro.kernel.qemu)$(shell getprop ro.boot.qemu)" != ""
test "$(shell getprop ro.build.version.sdk)" = "$api"
wait_for 120 "the emulated network" in_service

run() { # <class> [extra arguments]
  local class=$1; shift
  echo "== $class"
  local output
  output=$(shell am instrument -w -e class "com.goreecloud.messages.carrier.$class" "$@" "$package/androidx.test.runner.AndroidJUnitRunner")
  printf '%s\n' "$output"
  grep -qE '^OK \([1-9][0-9]* tests?\)' <<< "$output"
}
has_role() {
  if [ "$api" -ge 29 ]; then shell cmd role get-role-holders android.app.role.SMS | grep -qx "$package"
  else [ "$(shell settings get secure sms_default_application)" = "$package" ]; fi
}

adb -s "$serial" install "$apk"
if [ "$api" -ge 29 ]; then previous=$(shell cmd role get-role-holders android.app.role.SMS); else previous=$(shell settings get secure sms_default_application); fi
if has_role; then echo "The test must not start with the role" >&2; exit 1; fi
run WithoutRoleTest
run StoreTest

if [ "$api" -ge 29 ]; then
  shell cmd role add-role-holder android.app.role.SMS "$package"
else
  # Before Android 10 there is no role. The system dialog does the same three things.
  shell settings put secure sms_default_application "$package"
  for permission in SEND_SMS RECEIVE_SMS READ_SMS READ_PHONE_STATE; do shell pm grant "$package" "android.permission.$permission"; done
  shell appops set "$package" WRITE_SMS allow
fi
wait_for 30 "the SMS role" has_role
run SendTest

echo "== Receiving while the app is not running"
shell am kill "$package"
long=$(printf 'Packing list for the lake %.0s' $(seq 1 11))
long=${long% }
adb -s "$serial" emu sms send 5550177 "See you at noon"
adb -s "$serial" emu sms send 5550177 "$long"
run ReceivedTest -e sender 5550177 -e lengths "15-${#long}"

echo "== A forged message from another app"
forged=$(shell am broadcast -a android.provider.Telephony.SMS_DELIVER -n "$package/com.goreecloud.messages.carrier.SmsReceiver" 2>&1 || true)
printf '%s\n' "$forged"
grep -qiE 'SecurityException|Permission Denial|not allowed' <<< "$forged"

if [ "$api" -ge 30 ]; then
  shell cmd connectivity airplane-mode enable
  sleep 5
  run RadioOffTest
  shell cmd connectivity airplane-mode disable
fi

echo "== The role is taken away"
if [ "$api" -ge 29 ]; then shell cmd role remove-role-holder android.app.role.SMS "$package"; else shell settings put secure sms_default_application "$previous"; shell appops set "$package" WRITE_SMS default; fi
if has_role; then echo "The role is still there" >&2; exit 1; fi
run WithoutRoleTest
echo "Android $api: all passed"
