package com.team.anxiang.ui.screens

import com.team.anxiang.ui.editor.EditorModel
import com.team.anxiang.ui.editor.MaskCanvas
import com.team.anxiang.ui.components.Mist
import com.team.anxiang.ui.components.Ink
import com.team.anxiang.ui.components.Muted
import com.team.anxiang.ui.components.Blue
import com.team.anxiang.ui.components.Glyph
import com.team.anxiang.ui.components.Action
import com.team.anxiang.ui.components.Header
import com.team.anxiang.ui.components.RiskReviewPanel
import com.team.anxiang.ui.components.BackgroundAnalysisPanel

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.team.anxiang.data.Outcome
import com.team.anxiang.data.WorkState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.team.anxiang.R
import com.team.anxiang.context.*

@Composable
fun ImageWorkspace(model: EditorModel) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(model::open) }
    val choose = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    val pictures = remember {
        DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:${Environment.DIRECTORY_PICTURES}",
        )
    }
    var automatic by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var records by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val view: (Uri) -> Unit = { uri ->
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/png")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { context.startActivity(intent) } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "未找到图片查看器，可从保存文件夹打开", Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, "请从保存文件夹打开图片", Toast.LENGTH_LONG).show()
        }
    }
    val saveDocument = remember(pictures) {
        object : CreateDocument("image/png") {
            override fun createIntent(context: android.content.Context, input: String): Intent =
                super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, pictures)
        }
    }
    var launchedExportId by rememberSaveable { mutableStateOf<String?>(null) }
    val saveFile = rememberLauncherForActivityResult(saveDocument) { uri ->
        val id = launchedExportId
        launchedExportId = null
        if (id != null) model.completeExport(id, uri)
    }
    val exportRequest = model.exportRequest
    LaunchedEffect(exportRequest?.id) {
        if (exportRequest != null && launchedExportId != exportRequest.id) {
            launchedExportId = exportRequest.id
            try { saveFile.launch("安享-${java.util.UUID.randomUUID()}.png") }
            catch (_: Exception) {
                launchedExportId = null
                model.completeExport(exportRequest.id, null)
            }
        }
    }
    model.exportPrompt?.let { prompt ->
        AlertDialog(onDismissRequest = model::dismissExportPrompt,
            title = { Text("保存前请确认") },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                prompt.warnings.forEach { Text("• $it", Modifier.padding(bottom = 8.dp)) }
            } },
            confirmButton = { TextButton({ model.confirmExport(prompt.id) }) { Text("仍保存当前方案") } },
            dismissButton = { TextButton(model::dismissExportPrompt) { Text("返回调整") } })
    }
    val image = model.image
    val saved = model.lastSaved
    if (records) {
        BackHandler { records = false }
        Scaffold(containerColor = Mist, contentColor = Ink) { inset ->
            Column(Modifier.fillMaxSize().padding(inset).padding(20.dp)) {
                Header("处理记录", { records = false })
                Text("本次使用", Modifier.padding(vertical = 18.dp), color = Muted)
                if (model.records.isEmpty()) Text("还没有保存的图片", color = Muted)
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    model.records.forEachIndexed { i, uri ->
                        Surface(onClick = { view(uri) }, shape = RoundedCornerShape(16.dp), color = Color.White) {
                            Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                Glyph(R.drawable.ax_photo, tint = Muted)
                                Text("图片副本 ${model.records.size - i} · PNG", Modifier.padding(start = 12.dp), color = Ink)
                            }
                        }
                    }
                }
            }
        }
        return
    }
    if (image == null) {
        if (automatic == null) {
            RedactionHome(model.records, { records = true }, view) { automatic = it }
        } else {
            BackHandler { if (!model.interactionLocked) automatic = null }
            WorkspaceScreen(choose, model::openSample, { records = true }, model.busy, model.message) {
                if (!model.interactionLocked) automatic = null
            }
        }
        return
    }
    if (saved != null) {
        BackHandler { model.dismissSaved() }
        Scaffold(containerColor = Mist, contentColor = Ink) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 28.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(72.dp).background(Color(0xffedf5e6), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ax_check, tint = Color(0xff50851e), size = 34.dp)
                    }
                    Spacer(Modifier.height(20.dp))
                    Text("图片已保存", fontWeight = FontWeight.Bold, fontSize = 23.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("已生成新图片，原图未被修改", color = Muted, fontSize = 15.sp)
                    Spacer(Modifier.height(38.dp))
                    Action("查看图片") { view(saved) }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = model::close,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xffeef0f6), contentColor = Ink),
                    ) {
                        Text("继续处理", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        return
    }
    key(image.document.sessionId) {
        var platform by rememberSaveable { mutableStateOf(SharePlatform.WECHAT) }
        var audience by rememberSaveable { mutableStateOf(ShareAudience.MOMENTS) }
        val shareContext = remember(platform, audience) { structuredShareContext(platform, audience) }
        var requested by rememberSaveable { mutableStateOf(false) }
        var editing by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(shareContext, automatic) { if (automatic == true) model.selectPolicy(shareContext) }
        val activePolicy = model.sharePolicy?.takeIf { model.policyContext == shareContext }
        val activeAssessment = model.riskAssessment?.takeIf { model.assessmentContext == shareContext }
        val activeDecision = model.decisionResult?.takeIf { model.assessmentContext == shareContext }
        val policyInfo = activePolicy?.let { "${it.profile.title} · ${it.version}\n${it.profile.reason}" }
            ?: model.policyError.ifEmpty { "正在加载情境策略…" }
        if (automatic == true && !editing) {
            val state = model.ocrState
            val outcome = (state as? WorkState.Finished)?.outcome
            if (requested && outcome is Outcome.Success && activePolicy != null && activeAssessment != null && activeDecision != null) {
                val masks = model.items
                val back = { if (!model.interactionLocked) requested = false }
                val adjust = { editing = true }
                BackHandler(onBack = back)
                ResultScreen(image, model.fields, model.relations, masks, activeAssessment, activeDecision, policyInfo,
                    back, model::toggleMasks, adjust, model::requestExport,
                    enabled = !model.interactionLocked && !model.gestureActive && !model.exportPreparing,
                    canSave = model.renderReady,
                    processedBitmap = model.renderedFrame?.bitmap,
                    review = {
                        RiskReviewPanel(model.reviewSummary, model.reviewDetails)
                        BackgroundAnalysisPanel(model)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(model::undo, enabled = model.canUndo && !model.interactionLocked) { Text("撤销") }
                            TextButton(model::redo, enabled = model.canRedo && !model.interactionLocked) { Text("重做") }
                            TextButton(model::restoreSuggestions, enabled = !model.interactionLocked) { Text("恢复初始建议") }
                        }
                    })
            } else {
                val back = { model.close() }
                BackHandler(onBack = back)
                SceneScreen(platform, audience,
                    { platform = it; audience = ShareAudience.UNKNOWN },
                    { audience = it },
                    { preset ->
                        when (preset) {
                            Scene.MOMENTS -> { platform = SharePlatform.WECHAT; audience = ShareAudience.MOMENTS }
                            Scene.FAMILY -> { platform = SharePlatform.UNKNOWN; audience = ShareAudience.FAMILY }
                            Scene.PUBLIC_SOCIAL -> { platform = SharePlatform.XIAOHONGSHU; audience = ShareAudience.PUBLIC }
                        }
                    }, back, state == WorkState.Loading,
                    requested && outcome is Outcome.Failure,
                    activePolicy != null && (outcome !is Outcome.Success || activeDecision != null || model.assessmentError.isNotEmpty()),
                    policyInfo + if (model.analysisError.isNotEmpty()) "\n${model.analysisError}"
                        else if (model.assessmentError.isNotEmpty()) "\n${model.assessmentError}"
                        else if (outcome is Outcome.Success && activeDecision == null) "\n正在评估风险并生成遮挡建议…" else "",
                    outcome is Outcome.Success) {
                    requested = true
                    if (outcome !is Outcome.Success) model.recognizeText()
                    else if (model.assessmentError.isNotEmpty()) model.selectPolicy(shareContext)
                }
            }
        } else {
            var navigate by rememberSaveable { mutableStateOf(false) }
            var help by rememberSaveable { mutableStateOf(false) }
            var exit by rememberSaveable { mutableStateOf(false) }
            var showOcr by rememberSaveable { mutableStateOf(false) }
            var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
            val ocr = model.ocrState
            val spans = ((ocr as? WorkState.Finished)?.outcome as? Outcome.Success)?.value.orEmpty()
            val selected = spans.firstOrNull { it.id == selectedId }
            val back = { if (!model.interactionLocked) {
                if (automatic == true) editing = false
                else if (model.items.isEmpty()) model.close() else exit = true
            } }
            BackHandler(onBack = back)
            Scaffold(containerColor = Mist, contentColor = Ink) { inset ->
                Column(Modifier.fillMaxSize().padding(inset).padding(horizontal = 12.dp)) {
                    Header("编辑图片", back) { IconButton({ help = true }) { Glyph(R.drawable.ax_help, "操作说明") } }
                    MaskCanvas(
                        image, model, navigate,
                        Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)),
                        if (showOcr) spans else emptyList(), selectedId, { selectedId = it },
                    )
                    if (showOcr) {
                        val status = when (ocr) {
                            WorkState.Idle -> ""
                            WorkState.Loading -> "正在识别文字…"
                            is WorkState.Finished -> when (ocr.outcome) {
                                is Outcome.Failure -> model.analysisError.ifEmpty { "文字分析失败，可重试" }
                                is Outcome.Success -> if (spans.isEmpty()) "未识别到文字" else "识别到 ${spans.size} 行 · 点击蓝框查看原文"
                            }
                        }
                        if (status.isNotEmpty()) Text(status, Modifier.padding(top = 8.dp), color = Muted, fontSize = 13.sp)
                        selected?.let { span ->
                            Text(span.rawText, Modifier.padding(top = 4.dp),
                                color = Ink, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Surface(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp),
                        shape = CircleShape, color = Color.White, shadowElevation = 3.dp) {
                        Row {
                            IconButton(model::undo, enabled = model.canUndo && !model.interactionLocked) {
                                Glyph(R.drawable.ax_undo, "撤销", tint = if (model.canUndo) Ink else Color.LightGray) }
                            IconButton(model::redo, enabled = model.canRedo && !model.interactionLocked) {
                                Glyph(R.drawable.ax_redo, "重做", tint = if (model.canRedo) Ink else Color.LightGray) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Tool("遮挡", R.drawable.ax_edit, !navigate, !model.interactionLocked) { navigate = false }
                        Tool("缩放", R.drawable.ax_zoom, navigate, !model.interactionLocked) { navigate = true }
                        if (automatic == true) {
                            Tool(if (showOcr) "隐藏文字框" else "查看原文", R.drawable.ax_photo,
                                showOcr, !model.interactionLocked) {
                                showOcr = !showOcr
                                selectedId = null
                            }
                        }
                        Tool("换图", R.drawable.ax_photo, false, !model.interactionLocked, choose)
                    }
                    RiskReviewPanel(model.reviewSummary, model.reviewDetails)
                    BackgroundAnalysisPanel(model, allowSelection = true)
                    if (model.message.isNotBlank()) Text(model.message, color = Muted)
                    Box(Modifier.padding(vertical = 8.dp)) {
                        Action(if (model.exportPreparing) "正在检查保存方案…" else "保存图片",
                            !model.interactionLocked && !model.gestureActive && !model.exportPreparing && model.renderReady,
                            model::requestExport)
                    }
                }
            }
            if (help || exit) AlertDialog(onDismissRequest = { help = false; exit = false }, containerColor = Mist,
                title = { Text(if (help) "操作说明" else "离开编辑？", color = Ink) },
                text = { Text(if (help) "拖动画矩形，拖住框内移动，拖右下角蓝点调整大小。长按遮挡框可移除，误删可撤销。选择「缩放」可双指放大并平移。保存时会生成独立的 PNG 副本。" else "返回后将清除当前编辑。", color = Muted) },
                confirmButton = { TextButton({ if (exit) model.close() else help = false }) { Text(if (help) "知道了" else "返回首页") } },
                dismissButton = { if (exit) TextButton({ exit = false }) { Text("继续编辑") } })
        }
    }
}

@Composable
private fun Tool(label: String, icon: Int, selected: Boolean, enabled: Boolean, action: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).background(if (selected) Color(0xffe9eef8) else Color.Transparent)
        .clickable(enabled = enabled, onClick = action).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(icon, tint = if (selected) Blue else Ink)
        Text(label, fontSize = 12.sp, color = if (selected) Blue else Muted)
    }
}
