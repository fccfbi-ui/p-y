#!/bin/bash
# 自动跳过构建：aapt2 + javac + d8 + zipalign + apksigner（手工打包，无 Gradle）
#
# 环境变量（必填）：
#   ANDROID_SDK_ROOT  Android SDK 根目录（含 build-tools 与 platforms/android-34）
#   KEYSTORE_PATH     签名 keystore 路径（请勿提交到仓库）
#   KEYSTORE_PASS     keystore 密码
#   KEY_ALIAS         密钥别名
#   KEY_PASS          密钥密码（缺省同 KEYSTORE_PASS）
# 可选：
#   BUILD_TOOLS_VER   build-tools 版本目录名（缺省自动取最新）
set -e
export LANG=C.UTF-8 LC_ALL=C.UTF-8
cd "$(dirname "$0")"
VERSION_NAME="1.2"
VERSION_CODE=3

: "${ANDROID_SDK_ROOT:?请设置 ANDROID_SDK_ROOT}"
: "${KEYSTORE_PATH:?请设置 KEYSTORE_PATH}"
: "${KEYSTORE_PASS:?请设置 KEYSTORE_PASS}"
: "${KEY_ALIAS:?请设置 KEY_ALIAS}"
KEY_PASS="${KEY_PASS:-$KEYSTORE_PASS}"

if [ -z "$BUILD_TOOLS_VER" ]; then
  BUILD_TOOLS_VER="$(ls "$ANDROID_SDK_ROOT/build-tools" | sort -V | tail -1)"
fi
BT="$ANDROID_SDK_ROOT/build-tools/$BUILD_TOOLS_VER"
AJAR="$ANDROID_SDK_ROOT/platforms/android-34/android.jar"
OUT="$PWD/build"
SRC="app/src/main/java/com/fbi/skipad"

echo "== 匹配逻辑测试 =="
rm -rf "$OUT/test-classes" && mkdir -p "$OUT/test-classes"
javac -encoding UTF-8 -source 8 -target 8 -d "$OUT/test-classes" \
  "$SRC/SkipMatcher.java" "$SRC/Rule.java" "$SRC/SettingsLinks.java" \
  test/SkipMatcherTest.java test/RuleTest.java test/SettingsLinksTest.java
java -cp "$OUT/test-classes" SkipMatcherTest
java -cp "$OUT/test-classes" RuleTest
java -cp "$OUT/test-classes" SettingsLinksTest

rm -rf "$OUT/classes" "$OUT/dex" "$OUT/res"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res"

echo "== aapt2 compile/link =="
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res/res.zip"
"$BT/aapt2" link -o "$OUT/app-unsigned.apk" \
  -I "$AJAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  "$OUT/res/res.zip"

echo "== javac + d8 =="
javac -encoding UTF-8 -source 8 -target 8 \
  -cp "$AJAR" \
  -d "$OUT/classes" \
  "$SRC/SkipMatcher.java" "$SRC/Rule.java" "$SRC/SettingsLinks.java" "$SRC/Prefs.java" \
  "$SRC/SkipAdService.java" "$SRC/MainActivity.java" \
  "$SRC/TestAdActivity.java"
"$BT/d8" --lib "$AJAR" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "== add dex + zipalign =="
cp "$OUT/app-unsigned.apk" "$OUT/app.apk"
(cd "$OUT/dex" && zip -q "$OUT/app.apk" classes.dex)
"$BT/zipalign" -f 4 "$OUT/app.apk" "$OUT/app-aligned.apk"
"$BT/zipalign" -c 4 "$OUT/app-aligned.apk" && echo "zipalign check OK"

echo "== sign =="
FINAL="$PWD/skip-ad-v${VERSION_NAME}.apk"
"$BT/apksigner" sign --ks "$KEYSTORE_PATH" --ks-pass "pass:$KEYSTORE_PASS" \
  --ks-key-alias "$KEY_ALIAS" --key-pass "pass:$KEY_PASS" \
  --out "$FINAL" "$OUT/app-aligned.apk"

echo "== verify =="
"$BT/apksigner" verify --verbose "$FINAL" | head -8
"$BT/aapt2" dump badging "$FINAL" | head -6
echo "-- permissions (应只有包名一行，零权限) --"
"$BT/aapt2" dump permissions "$FINAL"
echo "-- permissions end --"
ls -la "$FINAL"
echo "DONE: $FINAL"
