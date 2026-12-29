# 安享 AnXiang

> 当前目录以 [开发规范](design.md) 为准。以下测试数量和提交记录是历史交接结果，本次验证以实际构建输出为准。

## 目录

- [第三阶段接手](#第三阶段接手)
- [开发与验证](#开发与验证)
- [模块交接](#模块交接)
- [坐标契约](#坐标契约)
- [样例](#样例)
- [S4 关系组织基线交接（2026-12-08）](#s4-关系组织基线交接2026-12-08)
  - [已实现与接入位置](#已实现与接入位置)
  - [关系字符串契约](#关系字符串契约)
  - [跨行地址与后续遮挡](#跨行地址与后续遮挡)
  - [验证与复现](#验证与复现)
  - [已知限制与比赛验证待办](#已知限制与比赛验证待办)
  - [S5 下一步入口](#s5-下一步入口)
- [S5 结构化情境、策略与风险约束基线（2026-12-08）](#s5-结构化情境策略与风险约束基线2026-12-08)
  - [模块与数据流](#模块与数据流)
  - [约束语义与追踪](#约束语义与追踪)
  - [页面与复现](#页面与复现)
  - [交给 S6 的最小调用顺序](#交给-s6-的最小调用顺序)
  - [平台/对象两级选择及最终自动验收](#平台对象两级选择及最终自动验收)
  - [交接清单](#交接清单)

## 第三阶段接手

请先阅读 [第三阶段开发前必看（Markdown）](handoffs/stage-three-handoff.md)。交接指南以功能提交 `e0e386f` 为基线，简要说明第二阶段成果、第三阶段接入位置与开始方式。

Android 图片隐私工作区。S1 支持从系统选择器打开 JPEG 或 PNG，画框遮挡，移动框或拖右下角调大小，可撤销最近 40 次编辑。进入「缩放查看」可双指放大并平移。点击「保存图片」打开系统文件保存窗口，默认进入 Pictures，也可切换目录。点击系统「保存」后，应用生成独立的无损 PNG 副本。取消选择或导出失败会保留编辑。编辑页点击「文字识别」即可在本机识别文字，点击蓝框查看原文。蓝框仅用于预览，保存使用手动遮挡框。

## 开发与验证

Android Studio 打开项目根目录，使用工程 Gradle Wrapper 和 Android SDK 37。运行 app 配置，Android 8.0（API 26）及以上可启动首页。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

## 模块交接

- S1 实现 data/ImagePipeline.kt 的 ImageSource、ImageNormalizer、MosaicRenderer、ImageDestination。用户取消选图返回成功空值。预览与导出共用启用的 RedactionItem；覆盖像素完全不透明，导出重新编码的新文件，失败保留编辑状态。
- S2 通过 ocr/ChineseOcr.kt 实现 TextRecognizer，使用随应用打包的 ML Kit Text Recognition v2 中文模型（com.google.mlkit:text-recognition-chinese:16.0.1）。输出按位置排序的行级 OcrSpan，包含会话内稳定 ID、原文、正向原图区域、来源及引擎置信度。无文字用成功空列表，失败用 Outcome.Failure。长图使用重叠分段并合并重复识别行。模型接入说明见 [ML Kit 中文文字识别接入说明](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) 。
- S3 由 RuleEntityExtractor 从 OCR 行中提取字段。FieldEntity 保留原文、规范值、来源 ID、遮挡区域和依据。标签和值分框时使用值框，同框时使用整行；证据不足的内容保留为待确认。
- 「情境自动打码」提供选择情境、查看和调整演示建议、导出副本的流程。演示建议已从版本化 JSON 读取情境规则。S5 已接入可追溯风险证据与约束，当前采用全部候选隐藏的保守预览；S6 用 DecisionEngine 提供正式遮挡方案。
- UI 通过 WorkState 表达空闲、处理中及最终结果。耗时操作由接口实现调度到合适的后台线程，协程取消向上传播。日志不得包含图片和识别原文。
- S4 消费字段集合建立对象和关系；S5–S6 处理 ShareContext、策略、约束和决策；S7 扩展渲染参数。公共接口变更由团队确认。

## 坐标契约

ImageDocument 的 rawSize 对应编码图片，orientation 描述从原始图片到正向图片的 EXIF 变换（含镜像）。uprightSize 为变换后尺寸。所有持久区域使用正向原图整数像素，左上角为原点，向右、向下递增。矩形左上包含，右下排除。全图为 [0,width) × [0,height)。

从预览或 OCR 输入换算时先撤销平移及缩放，再对左上向下取整、右下向上取整，并裁到图像边界；空交集丢弃。创建 ImageRegion 前先裁负坐标。预览适配须计入留白。导出直接使用同一组正向原图坐标。

## 样例

app/src/test/java/com/team/anxiang/ContractTest.kt 含纯合成字段示例，同一地区在图中出现两次，两处区域和来源 ID 均可追溯。另覆盖八种 EXIF 方向的尺寸、边界裁剪、半透明遮挡拒绝。

## S4 关系组织基线交接（2026-12-08）

### 已实现与接入位置

- `relation/RuleRelationResolver.kt` 实现已有 `RelationResolver`，输入 `FieldEntity`，输出 `ResolvedRelations`；公共模型与接口未修改。
- 明确角色标签建立 `RECIPIENT`（收件人）、`SENDER`（寄件人）；订单号建立 `ORDER`（订单）；明确服务点名称标签建立 `SERVICE_POINT`（服务点）。
- 电话、邮箱、地址、地区按字段类型与同行/同列布局归属到兼容对象；金额、运单号可归属到附近订单。新业务锚点阻断跨区关联，多候选、角色冲突或多位置不一致保留待确认。
- `relation/AddressContinuations.kt` 使用地址片段特征、行距、列对齐和中间字段检查建立跨行关系，保留原始字段、来源和各行坐标，不改写 OCR 证据。
- `ui/editor/EditorModel.kt` 在字段提取后于后台计算关系；换图或重新识别时清理旧关系，结果只发布到当前图片会话。
- `ui/details/RelationDetails.kt` 与 `ui/screens/ContextRedactionScreens.kt` 展示归属、候选状态、关系依据及重复位置；详情展示全部字段，未分类文字仍保留原始待确认状态。
- 内置样例包括示例运单、订单详情、会员卡、服务点信息、跨行地址；样例由代码生成，不含真实用户隐私。

### 关系字符串契约

| 关系 | 起点与终点 | 消费约定 |
| --- | --- | --- |
| `BELONGS_TO` | 字段 ID → 业务对象 ID | `SUPPORTED` 表示规则支持该归属；`NEEDS_REVIEW` 仅为候选。对象的 `fieldIds` 只包含确认归属字段。 |
| `SAME_VALUE` | 字段 ID → 字段 ID | 同类型完整规范值重复，采用连通树边表示；需要遍历连通分量才能获得全部位置。不代表同一人、同一订单或号码归属相同。掩码号码不按完整号码关联。 |
| `CONTINUES_ADDRESS` | 续行字段 ID → 地址首行字段 ID | 确认的续行统一指向首行，多行不合并成一个大矩形；待确认续行不得当作已证实关系。 |

这些字符串目前由 `RuleRelationResolver` 中常量定义。更改名称或语义前应与下游开发者协调。输出按稳定字段 ID 及几何位置组织，测试覆盖输入顺序变化。

服务点名称在 S3 可能仍属于 `UNKNOWN` 字段。S4 依据明确的服务点名称标签组织业务对象，不修改源字段类型或原始状态；这与号码可外部查询、服务点地址公开可得无关，当前没有外部目录查询能力。

### 跨行地址与后续遮挡

演示建议已消费确认的 `CONTINUES_ADDRESS`，为首行及续行的各个区域生成遮挡项。各项携带同一组相关实体 ID，详情中的地址选择联动。候选续行不自动扩展遮挡，需人工确认或手动画框。

S5 的风险证据应引用实际字段、确认关系及策略版本。S6 根据约束选择地址首行后，生成最终遮挡区域时必须扩展其确认续行；不得只遮首行。重复值出现在不同位置时也必须检查每条暴露路径，不能把“值相同”当成“只遮任一处即可”。

### 验证与复现

本轮已在 API 37 模拟器运行：Debug 构建成功，39 项本地单元测试与 4 项 `RelationSampleTest` 设备测试通过。设备测试覆盖运单、订单、服务点与跨行地址，从实际 OCR 经字段提取到关系组织；跨行样例还检查遮挡计划包含全部地址区域，并抽查渲染后的角点和中心像素。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.team.anxiang.RelationSampleTest"
```

第二条需要已连接的模拟器或安卓设备，且只运行指定的关系样例测试类，不代表全部设备测试均已执行。测试报告位于 `app/build/reports/tests/testDebugUnitTest/` 与 `app/build/reports/androidTests/connected/debug/`。

手工核验：情境自动打码 → 选择示例 → 选择情境 → 开始识别 → 查看归属与依据。跨行样例应同时遮住地址两行，选择地址首行或续行时关联项联动；仍可进入编辑页人工调整。

### 已知限制与比赛验证待办

- 当前为确定性规则基线，几何阈值尚未在独立版式数据集上校准；内置合成样例和单元测试通过不等于真实截图准确率已达标。
- 服务点首版主要支持明确标签及值同框、带冒号等分隔符的形式；标签和值分框、无标签对象、复杂表格或明显倾斜图片仍可能需要确认。
- 跨行规则要求邻近、对齐、存在地址片段特征且无中间字段；无法可靠关联的片段保持未知或候选，不能据此宣称不存在隐私。
- 未实现通用语义推理、外部号码查询或真实泄露概率估计；关系输出只代表图片内的规则证据。
- 当前场景建议已接入版本化 JSON、风险证据与约束构建；约束集合优化与编辑后风险复核仍待 S6、S7 完成。
- 提交比赛前需按来源/版式分组建立开发集和独立测试集，统计归属准确率、错误关联率、待确认比例，并比较无关系规则、几何归属与重复/跨行关系的增益。目前未生成这些指标。

### S5 下一步入口

使用 `data/DecisionPorts.kt` 中现有的 `ContextProvider`、`PolicyResolver`、`ConstraintBuilder`，并沿用 `ShareContext`、`VersionedPolicy`、`RiskAssessment`、`RiskEvidence`、`RiskConstraint`。

1. 将平台、对象与可见范围转换成结构化 `ShareContext`；未知项保持显式未知。
2. 定义并加载版本化 JSON 策略，区分保护要求、保留偏好和待确认条件；未知情境使用通用保护建议。
3. 结合字段与 S4 关系生成风险证据和约束：独立敏感字段生成单项约束，组合风险生成至少隐藏一项的约束，替代路径分别建约束。
4. 场景切换复用 OCR、字段与关系，只重新评估策略和风险；策略证据不足时保留待确认，不推断电话号码可定位。
5. 向 S6 交付真实约束及来源追踪，不在 S5 假装实现最优遮挡求解。

## S5 结构化情境、策略与风险约束基线（2026-12-08）

### 模块与数据流

- `context/StructuredContextProvider.kt` 实现既有 `ContextProvider`。空白平台、对象与范围保留为 `null`，不补造身份信息。UI 已支持平台/对象两级选择，并保留朋友圈、亲友、公开三个快捷入口。
- `policy/JsonSharePolicyResolver.kt` 实现既有 `PolicyResolver`；缓存读取 `assets/policies/sharing-v1.json`。当前版本 `s5-draft-3`，支持 `mustHide`、`preferRetain`、`requireReview` 与 `combinations`。
- `risk/RuleConstraintBuilder.kt` 实现既有 `ConstraintBuilder`，输出 `RiskAssessment(evidence, constraints)`。未修改公共 `RiskEvidence` / `RiskConstraint` 契约，未实现 S6 求解器。
- `ui/editor/EditorModel.kt` 在字段/关系完成或策略切换后于后台评估风险；换图、重新识别和策略切换时取消旧评估。仅向匹配图片、字段及情境的会话发布结果；失败时不生成空白自动方案冒充成功。
- `ui/preview/ConservativeRiskPreview.kt` 消费真实约束，将所有候选字段作为保守预览，扩展确认的跨行地址区域。保留偏好不会强行覆盖保护要求，当前不计算最小信息损失，也不声明最优。

### 约束语义与追踪

| 证据类型 | 是否产生约束 | 语义 |
| --- | --- | --- |
| `MUST_HIDE` | 是，单字段 alternatives | 策略独立保护该字段；同一字段的所有区域、确认的地址续行均需覆盖。 |
| `COMBINATION` | 是，多字段 alternatives | 同一业务对象内的指定字段组合，至少隐藏其中一个完整字段。候选归属不能建立确定组合。组合所需字段已识别但缺少归属时，产生待确认证据，不静默视为无组合风险。 |
| `REVIEW_REQUIRED` | 否 | 字段类型或关系仍待确认，不把不确定推断变成确定约束，也不表示不存在隐私。 |

每条约束的 `evidenceId` 对应实际证据；证据保留实体 ID、依赖关系、依据、情境、输入来源及策略版本。证据 ID 与输出顺序确定，输入排列变化不应改变结果。地址证据可含首行及续行 ID，但约束使用地址首行作为逻辑变量；下游必须扩展其全部确认区域。

当前组合规则针对确认属于同一收件人/寄件人的姓名与地区；多个地区或替代线索分别建立约束，不能合并为“任意遮挡一个就全部解决”。同值电话在不同实体中出现时分别建独立约束。服务点电话号码不产生外部查询或定位能力的断言。

构建器拒绝版本/情境不匹配、重复或悬空引用。单条规则在单个对象下超过 1000 条组合路径时明确失败并要求手动处理，不截断路径后继续声称分析完整。

### 页面与复现

结果页显示“保护要求与依据”，区分独立保护、组合保护和待确认。展开可查看具体要求与来源；字段详情也显示相关风险依据。“组合线索”示例在朋友圈情境应有电话独立保护与姓名/地区组合保护；亲友情境未配置该组合规则，因此组合项消失。

同一图片从结果页返回情境选择后复用 OCR、字段与关系，只重新评估策略/风险。页面的约束列表为本次分析要求，不是对用户后续增删/移动遮挡结果的安全认证。编辑后复核属于 S7。修改配置后需要重新部署并重启应用，运行中的解析器按实例缓存。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.team.anxiang.RelationSampleTest,com.team.anxiang.SharePolicyDeviceTest,com.team.anxiang.RiskPipelineDeviceTest,com.team.anxiang.SharingOptionsUiTest"
```

本轮 Debug 构建、64 项单元测试与指定四类的 11 项设备测试通过。设备覆盖四个 S4 图片样例、资源策略解析/失败校验、切换情境复用已有结果、实际组合线索与跨行风险到预览区域。并非所有设备测试类都已运行，也未得到独立真实截图准确率。

### 交给 S6 的最小调用顺序

```kotlin
val policy = policyResolver.resolve(context)
val assessment = RuleConstraintBuilder().assess(fields, relations, context, policy)
// S6: DecisionEngine.decide(fields, assessment, lossByFieldId)
```

S6 需要消费本次真实约束，为所有证据/约束保留来源，结合保留偏好构建信息损失代价，再输出带可行性、超时/近似状态的遮挡计划。单字段多位置与地址续行不能遗漏。正式方案需重新检查全部约束；当前 `conservativeRiskMasks` 只用于保守预览与对照，不代替优化算法。

S4–S5 工程基线已实现并通过下述自动验收。交接前仍需团队审查和最终人工验收；S6 优化、S7 修改后复核、真机测试及独立版式对照实验未完成。

### 平台/对象两级选择及最终自动验收

`context/SharingOptions.kt` 定义微信、淘宝、小红书、其他及未知平台，对象可选亲友、好友、群聊/群体、朋友圈、店家、指定个人、公开及未知项；各平台只提供兼容选项。切换平台会把对象重置为未知，防止沿用上一平台的选择。未知值保留为 null，未匹配专用规则时使用通用保护，不推断平台可信度或真实收件人身份。

`SharingOptionsUiTest` 已在模拟器实际操作两级菜单：微信切换淘宝后对象重置为未知；选择店家生成“淘宝 / 店家 / 私聊”，匹配通用保护；再切换小红书并选择公开发布，生成“小红书 / 公众 / 公开”，匹配公开分享策略。

最终基线：Debug 构建成功，64 项单元测试、11 项指定设备测试通过。四类设备测试为 `RelationSampleTest`（4）、`SharePolicyDeviceTest`（4）、`RiskPipelineDeviceTest`（2）、`SharingOptionsUiTest`（1）。这些结果说明当前规则、数据链和 UI 工作流通过了所列样例，不代表真实截图识别率、现实泄露概率或绝对安全。

### 交接清单

- 分支：zy；功能基线为 `e0e386f`；第二阶段代码与交接文档已推送至 origin/zy，供组长审查后合并 main。公共数据类与原有接口保留，新增实现通过既有接口接入。
- 代码：关系解析器/地址续行，结构化情境/平台对象选项，版本化 JSON 解析器，风险约束构建器及保守预览适配器。
- 页面：字段归属与依据、独立/组合/待确认要求、两级情境选择与快捷入口；同图换情境复用识别与关系结果。
- 测试：纯合成单测、代码生成图片的实际 OCR/关系/风险设备测试、菜单 UI 测试；报告位于忽略的 build 目录。
- 下一开发人：从 `RiskAssessment` 与 `SelectedSharePolicy.profile.preferRetain` 接入 S6，不新造策略入口或约束语义；地址续行和重复位置的覆盖要求见前文。
- 未完成与已知限制：字段/关系仍是规则基线，支持的标签/版式有限；未知与冲突可待确认；保守预览会多遮挡，尚无最优解声明；取消、移动、缩放后的正式风险复核留给 S7；独立数据实验与真机性能留待后续验收。
