package com.team.anxiang

import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.decision.*
import com.team.anxiang.review.RiskReviewEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class BoundedDecisionEngineTest {
    private val exact = DecisionConfig(paddingFraction = 0.0, minPadding = 0, maxPadding = 0,
        searchTimeMillis = 60_000, maxSearchNodes = 1_000_000)
    private data class Fixture(val fields: List<FieldEntity>, val assessment: RiskAssessment,
        val context: DecisionContext, val costs: Map<String, Double>)
    private fun fixture(n: Int, clauses: List<Set<Int>>, weights: List<Int> = List(n) { 100 },
        config: DecisionConfig = exact): Fixture {
        val fields = (0 until n).map { i -> FieldEntity("f$i", "合成字段", null, FieldType.NAME, null,
            setOf("ocr:$i"), listOf(ImageRegion(10, i * 20, 20, i * 20 + 10)), "合成依据", EvidenceStatus.SUPPORTED) }
        val evidence = clauses.mapIndexed { i, ids -> RiskEvidence("e$i", "COMBINATION", ids.map { "f$it" }.toSet(),
            emptyList(), "合成规则", "v1", EvidenceStatus.SUPPORTED) }
        val assessment = RiskAssessment(evidence, clauses.mapIndexed { i, ids -> RiskConstraint("e$i", ids.map { "f$it" }.toSet()) })
        val context = DecisionContext.create(PixelSize(100, maxOf(100, n * 20)), "test:1", "v1", fields,
            ResolvedRelations(emptyList(), emptyList()), config)
        return Fixture(fields, assessment, context, weights.mapIndexed { i, weight -> "f$i" to weight.toDouble() }.toMap())
    }
    private suspend fun solve(f: Fixture, clock: () -> Long = { 0L }) =
        BoundedDecisionEngine(f.context, Dispatchers.Unconfined, clock).execute(f.fields, f.assessment, f.costs)
    private fun assertFeasible(f: Fixture, result: DecisionResult) {
        assertTrue(f.assessment.constraints.all { c -> c.alternatives.any { it in result.explanation.selectedFieldIds } })
        assertTrue(RiskReviewEngine().review(f.context, f.assessment, result.plan.items, 0).allConstraintsSatisfied)
        assertTrue(result.plan.items.all { it.regions.size == 1 && it.renderSeed != null })
    }

    @Test fun choosesOneSharedFieldRatherThanBothAlternativeRegions() = runBlocking {
        val f = fixture(4, listOf(setOf(3), setOf(0, 1), setOf(0, 2)), listOf(100, 140, 140, 100))
        val result = solve(f)
        assertEquals(setOf("f0", "f3"), result.explanation.selectedFieldIds)
        assertEquals(200L, result.explanation.totalLoss)
        assertEquals(SolveStatus.OPTIMAL, result.plan.status)
        assertFalse(result.plan.approximate)
        assertFeasible(f, result)
    }

    @Test fun emptyModelAndOnlyMandatoryFieldsAreProvenOptimal() = runBlocking {
        val empty = fixture(0, emptyList())
        val result = solve(empty)
        assertEquals(SolveStatus.OPTIMAL, result.plan.status)
        assertEquals(0L, result.explanation.totalLoss)
        assertTrue(result.plan.items.isEmpty())
        val mandatory = fixture(2, listOf(setOf(0), setOf(1)), config = exact.copy(searchTimeMillis = 0))
        val forced = solve(mandatory)
        assertEquals(SolveStatus.OPTIMAL, forced.plan.status)
        assertFalse(forced.plan.timedOut)
        assertFeasible(mandatory, forced)
    }

    @Test fun exactSearchImprovesOnAGreedyTrap() = runBlocking {
        val clauses = listOf(setOf(0, 1), setOf(0, 2), setOf(1, 3), setOf(2, 3))
        val weights = listOf(2, 2, 2, 3)
        val greedyFixture = fixture(4, clauses, weights, exact.copy(maxExactVariables = 0))
        val greedy = solve(greedyFixture)
        val optimal = solve(fixture(4, clauses, weights))
        assertEquals(5L, greedy.explanation.totalLoss)
        assertEquals(4L, optimal.explanation.totalLoss)
        assertEquals(setOf("f1", "f2"), optimal.explanation.selectedFieldIds)
        assertEquals(SolveStatus.OPTIMAL, optimal.plan.status)
    }

    @Test fun timeNodeAndSizeLimitsKeepVerifiedIncumbentsWithoutOptimalClaim() = runBlocking {
        val clauses = listOf(setOf(0, 1), setOf(1, 2), setOf(0, 2))
        val cases = listOf(
            exact.copy(searchTimeMillis = 0) to "time-limit",
            exact.copy(maxSearchNodes = 0) to "node-limit",
            exact.copy(maxExactVariables = 2) to "component-size-limit",
        )
        for ((config, reason) in cases) {
            val f = fixture(3, clauses, config = config)
            val result = solve(f)
            assertEquals(SolveStatus.FEASIBLE, result.plan.status)
            assertTrue(result.plan.approximate)
            assertEquals(reason == "time-limit", result.plan.timedOut)
            assertTrue(reason in result.explanation.fallbackReasons)
            assertFeasible(f, result)
        }
    }

    @Test fun independentComponentsShareOneGlobalNodeBudget() = runBlocking {
        val f = fixture(6, listOf(setOf(0, 1, 2), setOf(3, 4, 5)), config = exact.copy(maxSearchNodes = 1))
        val result = solve(f)
        assertEquals(1L, result.explanation.visitedNodes)
        assertTrue("node-limit" in result.explanation.fallbackReasons)
        assertFeasible(f, result)
    }

    @Test fun optionalSubsetReductionCanBeDisabledWithoutChangingMinimumCost() = runBlocking {
        val clauses = listOf(setOf(0, 1), setOf(0, 1, 2), setOf(0, 1), setOf(1, 2))
        val reduced = solve(fixture(3, clauses, listOf(10, 15, 10)))
        val unreduced = solve(fixture(3, clauses, listOf(10, 15, 10), exact.copy(maxSubsetComparisons = 0)))
        assertEquals(15L, reduced.explanation.totalLoss)
        assertEquals(reduced.explanation.totalLoss, unreduced.explanation.totalLoss)
    }

    @Test fun inputOrderingDoesNotChangeLogicalSelectionOrCost() = runBlocking {
        val f = fixture(5, listOf(setOf(0, 1), setOf(1, 2), setOf(3, 4)), listOf(8, 3, 6, 7, 9))
        val first = solve(f)
        val reversed = BoundedDecisionEngine(f.context, Dispatchers.Unconfined) { 0L }.execute(f.fields.reversed(),
            f.assessment.copy(evidence = f.assessment.evidence.reversed(), constraints = f.assessment.constraints.reversed()), f.costs)
        assertEquals(first.explanation.selectedFieldIds, reversed.explanation.selectedFieldIds)
        assertEquals(first.explanation.totalLoss, reversed.explanation.totalLoss)
    }

    @Test fun longObjectiveDoesNotOverflowIntegerRange() = runBlocking {
        val f = fixture(4, listOf(setOf(0), setOf(1), setOf(2), setOf(3)), List(4) { 1_000_000_000 })
        assertEquals(4_000_000_000L, solve(f).explanation.totalLoss)
    }

    @Test fun randomSmallModelsMatchIndependentExhaustiveEnumeration() = runBlocking {
        val rng = Random(20261230)
        repeat(240) { iteration ->
            val n = if (iteration == 0) 16 else rng.nextInt(1, 12)
            val weights = List(n) { rng.nextInt(1, 50) }
            val clauses = List(rng.nextInt(1, 18)) {
                (0 until n).shuffled(rng).take(rng.nextInt(1, minOf(n, 4) + 1)).toSet()
            }
            var oracle = Long.MAX_VALUE
            for (bits in 0 until (1 shl n)) {
                var valid = true
                for (clause in clauses) if (clause.none { bits and (1 shl it) != 0 }) { valid = false; break }
                if (valid) {
                    var cost = 0L
                    for (i in 0 until n) if (bits and (1 shl i) != 0) cost += weights[i]
                    oracle = minOf(oracle, cost)
                }
            }
            val f = fixture(n, clauses, weights)
            val result = solve(f)
            assertEquals("Case $iteration", oracle, result.explanation.totalLoss)
            assertEquals(SolveStatus.OPTIMAL, result.plan.status)
            assertFeasible(f, result)
        }
    }

    @Test fun invalidInputDoesNotTurnIntoConservativeSuccess() = runBlocking {
        val f = fixture(2, listOf(setOf(0, 1)))
        var called = false
        try {
            DecisionCoordinator.execute(f.context, f.fields, f.assessment, emptyMap()) {
                called = true; error("Must not run")
            }
            fail("Invalid input must fail")
        } catch (_: IllegalArgumentException) {
            assertFalse(called)
        }
    }

    @Test fun executionFailureFallsBackButCancellationPropagates() = runBlocking {
        val f = fixture(2, listOf(setOf(0, 1)))
        val fallback = DecisionCoordinator.execute(f.context, f.fields, f.assessment, f.costs) { error("Synthetic failure") }
        assertEquals(setOf("f0", "f1"), fallback.explanation.selectedFieldIds)
        assertTrue("execution-fallback" in fallback.explanation.fallbackReasons)
        assertFeasible(f, fallback)
        try {
            DecisionCoordinator.execute(f.context, f.fields, f.assessment, f.costs) { throw CancellationException("Test") }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { /* expected */ }
    }

    @Test fun confirmedAddressContinuationAndRepeatedRegionsSurviveAssembly() = runBlocking {
        val fields = listOf(
            FieldEntity("a", "合成地址", null, FieldType.ADDRESS, null, setOf("o1"),
                listOf(ImageRegion(0, 0, 10, 10), ImageRegion(50, 0, 60, 10)), "合成", EvidenceStatus.SUPPORTED),
            FieldEntity("b", "合成续行", null, FieldType.UNKNOWN, null, setOf("o2"),
                listOf(ImageRegion(0, 20, 10, 30)), "合成", EvidenceStatus.NEEDS_REVIEW))
        val link = Relation("b", "a", "CONTINUES_ADDRESS", "合成", EvidenceStatus.SUPPORTED)
        val ctx = DecisionContext.create(PixelSize(100, 100), "address", "v1", fields,
            ResolvedRelations(emptyList(), listOf(link)), exact)
        val evidence = RiskEvidence("e", "MUST_HIDE", setOf("a", "b"), listOf(link), "合成", "v1", EvidenceStatus.SUPPORTED)
        val assessment = RiskAssessment(listOf(evidence), listOf(RiskConstraint("e", setOf("a"))))
        val result = BoundedDecisionEngine(ctx, Dispatchers.Unconfined) { 0L }.execute(fields, assessment, mapOf("a" to 100.0))
        assertEquals(fields.flatMap { it.regions }.toSet(), result.plan.items.flatMap { it.regions }.toSet())
        assertTrue(result.plan.items.all { it.entityIds == setOf("a", "b") && it.regions.size == 1 })
    }

    @Test fun lossEstimatorUsesUnionAreaAndRetentionPreference() {
        val f = fixture(1, listOf(setOf(0)))
        assertEquals(110.0, InformationLossEstimator.estimate(f.context, emptySet()).getValue("f0"), 0.0)
        assertEquals(310.0, InformationLossEstimator.estimate(f.context, setOf(FieldType.NAME)).getValue("f0"), 0.0)
    }
}
