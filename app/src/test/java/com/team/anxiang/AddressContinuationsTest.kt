package com.team.anxiang

import com.team.anxiang.data.model.*
import com.team.anxiang.relation.RuleRelationResolver
import com.team.anxiang.ui.screens.Scene
import com.team.anxiang.ui.screens.demoMasks
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AddressContinuationsTest {
    private val resolver = RuleRelationResolver()

    @Test fun consecutiveLinesKeepTheirRegionsAndInheritTheRecipient() = runBlocking {
        val fields = listOf(
            field("name", FieldType.NAME, "收件人：小安", 0, 0),
            field("address", FieldType.ADDRESS, "云朵市云朵路七号", 0, 40),
            field("line2", FieldType.UNKNOWN, "云朵小区三栋", 0, 80),
            field("line3", FieldType.UNKNOWN, "一单元201室", 0, 120))
        val result = resolver.resolve(fields)
        val links = result.relations.filter { it.type == RuleRelationResolver.CONTINUES_ADDRESS }
        assertEquals(setOf("line2", "line3"), links.map { it.fromId }.toSet())
        assertTrue(links.all { it.toId == "address" && it.status == EvidenceStatus.SUPPORTED })
        assertEquals(fields.map { it.id }.toSet(), result.objects.single().fieldIds)
        assertEquals(result, resolver.resolve(fields.reversed()))
        assertEquals(FieldType.UNKNOWN, fields[2].type)
        assertEquals(listOf(ImageRegion(0, 80, 100, 100)), fields[2].regions)
    }

    @Test fun continuationNeverCrossesIntoTheOtherColumn() = runBlocking {
        val fields = listOf(field("a", FieldType.ADDRESS, "云朵路七号", 0, 0),
            field("b", FieldType.ADDRESS, "星光路八号", 300, 0),
            field("next", FieldType.UNKNOWN, "三栋201室", 300, 40))
        val link = resolver.resolve(fields).relations.single { it.type == RuleRelationResolver.CONTINUES_ADDRESS }
        assertEquals("b", link.toId)
        assertEquals(EvidenceStatus.SUPPORTED, link.status)
    }

    @Test fun anInterveningFieldBreaksContinuation() = runBlocking {
        val result = resolver.resolve(listOf(field("a", FieldType.ADDRESS, "云朵路七号", 0, 0),
            field("note", FieldType.UNKNOWN, "备注", 0, 30),
            field("next", FieldType.UNKNOWN, "三栋201室", 0, 60)))
        assertTrue(result.relations.none { it.type == RuleRelationResolver.CONTINUES_ADDRESS })
    }

    @Test fun farFragmentsAndOrderTitlesAreNotAddressContinuations() = runBlocking {
        val result = resolver.resolve(listOf(field("a", FieldType.ADDRESS, "云朵路七号", 0, 0),
            field("title", FieldType.UNKNOWN, "订单详情", 0, 40),
            field("far", FieldType.UNKNOWN, "三栋201室", 300, 120)))
        assertTrue(result.relations.none { it.type == RuleRelationResolver.CONTINUES_ADDRESS })
    }

    @Test fun tiedOrPartlyUnmatchedFragmentsRemainForReview() = runBlocking {
        val tied = resolver.resolve(listOf(field("a", FieldType.ADDRESS, "云朵路七号", 0, 0),
            field("b", FieldType.ADDRESS, "星光路八号", 20, 0),
            field("next", FieldType.UNKNOWN, "三栋201室", 10, 40)))
        val links = tied.relations.filter { it.type == RuleRelationResolver.CONTINUES_ADDRESS }
        assertEquals(2, links.size)
        assertTrue(links.all { it.status == EvidenceStatus.NEEDS_REVIEW })
        val partial = resolver.resolve(listOf(field("a", FieldType.ADDRESS, "云朵路七号", 0, 0),
            field("next", FieldType.UNKNOWN, "三栋201室", 0, 40).copy(regions = listOf(
                ImageRegion(0, 40, 100, 60), ImageRegion(400, 40, 500, 60)))))
        assertEquals(EvidenceStatus.NEEDS_REVIEW,
            partial.relations.single { it.type == RuleRelationResolver.CONTINUES_ADDRESS }.status)
    }

    @Test fun masksIncludeEveryConfirmedLineAndOnlyConfirmedLines() = runBlocking {
        val fields = listOf(field("a", FieldType.ADDRESS, "云朵路七号", 0, 0),
            field("next", FieldType.UNKNOWN, "三栋201室", 0, 40))
        val relations = resolver.resolve(fields)
        val masks = demoMasks(fields, Scene.PUBLIC_SOCIAL, relations)
        assertEquals(fields.flatMap { it.regions }.toSet(), masks.flatMap { it.regions }.toSet())
        assertTrue(masks.all { it.entityIds == setOf("a", "next") })
        val review = relations.copy(relations = relations.relations.map { it.copy(status = EvidenceStatus.NEEDS_REVIEW) })
        assertEquals(fields[0].regions, demoMasks(fields, Scene.PUBLIC_SOCIAL, review).flatMap { it.regions })
        assertTrue(demoMasks(fields, Scene.FAMILY, relations).isEmpty())
    }

    private fun field(id: String, type: FieldType, text: String, left: Int, top: Int) = FieldEntity(
        id, text, if (type == FieldType.UNKNOWN) null else text, type, null, setOf("ocr:$id"),
        listOf(ImageRegion(left, top, left + 100, top + 20)), "合成字段",
        if (type == FieldType.UNKNOWN) EvidenceStatus.NEEDS_REVIEW else EvidenceStatus.SUPPORTED)
}
