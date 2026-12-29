package com.team.anxiang.sampling

import androidx.core.graphics.ColorUtils
import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.RedactionItem
import com.team.anxiang.data.model.RedactionSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object BitmapBackgroundPreparation {
    suspend fun prepare(image: UprightImage, items: List<RedactionItem>, excluded: List<ImageRegion>,
        analysisComplete: Boolean, historyOverflow: Boolean, selection: ImageRegion? = null): Map<String, BackgroundSampling> =
        withContext(Dispatchers.Default) {
            val masks = items.filter { it.enabled }
            val fallback = when {
                !analysisComplete -> SamplingFallback.ANALYSIS_INCOMPLETE
                historyOverflow -> SamplingFallback.EXCLUSION_BUDGET
                else -> null
            }
            if (fallback != null) return@withContext masks.associate { it.id to BackgroundSampling.Fallback(fallback) }
            val size = image.document.uprightSize
            val index = SamplingExclusions.build(size, excluded, checkCancelled = { ensureActive() })
                ?: return@withContext masks.associate { it.id to BackgroundSampling.Fallback(SamplingFallback.EXCLUSION_BUDGET) }
            val lab = DoubleArray(3)
            val sampler = SafeBackgroundSampler(size, PixelReader { x, y -> image.bitmap.getPixel(x, y) },
                Lightness { ColorUtils.colorToLAB(it, lab); lab[0] }, index, checkCancelled = { ensureActive() })
            masks.associate { mask ->
                ensureActive()
                mask.id to if (selection != null) sampler.selected(selection)
                    else sampler.around(mask.regions.single(), mask.source == RedactionSource.MANUAL)
            }
        }
}
