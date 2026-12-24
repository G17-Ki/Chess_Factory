#!/usr/bin/env bash
# 从仓库内置 Pikafish 源码（engine-pikafish/src/main/cpp）以 CMake 构建宿主机引擎，
# 供 engine-uci 集成测试与 tools/data_pipeline 使用。输出：tools/engine/bin/pikafish
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SRC="$ROOT/engine-pikafish/src/main/cpp"
WORK="$ROOT/build/host-pikafish"
OUT="$ROOT/tools/engine/bin"
CMAKE="${CMAKE:-$(command -v cmake || echo "${ANDROID_HOME:-$HOME/Android/Sdk}/cmake/3.22.1/bin/cmake")}"
NINJA_DIR="$(dirname "$CMAKE")"
export PATH="$NINJA_DIR:$PATH"
ARCH="${PIKAFISH_ARCH:-}"
if [[ -z "$ARCH" ]]; then
  case "$(uname -m)" in
    x86_64) if grep -q avx2 /proc/cpuinfo 2>/dev/null && grep -q bmi2 /proc/cpuinfo 2>/dev/null; then ARCH=host-avx2; else ARCH=x86_64; fi ;;
    aarch64|arm64) ARCH=host-arm64 ;;
    *) ARCH=generic ;;
  esac
fi
mkdir -p "$WORK" "$OUT"
"$CMAKE" -S "$SRC" -B "$WORK" -G Ninja -DCMAKE_BUILD_TYPE=Release -DPF_ARCH="$ARCH" >/dev/null
"$CMAKE" --build "$WORK" -j"$(nproc 2>/dev/null || echo 4)" >/dev/null
cp "$WORK/pikafish" "$OUT/pikafish.tmp" && mv -f "$OUT/pikafish.tmp" "$OUT/pikafish"
echo "$OUT/pikafish ($ARCH)"
