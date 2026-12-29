package com.team.anxiang

import com.team.anxiang.data.ResolvedRelations
import com.team.anxiang.data.model.*
import com.team.anxiang.ui.details.relationDetail
import org.junit.Assert.*
import org.junit.Test

class RelationDetailsTest {
    @Test fun candidatesAreNotDisplayedAsConfirmedOwnership() {
        val field = field("p", 0)
        val result = ResolvedRelations(listOf(BusinessObject("r", "RECIPIENT", emptySet())),
            listOf(Relation("p", "r", "BELONGS_TO", "冲突", EvidenceStatus.NEEDS_REVIEW)))
        val detail = relationDetail(field, listOf(field), result)
        assertEquals("归属待确认：收件人", detail.ownership)
        assertEquals(listOf("候选依据：冲突"), detail.reasons)
    }

    @Test fun repeatedPositionCountFollowsTheWholeComponent() {
        val fields = listOf(field("a", 0), field("b", 40), field("c", 80))
        val result = ResolvedRelations(emptyList(), listOf(
            Relation("a", "b", "SAME_VALUE", "完整值重复", EvidenceStatus.SUPPORTED),
            Relation("a", "c", "SAME_VALUE", "完整值重复", EvidenceStatus.SUPPORTED)))
        assertEquals(3, relationDetail(fields[1], fields, result).repeatedRegions)
        assertEquals("归属：暂无充分依据", relationDetail(fields[1], fields, result).ownership)
    }

    @Test fun reviewOnlyRepetitionDoesNotClaimAnExactMatch() {
        val fields = listOf(field("a", 0), field("b", 40))
        val result = ResolvedRelations(emptyList(), listOf(
            Relation("a", "b", "SAME_VALUE", "候选", EvidenceStatus.NEEDS_REVIEW)))
        assertEquals(1, relationDetail(fields[0], fields, result).repeatedRegions)
    }

    private fun field(id: String, top: Int) = FieldEntity(id, "示例", "示例", FieldType.NAME,
        null, setOf("ocr:$id"), listOf(ImageRegion(0, top, 100, top + 20)), "合成字段", EvidenceStatus.SUPPORTED)
}
