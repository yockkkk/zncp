#!/usr/bin/env bash
# =============================================================================
# 智味AI Android 壳 —— 无 Gradle 构建脚本
#
# 链路（与同机另一个已成功的壳项目一致，工具链顺序冻结）：
#   aapt 编资源 + 生成 R.java + 打未对齐 apk
#     → javac 编源码（-encoding UTF-8）
#     → d8 class 转 classes.dex（--min-api 21）
#     → aapt add 把 dex 塞进 apk
#     → zipalign 对齐
#     → apksigner 签名（v1+v2+v3）
#
# 为什么不用 Gradle：本壳只有两个 Java 文件、零第三方依赖，用 Gradle 要额外拉
# AGP + Gradle 分发（~500MB）并受 AGP↔JDK 版本矩阵约束；aapt+d8+apksigner 直连
# 只需要 build-tools 一个目录，构建 10 秒内完成，且版本兼容面小得多。
#
# 环境：部署机（Linux，已装 Android SDK）。**开发机没有 SDK，不要在本机跑**。
#   服务器现状：/opt/android-sdk/build-tools/30.0.3/ + /opt/android-sdk/platforms/android-30/android.jar
#
# 用法：
#   cd <脚本所在目录>
#   ./build_apk.sh                    # 用默认口令文件
#   KEEP_BUILD=1 ./build_apk.sh       # 保留 build/ gen/ 供排查
#   PUBLISH_DIR=/var/www/h5 ./build_apk.sh   # 构建后复制到 Web 目录供手机下载
# =============================================================================
set -euo pipefail

cd "$(dirname "$0")"

log() { printf '\n[%s] %s\n' "$(date '+%H:%M:%S')" "$*"; }

# ===== 可改变量 ==============================================================
PKG_NAME="site.hynu.zhiwei"
APP_LABEL="智味AI"
VERSION_CODE="${ZHIWEI_VERSION_CODE:-1}"      # 必须 > 服务器上已装 APK 的 versionCode
VERSION_NAME="${ZHIWEI_VERSION_NAME:-1.0.0}"
H5_URL="${ZHIWEI_H5_URL:-https://h5.hynu.site/}"   # 换 H5 地址就改这里（注入到清单 meta-data）

# ===== 签名 ==================================================================
# 口令从文件读（chmod 600，仅 root）。首次部署时由 scripts/init_keystore.sh 生成。
KEYSTORE_PATH="${ZHIWEI_KEYSTORE:-/opt/zhiwei/keys/zhiwei.keystore}"
KEY_ALIAS="${ZHIWEI_KEY_ALIAS:-zhiwei}"
PASS_FILE="${ZHIWEI_PASS_FILE:-/opt/zhiwei/keys/zhiwei.pass}"

# ===== 工具链 ================================================================
ANDROID_JAR="${ANDROID_JAR:-/opt/android-sdk/platforms/android-30/android.jar}"
BUILD_TOOLS="${BUILD_TOOLS:-/opt/android-sdk/build-tools/30.0.3}"
AAPT="$BUILD_TOOLS/aapt"
D8="$BUILD_TOOLS/d8"
ZIPALIGN="$BUILD_TOOLS/zipalign"
APKSIGNER="$BUILD_TOOLS/apksigner"

# ===== 产物 ==================================================================
OUT_APK="${OUT_APK:-$(pwd)/dist/zhiwei.apk}"
PUBLISH_DIR="${PUBLISH_DIR:-}"                # 非空则构建后复制为 $PUBLISH_DIR/zhiwei.apk

BUILD_DIR="build"
GEN_DIR="gen"
KEEP_BUILD="${KEEP_BUILD:-0}"

# -----------------------------------------------------------------------------
# 0) 前置校验：缺什么立刻报错退出，绝不静默继续
# -----------------------------------------------------------------------------
log "0/9 校验工具链、口令与 versionCode"

