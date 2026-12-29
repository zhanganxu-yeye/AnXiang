package com.team.anxiang

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.team.anxiang.data.Outcome
import com.team.anxiang.data.model.FieldType
import com.team.anxiang.entity.RuleEntityExtractor
import com.team.anxiang.ocr.ChineseOcr
import com.team.anxiang.relation.RuleRelationResolver
import com.team.anxiang.ui.samples.QuickSample
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RelationSampleTest {
    @Test fun multilineSampleIncludesAllAddressLinesInTheRenderedMasks() = runBlocking {
        val image = QuickSample.MULTILINE.image()
        try {
            val spans = (ChineseOcr().recognize(image) as Outcome.Success).value
            val fields = (RuleEntityExtractor().extract(spans) as Outcome.Success).value
            val result = RuleRelationResolver().resolve(fields)
            val links = result.relations.filter {
                it.type == RuleRelationResolver.CONTINUES_ADDRESS && it.status == com.team.anxiang.data.model.EvidenceStatus.SUPPORTED
            }
            assertTrue("Synthetic multiline coordinates: " + fields.map { it.type to it.regions }, links.isNotEmpty())
            val recipient = result.objects.single { it.type == RuleRelationResolver.RECIPIENT }
            assertTrue(recipient.fieldIds.containsAll(links.map { it.fromId }))
            val masks = com.team.anxiang.ui.screens.demoMasks(fields, com.team.anxiang.ui.screens.Scene.PUBLIC_SOCIAL, result)
            val lines = fields.filter { field -> links.any { it.fromId == field.id || it.toId == field.id } }
            assertTrue(masks.flatMap { it.regions }.containsAll(lines.flatMap { it.regions }))
            val output = (com.team.anxiang.image.SolidRenderer.render(image, masks) as Outcome.Success).value
            try {
                for (mask in masks) for (region in mask.regions) {
                    assertEquals(mask.colorArgb, output.getPixel(region.left, region.top))
                    assertEquals(mask.colorArgb, output.getPixel(region.right - 1, region.bottom - 1))
                    assertEquals(mask.colorArgb, output.getPixel((region.left + region.right) / 2, (region.top + region.bottom) / 2))
                }
            } finally { output.recycle() }
        } finally { image.bitmap.recycle() }
    }

    @Test fun serviceSampleGroupsOnlyThePicturedContacts() = runBlocking {
        val image = QuickSample.SERVICE.image()
        try {
            val spans = (ChineseOcr().recognize(image) as Outcome.Success).value
            val fields = (RuleEntityExtractor().extract(spans) as Outcome.Success).value
            val result = RuleRelationResolver().resolve(fields)
            val service = result.objects.single { it.type == RuleRelationResolver.SERVICE_POINT }
            val contacts = fields.filter { it.type in setOf(FieldType.PHONE, FieldType.ADDRESS) }
            assertEquals(2, contacts.size)
            assertTrue(service.fieldIds.containsAll(contacts.map { it.id }))
            assertTrue(result.relations.all { it.type in setOf(RuleRelationResolver.BELONGS_TO, RuleRelationResolver.SAME_VALUE) })
        } finally { image.bitmap.recycle() }
    }

    @Test fun orderSampleGroupsNumberAndAmount() = runBlocking {
        val image = QuickSample.ORDER.image()
        try {
            val spans = (ChineseOcr().recognize(image) as Outcome.Success).value
            val fields = (RuleEntityExtractor().extract(spans) as Outcome.Success).value
            val result = RuleRelationResolver().resolve(fields)
            val order = result.objects.single { it.type == RuleRelationResolver.ORDER }
            val orderFields = fields.filter { it.type in setOf(FieldType.ORDER_ID, FieldType.AMOUNT) }
            assertEquals(2, orderFields.size)
            assertTrue("Synthetic order coordinates: " + orderFields.map { it.type to it.regions },
                order.fieldIds.containsAll(orderFields.map { it.id }))
        } finally { image.bitmap.recycle() }
    }

    @Test fun parcelSampleGroupsTheRecipientsContactFields() = runBlocking {
        val image = QuickSample.PARCEL.image()
        try {
            val spans = (ChineseOcr().recognize(image) as Outcome.Success).value
            val fields = (RuleEntityExtractor().extract(spans) as Outcome.Success).value
            val result = RuleRelationResolver().resolve(fields)
            val recipient = result.objects.single { it.type == RuleRelationResolver.RECIPIENT }
            val contacts = fields.filter { it.type in setOf(FieldType.NAME, FieldType.PHONE, FieldType.ADDRESS) }
            assertEquals(3, contacts.size)
            assertTrue("Synthetic sample coordinates: " + contacts.map { it.type to it.regions },
                recipient.fieldIds.containsAll(contacts.map { it.id }))
        } finally { image.bitmap.recycle() }
    }
}
