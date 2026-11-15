# 功能基线交接与组员任务

## 1. 当前版本与验证边界

当前代码版本为 **0.3.0**，推进 ST-05 的模板、来源快照、完整偏好设置和未保存输入保护。本轮 55 项 JVM 和 45 项设备测试全部通过，构建通过、lint 零错误。详细条件与限制见[模板与设置验证](testing/templates-settings-results.md)，不能外推为全设备或全部 P0 验收完成。

已实际完成 v2→v3 覆盖升级样本检查：原草稿、7 条历史与工具配置逐字段保留，新模板表初始为 0，不自动播种示例。设备联合检查已通过，剩余限制以[公开工作记录](process/work-log.md)及其验证链接为准。0.2.0 的历史证据见[五工具验证](testing/tools-results.md)，更早基线见[框架结果](testing/framework-results.md)。

| 范围 | 0.3.0 实现边界 | 验证与后续边界 |
|---|---|---|
| 工程与五工具 | 既有转盘、硬币、骰子、灵感球、字母、共享保存/恢复 | 100 项测试覆盖本轮与已有路径，具体层次见结果页 |
| 模板创建 | 从已保存草稿创建，名称规范化唯一，明确导入示例 | 新建只编辑名称和预览草稿；改变选项先回转盘或创建后编辑 |
| 模板编辑 | 名称、候选增删改、上移/下移顺序，版本 CAS | 冲突/失败保留文本；确认放弃后才重新载入当前版本 |
| 模板套用/删除 | 确认覆盖草稿，套用复制，删除不清草稿或历史 | 以打开确认时的模板版本提交；过期操作拒绝 |
| 来源更新与另存 | 草稿保留来源 ID/版本/名称，更新原来源或保存独立模板 | 来源已删/变更时不静默覆盖，可另存或明确套用新版本 |
| 快照与升级 | 新抽取保存来源信息，旧历史仍可读取；Room schema v3 | 升级样本保留已验证；精确旧 schema、来源快照、CAS 与回滚设备回归通过 |
| 完整设置 | 跟随系统/浅色/深色、减少动画、恢复上次工具、应用版本/离线说明 | 设置读写失败可见且可重试，读写失败注入、设置组件、实际路由与 Activity 重建检查通过；冷启动两种恢复行为也已验证 |
| 未保存输入 | 转盘/答案新增与编辑保护，模板表单重建保留，切页/退出确认 | 保存成功才清空/关窗；不同设备、键盘与大字体仍需扩展矩阵 |
| 历史 | 五工具筛选、快照详情、清空、最多 1000 条 | 数据库分页尚未完成，LazyColumn 不等于分页查询 |
| 选做 | 不重复抽签 P1、结果分享卡 P2 | 未启动，不在交付中宣称已实现 |

## 2. 第一次接手与手工检查

1. 按[开发环境](development-environment.md)从干净 clone 配置自己的 JDK/SDK，不复制他人的工具目录、私人代理或 `local.properties`。
2. 执行 `:app:testDebugUnitTest :app:assembleDebug`，有设备时再执行 `:app:connectedDebugAndroidTest` 和 lint；记录真实数量、版本与限制。
3. 在转盘载入/添加候选，进入模板页，把已保存草稿创建为模板；编辑名称、选项和顺序，再确认套用，核对转盘与来源。
4. 修改转盘只改变草稿；到模板页明确选择“更新来源”或“另存”。删除源模板后，验证草稿和历史仍保留，不能再假装更新已删除来源。
5. 在编辑表单保持本地文本时制造外部版本更新，保存应报告冲突且保留文本；只有确认“放弃并重新载入”后才替换本地内容。
6. 进入设置切换三种外观、减少动画与恢复上次工具；重启核对。字母从转盘右上 **A—Z** 进入，同一位置切回。
7. 输入尚未保存内容后尝试切工具、模板、设置或返回；“继续编辑”应保留文本，明确放弃后才离开。
8. 阅读[架构](architecture.md)、[模块任务](modules.md)与[验收矩阵](testing/acceptance.md)，只把有真实证据的行为标为已验证。

