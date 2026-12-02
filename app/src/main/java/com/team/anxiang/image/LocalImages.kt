package com.team.anxiang.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.provider.DocumentsContract
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

private suspend fun <T> imageWork(error: ProcessingError, block: () -> Outcome<T>): Outcome<T> =
    withContext(Dispatchers.IO) {
        try { block() }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { Outcome.Failure(error) }
        catch (_: OutOfMemoryError) { Outcome.Failure(error) }
    }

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

/** Create a fresh child document even when the selected folder contains the input. */
class FolderDestination(private val resolver: ContentResolver, private val tree: Uri) : ImageDestination {
    override suspend fun save(rendered: Bitmap, format: ImageFormat) = imageWork(ProcessingError.SAVE) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val png = format == ImageFormat.PNG
        val name = "安享-${UUID.randomUUID()}.${if (png) "png" else "jpg"}"
        val uri = DocumentsContract.createDocument(resolver, parent, if (png) "image/png" else "image/jpeg", name)
            ?: throw IOException()
        try {
            val codec = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            resolver.openOutputStream(uri)?.use { if (!rendered.compress(codec, 96, it)) throw IOException() }
                ?: throw IOException()
            Outcome.Success(uri)
        } catch (error: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw error
        }
    }
}
