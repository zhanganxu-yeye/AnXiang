# 安享 · 一阶段到二阶段交接

一阶段（S0–S3）已完成工程基础、手动打码、OCR 和字段提取基线，也搭通了情境打码的演示流程。二阶段（S4–S5）的主要任务是把识别出的字段组织成有依据的业务关系，再结合实际分享情境产出风险证据和约束，交给 S6 生成正式遮挡方案。

## 目录

- [一阶段已完成](#一阶段已完成)
- [当前版本怎么测](#当前版本怎么测)
  - [安装与运行](#安装与运行)
  - [手工验收](#手工验收)
  - [自动化测试](#自动化测试)
- [二阶段要交付什么](#二阶段要交付什么)
- [接入位置和数据契约](#接入位置和数据契约)

## 一阶段已完成

| 阶段 | 交付内容 |
| --- | --- |
| S0 工程与数据契约 | Kotlin、Compose、单 `app` 模块。统一图片、OCR 行、字段、遮挡项等数据模型，并预留关系、情境、策略、约束和决策接口。 |
| S1 手动打码 | 从系统选择器导入 JPEG 或 PNG，校正 EXIF 方向。手动画框、移动、拖右下角调大小、长按移除，可撤销和重做。支持缩放查看。保存时通过系统窗口创建新的无损 PNG，默认打开 Pictures，可切换目录或改文件名。导出使用完全不透明的遮挡像素，保留原图。 |
| S2 OCR | 随应用打包 ML Kit 中文识别模型，在设备端识别。输出行级文字、原图位置、阅读顺序、来源及置信信息。长图分段识别并合并重复结果，界面区分识别失败和未识别到文字。 |
| S3 字段提取 | `RuleEntityExtractor` 用格式、标签和局部位置提取姓名、电话、邮箱、地址、地区、订单号、运单号和金额等字段。输出带来源 OCR ID、原文、规范值、区域、依据和状态。标签和值分框时优先使用值框，同框时用整行。证据不足时保留为待确认。 |
| 情境打码演示 | 首页区分情境自动打码和手动打码。可选择「发朋友圈」「发给亲友」「发到小红书等社交媒体」，查看建议、逐项取消、进入编辑页微调或直接保存。首页可查看本次使用期间保存的图片记录。 |

目前「演示建议」采用静态字段类型集合。快递单、账单、证件等是**图片内容**，分享平台、受众与可见范围共同构成**分享情境**。对同一张图片切换情境时，后续要复用识别结果，以不同策略评估风险。

## 当前版本怎么测

### 安装与运行

在 Android Studio 打开项目，使用 SDK 37。可以直接运行 `app`，或在项目根目录用 PowerShell 构建 APK 后发到 Android 8.0（API 26）及以上的手机。

```powershell
.\gradlew.bat :app:assembleDebug
```

主应用安装包在 [app/build/outputs/apk/debug/app-debug.apk](../../app/build/outputs/apk/debug/app-debug.apk)。如果只看到 `app-debug-androidTest.apk`，运行上面的主包构建命令。

### 手工验收

1. **手动打码**。首页进入「手动打码」，导入本地图片或打开快速示例。画框、移动、调大小，试一次撤销或重做。点「保存图片」，在系统窗口选目录并保存。打开副本，确认遮挡位置正确，原图仍可正常打开。
2. **OCR 与字段提取**。进入「情境自动打码」，打开「示例运单」，选择「发到小红书等社交媒体」后点「开始自动识别」。在「识别详情」核对姓名、电话号码、地址及判断依据。点「调整遮挡」进入编辑页，再点「查看原文」查看识别框，点框核对 OCR 文字。当前详情主要显示参与演示建议的字段。
3. **对比分享情境**。用同一张示例运单分别跑「发给亲友」「发朋友圈」和「发到小红书等社交媒体」，查看建议的差异。在结果页取消一项，进入编辑页确认相应遮挡未应用。可拖动或移除剩余框，再导出副本。
4. **边界用例**。用脱敏的旋转 JPEG、长截图、模糊图和纯色图核对坐标、空结果及可重试状态。含普通聊天文字或 Logo 的图片可用于检查是否被误判为敏感字段。真机试用曾发现形近字误识别和 Logo 误检，建议保留脱敏样例作为回归数据。

### 自动化测试

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:connectedDebugAndroidTest
```

第二条命令需要连接模拟器或启用 USB 调试的安卓设备。单元测试位于 `app/src/test`，覆盖数据契约、OCR 分段坐标、字段来源和不确定项；设备测试位于 `app/src/androidTest`，覆盖旋转图、长截图和空图 OCR，以及手动渲染和原图保留。上一轮功能构建有 9 项单元测试通过，之后首页布局调整已通过 Debug 构建。

## 二阶段要交付什么

| 阶段 | 实现任务 | 交付与验收 |
| --- | --- | --- |
| S4 业务对象与字段关系 | 实现 `RelationResolver`，把 `FieldEntity` 组织为 `BusinessObject` 和 `Relation`。结合同行、对齐、标签、字段类型、局部上下文及值重复等证据，识别寄件人、收件人、订单、服务点及字段归属，也要处理重复值和跨行片段。 | 用有多个收件角色、重复号码、同名不同人、跨行地址的脱敏用例验证。关系需能回溯原始字段，冲突候选标待确认。 |
| S5 分享情境、策略与风险约束 | 实现 `ContextProvider`、`PolicyResolver` 和 `ConstraintBuilder`。按原方案把平台和分享对象结构化成 `ShareContext`，保留可见范围、来源和策略版本，未知项显式表示。按情境加载版本化 JSON 策略，未知情境走通用保护逻辑。结合字段、关系和策略输出 `RiskEvidence` 与 `RiskConstraint`。 | 交付情境样例、版本化 JSON、策略解析器、风险及约束构建器和场景切换测试。用同一图片切换情境，验证无需重复 OCR，风险证据和约束随情境变化，且每条能追溯到字段、关系和策略依据。 |

组合风险可用脱敏用例验证。例如某个情境下姓名和详细地址同时公开会构成风险，可以输出一个包含两字段的约束，要求后续决策至少遮挡其中一项。依据应来自图片内容和配置规则，避免推断某个号码一定能查到地址。S6 由第三位开发者根据风险约束和信息损失代价计算遮挡集合，S7–S8 负责渲染完善、调整后复核和整体验收。

## 接入位置和数据契约

- [DecisionPorts.kt](../../app/src/main/java/com/team/anxiang/data/DecisionPorts.kt) 定义二阶段接口。S4 从 `FieldEntity` 输出 `ResolvedRelations`，S5 输出包含证据和约束的 `RiskAssessment`，供 S6 消费。
- [DecisionContracts.kt](../../app/src/main/java/com/team/anxiang/data/model/DecisionContracts.kt) 和 [AnalysisModels.kt](../../app/src/main/java/com/team/anxiang/data/model/AnalysisModels.kt) 定义字段、业务对象、关系、风险和遮挡项的数据结构。区域使用 EXIF 校正后的原图像素坐标，左上包含、右下排除。OCR 原文和图像数据不写入日志。
- [ImageWorkspace.kt](../../app/src/main/java/com/team/anxiang/ui/screens/ImageWorkspace.kt) 和 [EditorModel.kt](../../app/src/main/java/com/team/anxiang/ui/editor/EditorModel.kt) 串联现有选图、OCR、提取、编辑和导出流程。[ContextRedactionScreens.kt](../../app/src/main/java/com/team/anxiang/ui/screens/ContextRedactionScreens.kt) 中的 `Scene` 与 `demoMasks` 是现有演示接入点。
- 原方案分工为一阶段 `zax` 负责 S0–S3，第二位开发者在 `zy` 或 `hkr` 负责 S4–S5，第三位开发者负责 S6–S8。公共接口变更先与团队对齐。

方案来源：[开发简报](../project-brief.md) · [最终开发方案](<../development-plan.md>)
