package com.team.anxiang.relation

import com.team.anxiang.data.RelationResolver
import com.team.anxiang.data.ResolvedRelations
import com.team.anxiang.data.model.*
import java.text.Normalizer

/** S4 baseline: explicit person-role anchors, conservative layout ownership, and repeated values. */
class RuleRelationResolver : RelationResolver {
    companion object {
        const val RECIPIENT = "RECIPIENT"
        const val SENDER = "SENDER"
        const val ORDER = "ORDER"
        const val SERVICE_POINT = "SERVICE_POINT"
        private val serviceLabel = Regex("^(服务点|网点名称|门店名称|门店|网点)\\s*[:：=]\\s*\\S.{1,59}$")
        const val BELONGS_TO = "BELONGS_TO"
        const val SAME_VALUE = "SAME_VALUE"
        const val CONTINUES_ADDRESS = "CONTINUES_ADDRESS"
        private val labels = mapOf("收件人" to RECIPIENT, "收货人" to RECIPIENT, "寄件人" to SENDER)
        private val roleLabel = Regex("^(收件人|收货人|寄件人)(?=[:：=\\s]|$)")
    }

    override suspend fun resolve(fields: List<FieldEntity>): ResolvedRelations {
        require(fields.map { it.id }.distinct().size == fields.size) { "Field IDs must be unique" }
        val objects = mutableListOf<BusinessObject>()
        val relations = mutableListOf<Relation>()
        val ordered = fields.sortedBy { it.id }
        for (field in ordered.filter { it.type == FieldType.NAME }) {
            val raw = normalized(field.rawText)
            // Match labels at the start of the source text; never infer a role from a person's name.
            val textRole = roleLabel.find(raw)?.groupValues?.get(1)?.let(labels::get)
                ?: labels.entries.firstOrNull {
                    field.evidence == "标签「${it.key}」" && raw.startsWith(it.key)
                }?.value
            val declaredRole = field.role?.let { labels[it] ?: it.takeIf { value -> value in setOf(RECIPIENT, SENDER, SERVICE_POINT) } }
            val roles = listOfNotNull(textRole, declaredRole).distinct().sorted()
            val confirmed = roles.size == 1 && field.status == EvidenceStatus.SUPPORTED
            for (role in roles) {
                val objectId = "object:$role:${field.id}"
                // Candidate membership is represented only by NEEDS_REVIEW relations.
                objects += BusinessObject(objectId, role, if (confirmed) setOf(field.id) else emptySet())
                relations += Relation(field.id, objectId, BELONGS_TO,
                    if (roles.size > 1) "原文标签与字段角色冲突，需确认归属"
                    else "明确角色标签或字段角色；来源字段保留 OCR 引用",
                    if (confirmed) EvidenceStatus.SUPPORTED else EvidenceStatus.NEEDS_REVIEW)
            }
        }
        // An order number anchors an order; a tracking number alone does not prove an order exists.
        for (field in ordered.filter { it.type == FieldType.ORDER_ID && !it.normalizedValue.isNullOrBlank() }) {
            val objectId = "object:$ORDER:${field.id}"
            val confirmed = field.status == EvidenceStatus.SUPPORTED
            objects += BusinessObject(objectId, ORDER, if (confirmed) setOf(field.id) else emptySet())
            relations += Relation(field.id, objectId, BELONGS_TO, "订单号字段作为订单锚点；保留原始字段与 OCR 来源", field.status)
        }
        // S3 has no service-name FieldType. Interpret explicit label evidence at the business-object
        // layer, preserving the original UNKNOWN field and its classification status unchanged.
        for (field in ordered.filter { it.type == FieldType.UNKNOWN && serviceLabel.matches(normalized(it.rawText)) }) {
            val objectId = "object:$SERVICE_POINT:${field.id}"
            objects += BusinessObject(objectId, SERVICE_POINT, setOf(field.id))
            relations += Relation(field.id, objectId, BELONGS_TO,
                "原文含明确服务点名称标签；仅组织图片内关系，不证明号码可外部查询或定位",
                EvidenceStatus.SUPPORTED)
        }
        val groups = ordered.filter { it.type != FieldType.UNKNOWN }
            .mapNotNull { field -> repeatKey(field)?.let { (field.type to it) to field } }
            .groupBy({ it.first }, { it.second })
        for (group in groups.values) {
            val first = group.first()
            // A spanning set represents repetition without generating all N*(N-1)/2 pairs.
            for (other in group.drop(1)) {
                relations += Relation(first.id, other.id, SAME_VALUE,
                    "字段类型与完整规范化值相同；仅表示值重复，不代表同一人或同一业务对象",
                    if (first.status == EvidenceStatus.SUPPORTED && other.status == EvidenceStatus.SUPPORTED)
                        EvidenceStatus.SUPPORTED else EvidenceStatus.NEEDS_REVIEW)
            }
        }
        assignByLayout(ordered, objects, relations)
        val continuations = addressContinuations(ordered)
        val ownership = relations.filter { it.type == BELONGS_TO }.toList()
        relations += continuations
        for (link in continuations) {
            for (owner in ownership.filter { it.fromId == link.toId }) {
                val confirmed = link.status == EvidenceStatus.SUPPORTED && owner.status == EvidenceStatus.SUPPORTED
                relations += Relation(link.fromId, owner.toId, BELONGS_TO,
                    "继承所关联地址的业务对象；" + link.evidence,
                    if (confirmed) EvidenceStatus.SUPPORTED else EvidenceStatus.NEEDS_REVIEW)
                if (confirmed) {
                    val index = objects.indexOfFirst { it.id == owner.toId }
                    objects[index] = objects[index].copy(fieldIds = objects[index].fieldIds + link.fromId)
                }
            }
        }
        return ResolvedRelations(objects, relations)
    }

