# 第三阶段实施与验证记录

> 当前记录：P0 基础改造与 P1–P5 核心功能。规划基线为 `aac1a41`，本轮按五笔提交整理到 `hkr`，拆分见第 10 节。各次验证结果分别保留，P5 最新结果见第 9 节。不代表 S6–S8 已全部完成。

## 1. 实施进度

| 阶段 | 实际完成 | 待完成 |
| --- | --- | --- |
| P0 | 分析步骤状态、失败停止传播及重试、决策上下文、条码依赖构建与 API 37 冒烟 | API 26 验证；36 图独立标注集尚未建立 |
| P1 | 完整字段目标、确认地址续行、边界扩展、输入验证、精确矩形并集与约束复核 | 规模和性能评估在 P7 |
| P2 | 整数代价、有界求解、预算回退、完整计划复核、结果页接入、独立穷举验证 | 性能目标及独立数据评估仍在 P7 |
| P3 | 单一编辑状态、分情境草稿、用户覆盖记录、撤销重做复核、版本绑定保存确认 | 完整异常与提供者兼容在 P6；真机和性能在 P7 |
| P4 | 码候选建议与空间复核、独立采样禁区、安全邻域检查、手选背景与预算回退 | API 26、独立图集和真实手机验证仍待完成 |
| P5 | 有界确定性 Lab 配色、连续侧边证明与一维渐变、规则网格、共享预览/导出、内容独立性与像素对照 | 独立图集色差、真机及性能在 P7 |
| P6–P7 | 尚未实施 | 按 [实施规划](Stage3Plan.md) 推进 |

当前自动结果页使用正式决策结果；用户取消或调整后进行实际覆盖复核，保存前独立复核并在必要时确认。结果页、编辑页和导出复用同一 CPU 网格处理图，背景证据不足时回退固定纯色。保守预览与旧纯色渲染保留作基线对照；最终交付验证仍未完成。

## 2. 本次代码行为

- `FieldAnalysisPipeline` 区分提取/关系处理的成功、失败和取消。成功空集合合法；失败不再继续构建空关系和空风险。
- `EditorModel` 增加逐步骤进度与请求版本，失败可重试。原 `ocrState` 继续作为页面兼容的完整文字分析工作流状态。
- `DecisionContext` 固定图片尺寸、版本与完整目标，并复制调用方可变集合。
- `FieldCoverageResolver` 扩展全部确定续行和多出现位置，不把待确认关系当作已证实；循环、冲突、悬空引用和资源超限明确失败。
- `DecisionInputValidator` 验证快照、版本、证据、约束和整数代价，不自动填造缺失信息。
- `RectangleCoverage` 用整数半开区间、扫描线和 Long 面积验证矩形并集，重叠面积不会掩盖漏缝。
- `RiskReviewEngine` 只按最终启用区域检查完整覆盖；手动框无实体 ID 也有效。结果只描述给定模型约束的满足情况。
- P0/P1 当时将条码随包依赖 17.3.0 加入版本目录，仅验证模型及候选框 API 和空白图处理；正式产品检测界面在 P4 接入，见第 8 节。

## 3. 构建与单元测试

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin
```

P0/P1 历史结果：成功。83 项单元测试，0 失败、0 错误、0 跳过；原有 64 项，新增 19 项。设备测试源码编译通过。P2 最新结果见第 6 节。

新增测试覆盖失败/异常/取消传播、成功空结果、完整进度、字段多位置和续行、非法引用/版本/代价、快照隔离、联合覆盖与组合约束。矩形覆盖包含 1000 组固定随机种子用例，使用独立逐像素枚举作为 oracle，另测 1 像素缝隙、相邻框、重叠、边界及 Long 面积。

## 4. 模拟器设备测试

设备：`emulator-5554`，`sdk_gphone64_x86_64`，Android API 37。

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.team.anxiang.AnalysisFailureDeviceTest,com.team.anxiang.BarcodeDependencyDeviceTest,com.team.anxiang.RelationSampleTest,com.team.anxiang.SharePolicyDeviceTest,com.team.anxiang.RiskPipelineDeviceTest,com.team.anxiang.SharingOptionsUiTest" --no-configuration-cache
```

