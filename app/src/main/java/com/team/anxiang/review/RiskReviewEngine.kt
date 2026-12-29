package com.team.anxiang.review

import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.RedactionItem
import com.team.anxiang.decision.DecisionContext
import com.team.anxiang.decision.DecisionInputValidator

data class RiskReviewResult(
    val analysisKey: String,
    val editRevision: Long,
    val hiddenFieldIds: Set<String>,
    val satisfiedEvidenceIds: Set<String>,
    val unsatisfiedEvidenceIds: Set<String>,
    val uncoveredRegionsByFieldId: Map<String, List<ImageRegion>>,
) {
    /** Only describes the provided constraints, never overall real-world safety. */
    val allConstraintsSatisfied: Boolean get() = unsatisfiedEvidenceIds.isEmpty()
}

class RiskReviewEngine(private val checkCancelled: () -> Unit = {}) {
    fun review(
        context: DecisionContext,
        assessment: RiskAssessment,
        items: List<RedactionItem>,
        editRevision: Long,
    ): RiskReviewResult {
        require(editRevision >= 0)
        DecisionInputValidator.validate(context, context.fields, assessment)
        require(items.sumOf { it.regions.size.toLong() } <= context.config.maxRegions) { "Too many masks" }
        val covers = items.filter { it.enabled && it.colorArgb ushr 24 == 255 }
            .flatMap { it.regions }.mapNotNull { it.clippedTo(context.imageSize) }.distinct()
        val hidden = sortedSetOf<String>()
        val uncovered = sortedMapOf<String, List<ImageRegion>>()
        for ((id, target) in context.targetsByFieldId) {
            checkCancelled()
            val missing = target.regions.filterNot { RectangleCoverage.fullyCovered(it, covers, checkCancelled) }
            if (missing.isEmpty()) hidden.add(id) else uncovered[id] = missing
        }
        val satisfied = sortedSetOf<String>()
        val unsatisfied = sortedSetOf<String>()
        for ((id, constraints) in assessment.constraints.groupBy { it.evidenceId }) {
            if (constraints.all { constraint -> constraint.alternatives.any { it in hidden } }) satisfied.add(id)
            else unsatisfied.add(id)
        }
        return RiskReviewResult(context.analysisKey, editRevision, hidden.toSet(), satisfied.toSet(),
            unsatisfied.toSet(), uncovered.toMap())
    }
}
