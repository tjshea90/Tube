#!/usr/bin/env bash
# Run once in a fresh cloud container (the container is ephemeral): installs the SDK pieces this project needs.
set -e
SM=/opt/android-sdk/cmdline-tools/latest/bin/sdkmanager
[ -d /opt/android-sdk/platforms/android-37.1 ] || yes | $SM "platforms;android-37.1" >/dev/null
echo "SDK ready: $(ls /opt/android-sdk/platforms | tr '\n' ' ')"