P0/P1 历史结果：指定 14 项测试全部通过，0 失败、0 错误、0 跳过。P2 在此基础上增加 3 项设备测试，最新结果见第 6 节。

| 测试类 | 项数 | 验证范围 |
| --- | --- | --- |
| `AnalysisFailureDeviceTest` | 2 | 提取/关系失败不发布空风险，重试后成功恢复 |
| `BarcodeDependencyDeviceTest` | 1 | 随包模型、候选框接口、空白图处理 |
| `RelationSampleTest` | 4 | 现有实际 OCR、关系、跨行地址 |
| `SharePolicyDeviceTest` | 4 | 策略、切换情境复用已有结果 |
| `RiskPipelineDeviceTest` | 2 | 真实字段/关系/风险到保守预览 |
| `SharingOptionsUiTest` | 1 | 平台和分享对象菜单 |

首次离线设备测试因本机缺少 `com.android.tools.utp:gradle-work-action:32.5.3` 缓存而失败，未执行用例。随后联网解析官方测试组件，并仅在本次命令关闭配置缓存，重试成功；未升级工具链或更改全局配置。

## 5. 报告、样例与下一步

生成产物不纳入源码提交，清理工程后需重新生成：

- 单元测试报告：`app/build/reports/tests/testDebugUnitTest/`。
- 设备测试报告：`app/build/reports/androidTests/connected/`；原始 XML 在 `app/build/outputs/androidTest-results/connected/`。
- 安装包：`app/build/outputs/apk/debug/app-debug.apk`。

目前样例为 `QuickSample` 中代码生成的运单、订单、会员卡、服务点、跨行地址、组合线索，不含真实隐私。独立标注至少记录样本 ID、授权/合成来源、模板分组、开发/验收划分、原图尺寸、字段及全部位置、确认关系、码框、情境和预期保护要求。同模板只更换姓名不算独立验收数据。

未执行完整所有设备测试类、API 26、真机或断网首次安装；未验证 Release 包、性能目标或真实截图准确率。条码兼容性冒烟通过不等于产品级码检测完成。

下一阶段为 P4：码区域检测与安全背景取色。必须保留 P3 的单一状态和导出版本校验，不在采样失败时读取敏感区。

## 6. P2 正式决策实施与验证

### 6.1 已实现行为

- `InformationLossEstimator` 使用完整目标并集面积、字段基础权重和策略保留偏好生成正整数代价，重叠区域不在同一字段内重复计费。
- `BoundedDecisionEngine` 实现单项强制、重复/冗余约束化简、连通分量、贪心可行初解和分支限界；时间和节点预算跨分量共享。
- 超时、节点上限和规模回退返回已验证可行方案，分别记录原因；只有完整搜索证明最优才标 OPTIMAL。
- 全部原始约束和实际几何覆盖在输出前独立复核；异常时 `DecisionCoordinator` 只对已校验合法输入提供保守回退，取消直接传播。
- `RedactionPlanAssembler` 保留一框一项、多位置/续行联动、独立随机种子和可读选择原因。解释旁路保留证据 ID、选中字段、代价和求解统计。
- `EditorModel` 将风险、决策上下文和计划按请求版本成对发布，过期结果不覆盖当前图。切换情境复用文字与关系结果。
- 结果页显示初始建议的模型最优/近似/回退状态、代价及原因，能够进入编辑器并继续现有保存流程。页面明确状态只对应初始建议，不认证用户后续修改。

### 6.2 单元测试与独立 oracle

本轮 96 项单元测试全部通过，其中 P2 新增 13 项。新增内容包括：