for t in "$AAPT" "$D8" "$ZIPALIGN" "$APKSIGNER" "$ANDROID_JAR"; do
  [ -e "$t" ] || { echo "缺少工具链: $t（用 ANDROID_JAR / BUILD_TOOLS 覆盖默认路径）" >&2; exit 1; }
done
command -v javac >/dev/null 2>&1 || { echo "缺少 javac" >&2; exit 1; }

[ -f "$KEYSTORE_PATH" ] || {
  echo "找不到 keystore: $KEYSTORE_PATH" >&2
  echo "先跑 scripts/init_keystore.sh 生成，或用 ZHIWEI_KEYSTORE 指定。" >&2
  exit 1
}
[ -f "$PASS_FILE" ] || { echo "找不到口令文件: $PASS_FILE" >&2; exit 1; }
STORE_PASS="$(cat "$PASS_FILE")"
[ -n "$STORE_PASS" ] || { echo "口令文件为空: $PASS_FILE" >&2; exit 1; }

# versionCode 必须是整数，且**严格大于**已有包 —— 否则手机上覆盖安装会被系统
# 直接拒绝（INSTALL_FAILED_UPDATE_INCOMPATIBLE），只能先卸载（丢登录态）。
case "$VERSION_CODE" in
  ''|*[!0-9]*) echo "VERSION_CODE 必须是整数，当前为 '$VERSION_CODE'" >&2; exit 1 ;;
esac
if [ -f "$OUT_APK" ]; then
  # aapt dump badging 在个别资源引用上会以非 0 退出，所以整段包在 subshell 里 || true 吞掉退出码；
  # 末段用 sed -n '1p' 而不是 head（head 提前退出会让上游吃到 SIGPIPE，pipefail 下误判失败）。
  OLD_VERSION_CODE="$( ( "$AAPT" dump badging "$OUT_APK" 2>/dev/null || true ) \
      | sed -n "s/^package:.*versionCode='\([0-9]*\)'.*/\1/p" | sed -n '1p' )"
  if [ -n "$OLD_VERSION_CODE" ] && [ "$VERSION_CODE" -le "$OLD_VERSION_CODE" ]; then
    echo "versionCode=$VERSION_CODE 不大于已有包的 $OLD_VERSION_CODE，覆盖安装会被系统拒绝。" >&2
    echo "请 export ZHIWEI_VERSION_CODE=$((OLD_VERSION_CODE + 1)) 后重试。" >&2
    exit 1
  fi
  echo "    已有包 versionCode=${OLD_VERSION_CODE:-读不到（跳过递增校验）}，本次 $VERSION_CODE"
fi
echo "    工具链 OK; keystore=$KEYSTORE_PATH alias=$KEY_ALIAS; label=$APP_LABEL"

# -----------------------------------------------------------------------------
# 1) 版本号 / H5 地址注入到 build 副本（绝不动仓库里的源文件）
# -----------------------------------------------------------------------------
log "1/9 注入 versionCode=$VERSION_CODE versionName=$VERSION_NAME h5=$H5_URL"
rm -rf "$BUILD_DIR" "$GEN_DIR"
mkdir -p "$BUILD_DIR" "$GEN_DIR"

sed -e "s/android:versionCode=\"[0-9]*\"/android:versionCode=\"$VERSION_CODE\"/" \
    -e "s/android:versionName=\"[^\"]*\"/android:versionName=\"$VERSION_NAME\"/" \
    -e "s#\(name=\"zhiwei.h5_url\" android:value=\"\)[^\"]*#\1$H5_URL#" \
    AndroidManifest.xml > "$BUILD_DIR/AndroidManifest.xml"

grep -q "android:versionCode=\"$VERSION_CODE\"" "$BUILD_DIR/AndroidManifest.xml" \
  || { echo "注入 versionCode 失败：清单里的 android:versionCode=\"N\" 写法被改动了？" >&2; exit 1; }
grep -q "android:versionName=\"$VERSION_NAME\"" "$BUILD_DIR/AndroidManifest.xml" \
  || { echo "注入 versionName 失败：清单写法被改动了？" >&2; exit 1; }
