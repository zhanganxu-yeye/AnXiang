package com.team.anxiang.decision

import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.model.RedactionItem
import com.team.anxiang.data.model.RedactionSource
import kotlin.random.Random

object RedactionPlanAssembler {
    fun assemble(
        context: DecisionContext,
        selected: Set<String>,
        assessment: RiskAssessment,
        nextSeed: () -> Long = { Random.Default.nextLong() },
    ): List<RedactionItem> = selected.sorted().flatMap { id ->
        val target = context.targetsByFieldId.getValue(id)
        val constraints = assessment.constraints.filter { id in it.alternatives }
        val independent = constraints.any { it.alternatives.size == 1 }
        val sourceIds = constraints.map { it.evidenceId }.distinct().sorted()
        val sourceById = assessment.evidence.associateBy { it.id }
        val bases = sourceIds.mapNotNull { sourceById[it]?.basis }.distinct()
        val reason = (if (independent) "当前策略要求完整保护该字段" else "按信息损失代价选择，以满足组合保护要求") +
            "；" + bases.joinToString("；")
        target.regions.mapIndexed { index, region ->
            RedactionItem("decision:${context.analysisKey}:$id:$index", listOf(region), target.entityIds,
                RedactionSource.AUTOMATIC, reason = reason, renderSeed = nextSeed())
        }
    }
}