- 240 组固定种子小规模约束，包含 16 变量用例；独立遍历全部二进制组合，目标代价与求解器一致。
- 一个固定反例中，贪心方案代价为 5，完整搜索找到代价 4，证明该用例确有改进；不据此推断所有截图都受益。
- 时间、节点、规模限制及跨分量共享预算；零约束与仅强制项；可选化简关闭；输入顺序稳定；Long 代价防溢出。
- 非法输入不自动回退，执行失败保守回退，取消传播，多位置及地址续行区域完整组装，保留偏好影响代价。

### 6.3 模拟器端回归

最新命令：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.team.anxiang.DecisionPipelineDeviceTest,com.team.anxiang.DecisionUiTest,com.team.anxiang.AnalysisFailureDeviceTest,com.team.anxiang.BarcodeDependencyDeviceTest,com.team.anxiang.RelationSampleTest,com.team.anxiang.SharePolicyDeviceTest,com.team.anxiang.RiskPipelineDeviceTest,com.team.anxiang.SharingOptionsUiTest" --offline --no-configuration-cache
```

API 37 模拟器结果：Debug 构建成功，96 项单元测试及 17 项指定设备测试全部通过，失败/错误/跳过均为 0。

P2 新增设备用例：

| 测试 | 项数 | 已验证内容 |
| --- | --- | --- |
| `DecisionPipelineDeviceTest` | 2 | 实际 OCR 的组合样例只选择一个组合候选且代价低于保守全选；跨行地址扩展后复核和渲染像素正确 |
| `DecisionUiTest` | 1 | 首页选组合示例 → 识别 → 正式建议与状态 → 进入编辑器，保存按钮可用 |

以上是 P2 当时的结果；P3 的新增保存与复核验证见第 7 节。真机、API 26、Release、自适应纹理仍待后续阶段。

## 7. P3 编辑后复核与保存确认

### 7.1 已实现行为

- 移除结果页的 `excluded` 独立列表。结果页选择、编辑画布和导出都由 `EditorModel.items` 管理。
- `EditHistory` 保存最近 40 步完整快照，包含启用状态、原图区域、种子和当前分支的 `UserOverride`；撤销恢复记录游标，重做恢复相同种子，新编辑清空重做分支。
- 操作记录含 KEEP/HIDE/MOVE/RESIZE、前后区域、关联实体、上下文及草稿内单调序号；模型层编辑版本跨撤销/重做也只递增。记录保留在当前会话，不声称已持久化到磁盘。
- 同一字段多位置的选择一次提交、一次撤销。自动框取消后保留关闭项供重新启用，手动框长按移除可撤销；不把禁用框绘制或参与命中检测。
- 每次有效编辑后取消旧复核，在后台运行精确联合覆盖检查。只有图片、分析上下文和编辑版本匹配的结果才能发布。
- 结果页与编辑页显示未满足要求及待确认信息。拖动时标明调整中并禁用保存，放手后复核；不因发现风险擅自恢复用户取消的遮挡。
- 每个分享情境保留独立草稿，切换情境复用 OCR 和关系；返回时恢复区域、种子、操作和历史。恢复初始建议是显式操作且可撤销。
- `requestExport()` 冻结版本并独立复核。存在未满足要求、待确认项、分析/复核不完整或没有启用框时，展示“返回调整 / 仍保存当前方案”。编辑变化立即使旧确认失效。
- `ExportRequest` 是一次性请求，包含图片、编辑和分析版本以及不可变遮挡快照。系统窗口打开后锁定修改；错误或重复回调不写文件；取消窗口保留编辑。
- 手动模式未完成语义分析时明确提示；无框状态经确认也能保存新 PNG 副本，不将无框与无风险混同。

### 7.2 最新验证结果

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.team.anxiang.EditingReviewDeviceTest,com.team.anxiang.EditingReviewUiTest,com.team.anxiang.DecisionPipelineDeviceTest,com.team.anxiang.DecisionUiTest,com.team.anxiang.AnalysisFailureDeviceTest,com.team.anxiang.BarcodeDependencyDeviceTest,com.team.anxiang.RelationSampleTest,com.team.anxiang.SharePolicyDeviceTest,com.team.anxiang.RiskPipelineDeviceTest,com.team.anxiang.SharingOptionsUiTest" --offline --no-configuration-cache
```

