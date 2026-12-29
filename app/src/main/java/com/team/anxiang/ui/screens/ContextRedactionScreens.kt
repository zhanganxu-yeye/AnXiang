package com.team.anxiang.ui.screens

import com.team.anxiang.ui.details.relationDetail
import com.team.anxiang.ui.components.Mist
import com.team.anxiang.ui.components.Ink
import com.team.anxiang.ui.components.Muted
import com.team.anxiang.ui.components.Glyph
import com.team.anxiang.ui.components.Action
import com.team.anxiang.ui.components.Header
import com.team.anxiang.decision.DecisionResult
import com.team.anxiang.data.SolveStatus

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.team.anxiang.R
import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.ResolvedRelations
import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.relation.RuleRelationResolver
import com.team.anxiang.data.model.*
import com.team.anxiang.policy.CURRENT_POLICY_VERSION
import com.team.anxiang.context.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Lime = Color(0xffeff7ca)
private val CardShape = RoundedCornerShape(22.dp)

internal enum class Scene(val title: String, val detail: String, private val input: ShareContext) {
    MOMENTS(
        "发朋友圈", "你的朋友圈可见范围",
        ShareContext("微信", "微信好友", "朋友圈可见范围", ContextSource.STRUCTURED, CURRENT_POLICY_VERSION),
    ),
    FAMILY(
        "发给亲友", "私聊或亲友群内分享",
        ShareContext(null, "亲友", "私聊或亲友群", ContextSource.STRUCTURED, CURRENT_POLICY_VERSION),
    ),
    PUBLIC_SOCIAL(
        "发到小红书等社交媒体", "公开发布，陌生人也可能看到",
        ShareContext("小红书等社交媒体", "公众", "公开", ContextSource.STRUCTURED, CURRENT_POLICY_VERSION),
    );
    private val provider = StructuredContextProvider(input.platform, input.audience, input.visibility, input.policyVersion)
    val context: ShareContext get() = provider.snapshot
}

private fun demoFieldTypes(scene: Scene): Set<FieldType> = when (scene) {
    Scene.FAMILY -> setOf(FieldType.PHONE, FieldType.EMAIL)
    Scene.MOMENTS -> setOf(FieldType.PHONE, FieldType.EMAIL, FieldType.ADDRESS)
    Scene.PUBLIC_SOCIAL -> setOf(
        FieldType.NAME, FieldType.PHONE, FieldType.EMAIL, FieldType.ADDRESS,
        FieldType.ORDER_ID, FieldType.TRACKING_ID, FieldType.AMOUNT,
    )
}

internal fun demoMasks(
    fields: List<FieldEntity>, scene: Scene,
    relations: ResolvedRelations = ResolvedRelations(emptyList(), emptyList()),
    suggestedTypes: Set<FieldType> = demoFieldTypes(scene),
): List<RedactionItem> =
    fields.filter { it.status == EvidenceStatus.SUPPORTED && it.type in suggestedTypes }
        .flatMap { field ->
            val continuationIds = if (field.type == FieldType.ADDRESS) relations.relations.filter {
                it.toId == field.id && it.type == RuleRelationResolver.CONTINUES_ADDRESS && it.status == EvidenceStatus.SUPPORTED
            }.map { it.fromId }.toSet() else emptySet()
            val entityIds = setOf(field.id) + continuationIds
            val regions = field.regions + fields.filter { it.id in continuationIds }.flatMap { it.regions }
            regions.distinct().mapIndexed { i, region ->
                RedactionItem("demo:${field.id}:$i", listOf(region), entityIds,
                    source = RedactionSource.AUTOMATIC, reason = "演示建议 · ${scene.title}（${scene.context.visibility}）")
            }
        }
        .distinctBy { it.regions }

