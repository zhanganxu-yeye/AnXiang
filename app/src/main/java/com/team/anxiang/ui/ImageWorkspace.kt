package com.team.anxiang.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.team.anxiang.R

@Composable
fun ImageWorkspace(model: EditorModel) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(model::open) }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree()) { it?.let(model::save) }
    val choose = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    var started by rememberSaveable { mutableStateOf(false) }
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
    val image = model.image
    val saved = model.lastSaved
    if (!started) { Welcome { started = true }; return }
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
        BackHandler { if (!model.busy) started = false }
        WorkspaceScreen(choose, model::openSample, { records = true }, model.busy, model.message)
        return
    }
    if (saved != null) {
        BackHandler { model.dismissSaved() }
        AlertDialog(onDismissRequest = model::dismissSaved, containerColor = Mist,
            icon = { Box(Modifier.size(64.dp).background(Color(0xffeaf4df), CircleShape), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ax_check, tint = Color(0xff578621), size = 32.dp)
            } }, title = { Text("图片已保存", color = Ink) },
            text = { Text("已生成新图片，原图未被修改。", color = Muted) },
            confirmButton = { Action("查看图片") { view(saved) } },
            dismissButton = { TextButton(onClick = model::close) { Text("继续处理", color = Ink) } })
        return
    }
    key(image.document.sessionId) {
        var navigate by rememberSaveable { mutableStateOf(false) }
        var help by rememberSaveable { mutableStateOf(false) }
        var exit by rememberSaveable { mutableStateOf(false) }
        val back = { if (!model.busy) { if (model.items.isEmpty()) model.close() else exit = true } }
        BackHandler(onBack = back)
        Scaffold(containerColor = Mist, contentColor = Ink) { inset ->
            Column(Modifier.fillMaxSize().padding(inset).padding(horizontal = 12.dp)) {
                Header("编辑图片", back) { IconButton({ help = true }) { Glyph(R.drawable.ax_help, "操作说明") } }
                MaskCanvas(image, model, navigate, Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)))
                Surface(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp),
                    shape = CircleShape, color = Color.White, shadowElevation = 3.dp) {
                    Row {
                        IconButton(model::undo, enabled = model.canUndo && !model.busy) {
                            Glyph(R.drawable.ax_undo, "撤销", tint = if (model.canUndo) Ink else Color.LightGray) }
                        IconButton(model::redo, enabled = model.canRedo && !model.busy) {
                            Glyph(R.drawable.ax_redo, "重做", tint = if (model.canRedo) Ink else Color.LightGray) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Tool("遮挡", R.drawable.ax_edit, !navigate, !model.busy) { navigate = false }
                    Tool("缩放", R.drawable.ax_zoom, navigate, !model.busy) { navigate = true }
                    Tool("换图", R.drawable.ax_photo, false, !model.busy, choose)
                }
                if (model.message.isNotBlank()) Text(model.message, color = Muted)
                Box(Modifier.padding(vertical = 8.dp)) {
                    Action("保存图片", !model.busy && model.items.isNotEmpty()) { folder.launch(null) }
                }
            }
        }
        if (help || exit) AlertDialog(onDismissRequest = { help = false; exit = false }, containerColor = Mist,
            title = { Text(if (help) "操作说明" else "离开编辑？", color = Ink) },
            text = { Text(if (help) "拖动画矩形，拖住框内移动，拖右下角蓝点调整大小。选择「缩放」可双指放大并平移。保存时会生成独立的 PNG 副本。" else "返回后将清除当前编辑。", color = Muted) },
            confirmButton = { TextButton({ if (exit) model.close() else help = false }) { Text(if (help) "知道了" else "返回首页") } },
            dismissButton = { if (exit) TextButton({ exit = false }) { Text("继续编辑") } })
    }
}

@Composable
private fun Header(title: String, back: () -> Unit, end: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().height(58.dp)) {
        IconButton(back, Modifier.align(Alignment.CenterStart)) { Glyph(R.drawable.ax_back, "返回") }
        Text(title, Modifier.align(Alignment.Center), color = Ink, fontWeight = FontWeight.Bold, fontSize = 19.sp)
        Box(Modifier.align(Alignment.CenterEnd)) { end() }
    }
}

@Composable
private fun Tool(label: String, icon: Int, selected: Boolean, enabled: Boolean, action: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).background(if (selected) Color(0xffe9eef8) else Color.Transparent)
        .clickable(enabled = enabled, onClick = action).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(icon, tint = if (selected) Blue else Ink)
        Text(label, fontSize = 12.sp, color = if (selected) Blue else Muted)
    }
}
