package com.team.anxiang.decision

import com.team.anxiang.data.RedactionPlan

data class DecisionExplanation(
    val analysisKey: String,
    val algorithmVersion: String,
    val selectedFieldIds: Set<String>,
    val lossByFieldId: Map<String, Long>,
    val totalLoss: Long,
    val satisfiedByEvidenceId: Map<String, Set<String>>,
    val fallbackReasons: Set<String>,
    val visitedNodes: Long,
    val elapsedNanos: Long,
)

data class DecisionResult(val plan: RedactionPlan, val explanation: DecisionExplanation)
