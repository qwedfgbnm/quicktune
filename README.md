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
```

安装：`adb install -r app/build/outputs/apk/debug/app-debug.apk`

## 第一版明确不做

- 铃声 / 闹钟 / 通话音量（只做媒体音量）
- 桌面小组件（Widget）形式的滑块
- 常驻悬浮球、边缘滑动手势等唤起方式
- 亮度 / 音量预设方案、定时自动调整
- 自动亮度开关的独立控制
- 任何联网、登录、云同步、统计上报
