// SPDX-License-Identifier: LicenseRef-MITNC-1.1
// Rights-Reserved: TDM reserved under EU 2019/790 Art. 4(3), subject to LICENSE
package dev.buliugu.islandredirect;

import android.content.ComponentName;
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
 * 手法 (多路收口, 13P + P7P 双线实测 + resolve 侧补强):
 *       主刀: Instrumentation#execStartActivity (全重载) — 一切 startActivity 的收口点,
 *             见岛 intent 即剥掉 pkg/cmp 改 implicit VIEW, 系统按默认浏览器 role 解析.
 *       侧翼: Activity#startActivity / startActivityForResult / startActivities(Intent[]) /
 *             PendingIntent#getActivity / getActivities 同样剥.
 *       二锋: ApplicationPackageManager#resolveActivity / queryIntentActivities —
 *             在解析层就把钉死小米浏览器的岛 intent 改写成 implicit, 击穿 OS4 的
 *             resolve_intent 预检闸门 (预检不过根本到不了启动收口点). 有此层后,
 *             小米浏览器被禁用也不影响 (best-effort, 启动侧收口点仍兜底).
 *
 * pad (HyperOS 4 / Android 17) 踩坑记录 (2026-12-27 全线贯通定稿, QQ→DeepSeek 链接→Edge 实测):
 *  - 完整链路: cognitionService 的 decisionFramework 决策 (intentId=hce.copy_text_jump_app.jump_url,
 *    硬编码 pkg=com.android.browser) → 点击药丸 → actionprovider 进程 resolve_intent 预检 →
 *    预检通过后在 actionprovider 进程内走 Instrumentation#execStartActivity (本模块钩子在此收口).
 *    注意: 启动执行者是 actionprovider, 不是 aibubble (aibubble 只负责气泡 UI).
 *  - 胎记与 13P 相同: extras 带 open_source=clipboard_open (宽匹配兜底保留).
 *  - 关键闸门: resolve_intent 预检发生在启动之前——若 com.android.browser 被禁用,
 *    预检失败直接弹"执行失败", 根本到不了钩子. 故小米浏览器必须保持启用,
 *    仅作解析垫脚石 (实际启动被本模块剥包名改走默认浏览器).
 *    若想彻底禁用小米浏览器, 需另钩 resolve 侧 (PackageManager.resolveActivity /
 *    ResolveIntentHandler), 留作未来改进.
 *  - 钩子注入覆盖 aicr 全进程族 (cognitionService/actionprovider/主进程/aibubble 均注册成功).
 *  - Android 17 上 ContextImpl 已改名/搬家, 勿钩; 用 execStartActivity 收口.
 *  - 药丸上"小米浏览器"那行字是系统岛悬浮窗自带渲染, 与本模块无关, 改不了.
 *  - 药丸是 com.xiaomi.aicr.bubble.collapsed 覆盖层窗口 (APPLICATION_OVERLAY),
 *    uiautomator dump 照不到, 位置在屏幕顶部中央一带.
 *
 * 13P 踩坑记录 (保留):
 *  - 必须直接引用 de.robv.* API: Vector daemon 会对模块 dex 做混淆重写,
 *    编译期类型引用会被一起重写故可用; Class.forName 字符串字面量不被重写, 必 CNFE.
 *  - Vector 靠 assets/xposed_init 发现模块, 不是 manifest meta-data.
 *  - hookAllMethods 在 XposedBridge 上; Vector legacy 桥方法要对号入座.
 *
 * 署名: buliugu-labs × Qwen4-35B
 */
public class Hook implements IXposedHookLoadPackage {

