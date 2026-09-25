#!/usr/bin/env bash
# =============================================================================
# 智味AI Android 壳 —— 签名密钥初始化（**只需跑一次**）
#
# 为什么必须妥善保管这个 keystore：
#   Android 用「包名 + 签名证书」唯一标识一个应用。同一包名的升级包必须用**同一把钥匙**
#   签名，否则系统直接拒绝覆盖安装（INSTALL_FAILED_UPDATE_INCOMPATIBLE），
#   用户只能先卸载——卸载会清掉应用数据（登录态、guest openid 全丢）。
#   所以：keystore 丢失 = 从此无法给已装机器升级，只能换包名重发一个新应用。
#
# 用法（在部署机执行）：
#   bash scripts/init_keystore.sh
#
# 产物：
#   /opt/zhiwei/keys/zhiwei.keystore   签名库（有效期 10000 天）
#   /opt/zhiwei/keys/zhiwei.pass       口令（chmod 600，仅 root 可读）
#
# 安全取舍：口令落盘在 600 文件里，是为了让**重复构建可自动化**。
# 更严的做法是口令只走环境变量、不落盘（见同机老友记项目的做法）；
# 本项目是比赛演示用、不发布到应用商店，用 600 文件换"随时能重出包"更划算。
# =============================================================================
set -euo pipefail

KEY_DIR="${ZHIWEI_KEY_DIR:-/opt/zhiwei/keys}"
KEYSTORE="$KEY_DIR/zhiwei.keystore"
PASS_FILE="$KEY_DIR/zhiwei.pass"
ALIAS="zhiwei"
DNAME="CN=ZhiWeiAI, OU=Competition, O=Hynu, L=Hengyang, ST=Hunan, C=CN"

log() { printf '\n[%s] %s\n' "$(date '+%H:%M:%S')" "$*"; }

command -v keytool >/dev/null 2>&1 || { echo "缺少 keytool（装 JRE/JDK 即可）" >&2; exit 1; }

if [ -f "$KEYSTORE" ]; then
  log "已存在 keystore，跳过生成：$KEYSTORE"
  echo "    ⚠️ 绝不要删除或重新生成它——重新生成会让已安装的设备再也无法覆盖升级。"
  echo "    如需查看指纹：keytool -list -v -keystore $KEYSTORE -storepass \$(cat $PASS_FILE)"
  exit 0
fi

log "生成签名密钥"
mkdir -p "$KEY_DIR"
chmod 700 "$KEY_DIR"

# 32 位随机口令（只用 URL 安全字符，避免 apksigner 参数解析出问题）
if command -v openssl >/dev/null 2>&1; then
  PASS="$(openssl rand -base64 24 | tr -d '\n=+/' | cut -c1-32)"
else
  PASS="$(head -c 48 /dev/urandom | od -An -tx1 | tr -d ' \n' | cut -c1-32)"
fi

keytool -genkeypair \
  -keystore "$KEYSTORE" \
  -alias "$ALIAS" \
  -keyalg RSA -keysize 2048 \
  -validity 10000 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "$DNAME" \
  >/dev/null 2>&1

printf '%s' "$PASS" > "$PASS_FILE"
chmod 600 "$PASS_FILE"
chmod 600 "$KEYSTORE"

log "完成"
echo "    keystore : $KEYSTORE"
echo "    口令文件 : $PASS_FILE （600，仅 root）"
echo
keytool -list -v -keystore "$KEYSTORE" -storepass "$PASS" 2>/dev/null \
  | grep -E "别名|Alias|SHA256|有效期|Valid" | sed -n '1,6p'
echo
echo "    ⚠️ 请把 $KEY_DIR 一并备份到仓库之外的安全位置（例如你自己的密码管理器）。"
echo "       keystore 丢失 = 已装设备永远无法覆盖升级。"
