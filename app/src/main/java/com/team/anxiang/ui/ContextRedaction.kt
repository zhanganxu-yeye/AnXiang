package com.team.anxiang.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.team.anxiang.R
import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Lime = Color(0xffeff7ca)
private val CardShape = RoundedCornerShape(22.dp)

internal enum class Scene(val title: String, val detail: String, val context: ShareContext) {
    MOMENTS(
        "发朋友圈", "你的朋友圈可见范围",
        ShareContext("朋友圈", "微信好友", "朋友圈可见范围", ContextSource.STRUCTURED, "demo"),
    ),
    FAMILY(
        "发给亲友", "私聊或亲友群内分享",
        ShareContext(null, "亲友", "私聊或亲友群", ContextSource.STRUCTURED, "demo"),
    ),
    PUBLIC_SOCIAL(
        "发到小红书等社交媒体", "公开发布，陌生人也可能看到",
        ShareContext("小红书等社交媒体", "公众", "公开", ContextSource.STRUCTURED, "demo"),
    ),
}

private fun demoFieldTypes(scene: Scene): Set<FieldType> = when (scene) {
    Scene.FAMILY -> setOf(FieldType.PHONE, FieldType.EMAIL)
    Scene.MOMENTS -> setOf(FieldType.PHONE, FieldType.EMAIL, FieldType.ADDRESS)
    Scene.PUBLIC_SOCIAL -> setOf(
        FieldType.NAME, FieldType.PHONE, FieldType.EMAIL, FieldType.ADDRESS,
        FieldType.ORDER_ID, FieldType.TRACKING_ID, FieldType.AMOUNT,
    )
}

internal fun demoMasks(fields: List<FieldEntity>, scene: Scene): List<RedactionItem> =
    fields.filter { it.status == EvidenceStatus.SUPPORTED && it.type in demoFieldTypes(scene) }
        .flatMap { field ->
            field.regions.mapIndexed { i, region ->
                RedactionItem("demo:${field.id}:$i", listOf(region), setOf(field.id),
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
                    ModeTile("情境自动打码", "选择分享情境，预览演示建议", R.drawable.ax_shield, Lime,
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
internal fun SceneScreen(scene: Scene, onScene: (Scene) -> Unit, back: () -> Unit, working: Boolean,
                         error: Boolean, start: () -> Unit) {
    Scaffold(containerColor = Mist, contentColor = Ink) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 18.dp)) {
            Header("情境选择", back)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("你打算把这张图片发给谁？选择分享范围，预览对应的演示遮挡建议。", color = Muted,
                    modifier = Modifier.padding(8.dp))
                Scene.entries.forEach { option ->
                    val selected = scene == option
                    Row(Modifier.fillMaxWidth().clip(CardShape)
                        .background(if (selected) Lime else Color.Transparent)
                        .selectable(selected, enabled = !working, role = Role.RadioButton) { onScene(option) }
                        .padding(horizontal = 17.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Glyph(R.drawable.ax_shield, tint = if (selected) Ink else Muted)
                        Column(Modifier.weight(1f)) {
                            Text(option.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(option.detail, color = Muted, fontSize = 14.sp)
                        }
                        if (selected) Glyph(R.drawable.ax_check, tint = Color(0xff355223), size = 20.dp)
                    }
                }
                if (error) Text("文字识别失败，可以重试或返回手动处理。", color = MaterialTheme.colorScheme.error)
            }
            Box(Modifier.padding(vertical = 12.dp)) {
                Action(if (working) "正在自动识别…" else if (error) "重新识别" else "开始自动识别", !working, start)
            }
        }
    }
}

@Composable
internal fun ResultScreen(
    image: UprightImage, fields: List<FieldEntity>, masks: List<RedactionItem>,
    back: () -> Unit, toggle: (String, Boolean) -> Unit, adjust: () -> Unit, apply: () -> Unit,
) {
    val enabled = masks.count { it.enabled }
    Scaffold(containerColor = Mist, contentColor = Ink) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 18.dp)) {
            Header("识别结果", back)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(shape = RoundedCornerShape(18.dp), color = Lime) {
                    Text(if (masks.isEmpty()) "演示建议 · 未找到可建议遮挡的字段" else "演示建议 · 已选 $enabled 处遮挡",
                        Modifier.fillMaxWidth().padding(14.dp), fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                val bitmap = remember(image) { image.bitmap.asImageBitmap() }
                Canvas(Modifier.fillMaxWidth().height(300.dp).clip(CardShape).background(Color(0xffe7e6eb))) {
                    val ratio = minOf(size.width / bitmap.width, size.height / bitmap.height)
                    val x = (size.width - bitmap.width * ratio) / 2
                    val y = (size.height - bitmap.height * ratio) / 2
                    withTransform({ translate(x, y); scale(ratio, ratio, Offset.Zero) }) {
                        drawImage(bitmap)
                        for (mask in masks.filter { it.enabled }) for (r in mask.regions) {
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
                        val byId = fields.associateBy { it.id }
                        masks.forEach { mask ->
                            val field = byId[mask.entityIds.first()] ?: return@forEach
                            HorizontalDivider(color = Mist)
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(field.type.label, fontWeight = FontWeight.SemiBold)
                                    Text(field.evidence, color = Muted, fontSize = 12.sp)
                                }
                                Checkbox(mask.enabled, onCheckedChange = { toggle(mask.id, it) })
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(adjust, Modifier.weight(1f).heightIn(min = 54.dp)) { Text("调整遮挡", color = Ink) }
                Button(apply, Modifier.weight(1f).heightIn(min = 54.dp), enabled = enabled > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink)) { Text("一键遮挡") }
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