    /** 被 hook 的目标包 (岛所在). */
    private static final String TARGET_PACKAGE = "com.xiaomi.aicr";
    /** 被硬编码的小米浏览器. */
    private static final String TARGET_BROWSER = "com.android.browser";
    /** 岛胎记 (13P): intent extras 里的来源键/值. */
    private static final String SRC_KEY = "open_source";
    private static final String SRC_VALUE = "clipboard_open";
    private static final String TAG = "island-redirect";
    /** 诊断开关: 记录钩子路径上见到的一切 intent; pad 路线查明后置 false. */
    private static final boolean DEBUG = true;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) return;
        ClassLoader cl = lpparam.classLoader;

        // 主刀: 一切 startActivity 路径的收口点, 按名钩全部重载.
        try {
            Class<?> instr = Class.forName("android.app.Instrumentation");
            XposedBridge.hookAllMethods(instr, "execStartActivity", mk("Instrumentation#execStartActivity"));
            XposedBridge.log(TAG + ": hooked Instrumentation#execStartActivity");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook fail Instrumentation " + t);
        }

        // 二锋: resolve 侧闸门 (P7P/OS4 战役挖出的关卡). OS4 点击先跑 resolve_intent 预检,
        // 目标包被禁用则预检直接失败弹"执行失败", 根本到不了启动收口点. 在解析层就把岛
        // intent 改写成 implicit => 预检按默认浏览器通过, 不再依赖小米浏览器保持启用.
        try {
            Class<?> apm = Class.forName("android.app.ApplicationPackageManager");
            XposedBridge.hookAllMethods(apm, "resolveActivity", mkResolve("PackageManager#resolveActivity"));
            XposedBridge.hookAllMethods(apm, "queryIntentActivities", mkResolve("PackageManager#queryIntentActivities"));
            XposedBridge.log(TAG + ": hooked PackageManager resolve gate");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook fail PackageManager " + t);
        }

        // 侧翼: Activity / PendingIntent 路径 (PendingIntent 在创建瞬间剥, 胎记存进去就是干净的).
        hookOne(cl, mk("Activity#startActivity"), "android.app.Activity", "startActivity", Intent.class);
        hookOne(cl, mk("Activity#startActivityForResult"), "android.app.Activity", "startActivityForResult", Intent.class, int.class, Bundle.class);
        hookOne(cl, mk("Activity#startActivities"), "android.app.Activity", "startActivities", Intent[].class);
        hookOne(cl, mk("PendingIntent#getActivity"), "android.app.PendingIntent", "getActivity", Context.class, int.class, Intent.class, int.class);
        hookOne(cl, mk("PendingIntent#getActivities"), "android.app.PendingIntent", "getActivities", Context.class, int.class, Intent[].class, int.class);
    }

    /** 造一个带路径标签的回调 (启动收口点用): DEBUG 时把路过的每个 intent 记下来, 岛胎记即剥. */
    private static XC_MethodHook mk(final String path) {
        return new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args == null) return;
                for (Object a : param.args) {
                    try {
                        if (a instanceof Intent) {
                            handleLaunch((Intent) a, path);
                        } else if (a instanceof Intent[]) {
                            for (Intent it : (Intent[]) a) handleLaunch(it, path);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + ": hook err[" + path + "] " + t);
                    }
                }
            }
        };
    }

    /** 启动收口点回调: DEBUG 全量记录 + 岛胎记剥离. */
    private static void handleLaunch(Intent it, String path) {
        if (DEBUG) {
            XposedBridge.log(TAG + ": seen[" + path + "] act=" + it.getAction()
                    + " dat=" + it.getDataString() + " pkg=" + it.getPackage()
                    + " cmp=" + it.getComponent() + " extras=" + brief(it));
        }
        if (isIslandLaunch(it)) strip(it, path);
    }

    /** resolve 侧回调: 只记录/剥离岛 intent (resolve 调用密集, 避免刷屏). */
    private static XC_MethodHook mkResolve(final String path) {
        return new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args == null) return;
                for (Object a : param.args) {
                    try {
                        if (a instanceof Intent) {
                            handleResolve((Intent) a, path);
                        } else if (a instanceof Intent[]) {
                            for (Intent it : (Intent[]) a) handleResolve(it, path);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + ": hook err[" + path + "] " + t);
                    }
                }
            }
        };
    }

    /** resolve 侧处理: 命中岛胎记才记录 + 剥离 (改写后预检按默认浏览器通过). */
    private static void handleResolve(Intent it, String path) {
        if (!isIslandLaunch(it)) return;
        if (DEBUG) {
            XposedBridge.log(TAG + ": seen[" + path + "] act=" + it.getAction()
                    + " dat=" + it.getDataString() + " pkg=" + it.getPackage()
                    + " cmp=" + it.getComponent() + " extras=" + brief(it));
        }
        strip(it, path);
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

    /** 岛胎记: 13P 经典 (open_source=clipboard_open), 或 pad 宽匹配 (目标小米浏览器 + http 网址). */
    private static boolean isIslandLaunch(Intent it) {
        Bundle b = it.getExtras();
        try {
            if (b != null && SRC_VALUE.equals(b.getString(SRC_KEY))) return true;
            if (!targetsMiBrowser(it)) return false;
            Uri d = it.getData();
            if (d != null && d.getScheme() != null && d.getScheme().startsWith("http")) return true;
            if (b != null) {
                for (String k : b.keySet()) {
                    Object v = b.get(k);
                    if (v instanceof String && ((String) v).startsWith("http")) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean targetsMiBrowser(Intent it) {
        if (TARGET_BROWSER.equals(it.getPackage())) return true;
        ComponentName cmp = it.getComponent();
        return cmp != null && TARGET_BROWSER.equals(cmp.getPackageName());
    }

    /** 剥掉硬编码 pkg/cmp, 改 implicit VIEW; 网址若藏在 extras 里则提到 data, 交给系统按默认浏览器解析. */
    private static void strip(Intent it, String path) {
        try {
            if (it.getData() == null) {
                Bundle b = it.getExtras();
                if (b != null) {
                    for (String k : b.keySet()) {
                        Object v = b.get(k);
                        if (v instanceof String && ((String) v).startsWith("http")) {
                            it.setData(Uri.parse((String) v));
                            break;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        it.setComponent(null);
        it.setPackage(null);
        XposedBridge.log(TAG + ": stripped[" + path + "] -> implicit VIEW " + it.getDataString());
    }

    /** extras 速记: 键=值(截断), 给 DEBUG 日志用. */
    private static String brief(Intent it) {
        Bundle b = it.getExtras();
        if (b == null) return "null";
        StringBuilder sb = new StringBuilder("{");
        try {
            for (String k : b.keySet()) {
                String s = String.valueOf(b.get(k));
                if (s.length() > 80) s = s.substring(0, 80) + "...";
                sb.append(k).append('=').append(s).append(';');
            }
        } catch (Throwable t) {
            sb.append("err:").append(t);
        }
        return sb.append('}').toString();
    }
}
