package com.team.anxiang

import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.team.anxiang.data.Outcome
import com.team.anxiang.data.model.*
import com.team.anxiang.image.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ManualImageTest {
    @Test fun rotatedJpegAndEdgeMaskPreserveSource() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("sample", ".jpg", context.cacheDir)
        try {
            val raw = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
            raw.eraseColor(Color.WHITE)
            for (x in 0 until 32) for (y in 0 until 32) raw.setPixel(x, y, Color.BLACK)
            file.outputStream().use { assertTrue(raw.compress(Bitmap.CompressFormat.JPEG, 100, it)) }
            ExifInterface(file.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, "6")
                saveAttributes()
            }
            val original = file.readBytes()
            val image = (LocalNormalizer(context.contentResolver).normalize(Uri.fromFile(file)) as Outcome.Success).value
            assertEquals(PixelSize(32, 64), image.document.uprightSize)
            assertTrue(Color.red(image.bitmap.getPixel(8, 8)) < 5)
            assertTrue(Color.red(image.bitmap.getPixel(8, 50)) > 250)
            val mask = RedactionItem("edge", listOf(ImageRegion(0, 0, 16, 64)))
            val edited = (SolidRenderer.render(image, listOf(mask)) as Outcome.Success).value
            for (y in 0 until 64) for (x in 0 until 32) {
                val expected = if (x < 16) mask.colorArgb else image.bitmap.getPixel(x, y)
                assertEquals(expected, edited.getPixel(x, y))
            }
            assertArrayEquals(original, file.readBytes())
            val failure = DocumentDestination(context.contentResolver, Uri.fromFile(file)).save(edited, ImageFormat.PNG)
            assertTrue(failure is Outcome.Failure)
            assertArrayEquals(original, file.readBytes())
        } finally { file.delete() }
        Unit
    }
}
