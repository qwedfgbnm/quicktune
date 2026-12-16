# 快捷调节（QuickTune）

一个纯本地的小工具：**一点就出**的屏幕亮度和媒体音量滑块。
不联网、不登录、没有账号、不上传任何数据，所有设置只存在这台手机上。

> ## ⚠️ AI 生成声明
>
> **本项目的全部代码、文档、提交记录均由 AI 生成。**
>
> - 生成工具：**Operit**（Android 端 AI 助手，用户侧对话模型 `deepseek-v4-flash`）
> - 生成时间：2026-12-15
> - 人类参与的部分：提出需求、确认行为约定（入口方式、自动亮度处理、松手是否收起等）、在真机上验证
> - AI 完成的部分：全部 Kotlin / XML / Gradle 代码、README 与提交信息，并在真机上执行了安装与端到端验证
>
> 因此：代码**未经人工逐行审阅**，可能存在设计取舍不合理、边界情况未覆盖、API 用法不够规范等问题。
> 请自行评估后再决定是否长期使用或二次分发。

📄 **完整免责声明见 [DISCLAIMER.md](DISCLAIMER.md)**（含系统风险警示、平台合规提示、商业行为切割），App 内「设置 → 免责声明」展示同一份内容。

🚀 **下载安装包：[Releases](https://github.com/qwedfgbnm/quicktune/releases)**

## 功能（第一版）

- **两个入口**
  - 桌面图标「快捷调节」：点一下直接弹滑块，中间不会跳进 App 界面
  - 通知栏磁贴：下拉通知栏 → 编辑磁贴 → 把「快捷调节」拖进常用区，点一下即弹出
- **底部面板**：亮度 + 媒体音量两条滑块，拖动实时生效
- **避让手势导航条**：面板底部自动留出系统导航栏 / 小白条的高度，不会盖住它
- **点外部退出**：点一下面板外的任何位置立刻收起
- **松手自动收起**（可在设置里开关）：松开滑块后自动消失；关掉后需要点空白处才收起
- **自动亮度自动处理**：系统开着「自动亮度」时，一拖动亮度滑块就切成手动亮度，并显示一次提示
- **常驻后台 + 开机自动恢复**：前台常驻服务 + `BOOT_COMPLETED` 广播，重启手机后入口照旧可用
- **本地持久化**：开关状态、上次亮度 / 音量值存在 SharedPreferences，重启不丢

## 需要的权限

| 权限 | 用途 | 不给会怎样 |
|---|---|---|
| 显示在其他应用上层（悬浮窗） | 把滑块面板浮在别的 App 上面 | 完全没有界面 |
| 修改系统设置 | 写系统亮度 / 亮度模式 | 只能调音量，亮度滑块置灰 |
| 通知 | 常驻通知、权限提示 | 常驻通知不显示（服务仍可运行） |
| 后台不受限制（忽略电池优化） | 防止系统清掉常驻服务 | 面板可能弹不出来 |

首次安装后进入设置页（面板里点「设置」，或点常驻通知上的「设置」），把上面几项逐条点亮。

## 代码结构

```
app/src/main/java/com/quicktune/
├── MainActivity.kt          设置页（Jetpack Compose + Material 3）
├── PanelLauncherActivity.kt 入口 A：桌面图标 / 磁贴 → 直接弹面板，自己无界面
├── PanelTileService.kt      入口 D：下拉通知栏磁贴
├── PanelService.kt          常驻前台服务：悬浮窗管理、滑块逻辑、通知
├── PanelLayout.kt           悬浮面板的界面（纯代码 View，音量/亮度 SeekBar）
├── DeviceControls.kt        系统亮度 / 媒体音量读写
├── Prefs.kt                 本地 SharedPreferences 持久化
├── BootReceiver.kt          开机 / App 更新后恢复常驻
└── ui/theme/                Compose 主题
```

技术栈：Kotlin、Jetpack Compose（设置页）、Material 3、minSdk 24 / targetSdk 35。

## 构建

```bash
# 首次（本机 Ubuntu 环境，自动装 SDK / 替换 ARM64 aapt2）
chmod +x ./setup_android_env.sh && ./setup_android_env.sh

./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk

# 发布包（需要 keystore.properties，见下）
./gradlew assembleRelease
```

安装：`adb install -r app/build/outputs/apk/debug/app-debug.apk`

> ⚠️ 本机（ARM64 proot 环境）用的 `aapt2` 是 ReVanced 的 ARM64 版，它没编译 `optimize` 子命令，
> 所以 `gradle.properties` 里必须保留 `android.enableResourceOptimizations=false`，
> 否则 release 打包会静默产出没有资源的空壳 APK。

发布签名：`keystore.properties`（不进仓库）需包含 `storeFile / storePassword / keyAlias / keyPassword`。
没有该文件时 `assembleRelease` 会自动退回调试签名。

## 更新日志

### v1.4（当前）
- **URL Scheme 支持绝对值**：新增 `brightness?level=120`、`brightness?levelDelta=-20`、`volume?level=90`、`volume?levelDelta=10`（原始数值，0–255 / 0–150 档）；仍受「调节范围」上下限约束；`level` 与 `value` 同时出现时 `level` 优先
- **数值显示三选一**：设置里单选「不显示 / 显示百分比 / 显示数值」；选数值时直接显示原始值（亮度 0–255、音量 0–150 档，不带 %）
- **图标可以彻底关掉**：新增「显示滑块图标」开关，关掉后轨道里不再画也不再预留太阳 / 喇叭的位置
- **调音量时显示系统音量条**：新增开关（默认关闭）；打开后拖动音量滑块会调用 `adjustStreamVolume(ADJUST_SAME, FLAG_SHOW_UI)` 把系统侧边音量条刷出来（不改变音量，个别 ROM 可能不响应）
- **滑块位置固定**：文字标签 / 数值 / 自动亮度提示全部改成「保留行高只藏内容」（INVISIBLE），开或关这些文字时面板高度与两条滑块的位置完全不变
- **备份格式升到 v3**：新增 valueMode / showIcons / showSystemVolumeUi；旧 v1/v2 备份仍能导入

### v1.3
- **自定义滑块颜色**：设置里可让滑块「跟随面板自动」（默认），或自选 8 色色板 / 十六进制颜色；填充盖住图标时图标按填充色亮度自动选白或深色；未填充轨道 = 滑块色 22% 透明度
- **十六进制颜色码**：面板颜色、滑块颜色都能填 `#RGB` / `#RRGGBB`（**只支持 6 位以内，不支持 8 位**）；填错有红字提示且不影响当前颜色
- **透明度改用 0–255**：蒙层不透明度、面板不透明度都改成 alpha 0–255（越大越不透明），滑块右侧的数值按钮点开可精确手输；旧版的百分比会自动换算（70% → 179、95% → 242）
- **设置入口变齿轮**：面板右下角「设置」文字换成齿轮图标（点击区 48dp，无文字）
- **底部留白可自定义**：新增「手动设置底部留白」，手动值单位 px，就是面板底边到屏幕底边的最终距离（不再叠加 10dp）；自动模式仍是系统导航栏高度 + 10dp（本机 120px）
- **自定义亮度 / 音量范围（限制型）**：亮度默认 0–255、媒体音量默认 0–150（系统上限自动读取）；滑块最左/最右就是设定值，`quicktune://` 也受限；最小值大于 0 时会调不到最暗 / 完全静音
- **备份格式升到 v2**：新增滑块颜色、底部留白、亮度/音量范围；旧 v1 备份仍能导入（透明度自动换算）

### v1.2
- **外观可调**：蒙层透明度 0–100%、面板底色（8 色色板）、面板透明度 0–100%；浅色底会自动把文字/图标切成深色
- **滑块重做**：改成胶囊轨道 + 填充条 + 左端图标（太阳 / 喇叭），去掉「亮度 / 媒体音量」文字；百分比和文字标签各自可在设置里开关
- **URL Scheme**：支持 `quicktune://panel`、`hide`、`toggle`、`settings`、`brightness?value=50`、`brightness?delta=10`、`volume?value=30`、`volume?delta=-10`
- **备份与恢复**：设置里导出/导入 JSON，路径用系统文件选择器自己挑；只恢复设置项，不动当前亮度/音量
- **修复磁贴**：v1.1.0 把磁贴改成服务 PendingIntent，系统不认（点了没反应），已回退到 Activity 方案

### v1.1
- **免责声明**：仓库新增 `DISCLAIMER.md`，App 内「设置 → 免责声明」看全文，首次运行弹一次
- **GitHub 链接**：设置页最底部增加项目主页入口
- **蒙层铺满整屏**：新增 `FLAG_LAYOUT_NO_LIMITS`，背景连状态栏和手势条区域一起压暗（压暗程度 60% → 70%）
- **新图标**：自绘自适应图标（深蓝黑底 + 白色滑轨 + 亮蓝滑块），含 Android 13 monochrome 主题图标
- **过渡动画**：新增 4 种（无 / 淡入淡出 / 底部上滑 / 缩放淡入），可在设置里切换；系统关闭动画时自动降级
- **修复**：设置页留在后台时点桌面图标，进去的是设置页而不是调节界面（现在会先关掉设置页再弹面板）
- **修复**：从最近任务点本应用会退回桌面 —— 整个 App 不再进入最近任务列表（`excludeFromRecents`）
- **签名**：改用自建 release keystore 签名，v1.0.0 与 v1.1.0 均以该签名发布（与早期调试签名版不能互相覆盖安装）

### v1.0.0
- 首个版本：桌面图标 + 通知栏磁贴两个入口、亮度/媒体音量悬浮滑块、避让手势导航条、点外部收起、松手自动收起、常驻后台 + 开机自恢复、本地持久化

## URL Scheme

任何支持打开链接的地方（浏览器、快捷方式、自动化工具）都可以调用：

| 链接 | 作用 |
|---|---|
| `quicktune://panel` | 弹出面板 |
| `quicktune://hide` | 收起面板 |
| `quicktune://toggle` | 有就收、没就弹 |
| `quicktune://settings` | 打开设置页 |
| `quicktune://brightness?value=50` | 亮度设为 50% |
| `quicktune://brightness?delta=10` | 亮度 +10% |
| `quicktune://volume?value=30` | 媒体音量设为 30% |
| `quicktune://volume?delta=-10` | 媒体音量 -10% |
| `quicktune://brightness?level=120` | 亮度直接设为 120（原始值 0–255） |
| `quicktune://brightness?levelDelta=-20` | 亮度原始值 -20 |
| `quicktune://volume?level=90` | 媒体音量直接设为 90 档（0–150） |
| `quicktune://volume?levelDelta=10` | 媒体音量 +10 档 |

- `value` / `delta` 是**百分比**，在设置里的 [最小, 最大] 区间内换算
- `level` / `levelDelta` 是**原始数值**，同样会被夹进 [最小, 最大]，越不过上下限
- `level` 与 `value` 同时出现时，`level` 优先

其它动作一律忽略。

## 备份与恢复

设置页「备份与恢复」：导出成 JSON（用系统文件选择器自己挑目录和文件名），恢复时选同一个文件。
只恢复设置项（自启动、松手收起、动画、蒙层/面板不透明度、面板颜色、滑块颜色、
数值显示模式/文字标签/图标开关/系统音量条开关、底部留白、亮度与音量范围），
不会改动当前的亮度 / 音量。
备份格式 `backupVersion` 当前为 3；v1 / v2 的老备份照样能导入
（v1 的透明度会从 0–100 百分比换算成 0–255，`showPercent` 会换算成 valueMode）。

## 第一版明确不做

- 铃声 / 闹钟 / 通话音量（只做媒体音量）
- 桌面小组件（Widget）形式的滑块
- 常驻悬浮球、边缘滑动手势等唤起方式
- 亮度 / 音量预设方案、定时自动调整
- 自动亮度开关的独立控制
- 任何联网、登录、云同步、统计上报
