# 简知（Jianzhi）

> 一款只把数据存在你手机里的 Android 时间记录 App：把「屏幕在线」「应用使用」「后台音频」拆开记，
> 用简洁版看清时间去向，也让系统自带的数字和本应用实测互为对照。

- 版本：v0.1.0（开发中）
- 目标平台：Android 10+（minSdk 29，targetSdk 35），优先适配小米 HyperOS
- 仓库：https://github.com/wuyi100/Jianzhi
- 反馈：GitHub Issues
- 许可证：[非商业源码许可 v1.0](./LICENSE)（可改须注明修改处，禁止未授权商用）

## 功能

### 简洁版（首屏）
- **概览四卡片**：总计、屏幕在线、前台应用、后台音频（暂停时显示上次结果）
- **按小时分布图**：24 小时使用时长柱状图
- **应用使用排行 / 后台音频排行**：按包名展示时长，带应用图标
- **实证对照**：输入系统自带的当日使用时长，或导入系统屏幕使用时间截图自动识别（ML Kit 中文 OCR，本地离线识别），
  与本应用实测数字对比差值；另附 UsageStats 自算口径对照
- 首次启动有隐私说明与同意页；权限不足时给出跳转入口

### 设置
- 权限面板：使用情况访问、通知使用权、无障碍服务（可选）、通知权限、电池优化
- 记录开关（暂停/继续）、保留天数（30/90/365/永不清理）
- 数据导出（CSV / JSON）、清空全部数据（需二次确认）
- 排除名单：内置系统组件默认排除，支持追加自定义包名

### 关于
- 版本信息、隐私承诺、开源许可说明、GitHub 链接（仓库/Issues/更新检查）、赞助入口

### 采集（后台 Service）
- `UsageStatsManager` 事件 → 时间线引擎（状态机，纯 Kotlin、可单测）：屏幕开关、锁屏、前台应用、后台音频
- `NotificationListenerService` 读取媒体会话播放状态（只在本地使用包名）
- 可选的无障碍服务：只用于判断页面/应用类别，不落库页面文本
- 采集服务每 6 小时按保留天数清理：原始事件与 interval 明细到期删除；超期区间先按「本地小时 + 类型 + 包名」聚合进 `session_agg` 再删明细，旧日期仍可汇总与导出（`repo.cleanup`）

## 隐私
- 所有数据只保存在本机（SQLiteOpenHelper 数据库 + SharedPreferences），不联网上传
- 不使用统计 SDK、广告 SDK；仅「关于」页点击检查更新时才请求 GitHub Releases API
- 页面文本只在本地用于判定标签，不落库原文；截图 OCR 在本机完成

## 模块结构

```
app/                    界面层：Compose + NavigationBar（今天 / 设置 / 关于）
core/
  engine/               纯 Kotlin 时间线引擎（JVM 单测）：TimelineMachine、AudioMachine、Aggregation、Comparison
  data/                 SQLite 数据库（sessions / raw_events / session_agg / system_numbers）、AppPrefs（SharedPreferences）、JianzhiRepository
  collect/              CollectorService、UsageCollector、MediaCollector、
                        JianzhiNotificationListener、JianzhiAccessibilityService、BootReceiver、PermissionUtils
```

## 构建

环境要求：JDK 17、Android SDK（platform 35、build-tools 35.0.0）、Gradle 8.11.1、Kotlin 2.0.21、AGP 8.7.3。

```powershell
# 1. 配置 local.properties（首次）
# sdk.dir=D\:\\Jianzhi\\android-sdk

# 2. 运行引擎单元测试 + 构建 Debug APK
.\gradlew.bat :core:engine:test :app:assembleDebug
```

> 注意：Android Gradle Plugin 8.x 默认拒绝含中文字符的项目路径。
> 如果项目目录路径包含中文，需要设置 `android.overridePathCheck=true`（本仓库 `gradle.properties` 已加入），
> 或把项目放到纯 ASCII 路径下再构建。Windows 上也可用 `mklink /J` 建一个 ASCII junction 后从 junction 运行 Gradle。
>
> 可用 Android Studio（Otter 及以上）直接打开项目，同步后运行到真机。

APK 产物：`app/build/outputs/apk/debug/app-debug.apk`

## 路线图
- P0：采集、简洁首屏、设置/关于、单元测试、Debug APK（已完成首轮）
- P1：实证对照（系统数字 / 截图 OCR / UsageStats 自算）、导出（已完成首轮）
- P2：专业版（L2 页面级识别、标签、AI 分析，核心闭源规划中）
- GitHub 测试版 → 收集反馈 → 正式版

## 免责声明
本应用为个人时间记录工具，不提供任何医疗、法律或商业建议；使用中如遇系统厂商差异（如 HyperOS 后台限制）导致采集不全，
请通过 Issues 反馈。
