package com.team.anxiang

import com.team.anxiang.data.model.*
import com.team.anxiang.relation.RuleRelationResolver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RuleRelationResolverTest {
    private val resolver = RuleRelationResolver()

    @Test fun createsDistinctSenderAndRecipientAnchors() = runBlocking {
        val result = resolver.resolve(listOf(
            field("r", FieldType.NAME, "小安", "收件人：小安"),
            field("s", FieldType.NAME, "小林", "寄件人：小林")))
        assertEquals(setOf("RECIPIENT", "SENDER"), result.objects.map { it.type }.toSet())
        assertEquals(setOf("r", "s"), result.objects.flatMap { it.fieldIds }.toSet())
        assertTrue(result.relations.all { it.status == EvidenceStatus.SUPPORTED })
    }

    @Test fun repeatedNamesNeverMergePeople() = runBlocking {
        val result = resolver.resolve(listOf(
            field("r", FieldType.NAME, "小安", "收件人：小安"),
            field("s", FieldType.NAME, "小安", "寄件人：小安")))
        assertEquals(2, result.objects.size)
        assertEquals(1, result.relations.count { it.type == RuleRelationResolver.SAME_VALUE })
        assertTrue(result.objects.all { it.fieldIds.size == 1 })
    }

    @Test fun linksFullPhoneValuesAndPreservesSourceRegions() = runBlocking {
        val a = field("a", FieldType.PHONE, "13800000000")
        val b = field("b", FieldType.PHONE, "１３８-００００-００００").copy(
            regions = listOf(ImageRegion(0, 100, 100, 120)))
        val result = resolver.resolve(listOf(a, b))
        assertEquals(listOf("a" to "b"), result.relations.map { it.fromId to it.toId })
        assertEquals(listOf(ImageRegion(0, 100, 100, 120)), b.regions)
        assertTrue(result.objects.isEmpty())
    }

    @Test fun doesNotLinkMaskedValuesOrDifferentTypes() = runBlocking {
        val result = resolver.resolve(listOf(
            field("a", FieldType.PHONE, "138****5678"),
            field("b", FieldType.PHONE, "138****5678"),
            field("c", FieldType.ORDER_ID, "12345678"),
            field("d", FieldType.TRACKING_ID, "12345678"),
            field("e", FieldType.UNKNOWN, "12345678")))
        // An order ID now has its own membership; different field types must still never be SAME_VALUE.
        assertTrue(result.relations.none { it.type == RuleRelationResolver.SAME_VALUE })
        assertTrue(result.relations.none { it.fromId in setOf("a", "b") })
    }

    @Test fun conflictingRoleAndUncertainFieldRemainCandidates() = runBlocking {
        val conflict = field("a", FieldType.NAME, "小安", "收件人：小安").copy(role = "SENDER")
        val uncertain = field("b", FieldType.NAME, "小林", "寄件人：小林")
            .copy(status = EvidenceStatus.NEEDS_REVIEW)
        val result = resolver.resolve(listOf(conflict, uncertain))
        assertEquals(3, result.relations.size)
        assertTrue(result.relations.all { it.status == EvidenceStatus.NEEDS_REVIEW })
        assertTrue(result.objects.all { it.fieldIds.isEmpty() })
    }

    @Test fun outputIsStableAndUnlabeledNamesHaveNoOwner() = runBlocking {
        val input = listOf(field("b", FieldType.NAME, "小安"), field("a", FieldType.NAME, "小安"))
        val result = resolver.resolve(input)
        assertEquals(result, resolver.resolve(input.reversed()))
        assertTrue(result.objects.isEmpty())
        assertEquals(listOf("a" to "b"), result.relations.map { it.fromId to it.toId })
        assertEquals(emptyList<Relation>(), resolver.resolve(emptyList()).relations)
    }

    @Test fun assignsPhoneAndAddressBelowOneRecipient() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("r", FieldType.NAME, "小安", "收件人：小安"), 0, 0),
            at(field("phone", FieldType.PHONE, "13800000000"), 0, 40),
            at(field("address", FieldType.ADDRESS, "示例市示例路1号"), 0, 80)))
        assertEquals(setOf("r", "phone", "address"), result.objects.single().fieldIds)
        assertTrue(result.relations.all { it.status == EvidenceStatus.SUPPORTED })
    }

    @Test fun keepsAdjacentColumnsSeparate() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("r", FieldType.NAME, "小安", "收件人：小安"), 0, 0),
            at(field("s", FieldType.NAME, "小林", "寄件人：小林"), 300, 0),
            at(field("phone", FieldType.PHONE, "13800000000"), 300, 40)))
        assertEquals(setOf("s", "phone"), result.objects.single { it.type == "SENDER" }.fieldIds)
        assertEquals(setOf("r"), result.objects.single { it.type == "RECIPIENT" }.fieldIds)
    }

    @Test fun interveningRoleLabelStartsANewSection() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("r", FieldType.NAME, "小安", "收件人：小安"), 0, 0),
            at(field("s", FieldType.NAME, "小林", "寄件人：小林"), 0, 100),
            at(field("phone", FieldType.PHONE, "13800000000"), 0, 140)))
        val membership = result.relations.single { it.fromId == "phone" }
        assertEquals(result.objects.single { it.type == "SENDER" }.id, membership.toId)
        assertEquals(EvidenceStatus.SUPPORTED, membership.status)
    }

    @Test fun tiedCandidatesRemainForReview() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("r", FieldType.NAME, "小安", "收件人：小安"), 0, 0),
            at(field("s", FieldType.NAME, "小林", "寄件人：小林"), 100, 0),
            at(field("phone", FieldType.PHONE, "13800000000"), 50, 40)))
        val candidates = result.relations.filter { it.fromId == "phone" }
        assertEquals(2, candidates.size)
        assertTrue(candidates.all { it.status == EvidenceStatus.NEEDS_REVIEW })
        assertTrue(result.objects.none { "phone" in it.fieldIds })
    }

    @Test fun differentOccurrencesCannotSilentlyAcquireOneOwner() = runBlocking {
        val phone = at(field("phone", FieldType.PHONE, "13800000000"), 0, 40)
            .copy(regions = listOf(ImageRegion(0, 40, 100, 60), ImageRegion(300, 40, 400, 60)))
        val input = listOf(
            at(field("r", FieldType.NAME, "小安", "收件人：小安"), 0, 0),
            at(field("s", FieldType.NAME, "小林", "寄件人：小林"), 300, 0), phone)
        val result = resolver.resolve(input)
        assertEquals(result, resolver.resolve(input.reversed()))
        assertEquals(2, result.relations.count { it.fromId == "phone" && it.status == EvidenceStatus.NEEDS_REVIEW })
        assertTrue(result.objects.none { "phone" in it.fieldIds })
    }

    @Test fun doesNotForceDistantFieldsOrConflictingRoles() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("r", FieldType.NAME, "小安", "收件人：小安"), 0, 0),
            at(field("far", FieldType.PHONE, "13800000000"), 800, 300),
            at(field("conflict", FieldType.PHONE, "13900000000"), 0, 40).copy(role = "SENDER")))
        assertTrue(result.relations.none { it.fromId == "far" })
        assertEquals(EvidenceStatus.NEEDS_REVIEW, result.relations.single { it.fromId == "conflict" }.status)
        assertEquals(setOf("r"), result.objects.single().fieldIds)
    }

    @Test fun consumesExtractorEvidenceWhenOcrOmitsLabelSpacing() = runBlocking {
        val spans = listOf(
            OcrSpan("n", "收件人小安", ImageRegion(0, 0, 150, 20), 0, "synthetic"),
            OcrSpan("p", "电话138****5678", ImageRegion(0, 40, 200, 60), 1, "synthetic"))
        val extracted = com.team.anxiang.entity.RuleEntityExtractor().extract(spans)
        val fields = (extracted as com.team.anxiang.data.Outcome.Success).value
        val result = resolver.resolve(fields)
        assertEquals("RECIPIENT", result.objects.single().type)
        assertEquals(fields.map { it.id }.toSet(), result.objects.single().fieldIds)
    }

    @Test fun handlesInlineRoleBoxAndSeparateValueBoxes() = runBlocking {
        val name = field("r", FieldType.NAME, "小安", "收件人：小安")
            .copy(regions = listOf(ImageRegion(103, 458, 375, 530)))
        val phone = field("p", FieldType.PHONE, "138****5678")
            .copy(regions = listOf(ImageRegion(299, 557, 556, 618)))
        val address = field("a", FieldType.ADDRESS, "示例路七号")
            .copy(regions = listOf(ImageRegion(309, 668, 535, 733)))
        val result = resolver.resolve(listOf(name, phone, address))
        assertEquals(setOf("r", "p", "a"), result.objects.single().fieldIds)
    }

    @Test fun groupsAmountAndTrackingUnderAnOrder() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("order", FieldType.ORDER_ID, "AX20260018"), 0, 0),
            at(field("amount", FieldType.AMOUNT, "39.00"), 0, 40),
            at(field("tracking", FieldType.TRACKING_ID, "SF00000018"), 0, 80)))
        assertEquals("ORDER", result.objects.single().type)
        assertEquals(setOf("order", "amount", "tracking"), result.objects.single().fieldIds)
    }

    @Test fun adjacentOrdersDoNotShareAmounts() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("o1", FieldType.ORDER_ID, "AX00001"), 0, 0),
            at(field("o2", FieldType.ORDER_ID, "AX00002"), 300, 0),
            at(field("a1", FieldType.AMOUNT, "10.00"), 0, 40),
            at(field("a2", FieldType.AMOUNT, "20.00"), 300, 40)))
        assertEquals(setOf(setOf("o1", "a1"), setOf("o2", "a2")), result.objects.map { it.fieldIds }.toSet())
    }

    @Test fun amountsAndContactFieldsUseCompatibleBusinessObjects() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("order", FieldType.ORDER_ID, "AX00001"), 0, 0),
            at(field("recipient", FieldType.NAME, "小安", "收件人：小安"), 300, 0),
            at(field("phone", FieldType.PHONE, "13800000000"), 0, 40),
            at(field("amount", FieldType.AMOUNT, "39.00"), 300, 40)))
        assertTrue(result.relations.none { it.fromId == "phone" || it.fromId == "amount" })
    }

    @Test fun uncertainOrderCannotConfirmAnAmountAndTrackingAloneIsNotAnOrder() = runBlocking {
        val fields = listOf(
            at(field("order", FieldType.ORDER_ID, "AX00001"), 0, 0).copy(status = EvidenceStatus.NEEDS_REVIEW),
            at(field("amount", FieldType.AMOUNT, "39.00"), 0, 40))
        val result = resolver.resolve(fields)
        assertTrue(result.objects.single().fieldIds.isEmpty())
        assertEquals(EvidenceStatus.NEEDS_REVIEW, result.relations.single { it.fromId == "amount" }.status)
        assertTrue(resolver.resolve(listOf(field("tracking", FieldType.TRACKING_ID, "SF00001"))).objects.isEmpty())
    }

    @Test fun explicitServiceLabelCreatesObjectWithoutReclassifyingTheSourceField() = runBlocking {
        val service = at(field("service", FieldType.UNKNOWN, "服务点：云朵服务站"), 0, 0)
            .copy(normalizedValue = null, status = EvidenceStatus.NEEDS_REVIEW)
        val result = resolver.resolve(listOf(service,
            at(field("phone", FieldType.PHONE, "13800000000"), 0, 40),
            at(field("address", FieldType.ADDRESS, "云朵路七号"), 0, 80)))
        assertEquals("SERVICE_POINT", result.objects.single().type)
        assertEquals(setOf("service", "phone", "address"), result.objects.single().fieldIds)
        assertEquals(FieldType.UNKNOWN, service.type)
        assertEquals(EvidenceStatus.NEEDS_REVIEW, service.status)
    }

    @Test fun serviceContactsRemainSeparateFromTheRecipient() = runBlocking {
        val result = resolver.resolve(listOf(
            at(field("service", FieldType.UNKNOWN, "门店名称：云朵书店"), 0, 0),
            at(field("recipient", FieldType.NAME, "小安", "收件人：小安"), 300, 0),
            at(field("phone", FieldType.PHONE, "13800000000"), 0, 40)))
        assertEquals(setOf("service", "phone"), result.objects.single { it.type == "SERVICE_POINT" }.fieldIds)
        assertEquals(setOf("recipient"), result.objects.single { it.type == "RECIPIENT" }.fieldIds)
    }

    @Test fun mereStoreWordsOrBarePhonesDoNotProveAServicePoint() = runBlocking {
        val result = resolver.resolve(listOf(
            field("word", FieldType.UNKNOWN, "门店经理"),
            field("question", FieldType.UNKNOWN, "这家门店：是否营业"),
            field("phone", FieldType.PHONE, "13800000000")))
        assertTrue(result.objects.isEmpty())
        assertTrue(result.relations.isEmpty())
    }

    private fun at(field: FieldEntity, left: Int, top: Int) =
        field.copy(regions = listOf(ImageRegion(left, top, left + 100, top + 20)))

    private fun field(id: String, type: FieldType, value: String, raw: String = value) = FieldEntity(
        id, raw, value, type, null, setOf("ocr:$id"), listOf(ImageRegion(0, 0, 100, 20)),
        "合成测试字段", EvidenceStatus.SUPPORTED)
}
