#!/usr/bin/env bash
# 独占使用已连接的真机（多个 agent 共享一台手机时互斥）：tools/dev/device.sh <命令...>
# 例：tools/dev/device.sh bash -c 'adb install -r app/build/outputs/apk/debug/app-debug.apk && adb shell am start -n com.yijie.xiangqi/.MainActivity'
export PATH="$HOME/Android/Sdk/platform-tools:$PATH"
exec flock /tmp/yijie-device.lock "$@"
