#!/usr/bin/env bash
# 内存安全的 Gradle 入口（多个 agent 并行开发时使用）：
# - 全机最多 GW_SLOTS（默认 3）个构建同时进行，其余排队；
# - --no-daemon：构建结束即释放内存，不留常驻 daemon；
# - 跳过 Pikafish 交叉编译（复用 engine-pikafish/build/generated 下已有的 .so；缺失时从主工作区拷贝）。
# 用法：tools/dev/gw.sh :app:compileDebugKotlin   /   tools/dev/gw.sh :app:assembleDebug
set -u
cd "$(git rev-parse --show-toplevel)"
MAIN=/home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee
JNI=engine-pikafish/build/generated/pikafish/jniLibs
if [ ! -f "$JNI/arm64-v8a/libpikafish.so" ] && [ -f "$MAIN/$JNI/arm64-v8a/libpikafish.so" ] && [ "$PWD" != "$MAIN" ]; then
  mkdir -p "$JNI" && cp -r "$MAIN/$JNI/." "$JNI/"
fi
if [ ! -x tools/engine/bin/pikafish ] && [ -x "$MAIN/tools/engine/bin/pikafish" ] && [ "$PWD" != "$MAIN" ]; then
  mkdir -p tools/engine/bin && cp "$MAIN/tools/engine/bin/pikafish" tools/engine/bin/
fi
[ -f local.properties ] || { [ -f "$MAIN/local.properties" ] && cp "$MAIN/local.properties" .; }
SLOTS=${GW_SLOTS:-3}
while true; do
  for i in $(seq 1 "$SLOTS"); do
    exec {fd}>"/tmp/yijie-gradle-slot-$i.lock"
    if flock -n "$fd"; then
      ./gradlew --no-daemon --max-workers=2 \
        -Dorg.gradle.jvmargs="-Xmx3g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8" \
        -Pkotlin.compiler.execution.strategy=in-process \
        -x buildPikafish_arm64_v8a -x buildPikafish_x86_64 "$@"
      rc=$?
      flock -u "$fd"
      exit $rc
    fi
    exec {fd}>&-
  done
  sleep 5
done
