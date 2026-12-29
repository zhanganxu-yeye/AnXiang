package com.team.anxiang.decision

import com.team.anxiang.data.RiskAssessment
import com.team.anxiang.data.model.EvidenceStatus
import com.team.anxiang.data.model.FieldEntity

object DecisionInputValidator {
    fun validate(
        context: DecisionContext,
        fields: List<FieldEntity>,
        assessment: RiskAssessment,
        lossByFieldId: Map<String, Double>? = null,
    ) {
        require(fields.size == context.fields.size && fields.associateBy { it.id } ==
            context.fields.associateBy { it.id }) { "Fields differ from decision snapshot" }
        require(assessment.constraints.size <= context.config.maxConstraints) { "Too many constraints" }
        val evidence = assessment.evidence.associateBy { it.id }
        require(evidence.size == assessment.evidence.size && evidence.keys.none { it.isBlank() }) {
            "Invalid evidence IDs"
        }
        for (source in assessment.evidence) {
            require(source.policyVersion == context.policyVersion) { "Policy version mismatch" }
            require(source.entityIds.all { it in context.targetsByFieldId }) { "Missing evidence field" }
            require(source.relations.all { it in context.relations }) { "Evidence relation not in snapshot" }
        }
        for (constraint in assessment.constraints) {
            val source = requireNotNull(evidence[constraint.evidenceId]) { "Missing evidence" }
            require(source.status == EvidenceStatus.SUPPORTED) { "Unconfirmed constraint evidence" }
            require(constraint.alternatives.all { it in source.entityIds && it in context.targetsByFieldId }) {
                "Invalid constraint alternatives"
            }
        }
        if (lossByFieldId != null) {
            for (id in assessment.constraints.flatMap { it.alternatives }.toSet()) {
                val loss = requireNotNull(lossByFieldId[id]) { "Missing information loss" }
                require(loss.isFinite() && loss > 0 && loss <= 1_000_000_000 && loss % 1.0 == 0.0) {
                    "Information loss must be a bounded positive integer"
                }
            }
        }
    }
}
