package com.team.anxiang.data.model

data class PixelSize(val width: Int, val height: Int) {
    init { require(width > 0 && height > 0) }
}

/** EXIF transform from encoded edges to upright image edges, including reflections. */
enum class ImageOrientation(val exif: Int) {
    NORMAL(1), FLIP_HORIZONTAL(2), ROTATE_180(3), FLIP_VERTICAL(4),
    TRANSPOSE(5), ROTATE_90(6), TRANSVERSE(7), ROTATE_270(8);

    fun uprightSize(raw: PixelSize) =
        if (exif >= 5) PixelSize(raw.height, raw.width) else raw
}

enum class ImageFormat { JPEG, PNG }

data class ImageDocument(
    val sessionId: String,
    val sourceUri: String,
    val rawSize: PixelSize,
    val orientation: ImageOrientation,
    val format: ImageFormat,
) {
    val uprightSize get() = orientation.uprightSize(rawSize)
}

/** Upright pixel edges. Left/top inclusive, right/bottom exclusive. */
data class ImageRegion(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    init { require(left >= 0 && top >= 0 && right > left && bottom > top) }

    fun clippedTo(size: PixelSize): ImageRegion? {
        if (left >= size.width || top >= size.height) return null
        return copy(right = minOf(right, size.width), bottom = minOf(bottom, size.height))
    }
}
