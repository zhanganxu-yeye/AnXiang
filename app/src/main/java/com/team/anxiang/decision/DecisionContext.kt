package com.team.anxiang.decision

import com.team.anxiang.data.ResolvedRelations
import com.team.anxiang.data.model.FieldEntity
import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.PixelSize
import com.team.anxiang.data.model.Relation
import java.util.Collections

data class DecisionConfig(
    val maxFields: Int = 512,
    val maxConstraints: Int = 4096,
    val maxRegions: Int = 4096,
    val paddingFraction: Double = 0.12,
    val minPadding: Int = 2,
    val maxPadding: Int = 12,
    val searchTimeMillis: Long = 200,
    val maxSearchNodes: Long = 100_000,
    val maxExactVariables: Int = 28,
    val maxSubsetComparisons: Int = 20_000,
) {
    init {
        require(maxFields > 0 && maxConstraints > 0 && maxRegions > 0)
        require(paddingFraction.isFinite() && paddingFraction in 0.0..1.0)
        require(minPadding >= 0 && maxPadding >= minPadding)
        require(searchTimeMillis in 0..60_000 && maxSearchNodes >= 0)
        require(maxExactVariables in 0..28 && maxSubsetComparisons >= 0)
    }
}

data class FieldCoverageTarget(
    val fieldId: String,
    val entityIds: Set<String>,
    val regions: List<ImageRegion>,
)

/** Constructed once per analysis. Geometry is shared by cost, assembly and review. */
class DecisionContext private constructor(
    val imageSize: PixelSize,
    val analysisKey: String,
    val policyVersion: String,
    val config: DecisionConfig,
    val targetsByFieldId: Map<String, FieldCoverageTarget>,
    internal val fields: List<FieldEntity>,
    internal val relations: List<Relation>,
) {
    companion object {
        fun create(
            imageSize: PixelSize,
            analysisKey: String,
            policyVersion: String,
            fields: List<FieldEntity>,
            relations: ResolvedRelations,
            config: DecisionConfig = DecisionConfig(),
        ): DecisionContext {
            require(analysisKey.isNotBlank() && policyVersion.isNotBlank())
            val snapshot = fields.map { it.copy(
                sourceSpanIds = Collections.unmodifiableSet(it.sourceSpanIds.toSet()),
                regions = Collections.unmodifiableList(it.regions.toList()),
            ) }
            val targets = FieldCoverageResolver.resolve(snapshot, relations, imageSize, config)
            return DecisionContext(imageSize, analysisKey, policyVersion, config,
                Collections.unmodifiableMap(targets), Collections.unmodifiableList(snapshot),
                Collections.unmodifiableList(relations.relations.toList()))
        }
    }
}
