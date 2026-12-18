# yogbaLibretroDroid-Duo

> 悠GBA（yoGBA）的 **Retroid Pocket Duo（RP Duo）双屏专项优化分支**

本仓库 fork 自 [yozan233/yogbaLibretroDroid](https://github.com/yozan233/yogbaLibretroDroid)（悠GBA 使用的 LibretroDroid 分支，上游为 [Swordfish90/LibretroDroid](https://github.com/Swordfish90/LibretroDroid)），在原库基础上专门针对 **Retroid Pocket Duo 双屏掌机** 做双屏适配与体验优化，并随 Release 发布改造后的 **悠GBA-DS** 安装包。

## 为什么 fork

悠GBA 是一款体验很好的 Android GBA 模拟器（LibretroDroid + mGBA 核心），但它按单屏手机设计：

- 在 RP Duo 上启动后只在一块屏幕上运行，另一块屏幕完全闲置；
- 游戏画面、存档、金手指、菜单等所有操作都挤在同一块屏幕上，双屏掌机的下半块屏幕利用不起来；
- 从下屏点击图标启动时，游戏也会跑在下屏，与其它双屏软件的使用习惯不一致。

为了在不破坏悠GBA 原有体验的前提下把下屏用起来，也为了不直接改动上游、不影响原版悠GBA 的正常使用，fork 出本仓库，在 `dev-yogba` 分支上专门维护 RP Duo 的专项优化。

## RP Duo 专项优化内容

### 双屏显示模型

| 屏幕 | 分辨率 | 内容 |
| --- | --- | --- |
| 上屏（display 0） | 1920×1080 | 游戏画面 + 原生按键布局 / 速度条 |
| 下屏（display 2） | 1280×960 | 悠GBA · 副屏控制面板（工具 / 存档 / 金手指） |

- 游戏固定上屏、副屏固定下屏，两者同时显示；
- 从下屏 dock、应用抽屉或桌面启动，都通过 launcher 意图把同一个游戏任务迁回上屏（`ActivityOptions.setLaunchDisplayId(0)`），不新建实例、不丢游戏状态；
- 副屏面板用 `Presentation` 窗口实现，并设置 `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_ALT_FOCUSABLE_IM`，触摸下屏不抢输入焦点；
- 面板显示时、触摸面板时会通过 launcher 意图把任务焦点拉回上屏（`assertMainDisplayFocus()`），保证系统 `FocusedDisplayId` 始终为 0——物理按键/手柄永远控制上屏的游戏；
- 面板按副屏密度（320 dpi）布局，显示/隐藏带淡入淡出动画，按 HOME 时与上屏同步消失。

### 副屏控制面板

界面按 **Material Design 3** 规范设计（基线深色紫色方案）：64dp 两行顶栏、分段式快捷倍速按钮、tonal / outlined 按钮、底部导航栏胶囊指示器、存档卡、金手指开关列表、snackbar 与圆角确认框；图标使用 Material Symbols 位图（`rpduo/icons/`），设计规范与设计稿见 `rpduo/design/`。

**工具页**

- 快捷倍速：0.2× / 0.5× / 1× / 3× / 8× / 16×（档位取自应用设置），与原生速度条**双向同步**；
- 快速存档 / 快速读档：固定读写「快速槽」（`.ss0`）；
- 暂停 / 继续（按模拟器真实运行状态判断）；
- 菜单：打开游戏原生菜单。

**存档页**

- 第一行「存档（点按写入 · 长按删除）」，第二行「读档（点按读取 · 长按删除）」；
- 每行显示 5 张卡片、支持左右滑动；内容为快速槽 + 槽 1–9（共 10 个），右侧露出下一张卡片提示可滑动；
- 卡片显示游戏截图缩略图与存档时间（来自应用自己的即时存档元数据）；
- 长按弹出屏内二次确认后删除该槽位的 `.ssN` 文件（只删即时存档，不动 `.sav` 电池存档）；
- 槽位号与文件名严格对应：界面「槽 N」↔ `<游戏名>.ssN`。

**金手指页**

- 内嵌展开当前 ROM 的金手指列表，按行开关即时生效并写回 `.cht` 文件，不需要跳转到原生金手指页；
- 没有金手指文件时给出提示。

### 原生菜单与按键布局增强

- 游戏内 ≡ 原生菜单第一行新增「**显示/隐藏下屏**」：点击只切换副屏，不退出游戏（自行 dismiss 菜单并恢复模拟，不走原生「关闭」分支）；
- 「布局 - 添加按键」新增功能按键「**显示/隐藏副屏**」（`PadKeyType.DUAL_SCREEN`），可放进上屏按键布局，按下即切换下屏显示；
- 原有菜单项（载入 / 保存 / 倍速 / 作弊 / 设置 / 关闭等）保持原生行为。

### 其它

- **移除内置更新检查**：删除后台更新检查与「关于」页的「检查更新」按钮（个人分支不访问上游更新服务器）；
- **RP Duo 定制侧边遮罩**（`rpduo/mask/悠GBA-DS_遮罩_Material.png`）：GameCube 紫配色 + Material 设计，1920×1080 透明 PNG，两侧各 150 px 不透明、中间透明；避开按键区域，可作为按键布局背景图使用；
- 应用显示名改为 **悠GBA-DS**。

## 下载与安装

- Release 附件：`悠GBA-DS.apk`（基于悠GBA 1.8.6 改造，包名 `com.rpduo.yogba`，独立签名，可与原版悠GBA 共存，存档/设置数据互相独立）
- 仅适用于 **Retroid Pocket Duo**（Android 16 实测；上屏 1920×1080，下屏 1280×960）
- 安装：`adb install 悠GBA-DS.apk`，或在设备上直接点击安装
- 原版悠GBA：https://peketools.top/yogba/index.html

## 仓库结构

| 路径 | 说明 |
| --- | --- |
| `libretrodroid/` | LibretroDroid 库（来自上游） |
| `app/` | LibretroDroid 示例应用（来自上游） |
| `docs/` | yoGBA 官网静态页面（来自上游） |
| `rpduo/dualscreen/` | 悠GBA-DS 副屏双屏改造的 Java 源码（`com.poketools.gba.emulator.dualscreen` 包） |
| `rpduo/mask/` | RP Duo 定制侧边遮罩（PNG 源图 + 合成预览图） |
| `rpduo/icons/` | 副屏面板使用的 Material Symbols 图标 PNG（打包进 APK 的 `assets/icons/`） |
| `rpduo/design/` | 副屏 UI 设计稿（工具 / 存档 / 金手指 + 总览）与 Material Design 3 设计规范 |
| `rpduo/README.md` | 双屏改造源码说明 |

> 说明：悠GBA 应用本体未开源。本 fork 的 RP Duo 改造以「在 APK 中追加双屏控制面板类 + 少量入口钩子」的方式实现，所有对原应用/模拟器的调用都走反射并捕获异常；LibretroDroid 库本体与上游保持同步。

## 致谢与参考

- [yozan233/yogbaLibretroDroid](https://github.com/yozan233/yogbaLibretroDroid) —— 悠GBA 使用的 LibretroDroid 分支
- [Swordfish90/LibretroDroid](https://github.com/Swordfish90/LibretroDroid) —— LibretroDroid 原始项目
- [kyannon/gba-ds](https://github.com/kyannon/gba-ds) —— 双屏（DisplayManager + Presentation）实现参考
- [zjz1012/rp-duo-dev-notes](https://github.com/zjz1012/rp-duo-dev-notes) —— RP Duo 双屏开发笔记参考
- [yozan233/yoGBA](https://peketools.top/yogba/index.html) —— 悠GBA 模拟器

## 许可证

代码沿用上游 LibretroDroid 的 [GPL-3.0](LICENSE) 许可证。悠GBA-DS 安装包是对官方悠GBA APK 的个人非商业双屏适配，仅供 RP Duo 设备自用，请支持原版悠GBA。

---

## LibretroDroid

LibretroDroid is a simple C++ LibRetro frontend library for Android. It's powering [Lemuroid](https://github.com/Swordfish90/Lemuroid).

### Supported features:
* 2D Cores
* GL Cores
* Audio
* Gamepad events
* Serialization and Deserialization of game states
* Serialization and Deserialization of SaveRAM
* Simple shader effects (CRT and LCD)
* Touchscreen
* Multiple disk support
* Core variables

### Tested working cores:
* Stella
* Gambatte
* mGBA
* Mupen64Plus
* Snes9x
* QuickNES
* fceumm
* nestopia
* PPSSPP
* fbneo
* picodrive
* Genesis Plus GX
* DeSmuME
* PCSXReARMed

### Setup
LibretroDroid can be added to a standard build.gradle file.
```
[app/build.gradle]
dependencies {
    ...
    implementation 'com.github.swordfish90:libretrodroid:<version>'
    ...
}
```
