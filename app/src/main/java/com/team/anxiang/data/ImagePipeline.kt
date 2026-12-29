package com.team.anxiang.data

import android.graphics.Bitmap
import android.net.Uri
import com.team.anxiang.data.model.*

enum class ProcessingError { UNSUPPORTED_FORMAT, READ, NORMALIZE, OCR, EXTRACT, RENDER, SAVE }

sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>
    data class Failure(val error: ProcessingError) : Outcome<Nothing>
}

sealed interface WorkState<out T> {
    data object Idle : WorkState<Nothing>
    data object Loading : WorkState<Nothing>
    data class Finished<T>(val outcome: Outcome<T>) : WorkState<T>
}

/** Null success means the user cancelled the picker. */
fun interface ImageSource { suspend fun select(): Outcome<Uri?> }

data class UprightImage(val document: ImageDocument, val bitmap: Bitmap) {
    init {
        require(document.uprightSize == PixelSize(bitmap.width, bitmap.height))
    }
}

fun interface ImageNormalizer { suspend fun normalize(source: Uri): Outcome<UprightImage> }
fun interface TextRecognizer { suspend fun recognize(image: UprightImage): Outcome<List<OcrSpan>> }
fun interface EntityExtractor { suspend fun extract(spans: List<OcrSpan>): Outcome<List<FieldEntity>> }

/** Return a separate bitmap with enabled regions covered at full opacity. */
fun interface MosaicRenderer {
    suspend fun render(image: UprightImage, items: List<RedactionItem>): Outcome<Bitmap>
}

/** Re-encode into a new file. Return its URI only after the write succeeds. */
fun interface ImageDestination {
    suspend fun save(rendered: Bitmap, format: ImageFormat): Outcome<Uri>
}
