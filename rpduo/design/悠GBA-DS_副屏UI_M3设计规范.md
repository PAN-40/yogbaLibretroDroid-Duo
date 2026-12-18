# 悠GBA-DS 副屏面板 · Material Design 3 设计规范（v4）

> 画布：下屏 1280×960 px = **640×480 dp @2x**（S=2 渲染，坐标全部为 dp）
> 参考：`hamen/material-3-skill`、`skydashnet/material-design-3-ui-skill`、Compose Material3 源码（TopAppBar / SegmentedButton）

## 1. 颜色角色（M3 baseline dark，seed purple）

| 角色 | 值 | 用途 |
|---|---|---|
| surface | `#141218` | 页面底色 |
| surfaceContainer | `#211F26` | 底部导航栏容器 |
| surfaceContainerHigh | `#2B2930` | 存档卡片底 |
| surfaceContainerHighest | `#36343B` | Switch 关闭轨道 |
| onSurface | `#E6E0E9` | 主文字 |
| onSurfaceVariant | `#CAC4D0` | 次级文字 / 图标 |
| outline | `#938F99` | 描边按钮 / 分段按钮边框 / 分隔控制线 |
| outlineVariant | `#49454F` | 列表分隔线 / 空槽描边 |
| primary | `#D0BCFF` | 描边按钮文字 / Switch 开 / 选中卡边框 / 勾选徽标 |
| onPrimary | `#381E72` | primary 上的图标 / 文字 |
| primaryContainer | `#4F378B` | （备用） |
| secondaryContainer | `#4A4458` | 实心色调按钮 / 分段按钮选中 / 导航指示器 |
| onSecondaryContainer | `#E8DEF8` | 上述容器上的文字 / 图标 |
| tertiary | `#EFB8C0` | （备用强调） |

## 2. 字阶（Google Fonts：Noto Sans SC 400/500 用于中文，Roboto 400/500 用于数字与拉丁）

| 角色 | sp / 行高 | 字重 | 用途 |
|---|---|---|---|
| Title Large | 22 / 28 | 400 | 顶栏标题「悠GBA · 副屏」 |
| Body Medium | 14 / 20 | 400 | 顶栏副标题（游戏名）、金手指说明 |
| Title Small | 14 / 20 | 500 | 分区标题（快捷倍速 / 存档 / 读档）、存档卡槽名 |
| Body Large | 16 / 24 | 400 | 金手指标题 |
| Body Small | 12 / 16 | 400 | 分区提示、存档日期、空槽说明 |
| Label Large | 14 / 20 | 500 | 按钮文字、分段按钮文字 |
| Label Medium | 12 / 16 | 500 | 底部导航标签 |

## 3. 形状 / 圆角

- 按钮、分段按钮：`full`（高/2），分段内部未选中段为直角（Compose `itemShape`：首段 start、末段 end、中间 RectangleShape，选中段才取形状）
- 卡片：`12dp`（medium）——缩略图只圆上两角，底片连为一体
- 空槽描边卡：`12dp`，1dp `outlineVariant`
- Switch：`full` 轨道 52×32，拇指 24（开）/16（关）
- 选中勾选徽标：直径 20dp 圆
- 导航指示器：64×32 `full`

## 4. 间距（4dp 栅格）

- 左右页边距 **16dp**；卡片间隙 8dp；行内 padding 12dp
- 顶栏：64dp（Title 22/28 + Subtitle 14/20 上下各 8dp）
- 内容区：80 → 400（导航栏顶），顶栏到第一个分区 24dp，分区间 28dp，分区分隔 8dp
- 底部导航：80dp；指示器 top 14、32 高；图标 24；标签基线中心 58

## 5. 组件规格

| 组件 | 规格 |
|---|---|
| Top app bar（with subtitle） | 64dp；标题 22sp 左 16；副标题 14sp onSurfaceVariant；右侧 IconButton 48dp 命中区、24dp close 图标，右 4dp |
| Segmented button | 高 40dp，1dp outline 全圆角外框；选中段 secondaryContainer + ✓ 18dp 图标 + 8dp 间隔 + 文字 onSecondaryContainer；未选中段文字 onSurface；段间 1dp outline 分隔线，选中段两侧无边线 |
| Filled tonal button | 高 56dp（M3 L），`full` 圆角，secondaryContainer / onSecondaryContainer，图标 18dp + 8dp + LabelLarge；等宽 298dp，两列 gap 12dp |
| Outlined button | 高 56dp，1dp outline 描边，文字/图标 primary |
| 强调等级 | 同一组只有一个主强调：快速存读档用 tonal（并列）；游戏控制 暂停 tonal（高频）、菜单 outlined（次要） |
| Save slot card | 115.2×116dp，12dp 圆角，surfaceContainerHigh；缩略图 115.2×72（3:2 居中裁切，上角 12dp）；footer 44dp：槽名 TitleSmall + 日期 BodySmall；选中 2dp primary 内描边 + 20dp primary ✓ 徽标（onPrimary）；空槽 1dp outlineVariant 描边、槽名 onSurfaceVariant、说明 outline |
| Cheat list row | 高 72dp；标题 BodyLarge、说明 BodyMedium onSurfaceVariant；Switch 52×32 右 16；行间 Divider 1dp outlineVariant，左右 16 内缩 |
| Empty state | 无卡片，居中 48dp 图标 + BodyLarge 标题 + BodyMedium 说明 |
| Navigation bar | 高 80dp，surfaceContainer；3 目的地等宽；选中：64×32 secondaryContainer 指示器 + 图标 fill=1 onSecondaryContainer + 标签 onSurface；未选中：onSurfaceVariant 轮廓图标 + 标签；命中区整格 |

## 6. 状态不只靠颜色

- 选中分段：填充 + ✓ 图标 + 文字颜色
- 选中存档槽：2dp 边框 + ✓ 圆形徽标
- Switch：拇指位移 + ✓ 标记 + 轨道颜色
- 导航选中：指示器胶囊 + 实心图标 + 文字加粗/提亮
- 空槽：描边 + 「空」文字

## 7. 无障碍

- 所有可点目标 ≥ 48×48dp：按钮 56、分段 40（行命中区 ≥48）、Switch 52×32 在 72dp 行内、导航项 213×80、关闭按钮 48
- 正文对比度：onSurface/surface ≈ 14:1；onSurfaceVariant/surface ≈ 9:1；按钮/标签对比 ≥ 4.5:1
- 图标：Material Symbols Outlined（可变字体 fill/wght），选中用 fill=1
