package com.team.anxiang.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import java.io.IOException

class DocumentDestination(private val resolver: ContentResolver, private val uri: Uri) : ImageDestination {
    override suspend fun save(rendered: Bitmap, format: ImageFormat) = imageWork(ProcessingError.SAVE) {
        val png = format == ImageFormat.PNG
        // Refuse an existing nonempty file, including the original image.
        val length = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        if (length != 0L) return@imageWork Outcome.Failure(ProcessingError.SAVE)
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
