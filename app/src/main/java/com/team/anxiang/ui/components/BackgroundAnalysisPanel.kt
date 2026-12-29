package com.team.anxiang.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.team.anxiang.detection.CodeDetection
import com.team.anxiang.sampling.BackgroundSampling
import com.team.anxiang.sampling.SamplingFallback
import com.team.anxiang.ui.editor.EditorModel
import com.team.anxiang.render.BackgroundField
import com.team.anxiang.render.PaletteFallback

@Composable
internal fun BackgroundAnalysisPanel(model: EditorModel, allowSelection: Boolean = false) {
    val enabled = !model.interactionLocked && !model.gestureActive
    // Async status must not resize the canvas and restart an active pointerInput gesture.
    Column(if (allowSelection) Modifier.height(190.dp).verticalScroll(rememberScrollState()) else Modifier) {
        val state = model.codeDetection
        Text(when {
            model.codeDetectionBusy -> "正在检查二维码与条形码…"
            state is CodeDetection.Failure -> state.reason
            state is CodeDetection.Success -> "发现 ${state.regions.size} 个码候选区域；候选不等于已确认隐私，请人工核对。"
            else -> "尚未检查码区域"
        }, fontSize = 12.sp, color = Muted)
        if (model.codes.isNotEmpty()) Column(Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState())) {
            model.codes.forEachIndexed { index, code ->
                val id = "code:${code.id}"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(model.items.any { it.id == id && it.enabled },
                        { model.toggleMasks(setOf(id), it) }, enabled = enabled,
                        modifier = Modifier.semantics { contentDescription = "码区域 ${index + 1} 遮挡开关" })
                    Text("码区域 ${index + 1}" + if (code.id in model.uncoveredCodeIds) " · 未完整遮挡" else "", fontSize = 12.sp)
                }
            }
        }
        Row {
            if (state !is CodeDetection.Success) TextButton(model::recognizeText,
                enabled = enabled && !model.codeDetectionBusy && model.ocrState != com.team.anxiang.data.WorkState.Loading) { Text("分析文字与码区域") }
            TextButton(model::prepareBackground, enabled = enabled && !model.backgroundBusy && model.items.any { it.enabled }) {
                Text(if (model.backgroundBusy) "正在检查背景…" else "检查安全背景")
            }
            if (allowSelection) TextButton(model::toggleBackgroundPicking, enabled = enabled) {
                Text(if (model.backgroundPicking) "取消选背景" else "选背景")
            }
        }
        if (model.backgroundPicking) Text("点击图片选取一小块背景；文字、码和曾标记区域不会参与取色。", fontSize = 12.sp, color = Muted)
        if (model.backgroundSelection != null && allowSelection)
            TextButton({ model.selectBackground(null) }, enabled = enabled) { Text("恢复自动背景") }
        if (model.backgroundResults.isNotEmpty()) {
            val ready = model.backgroundResults.values.count { it is BackgroundSampling.Ready }
            val palettes = model.renderedFrame?.prepared?.palettes.orEmpty()
            val adaptive = palettes.values.count { it.field != null }
            val gradients = palettes.values.count { it.field is BackgroundField.Linear }
            Text("$ready 个遮挡框找到安全背景；$adaptive 个使用自适应网格（含 $gradients 个渐变），${palettes.size - adaptive} 个使用固定纯色。", fontSize = 12.sp, color = Muted)
            model.backgroundResults.values.filterIsInstance<BackgroundSampling.Fallback>().map { it.reason }.distinct().forEach {
                Text(when (it) {
                    SamplingFallback.ANALYSIS_INCOMPLETE -> "文字或码区域分析不完整，使用固定纯色。"
                    SamplingFallback.EXCLUSION_BUDGET -> "采样禁区超出处理预算，使用固定纯色。"
                    SamplingFallback.SAMPLE_BUDGET -> "背景采样达到预算，使用固定纯色。"
                    SamplingFallback.INSUFFICIENT_BACKGROUND -> "安全背景不足或边缘变化明显，使用固定纯色。"
                    SamplingFallback.UNSAFE_SELECTION -> "所选背景触碰敏感禁区，使用固定纯色。"
                }, fontSize = 12.sp, color = Muted)
            }
            if (palettes.values.any { it.fallback == PaletteFallback.COMPLEX_BACKGROUND || it.fallback == PaletteFallback.EDGE_DENSITY })
                Text("背景复杂或边缘过密，部分区域使用固定纯色。", fontSize = 12.sp, color = Muted)
            if (palettes.values.any { it.fallback == PaletteFallback.CELL_BUDGET })
                Text("网格数量超过预算，使用固定纯色。", fontSize = 12.sp, color = Muted)
            if (palettes.values.any { it.uniformReason != null })
                Text("部分区域缺少连续面板证据，采用可靠主色网格。", fontSize = 12.sp, color = Muted)
        }
        if (model.gestureActive) Text("草稿：纯色预览，放手后更新网格。", fontSize = 12.sp, color = Muted)
        else if (model.backgroundBusy) Text("正在生成当前预览，完成前无法保存。", fontSize = 12.sp, color = Muted)
        if (model.renderError.isNotEmpty()) Text(model.renderError, fontSize = 12.sp, color = Muted)
    }
}
