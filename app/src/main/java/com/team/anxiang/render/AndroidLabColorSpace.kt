package com.team.anxiang.render

import androidx.core.graphics.ColorUtils

object AndroidLabColorSpace : LabColorSpace {
    override fun fromArgb(argb: Int): LabColor {
        require(argb ushr 24 == 255)
        val lab = DoubleArray(3)
        ColorUtils.colorToLAB(argb, lab)
        return LabColor(lab[0], lab[1], lab[2])
    }
    override fun toArgb(color: LabColor): Int =
        ColorUtils.LABToColor(color.l.coerceIn(0.0, 100.0), color.a, color.b) or 0xFF000000.toInt()
}