@Composable
internal fun RedactionHome(
    records: List<Uri>,
    openRecords: () -> Unit,
    openRecord: (Uri) -> Unit,
    chooseMode: (Boolean) -> Unit,
) {
    Scaffold(containerColor = Mist, contentColor = Ink) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Glyph(R.drawable.ax_shield)
                    Text("安享", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(openRecords) { Glyph(R.drawable.ax_clock, "处理记录") }
            }
            Spacer(Modifier.height(24.dp))
            Text("让分享更安心", fontSize = 36.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(8.dp))
            Text("识别图片中的隐私信息，按情境选择遮挡", color = Muted)
            Spacer(Modifier.height(26.dp))
            Surface(shape = CardShape, color = Color.White) {
                Column(
                    Modifier.fillMaxWidth().padding(12.dp).height(IntrinsicSize.Min),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ModeTile("情境自动打码", "选择分享情境，查看保护建议", R.drawable.ax_shield, Lime,
                        Modifier.weight(1f)) { chooseMode(true) }
                    ModeTile("手动打码", "自由选择遮挡区域", R.drawable.ax_photo, Mist,
                        Modifier.weight(1f)) { chooseMode(false) }
                }
            }
            Spacer(Modifier.height(26.dp))
            Surface(shape = CardShape, color = Color.White) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("最近处理", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        TextButton(openRecords) { Text("查看全部 ›", color = Ink) }
                    }
                    if (records.isEmpty()) Text("保存的图片将在这里显示", color = Muted,
                        modifier = Modifier.padding(vertical = 12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        records.take(3).forEachIndexed { index, uri ->
                            RecentImage(uri, "图片副本 ${records.size - index}", Modifier.weight(1f)) { openRecord(uri) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentImage(uri: Uri, label: String, modifier: Modifier, open: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val preview by produceState<android.graphics.Bitmap?>(null, uri) {
        value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) withContext(Dispatchers.IO) {
            try { resolver.loadThumbnail(uri, android.util.Size(180, 180), null) }
            catch (_: java.io.IOException) { null }
            catch (_: SecurityException) { null }
        } else null
    }
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = open)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Mist), contentAlignment = Alignment.Center) {
            val bitmap = preview
            if (bitmap == null) Glyph(R.drawable.ax_photo, tint = Muted)
            else Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(label, modifier = Modifier.padding(vertical = 6.dp), fontSize = 13.sp)
    }
}

@Composable
private fun ModeTile(
    title: String, detail: String, icon: Int, background: Color, modifier: Modifier, click: () -> Unit,
) {
    Surface(onClick = click, modifier = modifier.fillMaxWidth().heightIn(min = 104.dp),
        shape = RoundedCornerShape(18.dp), color = background) {
        Row(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Glyph(icon)
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(detail, color = Muted, fontSize = 13.sp)
            }
            Text("›", color = Muted, fontSize = 24.sp)
        }
    }
}

@Composable
internal fun SceneScreen(platform: SharePlatform, audience: ShareAudience,
                         onPlatform: (SharePlatform) -> Unit, onAudience: (ShareAudience) -> Unit,
                         onPreset: (Scene) -> Unit, back: () -> Unit, working: Boolean,
                         error: Boolean, policyReady: Boolean, policyInfo: String, cached: Boolean, start: () -> Unit) {
    Scaffold(containerColor = Mist, contentColor = Ink) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 18.dp)) {
            Header("情境选择", back)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("选择分享平台和对象，按可见范围评估保护建议。", color = Muted,
                    modifier = Modifier.padding(8.dp))
                ContextChoice("分享平台", platform, SharePlatform.entries.toList(), { it.title }, !working, onPlatform)
                ContextChoice("分享对象", audience, audienceOptions(platform), { it.title }, !working, onAudience)
                val context = remember(platform, audience) { structuredShareContext(platform, audience) }
                Text("当前情境：${context.platform ?: "未知平台"} / ${context.audience ?: "未知对象"} / ${context.visibility ?: "未知范围"}",
                    color = Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
                Text("快捷选择", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Scene.entries.forEach { preset ->
                        OutlinedButton(onClick = { onPreset(preset) }, enabled = !working, modifier = Modifier.weight(1f)) {
                            Text(when (preset) { Scene.MOMENTS -> "朋友圈"; Scene.FAMILY -> "亲友"; Scene.PUBLIC_SOCIAL -> "公开" }, fontSize = 13.sp)
                        }
                    }
                }
                Text(policyInfo, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
                if (cached) Text("已保留本图识别结果，切换情境无需重新识别。", color = Muted, fontSize = 13.sp)
                if (error) Text("文字分析未完成，可以重试或返回手动处理。", color = MaterialTheme.colorScheme.error)
            }
            Box(Modifier.padding(vertical = 12.dp)) {
                Action(if (working) "正在自动识别…" else if (!policyReady) "等待策略加载" else if (cached) "按新情境查看建议" else if (error) "重新识别" else "开始自动识别", !working && policyReady, start)
            }
        }
    }
}

