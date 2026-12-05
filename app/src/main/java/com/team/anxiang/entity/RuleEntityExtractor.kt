package com.team.anxiang.entity

import com.team.anxiang.data.EntityExtractor
import com.team.anxiang.data.Outcome
import com.team.anxiang.data.model.*
import java.text.Normalizer
import kotlin.math.abs

class RuleEntityExtractor : EntityExtractor {
    private val labels = mapOf(
        FieldType.NAME to "收件人|寄件人|联系人|持卡人|姓名|收货人|昵称",
        FieldType.PHONE to "联系电话|手机号码|电话号码|手机号|电话|手机",
        FieldType.EMAIL to "电子邮箱|邮箱|邮件地址|Email",
        FieldType.ADDRESS to "收货地址|收件地址|寄件地址|配送地址|详细地址|地址",
        FieldType.REGION to "所在地区|所在城市|地区|城市",
        FieldType.ORDER_ID to "订单编号|订单号",
        FieldType.TRACKING_ID to "快递单号|物流单号|运单编号|运单号|单号",
        FieldType.AMOUNT to "实付金额|支付金额|总金额|合计|实付|金额",
    )
    private val labelPattern = Regex(
        "^(" + labels.values.flatMap { it.split('|') }.sortedByDescending { it.length }.joinToString("|") +
            ")(?:\\s*[:：=]\\s*|\\s*)(.*)$", RegexOption.IGNORE_CASE,
    )
    private val email = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val phone = Regex("(?:\\+?86)?1[3-9][0-9]{9}|1[3-9][0-9]\\*{3,6}[0-9]{3,4}|0[0-9]{2,3}[0-9]{7,8}")
    private val money = Regex("(?:[¥￥]\\s*[0-9,]+(?:\\.[0-9]{1,2})?|[0-9,]+(?:\\.[0-9]{1,2})?\\s*元)")
    private val number = Regex("[0-9,]+(?:\\.[0-9]{1,2})?")
    private val identifier = Regex("(?=.*[0-9])[A-Za-z0-9\\-]{5,32}")
    private val name = Regex("[\\p{IsHan}·]{2,8}|[A-Za-z][A-Za-z .'\\-]{1,39}")

    override suspend fun extract(spans: List<OcrSpan>): Outcome<List<FieldEntity>> {
        val ordered = spans.sortedBy { it.readingOrder }
        val consumed = mutableSetOf<String>()
        val result = mutableListOf<FieldEntity>()
        for (span in ordered) {
            if (span.id in consumed) continue
            val value = clean(span.rawText)
            val label = labelPattern.matchEntire(value) ?: continue
            val token = label.groupValues[1]
            val type = labels.entries.first { (_, aliases) -> aliases.split('|').any { it.equals(token, true) } }.key
            val inline = label.groupValues[2]
            val neighbor = if (inline.isBlank()) ordered.asSequence()
                .filter { it.id != span.id && it.id !in consumed && labelPattern.matchEntire(clean(it.rawText)) == null }
                .filter { adjacent(span.region, it.region) }
                .minByOrNull { it.region.left - span.region.right } else null
            val candidate = neighbor?.let { clean(it.rawText) } ?: inline
            if (!valid(type, candidate)) continue
            val evidence = listOfNotNull(span, neighbor)
            result += field(type, evidence, candidate, "标签「$token」",
                region = neighbor?.region ?: span.region)
            consumed += evidence.map { it.id }
        }
        for (span in ordered) {
            if (span.id in consumed) continue
            val value = clean(span.rawText)
            val type = when {
                email.matches(value) -> FieldType.EMAIL
                phone.matches(value.replace(Regex("[\\s-]"), "")) -> FieldType.PHONE
                money.matches(value) -> FieldType.AMOUNT
                else -> FieldType.UNKNOWN
            }
            result += field(type, listOf(span), value, if (type == FieldType.UNKNOWN) "证据不足" else "格式匹配", span.region)
        }
        val readingOrder = ordered.associate { it.id to it.readingOrder }
        return Outcome.Success(result.sortedBy { entity -> entity.sourceSpanIds.minOf { readingOrder.getValue(it) } })
    }

    private fun clean(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).trim()
    private fun valid(type: FieldType, value: String): Boolean {
        val compact = value.replace(Regex("\\s+"), "")
        return when (type) {
            FieldType.NAME -> name.matches(value)
            FieldType.PHONE -> phone.matches(compact.replace("-", ""))
            FieldType.EMAIL -> email.matches(compact)
            FieldType.ORDER_ID, FieldType.TRACKING_ID -> identifier.matches(compact)
            FieldType.AMOUNT -> money.matches(value) || number.matches(compact)
            FieldType.ADDRESS -> compact.length >= 5 && compact.any { it in "省市区县镇街道路巷号村楼栋室" }
            FieldType.REGION -> compact.length in 2..24 && compact.any { it in "省市区县州" }
            FieldType.UNKNOWN -> false
        }
    }

    private fun adjacent(label: ImageRegion, value: ImageRegion): Boolean {
        val height = maxOf(label.bottom - label.top, value.bottom - value.top)
        val gap = value.left - label.right
        return value.left > label.left && gap in (-height / 4)..(height * 5) &&
            abs((label.top + label.bottom) - (value.top + value.bottom)) <= height * 2
    }

    private fun field(type: FieldType, spans: List<OcrSpan>, value: String, evidence: String, region: ImageRegion) =
        FieldEntity(
            id = "${type.name}:${spans.first().id}",
            rawText = spans.joinToString(" ") { it.rawText },
            normalizedValue = when (type) {
                FieldType.UNKNOWN -> null
                FieldType.PHONE -> value.replace(Regex("[\\s-]"), "")
                else -> value
            },
            type = type,
            role = null,
            sourceSpanIds = spans.map { it.id }.toSet(),
            regions = listOf(region),
            evidence = evidence,
            status = if (type == FieldType.UNKNOWN) EvidenceStatus.NEEDS_REVIEW else EvidenceStatus.SUPPORTED,
        )
}
