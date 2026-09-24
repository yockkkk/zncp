package site.hynu.zhiwei;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

/**
 * 智味AI Android 壳（无 Gradle / 无 AndroidX，只用 android.jar API 30 的框架 API）。
 *
 * 职责：
 *   1. 全屏硬件加速 WebView 承载云端 H5（https://h5.hynu.site/），壳**不内嵌** H5；
 *   2. 放行麦克风（H5 语音点餐链路）：onPermissionRequest + 运行时 RECORD_AUDIO；
 *   3. 放行文件选择/拍照（H5 场景照链路）：onShowFileChooser —— **WebView 默认没有这个回调，
 *      不实现的话 <input type="file"> 点击完全无反应**；
 *   4. 注入 JS 桥 window.ZhiweiNative（振动）：Android WebView 的 navigator.vibrate 不可用，
 *      由桥接补齐，H5 侧零改动；
 *   5. 主文档加载失败时显示本地兜底错误页（绝不白屏）；
 *   6. 返回键先退网页历史。
 *
 * 设计参考了同机上已成功构建的另一个 WebView 壳项目（老友记/康乐），继承了其踩坑结论：
 *   - onReceivedError 的 API23+ 4 参版本必须**显式覆写**（框架的 3 参转发是实现细节，不可依赖）；
 *   - 只对**主文档**失败显示兜底页，子资源失败不管（否则页面会被莫名替换成错误页）；
 *   - 权限判定一律用 checkSelfPermission(String)，绝不用 Manifest.permission.* 常量
 *     （构建基准是 API 30 的 android.jar，31+ 的常量符号不存在）；
 *   - 清单里 configChanges 必须写全，否则转屏重建 Activity = WebView 重载 = 现场状态全丢。
 */
public class MainActivity extends Activity {

    /* ===== 常量 ===== */

    /** 兜底 H5 地址；清单 meta-data 里配了就用清单的。 */
    public static final String DEFAULT_H5_URL = "https://h5.hynu.site/";
    /** 清单 meta-data 键名（build_apk.sh 用 sed 注入真实地址）。 */
    public static final String META_H5_URL = "zhiwei.h5_url";

    /** JS 桥注入名，H5 侧通过 window.ZhiweiNative 访问。 */
    private static final String JS_INTERFACE_NAME = "ZhiweiNative";

    /** 运行时权限请求码。 */
    public static final int RC_AUDIO = 2001;
    public static final int RC_STORAGE = 2002;

    /** 文件选择器请求码。 */
    private static final int RC_FILE_CHOOSER = 2003;

    /** 打开相机拍场景照时的临时输出 URI。 */
    private Uri mCaptureOutputUri;

    /** 记住"是否已申请过某权限"，用于区分「从未申请」与「已被永久拒绝」。 */
    private static final String PREF_NAME = "zhiwei_shell";
    private static final String PREF_ASKED_AUDIO = "asked_record_audio";

    /* ===== 实例状态 ===== */

    private WebView mWebView;

    /** 文件选择回调。onShowFileChooser 与 onActivityResult 之间传递；必须恰好回调一次。 */
    private ValueCallback<Uri[]> mFilePathCallback;

    /**
     * 被挂起的麦克风权限请求。
     *
     * 为什么要有它：H5 长按录音时 WebView 会抛来一个 PermissionRequest，如果此刻运行时权限还没给，
     * 传统做法是"先 requestPermissions 再立刻 deny"，代价是 **H5 的 getUserMedia 当场 reject，
     * 用户必须先看到一次失败、再长按第二次才能录上**（老壳项目就是这么做的）。
     * 这里改为把权限请求挂起，等 onRequestPermissionsResult 回来再决定 grant / deny ——
     * 用户点"允许"后**第一次长按就能直接开始录音**。
     *
     * 风险：WebView 侧可能自行取消这个请求（用户迟迟不点），此时会走 onPermissionRequestCanceled。
     */
    private PermissionRequest mPendingAudioRequest;

    /** 是否已 loadUrl 过 H5 主地址（决定 loadH5 走 loadUrl 还是 reload）。 */
    private boolean mH5EverLoaded;

