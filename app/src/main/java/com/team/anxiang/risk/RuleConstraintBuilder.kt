package com.team.anxiang.risk

import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.policy.*
import com.team.anxiang.relation.RuleRelationResolver

class RuleConstraintBuilder : ConstraintBuilder {
    override suspend fun assess(fields: List<FieldEntity>, relations: ResolvedRelations,
        context: ShareContext, policy: VersionedPolicy): RiskAssessment =
        buildRiskAssessment(fields, relations, context, JsonSharePolicyResolver.decode(policy))
}

/** Deterministic evidence construction; this function never solves the redaction set. */
fun buildRiskAssessment(fields: List<FieldEntity>, resolved: ResolvedRelations,
    context: ShareContext, selected: SelectedSharePolicy): RiskAssessment {
    require(context.policyVersion == selected.version) { "Risk policy version mismatch" }
    val profile = selected.profile
    val contextValues = mapOf("platform" to context.platform, "audience" to context.audience, "visibility" to context.visibility)
    require(profile.match.all { (key, value) -> contextValues[key] == value }) { "Policy does not match context" }
    val byId = fields.associateBy { it.id }
    val objects = resolved.objects.associateBy { it.id }
    require(byId.size == fields.size && objects.size == resolved.objects.size && byId.keys.intersect(objects.keys).isEmpty()) { "Duplicate evidence IDs" }
    require(objects.values.all { obj -> obj.fieldIds.all { it in byId } }) { "Object references missing field" }
    for (link in resolved.relations) when (link.type) {
        RuleRelationResolver.BELONGS_TO -> require(link.fromId in byId && link.toId in objects) { "Dangling membership" }
        RuleRelationResolver.SAME_VALUE, RuleRelationResolver.CONTINUES_ADDRESS ->
            require(link.fromId in byId && link.toId in byId) { "Dangling field relation" }
    }
    val relationOrder = compareBy<Relation> { it.fromId }.thenBy { it.toId }.thenBy { it.type }.thenBy { it.status.name }.thenBy { it.evidence }
    val orderedRelations = resolved.relations.sortedWith(relationOrder)
    val supported = orderedRelations.filter { it.status == EvidenceStatus.SUPPORTED }
    val evidence = mutableListOf<RiskEvidence>()
    val constraints = mutableListOf<RiskConstraint>()
    fun encode(parts: List<String>) = parts.joinToString("") { "${it.length}:$it" }
    val sourceLabel = when (context.source) {
        ContextSource.STRUCTURED -> "选项输入"
        ContextSource.NATURAL_LANGUAGE -> "自然语言输入"
        ContextSource.UNKNOWN -> "未知来源"
    }
    val provenance = "情境：${context.platform ?: "未知平台"} / ${context.audience ?: "未知对象"} / ${context.visibility ?: "未知范围"}；来源：${sourceLabel}；策略：${profile.id}@${selected.version}"
    fun emit(kind: String, rule: String, ids: Set<String>, links: List<Relation>, basis: String,
        status: EvidenceStatus, alternatives: Set<String>? = null) {
        val id = "risk:" + encode(listOf(selected.version, profile.id, kind, rule) + ids.sorted())
        evidence += RiskEvidence(id, kind, ids.toSortedSet(), links.distinct().sortedWith(relationOrder),
            "$basis；$provenance", selected.version, status)
        if (alternatives != null) constraints += RiskConstraint(id, alternatives.toSortedSet())
    }
    for (field in fields.sortedBy { it.id }) {
        val directLinks = orderedRelations.filter { it.fromId == field.id || it.toId == field.id }
        if (field.type in profile.mustHide && field.status == EvidenceStatus.SUPPORTED) {
            val continuations = if (field.type == FieldType.ADDRESS) supported.filter {
                it.type == RuleRelationResolver.CONTINUES_ADDRESS && it.toId == field.id
            } else emptyList()
            val ids = setOf(field.id) + continuations.map { it.fromId }
            emit("MUST_HIDE", "type:${field.type.name}", ids,
                supported.filter { it.fromId in ids || it.toId in ids },
                if (field.type == FieldType.ADDRESS) "当前策略要求独立保护详细地址；包括确认的续行及全部出现位置"
                else "当前策略要求独立保护该类字段；全部出现位置均需覆盖",
                EvidenceStatus.SUPPORTED, setOf(field.id))
        }
        val isProtectedContinuation = supported.any { link ->
            link.type == RuleRelationResolver.CONTINUES_ADDRESS && link.fromId == field.id &&
                byId[link.toId]?.let { it.type == FieldType.ADDRESS && it.status == EvidenceStatus.SUPPORTED && it.type in profile.mustHide } == true
        }
        if (!isProtectedContinuation && (field.status == EvidenceStatus.NEEDS_REVIEW || field.type in profile.requireReview ||
                directLinks.any { it.status == EvidenceStatus.NEEDS_REVIEW })) {
            emit("REVIEW_REQUIRED", "review", setOf(field.id), directLinks,
                "字段分类或归属证据仍需确认；待确认不代表没有隐私", EvidenceStatus.NEEDS_REVIEW)
        }
    }
    for (rule in profile.combinations.sortedBy { it.id }) {
        val available = rule.fieldTypes.map { type -> fields.filter { it.type == type && it.status == EvidenceStatus.SUPPORTED } }
        if (available.all { it.isNotEmpty() }) {
            val participants = available.flatten()
            val unresolved = participants.filter { field ->
                supported.none { membership -> membership.type == RuleRelationResolver.BELONGS_TO &&
                    membership.fromId == field.id && objects[membership.toId]?.fieldIds?.contains(field.id) == true }
            }
            if (unresolved.isNotEmpty()) {
                val ids = participants.map { it.id }.toSet()
                emit("REVIEW_REQUIRED", "unresolved-combination:${rule.id}", ids,
                    orderedRelations.filter { it.type == RuleRelationResolver.BELONGS_TO && it.fromId in ids },
                    "组合规则涉及的字段已识别，但部分归属缺乏充分依据；需确认是否属于同一业务对象",
                    EvidenceStatus.NEEDS_REVIEW)
            }
        }
        for (obj in objects.values.filter { it.type in rule.objectTypes }.sortedBy { it.id }) {
            val memberships = supported.filter { it.type == RuleRelationResolver.BELONGS_TO && it.toId == obj.id && it.fromId in obj.fieldIds }
            val members = memberships.map { byId.getValue(it.fromId) }.distinctBy { it.id }
                .filter { it.status == EvidenceStatus.SUPPORTED }
            val groups = rule.fieldTypes.map { type -> members.filter { it.type == type }.sortedBy { it.id } }
            if (groups.any { it.isEmpty() }) continue
            // Every alternative exposure path must be retained; fail explicitly instead of truncating.
            val pathCount = groups.fold(1L) { count, group ->
                require(count <= 1000L / group.size) { "Too many exposure paths; manual review required" }
                count * group.size
            }
            require(pathCount <= 1000)
            var paths = listOf(emptyList<FieldEntity>())
            for (group in groups) paths = paths.flatMap { path -> group.map { path + it } }
            for (path in paths) {
                val ids = path.map { it.id }.toSet()
                emit("COMBINATION", "${rule.id}:${obj.id}", ids,
                    memberships.filter { it.fromId in ids }, rule.reason,
                    EvidenceStatus.SUPPORTED, ids)
            }
        }
    }
    return RiskAssessment(evidence.distinctBy { it.id }, constraints.distinctBy { it.evidenceId })
}
