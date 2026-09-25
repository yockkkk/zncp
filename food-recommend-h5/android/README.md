# 智味AI Android 壳（WebView APK）

把已上线的 H5（`https://h5.hynu.site/`）包装成可安装的 Android 应用。

## 一句话架构

**APK 里没有任何 H5 代码**——它只是一个 WebView 壳，打开时加载云端 H5。
因此：

- **后端一行不用改**（H5 走同源 `/api`，`/ws` 由 nginx 剥离 Origin）
- **前端改完重新部署即可生效**，不需要重新发 APK
- **APK 只有 21 KB**（无 AndroidX、无第三方 SDK、无内嵌资源）

## 产物与下载

| 项 | 值 |
|---|---|
| 包名 | `site.hynu.zhiwei`（发布后**冻结**，换包名等于换一个应用） |
| 应用名 | 智味AI |
| 版本 | versionCode 1 / versionName 1.0.0 |
| SDK 范围 | minSdk **26**（Android 8.0）/ targetSdk 30 |
| 权限 | INTERNET、RECORD_AUDIO（语音点餐）、VIBRATE（新单提醒）、WRITE_EXTERNAL_STORAGE（仅 ≤Android 9，拍照写原图） |
| 体积 | 21 KB |
| 下载 | **https://h5.hynu.site/zhiwei.apk** |

## 为什么走「加载远程网址」而不是把 dist 打进 APK

| | 加载远程（本项目采用） | 内嵌 dist |
|---|---|---|
| 是否改后端 | **不用** | **要**——本地加载的 Origin 是 `null`/`appassets.androidplatform.net`，不在 `WebConfig.java:29-33` 的 CORS 白名单里 |
| 前端更新 | 重新部署即可，**无需发版** | 每次都要重新构建 APK |
| 离线可用 | ❌ | ✅ |
| 首屏 | 依赖网络（有兜底错误页，不白屏） | 快 |

比赛现场演示优先「稳定 + 随时可改」，所以选远程。若将来要离线，见文末。

## 壳补齐了哪些 WebView 缺失的能力

浏览器里正常、但在 Android WebView 里**默认不工作**、必须由壳接管的能力：

| 能力 | 不处理会怎样 | 本项目实现 |
|---|---|---|
| **麦克风**（语音点餐） | `getUserMedia` 的 Promise 直接 reject，H5 提示"录音不可用，请改用文字输入" | `onPermissionRequest` 授 `RESOURCE_AUDIO_CAPTURE` + 启动时申请 `RECORD_AUDIO` |
| **文件选择/拍照**（场景照） | ⚠️ `<input type="file">` 被点击时**完全无反应**（连报错都没有） | `onShowFileChooser` + 相册选择 + 相机拍照（用 MediaStore 插入拿 `content://` 输出 URI，**因此不需要 FileProvider / AndroidX**） |
| **振动**（新单/清台提醒） | `navigator.vibrate` 在 WebView 里无效，提醒静默消失 | 注入 JS 把 `navigator.vibrate` 改接到原生 `Vibrator`，**H5 侧零改动** |
| **断网/服务挂掉** | 纯白屏 | 主文档加载失败时加载本地兜底页（深色主题 + "重新加载"按钮） |
| **返回键** | 直接退出应用 | 先退网页历史，退无可退才退出 |

另外继承了同机另一个已成功壳项目的踩坑结论：

- `onReceivedError` 的 **API 23+ 4 参版本必须显式覆写**（框架的 3 参转发是实现细节，不可依赖），否则断网时永远不触发兜底页
- 只对**主文档**失败显示兜底页，子资源失败不管（否则页面会被莫名替换成错误页）
- 权限判定一律用 `checkSelfPermission(String)` 字面量，**绝不用 `Manifest.permission.*` 常量**（构建基准是 API 30 的 `android.jar`，31+ 的常量编译期就不存在）
- 清单里 `configChanges` 必须写全，否则转屏/切换深色模式会重建 Activity = WebView 重载 = 购物车与 Copilot 对话全丢
- 图标只用本工程资源，**绝不引用 `@android:drawable/...`**（框架图标会让 `aapt dump badging` 以退出码 1 结束，构建脚本会误判失败）

