package dev.buliugu.islandredirect;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 岛·剪贴板网址改走系统默认浏览器 (island-redirect).
 *
 * 问题: HyperOS 超级岛/剪贴板网址药丸的"打开"动作被 com.xiaomi.aicr 硬编码
 *       pkg/cmp=com.android.browser (小米浏览器), 无视用户默认浏览器.
 * 手法: hook aicr 进程内一切 startActivity 收口点 Instrumentation#execStartActivity (全重载),
 *       见"岛胎记"(http(s) data + extras open_source=clipboard_open) 即剥掉 pkg/cmp 改 implicit VIEW,
 *       系统按默认浏览器 role 解析 (Edge/Via/Chrome 随默认设置切换, 模块零配置).
 * 侧翼: Activity#startActivity / startActivityForResult / PendingIntent#getActivity 同样剥包名.
 *
 * 实现要点 (踩坑记录, 复现必读):
 *  - 必须直接引用 de.robv.* API: Vector daemon 会对模块 dex 做混淆重写(把 de.robv 包名改成随机串),
 *    编译期类型引用会被一起重写故可用; 而 Class.forName("de.robv...") 字符串字面量不被重写, 必 CNFE.
 *  - Vector 靠 assets/xposed_init (经典 Xposed init list) 发现模块, 不是 manifest meta-data.
 *  - hookAllMethods 在 XposedBridge 上 (非 XposedHelpers); Vector legacy 桥是阉割版, 方法要对号入座.
 *  - Android 17 上 android.content.ContextImpl 已改名/搬家, bootstrap 也 CNFE, 勿钩; 用 execStartActivity 收口.
 *  - 药丸上"小米浏览器"那行字是系统岛悬浮窗(DynamicIslandWindow)自带渲染/云端下发, 与本模块无关, 改不了.
 *
 * 署名: buliugu-labs × Qwen4-35B
 */
public class Hook implements IXposedHookLoadPackage {

    /** 被 hook 的目标包 (硬编码小米浏览器的元凶). */
    private static final String TARGET_PACKAGE = "com.xiaomi.aicr";
    /** 岛胎记: intent extras 里的来源键/值. */
    private static final String SRC_KEY = "open_source";
    private static final String SRC_VALUE = "clipboard_open";
    private static final String TAG = "island-redirect";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) return;
        ClassLoader cl = lpparam.classLoader;

        XC_MethodHook stripIsland = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args == null) return;
                for (Object a : param.args) {
                    if (a instanceof Intent && isIslandLaunch((Intent) a)) strip((Intent) a);
                }
            }
        };

        // 主刀: 一切 startActivity 路径的收口点, 按名钩全部重载.
        try {
            Class<?> instr = Class.forName("android.app.Instrumentation");
            XposedBridge.hookAllMethods(instr, "execStartActivity", stripIsland);
            XposedBridge.log(TAG + ": hooked Instrumentation#execStartActivity");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook fail Instrumentation " + t);
        }

        // 侧翼: Activity / PendingIntent 路径.
        hookOne(cl, stripIsland, "android.app.Activity", "startActivity", Intent.class);
        hookOne(cl, stripIsland, "android.app.Activity", "startActivityForResult", Intent.class, int.class, Bundle.class);
        hookOne(cl, stripIsland, "android.app.PendingIntent", "getActivity", Context.class, int.class, Intent.class, int.class);
    }

    private static void hookOne(ClassLoader cl, XC_MethodHook cb, String cls, String method, Object... pt) {
        Object[] all = new Object[pt.length + 1];
        System.arraycopy(pt, 0, all, 0, pt.length);
        all[pt.length] = cb;
        try {
            XposedHelpers.findAndHookMethod(cls, cl, method, all);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook fail " + cls + "#" + method + " " + t);
        }
    }

    /** 岛胎记: http(s) 网址 + open_source=clipboard_open. */
    private static boolean isIslandLaunch(Intent it) {
        Uri d = it.getData();
        if (d == null || d.getScheme() == null || !d.getScheme().startsWith("http")) return false;
        Bundle b = it.getExtras();
        if (b == null) return false;
        return SRC_VALUE.equals(b.getString(SRC_KEY));
    }

    /** 剥掉硬编码 pkg/cmp, 改 implicit VIEW, 交给系统按默认浏览器解析. */
    private static void strip(Intent it) {
        it.setComponent(null);
        it.setPackage(null);
        XposedBridge.log(TAG + ": stripped -> implicit VIEW " + it.getDataString());
    }
}
