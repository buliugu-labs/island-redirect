# island-redirect · 岛·剪贴板网址改走默认浏览器

> HyperOS 超级岛 / 剪贴板网址药丸的"打开"动作被 `com.xiaomi.aicr` 硬编码成小米浏览器
> （`pkg/cmp=com.android.browser`），无视用户默认浏览器。本模块在 aicr 进程内把硬编码包名剥掉，
> 改走 implicit VIEW，让系统按**默认浏览器 role** 解析（Edge / Via / Chrome 随默认设置切换，模块零配置）。
>
> 署名：buliugu-labs × Qwen4-35B

## 效果

- 复制网址 → 超级岛药丸 → 点"打开" → **默认浏览器**接管（不再是小米浏览器）。
- 已验证：小米 13 Pro / Android 17 / HyperOS OS4，Vector v2.2 框架，点击后日志 `stripped -> implicit VIEW` + START `pkg=com.microsoft.emmx`。

## 原理

```
用户复制网址
   └─ com.xiaomi.aicr 检测剪贴板，构造岛内容 + 发射 intent
        intent = VIEW + data=url + extras(open_source=clipboard_open) + setPackage(com.android.browser)  ← 硬编码元凶
   └─ 点击药丸 → aicr:actionprovider 发射该 intent
        └─ 本模块 hook Instrumentation#execStartActivity（全重载收口点）
             见胎记（http(s) + open_source=clipboard_open）→ setComponent(null) + setPackage(null)
             → implicit VIEW → 系统按默认浏览器 role 解析 → Edge/Via/Chrome
```

侧翼钩子：`Activity#startActivity`、`Activity#startActivityForResult`、`PendingIntent#getActivity` 同样剥包名。

## 目录结构

```
island-redirect/
├── src/Hook.java            # Xposed 钩子主体（产品化干净版）
├── src/Dummy.java           # 占位 launcher activity（无实际功能）
├── stubs/                   # 编译期 Xposed stub（不进 APK；运行时类来自 Vector legacy bridge）
├── assets/xposed_init       # Vector 靠它发现模块（经典 Xposed init list，非 manifest meta）
├── AndroidManifest.xml
├── debug.keystore           # 仓库自带调试签名（pass: android / alias: androiddebugkey）
├── build.ps1                # 一键构建 → islandredirect.apk
├── deploy.ps1               # 一键部署：装包 + enable + 锁 scope + 重置 aicr
└── README.md
```

## 构建

```powershell
.\build.ps1                      # 默认 SDK/JDK 路径，可用参数覆盖
.\build.ps1 -BuildTools D:\dev\android-sdk\build-tools\37.0.0 -AndroidJar D:\dev\android-sdk\platforms\android-34\android.jar
```

产物 `islandredirect.apk`（已签名）。

## 快速部署（Quick Start）

前提：设备已 root + 已装 **Vector**（`/data/adb/modules/zygisk_vector`，Xposed 框架）。

```powershell
.\deploy.ps1                     # 默认序列号 e81dc0d0
.\deploy.ps1 -Serial <你的序列号>
```

deploy 做四件事：`adb install` → `vector-cli modules enable` → `vector-cli scope add <mod> com.xiaomi.aicr/0` → `am force-stop com.xiaomi.aicr`。
之后复制一个网址点药丸即可验证。

## 配置（改 `src/Hook.java` 顶部常量）

| 常量 | 默认 | 含义 |
|---|---|---|
| `TARGET_PACKAGE` | `com.xiaomi.aicr` | 被 hook 的元凶包 |
| `SRC_KEY` / `SRC_VALUE` | `open_source` / `clipboard_open` | 岛胎记 extras 键/值 |

## 踩坑记录（复现/移植必读）

1. **Vector 发现模块靠 `assets/xposed_init`**，不是 manifest 的 `xposedmodule` meta-data。缺这个文件模块永远不被扫描到。
2. **必须直接引用 `de.robv.*` API**：Vector daemon 对模块 dex 做混淆重写（把 `de.robv` 包名换成每次开机随机的串），编译期类型引用会跟着被重写所以可用；`Class.forName("de.robv...")` 的字符串字面量**不**被重写，必 `ClassNotFoundException`。
3. **`hookAllMethods` 在 `XposedBridge` 上**（不是 `XposedHelpers`）；Vector legacy 桥是阉割版实现，方法要对号入座，挂错类直接 `NoSuchMethodError`。
4. **Android 17 上 `android.content.ContextImpl` 已改名/搬家**，bootstrap classloader 也 CNFE，别钩它；用 `Instrumentation#execStartActivity` 收口即可覆盖一切 startActivity 路径。
5. **打包 zip  entry 必须正斜杠**：用 `ZipArchive` 注入 `classes.dex`；`Compress-Archive` 写反斜杠会弄坏 Android unzip。
6. **药丸上"小米浏览器"那行字改不了**：它是系统岛悬浮窗（`DynamicIslandWindow`，type=2009）自带渲染/云端下发，与 aicr 载荷和默认浏览器都脱钩；aicr 与 SystemUI 的 dex/资源里均无该字符串。本模块只修"点击走默认浏览器"，修不了药丸文案。

## 已知边界

- 依赖 Vector（或任何提供 legacy Xposed bridge 的框架）+ 把模块 scope 到 `com.xiaomi.aicr`。
- 仅修发射路径；药丸图标/文案为系统行为，不在射程内。
