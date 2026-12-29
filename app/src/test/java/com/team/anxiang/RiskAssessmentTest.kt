package com.team.anxiang

import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.policy.*
import com.team.anxiang.risk.buildRiskAssessment
import com.team.anxiang.ui.preview.conservativeRiskMasks
import org.junit.Assert.*
import org.junit.Test

class RiskAssessmentTest {
    private val context = ShareContext("微信", "亲友", "私聊", ContextSource.STRUCTURED, CURRENT_POLICY_VERSION)
    private val combo = CombinationRule("name-region", listOf(FieldType.NAME, FieldType.REGION), setOf("RECIPIENT", "SENDER"), "同一对象姓名与地区至少隐藏一项")
    private fun profile(hidden: Set<FieldType> = setOf(FieldType.PHONE), combos: List<CombinationRule> = emptyList()) =
        SharePolicyProfile("test", "合成策略", emptyMap(), hidden, setOf(FieldType.AMOUNT), setOf(FieldType.UNKNOWN), "合成依据", combos)
    private fun field(id: String, type: FieldType, top: Int = 0, status: EvidenceStatus = EvidenceStatus.SUPPORTED) =
        FieldEntity(id, "合成内容", "合成规范值", type, null, setOf("ocr:$id"), listOf(ImageRegion(0, top, 100, top + 20)), "合成字段", status)
    private fun owned(ids: Set<String>, type: String = "RECIPIENT", id: String = "person") = ResolvedRelations(
        listOf(BusinessObject(id, type, ids)), ids.sorted().map { Relation(it, id, "BELONGS_TO", "明确归属", EvidenceStatus.SUPPORTED) })
    private fun assess(fields: List<FieldEntity>, relations: ResolvedRelations = ResolvedRelations(emptyList(), emptyList()),
        rule: SharePolicyProfile = profile()) = buildRiskAssessment(fields, relations, context, SelectedSharePolicy(CURRENT_POLICY_VERSION, rule))