结果：Debug 构建成功，109 项单元测试和 API 37 模拟器上的 28 项指定设备测试全部通过，失败/错误/跳过均为 0。

| 新增测试 | 项数 | 验证范围 |
| --- | --- | --- |
| `EditHistoryTest` | 8 | 完整快照、上下文、操作分类、种子、40 步限制、分支丢弃和调用方集合变动隔离 |
| `ExportReviewTest` | 5 | 未满足/待确认/分析失败/无框提示及长列表统计 |
| `EditingReviewDeviceTest` | 8 | 实时复核、移动与缩小漏边、手动补框、分情境恢复、确认失效、冻结和错误回调、真实 PNG 写入与重复回调、零框导出、快速编辑 |
| `EditingReviewUiTest` | 3 | 取消电话后风险提示与撤销；无框确认及真实系统保存窗口打开/取消；实际画框、撤销重做、长按删除与保存提示一致 |

系统窗口 UI 测试首次因自定义等待循环没有推进 Compose 测试时钟而失败，日志中未发生窗口启动；改用 Compose `waitUntil` 推进待执行的启动副作用后，3 项 UI 用例通过，随后完整 28 项指定设备回归通过。没有通过移除窗口断言跳过该验证。

### 7.3 当前验证边界

- PNG 真正写入和像素正确性通过模型设备测试验证；真实系统选择器 UI 验证的是打开与取消，尚未自动操作系统窗口的最终“保存”按钮。
- 未覆盖所有 DocumentsProvider、未知长度流、云端目录、元数据及进程死亡后回调；这些属于 P6 的剩余导出与异常工作。
- 尚未验证 API 26、真实手机、Release 和性能指标；目前不透明纯色渲染不依赖取色，因此不能视为自适应马赛克已完成。

## 8. P4 码区域与安全背景检查

> 本节记录 P4 当时的纯色版本与验证；P5 的正式网格接入见第 9 节。

### 8.1 已实现行为与技术边界

