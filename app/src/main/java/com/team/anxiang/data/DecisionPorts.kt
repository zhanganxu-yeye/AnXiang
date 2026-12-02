package com.team.anxiang.data

import com.team.anxiang.data.model.*

data class ResolvedRelations(val objects: List<BusinessObject>, val relations: List<Relation>)
fun interface RelationResolver {
    suspend fun resolve(fields: List<FieldEntity>): ResolvedRelations
}

fun interface ContextProvider { suspend fun current(): ShareContext }

/** Policy format and rule evaluation belong to S5. */
data class VersionedPolicy(val version: String, val json: String)
fun interface PolicyResolver { suspend fun resolve(context: ShareContext): VersionedPolicy }

data class RiskAssessment(val evidence: List<RiskEvidence>, val constraints: List<RiskConstraint>)
fun interface ConstraintBuilder {
    suspend fun assess(
        fields: List<FieldEntity>,
        relations: ResolvedRelations,
        context: ShareContext,
        policy: VersionedPolicy,
    ): RiskAssessment
}

enum class SolveStatus { OPTIMAL, FEASIBLE, INFEASIBLE, UNKNOWN }
data class RedactionPlan(
    val items: List<RedactionItem>,
    val status: SolveStatus,
    val timedOut: Boolean,
    val approximate: Boolean,
)

fun interface DecisionEngine {
    suspend fun decide(
        fields: List<FieldEntity>,
        assessment: RiskAssessment,
        lossByFieldId: Map<String, Double>,
    ): RedactionPlan
}