## 构建

**不要在本机构建**——需要 Android SDK（`aapt`/`d8`/`zipalign`/`apksigner` + `android.jar`）。
构建在部署机上完成（已装 `/opt/android-sdk`）：

```bash
# 首次：生成签名密钥（只做一次，产物务必备份）
cd /opt/zhiwei/android
bash scripts/init_keystore.sh

# 构建 + 发布到 Web 目录
PUBLISH_DIR=/var/www/h5 bash build_apk.sh
```

参数通过环境变量覆盖：

| 变量 | 默认 | 说明 |
|---|---|---|
| `ZHIWEI_VERSION_CODE` | `1` | **必须 > 已装 APK 的 versionCode**，否则覆盖安装被拒 |
| `ZHIWEI_VERSION_NAME` | `1.0.0` | 展示用版本号 |
| `ZHIWEI_H5_URL` | `https://h5.hynu.site/` | 换 H5 地址只改这个 |
| `ZHIWEI_KEYSTORE` / `ZHIWEI_PASS_FILE` | `/opt/zhiwei/keys/...` | 签名库与口令文件 |
| `ANDROID_JAR` / `BUILD_TOOLS` | `/opt/android-sdk/...` | 工具链路径 |
| `PUBLISH_DIR` | 空 | 非空则复制一份到该目录的 `zhiwei.apk` |
| `KEEP_BUILD` | `0` | `1` 保留 `build/` `gen/` 供排查 |

构建脚本会自己拦下三类事故：
1. **versionCode 未递增** → 直接报错并给出应改成的值
2. **签名证书与已有包不一致** → 报错（换 key 会让覆盖安装被系统拒绝）
3. **清单注入失败**（版本号 / H5 地址被 sed 改坏）→ 报错，避免打出版本号错误的包

**为什么不用 Gradle**：本壳只有 2 个 Java 文件、零第三方依赖。用 Gradle 要额外拉 AGP + Gradle 分发（约 500 MB）并受 AGP↔JDK 版本矩阵约束；`aapt + d8 + apksigner` 直连只需一个 build-tools 目录，**构建 5 秒完成**。

### 升级发布

```bash
ZHIWEI_VERSION_CODE=2 ZHIWEI_VERSION_NAME=1.1.0 PUBLISH_DIR=/var/www/h5 bash build_apk.sh
```

### ⚠️ 密钥必须备份

Android 用「包名 + 签名证书」唯一标识应用。**keystore 丢失 = 已安装的设备永远无法覆盖升级**，只能换包名重发一个新应用（用户数据全丢）。

请把 `/opt/zhiwei/keys/` 备份到仓库之外的安全位置（密码管理器 / 离线介质）。
当前证书指纹：`SHA-256 60:81:79:39:FF:A5:67:E6:1B:33:9E:80:EC:9D:FB:75:C9:72:42:30:5B:F3:72:3B:BB:AF:D2:EE:97:83:FC:6D`

## 安装与排查

### 安装步骤

1. 手机浏览器打开 **https://h5.hynu.site/zhiwei.apk** 下载
   （或把 APK 传到手机后点击安装）
2. MIUI/ColorOS 等会提示「未知来源应用」→ 允许本次安装（或到「设置 → 应用 → 安装未知应用」授权浏览器/文件管理器）
3. 安装完成，桌面出现「智味AI」图标（深绿底 + 白色饭碗笑脸）

### 常见报错与原因

