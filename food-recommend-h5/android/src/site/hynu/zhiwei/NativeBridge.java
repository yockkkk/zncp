package site.hynu.zhiwei;

import android.os.Build;
import android.os.Vibrator;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

/**
 * 注入到 WebView 的 JS 桥，H5 侧通过 window.ZhiweiNative 访问。
 *
 * 只补 Android WebView **确实缺失**的浏览器能力，不搬运任何业务逻辑
 * （业务全在云端 H5 里，改 H5 不需要重新发 APK）。
 *
 * 当前只补一项：
 *   - vibrate(ms)：H5 的 vibrateShort()/vibrateLong() 调的是 navigator.vibrate，
 *     该 API 在 Android WebView 里无效（且需要用户手势解锁）。由 MainActivity 在
 *     页面就绪时把 navigator.vibrate 改接到本方法（见 injectVibrateShim）。
 *
 * 线程约束：@JavascriptInterface 方法运行在 WebView 的 JS 线程，**不是主线程**。
 * 因此这里只做线程安全、无需 UI 的操作；任何 UI 动作必须 runOnUiThread。
 */
public class NativeBridge {

    private final MainActivity mActivity;

    /** 构造签名冻结；MainActivity 必须传自己。 */
    NativeBridge(MainActivity activity) {
        mActivity = activity;
    }

    /**
     * 振动。ms<=0 时按短振动处理。
     * 失败一律静默 —— 振动是提示性能力，绝不能因为它抛异常打断 H5 业务流程。
     */
    @JavascriptInterface
    public void vibrate(int ms) {
        try {
            if (!mActivity.hasPermission("android.permission.VIBRATE")) return;
            Vibrator v = (Vibrator) mActivity.getSystemService(android.content.Context.VIBRATOR_SERVICE);
            if (v == null) return;
            if (!v.hasVibrator()) return;
            int duration = ms > 0 ? ms : 15;
            if (duration > 1000) duration = 1000;   // 上限保护，避免异常长振动
            v.vibrate(duration);
        } catch (Throwable t) {
            // 静默：振动不可用不影响业务
        }
    }

    /** 重新加载 H5（供离线兜底页的按钮调用）。 */
    @JavascriptInterface
    public void reload() {
        try {
            mActivity.runOnUiThread(new Runnable() {
                public void run() {
                    mActivity.loadH5();
                }
            });
        } catch (Throwable t) {
            // 忽略
        }
    }

    /**
     * 壳信息（排障用）：H5 可在控制台打印 window.ZhiweiNative.getInfo() 确认跑在壳里。
     */
    @JavascriptInterface
    public String getInfo() {
        try {
            JSONObject o = new JSONObject();
            o.put("shell", "zhiwei-android");
            o.put("sdkInt", Build.VERSION.SDK_INT);
            o.put("h5Url", mActivity.h5Url());
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    /**
     * 检查麦克风权限是否已授予。
     */
    @JavascriptInterface
    public boolean hasAudioPermission() {
        return mActivity.hasPermission("android.permission.RECORD_AUDIO");
    }

    /**
     * 主动申请麦克风权限（在 UI 线程执行）。
     */
    @JavascriptInterface
    public void requestAudioPermission() {
        try {
            mActivity.runOnUiThread(new Runnable() {
                public void run() {
                    mActivity.ensureAudioPermission();
                }
            });
        } catch (Throwable t) {
            // 忽略
        }
    }

    /**
     * 打开应用设置页面（在 UI 线程执行）。
     */
    @JavascriptInterface
    public void openAppSettings() {
        try {
            mActivity.runOnUiThread(new Runnable() {
                public void run() {
                    mActivity.openAppSettings();
                }
            });
        } catch (Throwable t) {
            // 忽略
        }
    }
}
