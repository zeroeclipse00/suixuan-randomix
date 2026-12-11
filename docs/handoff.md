# 功能基线交接与组员任务

## 1. 当前版本与验证边界

当前版本为 **0.6.0**。接手时使用 `v0.6.0` 的源码和该版本的交付清单。新增从模板创建的一轮不重复抽签，支持查看已抽顺序、切页恢复、耗尽提示和明确重开。普通转盘、小屏适配和结果揭示规则见[0.5.0 版本验证](testing/release-validation.md)。当前轮次操作与验证见[0.6.0 轮次验收](testing/rounds-validation.md)。

已实际完成 0.3→0.4 覆盖升级样本检查：旧表原列数据全部保持，新增历史工具列与原快照中的工具一致。此前 v2→v3 的数据保留、新模板表初始为空等证据保留在[模板与设置验证](testing/templates-settings-results.md)。旧阶段结果不计为本轮新增设备矩阵通过；当前工作衔接见[公开工作记录](process/work-log.md)。

已在同一宿主的新目录对固定提交完成[干净检出复现](testing/reproduction-check.md)：未复制私人配置或旧构建输出，关闭任务输出缓存，重新完成 69 JVM / 6 记录测试、lint 和 APK 构建。复用了宿主 SDK 与下载/转换缓存，尚需组员用自己的环境独立复核。

| 范围 | 实现边界 | 验证与后续边界 |
|---|---|---|
| 工程与五工具 | 既有转盘、硬币、骰子、灵感球、字母、共享保存/恢复 | 本轮 JVM、两种 API 的设备测试及 Debug 构建已通过，具体条件见验证页 |
| 模板创建 | 从已保存草稿创建，名称规范化唯一，明确导入示例 | 新建只编辑名称和预览草稿；改变选项先回转盘或创建后编辑 |
| 模板编辑 | 名称、候选增删改、上移/下移顺序，版本 CAS | 冲突/失败保留文本；确认放弃后才重新载入当前版本 |
| 模板套用/删除 | 确认覆盖草稿，套用复制，删除不清草稿或历史 | 以打开确认时的模板版本提交；过期操作拒绝 |
| 来源更新与另存 | 草稿保留来源 ID/版本/名称，更新原来源或保存独立模板 | 来源已删/变更时不静默覆盖，可另存或明确套用新版本 |
| 快照与升级 | Room v5 新增轮次与历史类型标记，快照 v3 可读 v1/v2 | 0.5→0.6 覆盖安装已核对旧业务表字段，并将原历史标记为普通抽取 |
| 完整设置 | 跟随系统/浅色/深色、减少动画、恢复上次工具、应用版本/离线说明 | 设置读写失败可见且可重试，读写失败注入、设置组件、实际路由与 Activity 重建检查通过；冷启动两种恢复行为也已验证 |
| 未保存输入 | 转盘/答案新增与编辑保护，模板表单重建保留，切页/退出确认 | 保存成功才清空/关窗；不同设备、键盘与大字体仍需扩展矩阵 |
| 历史 | SQL 每页 30 条、数据库筛选、锚点游标、加载更多/失败重试、全量清空和来源详情 | 已实现；125 条同时间样本的 UI/生命周期等设备覆盖由本轮结果页汇总 |
| 启动恢复 | 各工具最新记录最多 5 条，与历史页面解耦 | 启动不再全量解码历史；指定活动 ID 单独查找，异常保持可重试 |
| 不重复抽签 P1 | 模板详情开轮，保存当时名单和已抽顺序，原名单明确重开 | Room v5，结果与消耗同事务。历史清空不改变当前轮次 |
| 分享卡 P2 | 选做 | 未启动 |

## 2. 第一次接手与手工检查