- `detection/MlKitCodeRegionDetector` 使用随包 ML Kit Barcode 17.3.0 和 `enableAllPotentialBarcodes()`。仅取得边界与格式，不访问解码值、URL、联系人或原始字节。码候选不等于确定隐私，也不代表已发现全部码。[官方接入与候选框说明](https://developers.google.com/ml-kit/vision/barcode-scanning/android)
- 大图额外做一次最长边 1536 的总览；随后扫描原分辨率 1536 边长、256 重叠的分块，最多 64 块，候选累积最多 1024 个。超限明确返回检测失败，不截断后宣称完整。总览只用于检测，绝不用于取色。
- 结果映射到正向原图、合并重复框、外扩并裁剪。候选以独立 ID 关联实体集合为空的自动框，默认建议遮挡；`CodeProtectionReview` 通过实际联合覆盖复核，不依赖框的 ID。用户可取消、移动或用多个手动框覆盖；取消后复核及保存提醒同步更新。
- 重复分析通过几何重叠保留候选身份，轻微框抖动不会重新开启用户已取消的候选。新图清空身份；无法匹配的候选仍须人工核对。
- 原生检测任务完成前持续持有其输入 Bitmap；取消会在任务结束后释放临时分块，并阻止旧会话发布结果。检测失败不阻断文字决策，但会禁止自适应采样并在保存前提示。
- `sampling/ManualExclusionHistory` 在当前图片会话单调保留标记区域，实际采用更保守的所有经过编辑的自动/手动框前后区域。关闭、删除、移动、缩小、撤销、重做和切换情境都不会缩小它；只有换图清空。保留至多 8192 个不同矩形，超限锁定纯色回退。
- `E` 包含全部 OCR 行、所有提取字段及完整外扩目标、全部码候选、当前启用框和会话历史区域，再留安全边界。分析重试保留旧已识别禁区，避免失败或框抖动把原敏感位置变成背景。
- `SamplingExclusions` 用扫描线合并横向区间，再按纵向分段二分查询。输入矩形最多 16384，活动区间构建预算 262144；超过预算返回显式失败，不分配全图掩码。
- `SafeBackgroundSampler` 在读取任意候选及边缘特征前，先验证完整 3×3 邻域。通过后读取原图像素，拒绝非不透明像素及 Lab 明度差大于 8 的邻域；没有先读取整块再过滤、缩图取色或框内平均色分支。
- 自动环按四侧固定位置、最多三档扩大；每框最多 512 有效样本、每准备最多 16384，有效样本至少 32 且来自至少两侧。候选检查每环最多 2048、全局最多 65536。预算共享，全部被拒时也能停止。
- 结果页和编辑页增加“检查安全背景”；编辑页“选背景”点击原图位置选择约 33×33 像素小块，执行相同禁区、邻域和边缘检查。背景选择进入编辑快照，撤销/重做与分情境草稿一致。
- 后台检查绑定图片、编辑、感知、排除版本及请求序号；过期任务既不能发布结果，也不能清除新请求的忙碌状态。失败原因在界面说明，当前预览与导出始终使用原有不透明纯色，安全样本将在 P5 用于配色和网格。

### 8.2 新增验证范围

| 测试类 | 新增项数 | 已验证内容 |
| --- | --- | --- |
| `SafeBackgroundSamplerTest` | 13 | 白/深色、多侧、密集禁区零读取、邻域边缘与透明拒绝、边界、扩大环、手选区域、共享预算、取消、随机像素 oracle、区间构建预算及历史增长 |
| `CodeRegionsTest` | 7 | 长图和大图全覆盖分块、超限拒绝、重复合并、外扩边界、实际空间覆盖、背景选择历史与检测抖动身份 |
| `CodeSamplingDeviceTest` | 7 | 实际 QR/EAN 检测与保护边界、长图映射去重、取消后的复核与导出提醒、旧手动区跨情境排除、保留文字排除与白底 Lab 检查、检测失败回退及重试不重开取消项 |
| `BackgroundSelectionUiTest` | 1 | 实际画框、点击选背景、分析不完整的纯色提示、背景选择撤销重做 |

采样访问审计使用会在禁止坐标被读取时立即失败的 `PixelReader`，同时审计邻域特征读取；对全图禁区验证读取次数为 0、候选检查达到全局预算后停止。随机小图用独立像素枚举与区间索引比较。以上验证针对给定禁区，不证明 OCR 或码检测没有漏检。

QR 测试模块由 `qrcode` 8.2 在忽略的构建目录一次性生成，文本为合成测试标记；EAN-13 由测试代码编码合成数值。测试固化几何图案，不给应用或 Gradle 添加二维码生成依赖，不使用真实用户码。

### 8.3 构建、设备结果与剩余验证

最终回归命令：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.team.anxiang.CodeSamplingDeviceTest,com.team.anxiang.BackgroundSelectionUiTest,com.team.anxiang.EditingReviewDeviceTest,com.team.anxiang.EditingReviewUiTest,com.team.anxiang.DecisionPipelineDeviceTest,com.team.anxiang.DecisionUiTest,com.team.anxiang.AnalysisFailureDeviceTest,com.team.anxiang.BarcodeDependencyDeviceTest,com.team.anxiang.RelationSampleTest,com.team.anxiang.SharePolicyDeviceTest,com.team.anxiang.RiskPipelineDeviceTest,com.team.anxiang.SharingOptionsUiTest" --offline --no-configuration-cache
```

结果：Debug 构建成功。读取 JUnit XML 汇总，129 项单元测试和 API 37 模拟器上的 36 项指定设备测试全部通过，失败、错误、跳过均为 0；相比 P3 新增 20 项单元测试及 8 项设备测试。这是指定回归集合，未声称执行了仓库全部设备测试。

真实 EAN 检测曾返回比测试预设偏 6 像素的边界，原“左边界在 ±5 像素”断言失败；改为要求默认外扩遮挡完整覆盖合成条码实际绘制区域，最终通过。没有去掉完整覆盖要求。

系统保存窗口用例出现固定返回次数不适配窗口、目录与键盘状态的问题；只看可能过期的无障碍包名既可能过早停止，也可能多次返回退出编辑器。最终等待系统打开稳定后，依据真实 Activity 生命周期和 `ExportRequest` 回调状态控制返回，再断言编辑页显示、保存仍可用。该用例单独通过后，完整 36 项指定回归通过；未移除系统窗口打开/取消断言。

**独立断网检查：** 完整回归后安装已构建的应用与测试 APK，开启飞行模式，并明确关闭 WiFi 和移动数据；状态读回为 `enabled / 0 / 0`。强制停止应用进程后，以 instrumentation 直接运行以下两项真实检测用例，结果为 `OK (2 tests)`：

```powershell
adb shell am instrument -w -e class "com.team.anxiang.CodeSamplingDeviceTest#actualBundledDetectorFindsQrAndEanWithoutExposingPayload,com.team.anxiang.CodeSamplingDeviceTest#longImageCodeCoordinatesMapBackFromFullResolutionTiles" com.team.anxiang.test/androidx.test.runner.AndroidJUnitRunner
```

测试后在 `finally` 恢复并读回原网络开关 `disabled / 1 / 1`。直接运行前需要安装两个 APK；本轮首次直接运行因 Gradle 已清理设备测试包而报 `Unable to find instrumentation info`，安装后重试成功，该错误不是扫码结果。两项离线重复运行不计入上述 36 项的独立测试数量。

文件差异空白检查、文档本地链接检查通过；新增文件均为英文名，`docs/` 未残留 Office/PDF 文档。二维码生成工具只存在于忽略的构建目录，未加入生产依赖。P4 实施结束时实现保留在 `hkr` 工作区，尚未提交或推送；后续提交整理见第 10 节。

仍未验证 API 26、真实手机、Release、独立 36 图检测效果和性能；Data Matrix 中心位置、模糊、倾斜、码跨分块边界等漏检限制仍在。原分辨率分块和外扩只能降低部分风险，不能替代人工补框。

P4 交付时，P5 尚未实现安全样本聚类、背景分区、网格绘制和预览/导出共享渲染快照；当时的背景检查成功不代表已经生成自适应马赛克。后续实现见第 9 节。

## 9. P5 自适应网格与共享渲染

### 9.1 配色、连续证明和回退

- 新增 `render/BackgroundPalette`、`LabKMeans` 与 `AndroidLabColorSpace`。生产路径使用 AndroidX ColorUtils，纯 JVM 测试通过受控 Lab 适配器验证数学逻辑，不将 Android stub 的返回值当作正确结果。[ColorUtils 官方 API](https://developer.android.com/reference/androidx/core/graphics/ColorUtils)
- 确定性中位/最远初始化，近重复颜色按 0.5 Lab 合并控制有效 K；先 K=2，整体离散度大且侧向有差异时至多尝试 K=3。最多 12 次迭代，中心移动小于 0.5 停止；空簇最多重置一次，再退为更少簇。单色不强制拆簇。
- 可靠主簇占比至少 0.60、簇内 RMS 不超过 6。区分“簇内拟合误差”和“全部颜色相对整体中心的离散度”，避免两种完全不同面板各自为纯色时被误写成整体背景一致。
- 四侧稀疏样本不直接构成面板连续证明。首次取得足够样本后，在剩余候选预算内逐位置检查侧边及完整 3×3 邻域；每侧最长 1024，所有读取仍由原采样禁区守卫。相邻明度跳变超过 0.75 或任一 RGB 通道跳变超过 2 则拒绝连续证明。
- 只有一对相对侧边都连续、目标两端有安全样本、四个局部分区每区至少 16 样本且 RMS 不超过 6、相邻区中心差不超过 12、全局线性 Lab 拟合 RMS 不超过 3 时，才输出 x/y 一维渐变。无法证明边界的气泡、不同面板或非线性背景，不推测内部边界，也不跨面板插值。
- 不可靠时选可靠主色网格；主色也不可靠则固定纯色。采样不完整、禁区/样本预算、复杂背景、边缘过密、手选不安全均保留可解释状态。完整字段目标构造异常也禁止取色，仍允许当前手动框以固定纯色保存。
- 连续证明属于边缘特征检查，不把额外读取位置添加到调色样本集；调色仍最多每框 512、全图 16384，有效样本与候选总预算不变。连续证明与普通候选共享每环 2048、全局 65536 的检查预算。

### 9.2 网格、版本和 Bitmap 所有权

- `RenderSnapshot` 复制原图尺寸、框、种子、禁区、分析完成状态与手选背景，自动把所有当前框加入禁区；`RenderKey` 含会话、编辑、评估、感知、排除、请求与算法版本。框顺序固定，缺失种子仅在快照创建时独立随机赋值，噪声函数不使用原文、ID 散列或源图内容。
- 原图坐标固定网格，格子边长 `clamp(round(0.4*h),6,24)`，手动框用短边确定尺度。先整块不透明底色，再以整数半开矩形填格，Lab 明度扰动不超过 ±3。Paint 关闭抗锯齿、过滤和抖动，不做模糊、透明羽化或敏感区下采样。[Paint 官方 API](https://developer.android.com/reference/android/graphics/Paint)
- 全部颜色场先从未绘制原图的安全区域准备，再按稳定原图位置和 ID 顺序绘制重叠区。默认最多 250000 格，超限将正式准备结果标为固定纯色；累计覆盖绘制面积超过 128000000 像素时明确拒绝该次预览并保留编辑，避免不受限重复绘制。
- `RenderCoordinator` 在后台准备并生成一个当前 `RenderedFrame`。结果页和编辑页显示同一 Bitmap；`ExportPrompt`/`ExportRequest` 绑定其 `RenderKey`，确认与系统回调再核对。导出直接 PNG 编码冻结 Bitmap，不重新采样、随机绘制或叠加 UI 手柄。
- 编辑或换情境立即作废旧正式帧并取消旧任务。拖动从原图加当前纯色框绘制，避免旧位置残影；不在每个手势帧复制整图，不把旧完整处理图当作新草稿底图。放手后重建，未就绪时保存不可用；结果页仍允许继续调整以取消旧准备。
- 编辑页分析面板固定高度并在内部滚动，避免后台状态文本变高导致画布尺寸变化、`pointerInput` 重启并取消用户手势。
- 未发布、取消或过期的临时输出显式 recycle。已发布 Bitmap 由模型、Compose 和冻结导出保持引用，不主动 recycle；离开使用方后由运行时回收，避免 UI/RenderThread 继续使用已回收图像。模型不缓存完整结果历史。

### 9.3 新增测试与验证边界

| 测试类 | 新增项数 | 内容 |
| --- | --- | --- |
| `BackgroundPaletteTest` | 13 | 单色/近重复退化、权重守恒、确定性、三簇、取消、可靠主色、跨面板拒绝、边缘/采样回退、四分区 x/y 渐变、连接证明缺失、非线性拒绝、种子和快照复制 |
| `SafeBackgroundSamplerTest` | 1 | 连续特征读取也接受禁区访问审计，且不跨明显面板接缝生成连接证明 |
| `AdaptiveRenderDeviceTest` | 9 | 双敏感区内容独立性、准备参数精确重建及拒绝错配、六类合成背景、重叠顺序、边缘不透明、分析/网格预算回退、错会话拒绝、PNG 全图像素一致、源文件不变、撤销与旧确认失效、异常目标仍可纯色保存 |
| `AdaptiveRenderUiTest` | 1 | 真实 OCR 自动结果显示网格；结果页/编辑页同一帧；实际拖动时禁存，放手后新版本就绪 |

六类合成背景为白底、深色、线性渐变、跨色气泡、密集边缘和贴图边缘。验证给定区域的覆盖、背景模式选择与像素一致性，不将这些合成用例写成 36 图独立验收集或真实聊天效果指标。

内容独立性固定框、排除图、种子与背景，只翻转两个相邻敏感框内部的合成像素；重新准备的采样、调色及整幅输出逐像素相同。该结果不意味着换一张图后重新 OCR 仍会识别出相同框。

新增调色单元用例曾发现整体离散度与簇内残差混用，现已分开计算。初次 UI 回归还发现后台状态文本改变画布高度会中断实际画框；固定面板高度后，画框、手选背景、撤销、重做与拖动中保存禁用均纳入回归。

### 9.4 最终验证

最终命令：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.team.anxiang.AdaptiveRenderDeviceTest,com.team.anxiang.AdaptiveRenderUiTest,com.team.anxiang.CodeSamplingDeviceTest,com.team.anxiang.BackgroundSelectionUiTest,com.team.anxiang.EditingReviewDeviceTest,com.team.anxiang.EditingReviewUiTest,com.team.anxiang.DecisionPipelineDeviceTest,com.team.anxiang.DecisionUiTest,com.team.anxiang.AnalysisFailureDeviceTest,com.team.anxiang.BarcodeDependencyDeviceTest,com.team.anxiang.RelationSampleTest,com.team.anxiang.SharePolicyDeviceTest,com.team.anxiang.RiskPipelineDeviceTest,com.team.anxiang.SharingOptionsUiTest" --offline --no-configuration-cache
```

结果：Debug 构建成功，JUnit XML 汇总为 **143 项单元测试、46 项指定设备测试**，失败、错误、跳过均为 0。设备仍为 API 37 模拟器；相对 P4 新增 14 项单元测试及 10 项设备测试。设备测试集合不代表执行了仓库全部仪器测试。

P5 没有新增生产依赖，也没有调用外部模型生成图像或纹理。P5 实施结束时实现保留在 `hkr` 工作区，尚未提交或推送；后续提交整理见第 10 节。

P6 仍需处理提供者未知长度、元数据、生命周期及更多异常；P7 仍需 API 26/真机/Release、独立图集、色差和性能实测。当前没有声称达到 DeltaE76、P95 延迟或内存目标。

## 10. 五笔提交整理

按依赖顺序拆分已完成的代码；共用的编辑器与页面在模块齐备后统一接入。每笔遵守 [Commit 规范](design.md#81-commit-信息格式)，标题为英文类型加中文介绍，正文各项以 `- ` 独占一行。

| 顺序 | 提交标题 | 主要内容 |
| --- | --- | --- |
| 1 | `feat: 建立分析状态与遮挡复核基础` | 分析流水线、完整保护目标、输入校验、信息损失、几何复核与编辑历史基础 |
| 2 | `feat: 实现有界遮挡决策与结果解释` | 有界求解、预算回退、计划组装、解释及独立求解验证 |
| 3 | `feat: 增加本地码检测与安全背景采样` | 随包条码依赖、原图候选检测、空间保护、单调禁区、受限采样及访问审计 |
| 4 | `feat: 实现自适应网格与冻结导出契约` | Lab 配色、连续背景与渐变、确定性网格、不可变渲染快照和保存确认契约 |
| 5 | `feat: 整合编辑复核与共享渲染交付流程` | 页面和编辑器整合、分情境草稿、共享预览/保存、设备与 UI 回归、规范和阶段记录 |

发布目标为已确认的团队远端仓库 `origin` 的 `hkr` 分支；不向 `main` 提交，不包含本地 SDK 配置、构建缓存或 APK。P6/P7 待办保留，提交整理不代表最终比赛交付已完成。