    /** 当前是否停在兜底错误页上（此时 loadH5 必须重新 loadUrl，不能 reload）。 */
    private boolean mOfflineShown;

    // =========================================================================
    // 生命周期
    // =========================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 真机调试：允许电脑 Chrome 通过 chrome://inspect 检查壳内 WebView
        // （手机开 USB 调试 + 数据线连接即可，无需 Android SDK）。
        // ⚠️ 若将来正式对外发布，建议按 release/debug 区分开关。
        WebView.setWebContentsDebuggingEnabled(true);

        // 1) WebView：先配置再注入桥，注入必须在 loadUrl 之前
        mWebView = new WebView(this);
        mWebView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        configureWebView();
        mWebView.addJavascriptInterface(new NativeBridge(this), JS_INTERFACE_NAME);

        // 2) 客户端
        mWebView.setWebViewClient(new ZhiweiWebViewClient());
        mWebView.setWebChromeClient(new ZhiweiChromeClient());

        // 3) Cookie：H5 的登录态依赖它（双令牌 + guest openid 存在 localStorage，Cookie 兜底）
        try {
            CookieManager.getInstance().setAcceptCookie(true);
            CookieManager.getInstance().setAcceptThirdPartyCookies(mWebView, true);
        } catch (Throwable t) {
            // 个别 ROM 上 CookieManager 可能不可用，不影响主链路
        }

        setContentView(mWebView);