1. 按[开发环境](development-environment.md)从干净 clone 配置自己的 JDK/SDK，不复制他人的工具目录、私人代理或 `local.properties`。
2. 执行 `:app:testDebugUnitTest :app:assembleDebug`，有设备时再执行 `:app:connectedDebugAndroidTest` 和 lint；记录真实数量、版本与限制。
3. 在转盘载入/添加候选，进入模板页，把已保存草稿创建为模板；编辑名称、选项和顺序，再确认套用，核对转盘与来源。
4. 修改转盘只改变草稿；到模板页明确选择“更新来源”或“另存”。删除源模板后，验证草稿和历史仍保留，不能再假装更新已删除来源。
5. 在编辑表单保持本地文本时制造外部版本更新，保存应报告冲突且保留文本；只有确认“放弃并重新载入”后才替换本地内容。
6. 进入设置切换三种外观、减少动画与恢复上次工具；重启核对。字母从转盘右上 **A—Z** 进入，同一位置切回。
7. 输入尚未保存内容后尝试切工具、模板、设置或返回；“继续编辑”应保留文本，明确放弃后才离开。
8. 在超过两页的同时间混合历史样本中加载更多、切换筛选、查看旧快照；保留筛选执行清空，确认删除全库且旧响应不复活记录。加载失败保留已加载页和原游标，重试同一页。
9. 对照[验收状态](testing/acceptance-status.md)、[架构](architecture.md)和[验收规格](testing/acceptance.md)认领尚未覆盖的条件，不重复分派已实现分页。

下文 Kotlin 路径均相对 `app/src/main/java/com/suixuan/app/`。Debug APK 仍在 `app/build/outputs/apk/debug/app-debug.apk`；本页不分发本机安装包或原始私有证据。

## 3. 共享接口与职责

### 3.1 页面与协调器

`ui/AppViewModel.kt` 统一处理抽取、保存、恢复、模板和设置；页面只接状态与动作：

- 五工具：`spin/flipCoin/rollDice/askMagicBall/drawLetter`；配置通过 `changeDiceCount/changeAnswerMode/addAnswer/editAnswer/removeAnswer`。
- 模板：`createTemplate/updateTemplate/deleteTemplate/applyTemplate/importExampleTemplates/updateSourceTemplate/refreshTemplates`。
- 设置：`setThemeMode/setReduceMotion/setRestoreLastTool/retryReadSettings`。
- 通用抽取恢复：`retrySave()`；动画结束只调用 `finishAnimation(drawId)`。
- 历史：`selectHistoryFilter/loadMoreHistory/retryHistory`；`HistoryUiState` 为分页、筛选、计数与错误的唯一页面状态。

`AppState` 的 `templates/templatesLoading/templateBusy/templateError/templateNotice/templateSuccessVersion` 表达模板状态。回调返回 true 仅表示校验/派发成功，表单等实际 `templateSuccessVersion` 递增才关闭；字段/版本冲突不清空本地输入。

`WheelScreen` 末尾的 `openTemplates/dirtyChanged` 回调接入根导航保护；输入非空或编辑变化即为未保存。模板表单使用稳定 ID 列表 Saver 保存名称、文本、顺序和预期版本；独立 Dialog 内滚动正文与固定操作适配短屏，取消改动先确认。

`ui/tools/ToolScaffold.kt` 的动画只展示已保存结果，busy/animating/pendingSave 时不揭示最终文本、图形或语义。来源名称与版本是用户可解释的快照，不是实时引用当前模板来改写过去。

### 3.2 数据与模板

`DecisionRepository` 定义位于 `data/SuixuanRepository.kt`，原草稿/历史/工具配置接口继续使用；新增模板摘要为：

```text
observeTemplates() -> Flow<List<DecisionTemplate>>
createTemplate(name, expectedDraftRevision) -> TemplateDraftResult
updateTemplate(id, expectedRevision, name, items) -> DecisionTemplate
deleteTemplate(id, expectedRevision)
applyTemplate(id, expectedTemplateRevision, expectedDraftRevision) -> DraftState
updateTemplateFromDraft(expectedDraftRevision) -> TemplateDraftResult
importExampleTemplates() -> Int
```

