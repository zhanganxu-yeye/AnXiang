package com.team.anxiang.review

import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.model.EvidenceStatus
import com.team.anxiang.data.model.RedactionItem
import com.team.anxiang.render.RenderKey

data class ExportVersion(val sessionId: String, val editRevision: Long, val assessmentRevision: Long,
    val perceptionRevision: Long = 0)

data class ExportPrompt(val id: String, val version: ExportVersion, val warnings: List<String>, val renderKey: RenderKey? = null)

data class ExportRequest(val id: String, val version: ExportVersion, val items: List<RedactionItem>, val renderKey: RenderKey? = null)

object ExportReview {
    fun warnings(items: List<RedactionItem>, assessment: RiskAssessment?, review: RiskReviewResult?,
        reviewFailed: Boolean = false): List<String> = buildList {
        if (items.none { it.enabled }) add("当前没有启用的遮挡，将保存未遮挡的 PNG 副本。")
        if (reviewFailed) add("本次风险复核失败，只能按当前选定区域处理，请人工核对。")
        else if (assessment == null || review == null) add("尚未完成隐私分析，只按当前选定区域处理，请人工核对。")
        else {
            if (review.unsatisfiedEvidenceIds.isNotEmpty()) {
                add("仍有 ${review.unsatisfiedEvidenceIds.size} 项保护要求未满足：")
                val sources = assessment.evidence.filter { it.id in review.unsatisfiedEvidenceIds }
                addAll(sources.take(8).map { it.basis })
                if (sources.size > 8) add("另有 ${sources.size - 8} 项，请返回查看保护要求。")
            }
            val pending = assessment.evidence.count { it.status == EvidenceStatus.NEEDS_REVIEW }
            if (pending > 0) add("另有 $pending 项信息待确认；约束满足不代表已识别全部隐私。")
        }
    }
}
