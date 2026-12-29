package com.team.anxiang.render

import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize
import com.team.anxiang.data.model.RedactionItem
import java.util.Collections
import kotlin.random.Random

const val GRID_ALGORITHM_VERSION = 1
data class RenderKey(val sessionId: String, val editRevision: Long, val assessmentRevision: Long,
    val perceptionRevision: Long, val exclusionRevision: Long, val requestRevision: Long,
    val algorithmVersion: Int = GRID_ALGORITHM_VERSION)

/** All preparation inputs are copied before leaving the editor's main thread. */
class RenderSnapshot private constructor(
    val key: RenderKey, val size: PixelSize, val items: List<RedactionItem>,
    val exclusions: List<ImageRegion>, val analysisComplete: Boolean, val exclusionOverflow: Boolean,
    val backgroundSelection: ImageRegion?, val config: RenderConfig,
) {
    companion object {
        fun create(key: RenderKey, size: PixelSize, items: List<RedactionItem>, exclusions: List<ImageRegion>,
            analysisComplete: Boolean, exclusionOverflow: Boolean, backgroundSelection: ImageRegion? = null,
            config: RenderConfig = RenderConfig()): RenderSnapshot {
            require(key.algorithmVersion == GRID_ALGORITHM_VERSION)
            require(items.size <= 4096 && items.all { it.regions.size == 1 })
            require(items.map { it.id }.distinct().size == items.size)
            val frozen = items.map { item -> item.copy(
                regions = Collections.unmodifiableList(item.regions.toList()),
                entityIds = Collections.unmodifiableSet(item.entityIds.toSet()),
                renderSeed = item.renderSeed ?: Random.Default.nextLong())
            }.sortedBy { it.id }
            return RenderSnapshot(key, size, Collections.unmodifiableList(frozen),
                Collections.unmodifiableList((exclusions + frozen.flatMap { it.regions }).distinct()),
                analysisComplete, exclusionOverflow, backgroundSelection, config)
        }
    }
}

/** Pure deterministic noise: contains no source pixel, text, ID or mutable random generator. */
object GridTexture {
    fun lightnessNoise(seed: Long, cellX: Int, cellY: Int, amplitude: Double): Double {
        var value = seed xor (cellX.toLong() * -7046029254386353131L) xor
            (cellY.toLong() * -4658895280553007687L) xor GRID_ALGORITHM_VERSION.toLong()
        value = (value xor (value ushr 30)) * -4658895280553007687L
        value = (value xor (value ushr 27)) * -7723592293110705685L
        value = value xor (value ushr 31)
        return ((value ushr 11).toDouble() / 9007199254740991.0 * 2 - 1) * amplitude
    }

    fun baseColor(field: BackgroundField, region: ImageRegion, x: Double, y: Double): LabColor = when (field) {
        is BackgroundField.Uniform -> field.color
        is BackgroundField.Linear -> {
            val t = if (field.axis == GradientAxis.X) (x - region.left) / maxOf(1, region.right - region.left - 1)
                else (y - region.top) / maxOf(1, region.bottom - region.top - 1)
            field.start.mix(field.end, t.coerceIn(0.0, 1.0))
        }
    }
}
