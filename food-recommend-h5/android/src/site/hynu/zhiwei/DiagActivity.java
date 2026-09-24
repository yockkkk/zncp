package site.hynu.zhiwei;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

/**
 * 录音自检页（真机排障用，不参与业务）。
 *
 * 为什么要有它：录音失败的原因藏在「权限 / 内核能力 / 设备硬件」三个层里，
 * 用户只能看到一句"录音未成功"。这一页把判定依据**逐项跑出来显示在屏幕上**，
 * 用户截一张图就能定位问题，不需要连电脑。
 *
 * 关键设计：**诊断就是在真 WebView 里跑真实的 getUserMedia** —— 与业务壳
 * （MainActivity）完全同内核、同权限模型，因此这里测得通/测不通，
 * 就代表业务页在真机上测得通/测不通。
 *
 * 打开方式（二选一）：
 *   1. 手机浏览器打开 https://h5.hynu.site/diag.html → 点「在智味AI里打开」
 *   2. 电脑 Chrome + USB：chrome://inspect 直接检查壳内 WebView（已开启调试）
 */
public class DiagActivity extends Activity {

    public static final String DIAG_URL = "https://h5.hynu.site/diag.html?env=app";
    public static final int RC_AUDIO = 3001;

    private WebView mWebView;
    private PermissionRequest mPendingAudioRequest;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        WebView.setWebContentsDebuggingEnabled(true);

        mWebView = new WebView(this);
        mWebView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        WebSettings s = mWebView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        mWebView.setBackgroundColor(0xFF0B1020);
        mWebView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        mWebView.addJavascriptInterface(new DiagBridge(), "ZhiweiDiag");

        mWebView.setWebViewClient(new WebViewClient());
        mWebView.setWebChromeClient(new WebChromeClient() {
            /** 与业务壳相同的麦克风放行逻辑：先申请运行时权限，拿到后立即 grant。 */
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                if (request == null) return;
                // ⚠️ 本构建链（-source 8 -bootclasspath android.jar）不支持 lambda，
                //    必须用匿名内部类（同老友记项目的写法），否则 javac 报
                //    "Fatal Error: Unable to find method metafactory"。
                runOnUiThread(new Runnable() {
                    public void run() {
                    try {
                        boolean wantsAudio = false;
                        String[] res = request.getResources();
                        if (res != null) {
                            for (String r : res) {
                                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wantsAudio = true;
                            }
                        }
                        if (wantsAudio && hasPermission("android.permission.RECORD_AUDIO")) {
                            request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                            return;
                        }
                        if (wantsAudio && Build.VERSION.SDK_INT >= 23) {
                            mPendingAudioRequest = request;
                            requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, RC_AUDIO);
                            return;
                        }
                        request.deny();
                    } catch (Throwable t) {
                        try { request.deny(); } catch (Throwable t2) { /* 已失效 */ }
                    }
                    }
                });
            }
        });

        setContentView(mWebView);
        mWebView.loadUrl(DIAG_URL);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (mWebView != null) {
            mWebView.loadUrl(DIAG_URL);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != RC_AUDIO) return;
        PermissionRequest pr = mPendingAudioRequest;
        mPendingAudioRequest = null;
        if (pr == null) return;
        try {
            boolean granted = grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) pr.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            else pr.deny();
        } catch (Throwable t) {
            // 请求可能已被 WebView 取消
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (mWebView != null) {
                mWebView.removeJavascriptInterface("ZhiweiDiag");
                mWebView.stopLoading();
                mWebView.destroy();
                mWebView = null;
            }
        } catch (Throwable t) { /* 某些 ROM 会抛 */ }
        super.onDestroy();
    }

    /** 供诊断页读取的原生信息。 */
    public String nativeInfo() {
        JSONObject o = new JSONObject();
        try {
            o.put("micGranted", hasPermission("android.permission.RECORD_AUDIO"));
            o.put("sdkInt", Build.VERSION.SDK_INT);
            o.put("packageName", getPackageName());
            try {
                PackageInfo app = getPackageManager().getPackageInfo(getPackageName(), 0);
                o.put("versionName", app.versionName);
                o.put("versionCode", app.versionCode);
            } catch (Throwable t) { /* 忽略 */ }
            // WebView 提供方与版本（碎片化排查的关键信息）
            String[] providers = {
                    "com.google.android.webview", "com.android.webview", "com.android.chrome"
            };
            for (String p : providers) {
                try {
                    PackageInfo wv = getPackageManager().getPackageInfo(p, 0);
                    o.put("webViewPackage", p);
                    o.put("webViewVersion", wv.versionName);
                    break;
                } catch (Throwable t) { /* 换下一个探测 */ }
            }
            o.put("defaultUserAgent", WebSettings.getDefaultUserAgent(this));
        } catch (Throwable t) {
            // 序列化失败就返回空对象，页面至少还能显示浏览器侧结果
        }
        return o.toString();
    }

    /** 是否已授予某权限。 */
    public boolean hasPermission(String permission) {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 跳系统设置（权限被永久拒绝时的出路）。 */
    public void openAppSettings() {
        try {
            Intent i = new Intent("android.settings.APPLICATION_DETAILS_SETTINGS");
            i.setData(Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) { /* 忽略 */ }
    }

    /** 诊断页的 JS 桥（非静态内部类，直接访问外层 DiagActivity 实例）。 */
    private class DiagBridge {

        @android.webkit.JavascriptInterface
        public String getNativeInfo() {
            return nativeInfo();
        }

        @android.webkit.JavascriptInterface
        public void openAppSettings() {
            try {
                // openAppSettings 会 startActivity，必须在主线程
                DiagActivity.this.runOnUiThread(new Runnable() {
                    public void run() {
                        DiagActivity.this.openAppSettings();
                    }
                });
            } catch (Throwable t) { /* 忽略 */ }
        }
    }
}
