package com.team.anxiang

import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.model.*
import com.team.anxiang.review.*
import org.junit.Assert.*
import org.junit.Test

class ExportReviewTest {
    private fun mask(enabled: Boolean = true) = RedactionItem("a", listOf(ImageRegion(0, 0, 10, 10)), enabled = enabled)
    private fun review(unsatisfied: Set<String> = emptySet()) = RiskReviewResult("analysis", 1,
        emptySet(), emptySet(), unsatisfied, emptyMap())
    private fun evidence(id: String, status: EvidenceStatus = EvidenceStatus.SUPPORTED) =
        RiskEvidence(id, "MUST_HIDE", setOf("field"), emptyList(), "合成保护要求$id", "v1", status)

    @Test fun onlyModeledAndSatisfiedRequirementsAllowDirectExport() {
        assertTrue(ExportReview.warnings(listOf(mask()), RiskAssessment(emptyList(), emptyList()), review()).isEmpty())
        assertTrue(ExportReview.warnings(listOf(mask()), null, null).any { "尚未完成隐私分析" in it })
    }

    @Test fun disabledAndEmptyMasksRequireExplicitUnredactedCopyConfirmation() {
        for (masks in listOf(emptyList(), listOf(mask(false)))) {
            assertTrue(ExportReview.warnings(masks, null, null).any { "未遮挡的 PNG 副本" in it })
        }
    }

    @Test fun unsatisfiedAndUncertainEvidenceAreReportedSeparately() {
        val assessment = RiskAssessment(listOf(evidence("e"), evidence("pending", EvidenceStatus.NEEDS_REVIEW)),
            listOf(RiskConstraint("e", setOf("field"))))
        val warnings = ExportReview.warnings(listOf(mask()), assessment, review(setOf("e")))
        assertTrue(warnings.any { "1 项保护要求未满足" in it })
        assertTrue(warnings.any { "合成保护要求e" in it })
        assertTrue(warnings.any { "1 项信息待确认" in it })
    }

    @Test fun reviewFailureCannotBeReportedAsSatisfied() {
        assertTrue(ExportReview.warnings(listOf(mask()), RiskAssessment(emptyList(), emptyList()), review(), true)
            .any { "复核失败" in it })
    }

    @Test fun longWarningListsKeepTotalCountAndExplicitRemainder() {
        val sources = List(12) { evidence("e$it") }
        val warnings = ExportReview.warnings(listOf(mask()), RiskAssessment(sources, emptyList()),
            review(sources.map { it.id }.toSet()))
        assertTrue(warnings.any { "12 项保护要求未满足" in it })
        assertEquals(8, warnings.count { it.startsWith("合成保护要求") })
        assertTrue(warnings.any { "另有 4 项" in it })
    }
}
