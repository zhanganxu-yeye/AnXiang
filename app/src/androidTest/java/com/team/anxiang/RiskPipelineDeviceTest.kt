package com.team.anxiang

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.team.anxiang.data.Outcome
import com.team.anxiang.data.model.*
import com.team.anxiang.entity.RuleEntityExtractor
import com.team.anxiang.ocr.ChineseOcr
import com.team.anxiang.policy.JsonSharePolicyResolver
import com.team.anxiang.relation.RuleRelationResolver
import com.team.anxiang.risk.RuleConstraintBuilder
import com.team.anxiang.ui.samples.QuickSample
import com.team.anxiang.ui.screens.Scene
import com.team.anxiang.ui.preview.conservativeRiskMasks
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RiskPipelineDeviceTest {
    private fun resolver() = JsonSharePolicyResolver {
        ApplicationProvider.getApplicationContext<Application>().assets.open("policies/sharing-v1.json").bufferedReader().use { it.readText() }
    }
    @Test fun combinationSampleProducesTraceableNameRegionAndPhoneRequirements() = runBlocking {
        val image = QuickSample.PROFILE.image()
        try {
            val spans = (ChineseOcr().recognize(image) as Outcome.Success).value
            val fields = (RuleEntityExtractor().extract(spans) as Outcome.Success).value
            val relations = RuleRelationResolver().resolve(fields)
            val context = Scene.MOMENTS.context
            val policy = resolver().resolve(context)
            val risk = RuleConstraintBuilder().assess(fields, relations, context, policy)
            val combination = risk.evidence.single { it.type == "COMBINATION" }
            assertEquals(setOf(FieldType.NAME, FieldType.REGION), fields.filter { it.id in combination.entityIds }.map { it.type }.toSet())
            assertEquals(2, combination.relations.size)
            assertEquals(combination.entityIds, risk.constraints.single { it.evidenceId == combination.id }.alternatives)
            assertEquals(1, risk.evidence.count { it.type == "MUST_HIDE" })
            assertTrue(risk.evidence.all { it.policyVersion == context.policyVersion && it.entityIds.all { id -> fields.any { field -> field.id == id } } })
            val selected = conservativeRiskMasks(fields, relations, risk).flatMap { it.entityIds }.toSet()
            assertTrue(selected.containsAll(combination.entityIds))
            val familyContext = Scene.FAMILY.context
            val family = RuleConstraintBuilder().assess(fields, relations, familyContext, resolver().resolve(familyContext))
            assertTrue(family.evidence.none { it.type == "COMBINATION" })
        } finally { image.bitmap.recycle() }
    }
    @Test fun multilineRiskAndConservativePreviewKeepAllAddressRegions() = runBlocking {
        val image = QuickSample.MULTILINE.image()
        try {
            val spans = (ChineseOcr().recognize(image) as Outcome.Success).value
            val fields = (RuleEntityExtractor().extract(spans) as Outcome.Success).value
            val relations = RuleRelationResolver().resolve(fields)
            val context = Scene.MOMENTS.context
            val risk = RuleConstraintBuilder().assess(fields, relations, context, resolver().resolve(context))
            val addressId = fields.single { it.type == FieldType.ADDRESS }.id
            val source = risk.evidence.single { it.type == "MUST_HIDE" && addressId in it.entityIds }
            assertTrue(source.entityIds.size > 1)
            assertEquals(setOf(addressId), risk.constraints.single { it.evidenceId == source.id }.alternatives)
            val masks = conservativeRiskMasks(fields, relations, risk)
            assertTrue(masks.flatMap { it.regions }.containsAll(fields.filter { it.id in source.entityIds }.flatMap { it.regions }))
        } finally { image.bitmap.recycle() }
    }
}