grep -qF "android:value=\"$H5_URL\"" "$BUILD_DIR/AndroidManifest.xml" \
  || { echo "注入 zhiwei.h5_url 失败：meta-data 那一行写法被改动了？" >&2; exit 1; }

# -----------------------------------------------------------------------------
# 2) aapt：编资源 + 生成 R.java + 打未对齐 apk（先生成 R.java，javac 要用）
# -----------------------------------------------------------------------------
log "2/9 aapt 编资源并生成 R.java"
"$AAPT" package -f -m \
  -M "$BUILD_DIR/AndroidManifest.xml" -S res -I "$ANDROID_JAR" \
  -J "$GEN_DIR" -F "$BUILD_DIR/app.unaligned.apk"
[ -f "$GEN_DIR/site/hynu/zhiwei/R.java" ] \
  || { echo "aapt 未生成 $GEN_DIR/site/hynu/zhiwei/R.java（检查 package 属性与 res/）" >&2; exit 1; }

# -----------------------------------------------------------------------------
# 3) javac：-encoding UTF-8 是硬需求（源码含中文文案），漏了会报编码错
# -----------------------------------------------------------------------------
log "3/9 javac 编译源码（android.jar 作为 bootclasspath）"
mkdir -p "$BUILD_DIR/classes"

# android.jar = API 30，是唯一的编译基准。新版 JDK 若已移除 -bootclasspath，
# 自动降级为只给 -classpath（android.jar 仍在类路径上，符号照样解析）。
# 探测命令必须与下面真实调用**写法一致**（同样带 -source 8 -target 8 -Xlint:-options）：
# JDK 9+ 只在给出 -source/-target 8 时才接受 -bootclasspath，少了这两个开关，
# 探测的判据跟真实编译根本不是一回事。
JAVAC_BOOT_ARGS=(-bootclasspath "$ANDROID_JAR")
if ! javac -source 8 -target 8 -Xlint:-options -bootclasspath "$ANDROID_JAR" -version >/dev/null 2>&1; then
  echo "    提示: 当前 javac 不支持 -bootclasspath，降级为仅 -classpath"
  JAVAC_BOOT_ARGS=()
fi
javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options "${JAVAC_BOOT_ARGS[@]}" \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD_DIR/classes" \
  $(find src gen -name '*.java')

# -----------------------------------------------------------------------------
# 4) d8：class → classes.dex
# -----------------------------------------------------------------------------
log "4/9 d8 转 classes.dex"
"$D8" --lib "$ANDROID_JAR" --min-api 21 --output "$BUILD_DIR" \
  $(find "$BUILD_DIR/classes" -name '*.class')
[ -f "$BUILD_DIR/classes.dex" ] || { echo "d8 未产出 $BUILD_DIR/classes.dex" >&2; exit 1; }

# -----------------------------------------------------------------------------
# 5) 把 dex 塞进 apk（aapt add 必须在 apk 所在目录执行，包内条目名就是 classes.dex）
# -----------------------------------------------------------------------------
log "5/9 把 classes.dex 写入 apk"
( cd "$BUILD_DIR" && "$AAPT" add app.unaligned.apk classes.dex )

# -----------------------------------------------------------------------------
# 6) 对齐
# -----------------------------------------------------------------------------
log "6/9 zipalign -p -f 4 对齐"
if ! "$ZIPALIGN" -p -f 4 "$BUILD_DIR/app.unaligned.apk" "$BUILD_DIR/app.aligned.apk" 2>/dev/null; then
  echo "    提示: 当前 zipalign 不支持 -p（build-tools 35+ 已移除），改用 -f 4"
  "$ZIPALIGN" -f 4 "$BUILD_DIR/app.unaligned.apk" "$BUILD_DIR/app.aligned.apk"
fi

