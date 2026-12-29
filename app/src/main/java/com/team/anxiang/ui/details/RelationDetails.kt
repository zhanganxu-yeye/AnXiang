package com.team.anxiang.ui.details

import com.team.anxiang.data.ResolvedRelations
import com.team.anxiang.data.model.*
import com.team.anxiang.relation.RuleRelationResolver

internal data class FieldRelationDetail(val ownership: String, val reasons: List<String>, val repeatedRegions: Int)

/** Confirmed membership and candidate membership must remain visibly distinct. */
internal fun relationDetail(field: FieldEntity, fields: List<FieldEntity>, result: ResolvedRelations): FieldRelationDetail {
    val objects = result.objects.associateBy { it.id }
    val memberships = result.relations.filter {
        it.fromId == field.id && it.type == RuleRelationResolver.BELONGS_TO && it.toId in objects
    }
    fun objectLabel(id: String): String {
        val obj = objects.getValue(id)
        val peers = result.objects.filter { it.type == obj.type }.sortedBy { it.id }
        val title = when (obj.type) {
            RuleRelationResolver.RECIPIENT -> "收件人"
            RuleRelationResolver.SENDER -> "寄件人"
            RuleRelationResolver.ORDER -> "订单"
            RuleRelationResolver.SERVICE_POINT -> "服务点"
            else -> "业务对象"
        }
        return if (peers.size > 1) "$title ${peers.indexOf(obj) + 1}" else title
    }
    val confirmed = memberships.filter { it.status == EvidenceStatus.SUPPORTED }
    val candidates = memberships.filter { it.status == EvidenceStatus.NEEDS_REVIEW }
    val ownership = when {
        candidates.isNotEmpty() -> "归属待确认：" + memberships.map { objectLabel(it.toId) }.distinct().joinToString("、")
        confirmed.isNotEmpty() -> "归属：" + confirmed.map { objectLabel(it.toId) }.distinct().joinToString("、")
        else -> "归属：暂无充分依据"
    }
    // SAME_VALUE uses a spanning set. Follow the component, not only the direct neighbors.
    val seen = mutableSetOf(field.id)
    val queue = ArrayDeque<String>().apply { add(field.id) }
    val repeats = result.relations.filter { it.type == RuleRelationResolver.SAME_VALUE && it.status == EvidenceStatus.SUPPORTED }
    while (queue.isNotEmpty()) {
        val id = queue.removeFirst()
        for (link in repeats) {
            val next = when (id) { link.fromId -> link.toId; link.toId -> link.fromId; else -> null }
            if (next != null && seen.add(next)) queue.addLast(next)
        }
    }
    val regions = fields.filter { it.id in seen }.flatMap { it.regions }.distinct().size
    val continuationReasons = result.relations.filter {
        it.fromId == field.id && it.type == RuleRelationResolver.CONTINUES_ADDRESS
    }.map { (if (it.status == EvidenceStatus.SUPPORTED) "地址续行依据：" else "候选续行依据：") + it.evidence }
    return FieldRelationDetail(ownership, (memberships.map {
        (if (it.status == EvidenceStatus.NEEDS_REVIEW) "候选依据：" else "关系依据：") + it.evidence
    } + continuationReasons).distinct(), regions)
}
