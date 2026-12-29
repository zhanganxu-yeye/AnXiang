package com.team.anxiang

import com.team.anxiang.data.ResolvedRelations
import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.model.*
import com.team.anxiang.decision.*
import com.team.anxiang.review.RiskReviewEngine
import org.junit.Assert.*
import org.junit.Test

class DecisionFoundationTest {
    private val size = PixelSize(100, 100)
    private val noPadding = DecisionConfig(paddingFraction = 0.0, minPadding = 0, maxPadding = 0)
    private fun field(id: String, type: FieldType = FieldType.PHONE,
        regions: List<ImageRegion> = listOf(ImageRegion(10, 10, 20, 20))) =
        FieldEntity(id, "合成字段", null, type, null, setOf("ocr:$id"), regions, "合成依据", EvidenceStatus.SUPPORTED)
    private fun link(from: String, to: String, status: EvidenceStatus = EvidenceStatus.SUPPORTED) =
        Relation(from, to, "CONTINUES_ADDRESS", "合成续行", status)
    private fun context(fields: List<FieldEntity>, links: List<Relation> = emptyList(), config: DecisionConfig = noPadding) =
        DecisionContext.create(size, "session:1", "test-v1", fields, ResolvedRelations(emptyList(), links), config)
    private fun assessment(vararg alternatives: Set<String>): RiskAssessment {
        val evidence = alternatives.mapIndexed { index, ids ->
            RiskEvidence("risk:$index", "MUST_HIDE", ids, emptyList(), "合成证据", "test-v1", EvidenceStatus.SUPPORTED)
        }
        return RiskAssessment(evidence, alternatives.mapIndexed { index, ids -> RiskConstraint("risk:$index", ids) })
    }
    private fun mask(id: String, region: ImageRegion, enabled: Boolean = true) =
        RedactionItem(id, listOf(region), enabled = enabled)
    private fun rejected(block: () -> Unit) { assertTrue(runCatching(block).isFailure) }

    @Test fun addressTargetExpandsAllConfirmedDescendantsButNotPendingOnes() {
        val fields = listOf(field("a", FieldType.ADDRESS),
            field("b", FieldType.UNKNOWN, listOf(ImageRegion(10, 30, 20, 40))),
            field("c", FieldType.UNKNOWN, listOf(ImageRegion(10, 50, 20, 60))),
            field("pending", FieldType.UNKNOWN))
        val ctx = context(fields, listOf(link("b", "a"), link("c", "b"),
            link("pending", "a", EvidenceStatus.NEEDS_REVIEW)))
        val target = ctx.targetsByFieldId.getValue("a")
        assertEquals(setOf("a", "b", "c"), target.entityIds)
        assertEquals(fields.take(3).flatMap { it.regions }, target.regions)
        assertEquals(ctx.targetsByFieldId, context(fields.reversed(), listOf(link("c", "b"), link("b", "a"))).targetsByFieldId)
    }

    @Test fun duplicateIdsDanglingLinksCyclesAndConflictingParentsFail() {
        val a = field("a", FieldType.ADDRESS)
        val b = field("b", FieldType.ADDRESS)
        val c = field("c", FieldType.ADDRESS)
        rejected { context(listOf(a, a)) }
        rejected { context(listOf(a), listOf(link("missing", "a"))) }
        rejected { context(listOf(a, b), listOf(link("a", "b"), link("b", "a"))) }
        rejected { context(listOf(a, b, c), listOf(link("c", "a"), link("c", "b"))) }
        rejected { context(listOf(field("a"), field("b")), listOf(link("b", "a"))) }
    }

    @Test fun expandsAndClipsEachRegionWithoutBridgingLines() {
        val ctx = context(listOf(field("p", regions = listOf(
            ImageRegion(0, 0, 20, 10), ImageRegion(90, 90, 110, 110)))), config = DecisionConfig())
        assertEquals(listOf(ImageRegion(0, 0, 22, 12), ImageRegion(88, 88, 100, 100)),
            ctx.targetsByFieldId.getValue("p").regions)
        rejected { context(listOf(field("outside", regions = listOf(ImageRegion(100, 0, 110, 10))))) }
        rejected { context(listOf(field("a"), field("b")), config = noPadding.copy(maxFields = 1)) }
    }

