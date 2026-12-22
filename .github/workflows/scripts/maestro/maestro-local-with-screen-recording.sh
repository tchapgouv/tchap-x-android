#!/bin/sh

#
# Copyright (c) 2025 Element Creations Ltd.
# Copyright 2024 New Vector Ltd.
#
# SPDX-License-Identifier: AGPL-3.0-only.
# Please see LICENSE in the repository root for full details.
#

# :tchap: Adapt Maestro CI workflow for Tchap - Install HARICA TLS RSA Root CA 2021 into emulator system trust store (API 33)
echo "Installing HARICA TLS RSA Root CA 2021 in emulator system trust store..."
HARICA_CERT=".maestro/certs/harica_tls_root_2021_rsa.pem"
HARICA_HASH=$(openssl x509 -inform PEM -subject_hash_old -in "$HARICA_CERT" | head -n 1)
adb root
adb wait-for-device
adb push "$HARICA_CERT" "/data/local/tmp/${HARICA_HASH}.0"
adb shell "rm -rf /data/local/tmp/cacerts && mkdir -p /data/local/tmp/cacerts && cp /system/etc/security/cacerts/* /data/local/tmp/cacerts/ && cp /data/local/tmp/${HARICA_HASH}.0 /data/local/tmp/cacerts/ && mount -t tmpfs tmpfs /system/etc/security/cacerts && cp /data/local/tmp/cacerts/* /system/etc/security/cacerts/ && chown -R root:root /system/etc/security/cacerts && chmod 755 /system/etc/security/cacerts && chmod 644 /system/etc/security/cacerts/* && chcon -R u:object_r:system_file:s0 /system/etc/security/cacerts && rm -rf /data/local/tmp/cacerts /data/local/tmp/${HARICA_HASH}.0 && ls -l /system/etc/security/cacerts/${HARICA_HASH}.0"
adb unroot
adb wait-for-device
adb shell am force-stop com.android.chrome
# :tchap: end

# First we disable the onboarding flow on Chrome, which is a source of issues
# (see https://stackoverflow.com/a/64629745)
echo "Disabling Chrome onboarding flow"
adb shell am set-debug-app --persistent com.android.chrome
adb shell 'echo "chrome --disable-fre --no-default-browser-check --no-first-run" > /data/local/tmp/chrome-command-line'
adb shell am start -n com.android.chrome/com.google.android.apps.chrome.Main

adb install -r $1
# :tchap: Adapt Maestro CI workflow for Tchap - Configure keyboard, French locale and check required env vars
adb shell settings put secure spell_checker_enabled 0
adb shell settings put secure show_ime_with_hard_keyboard 1
if [ -n "$MAESTRO_APP_ID" ]; then
  adb shell cmd locale set-app-locales "$MAESTRO_APP_ID" --locales fr-FR
fi
for var in MAESTRO_APP_ID MAESTRO_APP_NAME MAESTRO_USERNAME MAESTRO_PASSWORD MAESTRO_RECOVERY_KEY MAESTRO_ROOM_NAME MAESTRO_INVITEE1_MXID MAESTRO_INVITEE2_MXID MAESTRO_TOTP_SECRET MAESTRO_SPACE_NAME MAESTRO_SPACE_DESCRIPTION; do
  if [ -z "$(printenv "$var" || true)" ]; then
    echo "WARNING: Environment variable $var is empty or unset (check GitHub Repository Secrets)."
  fi
done
# :tchap: end
echo "Starting the screen recording..."
adb push .github/workflows/scripts/maestro/local-recording.sh /data/local/tmp/
adb shell "chmod +x /data/local/tmp/local-recording.sh"
mkdir -p ~/.maestro/tests
# Start logcat in the background and save the output to a file, use `org.matrix.rust.sdk` tag since the SDK handles the logging
adb logcat 'org.matrix.rust.sdk:D *:S' > ~/.maestro/tests/logcat.txt &
adb shell "/data/local/tmp/local-recording.sh & echo \$! > /data/local/tmp/screenrecord_pid.txt" &
set +e
~/.maestro/bin/maestro test .maestro/allTests.yaml
TEST_STATUS=$?
echo "Test run completed with status $TEST_STATUS"

# Stop the screen recording loop
SCRIPT_PID=$(adb shell "cat /data/local/tmp/screenrecord_pid.txt")
adb shell "kill -2 $SCRIPT_PID"

# Get the PID of the screen recording process
SCREENRECORD_PID=$(adb shell ps | grep screenrecord | awk '{print $2}')
# Wait for the screen recording process to exit
while [ ! -z $SCREENRECORD_PID ]; do
  echo "Waiting for screen recording ($SCREENRECORD_PID) to finish..."
  adb shell "kill -2 $SCREENRECORD_PID"
  sleep 1
  SCREENRECORD_PID=$(adb shell ps | grep screenrecord | awk '{print $2}')
done

adb pull /data/local/tmp/recordings/ ~/.maestro/tests/
exit $TEST_STATUS
