package com.team.anxiang.data.model

data class OcrSpan(
    val id: String,
    val rawText: String,
    val region: ImageRegion,
    val readingOrder: Int,
    val source: String,
    val confidence: Float? = null,
)

enum class FieldType { NAME, PHONE, EMAIL, ADDRESS, REGION, ORDER_ID, TRACKING_ID, AMOUNT, UNKNOWN }
enum class EvidenceStatus { SUPPORTED, NEEDS_REVIEW }

data class FieldEntity(
    val id: String,
    val rawText: String,
    val normalizedValue: String?,
    val type: FieldType,
    val role: String?,
    val sourceSpanIds: Set<String>,
    val regions: List<ImageRegion>,
    val evidence: String,
    val status: EvidenceStatus,
) {
    init { require(sourceSpanIds.isNotEmpty() && regions.isNotEmpty()) }
}

enum class RedactionSource { MANUAL, AUTOMATIC }

data class RedactionItem(
    val id: String,
    val regions: List<ImageRegion>,
    val entityIds: Set<String> = emptySet(),
    val source: RedactionSource = RedactionSource.MANUAL,
    val enabled: Boolean = true,
    val userModified: Boolean = false,
    val reason: String? = null,
    val colorArgb: Int = 0xFF202623.toInt(),
    val renderSeed: Long? = null,
) {
    init { require(regions.isNotEmpty() && colorArgb ushr 24 == 255) }
}