签名、挂起属性以源码为准。`data/TemplateStore.kt` 负责事务，`DecisionTemplate` 包含 ID、名称、版本、有序选项与更新时间。`DraftState.sourceTemplate` 和新抽取中的 `TemplateRef` 保存来源 ID、版本、名称；删除源模板不删除来源快照。

创建/另存严格从已保存草稿取选项，模板名去首尾空白并按规范化键唯一。更新采用 expectedRevision，套用原子复制候选与来源到草稿；更新来源会同步草稿关联到新版本。示例仅在用户明确导入时处理，同名/既有模板不覆盖，不在启动时播种。

Room schema v4 在模板与来源字段基线上为历史增加 `tool` 和 `(tool, sequence)` 索引。3→4 迁移用 Kotlin 读取旧快照回填工具，不使用 SQLite JSON 扩展；不重写旧快照、不重排旧提交序号。后续新增字段仍需提交 schema 和升级/事务检查，不能使用 destructive migration 清库。

Room v5 保留旧快照并追加 `isRound` 标记。新增 `draw_round` 保留活动轮次、原始来源快照、已抽顺序和本轮已提交结果。普通工具的启动恢复排除轮次结果，轮次进度由独立查询恢复。改动与复现条件见[轮次验收](testing/rounds-validation.md)。

### 3.3 偏好设置

`settings/AppSettings.kt` 定义 `ThemeMode.SYSTEM/LIGHT/DARK`、`reduceMotion`、`restoreLastTool` 和合法的 `lastTool`。`SettingsRepository.read/write` 通过 `SharedPreferencesSettingsRepository` 读取或提交整份偏好，错误交由协调器呈现；不能把写入失败显示成已保存。

设置与业务数据职责分开：主题和动画不改变随机规则；关闭恢复上次工具后从转盘启动；非法历史偏好值有明确回退。设置页通过实际安装包读取版本，包含离线与本地数据说明。

### 3.4 一次抽取不变量

同步关闭重复入口，冻结已保存输入，生成一次结果，先确认/提交再展示。提交不明按同 ID 查找，重试同一结果，不重新抽样；动画回调不写历史。新快照包含当时的来源，修改/删除模板或答案不改写旧记录。固定随机源仅用于测试。

### 3.5 SQL 分页与启动恢复

`data/HistoryStore.kt` 与 `ui/HistoryPagingController.kt` 分别负责数据库页与页面协调，新增仓储入口为：

```text
observeHistoryOverview() -> Flow<HistoryOverview>
historyPage(tool = null, cursor = null, pageSize = 30) -> HistoryPage
latestResults() -> List<StoredDraw>  // 最多 5 条，每种工具最新一条
```

第一页在事务内取得 COUNT/MAX 概览和锚点，以提交序号倒序读取 30 条；多查一条仅用于判断后续页。`HistoryCursor(tool, anchorSequence, beforeSequence)` 固定筛选和锚点，之后查询只取锚点以内、上一页末尾之前的记录。相同时间戳不影响顺序，游标不得跨筛选使用，不以 OFFSET 或全量本地过滤代替 SQL 分页。

概览 COUNT/MAX 因新增、清空或容量裁剪变化时，当前分页窗口失效，保留筛选并从首屏重新载入。筛选切换、失效重载与清空通过 generation 取消/拒绝迟到响应，不能把旧页追加到新窗口。加载更多失败保留已加载行与失败游标，重试同一页；概览本身失败则重新订阅概览。

`HistoryUiState` 同时携带全库/筛选数量、已加载行、初次/更多加载状态、下一游标和错误。`AppState.history` 现在只是已加载页的兼容派生值，不再代表全库数量；不要用它判断“总共只有这些记录”。旧 `observeHistory()` 保留兼容用途，应用页面和启动恢复不再依赖全量快照解码。

启动通过 `latestResults()` 有界读取各工具最新记录；恢复指定活动结果时按 ID 查询。历史页自己的游标与生命周期恢复不需要重新生成随机结果。新分页界面将标题/筛选/状态与行放在同一滚动列表，避免大字体头部挤占正文。

