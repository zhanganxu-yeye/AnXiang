package com.team.anxiang.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import java.io.IOException

object SolidRenderer : MosaicRenderer {
    override suspend fun render(image: UprightImage, items: List<RedactionItem>) = imageWork(ProcessingError.RENDER) {
        val copy = image.bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: throw IOException()
        val paint = Paint()
        val canvas = Canvas(copy)
        for (item in items.filter { it.enabled }) {
            paint.color = item.colorArgb
            for (region in item.regions) with(region) {
                canvas.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), paint)
            }
        }
        Outcome.Success(copy)
    }
}
