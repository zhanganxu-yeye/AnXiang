package com.team.anxiang.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.team.anxiang.data.MosaicRenderer
import com.team.anxiang.data.Outcome
import com.team.anxiang.data.ProcessingError
import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.model.RedactionItem
import com.team.anxiang.data.model.RedactionSource
import com.team.anxiang.sampling.BackgroundSampling
import com.team.anxiang.sampling.BitmapBackgroundPreparation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Collections
import kotlin.math.roundToInt

private fun gridCellSize(item: RedactionItem): Int {
    val r = item.regions.single()
    val h = if (item.source == RedactionSource.MANUAL) minOf(r.right - r.left, r.bottom - r.top) else r.bottom - r.top
    return (.4 * h).roundToInt().coerceIn(6, 24)
}

private fun cellCount(snapshot: RenderSnapshot): Long = snapshot.items.filter { it.enabled }.sumOf { item ->
    val r = item.regions.single().clippedTo(snapshot.size)
    if (r == null) 0L else {
        val cell = gridCellSize(item)
        ((r.right - 1) / cell - r.left / cell + 1).toLong() * ((r.bottom - 1) / cell - r.top / cell + 1)
    }
}

class PreparedRender internal constructor(val snapshot: RenderSnapshot,
    val palettes: Map<String, PaletteDecision>, val sampling: Map<String, BackgroundSampling>)

/** Published bitmaps are immutable by convention. UI/export references keep them alive; only
 * unpublished/cancelled buffers are recycled explicitly, never a bitmap held by Compose. */
data class RenderedFrame(val prepared: PreparedRender, val bitmap: Bitmap) {
    val key get() = prepared.snapshot.key
}

object RenderCoordinator {
    suspend fun prepare(image: UprightImage, snapshot: RenderSnapshot): PreparedRender {
        require(image.document.sessionId == snapshot.key.sessionId && image.document.uprightSize == snapshot.size)
        val rawSampling = BitmapBackgroundPreparation.prepare(image, snapshot.items, snapshot.exclusions,
            snapshot.analysisComplete, snapshot.exclusionOverflow, snapshot.backgroundSelection)
        return withContext(Dispatchers.Default) {
            val sampling = rawSampling.mapValues { (_, result) -> when (result) {
                is BackgroundSampling.Ready -> result.copy(samples = Collections.unmodifiableList(result.samples.toList()),
                    connections = Collections.unmodifiableList(result.connections.toList()))
                is BackgroundSampling.Fallback -> result
            } }
            val gridAllowed = cellCount(snapshot) <= snapshot.config.maxCells
            val palettes = snapshot.items.filter { it.enabled }.associate { item ->
                ensureActive()
                item.id to if (!gridAllowed) PaletteDecision(null, PaletteFallback.CELL_BUDGET)
                else BackgroundPalette.prepare(sampling.getValue(item.id), item.regions.single(),
                    AndroidLabColorSpace, snapshot.config) { ensureActive() }
            }
            PreparedRender(snapshot, Collections.unmodifiableMap(palettes), Collections.unmodifiableMap(sampling))
        }
    }

    suspend fun render(image: UprightImage, prepared: PreparedRender): RenderedFrame {
        var produced: Bitmap? = null
        var delivered = false
        try {
            val frame = withContext(Dispatchers.Default) {
                val snapshot = prepared.snapshot
                require(image.document.sessionId == snapshot.key.sessionId && image.document.uprightSize == snapshot.size)
                val copy = image.bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: error("Cannot allocate render bitmap")
                produced = copy
                val canvas = Canvas(copy)
                val paint = Paint().apply { isAntiAlias = false; isFilterBitmap = false; isDither = false }
                val masks = snapshot.items.filter { it.enabled }.sortedWith(compareBy(
                    { it.regions.single().top }, { it.regions.single().left }, { it.id }))
                var area = 0L
                for (item in masks) {
                    val r = item.regions.single().clippedTo(snapshot.size) ?: continue
                    area += (r.right - r.left).toLong() * (r.bottom - r.top)
                }
                require(area <= 128000000L) { "Render area budget exceeded" }
                val gridAllowed = cellCount(snapshot) <= snapshot.config.maxCells
                for (item in masks) {
                    ensureActive()
                    val r = item.regions.single().clippedTo(snapshot.size) ?: continue
                    val palette = prepared.palettes.getValue(item.id)
                    val field = palette.field.takeIf { gridAllowed }
                    paint.color = if (field == null) item.colorArgb else AndroidLabColorSpace.toArgb(
                        GridTexture.baseColor(field, r, (r.left + r.right) / 2.0, (r.top + r.bottom) / 2.0))
                    canvas.drawRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), paint)
                    if (field == null) continue
                    val size = gridCellSize(item)
                    for (cy in r.top / size..(r.bottom - 1) / size) {
                        ensureActive()
                        for (cx in r.left / size..(r.right - 1) / size) {
                            val left = maxOf(r.left, cx * size)
                            val top = maxOf(r.top, cy * size)
                            val right = minOf(r.right, (cx + 1) * size)
                            val bottom = minOf(r.bottom, (cy + 1) * size)
                            val base = GridTexture.baseColor(field, r, (left + right - 1) / 2.0, (top + bottom - 1) / 2.0)
                            val noise = GridTexture.lightnessNoise(item.renderSeed!!, cx, cy, snapshot.config.noiseLightness)
                            paint.color = AndroidLabColorSpace.toArgb(base.copy(l = (base.l + noise).coerceIn(0.0, 100.0)))
                            canvas.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), paint)
                        }
                    }
                }
                ensureActive()
                RenderedFrame(prepared, copy)
            }
            delivered = true
            return frame
        } finally { if (!delivered) produced?.recycle() }
    }
}

/** Existing renderer port remains available, bound to one immutable preparation. */
class PreparedMosaicRenderer(private val prepared: PreparedRender) : MosaicRenderer {
    override suspend fun render(image: UprightImage, items: List<RedactionItem>): Outcome<Bitmap> = try {
        require(items.sortedBy { it.id } == prepared.snapshot.items) { "Mask snapshot mismatch" }
        Outcome.Success(RenderCoordinator.render(image, prepared).bitmap)
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { Outcome.Failure(ProcessingError.RENDER) }
    catch (_: OutOfMemoryError) { Outcome.Failure(ProcessingError.RENDER) }
}