@Composable
private fun <T> ContextChoice(label: String, selected: T, options: List<T>, title: (T) -> String,
                              enabled: Boolean, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
            Text("$label：${title(selected)}", modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Start)
            Text("▾")
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            options.forEach { option -> DropdownMenuItem(text = { Text(title(option)) },
                onClick = { expanded = false; choose(option) }) }
        }
    }
}

@Composable
internal fun ResultScreen(
    image: UprightImage, fields: List<FieldEntity>, relations: ResolvedRelations, masks: List<RedactionItem>,
    assessment: RiskAssessment, decision: DecisionResult, policyInfo: String, back: () -> Unit,
    toggle: (Set<String>, Boolean) -> Unit, adjust: () -> Unit, apply: () -> Unit,
    enabled: Boolean = true, review: @Composable () -> Unit = {},
    processedBitmap: android.graphics.Bitmap? = null,
    canSave: Boolean = true,
) {
    val enabledCount = masks.count { it.enabled }
    Scaffold(containerColor = Mist, contentColor = Ink) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 18.dp)) {
            Header("识别结果", back)
            Text(policyInfo, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(shape = RoundedCornerShape(18.dp), color = Lime) {
                    Text(if (masks.isEmpty()) "保护建议 · 暂无自动遮挡项" else "保护建议 · 已选 $enabledCount 处遮挡",
                        Modifier.fillMaxWidth().padding(14.dp), fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                Surface(shape = CardShape, color = Color.White) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        val status = when {
                            "execution-fallback" in decision.explanation.fallbackReasons -> "已回退保守建议，初始方案已复核"
                            decision.plan.timedOut -> "限时可行方案，未证明最优"
                            decision.plan.status == SolveStatus.OPTIMAL -> "当前模型目标最优，初始方案已复核"
                            else -> "近似可行方案，未证明最优"
                        }
                        Text(status, fontWeight = FontWeight.SemiBold)
                        Text("初始信息损失代价 ${decision.explanation.totalLoss} · 选择 ${decision.explanation.selectedFieldIds.size} 个字段",
                            color = Muted, fontSize = 12.sp)
                        Text("以上状态仅对应初始建议；当前方案请以下方实时复核为准。", color = Muted, fontSize = 12.sp)
                        var showRequirements by remember(assessment) { mutableStateOf(false) }
                        val independent = assessment.constraints.count { it.alternatives.size == 1 }
                        val combined = assessment.constraints.size - independent
                        val pending = assessment.evidence.count { it.status == EvidenceStatus.NEEDS_REVIEW }
                        Text("保护要求与依据", fontWeight = FontWeight.Bold)
                        Text("独立保护 $independent 项 · 组合保护 $combined 项 · 待确认 $pending 项", color = Muted, fontSize = 12.sp)
                        Text(when {
                            combined > 0 -> "组合保护至少隐藏其中一个完整字段；当前建议按信息损失代价选择。"
                            independent > 0 -> "当前按独立保护要求预览，请核对后调整。"
                            else -> "当前没有确定的保护约束，请核对待确认文字。"
                        }, color = Muted, fontSize = 12.sp)
                        TextButton(onClick = { showRequirements = !showRequirements }) {
                            Text(if (showRequirements) "收起保护要求" else "展开保护要求")
                        }
                        if (showRequirements) {
                            val byId = fields.associateBy { it.id }
                            val evidenceById = assessment.evidence.associateBy { it.id }
                            assessment.constraints.forEach { constraint ->
                                val labels = constraint.alternatives.mapNotNull { byId[it]?.type?.label }.joinToString(" / ")
                                Text(if (constraint.alternatives.size == 1) "独立保护：$labels" else "组合保护：$labels，至少隐藏一项", fontSize = 13.sp)
                                evidenceById[constraint.evidenceId]?.let { Text(it.basis, color = Muted, fontSize = 12.sp) }
                                Spacer(Modifier.height(8.dp))
                            }
                            if (assessment.constraints.isEmpty()) Text("当前没有确定的保护约束；请继续核对待确认文字。", color = Muted, fontSize = 12.sp)
                        }
                    }
                }
                review()
                val bitmap = remember(image, processedBitmap) { (processedBitmap ?: image.bitmap).asImageBitmap() }
                Canvas(Modifier.fillMaxWidth().height(300.dp).clip(CardShape).background(Color(0xffe7e6eb))) {
                    val ratio = minOf(size.width / bitmap.width, size.height / bitmap.height)
                    val x = (size.width - bitmap.width * ratio) / 2
                    val y = (size.height - bitmap.height * ratio) / 2
                    withTransform({ translate(x, y); scale(ratio, ratio, Offset.Zero) }) {
                        drawImage(bitmap)
                        for (mask in masks.filter { it.enabled && processedBitmap == null }) for (r in mask.regions) {
                            drawRect(Color(mask.colorArgb), Offset(r.left.toFloat(), r.top.toFloat()),
                                Size((r.right - r.left).toFloat(), (r.bottom - r.top).toFloat()))
                        }
                    }
                }
                Surface(shape = CardShape, color = Color.White) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text("识别详情", fontWeight = FontWeight.Bold)
                        val unknown = fields.count { it.status == EvidenceStatus.NEEDS_REVIEW }
                        if (unknown > 0) Text("另有 ${unknown} 项文字待确认", color = Muted, fontSize = 13.sp)
                        if (masks.isEmpty()) Text("可以进入编辑页手动画框。", color = Muted)
                        fields.forEach { field ->
                            val fieldMasks = masks.filter { field.id in it.entityIds }
                            val detail = remember(field, fields, relations) { relationDetail(field, fields, relations) }
                            var expanded by remember(field.id) { mutableStateOf(false) }
                            HorizontalDivider(color = Mist)
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(field.type.label, fontWeight = FontWeight.SemiBold)
                                        Text(field.normalizedValue ?: field.rawText, fontSize = 13.sp)
                                        Text(detail.ownership, color = Muted, fontSize = 12.sp)
                                        if (field.status == EvidenceStatus.NEEDS_REVIEW)
                                            Text("字段识别待确认", color = Muted, fontSize = 12.sp)
                                    }
                                    if (fieldMasks.isNotEmpty()) Checkbox(
                                        checked = fieldMasks.all { it.enabled },
                                        onCheckedChange = { selected -> toggle(fieldMasks.map { it.id }.toSet(), selected) },
                                        enabled = enabled,
                                        modifier = Modifier.semantics { contentDescription = "${field.type.label}遮挡开关" },
                                    )
                                }
                                if (detail.repeatedRegions > 1) Text(
                                    "相同值关联 ${detail.repeatedRegions} 处位置；不代表同一人",
                                    color = Muted, fontSize = 12.sp)
                                TextButton(onClick = { expanded = !expanded }) {
                                    Text(if (expanded) "收起依据" else "查看依据")
                                }
                                if (expanded) {
                                    fieldMasks.mapNotNull { it.reason }.distinct().forEach {
                                        Text("选择原因：$it", color = Muted, fontSize = 12.sp)
                                    }
                                    Text("字段依据：${field.evidence}", color = Muted, fontSize = 12.sp)
                                    detail.reasons.forEach { Text(it, color = Muted, fontSize = 12.sp) }
                                    assessment.evidence.filter { field.id in it.entityIds }.forEach { risk ->
                                        val title = when (risk.type) {
                                            "COMBINATION" -> "组合保护依据"
                                            "REVIEW_REQUIRED" -> "待确认依据"
                                            else -> "独立保护依据"
                                        }
                                        Text("$title：${risk.basis}", color = Muted, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(adjust, Modifier.weight(1f).heightIn(min = 54.dp), enabled = enabled) { Text("调整遮挡", color = Ink) }
                Button(apply, Modifier.weight(1f).heightIn(min = 54.dp), enabled = enabled && canSave,
                    colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink)) { Text("保存图片") }
            }
        }
    }
}

private val FieldType.label: String get() = when (this) {
    FieldType.NAME -> "姓名"
    FieldType.PHONE -> "电话号码"
    FieldType.EMAIL -> "邮箱"
    FieldType.ADDRESS -> "地址"
    FieldType.REGION -> "地区"
    FieldType.ORDER_ID -> "订单号"
    FieldType.TRACKING_ID -> "运单号"
    FieldType.AMOUNT -> "金额"
    FieldType.UNKNOWN -> "待确认"
}
