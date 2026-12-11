# 实际验收状态（0.6.0）

0.6.0 实现模板独立轮次与不重复抽签。轮次新增场景和覆盖安装数据见[轮次验收](rounds-validation.md)。本页 0.4.0、0.5.0 的证据保留原执行条件。

0.5.0 的补充验收记录于 2026 年 12 月 11 日，Asia/Shanghai。0.5.0 覆盖安装保留旧版四张业务表，实际 320dp 宽、2.0 倍字体下完成三骰抽取。API 26 和 35 各通过同一套 63 项设备用例，含新增的转盘揭示、短屏结果定位和骰子数量测试。当前版本的详细条件见[交付验证](release-validation.md)，下表中的 0.4.0 数据按历史批次保留。

统计日期：**2026 年 11 月 20 日，Asia/Shanghai**。本页对照 [AC01—AC21 完整规格](acceptance.md)记录已观察证据与未覆盖条件，不用测试数量计算需求覆盖率，也不把某个平台的通过外推为全部 P0 或课程最终交付完成。

## 1. 本页采用的证据边界

| 范围 | 当前已观察结果 | 尚待补充 |
|---|---|---|
| 最终 0.4.0 联测 | 69 项 JVM、API 35/26 各 60 项设备测试、6 项记录脚本测试全部通过，lint 零错误 | 仍限已执行条件，不能把同套用例在两种 API 的执行数当作两套独立用例 |
| 运行环境 | Windows 宿主、JDK 18，固定 Gradle/AGP；API 35 与 API 26 AOSP x86_64 模拟器 | 其他真机/系统/宿主仍未覆盖 |
| 升级 | 真实 0.3→0.4 覆盖安装样本中，旧表原列保持，工具列与旧快照一致 | 设备矩阵与独立环境上的升级行为仍按实际结果扩展 |
| 复现与交付 | 同一宿主的固定提交干净检出已重新完成构建、69 JVM / 6 记录测试和 lint，缓存边界见[复现记录](reproduction-check.md) | 组员自己的环境、最终演示视频和报告尚未完成 |

本轮结果由[分页验证](pagination-validation.md)补充最终批次、设备条件、构建和 lint 详情。历史结果分别保留在 [0.1.0 框架](framework-results.md)、[0.2.0 五工具](tools-results.md)、[0.3.0 模板与设置](templates-settings-results.md)；这些页面中的当时限制不能当作当前仍未实现，也不能把历史通过数重复相加。

“限定条件已覆盖”只说明下表列出的行为在已注明测试/设备条件下有证据；“部分”表示该 AC 仍有明确子条件或最终确认未完成；“不适用，未启动”用于 P1/P2，既不计为通过，也不记为失败。

## 2. AC01—AC21 实际矩阵

证据编号对应下一节的真实源码和结果页。测试类名表示可以定位的检查，测试源码存在本身不等于执行通过；新增修复批次以本页首节和最终结果页为准。

