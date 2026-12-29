package com.team.anxiang

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.team.anxiang.data.Outcome
import com.team.anxiang.data.model.FieldType
import com.team.anxiang.decision.*
import com.team.anxiang.entity.RuleEntityExtractor
import com.team.anxiang.image.SolidRenderer
import com.team.anxiang.ocr.ChineseOcr
import com.team.anxiang.policy.JsonSharePolicyResolver
import com.team.anxiang.relation.RuleRelationResolver
import com.team.anxiang.review.RiskReviewEngine
import com.team.anxiang.risk.RuleConstraintBuilder
import com.team.anxiang.ui.preview.conservativeRiskMasks
import com.team.anxiang.ui.samples.QuickSample
import com.team.anxiang.ui.screens.Scene
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DecisionPipelineDeviceTest {
    @Test fun actualOcrCombinationChoosesLessThanConservativePreview() = runBlocking {
        val image = QuickSample.PROFILE.image()
        try {
            val spans = (ChineseOcr().recognize(image) as Outcome.Success).value
            val fields = (RuleEntityExtractor().extract(spans) as Outcome.Success).value
            val relations = RuleRelationResolver().resolve(fields)
            val scene = Scene.MOMENTS.context
            val resolver = JsonSharePolicyResolver {
                ApplicationProvider.getApplicationContext<Application>().assets.open("policies/sharing-v1.json")
                    .bufferedReader().use { it.readText() }
            }
            val policy = resolver.resolve(scene)
            val risk = RuleConstraintBuilder().assess(fields, relations, scene, policy)
            val context = DecisionContext.create(image.document.uprightSize, "profile-device", policy.version, fields, relations)
            val costs = InformationLossEstimator.estimate(context, JsonSharePolicyResolver.decode(policy).profile.preferRetain)
            val result = DecisionCoordinator.execute(context, fields, risk, costs)
            assertTrue(RiskReviewEngine().review(context, risk, result.plan.items, 0).allConstraintsSatisfied)
            val combo = risk.constraints.single { it.alternatives.size > 1 }
            assertEquals(1, combo.alternatives.count { it in result.explanation.selectedFieldIds })
            val conservativeIds = conservativeRiskMasks(fields, relations, risk).flatMap { it.entityIds }.toSet()
            assertTrue(result.explanation.selectedFieldIds.size < conservativeIds.size)
            assertTrue(result.explanation.totalLoss < conservativeIds.sumOf { costs.getValue(it).toLong() })
            assertTrue(result.plan.items.all { it.regions.size == 1 && !it.reason.isNullOrBlank() })
        } finally { image.bitmap.recycle() }
    }

    @Test fun actualMultilinePlanCoversExpandedAddressAndRendersNewPixels() = runBlocking {
        val image = QuickSample.MULTILINE.image()
        try {
            val fields = (RuleEntityExtractor().extract((ChineseOcr().recognize(image) as Outcome.Success).value) as Outcome.Success).value
            val relations = RuleRelationResolver().resolve(fields)
            val scene = Scene.MOMENTS.context
            val resolver = JsonSharePolicyResolver {
                ApplicationProvider.getApplicationContext<Application>().assets.open("policies/sharing-v1.json")
                    .bufferedReader().use { it.readText() }
            }
            val policy = resolver.resolve(scene)
            val risk = RuleConstraintBuilder().assess(fields, relations, scene, policy)
            val context = DecisionContext.create(image.document.uprightSize, "address-device", policy.version, fields, relations)
            val result = DecisionCoordinator.execute(context, fields, risk,
                InformationLossEstimator.estimate(context, emptySet()))
            val address = fields.single { it.type == FieldType.ADDRESS }
            val target = context.targetsByFieldId.getValue(address.id)
            assertTrue(target.entityIds.size > 1)
            assertTrue(RiskReviewEngine().review(context, risk, result.plan.items, 0).allConstraintsSatisfied)
            val before = image.bitmap.getPixel(target.regions.first().left, target.regions.first().top)
            val rendered = (SolidRenderer.render(image, result.plan.items) as Outcome.Success).value
            try {
                for (region in target.regions) for ((x, y) in listOf(region.left to region.top,
                    region.right - 1 to region.bottom - 1, (region.left + region.right) / 2 to (region.top + region.bottom) / 2)) {
                    val item = result.plan.items.last { mask -> mask.regions.any {
                        x in it.left until it.right && y in it.top until it.bottom } }
                    assertEquals(item.colorArgb, rendered.getPixel(x, y))
                }
                assertEquals(before, image.bitmap.getPixel(target.regions.first().left, target.regions.first().top))
            } finally { rendered.recycle() }
        } finally { image.bitmap.recycle() }
    }
}
