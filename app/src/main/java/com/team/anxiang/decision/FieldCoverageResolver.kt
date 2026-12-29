package com.team.anxiang.decision

import com.team.anxiang.data.ResolvedRelations
import com.team.anxiang.data.model.EvidenceStatus
import com.team.anxiang.data.model.FieldEntity
import com.team.anxiang.data.model.FieldType
import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize
import com.team.anxiang.relation.RuleRelationResolver
import java.util.Collections
import kotlin.math.ceil

object FieldCoverageResolver {
    fun resolve(
        fields: List<FieldEntity>,
        resolved: ResolvedRelations,
        size: PixelSize,
        config: DecisionConfig = DecisionConfig(),
    ): Map<String, FieldCoverageTarget> {
        require(fields.size <= config.maxFields) { "Too many fields" }
        require(fields.sumOf { it.regions.size.toLong() } <= config.maxRegions) { "Too many regions" }
        val byId = fields.associateBy { it.id }
        require(byId.size == fields.size && fields.all { it.id.isNotBlank() }) { "Invalid field IDs" }
        val links = resolved.relations.filter {
            it.type == RuleRelationResolver.CONTINUES_ADDRESS && it.status == EvidenceStatus.SUPPORTED
        }.distinct()
        require(links.all { it.fromId in byId && it.toId in byId && it.fromId != it.toId }) {
            "Invalid confirmed address reference"
        }
        val parents = links.groupBy { it.fromId }.mapValues { (_, group) -> group.map { it.toId }.distinct() }
        require(parents.values.all { it.size == 1 }) { "Ambiguous confirmed continuation" }
        // Validate cycles even in components not visited from a recognized address.
        for (start in parents.keys) {
            val visited = mutableSetOf<String>()
            var current = start
            var hasAddress = byId.getValue(current).type == FieldType.ADDRESS
            while (current in parents) {
                require(visited.add(current)) { "Cyclic address continuations" }
                current = parents.getValue(current).single()
                hasAddress = hasAddress || byId.getValue(current).type == FieldType.ADDRESS
            }
            require(hasAddress) { "Continuation has no address anchor" }
        }
        val children = links.groupBy { it.toId }.mapValues { (_, values) -> values.map { it.fromId }.distinct() }
        val clipped = fields.associate { field -> field.id to field.regions.map { region ->
            requireNotNull(region.clippedTo(size)) { "Field outside image" }
        } }
        var expandedCount = 0L
        return fields.sortedBy { it.id }.associateTo(linkedMapOf()) { field ->
            val ids = sortedSetOf(field.id)
            if (field.type == FieldType.ADDRESS) {
                val pending = ArrayDeque<String>()
                pending.addLast(field.id)
                while (pending.isNotEmpty()) {
                    for (child in children[pending.removeFirst()].orEmpty()) {
                        if (ids.add(child)) pending.addLast(child)
                    }
                }
            }
            val regions = ids.flatMap { clipped.getValue(it) }.map { region ->
                val padding = ceil((region.bottom - region.top) * config.paddingFraction)
                    .toInt().coerceIn(config.minPadding, config.maxPadding).toLong()
                ImageRegion(
                    (region.left.toLong() - padding).coerceAtLeast(0).toInt(),
                    (region.top.toLong() - padding).coerceAtLeast(0).toInt(),
                    (region.right.toLong() + padding).coerceAtMost(size.width.toLong()).toInt(),
                    (region.bottom.toLong() + padding).coerceAtMost(size.height.toLong()).toInt(),
                )
            }.distinct().sortedWith(compareBy({ it.top }, { it.left }, { it.bottom }, { it.right }))
            expandedCount += regions.size
            require(expandedCount <= config.maxRegions) { "Too many expanded target regions" }
            field.id to FieldCoverageTarget(field.id, Collections.unmodifiableSet(ids),
                Collections.unmodifiableList(regions))
        }
    }
}