| 报错 | 原因 | 解决 |
|---|---|---|
| **「应用未安装」/ `INSTALL_FAILED_UPDATE_INCOMPATIBLE`** | ① 手机上装的旧包与本包**签名不同**（换过 keystore）② versionCode 未递增 | **先卸载旧版再装**。若你换过 keystore，卸载是唯一出路且会丢应用数据 |
| **「解析包出现问题」** | 下载不完整（APK 被浏览器/网盘截断） | 核对文件大小应为 **21128 字节**；重新下载 |
| **「此应用与你的手机不兼容」** | 手机 Android 版本 < 8.0（本包 minSdk 26） | 换 ≥ Android 8.0 的设备；或告诉我，我把 minSdk 降到 21（需补 PNG 图标） |
| 装上了但**打开是白屏** | 网络不通 / 服务端不可用 | 正常情况下会显示深色兜底页（"连接不上智味AI服务"）。**真白屏**说明是 ROM 级 WebView 异常，请把机型与 Android 版本告诉我 |
| 语音点餐**提示"录音不可用"** | 麦克风权限被拒 | 设置 → 应用 → 智味AI → 权限 → 允许「录音」。**再回到语音页长按一次**（壳会在 `onPermissionRequest` 里重新申请） |
| 拍照**点了没反应** | 理论上不会（已实现 `onShowFileChooser`）；若出现说明该 ROM 缺少系统文件选择器 | 把机型告诉我；也可先用"从相册选择" |
| 服务员端**收不到实时提醒** | WebSocket 未连上 | 检查网络；H5 页面上有实时在线指示点，灰点表示未连上 |

### 首次打开后的自检清单（演示前跑一遍）

1. 打开 App → 应看到深色登录页，**没有浏览器地址栏**
2. 点「顾客演示」→ 选桌 → 进点餐页 → **菜单能上下滑动**
3. 进 AI 配餐 → 输入文字 → 能出推荐
4. 服务员通道（`waiter1`/`123456`）→ 工作台 → **能左右滑动看桌**
5. 语音：长按麦克风 → 系统弹麦克风授权 → 允许 → 松开后出识别文字
   （无麦克风或老设备上应**自动降级为文字输入**，不影响演示）

## 目录结构

```
android/
├── AndroidManifest.xml                     # 包名/组件/权限/主题；H5 地址在此注入
├── build_apk.sh                            # 无 Gradle 构建脚本（aapt→javac→d8→zipalign→apksigner）
├── scripts/init_keystore.sh                # 签名密钥初始化（只跑一次）
├── src/site/hynu/zhiwei/
│   ├── MainActivity.java                   # 壳：WebView + 权限 + 文件选择 + 兜底页
│   └── NativeBridge.java                   # JS 桥：vibrate / reload / getInfo
└── res/
    ├── drawable/ic_launcher_foreground.xml # 矢量图标（饭碗+笑脸，无二进制资源）
    ├── mipmap-anydpi-v26/ic_launcher.xml   # 自适应图标（minSdk 26 故无需 PNG 兜底）
    ├── values/{strings,styles,ic_launcher_background}.xml
    └── xml/network_security_config.xml     # 显式禁止明文流量
```

## 将来若要离线可用

需改两处：
1. 后端 `WebConfig.java:29-33` 的 CORS 白名单加入 `https://appassets.androidplatform.net`
2. H5 改用**绝对接口基址**构建（`npm run build`，`VITE_API_BASE=https://food.hynu.site/api`），
   因为本地加载时相对 `/api` 会指向 appassets 域

然后用 `WebViewAssetLoader`（需要 AndroidX，届时得引入 AndroidX 或改用自写 `ContentProvider`）
把 `dist/` 从 `assets/` 提供出去。

## 验证状态（如实说明）

**已在服务器上验证**：

- 构建成功、签名 v1+v2+v3 全部 `Verifies`、`zipalign` 校验通过
- 包名/版本/应用名/minSdk/targetSdk/权限/图标/meta-data 逐项 `aapt dump` 核对无误
- dex 内含 `MainActivity` / `NativeBridge` / `R`
- 下载链接 `https://h5.hynu.site/zhiwei.apk` 返回 200 / 21128 字节
- H5 侧依赖的线上链路此前已实测：`/` 200、`/api/actuator/health` 401、`/ws` 握手 101

**无法在此验证（需真机）**：

- 实际安装与运行（本环境无 Android 设备/模拟器）
- 真机麦克风授权弹窗与录音效果
- 真机拍照回传
- 各 ROM（MIUI / ColorOS / HarmonyOS）的实际表现差异

以上四项请在演示机上走一遍「首次打开后的自检清单」。
