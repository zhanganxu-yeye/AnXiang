# 安享 AnXiang

Android 图片隐私工作区。S1 支持从系统选择器打开 JPEG 或 PNG，画框遮挡，移动框或拖右下角调大小，可撤销最近 40 次编辑。进入「缩放查看」可双指放大并平移。点击「保存图片」打开系统文件保存窗口，默认进入 Pictures，也可切换目录。点击系统「保存」后，应用生成独立的无损 PNG 副本。取消选择或导出失败会保留编辑。编辑页点击「文字识别」即可在本机识别文字，点击蓝框查看原文。蓝框仅用于预览，保存使用手动遮挡框。

## 开发与验证

Android Studio 打开项目根目录，使用工程 Gradle Wrapper 和 Android SDK 37。运行 app 配置，Android 8.0（API 26）及以上可启动首页。

~~~powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
~~~

## 模块交接

- S1 实现 data/Pipeline.kt 的 ImageSource、ImageNormalizer、MosaicRenderer、ImageDestination。用户取消选图返回成功空值。预览与导出共用启用的 RedactionItem；覆盖像素完全不透明，导出重新编码的新文件，失败保留编辑状态。
- S2 通过 ocr/ChineseOcr.kt 实现 TextRecognizer，使用随应用打包的 ML Kit Text Recognition v2 中文模型（com.google.mlkit:text-recognition-chinese:16.0.1）。输出按位置排序的行级 OcrSpan，包含会话内稳定 ID、原文、正向原图区域、来源及引擎置信度。无文字用成功空列表，失败用 Outcome.Failure。长图使用重叠分段并合并重复识别行。模型接入说明见 https://developers.google.com/ml-kit/vision/text-recognition/v2/android 。
- S3 由 RuleEntityExtractor 从 OCR 行中提取字段。FieldEntity 保留原文、规范值、来源 ID、遮挡区域和依据。标签和值分框时使用值框，同框时使用整行；证据不足的内容保留为待确认。
- 「情境自动打码」提供选择情境、查看和调整演示建议、导出副本的流程。演示建议来自当前情境的固定字段类型集合。S5 接入正式情境策略，S6 用 DecisionEngine 提供正式遮挡方案。
- UI 通过 WorkState 表达空闲、处理中及最终结果。耗时操作由接口实现调度到合适的后台线程，协程取消向上传播。日志不得包含图片和识别原文。
- S4 消费字段集合建立对象和关系；S5–S6 处理 ShareContext、策略、约束和决策；S7 扩展渲染参数。公共接口变更由团队确认。

## 坐标契约

ImageDocument 的 rawSize 对应编码图片，orientation 描述从原始图片到正向图片的 EXIF 变换（含镜像）。uprightSize 为变换后尺寸。所有持久区域使用正向原图整数像素，左上角为原点，向右、向下递增。矩形左上包含，右下排除。全图为 [0,width) × [0,height)。

从预览或 OCR 输入换算时先撤销平移及缩放，再对左上向下取整、右下向上取整，并裁到图像边界；空交集丢弃。创建 ImageRegion 前先裁负坐标。预览适配须计入留白。导出直接使用同一组正向原图坐标。

## 样例

app/src/test/java/com/team/anxiang/ContractTest.kt 含纯合成字段示例，同一地区在图中出现两次，两处区域和来源 ID 均可追溯。另覆盖八种 EXIF 方向的尺寸、边界裁剪、半透明遮挡拒绝。