# -----------------------------------------------------------------------------
# 7) 签名 v1+v2+v3（先签临时文件，第 8 步全部校验通过后才替换正式产物）
# -----------------------------------------------------------------------------
log "7/9 apksigner 签名 (v1+v2+v3) -> 临时文件"
SIGNED_APK="$BUILD_DIR/app.signed.apk"
"$APKSIGNER" sign \
  --ks "$KEYSTORE_PATH" --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$STORE_PASS" --key-pass "pass:$STORE_PASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$SIGNED_APK" "$BUILD_DIR/app.aligned.apk"

# -----------------------------------------------------------------------------
# 8) 自检：签名可校验 + 包名/versionCode 核对 + 证书必须与已有包同源
# -----------------------------------------------------------------------------
log "8/9 校验签名、版本与签名证书"
"$APKSIGNER" verify --print-certs "$SIGNED_APK"
"$AAPT" dump badging "$SIGNED_APK" > "$BUILD_DIR/badging.txt" || true
grep -E "^package:" "$BUILD_DIR/badging.txt" \
  || { echo "badging 里没有 package 行，清单可能被改坏" >&2; exit 1; }
grep -Eq "versionCode='$VERSION_CODE'" "$BUILD_DIR/badging.txt" \
  || { echo "打出的包 versionCode 不是注入的 $VERSION_CODE" >&2; exit 1; }
grep -Eq "package: name='$PKG_NAME'" "$BUILD_DIR/badging.txt" \
  || { echo "包名不是 $PKG_NAME" >&2; exit 1; }
grep -q "launchable-activity" "$BUILD_DIR/badging.txt" \
  || echo "    警告: badging 里没有 launchable-activity 行（图标/清单可能有问题，但仍继续）" >&2

if [ -f "$OUT_APK" ]; then
  NEW_CERT="$( "$APKSIGNER" verify --print-certs "$SIGNED_APK" 2>/dev/null \
      | grep -i 'certificate SHA-256 digest' | sed -n '1p' || true )"
  OLD_CERT="$( "$APKSIGNER" verify --print-certs "$OUT_APK" 2>/dev/null \
      | grep -i 'certificate SHA-256 digest' | sed -n '1p' || true )"
  if [ -n "$NEW_CERT" ] && [ -n "$OLD_CERT" ] && [ "$NEW_CERT" != "$OLD_CERT" ]; then
    echo "签名证书与已有包不一致！换 key 会让覆盖安装被系统拒绝（只能卸载重装并丢数据）。" >&2
    echo "  新: $NEW_CERT" >&2
    echo "  旧: $OLD_CERT" >&2
    exit 1
  fi
  [ -n "$OLD_CERT" ] && echo "    签名证书与已有包同源"
fi

# -----------------------------------------------------------------------------
# 9) 原子落盘（先备份旧包）+ 可选发布到 Web 目录
# -----------------------------------------------------------------------------
log "9/9 落盘到 $OUT_APK"
mkdir -p "$(dirname "$OUT_APK")"
if [ -f "$OUT_APK" ]; then
  cp -f "$OUT_APK" "$OUT_APK.bak"
  echo "    旧包已备份: $OUT_APK.bak"
fi
mv -f "$SIGNED_APK" "$OUT_APK"

if [ -n "$PUBLISH_DIR" ]; then
  mkdir -p "$PUBLISH_DIR"
  cp -f "$OUT_APK" "$PUBLISH_DIR/zhiwei.apk"
  echo "    已发布: $PUBLISH_DIR/zhiwei.apk"
fi

if [ "$KEEP_BUILD" = "1" ]; then
  echo "    保留中间产物: ./$GEN_DIR ./$BUILD_DIR"
else
  rm -rf "$GEN_DIR" "$BUILD_DIR"
fi

log "构建完成"
echo "    应用    : $APP_LABEL ($PKG_NAME)"
echo "    version : $VERSION_CODE / $VERSION_NAME"
echo "    H5      : $H5_URL"
echo "    产物    : $OUT_APK"
ls -lh "$OUT_APK"
