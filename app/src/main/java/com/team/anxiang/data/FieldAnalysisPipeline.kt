package com.team.anxiang.data

import com.team.anxiang.data.model.FieldEntity
import com.team.anxiang.data.model.OcrSpan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class StepStatus { IDLE, RUNNING, SUCCESS, FAILED, CANCELLED }

data class TextAnalysisProgress(
    val ocr: StepStatus = StepStatus.IDLE,
    val extraction: StepStatus = StepStatus.IDLE,
    val relations: StepStatus = StepStatus.IDLE,
) {
    val complete: Boolean get() = ocr == StepStatus.SUCCESS &&
        extraction == StepStatus.SUCCESS && relations == StepStatus.SUCCESS
}

enum class FieldAnalysisStep { EXTRACTION, RELATIONS }

sealed interface FieldAnalysisResult {
    data class Success(val fields: List<FieldEntity>, val relations: ResolvedRelations) : FieldAnalysisResult
    data class Failure(val step: FieldAnalysisStep) : FieldAnalysisResult
}

/** Successful empty extraction is valid; failures never continue as an empty success. */
class FieldAnalysisPipeline(
    private val extractor: EntityExtractor,
    private val relationResolver: RelationResolver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    suspend fun analyze(
        spans: List<OcrSpan>,
        onProgress: (FieldAnalysisStep, StepStatus) -> Unit = { _, _ -> },
    ): FieldAnalysisResult {
        var step = FieldAnalysisStep.EXTRACTION
        return try {
            onProgress(step, StepStatus.RUNNING)
            val extracted = withContext(dispatcher) {
                val result = extractor.extract(spans)
                ensureActive()
                result
            }
            if (extracted is Outcome.Failure) {
                onProgress(step, StepStatus.FAILED)
                return FieldAnalysisResult.Failure(step)
            }
            val fields = (extracted as Outcome.Success).value
            onProgress(step, StepStatus.SUCCESS)
            step = FieldAnalysisStep.RELATIONS
            onProgress(step, StepStatus.RUNNING)
            val resolved = withContext(dispatcher) {
                val result = relationResolver.resolve(fields)
                ensureActive()
                result
            }
            onProgress(step, StepStatus.SUCCESS)
            FieldAnalysisResult.Success(fields, resolved)
        } catch (cancelled: CancellationException) {
            onProgress(step, StepStatus.CANCELLED)
            throw cancelled
        } catch (_: Exception) {
            onProgress(step, StepStatus.FAILED)
            FieldAnalysisResult.Failure(step)
        }
    }
}