下文 Kotlin 路径均相对 `app/src/main/java/com/suixuan/app/`。Debug APK 仍在 `app/build/outputs/apk/debug/app-debug.apk`；本页不分发本机安装包或原始私有证据。

## 3. 共享接口与职责

### 3.1 页面与协调器

`ui/AppViewModel.kt` 统一处理抽取、保存、恢复、模板和设置；页面只接状态与动作：

- 五工具：`spin/flipCoin/rollDice/askMagicBall/drawLetter`；配置通过 `changeDiceCount/changeAnswerMode/addAnswer/editAnswer/removeAnswer`。
- 模板：`createTemplate/updateTemplate/deleteTemplate/applyTemplate/importExampleTemplates/updateSourceTemplate/refreshTemplates`。
- 设置：`setThemeMode/setReduceMotion/setRestoreLastTool/retryReadSettings`。
- 通用抽取恢复：`retrySave()`；动画结束只调用 `finishAnimation(drawId)`。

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

Room schema v3 包含模板与草稿来源字段，迁移保留旧数据；快照解码兼容旧结果。后续新增字段仍需提交 schema 和有意义的升级/事务检查，不能使用 destructive migration 清除队友数据。

### 3.3 偏好设置

`settings/AppSettings.kt` 定义 `ThemeMode.SYSTEM/LIGHT/DARK`、`reduceMotion`、`restoreLastTool` 和合法的 `lastTool`。`SettingsRepository.read/write` 通过 `SharedPreferencesSettingsRepository` 读取或提交整份偏好，错误交由协调器呈现；不能把写入失败显示成已保存。

设置与业务数据职责分开：主题和动画不改变随机规则；关闭恢复上次工具后从转盘启动；非法历史偏好值有明确回退。设置页通过实际安装包读取版本，包含离线与本地数据说明。

### 3.4 一次抽取不变量

同步关闭重复入口，冻结已保存输入，生成一次结果，先确认/提交再展示。提交不明按同 ID 查找，重试同一结果，不重新抽样；动画回调不写历史。新快照包含当时的来源，修改/删除模板或答案不改写旧记录。固定随机源仅用于测试。

## 4. 真实剩余工作

| 工作包 | 修改范围 | 完成条件 |
|---|---|---|
| 历史分页 | 历史查询仓储与 `ui/history/HistoryScreen.kt` | 真正分批读取、稳定游标与筛选，清理/新增后边界不重不漏 |
| 多设备与可访问性矩阵 | UI、生命周期、设置与相关测试 | API 26/35、不同尺寸/字体、读屏、键盘、返回、进程恢复和故障覆盖；未运行条件写明 |
| 干净克隆复现 | 构建、环境、固定版本与交接说明 | 使用独立环境按说明重新构建/安装/验收，不依赖个人缓存或私有配置 |
| 实验最终交付 | 公开过程、阶段 Token、视频与报告 | 固定同一提交，1—2 分钟真实演示、不超过 6 页报告及实际反思；受控交接原始证据 |

P0 未全部验收前不启动 P1/P2。各成员可按数据/领域、UI、集成测试协作，共享协议、迁移、Gradle、导航与 ViewModel 由集成人统一审阅。模板和三种主题已经实现，不再当作待开发占位任务分派。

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
| 导航放弃确认 | `discardNavigation`、`keepEditing` |

LazyColumn 中未组合的条目应通过列表 tag 使用 `performScrollToNode`，不能直接对不存在的条目调用 `performScrollTo`。小屏人工检查须包含键盘弹出、长模板名/选项、版本冲突提示和 Dialog 固定底操作。源码审阅与构建通过不能代替设备覆盖。

## 6. 过程与隐私

原始对话、逐调用量、实验原始记录、本机配置和原始截图保持私有。公开只记录功能进度、设计决策、验证摘要与聚合用量；任务/工作编号衔接私有证据，不公开身份或会话标识。

更新功能状态与验收时保留真实失败、修复和限制。最终测试数字、证据与固定交付版本由本轮实际结果填写，不复制旧版本总数充当当前结果。
