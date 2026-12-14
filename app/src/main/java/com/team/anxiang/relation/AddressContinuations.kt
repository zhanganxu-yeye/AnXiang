package com.team.anxiang.relation

import com.team.anxiang.data.model.*

/** Links conservative, consecutive address fragments without rewriting OCR entities or coordinates. */
internal fun addressContinuations(fields: List<FieldEntity>): List<Relation> {
    data class Segment(val field: FieldEntity, val rootId: String)
    val segments = fields.filter { it.type == FieldType.ADDRESS && it.status == EvidenceStatus.SUPPORTED }
        .map { Segment(it, it.id) }.toMutableList()
    val links = mutableListOf<Relation>()
    fun aligned(a: ImageRegion, b: ImageRegion): Boolean {
        val h = maxOf(a.bottom - a.top, b.bottom - b.top).coerceAtLeast(1)
        val overlap = (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0)
        val width = minOf(a.right - a.left, b.right - b.left).coerceAtLeast(1)
        return kotlin.math.abs(a.left.toDouble() - b.left) <= h * 1.5 || overlap.toDouble() / width >= 0.65
    }
    val candidates = fields.filter { field ->
        val text = field.rawText.trim()
        field.type == FieldType.UNKNOWN && text.length in 2..80 &&
            text.none { it in ":：=!?！？" } && Regex("路|街|巷|号|楼|栋|室|座|苑|村|小区|单元").containsMatchIn(text) &&
            !text.startsWith("备注")
    }.sortedWith(compareBy<FieldEntity> { it.regions.minOf { r -> r.top } }
        .thenBy { it.regions.minOf { r -> r.left } }.thenBy { it.id })
    for (field in candidates) {
        val perOccurrence = field.regions.map { target ->
            val matches = segments.mapNotNull { segment ->
                val score = segment.field.regions.mapNotNull { previous ->
                    val h = maxOf(previous.bottom - previous.top, target.bottom - target.top).coerceAtLeast(1).toDouble()
                    val gap = target.top.toDouble() - previous.bottom
                    if (target.top <= previous.top || gap < -h * 0.15 || gap > h * 2 || !aligned(previous, target)) null
                    else if (fields.any { barrier -> barrier.id != field.id && barrier.id != segment.field.id &&
                        barrier.regions.any { box -> box.top > previous.top && box.top < target.top &&
                            aligned(previous, box) && aligned(box, target) } }) null
                    else gap.coerceAtLeast(0.0) / h + kotlin.math.abs(target.left.toDouble() - previous.left) / h * 0.25
                }.minOrNull()
                score?.let { segment.rootId to it }
            }
            val best = matches.minOfOrNull { it.second }
            matches.filter { best != null && it.second <= best + 0.35 }.map { it.first }.toSet()
        }
        val roots = perOccurrence.flatten().toSortedSet()
        val confirmed = roots.size == 1 && perOccurrence.all { it.size == 1 }
        for (root in roots) links += Relation(field.id, root, RuleRelationResolver.CONTINUES_ADDRESS,
            if (confirmed) "含地址片段特征；同列连续近邻；无中间字段；保留各行独立坐标"
            else "地址续行有多个候选或未匹配位置，需确认",
            if (confirmed) EvidenceStatus.SUPPORTED else EvidenceStatus.NEEDS_REVIEW)
        if (confirmed) segments += Segment(field, roots.single())
    }
    return links
}
