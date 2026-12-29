package com.team.anxiang

import com.team.anxiang.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FieldAnalysisPipelineTest {
    @Test fun successfulEmptyResultStillCompletesBothSteps() = runBlocking {
        val events = mutableListOf<Pair<FieldAnalysisStep, StepStatus>>()
        val pipeline = FieldAnalysisPipeline(EntityExtractor { Outcome.Success(emptyList()) },
            RelationResolver { ResolvedRelations(emptyList(), emptyList()) }, Dispatchers.Unconfined)
        val result = pipeline.analyze(emptyList()) { step, status -> events += step to status }
        assertTrue(result is FieldAnalysisResult.Success)
        assertEquals(listOf(FieldAnalysisStep.EXTRACTION to StepStatus.RUNNING,
            FieldAnalysisStep.EXTRACTION to StepStatus.SUCCESS,
            FieldAnalysisStep.RELATIONS to StepStatus.RUNNING,
            FieldAnalysisStep.RELATIONS to StepStatus.SUCCESS), events)
    }

    @Test fun extractionFailureNeverCallsRelations() = runBlocking {
        var called = false
        val pipeline = FieldAnalysisPipeline(EntityExtractor { Outcome.Failure(ProcessingError.EXTRACT) },
            RelationResolver { called = true; error("Must not run") }, Dispatchers.Unconfined)
        assertEquals(FieldAnalysisResult.Failure(FieldAnalysisStep.EXTRACTION), pipeline.analyze(emptyList()))
        assertFalse(called)
    }

    @Test fun extractionExceptionNeverBecomesEmptySuccess() = runBlocking {
        val pipeline = FieldAnalysisPipeline(EntityExtractor { error("Synthetic extraction failure") },
            RelationResolver { error("Must not run") }, Dispatchers.Unconfined)
        assertEquals(FieldAnalysisResult.Failure(FieldAnalysisStep.EXTRACTION), pipeline.analyze(emptyList()))
    }

    @Test fun relationFailureEndsWithFailedProgress() = runBlocking {
        val events = mutableListOf<Pair<FieldAnalysisStep, StepStatus>>()
        val pipeline = FieldAnalysisPipeline(EntityExtractor { Outcome.Success(emptyList()) },
            RelationResolver { error("Synthetic relation failure") }, Dispatchers.Unconfined)
        assertEquals(FieldAnalysisResult.Failure(FieldAnalysisStep.RELATIONS),
            pipeline.analyze(emptyList()) { step, status -> events += step to status })
        assertEquals(FieldAnalysisStep.RELATIONS to StepStatus.FAILED, events.last())
    }

    @Test fun cancellationPropagatesInsteadOfBecomingFailure() = runBlocking {
        val events = mutableListOf<StepStatus>()
        val pipeline = FieldAnalysisPipeline(EntityExtractor { throw CancellationException("Synthetic cancel") },
            RelationResolver { error("Must not run") }, Dispatchers.Unconfined)
        try {
            pipeline.analyze(emptyList()) { _, status -> events += status }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            assertEquals(StepStatus.CANCELLED, events.last())
        }
    }

    @Test fun readyRequiresSuccessFromEveryTextStep() {
        assertFalse(TextAnalysisProgress().complete)
        assertFalse(TextAnalysisProgress(StepStatus.SUCCESS, StepStatus.FAILED, StepStatus.IDLE).complete)
        assertTrue(TextAnalysisProgress(StepStatus.SUCCESS, StepStatus.SUCCESS, StepStatus.SUCCESS).complete)
    }
}
