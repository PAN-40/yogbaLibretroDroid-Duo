# rpduo — 悠GBA-DS 双屏改造源码说明

本目录收录悠GBA-DS（RP Duo 双屏版）在 APK 层新增的双屏适配源码。这些类不在上游 LibretroDroid 中，而是在构建悠GBA-DS 时：
1. 作为额外类编入 `classes3.dex`；
2. 在 `MyApplication.onCreate()` 里插入一行注册调用；
3. 在少量入口（菜单、速度条、按键分发）插入钩子。

所有对原应用与模拟器的调用都通过反射完成并捕获 `Throwable`，原应用缺少某个方法时只打日志、不会导致游戏崩溃。

## 文件

| 文件 | 作用 |
| --- | --- |
| `dualscreen/DualScreenManager.java` | 双屏调度中心：`install()` 注册 `ActivityLifecycleCallbacks`；枚举显示器并选出副屏；在 `EmulatorActivity` 生命周期内创建 / 隐藏 / 恢复 `ControlPanelPresentation`；`relocateOnResume()` 用 launcher 意图把任务迁回上屏（display 0）；`assertMainDisplayFocus()` 把系统输入焦点拉回上屏；`onSpeedChanged()` 同步原生速度条；`augmentMenus()` / `onMenuClicked()` 在原生菜单插入「显示/隐藏下屏」；`togglePanel()` 供按键布局的 DUAL_SCREEN 功能键调用。 |
| `dualscreen/ControlPanelPresentation.java` | 副屏 `Presentation` 窗口：Material Design 3 深色 UI（64dp 两行顶栏、分段倍速按钮、tonal/outlined 按钮、底部导航栏、存档卡、金手指列表与 M3 开关、snackbar、圆角删除确认框），含工具 / 存档 / 金手指三个页签；图标读取 APK `assets/icons/` 下的 Material Symbols 位图；存档行与读档行（每行 5 张卡片可左右滑动，缩略图与时间，长按二次确认删除）；面板淡入淡出动画；触摸事件里调用焦点回拉。 |
| `icons/*.png` | 面板使用的 Material Symbols 图标位图（打包进 APK 的 `assets/icons/`） |
| `design/` | 副屏 UI 设计稿（工具 / 存档 / 金手指 / 空态 / 总览）与 Material Design 3 设计规范 |
| `dualscreen/PanelActions.java` | 反射桥：`saveState` / `loadState`（走应用自己的 `SaveSlotUtils`，槽位 N ↔ `.ssN`，快速槽 `.ss0`）、`toggleFastForward` / `setSpeed` / `currentSpeed`、`togglePause` / `isPaused`（`GLRetroView.isRunning()`）、`openMenu`（`EmulatorMenuDialog`）、金手指读写（`.cht`）。 |
| `dualscreen/PanelToast.java` | 轻量提示工具（使用 Activity context，避免 Presentation context 弹 Toast 时窗口类型不匹配崩溃）。 |

## 关键约定

- 槽位号：界面「槽 N」↔ 文件 `<游戏名>.ssN`；快速槽为 `.ss0`；不允许多存一档。
- 副屏窗口：`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL | FLAG_ALT_FOCUSABLE_IM`，触摸下屏不会抢走物理按键焦点。
- 面板显示 / 触摸时调用 `DualScreenManager.assertMainDisplayFocus()`，保证 `FocusedDisplayId` 始终为 0（上屏游戏）。
- 原菜单项的 id 保持不变；「显示/隐藏下屏」由钩子自行 `dismiss()` 菜单并恢复模拟，返回 `true` 跳过原生分支，因此不会触发原生「关闭」项的 `closeEmulator()`。
- 应用设置与存档路径沿用官方悠GBA（`/sdcard/yoGBA/save` 等）；包名为 `com.rpduo.yogba`，显示名为「悠GBA-DS」。

## 构建方式（概述）

悠GBA 应用本体未开源，本次改造在官方悠GBA 1.8.6 APK 基础上进行：

1. `javac` 编译 `dualscreen/*.java`（android.jar，Java 8 语法）；
2. `d8 --min-api 21` 生成 `classes3.dex`；
3. 用 smali/baksmali 在 `MyApplication.smali`、`EmulatorMenuDialog.smali`、`EmulatorActivity.smali`、`PadKeyType.smali` 等入口插入若干 `invoke-static` 钩子；
4. 重打包、zipalign、用独立密钥签名，输出 `悠GBA-DS.apk`。
