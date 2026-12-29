# 安享 AnXiang

Android 图片隐私保护应用，使用 Kotlin 与 Jetpack Compose。当前包含图片导入、OCR、字段与关系提取、分享情境策略、风险约束、正式遮挡决策、编辑后复核、码候选检测、安全背景取色、自适应网格和 PNG 副本导出。第三阶段已推进到 P5 核心功能，预览与导出共用同一处理图；背景证据不足时使用可靠主色或固定纯色。完整导出异常、生命周期及交付验证仍待完成。

## 文档

- [开发规范与架构](docs/design.md)
- [全部文档](docs/README.md)
- [当前功能与历史验证](docs/project-status.md)
- [第三阶段进度与最新验证](docs/stage-three-test-report.md)
- [第三阶段交接](docs/handoffs/stage-three-handoff.md)

## 打开与构建

Android Studio 打开本仓库根目录，使用工程 Gradle Wrapper、工程指定的 JVM 和 SDK 37，最低运行版本为 Android 8.0（API 26）。完成 Gradle Sync 后选择 `app` 运行到模拟器或真机。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin
```

设备回归需要连接模拟器或安卓手机：

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

Debug 安装包构建后位于 `app/build/outputs/apk/debug/app-debug.apk`。本机 SDK 路径放在忽略的 `local.properties`，不要提交构建产物或真实隐私图片。
