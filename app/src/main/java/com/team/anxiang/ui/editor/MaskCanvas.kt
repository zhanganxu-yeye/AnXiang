package com.team.anxiang.ui.editor

import com.team.anxiang.ui.components.Blue

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.model.*
import java.util.UUID
import kotlin.math.*

@Composable
internal fun MaskCanvas(
    image: UprightImage, model: EditorModel, navigate: Boolean, modifier: Modifier,
    spans: List<OcrSpan>, selectedId: String?, onSpanTap: (String?) -> Unit,
) {
    DisposableEffect(image, navigate) {
        onDispose { model.updateGestureActive(false) }
    }
    val original = remember(image) { image.bitmap.asImageBitmap() }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var draft by remember { mutableStateOf<List<RedactionItem>?>(null) }
    val w = original.width
    val h = original.height
    val frame = model.renderedFrame
    val processed = remember(frame) { frame?.bitmap?.asImageBitmap() }
    val useProcessed = draft == null && !model.gestureActive && processed != null
    val scale = minOf(area.width.toFloat() / w, area.height.toFloat() / h) * zoom
    val origin = Offset((area.width - w * scale) / 2, (area.height - h * scale) / 2) + pan
    val tapCallback by rememberUpdatedState(onSpanTap)
    val tapModifier = Modifier.pointerInput(spans, origin, scale, navigate, model.interactionLocked, model.backgroundPicking) {
        if (scale <= 0 || model.interactionLocked) return@pointerInput
        detectTapGestures(
            onLongPress = if (navigate || model.backgroundPicking) null else { position ->
                val point = (position - origin) / scale
                val item = model.items.lastOrNull { mask -> mask.enabled && mask.regions.any { it.contains(point) } }
                if (item != null) model.removeMask(item.id)
            },
            onTap = { position ->
                val point = (position - origin) / scale
                if (model.backgroundPicking) {
                    if (point.x >= 0 && point.x < w && point.y >= 0 && point.y < h) {
                        val x = point.x.toInt()
                        val y = point.y.toInt()
                        model.selectBackground(ImageRegion(maxOf(0, x - 16), maxOf(0, y - 16), minOf(w, x + 17), minOf(h, y + 17)))
                    }
                    return@detectTapGestures
                }
                val match = spans.filter { it.region.contains(point) }
                    .minByOrNull { (it.region.right - it.region.left).toLong() * (it.region.bottom - it.region.top) }
                tapCallback(match?.id)
            },
        )
    }
    Canvas(modifier.semantics { contentDescription = "图片编辑区域" }
        .clipToBounds().background(Color(0xFFE7E6EB)).onSizeChanged { area = it }.then(tapModifier)
        .pointerInput(navigate, area, model.interactionLocked, model.backgroundPicking, if (navigate) null else origin, if (navigate) null else scale) {
            if (model.interactionLocked || area == IntSize.Zero) return@pointerInput
            if (model.backgroundPicking) return@pointerInput
            if (navigate) {
                detectTransformGestures { center, delta, factor, _ ->
                    val next = (zoom * factor).coerceIn(1f, 8f)
                    val relative = center - Offset(area.width / 2f, area.height / 2f)
                    val desired = relative + (pan - relative) * (next / zoom) + delta
                    val s = minOf(area.width.toFloat() / w, area.height.toFloat() / h) * next
                    val mx = maxOf(0f, (w * s - area.width) / 2)
                    val my = maxOf(0f, (h * s - area.height) / 2)
                    pan = Offset(desired.x.coerceIn(-mx, mx), desired.y.coerceIn(-my, my))
                    zoom = next
                }
            } else {
                var start = Offset.Zero
                var index = -1
                var resize = false
                var valid = false
                var id = ""
                fun point(p: Offset) = (p - origin) / scale
                detectDragGestures(
                    onDragStart = { pos ->
                        start = point(pos)
                        valid = start.x in 0f..w.toFloat() && start.y in 0f..h.toFloat()
                        if (valid) model.updateGestureActive(true)
                        id = UUID.randomUUID().toString()
                        index = model.items.indexOfLast { item ->
                            if (!item.enabled) return@indexOfLast false
                            val r = item.regions.single()
                            val corner = Offset(r.right.toFloat(), r.bottom.toFloat())
                            (start - corner).getDistance() * scale < 16.dp.toPx() ||
                                (start.x >= r.left && start.x < r.right && start.y >= r.top && start.y < r.bottom)
                        }
                        resize = index >= 0 && model.items[index].regions.single().let {
                            (start - Offset(it.right.toFloat(), it.bottom.toFloat())).getDistance() * scale < 16.dp.toPx()
                        }
                    },
                    onDragCancel = { draft = null; model.updateGestureActive(false) },
                    onDragEnd = { draft?.let(model::edit); draft = null; model.updateGestureActive(false) },
                ) { change, _ ->
                    if (!valid) return@detectDragGestures
                    change.consume()
                    val cur = point(change.position)
                    val x = cur.x.coerceIn(0f, w.toFloat())
                    val y = cur.y.coerceIn(0f, h.toFloat())
                    val existing = model.items.getOrNull(index)
                    val r = existing?.regions?.single()
                    val region = when {
                        r == null -> {
                            val l = floor(minOf(start.x, x)).toInt().coerceIn(0, w - 1)
                            val t = floor(minOf(start.y, y)).toInt().coerceIn(0, h - 1)
                            ImageRegion(l, t, ceil(maxOf(start.x, x)).toInt().coerceIn(l+1,w),
                                ceil(maxOf(start.y, y)).toInt().coerceIn(t+1,h))
                        }
                        resize -> r.copy(right = ceil(x).toInt().coerceIn(r.left+1,w),
                            bottom = ceil(y).toInt().coerceIn(r.top+1,h))
                        else -> {
                            val dx = (cur.x-start.x).roundToInt().coerceIn(-r.left,w-r.right)
                            val dy = (cur.y-start.y).roundToInt().coerceIn(-r.top,h-r.bottom)
                            ImageRegion(r.left+dx,r.top+dy,r.right+dx,r.bottom+dy)
                        }
                    }
                    draft = if (existing == null) model.items + RedactionItem(id, listOf(region))
                        else model.items.toMutableList().apply { set(index, existing.copy(regions = listOf(region), userModified = true)) }
                }
            }
        }) {
        if (scale <= 0) return@Canvas
        withTransform({ translate(origin.x, origin.y); scale(scale, scale, Offset.Zero) }) {
            drawImage(if (useProcessed) processed!! else original)
            model.backgroundSelection?.let { r ->
                drawRect(Color(0xff22aa88), Offset(r.left.toFloat(), r.top.toFloat()),
                    Size((r.right - r.left).toFloat(), (r.bottom - r.top).toFloat()), style = Stroke(2.dp.toPx() / scale))
            }
            for (span in spans) {
                val r = span.region
                drawRect(if (span.id == selectedId) Blue else Blue.copy(alpha = .8f),
                    Offset(r.left.toFloat(), r.top.toFloat()),
                    Size((r.right - r.left).toFloat(), (r.bottom - r.top).toFloat()),
                    style = Stroke((if (span.id == selectedId) 2.dp else 1.dp).toPx() / scale))
            }
            for (item in (draft ?: model.items).filter { it.enabled }) for (r in item.regions) {
                if (!useProcessed) drawRect(Color(item.colorArgb), Offset(r.left.toFloat(),r.top.toFloat()),
                    Size((r.right-r.left).toFloat(),(r.bottom-r.top).toFloat()))
                if (!navigate) {
                    val handle = Offset(r.right.toFloat(), r.bottom.toFloat())
                    drawRect(Blue, Offset(r.left.toFloat(), r.top.toFloat()),
                        Size((r.right-r.left).toFloat(), (r.bottom-r.top).toFloat()), style = Stroke(1.dp.toPx()/scale))
                    drawCircle(Color.White, 6.dp.toPx()/scale, handle)
                    drawCircle(Blue, 4.dp.toPx()/scale, handle)
                }
            }
        }
    }
}
