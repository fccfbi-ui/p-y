#!/bin/bash
# 音乐剪辑工具构建：aapt2 + javac + d8 + zipalign + apksigner（手工打包）
# 签名 keystore：本地 musiceditor.keystore（不入库；密码经环境变量 KEYSTORE_PASSWORD 传入）
set -e
export LANG=C.UTF-8 LC_ALL=C.UTF-8
cd "$(dirname "$0")"
VERSION_NAME="1.5"
VERSION_CODE=6
TOOLS="${ANDROID_TOOLS:-$HOME/android-tools}"  # 含 jdk/ 与 sdk/build-tools、sdk/platforms，可用环境变量覆盖
export JAVA_HOME="$TOOLS/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$TOOLS/sdk/build-tools/android-14"
AJAR="$TOOLS/sdk/platforms/android-34/android.jar"
OUT="$PWD/build"
SRC="app/src/main/java/com/fbi/musiceditor"
KS_PASS="${KEYSTORE_PASSWORD:?请设置环境变量 KEYSTORE_PASSWORD（签名密码，不写入仓库）}"

echo "== DSP 桌面单测 =="
rm -rf "$OUT/test-classes" && mkdir -p "$OUT/test-classes"
javac -encoding UTF-8 -source 8 -target 8 -d "$OUT/test-classes" \
  $(find app/src/main/java/de -name '*.java') \
  "$SRC/Dsp.java" "$SRC/Wav.java" "$SRC/Features.java" "$SRC/RangeSel.java" "$SRC/PlayState.java" \
  "$SRC/Mp3.java" "$SRC/SaveNames.java" test/DspTest.java 2>&1 | grep -v -i "warning" || true
java -cp "$OUT/test-classes" DspTest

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
  $(find app/src/main/java/de -name '*.java') \
  "$SRC/Dsp.java" "$SRC/Wav.java" "$SRC/Features.java" "$SRC/RangeSel.java" "$SRC/PlayState.java" \
  "$SRC/Mp3.java" "$SRC/SaveNames.java" \
  "$SRC/AudioIO.java" "$SRC/ShareProvider.java" "$SRC/MainActivity.java" \
  2>&1 | grep -v -i "warning" || true
echo "class 文件数: $(find "$OUT/classes" -name '*.class' | wc -l)"
"$BT/d8" --lib "$AJAR" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "== dex 完整性检查 =="
for sym in MainActivity Dsp Wav Features AudioIO ShareProvider \
           processAudio centerExtract bandIsolate timeStretch pitchShift \
           decode encodeM4a extractAudio muxAv trimOrSpeedVideo concatVideos \
           reverseVideo cropVideo albumVideo downloadM3u8 \
           showHome showHistory showSettings openFeature showResults m3u8 \
           RangeSel RangeSelector WaveView waveformPeaks fmtTime parseTime \
           setStart setEnd previewReachedEnd selectorModeOf syncAndValidate \
           PlayState watchdog copyToCache startPlayer retryPlay waveformPeaksFile probeFile \
           hitHandle hitPin dragStartTo dragEndTo auditionStartPos auditionEndPos onDragHandle onDragRelease fmtMs addUnit autoPlayPos fadeError cutMode fadeMs Mp3 SaveNames encode firstFrameInfo saveToPublic resultName uniqueName outFormat mp3Bitrate lame_encode_buffer_int; do
  if strings "$OUT/dex/classes.dex" | grep -q "$sym"; then
    echo "dex contains: $sym OK"
  else
    echo "dex MISSING: $sym"; exit 1
  fi
done

python3 - <<'PYEOF'
import sys
d = open("build/dex/classes.dex", "rb").read()
for w in ["剪切","合成","格式转换","变速变调","伴奏/人声分离","提取乐器声音","音乐翻唱",
          "均衡器","混响","视频裁剪","凡哥专用QQ.115522455","音乐剪辑","处理历史","设置",
          "剪切音乐","试听时间设置为开始","试听时间设置为结束","改动时间自动播放","正常模式","快速模式","高精度","淡入","淡出","已开启","保存","波形","重试播放","导入中","已保存到","Music/音乐剪辑工具","Movies/音乐剪辑工具","保存位置与格式","MP3 码率","打开文件","复制保存路径","jump3r"]:
    if w.encode() in d:
        print("dex contains:", w, "OK")
    else:
        print("dex MISSING:", w); sys.exit(1)
PYEOF

echo "== add dex + zipalign =="
cp "$OUT/app-unsigned.apk" "$OUT/app.apk"
(cd "$OUT/dex" && zip -q "$OUT/app.apk" classes.dex)
"$BT/zipalign" -f 4 "$OUT/app.apk" "$OUT/app-aligned.apk"
"$BT/zipalign" -c 4 "$OUT/app-aligned.apk" && echo "zipalign check OK"

echo "== sign =="
if [ ! -f musiceditor.keystore ]; then
  keytool -genkeypair -keystore musiceditor.keystore -storepass "$KS_PASS" \
    -keypass "$KS_PASS" -alias musiceditor -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Music Editor,O=FBI,C=CN" >/dev/null 2>&1
  echo "已生成新 keystore: musiceditor.keystore"
fi
FINAL="$PWD/音乐剪辑工具v${VERSION_NAME}.apk"
FINAL_EN="$PWD/music-editor-v${VERSION_NAME}.apk"
"$BT/apksigner" sign --ks musiceditor.keystore --ks-pass "pass:$KS_PASS" \
  --key-pass "pass:$KS_PASS" --out "$OUT/signed.apk" "$OUT/app-aligned.apk"
cp "$OUT/signed.apk" "$FINAL"
cp "$OUT/signed.apk" "$FINAL_EN"

echo "== verify =="
"$BT/apksigner" verify --verbose "$FINAL_EN" | head -8
"$BT/aapt2" dump badging "$FINAL_EN" | head -6
echo "-- permissions --"
"$BT/aapt2" dump permissions "$FINAL_EN"
echo "-- permissions end --"
ls -la "$FINAL" "$FINAL_EN"
echo "DONE: $FINAL"
