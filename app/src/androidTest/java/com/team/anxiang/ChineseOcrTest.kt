package com.team.anxiang

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.team.anxiang.image.LocalNormalizer
import java.io.File
import com.team.anxiang.data.Outcome
import com.team.anxiang.data.UprightImage
import com.team.anxiang.data.model.*
import com.team.anxiang.ocr.ChineseOcr
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChineseOcrTest {
    @Test fun findsChineseTextAtExpectedRowsInLongScreenshot() = runBlocking {
        val bitmap = Bitmap.createBitmap(720, 3400, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 64f }
            canvas.drawText("收件人 小安", 80f, 200f, paint)
            canvas.drawText("订单编号 123456", 80f, 1850f, paint)
            canvas.drawText("配送地址 北京市", 80f, 3100f, paint)
            val spans = ChineseOcr().recognize(document(bitmap)).let {
                assertTrue(it is Outcome.Success)
                (it as Outcome.Success).value
            }
            val first = spans.single { it.rawText.contains("收件人") }
            val middle = spans.single { it.rawText.contains("订单编号") }
            val last = spans.single { it.rawText.contains("配送地址") }
            assertTrue(first.region.top in 125..195)
            assertTrue(middle.region.top in 1775..1845)
            assertTrue(last.region.top in 3025..3095)
            assertTrue(first.readingOrder < middle.readingOrder && middle.readingOrder < last.readingOrder)
        } finally { bitmap.recycle() }
    }

    @Test fun blankImageReturnsSuccessfulEmptyResult() = runBlocking {
        val bitmap = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE)
            assertEquals(Outcome.Success(emptyList<OcrSpan>()), ChineseOcr().recognize(document(bitmap)))
        } finally { bitmap.recycle() }
    }

    @Test fun findsChatLineAfterExifRotation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("ocr-chat", ".jpg", context.cacheDir)
        val upright = Bitmap.createBitmap(680, 480, Bitmap.Config.ARGB_8888)
        try {
            upright.eraseColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 56f }
            Canvas(upright).drawText("明天见", 100f, 250f, paint)
            val encoded = Bitmap.createBitmap(upright, 0, 0, upright.width, upright.height,
                Matrix().apply { setRotate(-90f) }, false)
            try {
                file.outputStream().use { assertTrue(encoded.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            } finally { encoded.recycle() }
            ExifInterface(file.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, "6")
                saveAttributes()
            }
            val image = (LocalNormalizer(context.contentResolver).normalize(Uri.fromFile(file)) as Outcome.Success).value
            try {
                val spans = (ChineseOcr().recognize(image) as Outcome.Success).value
                val line = spans.single { it.rawText.replace(" ", "").contains("明天见") }
                assertTrue(line.region.left in 90..125)
                assertTrue(line.region.top in 185..230)
            } finally { image.bitmap.recycle() }
        } finally {
            upright.recycle()
            file.delete()
        }
    }

    private fun document(bitmap: Bitmap) = UprightImage(
        ImageDocument("ocr-test", "sample://ocr", PixelSize(bitmap.width, bitmap.height),
            ImageOrientation.NORMAL, ImageFormat.PNG),
        bitmap,
    )
}
