package com.team.anxiang.decision

import com.team.anxiang.data.DecisionEngine
import com.team.anxiang.data.RedactionPlan
import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.SolveStatus
import com.team.anxiang.data.model.FieldEntity
import com.team.anxiang.review.RiskReviewEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Exact on bounded small components; always verifies a complete feasible incumbent. */
class BoundedDecisionEngine(
    private val context: DecisionContext,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nanoTime: () -> Long = System::nanoTime,
) : DecisionEngine {
    override suspend fun decide(fields: List<FieldEntity>, assessment: RiskAssessment,
        lossByFieldId: Map<String, Double>): RedactionPlan = execute(fields, assessment, lossByFieldId).plan

    suspend fun execute(fields: List<FieldEntity>, assessment: RiskAssessment,
        lossByFieldId: Map<String, Double>): DecisionResult = withContext(dispatcher) {
        ensureActive()
        DecisionInputValidator.validate(context, fields, assessment, lossByFieldId)
        val started = nanoTime()
        val ids = assessment.constraints.flatMap { it.alternatives }.toSortedSet()
        val costs = ids.associateWith { lossByFieldId.getValue(it).toLong() }
        val clauses = assessment.constraints.map { it.alternatives.toSortedSet().toSet() }
            .distinct().sortedWith(compareBy<Set<String>> { it.size }.thenBy { it.sorted().joinToString("\u0000") })
        val selected = clauses.filter { it.size == 1 }.flatMap { it }.toMutableSet()
        val reasons = sortedSetOf<String>()
        var timedOut = false
        var nodes = 0L
        fun stopped(): Boolean {
            ensureActive()
            if (nanoTime() - started >= context.config.searchTimeMillis * 1_000_000) {
                timedOut = true
                reasons.add("time-limit")
                return true
            }
            if (nodes >= context.config.maxSearchNodes) {
                reasons.add("node-limit")
                return true
            }
            return false
        }
        // Removing a stronger clause would change feasibility, so only remove supersets.
        var comparisons = 0
        val reduced = mutableListOf<Set<String>>()
        for (clause in clauses.filter { c -> c.none { it in selected } }) {
            ensureActive()
            var redundant = false
            for (kept in reduced) {
                if (comparisons >= context.config.maxSubsetComparisons) break
                comparisons++
                if (clause.containsAll(kept)) { redundant = true; break }
            }
            if (!redundant) reduced.add(clause)
        }
        val byVariable = mutableMapOf<String, MutableList<Int>>()
        reduced.forEachIndexed { index, clause -> clause.forEach {
            byVariable.getOrPut(it) { mutableListOf() }.add(index)
        } }
        val visited = BooleanArray(reduced.size)
        for (start in reduced.indices) {
            ensureActive()
            if (visited[start]) continue
            val queue = ArrayDeque<Int>()
            val component = mutableListOf<Set<String>>()
            val variables = sortedSetOf<String>()
            queue.addLast(start)
            visited[start] = true
            while (queue.isNotEmpty()) {
                ensureActive()
                val clause = reduced[queue.removeFirst()]
                component.add(clause)
                for (id in clause) if (variables.add(id)) {
                    for (index in byVariable.getValue(id)) if (!visited[index]) {
                        visited[index] = true
                        queue.addLast(index)
                    }
                }
            }
            val greedy = mutableSetOf<String>()
            while (component.any { clause -> clause.none { it in greedy } }) {
                ensureActive()
                val uncovered = component.filter { clause -> clause.none { it in greedy } }
                val gains = mutableMapOf<String, Long>()
                for (clause in uncovered) {
                    ensureActive()
                    for (id in clause) gains[id] = gains.getOrDefault(id, 0L) + 1
                }
                var choice: String? = null
                var bestGain = 0L
                for (id in variables.filterNot { it in greedy }) {
                    val gain = gains.getOrDefault(id, 0L)
                    val previous = choice
                    if (gain > 0 && (previous == null || gain * costs.getValue(previous) > bestGain * costs.getValue(id))) {
                        choice = id
                        bestGain = gain
                    }
                }
                greedy.add(checkNotNull(choice) { "No feasible greedy candidate" })
            }
            for (id in greedy.sortedWith(compareByDescending<String> { costs.getValue(it) }.thenBy { it })) {
                ensureActive()
                greedy.remove(id)
                if (component.any { clause -> clause.none { it in greedy } }) greedy.add(id)
            }
            var best = greedy.toSet()
            var bestCost = best.sumOf { costs.getValue(it) }
            if (variables.size > context.config.maxExactVariables) {
                reasons.add("component-size-limit")
            } else {
                val chosen = mutableSetOf<String>()
                var aborted = false
                fun search(cost: Long) {
                    ensureActive()
                    if (aborted || cost >= bestCost) return
                    val open = component.filter { clause -> clause.none { it in chosen } }
                    if (open.isEmpty()) {
                        best = chosen.toSet()
                        bestCost = cost
                        return
                    }
                    if (stopped()) { aborted = true; return }
                    nodes++
                    val branch = open.minBy { it.size }
                    for (id in branch.sortedWith(compareBy<String> { costs.getValue(it) }.thenBy { it })) {
                        chosen.add(id)
                        search(cost + costs.getValue(id))
                        chosen.remove(id)
                        if (aborted) break
                    }
                }
                search(0)
            }
            selected.addAll(best)
        }
        ensureActive()
        // Independent checks use original evidence paths, never only the reduced clauses.
        if (assessment.constraints.any { c -> c.alternatives.none { it in selected } }) {
            selected.clear()
            selected.addAll(ids)
            reasons.add("verification-fallback")
        }
        val items = RedactionPlanAssembler.assemble(context, selected, assessment)
        val review = RiskReviewEngine { ensureActive() }.review(context, assessment, items, 0)
        check(review.allConstraintsSatisfied) { "Automatic plan failed full coverage review" }
        val approximate = reasons.isNotEmpty()
        val plan = RedactionPlan(items, if (approximate) SolveStatus.FEASIBLE else SolveStatus.OPTIMAL,
            timedOut = timedOut, approximate = approximate)
        val satisfiedBy = assessment.constraints.groupBy { it.evidenceId }.mapValues { (_, constraints) ->
            constraints.flatMap { c -> c.alternatives.filter { it in selected } }.toSortedSet().toSet()
        }
        DecisionResult(plan, DecisionExplanation(context.analysisKey, "bounded-hitting-set-v1", selected.toSortedSet().toSet(),
            costs, selected.sumOf { costs.getValue(it) }, satisfiedBy, reasons.toSet(), nodes,
            (nanoTime() - started).coerceAtLeast(0)))
    }
}
