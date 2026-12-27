# 岛·浏览器重定向 (island-redirect) v1.1

[![License: MITNC-1.1](https://img.shields.io/badge/License-MITNC--1.1-red.svg)](https://github.com/the-shop/mitnc/blob/v1.1/LICENSE)

> 📦 收录于 [rooted-modules](https://github.com/buliugu-labs/rooted-modules) —— Android root 模块合集索引

**一句话**：把澎湃OS（HyperOS）超级岛/剪贴板网址药丸的"打开"动作，从硬编码的小米浏览器改走系统默认浏览器。复制网址后点药丸，打开的是你设定的默认浏览器（Edge/Chrome/……），不再强塞小米浏览器。

**适用系统**：澎湃OS 3 / 4（HyperOS 3 / 4）。"超级岛"是澎湃OS 3 及往后版本才有的功能，本模块针对其剪贴板网址药丸。

**已验证机型**：
- ✅ Xiaomi Pad 7 Pro（澎湃OS 4 / HyperOS 4 / Android 17）：QQ 复制 DeepSeek 链接 → 药丸 → Edge，0.6 秒贯通（实测通过）
- ✅ Xiaomi 13 Pro（13P，澎湃OS 4 / HyperOS 4）：同链路成功（实测通过）
- ⏳ 澎湃OS 3（HyperOS 3）：超级岛功能存在、原理上适用，但**尚未在真机实测**——有在澎湃 3 上跑通的朋友欢迎反馈

---

##  prerequisites 前提

- Android 8.0+（minSdk 26）
- Root（Magisk / KernelSU 均可）
- Xposed 框架：**Vector（zygisk_vector）**（两台验证机都用它，实测可靠）
  - LSPosed 理论上也兼容（本模块是标准 xposedmodule 结构：manifest meta-data + assets/xposed_init），但未经这两台机实测

---

## 安装

### 方式 A：Vector + adb 一键（推荐）

```bash
adb install islandredirect.apk
adb shell su -c '/data/adb/modules/zygisk_vector/cli modules enable dev.buliugu.islandredirect'
adb shell su -c '/data/adb/modules/zygisk_vector/cli scope add dev.buliugu.islandredirect com.xiaomi.aicr/0'
adb shell am force-stop com.xiaomi.aicr
```

或者用包内自带的 `deploy.ps1`（Windows，需 adb）：

```powershell
.\deploy.ps1 -Serial <你的设备序列号>
```

### 方式 B：LSPosed

1. 安装 `islandredirect.apk`
2. 打开 LSPosed 管理器 → 模块 → 启用「岛浏览器重定向」
3. 作用域勾选 `com.xiaomi.aicr`
4. 重启手机（或强制停止 aicr）

---

## 测试

1. 随便复制一个带网址的文本（QQ/浏览器里长按链接 → 复制）
2. 等屏幕顶部浮现超级岛药丸
   - 药丸文案仍显示"跳转到小米浏览器"——那是系统岛悬浮窗自带渲染，**改不了**，但实际打开的是你的默认浏览器
3. 点药丸 → 应该用系统默认浏览器打开该网址

---

## 已知边界 / FAQ

**Q：药丸上写着"小米浏览器"，但我想要 Edge/Chrome？**
A：文案改不了（系统渲染），但点开后实际走默认浏览器。认准实际打开的 App 即可。

**Q：点了药丸弹"执行失败"？**
A：部分 HyperOS 版本在启动前会先预检"小米浏览器能不能打开这个网址"。如果你的小米浏览器被禁用/精简掉了，预检失败就会弹"执行失败"。两个办法：
- **重新启用小米浏览器**（它只是垫脚石，实际不会打开它）：
  ```bash
  adb shell su -c 'pm enable com.android.browser'
  ```
- v1.1 已经加了 resolve 侧钩子（理论上禁用小米浏览器也能过预检），但如果你的机型仍弹"执行失败"，就用上面的办法启用它，并把日志发回来。

**Q：怎么抓日志反馈问题？**
A：
```bash
adb logcat -c
# 复现：复制网址 → 点药丸
adb logcat -s VectorLegacyBridge
```
（Windows 下可加 `| findstr island-redirect`，Mac/Linux 用 `| grep island-redirect`）
日志里会看到 `hooked ...`（钩子注册）、`seen[...]`（见到岛 intent）、`stripped[...]`（已改走默认浏览器）等字样，发回来即可定位。

**Q：这个版本会记录我复制的网址吗？**
A：v1.1 是诊断构建（DEBUG 开启），钩子会把路过的岛 intent（含网址）写进 logcat——**日志只留在你自己手机上**，不会外发。方便排查"到底走了哪条路径"。稳定后可出关闭日志的正式版。

---

## 版本历史

- **v1.0**（13P · 澎湃OS 4）：`Instrumentation#execStartActivity` 全重载收口 + `Activity#startActivity(ForResult)` / `PendingIntent#getActivity` 侧翼；岛胎记 `open_source=clipboard_open` + 宽匹配（目标小米浏览器 + http 网址）→ 剥包名改 implicit VIEW。
- **v1.1**（+ Pad 7 Pro · 澎湃OS 4）：新增 **resolve 侧闸门**（`ApplicationPackageManager#resolveActivity` / `queryIntentActivities`，在解析层改写岛 intent，击穿 resolve_intent 预检）+ 数组重载（`startActivities` / `getActivities`）。双线打法合并为一包，尽最大可能覆盖小米各种未知路径。

---

## 原理一句话

aicr（超级岛宿主）把网址硬编码派给 `com.android.browser`；本模块在 aicr 进程内钩住所有启动收口点 + 解析入口，见岛 intent 就剥掉包名/组件名改成 implicit VIEW，系统于是按"默认浏览器"角色解析——药丸就听你的话了。

---

## 许可证 / License

本项目采用 **MITNC-1.1**（MIT + No Capture License）授权，全文见 [LICENSE](LICENSE)。

一句话：对**除"被排除方"以外的所有人**授予 MIT 式宽松权利（使用/复制/修改/合并/发布/分发/再许可/出售，含商业）；**被排除方**指——用公开第三方作品训练通用 AI 模型、同时又不对称地限制公众研究（自家模型却不设限）、或把前沿模型 VIP 门控给手挑伙伴且不公开对等能力的 AI 实验室。`NC` = No Capture，**不是** NonCommercial。

因按主体排除，本许可属 **source-available（开放源码），非 OSI 开源**（GitHub 显示为 "Other"）；与仅收 OSI 的渠道（Fedora/F-Droid/Debian 等）及 GPL/AGPL 不兼容。非法律建议。

---

署名：buliugu-labs × Qwen4-35B