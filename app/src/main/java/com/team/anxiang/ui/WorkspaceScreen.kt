package com.team.anxiang.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.team.anxiang.R

internal val Mist = Color(0xfff8f9fd)
internal val Ink = Color(0xff202124)
internal val Muted = Color(0xff626878)
internal val Blue = Color(0xff2467c8)
private val Soft = Color(0xffeff1f7)

@Composable
internal fun Glyph(id: Int, hint: String? = null, tint: Color = Ink, size: Dp = 24.dp) {
    Icon(painterResource(id), hint, Modifier.size(size), tint)
}

@Composable
internal fun Action(label: String, enabled: Boolean = true, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Brand(large: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(if (large) 44.dp else 30.dp).background(Ink, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) { Glyph(R.drawable.ax_shield, tint = Color.White, size = if (large) 29.dp else 19.dp) }
        Spacer(Modifier.width(10.dp))
        Text("安享", color = Ink, fontWeight = FontWeight.Black, fontSize = if (large) 38.sp else 21.sp)
    }
}

@Composable
internal fun Welcome(start: () -> Unit) {
    Scaffold(containerColor = Mist, contentColor = Ink) { inset ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(inset)) {
            val available = maxHeight
            Canvas(Modifier.fillMaxSize()) {
                val lavender = Color(0xffbcbafa)
                drawCircle(Brush.radialGradient(listOf(lavender.copy(alpha=.35f), lavender.copy(alpha=.02f)),
                    center=Offset(size.width*.95f,size.height*.35f), radius=size.width*.78f),
                    size.width*.78f, Offset(size.width*1.37f,size.height*.43f))
                drawCircle(Brush.verticalGradient(listOf(lavender.copy(alpha=.46f), Color.Transparent),
                    startY=size.height*.36f, endY=size.height*.78f), size.width*.67f,
                    Offset(size.width*.64f,size.height*.36f+size.width*.67f))
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = available)
                .padding(horizontal = 30.dp, vertical = 26.dp), verticalArrangement = Arrangement.SpaceAround) {
                Column(Modifier.padding(12.dp)) {
                    Brand(true)
                    Spacer(Modifier.height(8.dp))
                    Text("图片隐私保护助手", color = Muted, fontSize = 20.sp, letterSpacing = 2.sp)
                }
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Feature(R.drawable.ax_photo, "选择需要处理的图片", "从相册导入，或试用示例图片")
                    Feature(R.drawable.ax_edit, "灵活遮挡与编辑", "手动画框，随时调整遮挡区域")
                    Feature(R.drawable.ax_shield, "安全保存副本", "生成新图片，保护原图")
                }
                Action("开始处理图片　→", click = start)
            }
        }
    }
}

@Composable
private fun Feature(icon: Int, title: String, detail: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(54.dp).background(Color.White.copy(.85f), CircleShape), contentAlignment = Alignment.Center) { Glyph(icon) }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(detail, color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun WorkspaceScreen(onChoose: () -> Unit, sample: (QuickSample) -> Unit, records: () -> Unit,
                             busy: Boolean, message: String, back: () -> Unit) {
    Scaffold(containerColor = Mist, contentColor = Ink) { inset ->
        Column(Modifier.fillMaxSize().padding(inset).verticalScroll(rememberScrollState()).padding(24.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                IconButton(back) { Glyph(R.drawable.ax_back, "返回") }
                Brand(false)
                IconButton(records) { Glyph(R.drawable.ax_clock, "处理记录") }
            }
            Spacer(Modifier.height(40.dp))
            Text("选择需要处理的图片", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("支持 JPEG、PNG 格式", color = Muted)
            Spacer(Modifier.height(28.dp))
            val edge = Color(0xffcdd1de)
            Box(Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(20.dp)).background(Soft)
                .clickable(enabled = !busy, onClick = onChoose), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRoundRect(edge, cornerRadius = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f,7f))))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(R.drawable.ax_photo, tint = Muted, size = 42.dp)
                    Spacer(Modifier.height(16.dp))
                    Text(if (busy) "正在读取图片…" else "点击选择图片", fontWeight = FontWeight.Bold)
                    Text("从相册导入", color = Muted, fontSize = 14.sp)
                }
            }
            if (message.isNotEmpty()) Text(message, Modifier.padding(top = 8.dp), color = Muted)
            Spacer(Modifier.height(32.dp))
            Text("快速示例", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            QuickSample.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { item ->
                        Column(Modifier.weight(1f)) {
                            Image(remember(item) { item.bitmap(200).asImageBitmap() }, item.title,
                                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !busy) { sample(item) }, contentScale = ContentScale.Crop)
                            Text(item.title, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp))
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
