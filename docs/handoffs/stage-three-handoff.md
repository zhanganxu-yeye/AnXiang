# 第三阶段开发前必看

安享 AnXiang｜第二阶段交接说明｜2026-12-08

## 目录

- [一、第二阶段已完成的工作](#一第二阶段已完成的工作)
- [二、第三阶段从哪里接入](#二第三阶段从哪里接入)
- [三、如何开始](#三如何开始)

## 一、第二阶段已完成的工作

S4–S5 已完成字段与业务对象归属、重复字段和跨行地址关系、分享情境选择、JSON 策略，以及风险证据与保护约束生成。结果页已展示保护要求和依据，目前采用保守遮挡预览。功能基线为 `e0e386f`，策略版本为 `s5-draft-3`，代码已推送至 `origin/zy`。

## 二、第三阶段从哪里接入

第三阶段直接使用现有字段、关系和 `RiskAssessment`，在此基础上接入 S6 决策求解、S7 渲染与编辑后复核，并完成 S8 测试和交付。现有情境、策略和约束生成流程可继续复用，无需重新搭建。

主要入口如下（路径起点为 `app/src/main/java/com/team/anxiang/`）：

- `ui/editor/EditorModel.kt`：获取字段、关系、`sharePolicy` 和 `riskAssessment`。
- `data/DecisionPorts.kt`、`data/model/DecisionContracts.kt`：已有 `DecisionEngine`、`RiskAssessment` 和 `RedactionPlan` 等接口与模型。
- `ui/screens/ImageWorkspace.kt`、`ui/preview/ConservativeRiskPreview.kt`：当前保守预览入口，后续在此衔接正式决策结果。
- `image/LocalNormalizer.kt`、`image/SolidRenderer.kt`、`image/DocumentDestination.kt`、`data/ImagePipeline.kt`：现有纯色渲染、导出实现及渲染接口。

约束中的 `alternatives` 表示至少隐藏其中一个完整字段；字段可能包含多个位置及确认的地址续行。待确认信息保留原状态，公共接口调整前与团队确认。

## 三、如何开始

等组长审查并将 zy 合并到 main 后，第三阶段人员更新 main，再切换到自己的 hkr 分支开发。若提前接手，使用远程 zy 作为基础，并与组长确认分支安排。具体 Git 操作参照原《开发前必看》。

使用 Android Studio 打开全英文路径下的项目根目录，沿用工程 Gradle Wrapper、SDK 37 和 Studio 内置 JBR；SDK 与网络设置按本机配置。先运行下面命令确认工程可构建，再从上述入口开始接入：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

交接时 Debug 构建、64 项单元测试、指定的 11 项设备测试及人工验收通过。决策优化、自适应渲染、编辑后风险复核及独立真机评估尚未完成，属于第三阶段后续工作。
