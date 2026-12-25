#!/usr/bin/env bash
# KSUYU 内核驱动器 · 本地构建封装
#
# 真正的内核驱动是 kernel/ 源码经 DDK 编译出的 kernelsu.ko（LKM），
# 不是 App。此脚本把 kernel/Makefile 的编译放进官方 DDK 容器，可复现 CI 产物。
#
# 前置：Docker；网络可拉取 ghcr.io/ylarod/ddk-min:<KMI>-<DDK_RELEASE>
# 用法：
#   bash build-driver.sh android12-5.10                 # 单个 KMI（aarch64 + x86_64）
#   bash build-driver.sh all                            # 官方 9 个 KMI 全量
set -euo pipefail

DDK_RELEASE="${DDK_RELEASE:-20261202}"
PACKAGE_NAME="${PACKAGE_NAME:-me.weishu.kernelsu}"
EXPECTED_SIZE="${EXPECTED_SIZE:-0x0351}"
EXPECTED_HASH="${EXPECTED_HASH:-6b5e159bec47c3b9981fa920188f19f9002f7761ff3e0688e889b84d16f861d2}"

KMIS=(android12-5.10 android13-5.10 android13-5.15 android14-5.15 \
      android14-6.1 android15-6.6 android16-6.12 android17-6.18-kg5 android17-6.18-kg6)

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT="$ROOT/out/lkm"
mkdir -p "$OUT"

build_one() {
    local kmi="$1"
    local image="ghcr.io/ylarod/ddk-min:${kmi}-${DDK_RELEASE}"
    echo "==> $kmi  ($image)"
    docker run --rm --privileged -v "$ROOT:/src" -w /src/kernel \
        -e KSU_PACKAGE_NAME="$PACKAGE_NAME" \
        -e KSU_EXPECTED_SIZE="$EXPECTED_SIZE" \
        -e KSU_EXPECTED_HASH="$EXPECTED_HASH" \
        "$image" bash -lc '
            CONFIG_KSU=m CC=clang make \
              KSU_PACKAGE_NAME="$KSU_PACKAGE_NAME" \
              KSU_EXPECTED_SIZE="$KSU_EXPECTED_SIZE" \
              KSU_EXPECTED_HASH="$KSU_EXPECTED_HASH"
            cp kernelsu.ko /src/out/lkm/lkm-aarch64-'"${kmi}"'_kernelsu.ko
            llvm-strip -d /src/out/lkm/lkm-aarch64-'"${kmi}"'_kernelsu.ko
        '
}

if [ "${1:-}" = "all" ]; then
    for k in "${KMIS[@]}"; do build_one "$k"; done
else
    build_one "${1:-android12-5.10}"
fi

echo "==> 产物："
ls -lh "$OUT"
(cd "$OUT" && sha256sum *.ko > SHA256SUMS.txt)
echo "OK：$OUT"