| AC | 当前状态 | 已有实际证据 | 仍未覆盖或待确认的条件 |
|---|---|---|---|
| **AC01** 构建、安装、启动与复现 | **部分** | 本地固定工具链构建、安装、启动已有结果，API 26/35 条件明确；同一宿主新目录的固定提交干净检出重新构建通过（E14） | 复用了宿主 JDK/SDK 和依赖缓存，关闭了任务输出缓存；未在新检出的 APK 上重跑设备测试，其他宿主/组员环境仍待补 |
| **AC02** 空池、单项和数量边界 | **部分** | `InputValidatorTest` 验证空草稿/空抽取、20/21 项及 Unicode 长度；`DrawEngineTest` 验证单项不消耗随机源；灵感球空池/单项有真实 UI 证据（E01、E09） | 20 项转盘在真实设备上的完整编辑、长标签与小屏可操作性尚未逐项验收；不能由纯逻辑边界推出全部 UI 通过 |
| **AC03** 候选增删改、取消和草稿 | **部分** | 校验保留 ID/顺序、规范化重复与不可变列表；草稿 CAS/整体写入、数据库重开；未存转盘输入导航保护已有证据（E01、E05、E12） | 转盘每种增/改/删/取消路径的完整设备组合仍待补；模板选项编辑测试不直接等同于转盘候选编辑测试 |
| **AC04** 指针、索引、文字、历史一致 | **部分** | `WheelGeometryTest` 对 N＝1/2/3/7/20 的全部索引及负角、多圈起点作数学角度断言；实际转盘抽取/历史和标准示例截图已检查（E02、E09、E14） | **没有逐个 N、逐个索引执行 Canvas 像素/标签渲染验证。** 数学公式通过与标准示例截图不能写成所有扇区实际显示都已通过 |
| **AC05** 门禁、幂等与保存失败 | **限定条件已覆盖** | VM 可控延迟/故障覆盖连点、回滚后同 envelope 重试、提交响应丢失和旧回调；Room 检查同 ID 幂等及内容冲突、非法结果不落库（E03、E05） | 最终两种 API 联测已归档；这些是可控故障与指定设备证据，不外推为所有系统故障场景 |
| **AC06** 硬币两面与保存一致 | **限定条件已覆盖** | `DrawEngineTest` 固定源覆盖正反两面及 2 的抽样边界；真实工具流程核对结果、历史和跨页隔离，普通动画有实际截图检查（E01、E09、E14） | 其他 API/真机、字号和读屏扩展见 AC15/16，不将本行证据描述为全设备覆盖 |
| **AC07** 骰子数量、点阵、总和 | **部分** | 领域测试覆盖 1/2/3 骰、独立抽样与点数数组/总和；真实三骰操作、文字总和、配置与重启恢复有证据（E01、E06、E09、E14） | 1/2 骰完整 UI 路径及六种点阵逐值视觉核对、各字号/设备组合尚未全部执行；不能把数组正确当作全部点阵像素正确 |
| **AC08** 默认/自定义答案池 | **限定条件已覆盖** | 空自定义不回退、唯一答案不额外随机、模式配置重开、答案更改不写旧快照；真实 UI 执行空池禁用、唯一答案、编辑后历史保持（E01、E03、E06、E09） | 长答案/长列表的界面条件见 AC15；逻辑边界证据与产品界面证据分开，不扩大已有测试的含义 |
| **AC09** A—Z 与模式隔离 | **限定条件已覆盖** | A/Z 边界、26 的抽样范围；VM/真实工具流程验证字母类型与各工具独立结果，切换保留候选（E01、E03、E09） | 不声称其他设备/字体已经覆盖；扩展条件见 AC15/16 |
| **AC10** 模板 CRUD、套用与版本 | **限定条件已覆盖** | `TemplateRepositoryTest` 验证创建、更新来源、另存、双 CAS、重名、示例幂等和事务回滚；`TemplateFlowTest` 真实执行创建/套用/删除、外部冲突保留文本、确认重新载入、排序/重建与取消不落库（E07、E10） | 最大候选/长名称与更多设备的交互矩阵仍待扩展；本轮最终两种 API 联测已确认 |
| **AC11** 历史筛选、详情、清理、容量与分页 | **部分** | SQL 页测试覆盖同时间戳无重漏、工具筛选与分离计数、锚点隔离、容量裁剪、清空；分页 VM 验证失败同游标重试与迟到响应拒绝；125 条真实 UI 流程加载、切滤、快照和清空已纳入首轮 API 35（E04、E05、E08、E11） | 概览失败后切滤重订阅及首屏失败重试已通过最终 JVM 回归，API 26/35 设备批次通过；未执行的设备/交互组合仍须补充 |
| **AC12** 快照不可变、来源删除 | **限定条件已覆盖** | 请求深拷贝/不可变集合、调用方后续修改；模板改名/删除、答案编辑/模式变化不改旧结果；真实模板和答案 UI 历史快照检查（E01、E05—E07、E09、E10） | 当前证据对应既有来源/答案/草稿路径；后续更改快照字段或新增可变集合时随修改回归，不把计划功能计入覆盖 |
| **AC13** 重启后持久化与有界恢复 | **部分** | 草稿/配置/模板数据库重开，设置重建与冷启动，旧版迁移；SQL `latestResults` 每工具最新、最多 5 条，启动不全量解码；分页 60 条重建后继续 90 条有 API 35 证据（E03、E05—E08、E11、E12、E14） | 启动最新结果恢复失败后显式重试、新抽取不丢其他工具恢复已通过最终 JVM；未逐个工具/每种进程终止时机跑完整设备矩阵 |
| **AC14** 后台、重建、中断与迟到响应 | **部分** | VM 模拟提交前后延迟、跨页、旧恢复/动画回调；真实历史后台前台与 Activity 重建、模板表单重建、设置返回有证据；清空后旧页不复活（E03、E04、E10—E12） | 尚未对五工具每个提交阶段逐项执行进程终止/动画中断组合；最终两种 API 回归已执行；完整进程终止组合仍待补 |
| **AC15** 文本、字号、屏幕、键盘和返回 | **部分** | API 35 标准短屏工具操作与键盘检查，设置和历史的 1.3 倍字体横屏局部检查。0.5.0 增加 320dp、2.0 倍字体的实际三骰操作和短屏转盘回归（E09、E10、E12、E14） | 其他工具与模板的字号/尺寸/方向组合、实体设备、长文本和实际读屏仍需复核 |
| **AC16** 减少动画与可读语义 | **部分** | 减少动画设置、真实直接揭示与普通动画已检查。0.5.0 的 Compose 回归检查动画期间隐藏最终结果，结果文字具有礼貌播报语义（E03、E09、E12、E14） | TalkBack 的实际朗读顺序、重复播报和完整结果仍待复核 |
| **AC17** 需求到实际工作的追溯 | **部分** | 需求/模块/阶段/验收规格、公开工作摘要、提交与验证说明形成入口；公开摘要和私有原始证据按工作编号衔接（E13）；固定提交干净检出结果已有记录 | 最终课程交付版本仍须收口；另一团队受控交接与其独立环境复现尚未执行，公开摘要不能冒充完整原始对话 |
| **AC18** 阶段 Token、去重与缺失范围 | **限定条件已覆盖** | 原始/压缩副本去重、复用子代理归属、依赖缺失/损坏/已知响应消失时保留导出并失败等 6 项脚本测试；公开阶段聚合及统计截止口径（E13、E15） | 当前回合最终回复和迟到用量按后续同步补齐；依赖真实可访问来源，不能声称外部所有工具用量均精确齐全，也不能把未知记零 |
| **AC19** 公开内容与一致版本交付 | **部分** | 源码与 Debug APK 版本、覆盖安装、公开文件和录制 APK 已核对。视频、报告和校验值的交接见[交付验证](release-validation.md)（E13、E14） | 组员环境复核、课程系统提交和受控交接记录待补 |
| **AC20** P1 不重复抽签 | **限定条件已覆盖** | 真实 Room 测试验证冻结名单、耗尽、原子回滚、幂等重试、并发冲突、数据库重开、清历史和迁移。Compose 流程覆盖模板开轮、重建后继续、抽完、取消重开及确认重开（E16） | 实体设备和 TalkBack 实际朗读待补 |
| **AC21** P2 分享卡 | **不适用，未启动** | 当前未实现或启动该选做范围 | 若后续启动，补保存快照到图片、内容一致、分享取消/失败不重抽和不重复历史验收 |