## 4. 真实剩余工作

| 工作包 | 修改范围 | 完成条件 |
|---|---|---|
| 仍未执行的设备/可访问性矩阵 | UI、生命周期、设置与相关测试 | 按验收状态补 API/尺寸/字体、读屏、键盘与故障条件；已运行条件保留证据，未运行不写通过 |
| 组员环境复现 | 构建、环境、固定版本与交接说明 | 使用各自环境按说明重新构建、安装和验收，记录提交、命令与结果 |
| 课程提交 | 公开过程、阶段 Token、视频与报告 | 核对[交付版本](testing/release-validation.md)和本地清单，在课程指定渠道交付；如需过程明细，单独审查并受控提供 |

各成员可按数据与领域、界面、集成测试协作，共享协议、迁移、Gradle、导航与 ViewModel 由集成人审阅。0.6.0 按课程交付需求先实现 P1，P2 留在选做清单。组员独立环境和实体设备继续按验收条件检查。

## 5. UI 自动化入口

| 范围 | 关键 testTag |
|---|---|
| 转盘与保护 | `wheelList`、`candidateInput`、`clearCandidateInput`、`wheelTemplates`、`editCandidateInput`、`saveCandidateEdit`、`discardCandidateChanges` |
| 模板列表 | `templatesList`、`templateCreate`、`templateCard_<id>`、`templateApply_<id>`、`templateEdit_<id>`、`templateDelete_<id>` |
| 模板表单 | `templateEditorList`、`templateNameInput`、`templateSave`、`templateCancel`、`templateFormError` |
| 模板选项 | `templateNewItemInput`、`templateAddItem`、`templateItemInput0..N`、`templateMoveUp0..N`、`templateMoveDown0..N`、`templateRemoveItem0..N` |
| 确认与恢复 | `templateConfirmApply`、`templateConfirmDelete`、`templateReload`、`templateConfirmReload`、`templateDiscardChanges` |
| 来源/示例 | `templateUpdateSource`、`templateConfirmUpdateSource`、`templateSaveAs`、`templateImportExamples`、`templateConfirmImport` |
| 设置 | `themeSYSTEM`、`themeLIGHT`、`themeDARK`、`reduceMotion`、`restoreLastTool`、`retrySettings`、`appVersion` |
| 历史分页 | `historyList`、`historyLoadMore`、`historyRetry`、`historyTotalCount`、`historyFilterCount`、`historyLoadedCount`、`historyItem_<drawId>` |
| 历史筛选/清理 | `historyFilterAll`、`historyFilter<TOOL>`、`historyClear`、`historyConfirmClear`、`historyEmpty`、`historyEnd` |
| 导航放弃确认 | `discardNavigation`、`keepEditing` |

LazyColumn 中未组合的条目应通过列表 tag 使用 `performScrollToNode`，不能直接对不存在的条目调用 `performScrollTo`。小屏人工检查须包含键盘弹出、长模板名/选项、版本冲突提示和 Dialog 固定底操作。源码审阅与构建通过不能代替设备覆盖。

## 6. 过程与隐私

原始对话、逐调用量、实验原始记录、本机配置和原始截图保持私有。公开只记录功能进度、设计决策、验证摘要与聚合用量；任务/工作编号衔接私有证据，不公开身份或会话标识。

普通 JSONL 同步仅需 Python 标准库；压缩 `.jsonl.zst` 的可选内置模块或固定版本备用依赖见[压缩日志说明](process/compressed-sessions.md)。缺依赖、边界丢失或来源覆盖减少时明确失败并保留已有导出；未知/漏源不当作零，也不根据总差额捏造明细。记录工具依赖与 Android 运行依赖分开。

更新功能状态与验收时保留真实失败、修复和限制。最终测试数字、证据与固定交付版本由本轮实际结果填写，不复制旧版本总数充当当前结果。
