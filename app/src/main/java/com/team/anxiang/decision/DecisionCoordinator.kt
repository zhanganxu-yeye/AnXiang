package com.team.anxiang.decision

import com.team.anxiang.data.RedactionPlan
import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.SolveStatus
import com.team.anxiang.data.model.FieldEntity
import com.team.anxiang.review.RiskReviewEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object DecisionCoordinator {
    suspend fun execute(context: DecisionContext, fields: List<FieldEntity>, assessment: RiskAssessment,
        costs: Map<String, Double>,
        solve: suspend () -> DecisionResult = { BoundedDecisionEngine(context).execute(fields, assessment, costs) },
    ): DecisionResult = withContext(Dispatchers.Default) {
        DecisionInputValidator.validate(context, fields, assessment, costs)
        try {
            solve()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ensureActive()
            val selected = assessment.constraints.flatMap { it.alternatives }.toSortedSet()
            val items = RedactionPlanAssembler.assemble(context, selected, assessment)
            check(RiskReviewEngine { ensureActive() }.review(context, assessment, items, 0).allConstraintsSatisfied)
            val losses = selected.associateWith { costs.getValue(it).toLong() }
            val sources = assessment.constraints.groupBy { it.evidenceId }.mapValues { (_, group) ->
                group.flatMap { it.alternatives }.toSortedSet().toSet()
            }
            DecisionResult(RedactionPlan(items, SolveStatus.FEASIBLE, timedOut = false, approximate = true),
                DecisionExplanation(context.analysisKey, "conservative-fallback-v1", selected.toSet(), losses,
                    losses.values.sum(), sources, setOf("execution-fallback"), 0, 0))
        }
    }
}
