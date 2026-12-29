package com.team.anxiang.ui.samples

import android.graphics.*
import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.model.ImageDocument
import com.team.anxiang.data.model.ImageFormat
import com.team.anxiang.data.model.ImageOrientation
import com.team.anxiang.data.model.PixelSize
import java.util.UUID

internal enum class QuickSample(val title: String, val lines: List<String>, val accent: Int) {
    PARCEL("示例运单", listOf("收件人　小安", "电话　　138****5678", "地址　　云朵路七号"), 0xff28292c.toInt()),
    ORDER("订单详情", listOf("订单号　AX20260018", "商品　　帆布手提袋", "合计　　¥ 39.00"), 0xff3e719c.toInt()),
    CARD("会员卡", listOf("持卡人　小安", "会员号　AX 008 012", "门店　　云朵书店"), 0xff427887.toInt()),
    SERVICE("服务点信息", listOf("服务点：云朵服务站", "电话　　138****5678", "地址　　云朵路七号"), 0xff3e719c.toInt()),
    MULTILINE("跨行地址", listOf("收件人：小安", "电话　　138****5678", "地址：云朵市云朵路七号", "　　　云朵小区三栋201室"), 0xff28292c.toInt()),
    PROFILE("组合线索", listOf("收件人：小安", "所在地区：云朵市", "电话　　138****5678"), 0xff427887.toInt());

    fun bitmap(width: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, width * 5 / 4, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        c.scale(width / 480f, width / 480f)
        c.drawColor(if (this == PARCEL) 0xffd6d0c8.toInt() else 0xffe1e5ef.toInt())
        if (this == PARCEL) c.rotate(-6f, 240f, 300f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        c.drawRoundRect(25f, 70f, 455f, 532f, 8f, 8f, p)
        p.color = accent
        p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = 38f
        c.drawText(title, 57f, 152f, p)
        p.strokeWidth = 2f
        c.drawLine(56f, 180f, 420f, 180f, p)
        p.typeface = Typeface.DEFAULT
        p.textSize = 23f
        lines.forEachIndexed { i, text -> c.drawText(text, 57f, 244f + i * 56f, p) }
        var x = 56
        while (x < 417) {
            val bar = 2 + (x % 7)
            c.drawRect(x.toFloat(), 427f, (x + bar).toFloat(), 473f, p)
            x += bar + 3
        }
        return bitmap
    }

    fun image(): UprightImage {
        val bmp = bitmap(960)
        return UprightImage(ImageDocument(UUID.randomUUID().toString(), "sample://$name",
            PixelSize(bmp.width, bmp.height), ImageOrientation.NORMAL, ImageFormat.PNG), bmp)
    }
}
