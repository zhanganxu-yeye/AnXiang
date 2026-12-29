package com.team.anxiang.decision

import com.team.anxiang.data.model.FieldType
import com.team.anxiang.review.RectangleCoverage

object InformationLossEstimator {
    fun estimate(context: DecisionContext, preferRetain: Set<FieldType>): Map<String, Double> {
        val imageArea = context.imageSize.width.toLong() * context.imageSize.height
        return context.fields.sortedBy { it.id }.associate { field ->
            val base = when (field.type) {
                FieldType.NAME, FieldType.PHONE, FieldType.EMAIL, FieldType.ADDRESS, FieldType.UNKNOWN -> 100L
                FieldType.REGION -> 140L
                FieldType.ORDER_ID, FieldType.TRACKING_ID -> 180L
                FieldType.AMOUNT -> 300L
            }
            val area = RectangleCoverage.unionArea(context.targetsByFieldId.getValue(field.id).regions)
            // Floating conversion before multiplication avoids Long overflow on synthetic huge images.
            val penalty = kotlin.math.floor(1000.0 * area / imageArea + 0.5).toLong().coerceAtMost(200)
            field.id to (base * (if (field.type in preferRetain) 3 else 1) + penalty).toDouble()
        }
    }
}