## 3. 可定位的证据索引

以下链接均指向公开源码或脱敏结果页；原始日志、数据库副本和截图文件保留本地，不链接私有目录。

| 编号 | 实际来源 | 代表检查与解释边界 |
|---|---|---|
| E01 | [InputValidatorTest](../../app/src/test/java/com/suixuan/app/domain/InputValidatorTest.kt)、[DrawEngineTest](../../app/src/test/java/com/suixuan/app/domain/DrawEngineTest.kt) | 空/单项、20/21、30/80、规范化、Unicode 码点、独立抽样、硬币两面、A/Z、快照不可变；这是领域证据 |
| E02 | [WheelGeometryTest](../../app/src/test/java/com/suixuan/app/domain/WheelGeometryTest.kt) | `every chosen sector reaches the top pointer from negative and multi turn starts` 等；验证几何公式，不读取 Android Canvas 像素 |
| E03 | [AppViewModelTest](../../app/src/test/java/com/suixuan/app/ui/AppViewModelTest.kt)、[TemplatesViewModelTest](../../app/src/test/java/com/suixuan/app/ui/TemplatesViewModelTest.kt) | 同步门禁、响应丢失/回滚重试、跨工具与迟到结果、配置/模板/设置错误；含有界启动恢复，用替身明确控制异常 |
| E04 | [HistoryPagingControllerTest](../../app/src/test/java/com/suixuan/app/ui/HistoryPagingControllerTest.kt) | 首屏 30、连点、失败同 cursor、筛选/概览变化拒绝旧响应、清空、空/末页及概览重试；新增边界见下一节 |
| E05 | [SuixuanRepositoryTest](../../app/src/androidTest/java/com/suixuan/app/data/SuixuanRepositoryTest.kt) | 同 ID 幂等/内容冲突、CAS、调用方修改、时钟回调下 sequence 顺序、1000 条裁剪、清空与数据库重开 |
| E06 | [ToolConfigurationRepositoryTest](../../app/src/androidTest/java/com/suixuan/app/data/ToolConfigurationRepositoryTest.kt) | 默认/自定义配置、整体 CAS、非法值不覆盖、重开、历史不变与精确 v1 升级 |
| E07 | [TemplateRepositoryTest](../../app/src/androidTest/java/com/suixuan/app/data/TemplateRepositoryTest.kt) | 名称唯一、双 CAS、来源/另存、示例、故障事务回滚、重开、旧快照与 v1/v2 迁移 |
| E08 | [HistoryPagingRepositoryTest](../../app/src/androidTest/java/com/suixuan/app/data/HistoryPagingRepositoryTest.kt) | SQL 跨页无重漏/筛选计数、锚点、新增/裁剪/清空、最多 5 条最新、未请求旧快照不解码、精确 v3→v4 保留 |
| E09 | [WheelFlowTest](../../app/src/androidTest/java/com/suixuan/app/ui/WheelFlowTest.kt)、[ToolFlowTest](../../app/src/androidTest/java/com/suixuan/app/ui/ToolFlowTest.kt) | 实际点击抽取与唯一历史、三骰、字母、空/单答案、编辑后快照和筛选；与数学/仓储检查互补 |
| E10 | [TemplateFlowTest](../../app/src/androidTest/java/com/suixuan/app/ui/TemplateFlowTest.kt) | 创建/套用/删除、真实外部 CAS 冲突、显式重新载入、编辑/排序/重建与取消不写入 |
| E11 | [HistoryPagingFlowTest](../../app/src/androidTest/java/com/suixuan/app/ui/HistoryPagingFlowTest.kt) | Activity 前种 125 条同时间混合样本；加载到 125、SQL 筛选与来源详情、全量清理；重建保持 60 并继续 90、WHEEL 42 后台恢复 |
| E12 | [SettingsParsingTest](../../app/src/test/java/com/suixuan/app/settings/SettingsParsingTest.kt)、[SharedPreferencesSettingsRepositoryTest](../../app/src/androidTest/java/com/suixuan/app/settings/SharedPreferencesSettingsRepositoryTest.kt)、[SettingsScreenTest](../../app/src/androidTest/java/com/suixuan/app/settings/SettingsScreenTest.kt)、[SettingsIntegrationTest](../../app/src/androidTest/java/com/suixuan/app/settings/SettingsIntegrationTest.kt) | 三态主题、旧键/非法值、commit 失败、读取异常、可选/切换语义、真实导航和 Activity 重建；并非 TalkBack 实测 |
| E13 | [公开工作记录](../process/work-log.md)、[Token 截止快照](../process/token-summary.md)、[记录/隐私边界](../process/privacy-and-recording.md)、[压缩来源说明](../process/compressed-sessions.md) | 实际工作、聚合用量与覆盖说明；公开摘要不替代私有原文 |
| E14 | [开发环境](../development-environment.md)、[框架结果](framework-results.md)、[五工具结果](tools-results.md)、[模板/设置结果](templates-settings-results.md)、[分页结果](pagination-validation.md)、[干净检出](reproduction-check.md) | 构建/安装、实际设备/截图条件、冷启动与升级样本、固定提交复现及缓存边界；按对应版本阅读 |
| E15 | [test_sync_vibe_trace.py](../../scripts/test_sync_vibe_trace.py) | 6 项覆盖普通 JSONL、压缩副本去重、旧代理压缩归档、缺依赖、已知响应消失、损坏来源；不能由此推导未知来源零消耗 |
| E16 | [DrawRoundRepositoryTest](../../app/src/androidTest/java/com/suixuan/app/data/DrawRoundRepositoryTest.kt)、[DrawRoundFlowTest](../../app/src/androidTest/java/com/suixuan/app/ui/DrawRoundFlowTest.kt)、[0.6.0 结果](rounds-validation.md) | 轮次事务、来源、恢复和真实界面流程 |

