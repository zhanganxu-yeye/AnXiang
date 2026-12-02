package com.team.anxiang.data.model

data class BusinessObject(val id: String, val type: String, val fieldIds: Set<String>)

data class Relation(
    val fromId: String,
    val toId: String,
    val type: String,
    val evidence: String,
    val status: EvidenceStatus,
)

enum class ContextSource { STRUCTURED, NATURAL_LANGUAGE, UNKNOWN }

/** Null platform, audience or visibility explicitly means unknown. */
data class ShareContext(
    val platform: String?,
    val audience: String?,
    val visibility: String?,
    val source: ContextSource,
    val policyVersion: String,
)

data class RiskEvidence(
    val id: String,
    val type: String,
    val entityIds: Set<String>,
    val relations: List<Relation>,
    val basis: String,
    val policyVersion: String,
    val status: EvidenceStatus,
)

/** At least one listed field must be hidden to break this exposure path. */
data class RiskConstraint(val evidenceId: String, val alternatives: Set<String>) {
    init { require(alternatives.isNotEmpty()) }
}

enum class EditOperation { KEEP, HIDE, MOVE, RESIZE }

data class UserOverride(
    val redactionId: String,
    val entityIds: Set<String>,
    val before: List<ImageRegion>,
    val after: List<ImageRegion>,
    val operation: EditOperation,
    val context: ShareContext,
    val sequence: Long,
)
