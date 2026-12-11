# 随选 Suixuan

[![Android framework checks](https://github.com/zeroeclipse00/suixuan-randomix/actions/workflows/android.yml/badge.svg)](https://github.com/zeroeclipse00/suixuan-randomix/actions/workflows/android.yml)

基于 AppForge `RandomixDecisionMaker` 选题设计的离线随机决策工具箱，包含转盘、硬币、骰子、灵感球、字母抽取、情境模板、历史记录和本地偏好设置。

**当前版本为 0.6.0。** 从情境模板可以开启一轮不重复抽签。每个选项每轮只会抽中一次，已抽顺序与剩余名单可恢复。普通转盘、四种独立抽取工具、模板、历史与设置仍可从原入口使用。操作路径和验收见[不重复抽签](docs/testing/rounds-validation.md)。

字母入口位于转盘首页右上角的 **A—Z**，同一位置可切回转盘。模板和设置从顶栏图标进入；转盘也提供模板入口。输入尚未保存时，切页或退出会先提示确认。

历史页分别显示全库总数、筛选数量与已加载数，点击“加载更多”读取下一页。筛选和游标由数据库查询驱动；新增、清空或容量裁剪使概览变化时重新载入首屏，保留筛选，不混合两次历史窗口。

## 文档导航

| 文档 | 主要回答的问题 |
|---|---|
| [方案总览](实验2-随选-模块化任务方案.md) | 做什么、当前状态与阅读顺序 |
| [需求与范围](docs/requirements.md) | 课程约束、用户场景、核心与选做功能 |
| [架构与数据](docs/architecture.md) | 数据模型、接口、抽取状态和恢复规则 |
| [模块任务](docs/modules.md) | 每个模块要实现什么、依赖什么、如何完成 |
| [UI 与交互](docs/ui-design.md) | 页面、导航、视觉和异常状态 |
| [实施阶段](docs/implementation.md) | 按依赖组织工作，不设时间任务表 |
| [开发环境搭建](docs/development-environment.md) | 组员从干净克隆配置 JDK/SDK、构建、测试与设备排查 |
| [功能与框架交接](docs/handoff.md) | 当前版本、共享接口、迁移和接手步骤 |
| [框架验证结果](docs/testing/framework-results.md) | 已验证框架基线与限制；新增功能回归结果另据实际记录更新 |
| [五工具验证结果](docs/testing/tools-results.md) | 0.2.0 测试、迁移、小屏交互、实际问题与限制 |
| [模板与设置验证](docs/testing/templates-settings-results.md) | 0.3.0 模板/设置、100 项测试、升级与实际问题 |
| [历史分页验证](docs/testing/pagination-validation.md) | 0.4.0 SQL 分页、启动恢复、升级和实际矩阵结果 |
| [干净检出复现](docs/testing/reproduction-check.md) | 固定提交、缓存复用边界、重新构建与测试结果 |
| [0.5.0 版本验证](docs/testing/release-validation.md) | 小屏与语义改进、覆盖安装及交付核对 |
| [0.6.0 不重复抽签](docs/testing/rounds-validation.md) | 开轮、抽取、恢复、耗尽、重开与历史说明 |
| [验收状态](docs/testing/acceptance-status.md) | 已覆盖条件、证据与剩余验收范围 |
| [测试与验收](docs/testing/acceptance.md) | 需求对应测试、关键场景与通过条件 |
| [公开过程记录](docs/process/README.md) | 已完成工作、Token 口径与隐私边界 |

## 技术路线

Kotlin、Jetpack Compose、Material 3、ViewModel 和 Room。固定依赖版本、独立搭建和任务入口见开发环境文档。

五类工具均使用本地逻辑与存储，不在应用内调用大模型。首次构建需下载官方依赖，网络与缓存配置见开发环境文档。

## 运行框架

按开发环境文档配置 JDK/SDK 后，Windows 可运行：

```powershell
.\scripts\android.ps1 :app:testDebugUnitTest :app:assembleDebug
```

macOS/Linux 使用 `./gradlew :app:testDebugUnitTest :app:assembleDebug`。Debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。连接设备后再运行 `:app:connectedDebugAndroidTest`，详细步骤见开发环境文档。

## 开发轨迹与隐私

本仓库保留脱敏的实际工作摘要、功能状态、验证说明和聚合 Token 统计。原始对话、逐响应用量、会话标识、个人路径、课程附件及原始截图保留在本地，受 `.gitignore` 排除。详见[记录与公开规则](docs/process/privacy-and-recording.md)。

普通 JSONL 记录使用 Python 标准库；`.jsonl.zst` 的读取按[压缩日志说明](docs/process/compressed-sessions.md)使用可选的内置模块或固定版本依赖。这些仅属于开发记录工具，不是 Android 运行依赖：

```powershell
python scripts/sync_vibe_trace.py
python scripts/export_public_usage.py
```

同步工具需要先配置本地会话来源与记录边界；克隆仓库后不能直接获得原作者的私有记录。配置方式和示例见[工具使用说明](docs/process/tooling.md)。缺失压缩依赖、找不到正式边界或来源覆盖减少时明确失败并保留已有账本，不把漏源记为零。公开导出只保留阶段、调用数量和聚合用量，不复制原始对话或标识。

## 选题来源与实验交付

- [AppForge 任务列表](https://github.com/AppForge-Bench/AppForge/blob/main/tasks/tasks.json)
- [Randomix 原项目](https://github.com/m-i-n-a-r/randomix)
- [AppForge 参考论文](https://arxiv.org/abs/2510.07740)

课程最终交付包含源码与开发轨迹、1—2 分钟演示视频，以及不超过 6 页的开发过程、Token 消耗和 AI 使用反思报告。原课件和论文附件不随仓库分发。