    @Test fun contextCopiesMutableSourceCollections() {
        val regions = mutableListOf(ImageRegion(10, 10, 20, 20))
        val fields = mutableListOf(field("p", regions = regions))
        val ctx = context(fields)
        regions.clear()
        fields.clear()
        assertEquals(listOf(ImageRegion(10, 10, 20, 20)), ctx.targetsByFieldId.getValue("p").regions)
    }

    @Test fun rejectsMalformedEvidenceVersionsAndInformationLoss() {
        val fields = listOf(field("p"))
        val ctx = context(fields)
        val assessment = assessment(setOf("p"))
        DecisionInputValidator.validate(ctx, fields, assessment, mapOf("p" to 100.0))
        for (loss in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0, 1.5))
            rejected { DecisionInputValidator.validate(ctx, fields, assessment, mapOf("p" to loss)) }
        rejected { DecisionInputValidator.validate(ctx, fields, assessment, emptyMap()) }
        rejected { DecisionInputValidator.validate(ctx, fields, assessment.copy(evidence = emptyList())) }
        rejected { DecisionInputValidator.validate(ctx, fields, assessment.copy(evidence =
            assessment.evidence.map { it.copy(policyVersion = "wrong") })) }
        rejected { DecisionInputValidator.validate(ctx, fields, assessment.copy(evidence =
            assessment.evidence.map { it.copy(status = EvidenceStatus.NEEDS_REVIEW) })) }
        rejected { DecisionInputValidator.validate(ctx, fields, assessment(setOf("missing"))) }
    }

    @Test fun manualMasksMustCoverEveryOccurrenceAndDisabledMasksDoNotCount() {
        val fields = listOf(field("p", regions = listOf(ImageRegion(10, 10, 20, 20), ImageRegion(40, 40, 50, 50))))
        val ctx = context(fields)
        val assessment = assessment(setOf("p"))
        val masks = listOf(mask("left", ImageRegion(10, 10, 15, 20)),
            mask("right", ImageRegion(15, 10, 20, 20)), mask("repeat", ImageRegion(40, 40, 50, 50)))
        val engine = RiskReviewEngine()
        assertTrue(engine.review(ctx, assessment, masks, 1).allConstraintsSatisfied)
        val incomplete = engine.review(ctx, assessment, masks.map { if (it.id == "repeat") it.copy(enabled = false) else it }, 2)
        assertEquals(setOf("risk:0"), incomplete.unsatisfiedEvidenceIds)
        assertEquals(listOf(ImageRegion(40, 40, 50, 50)), incomplete.uncoveredRegionsByFieldId["p"])
        assertEquals(2L, incomplete.editRevision)
    }

    @Test fun combinationRequiresOneWholeFieldNotHalfOfEach() {
        val fields = listOf(field("a"), field("b", regions = listOf(ImageRegion(40, 40, 50, 50))))
        val ctx = context(fields)
        val assessment = assessment(setOf("a", "b"))
        val engine = RiskReviewEngine()
        val halves = listOf(mask("a-half", ImageRegion(10, 10, 15, 20)), mask("b-half", ImageRegion(40, 40, 45, 50)))
        assertFalse(engine.review(ctx, assessment, halves, 0).allConstraintsSatisfied)
        assertTrue(engine.review(ctx, assessment, halves + mask("b-rest", ImageRegion(45, 40, 50, 50)), 1).allConstraintsSatisfied)
        assertTrue(engine.review(ctx, assessment(), emptyList(), 0).allConstraintsSatisfied)
    }

    @Test fun hidingAddressFirstLineAloneDoesNotPassReview() {
        val fields = listOf(field("address", FieldType.ADDRESS),
            field("continuation", FieldType.UNKNOWN, listOf(ImageRegion(10, 30, 20, 40))))
        val ctx = context(fields, listOf(link("continuation", "address")))
        val engine = RiskReviewEngine()
        val assessment = assessment(setOf("address"))
        val first = mask("first", ImageRegion(10, 10, 20, 20))
        assertFalse(engine.review(ctx, assessment, listOf(first), 1).allConstraintsSatisfied)
        assertTrue(engine.review(ctx, assessment, listOf(first, mask("next", ImageRegion(10, 30, 20, 40))), 2).allConstraintsSatisfied)
    }
}
