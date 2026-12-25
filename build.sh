#!/usr/bin/env bash
# KSUYU 内核启动器 · 可复现纯 Java 构建（无 Gradle / 无第三方依赖）
# 需要：JDK 11+ 、Android SDK platforms;android-34 与 build-tools;34.0.0
set -euo pipefail

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
test -n "$SDK" || { echo "请设置 ANDROID_HOME"; exit 1; }
# 自动选用镜像里已装的最高 platform 与 build-tools，无需 sdkmanager 联网
AJ="$(ls "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -1)"
BT="$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1)"
BT="${BT%/}"
test -f "$AJ" || { echo "缺少 Android platform"; exit 1; }
test -x "$BT/aapt2" || { echo "缺少 build-tools"; exit 1; }
API="$(basename "$(dirname "$AJ")" | sed 's/android-//')"
echo "[INFO] platform=$API build-tools=$(basename "$BT")"

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT="$ROOT/out"
SRC="$ROOT/src"
rm -rf "$OUT"; mkdir -p "$OUT/compiled" "$OUT/classes" "$OUT/dex" "$OUT/gen"
cd "$OUT"

"$BT/aapt2" compile --dir "$SRC/res" -o compiled/res.zip
"$BT/aapt2" link -o base.apk \
    -I "$AJ" \
    --manifest "$SRC/AndroidManifest.xml" \
    --java gen \
    --min-sdk-version 28 --target-sdk-version "$API" \
    --auto-add-overlay -R compiled/res.zip

# 收集源码 + aapt2 生成的 R.java
find "$SRC" -name '*.java' > sources.txt
find gen -name '*.java' >> sources.txt
javac --release 11 -cp "$AJ" -d classes @sources.txt

"$BT/d8" --lib "$AJ" --min-api 28 --output dex $(find classes -name '*.class')
cp dex/classes.dex .

# 把 dex 放进 APK
"$BT/aapt2" add base.apk classes.dex 2>/dev/null || {
    python3 - "$OUT/base.apk" "$OUT/classes.dex" <<'PY'
import sys, zipfile, shutil
apk, dex = sys.argv[1], sys.argv[2]
tmp = apk + '.tmp'
with zipfile.ZipFile(apk, 'r') as zin, zipfile.ZipFile(tmp, 'w', zipfile.ZIP_DEFLATED) as zout:
    for i in zin.infolist():
        zout.writestr(i, zin.read(i.filename))
    zout.write(dex, 'classes.dex')
shutil.move(tmp, apk)
PY
}

"$BT/zipalign" -f -p 4 base.apk aligned.apk

# 签名密钥：CI 用环境变量给定的固定密钥；本地无密钥时生成一次性密钥并明确提示
KS="${KEYSTORE_FILE:-$OUT/launcher.jks}"
if [ ! -f "$KS" ]; then
    if [ -f "$ROOT/signing/launcher.jks.b64" ]; then
        # 仓库内公开的固定测试密钥：保证每个版本同证书、可直接覆盖安装。
        # 仅用于本工具 App 的发布链一致性，不用于任何安全敏感用途。
        base64 -d "$ROOT/signing/launcher.jks.b64" > "$KS"
        echo "[INFO] 使用仓库固定发布密钥"
    else
        echo "[INFO] 未找到固定密钥，生成一次性本地密钥（覆盖安装会签名冲突）"
        keytool -genkeypair -v -keystore "$KS" \
            -alias launcher -keyalg RSA -keysize 2048 -validity 10000 \
            -storepass "${KEYSTORE_PASS:-launcher123}" -keypass "${KEY_PASS:-launcher123}" \
            -dname "CN=KSUYU Kernel Launcher, OU=Open, O=KSUYU, L=CN, C=CN" >/dev/null 2>&1
    fi
fi
"$BT/apksigner" sign --ks "$KS" \
    --ks-key-alias "${KEY_ALIAS:-launcher}" \
    --ks-pass "pass:${KEYSTORE_PASS:-launcher123}" \
    --key-pass "pass:${KEY_PASS:-launcher123}" \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out KernelLauncher-v1.1.0.apk aligned.apk
"$BT/apksigner" verify --verbose KernelLauncher-v1.1.0.apk
"$BT/aapt2" dump badging KernelLauncher-v1.1.0.apk | head -3
echo "OK -> $OUT/KernelLauncher-v1.1.0.apk"
