# 功能基线交接与组员任务

## 1. 当前版本与验证边界

当前代码版本为 **0.2.0**：在原框架和转盘纵向流程上补充 ST-04 的四工具界面、持久化配置及跨工具协调。本轮 39 个 JVM 与 19 个 API 35 设备测试全部通过，lint 为 0 错误；真实 v1→v2 升级的数据逐字段保留已验证。已形成可继续分工的五工具基线，不能据此宣布全部 P0 或完整实验验收。

本轮环境、具体覆盖与警告见[五工具验证](testing/tools-results.md)，早期基线见[框架结果](testing/framework-results.md)，工作衔接见[公开工作记录](process/work-log.md)。

| 范围 | 0.2.0 代码边界 | 本轮交接状态 |
|---|---|---|
| 工程 | 单 app、固定依赖、官方 Wrapper、版本号 0.2.0 | 本地构建、安装、测试与 lint 通过 |
| 领域 | 五类随机逻辑、输入校验、可替换随机源、角度公式、内置默认答案 | 20 项领域测试通过 |
| 数据 | 草稿、结果快照、幂等、提交序号、1000 条历史、版本化工具配置 | 15 项 Room 设备测试及真实覆盖安装迁移通过 |
| 转盘 | 候选增删改、示例、真实抽取、保存后动画、重试 | 原流程回归与普通动画截图检查通过 |
| 硬币 | 正反面、简短二维翻转、结果与历史 | 设备流程、跨工具隔离及普通动画检查通过 |
| 骰子 | 1—3 个独立六面骰、数量保存、点阵、总和 | 三骰设备流程及重启后相同结果恢复通过 |
| 灵感球 | 默认池、自定义模式、答案增删改、空池禁用/不回退、单项合法 | 空池、唯一答案及修改不改旧历史设备流程通过 |
| 字母 | A—Z 独立揭示，转盘首页右上角 A—Z/转盘切换 | 领域 A/Z 边界及设备抽取/切换隔离通过 |
| 历史 | 五类结果、工具筛选、快照详情、清空确认 | 筛选/快照设备流程通过；数据库分页仍待完善 |
| 协调 | 按工具隔离结果、统一保存重试、按请求 ID 结束展示、配置启动读取 | 19 项 ViewModel 测试通过；含延迟和失败注入 |
| 设置 | 减少动画、上次工具保存、跟随系统浅深色 | 已有实现；独立浅/深/跟随系统选择仍待做 |
| 模板及选做 | 模板页/目的地保留供后续实现，导航入口暂不展示 | 模板 P0 未完成；不重复抽签 P1、分享卡 P2 未启动 |

## 2. 第一次接手

1. 按[开发环境](development-environment.md)从干净 clone 配置自己的 JDK/SDK，不复制其他成员的工具目录、私人代理或 `local.properties`。
2. 执行 `:app:testDebugUnitTest :app:assembleDebug`，有设备时再执行 `:app:connectedDebugAndroidTest` 与人工检查；记录真正执行数量和限制。
3. 安装后载入转盘示例并抽取，分别进入硬币、骰子、灵感球；字母通过首页右上 **A—Z** 进入，同一位置切回转盘。再查看按工具筛选和快照详情；模板入口暂不展示。
4. 对灵感球启用空自定义池，确认不能抽取；添加、编辑、删除答案并重启，确认配置与历史分别符合规则。
5. 阅读[架构契约](architecture.md)、[模块任务](modules.md)和[验收矩阵](testing/acceptance.md)，认领剩余模块后再改共享入口。

应用主要入口、配置与领域路径都相对于 `app/src/main/java/com/suixuan/app/`。构建产物仍在 `app/build/outputs/apk/debug/app-debug.apk`；本页不分发本机 APK 或私有证据。

## 3. 共享接口与不可破坏的规则

### 状态与页面

`ui/AppViewModel.kt` 维护 `AppState`、当前工具、可编辑状态和结果隔离。页面只接收状态与动作回调，不直接使用随机源或仓储：

- 硬币：`flipCoin()`；骰子：`rollDice()`、`changeDiceCount(count)`。
- 灵感球：`askMagicBall()`、`changeAnswerMode(custom)`、`addAnswer/editAnswer/removeAnswer`。
- 字母：`drawLetter()`；通用恢复：`retrySave()` 与 `finishAnimation(drawId)`。
- `toolConfig` 包含递增版本、骰子数、自定义模式和答案列表；`savingConfig` 纳入统一禁用条件。
- `pendingSave` 表示保存尚未确认，`pendingTool` 用于跨页面提示；换页面不能丢掉待确认操作。