    @Test fun individualProtectionHasOneFieldConstraintAndRetainIsNotForced() {
        val result = assess(listOf(field("p", FieldType.PHONE), field("amount", FieldType.AMOUNT)))
        assertEquals(listOf(setOf("p")), result.constraints.map { it.alternatives })
        val evidence = result.evidence.single()
        assertEquals("MUST_HIDE", evidence.type)
        assertEquals(evidence.id, result.constraints.single().evidenceId)
        assertTrue(evidence.basis.contains(CURRENT_POLICY_VERSION))
        assertTrue(evidence.basis.contains("亲友"))
    }
    @Test fun uncertainFieldsProduceReviewEvidenceWithoutHardConstraints() {
        val result = assess(listOf(field("p", FieldType.PHONE, status = EvidenceStatus.NEEDS_REVIEW),
            field("u", FieldType.UNKNOWN, status = EvidenceStatus.NEEDS_REVIEW)))
        assertTrue(result.constraints.isEmpty())
        assertEquals(2, result.evidence.size)
        assertTrue(result.evidence.all { it.type == "REVIEW_REQUIRED" && it.status == EvidenceStatus.NEEDS_REVIEW })
    }
    @Test fun repeatedPhoneOccurrencesRemainIndependentExposurePaths() {
        val result = assess(listOf(field("p1", FieldType.PHONE), field("p2", FieldType.PHONE, 40)))
        assertEquals(setOf(setOf("p1"), setOf("p2")), result.constraints.map { it.alternatives }.toSet())
    }
    @Test fun eachAlternativeRegionBuildsItsOwnCombinationConstraint() {
        val fields = listOf(field("n", FieldType.NAME), field("r1", FieldType.REGION, 40), field("r2", FieldType.REGION, 80))
        val result = assess(fields, owned(fields.map { it.id }.toSet()), profile(emptySet(), listOf(combo)))
        assertEquals(setOf(setOf("n", "r1"), setOf("n", "r2")), result.constraints.map { it.alternatives }.toSet())
        assertTrue(result.evidence.all { it.type == "COMBINATION" && it.relations.size == 2 })
    }
    @Test fun missingOwnershipProducesAReviewConditionInsteadOfSilentlyDismissingTheCombination() {
        val result = assess(listOf(field("n", FieldType.NAME), field("r", FieldType.REGION)),
            rule = profile(emptySet(), listOf(combo)))
        assertTrue(result.constraints.isEmpty())
        assertEquals(setOf("n", "r"), result.evidence.single().entityIds)
        assertEquals("REVIEW_REQUIRED", result.evidence.single().type)
        assertEquals(EvidenceStatus.NEEDS_REVIEW, result.evidence.single().status)
    }
    @Test fun fieldsOwnedByDifferentPeopleDoNotFormACombination() {
        val a = owned(setOf("n"), id = "a")
        val b = owned(setOf("r"), id = "b")
        val result = assess(listOf(field("n", FieldType.NAME), field("r", FieldType.REGION)),
            ResolvedRelations(a.objects + b.objects, a.relations + b.relations), profile(emptySet(), listOf(combo)))
        assertTrue(result.constraints.isEmpty())
    }
    @Test fun uncertainMembershipCannotEstablishACombination() {
        val relations = ResolvedRelations(listOf(BusinessObject("person", "RECIPIENT", setOf("n"))), listOf(
            Relation("n", "person", "BELONGS_TO", "明确", EvidenceStatus.SUPPORTED),
            Relation("r", "person", "BELONGS_TO", "候选", EvidenceStatus.NEEDS_REVIEW)))
        val result = assess(listOf(field("n", FieldType.NAME), field("r", FieldType.REGION)), relations, profile(emptySet(), listOf(combo)))
        assertTrue(result.constraints.isEmpty())
        assertTrue(result.evidence.any { "r" in it.entityIds && it.status == EvidenceStatus.NEEDS_REVIEW })
    }
    @Test fun servicePhoneDoesNotCreateExternalLookupOrPersonAssociationClaims() {
        val fields = listOf(field("n", FieldType.NAME), field("r", FieldType.REGION), field("p", FieldType.PHONE))
        val result = assess(fields, owned(setOf("n", "r", "p"), type = "SERVICE_POINT"), profile(combos = listOf(combo)))
        assertEquals(listOf("MUST_HIDE"), result.evidence.map { it.type })
        assertEquals(setOf("p"), result.constraints.single().alternatives)
    }
    @Test fun addressConstraintCarriesContinuationEvidenceAndPreviewCoversBothLines() {
        val fields = listOf(field("a", FieldType.ADDRESS), field("next", FieldType.UNKNOWN, 40, EvidenceStatus.NEEDS_REVIEW))
        val relation = Relation("next", "a", "CONTINUES_ADDRESS", "连续地址", EvidenceStatus.SUPPORTED)
        val relations = ResolvedRelations(emptyList(), listOf(relation))
        val result = assess(fields, relations, profile(setOf(FieldType.ADDRESS)))
        assertEquals(setOf("a"), result.constraints.single().alternatives)
        assertEquals(setOf("a", "next"), result.evidence.single().entityIds)
        assertEquals(listOf(relation), result.evidence.single().relations)
        val masks = conservativeRiskMasks(fields, relations, result)
        assertEquals(fields.flatMap { it.regions }.toSet(), masks.flatMap { it.regions }.toSet())
        assertTrue(masks.all { it.entityIds == setOf("a", "next") })
    }
    @Test fun outputDoesNotDependOnFieldOrRelationOrdering() {
        val fields = listOf(field("n", FieldType.NAME), field("r", FieldType.REGION), field("p", FieldType.PHONE))
        val relations = owned(fields.map { it.id }.toSet())
        val rule = profile(combos = listOf(combo))
        assertEquals(assess(fields, relations, rule), assess(fields.reversed(), relations.copy(relations = relations.relations.reversed()), rule))
    }
    @Test fun missingReferencesAndMismatchedVersionsFailExplicitly() {
        val fields = listOf(field("p", FieldType.PHONE))
        val dangling = ResolvedRelations(emptyList(), listOf(Relation("p", "missing", "BELONGS_TO", "错误", EvidenceStatus.SUPPORTED)))
        assertTrue(runCatching { assess(fields, dangling) }.isFailure)
        assertTrue(runCatching { buildRiskAssessment(fields, ResolvedRelations(emptyList(), emptyList()), context.copy(policyVersion = "wrong"),
            SelectedSharePolicy(CURRENT_POLICY_VERSION, profile())) }.isFailure)
        val mismatched = profile().copy(match = mapOf("audience" to "公众"))
        assertTrue(runCatching { assess(fields, rule = mismatched) }.isFailure)
    }
    @Test fun emptyInputDoesNotFabricateEvidenceOrConstraints() {
        assertEquals(RiskAssessment(emptyList(), emptyList()), assess(emptyList()))
    }
    @Test fun conservativePreviewHidesAllCombinationAlternativesWithoutClaimingOptimization() {
        val fields = listOf(field("n", FieldType.NAME), field("r", FieldType.REGION, 40))
        val relations = owned(setOf("n", "r"))
        val result = assess(fields, relations, profile(emptySet(), listOf(combo)).copy(preferRetain = setOf(FieldType.REGION)))
        assertEquals(1, result.constraints.size)
        assertEquals(setOf("n", "r"), conservativeRiskMasks(fields, relations, result).flatMap { it.entityIds }.toSet())
    }
}