## 4. 最终批次和矩阵更新入口

本轮已通过回归的新增边界可以在源码中定位：

- `HistoryPagingControllerTest.selectingFilterAfterOverviewFailureResubscribesAndLeavesLoadMoreUsable`：概览失败后切筛选要重新订阅，并恢复加载更多能力。
- `HistoryPagingControllerTest.firstPageFailureRetriesWithoutRestartingOverviewOrPretendingSuccess`：首屏失败保留错误，重试同一首屏请求。
- `AppViewModelTest.failedLatestResultRecoveryRetainsAnActionableErrorUntilExplicitRetry`：有界最新结果恢复失败应持续可见，并能显式重试。

这些用例已在最终批次执行通过。后续新增验证仍须把真实完成条件、设备、提交与报告定位写入[分页结果](pagination-validation.md)，再同步本页相关 AC，而不是只修改一个总数。

| 后续验证条件 | 当前状态 | 更新时需留下的证据 |
|---|---|---|
| 修复后最终 JVM/API 35 联测 | 已执行通过 | 69 JVM/60 设备，失败/错误/跳过均 0，lint 零错误 |
| API 26 全量设备测试 | 已执行通过 | Android 8.0.0/AOSP x86_64，同套 60 项设备测试，0 失败/错误/跳过 |
| 更广尺寸/字体/横屏、TalkBack 与真机 | 部分局部证据，其余未执行 | 逐页/操作和条件的真实观察，明确与已有设置页样本的区别 |
| 独立干净克隆复现 | 同一宿主新目录已通过，组员环境待补 | 固定提交 47da255；关闭任务输出缓存、53 个任务执行；复用宿主工具/依赖缓存，详见[复现记录](reproduction-check.md) |
| 视频与不超过 6 页报告 | 0.4.0 批次未制作，0.5.0 对应[交付验证](release-validation.md) | 同一固定代码/APK 版本、真实演示、阶段 Token 表、实际反思与资料引用 |

只有具体条件真正执行后才更新状态。当前 P2 保持未启动。测试数量记录执行规模，需求覆盖情况以本矩阵为准。
