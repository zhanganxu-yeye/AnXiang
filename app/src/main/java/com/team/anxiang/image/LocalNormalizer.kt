package com.team.anxiang.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import java.io.IOException
import java.util.UUID

class LocalNormalizer(private val resolver: ContentResolver) : ImageNormalizer {
    override suspend fun normalize(source: Uri) = imageWork(ProcessingError.READ) {
        fun stream() = resolver.openInputStream(source) ?: throw IOException()
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        stream().use { BitmapFactory.decodeStream(it, null, info) }
        val format = when (info.outMimeType) {
            "image/jpeg" -> ImageFormat.JPEG
            "image/png" -> ImageFormat.PNG
            else -> return@imageWork Outcome.Failure(ProcessingError.UNSUPPORTED_FORMAT)
        }
        val raw = PixelSize(info.outWidth, info.outHeight)
        // Reserve headroom for decoder, upright image, render copy and preview.
        if (raw.width.toLong() * raw.height * 16 > Runtime.getRuntime().maxMemory())
            return@imageWork Outcome.Failure(ProcessingError.NORMALIZE)
        val exif = stream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        val orientation = ImageOrientation.entries.find { it.exif == exif } ?: ImageOrientation.NORMAL
        val document = ImageDocument(UUID.randomUUID().toString(), source.toString(), raw, orientation, format)
        val bitmap = stream().use { BitmapFactory.decodeStream(it) } ?: throw IOException()
        val matrix = Matrix().apply {
            when (orientation) {
                ImageOrientation.NORMAL -> Unit
                ImageOrientation.FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ImageOrientation.ROTATE_180 -> setRotate(180f)
                ImageOrientation.FLIP_VERTICAL -> setScale(1f, -1f)
                ImageOrientation.TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ImageOrientation.ROTATE_90 -> setRotate(90f)
                ImageOrientation.TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                ImageOrientation.ROTATE_270 -> setRotate(-90f)
            }
        }
        val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, false)
        if (upright !== bitmap) bitmap.recycle()
        Outcome.Success(UprightImage(document, upright))
    }
}