        // 4) 载入 H5
        //
        // ⚠️ 这里**刻意不预申请麦克风权限**（老壳项目是在 onCreate 里申请的）。
        // 原因：一进应用就弹权限框，用户很容易顺手点掉（尤其是演示时），
        // 而一旦被拒，「长按录音」就会一直失败且不再弹窗，表现为"录音完全不成功"。
        // 改为等 H5 真正要录音时（onPermissionRequest）再申请，用户点"允许"的语境最清楚。
        loadH5();
    }

    /**
     * 运行时权限结果：把挂起的 WebView 权限请求兑现。
     * 这是"第一次长按就能录上"的关键一步。
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != RC_AUDIO) return;

        markAudioAsked();
        boolean granted = grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;

        PermissionRequest pr = mPendingAudioRequest;
        mPendingAudioRequest = null;
        if (pr != null) {
            try {
                if (granted) {
                    pr.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                } else {
                    pr.deny();
                }
            } catch (Throwable t) {
                // 请求可能已被 WebView 取消，忽略
            }
        }

        if (!granted) {
            // 区分「本次拒绝（下次还会弹）」与「已永久拒绝（不再弹）」——
            // 后者只能引导用户去系统设置里手动开，否则他会反复长按都没反应。
            boolean permanentlyDenied = Build.VERSION.SDK_INT >= 23
                    && !shouldShowRequestPermissionRationale("android.permission.RECORD_AUDIO");
            if (permanentlyDenied) {
                toast("麦克风权限已被拒绝，请在系统设置中允许「录音」后重试");
                openAppSettings();
            } else {
                toast("需要麦克风权限才能语音点餐，可改用文字输入");
            }
        }
    }

    /** 是否已申请过一次麦克风权限（用于区分「从未申请」和「已永久拒绝」）。 */
    private boolean hasAskedAudio() {
        try {
            return getSharedPreferences(PREF_NAME, MODE_PRIVATE).getBoolean(PREF_ASKED_AUDIO, false);
        } catch (Throwable t) {
            return false;
        }
    }

    private void markAudioAsked() {
        try {
            getSharedPreferences(PREF_NAME, MODE_PRIVATE).edit().putBoolean(PREF_ASKED_AUDIO, true).apply();
        } catch (Throwable t) {
            // 记不住也不影响主流程
        }
    }

    /** 跳到本应用的系统设置页（权限被永久拒绝时的唯一出路）。 */
    private void openAppSettings() {
        try {
            Intent i = new Intent("android.settings.APPLICATION_DETAILS_SETTINGS");
            i.setData(Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            // 个别 ROM 没有这个页面，忽略
        }
    }

    /** 挂起一个待兑现的麦克风权限请求（供内嵌 ChromeClient 调用）。 */
    private void holdAudioRequest(PermissionRequest request) {
        // 若已有挂起的旧请求，先拒掉，避免泄漏
        PermissionRequest old = mPendingAudioRequest;
        if (old != null && old != request) {
            try {
                old.deny();
            } catch (Throwable t) {
                // 已失效
            }
        }
        mPendingAudioRequest = request;
    }

    /** 取出并清空挂起的麦克风权限请求。 */
    private PermissionRequest takeAudioRequest() {
        PermissionRequest pr = mPendingAudioRequest;
        mPendingAudioRequest = null;
        return pr;
    }

    @Override
    protected void onDestroy() {
        try {
            if (mWebView != null) {
                mWebView.removeJavascriptInterface(JS_INTERFACE_NAME);
                mWebView.stopLoading();
                mWebView.destroy();
                mWebView = null;
            }
        } catch (Throwable t) {
            // WebView 销毁在某些 ROM 上会抛，忽略即可，不要因此崩掉退出流程
        }
        super.onDestroy();
    }

    /** 返回键先退网页历史，退无可退才退出 App。 */
    @Override
    public void onBackPressed() {
        if (mWebView != null && mWebView.canGoBack()) {
            mWebView.goBack();
            return;
        }
        super.onBackPressed();
    }

    // =========================================================================
    // 对外方法（NativeBridge / 内部类使用）
    // =========================================================================

    /** WebView 访问器，NativeBridge 用它 evaluateJavascript。 */
    public WebView webView() {
        return mWebView;
    }

    /**
     * 从清单 meta-data 读 H5 地址；缺失/为空/读取失败一律回退 DEFAULT_H5_URL。
     * 用 getPackageManager().getApplicationInfo(pkg, GET_META_DATA) 取，避免依赖
     * 不同 API 级别下 getApplicationInfo() 是否自动带 metaData 的差异。
     */
    public String h5Url() {
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(
                    getPackageName(), PackageManager.GET_META_DATA);
            if (ai != null && ai.metaData != null) {
                Object v = ai.metaData.get(META_H5_URL);
                if (v != null) {
                    String s = String.valueOf(v).trim();
                    if (s.length() > 0) return s;
                }
            }
        } catch (Throwable t) {
            // 读取失败就走默认地址
        }
        return DEFAULT_H5_URL;
    }

    /**
     * loadUrl(h5Url())；已加载过则 reload()。
     * 例外：当前停在兜底错误页时必须重新 loadUrl —— reload 只会把错误页再刷一遍。
     */
    public void loadH5() {
        WebView wv = mWebView;
        if (wv == null) return;
        if (mH5EverLoaded && !mOfflineShown) {
            wv.reload();
            return;
        }
        mH5EverLoaded = true;
        mOfflineShown = false;
        try {
            wv.loadUrl(h5Url());
        } catch (Throwable t) {
            showOfflinePage("load_url_failed");
        }
    }

    /**
     * 主文档加载失败时的本地兜底页，绝不白屏。
     * 必须用 loadDataWithBaseURL(null, ...)，不要用 loadData。
     * 兜底页里的 ZhiweiNative.reload() 能调到 —— addJavascriptInterface 对整个 WebView 生效。
     */
    public void showOfflinePage(String reason) {
        WebView wv = mWebView;
        if (wv == null) return;
        mOfflineShown = true;

        String safe = (reason == null) ? "" : reason.replace("\"", "").replace("<", "").replace(">", "");

        String html =
                "<!doctype html><html lang=\"zh\"><head><meta charset=\"utf-8\">" +
                "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
                "<meta name=\"zhiwei-offline-reason\" content=\"" + safe + "\">" +
                "<style>html,body{height:100%}body{margin:0;padding:60px 28px;box-sizing:border-box;" +
                "font:17px/1.75 system-ui,-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;" +
                "background:#12122b;color:#e2e8f0;text-align:center}" +
                "h1{font-size:22px;margin:0 0 10px;color:#f8fafc}" +
                "p{color:#94a3b8;margin:0 0 34px;font-size:15px}" +
                "button{font-size:17px;font-weight:600;padding:14px 42px;border:0;border-radius:999px;" +
                "background:#2b9c8e;color:#fff}" +
                ".hint{margin-top:46px;font-size:13px;color:#64748b}</style></head><body>" +
                "<h1>连接不上智味AI服务</h1>" +
                "<p>请检查手机网络后重试。<br>若反复失败，可能是服务端暂时不可用。</p>" +
                "<button onclick=\"ZhiweiNative.reload()\">重新加载</button>" +
                "<div class=\"hint\">离线时无法点餐与配餐，恢复网络后即可正常使用</div>" +
                "</body></html>";

        try {
            wv.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
        } catch (Throwable t) {
            // 连兜底页都放不出来时什么都不做，至少不能崩
        }
    }

    /**
     * 统一权限判定。用 String 重载的 checkSelfPermission（API 23 起），
     * 绝不用 Manifest.permission.* 常量 —— 构建基准是 API 30 的 android.jar，
     * 31+ 才有的那些常量在编译期就不存在。
     */
    public boolean hasPermission(String permission) {
        if (Build.VERSION.SDK_INT < 23) return true;   // 安装即授予
        try {
            return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;   // 拿不准就当作没授权，走"再申请一次"的路径
        }
    }

    // =========================================================================
    // 文件选择 / 拍照（H5 的 <input type="file" capture="environment"> 链路）
    // =========================================================================

    /**
     * 启动文件选择器。三种能力按需拼装：
     *   1. 相册/文件：ACTION_GET_CONTENT（最稳，任何设备都有）
     *   2. 拍照：ACTION_IMAGE_CAPTURE + MediaStore 插入的 content:// URI
     *      —— 用 MediaStore 插入而不是 FileProvider，因为本工程无 AndroidX，
     *         框架层拿不到 FileProvider；MediaStore 插入是所有 API 级别都可用的等价做法。
     *   3. 多选：acceptMultiple
     *
     * 不声明 CAMERA 权限：这里只是用 Intent 唤起**系统相机应用**，用的是它自己的权限。
     */
    private void launchFileChooser(ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
        mFilePathCallback = callback;

        boolean wantsImage = true;
        boolean allowMultiple = false;
        try {
            String[] accepts = params.getAcceptTypes();
            if (accepts != null && accepts.length > 0 && accepts[0] != null && accepts[0].length() > 0) {
                String a = accepts[0];
                wantsImage = a.contains("image") || a.contains("*");
            }
            allowMultiple = params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
        } catch (Throwable t) {
            // 拿不到就按"单张图片"处理
        }

        // --- 主意图：相册 / 文件选择 ---
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType(wantsImage ? "image/*" : "*/*");
        if (allowMultiple) {
            pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }

        Intent chooser = Intent.createChooser(pick, "选择场景照片");

        // --- 附加意图：拍照（作为选择器里的一个可选项） ---
        Intent capture = buildCaptureIntent();
        if (capture != null) {
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{capture});
        }

        try {
            startActivityForResult(chooser, RC_FILE_CHOOSER);
        } catch (ActivityNotFoundException e) {
            finishFileChooser(null);
            toast("设备上没有可用的图片选择器");
        } catch (Throwable t) {
            finishFileChooser(null);
        }
    }

    /**
     * 构造拍照 Intent。用 MediaStore 插入占位行拿到 content:// URI 作为 EXTRA_OUTPUT，
     * 这样相机应用会把**原图**写进去，我们把这个 URI 直接交给 WebView。
     * API ≤28 上插入 MediaStore 需要 WRITE_EXTERNAL_STORAGE（清单里限 maxSdkVersion=28）。
     */
    private Intent buildCaptureIntent() {
        try {
            if (Build.VERSION.SDK_INT <= 28
                    && !hasPermission("android.permission.WRITE_EXTERNAL_STORAGE")) {
                // 老设备没给存储权限：不提供拍照入口，避免选完相机后拿不到文件
                return null;
            }
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, "zhiwei_scene_" + System.currentTimeMillis() + ".jpg");
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            Uri out = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (out == null) return null;
            mCaptureOutputUri = out;

            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, out);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            return i;
        } catch (Throwable t) {
            mCaptureOutputUri = null;
            return null;
        }
    }

    /** 收回文件选择结果：必须恰好回调一次，否则 H5 的 input 会永远卡住。 */
    private void finishFileChooser(Uri[] results) {
        ValueCallback<Uri[]> cb = mFilePathCallback;
        mFilePathCallback = null;
        if (cb == null) return;
        try {
            cb.onReceiveValue(results);
        } catch (Throwable t) {
            // 回调已失效，忽略
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != RC_FILE_CHOOSER) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }

        if (resultCode != RESULT_OK) {
            // 用户取消：若拍照占位行已插入，把它删掉，别在相册里留空图
            cleanUpEmptyCapture();
            finishFileChooser(null);
            return;
        }

        Uri[] picked = null;
        try {
            if (data == null || (data.getData() == null && data.getClipData() == null)) {
                // 走的是拍照分支：相机把原图写进了我们给的 mCaptureOutputUri
                if (mCaptureOutputUri != null) {
                    picked = new Uri[]{mCaptureOutputUri};
                }
            } else if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                picked = new Uri[n];
                for (int i = 0; i < n; i++) {
                    picked[i] = data.getClipData().getItemAt(i).getUri();
                }
                cleanUpEmptyCapture();
            } else {
                picked = new Uri[]{data.getData()};
                cleanUpEmptyCapture();
            }
        } catch (Throwable t) {
            picked = null;
        }

        mCaptureOutputUri = null;
        finishFileChooser(picked);
    }

    /** 相册分支被选中时，把之前为拍照插入的占位行删掉。 */
    private void cleanUpEmptyCapture() {
        Uri u = mCaptureOutputUri;
        if (u == null) return;
        try {
            getContentResolver().delete(u, null, null);
        } catch (Throwable t) {
            // 删不掉也无所谓，最多相册里留一条空记录
        }
        mCaptureOutputUri = null;
    }

    private void toast(String msg) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            // 忽略
        }
    }

    // =========================================================================
    // 内部辅助
    // =========================================================================

    /**
     * WebView 常用开关一次性配齐。
     * 注意：allowFileAccess 关掉（H5 在云端，不需要 file://，关了更安全）。
     */
    private void configureWebView() {
        WebSettings s = mWebView.getSettings();

        s.setJavaScriptEnabled(true);                 // H5 是 Vue SPA，没它全白
        s.setDomStorageEnabled(true);                 // localStorage：双令牌 + guest openid 都在这
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false); // 语音相关不被"先点一下"卡住
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setLoadsImagesAutomatically(true);
        s.setAllowFileAccess(false);

        // H5 自带 viewport meta（含 viewport-fit=cover），交给页面自己控制宽度
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);

        // 缩放一律关闭：移动端误触双指会把页面放大到不可用
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);

        // ⚠️ 字体缩放锁定 100%：Android WebView 默认会跟随系统的「字体大小/显示大小」无障碍设置
        // 放大网页正文，而微信小程序（WeChat 自绘）不受该设置影响 —— 这正是"小程序排版正常、
        // 我们这边字体偏大一号"的根因。H5 是按 375px 画布 1:1 复刻小程序的，字体必须由页面自己
        // 控制（页面已有 -webkit-text-size-adjust:100%），不能被系统二次放大。
        s.setTextZoom(100);

        // H5 与接口都是 HTTPS，同源；不放开明文流量
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        // 首帧底色与登录页深色底接近，消掉白闪
        mWebView.setBackgroundColor(0xFF12122B);
        mWebView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mWebView.setHorizontalScrollBarEnabled(false);
        mWebView.setVerticalScrollBarEnabled(false);
    }

    /** 主文档 URL 比对：忽略首尾差异（末尾斜杠、查询串、锚点），子资源一律不算。 */
    private boolean isMainDocument(String failingUrl, String mainUrl) {
        if (failingUrl == null || mainUrl == null) return false;
        String a = normalizeUrl(failingUrl);
        String b = normalizeUrl(mainUrl);
        if (a.length() == 0 || b.length() == 0) return false;
        return a.equals(b);
    }

    private static String normalizeUrl(String u) {
        if (u == null) return "";
        String s = u.trim();
        int cut = s.length();
        int q = s.indexOf('?');
        if (q >= 0 && q < cut) cut = q;
        int h = s.indexOf('#');
        if (h >= 0 && h < cut) cut = h;
        s = s.substring(0, cut);
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /**
     * 补齐 Android WebView 缺失的 navigator.vibrate：H5 的 vibrateShort() 调的是
     * navigator.vibrate(15)，WebView 里该方法无效，这里改接到原生 Vibrator。
     * H5 侧零改动。
     */
    private void injectVibrateShim(WebView view) {
        String js =
                "(function(){try{" +
                "  if(!window.ZhiweiNative||!window.ZhiweiNative.vibrate)return;" +
                "  var f=function(ms){try{window.ZhiweiNative.vibrate((ms|0)||15);}catch(e){}return true;};" +
                "  try{navigator.vibrate=f;}catch(e){" +
                "    try{Object.defineProperty(navigator,'vibrate',{value:f,configurable:true,writable:true});}catch(e2){}" +
                "  }" +
                "}catch(e){}})();";
        try {
            view.evaluateJavascript(js, null);
        } catch (Throwable t) {
            // 注入失败只是没有振动，不影响业务
        }
    }

    // =========================================================================
    // 内部类
    // =========================================================================

    private class ZhiweiWebViewClient extends WebViewClient {

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            if (isMainDocument(url, h5Url())) {
                mOfflineShown = false;
            }
            // 每次页面就绪都补一次桥接（SPA 内部路由切换也会触发 onPageFinished）
            injectVibrateShim(view);
        }

        /**
         * 只认主文档。子资源（图片/字体/接口）失败不触发兜底页，
         * 否则页面会莫名其妙被替换成错误页。
         */
        @Override
        public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
            super.onReceivedError(view, errorCode, description, failingUrl);
            try {
                if (isMainDocument(failingUrl, h5Url())) {
                    showOfflinePage("net_" + errorCode);
                }
            } catch (Throwable t) {
                // 判定过程出错也不要把异常抛回 WebView 线程
            }
        }

        /**
         * API 23+ 的主文档错误回调。**必须显式覆写**，不能只靠已废弃的 3 参版本：
         * 框架里「3 参默认实现在 isForMainFrame 时转调 4 参」是 WebViewClient 自己的实现细节
         * （AOSP 原注释即 TODO: Remove this deprecated path），一旦某版本不再转发，
         * 断网 / 服务器挂掉时主文档失败就永远不触发兜底页 —— 那就是纯白屏。
         */
        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            try {
                if (request != null && request.isForMainFrame()) {
                    showOfflinePage("net_" + (error == null ? 0 : error.getErrorCode()));
                }
            } catch (Throwable t) {
                // 同上
            }
        }

        /** 主文档 4xx/5xx 也走兜底页。 */
        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
            super.onReceivedHttpError(view, request, errorResponse);
            try {
                if (request == null || errorResponse == null) return;
                if (!request.isForMainFrame()) return;
                if (errorResponse.getStatusCode() >= 400) {
                    showOfflinePage("http_" + errorResponse.getStatusCode());
                }
            } catch (Throwable t) {
                // 同上
            }
        }

        /** 站内跳转留在 WebView 里；tel/sms/mailto/geo 交给系统应用。 */
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (url == null) return false;
            if (url.startsWith("tel:") || url.startsWith("sms:") || url.startsWith("mailto:") || url.startsWith("geo:")) {
                try {
                    Intent intent = new Intent(
                            url.startsWith("tel:") ? Intent.ACTION_DIAL : Intent.ACTION_VIEW,
                            Uri.parse(url));
                    view.getContext().startActivity(intent);
                } catch (Throwable t) {
                    // 没有对应应用就算了
                }
                return true;
            }
            return false;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (request != null && request.getUrl() != null) {
                return shouldOverrideUrlLoading(view, request.getUrl().toString());
            }
            return false;
        }
    }

    private class ZhiweiChromeClient extends WebChromeClient {

        /**
         * 麦克风放行的命门：H5 用 navigator.mediaDevices.getUserMedia({audio:true}) 录音，
         * **不在这里 grant，Promise 直接 reject**，页面会提示"录音不可用，请改用文字输入"。
         * 用户看到的就是"录音完全不成功"。
         *
         * 三种情形：
         *   a) 运行时权限已给 → 立刻 grant；
         *   b) 还没给 → **挂起这个请求**并申请运行时权限，等 onRequestPermissionsResult 回来再兑现
         *      （这样用户点"允许"后第一次长按就能录上）；
         *   c) 已被永久拒绝（不再弹窗）→ 直接 deny + 引导去系统设置，避免用户反复长按没反应。
         *
         * 回调可能在非主线程触发，且 request 需要尽快应答，故统一回主线程处理。
         */
        @Override
        public void onPermissionRequest(final PermissionRequest request) {
            if (request == null) return;
            final MainActivity activity = MainActivity.this;
            activity.runOnUiThread(new Runnable() {
                public void run() {
                    try {
                        boolean wantsAudio = false;
                        String[] resources = request.getResources();
                        if (resources != null) {
                            for (int i = 0; i < resources.length; i++) {
                                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resources[i])) {
                                    wantsAudio = true;
                                }
                            }
                        }
                        if (!wantsAudio) {
                            // 非音频资源（如地理定位）本轮一律拒绝
                            request.deny();
                            return;
                        }
                        if (activity.hasPermission("android.permission.RECORD_AUDIO")) {
                            request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                            return;
                        }
                        if (Build.VERSION.SDK_INT < 23) {
                            // 安装即授予，走到这里说明真的没有麦克风
                            request.deny();
                            return;
                        }

                        // 已经申请过、且系统不再允许弹窗 → 永久拒绝，只能去设置里开
                        boolean permanentlyDenied = activity.hasAskedAudio()
                                && !activity.shouldShowRequestPermissionRationale("android.permission.RECORD_AUDIO");
                        if (permanentlyDenied) {
                            activity.toast("麦克风权限已被拒绝，请在系统设置里允许「录音」");
                            activity.openAppSettings();
                            request.deny();
                            return;
                        }

                        // 挂起请求，等运行时权限结果回来再兑现（onRequestPermissionsResult）
                        activity.holdAudioRequest(request);
                        try {
                            activity.requestPermissions(
                                    new String[]{"android.permission.RECORD_AUDIO"}, RC_AUDIO);
                        } catch (Throwable t) {
                            activity.takeAudioRequest();
                            request.deny();
                        }
                    } catch (Throwable t) {
                        try {
                            request.deny();
                        } catch (Throwable t2) {
                            // request 已失效
                        }
                    }
                }
            });
        }

        @Override
        public void onPermissionRequestCanceled(PermissionRequest request) {
            if (request == null) return;
            // 用户迟迟不点导致 WebView 自行取消：清掉挂起引用，避免结果回来时误 grant 一个已失效的请求
            MainActivity.this.takeAudioRequest();
            try {
                request.deny();
            } catch (Throwable t) {
                // 已取消的请求再 deny 会抛，忽略
            }
        }

        /**
         * 文件选择/拍照。**WebView 默认没有这个回调**：不覆写的话，H5 里
         * <input type="file" accept="image/*" capture="environment"> 被点击时**完全无反应**
         * （连报错都没有），"拍照识别场景"这条链路直接废掉。
         */
        @Override
        public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback,
                                         FileChooserParams fileChooserParams) {
            // 上一次的 callback 还没收回就先收掉，避免 input 永久卡住
            finishFileChooser(null);
            try {
                launchFileChooser(filePathCallback, fileChooserParams);
                return true;
            } catch (Throwable t) {
                finishFileChooser(null);
                return false;
            }
        }
    }
}