    private data class Candidate(val objectId: String, val score: Double)

    /** Work in upright original-image pixels. Never use one bounding box for multiple occurrences. */
    private fun assignByLayout(
        fields: List<FieldEntity>,
        objects: MutableList<BusinessObject>,
        relations: MutableList<Relation>,
    ) {
        val byId = fields.associateBy { it.id }
        val anchorByObject = objects.associate { obj ->
            obj.id to byId.getValue(relations.first { it.toId == obj.id && it.type == BELONGS_TO }.fromId)
        }
        for (field in fields.filter { it.type in setOf(
            FieldType.PHONE, FieldType.ADDRESS, FieldType.EMAIL, FieldType.REGION, FieldType.AMOUNT, FieldType.TRACKING_ID,
        ) }) {
            val eligibleObjects = objects.filter { obj ->
                when (field.type) {
                    FieldType.AMOUNT, FieldType.TRACKING_ID -> obj.type == ORDER
                    else -> obj.type in setOf(RECIPIENT, SENDER, SERVICE_POINT)
                }
            }
            val perOccurrence = field.regions.map { region ->
                val candidates = eligibleObjects.mapNotNull { obj ->
                    val anchor = anchorByObject.getValue(obj.id)
                    val score = anchor.regions.mapNotNull { box ->
                        layoutScore(box, region)?.takeUnless {
                            // An intervening business anchor starts another section, even if uncertain.
                            anchorByObject.values.any { barrier -> barrier.id != anchor.id && barrier.regions.any { b ->
                                b.top > box.top && b.top <= region.top && sameColumn(box, b) && sameColumn(b, region)
                            } }
                        }
                    }.minOrNull()
                    score?.let { Candidate(obj.id, it) }
                }.sortedWith(compareBy<Candidate> { it.score }.thenBy { it.objectId })
                val best = candidates.firstOrNull()?.score
                candidates.filter { best != null && it.score <= best + 0.75 }
            }
            val candidateIds = perOccurrence.flatten().map { it.objectId }.distinct().sorted()
            if (candidateIds.isEmpty()) continue // No evidence: do not force ownership.
            val declared = field.role?.let { labels[it] ?: it.takeIf { role -> role in setOf(RECIPIENT, SENDER, SERVICE_POINT) } }
            val singleOwner = candidateIds.singleOrNull()
            val owner = objects.firstOrNull { it.id == singleOwner }
            val confirmed = singleOwner != null && perOccurrence.all { it.size == 1 } &&
                field.status == EvidenceStatus.SUPPORTED && owner != null && owner.fieldIds.isNotEmpty() &&
                (declared == null || declared == owner.type)
            for (id in candidateIds) {
                relations += Relation(field.id, id, BELONGS_TO,
                    if (confirmed) "字段类型兼容；与业务锚点同行相邻或同列近邻；无中间业务锚点；全部出现位置归属一致"
                    else "几何归属存在多个候选、未匹配位置、待确认锚点或角色冲突，需确认",
                    if (confirmed) EvidenceStatus.SUPPORTED else EvidenceStatus.NEEDS_REVIEW)
            }
            if (confirmed) {
                val index = objects.indexOfFirst { it.id == singleOwner }
                objects[index] = objects[index].copy(fieldIds = objects[index].fieldIds + field.id)
            }
        }
    }

    private fun sameColumn(a: ImageRegion, b: ImageRegion): Boolean {
        val h = maxOf(a.bottom - a.top, b.bottom - b.top).coerceAtLeast(1)
        val overlap = (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0)
        val width = minOf(a.right - a.left, b.right - b.left).coerceAtLeast(1)
        return kotlin.math.abs(a.left.toDouble() - b.left) <= h * 1.5 || overlap.toDouble() / width >= 0.35
    }

    private fun layoutScore(anchor: ImageRegion, target: ImageRegion): Double? {
        val h = maxOf(anchor.bottom - anchor.top, target.bottom - target.top).coerceAtLeast(1).toDouble()
        val centerGap = kotlin.math.abs((target.top.toDouble() + target.bottom - anchor.top - anchor.bottom) / 2)
        val horizontalGap = target.left.toDouble() - anchor.right
        if (centerGap <= h * 0.6 && horizontalGap in -h * 0.25..h * 8) {
            return centerGap / h + horizontalGap.coerceAtLeast(0.0) / h * 0.25
        }
        val verticalGap = target.top.toDouble() - anchor.bottom
        // Inline label+name can occupy a whole OCR line while later fields retain value-only boxes.
        // Accept alignment near that line's right edge only when projections still overlap.
        val inlineValueAlignment = target.left >= anchor.left && target.left < anchor.right &&
            kotlin.math.abs(anchor.right.toDouble() - target.left) <= h * 1.5
        if (target.top >= anchor.bottom && verticalGap <= h * 8 && (sameColumn(anchor, target) || inlineValueAlignment)) {
            return verticalGap / h + kotlin.math.abs(target.left.toDouble() - anchor.left) / h * 0.25
        }
        return null
    }

    private fun normalized(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC).trim()

    private fun repeatKey(field: FieldEntity): String? {
        val value = field.normalizedValue?.let(::normalized)?.takeIf { it.isNotBlank() } ?: return null
        if (value.any { it in "*＊•●×…" } || value.contains("...")) return null
        if (field.type == FieldType.PHONE) {
            val phone = value.replace(Regex("[\\s-]"), "")
            return phone.takeIf { it.matches(Regex("\\+?[0-9]{7,15}")) }
        }
        return value
    }
}
