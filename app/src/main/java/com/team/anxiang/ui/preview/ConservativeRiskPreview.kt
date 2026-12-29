package com.team.anxiang.ui.preview

import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.ResolvedRelations
import com.team.anxiang.data.model.*
import com.team.anxiang.relation.RuleRelationResolver

/** Conservative S5 preview: hide every alternative. This is not the S6 minimum-loss solver. */
internal fun conservativeRiskMasks(fields: List<FieldEntity>, relations: ResolvedRelations,
    assessment: RiskAssessment): List<RedactionItem> {
    val byId = fields.associateBy { it.id }
    val evidence = assessment.evidence.associateBy { it.id }
    for (constraint in assessment.constraints) {
        val source = requireNotNull(evidence[constraint.evidenceId]) { "Constraint evidence missing" }
        require(source.status == EvidenceStatus.SUPPORTED && constraint.alternatives.all { it in byId && it in source.entityIds })
    }
    val selected = assessment.constraints.flatMap { it.alternatives }.toSortedSet()
    return selected.flatMap { id ->
        val field = byId.getValue(id)
        val continuationIds = if (field.type == FieldType.ADDRESS) relations.relations.filter {
            it.type == RuleRelationResolver.CONTINUES_ADDRESS && it.toId == id && it.status == EvidenceStatus.SUPPORTED
        }.map { it.fromId }.toSet() else emptySet()
        val ids = setOf(id) + continuationIds
        val regions = ids.flatMap { byId.getValue(it).regions }.distinct()
        regions.mapIndexed { index, region -> RedactionItem("risk:$id:$index", listOf(region), ids,
            source = RedactionSource.AUTOMATIC, reason = "风险约束的保守预览；组合候选全部隐藏") }
    }
}