`ui/tools/ToolScaffold.kt` 提供可滚动正文、固定底部按钮、结果/错误区和揭示动画。`busy/animating/pendingSave` 时不展示最终文字、图形或语义；动画仅揭示已保存结果，并按相同 request ID 通知结束。减少动画直接揭示，不改变概率和抽样次数。

答案新增/编辑回调返回成功仅表示校验与派发成功。表单通过工具配置新版本及实际保存内容确认成功后才清空/关闭；失败保留输入。后续修改不得把它简化为“点击保存立即关窗”。

### 仓储与迁移

`data/DecisionRepository` 的实际定义位于 `data/SuixuanRepository.kt`：

```kotlin
observeDraft(): Flow<DraftState>
observeHistory(): Flow<List<StoredDraw>>
observeToolConfiguration(): Flow<ToolConfiguration>
saveDraft(expectedRevision, items): DraftState
saveToolConfiguration(expectedRevision, diceCount, useCustomAnswers, customAnswers): ToolConfiguration
commit(result): StoredDraw
find(drawId): StoredDraw?
clearHistory()
```

以上仅为阅读摘要，签名与挂起属性以源码为准。增加仓储能力时同步真实实现、测试替身、容器与迁移，不能只改 UI。schema v2 新增工具配置；迁移保留原有草稿和历史，后续新增模板不得使用 destructive migration 清库。

### 一次抽取

1. 同步关闭重复入口，冻结当前已保存输入，生成唯一请求与结果。
2. 统一协调器先查询/提交；提交不明时按同 ID 确认，失败重试同一结果，不能重新抽样。
3. 数据确认成功后显示相同结果的动画；动画回调不创建请求或写历史。
4. 来源答案修改不改写旧快照；清空历史不删草稿和配置，也不能被旧回调重新填回。

固定随机源只用于测试。正式操作和演示不预定答案，任何合法随机结果都能继续操作流程。

## 4. 后续可独立认领的工作包

| 工作包 | 主要修改范围 | 出口 |
|---|---|---|
| 模板 P0 | `ui/tools/TemplatesScreen.kt`、模板实体/仓储与迁移；集成人扩展共用入口 | 保存、套用、更新、另存、删除与版本；草稿和模板分离，旧快照不变 |
| 历史完整性 | `ui/history/HistoryScreen.kt`、查询接口 | 真正分页、容量边界、长快照和清理恢复验证；不把 LazyColumn 当作数据库分页 |
| 设置/可访问性 | 主题与设置入口、相关页面 | 独立主题选项、完整读屏标签、大字体和键盘/返回覆盖 |
| 测试与集成 | 协调器测试、Room 迁移/故障、UI 与设备测试 | 五工具防连点、保存失败重试、跨工具恢复、配置持久化和旧数据升级证据 |
| 复现与交付 | 运行说明、验证摘要、视频/报告素材 | 固定版本复现、阶段 Token 表、真实演示；不把私有原始对话公开 |

P0 全部验证后才启动不重复抽签；分享卡是其后的可选项。两人或三人团队可按领域/数据、UI、集成测试合并职责，公共类型、Gradle、导航与 ViewModel 由集成人统一审阅。

## 5. 关键 UI 检查与定位

| 定位 | 稳定 testTag |
|---|---|
| 工具主操作 | `coinDraw`、`diceDraw`、`magicDraw`、`letterDraw` |
| 字母/转盘切换 | `modeLetter`、`modeWheel` |
| 骰子数量 | `diceCount1`、`diceCount2`、`diceCount3` |
| 自定义模式/新增 | `customAnswerMode`、`answerInput`、`addAnswer` |
| 答案编辑/删除 | `editAnswer_<id>`、`deleteAnswer_<id>`、`editAnswerInput`、`saveAnswer`、`confirmDeleteAnswer` |
| 结果与故障 | `toolResult`、`toolError`、`retrySave` |

在 360×640 短屏上，正文可滚动且底部抽取按钮固定。灵感球输入与长列表可能位于首屏下方，自动化应先滚动到输入/条目；人工须检查键盘弹出后可达性。三骰要核对每颗点阵、文字总和和大字体；所有工具在揭示前检查可见文字及无障碍语义均不泄漏结果。

布局和动画源码审阅不能替代设备验证。实际测试数字、设备/API、失败修复、截图条件和未覆盖项目见五工具验证；下一轮按新增范围补证据，不沿用本轮结果冒充全面覆盖。

## 6. 过程与隐私

原始对话、逐调用量、实验原始记录、本机配置和原始截图保持私有。公开只记录功能进度、设计决策、验证摘要与聚合用量；任务/工作编号用于衔接私有原始证据，不公开身份或会话标识。

模块完成后更新真实状态、相关验收和工作记录。没有运行的检查保留“待验证”，已有失败追加修复与回归，不删改历史来改善描述。
