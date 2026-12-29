package com.team.anxiang.ui.editor

import com.team.anxiang.ui.samples.QuickSample

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.image.*
import com.team.anxiang.ocr.ChineseOcr
import com.team.anxiang.entity.RuleEntityExtractor
import com.team.anxiang.relation.RuleRelationResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import com.team.anxiang.policy.*
import com.team.anxiang.risk.RuleConstraintBuilder
import com.team.anxiang.decision.DecisionContext
import com.team.anxiang.decision.DecisionCoordinator
import com.team.anxiang.decision.DecisionResult
import com.team.anxiang.decision.InformationLossEstimator
import com.team.anxiang.review.*
import kotlinx.coroutines.ensureActive
import java.util.UUID
import com.team.anxiang.detection.*
import com.team.anxiang.sampling.*
import com.team.anxiang.render.*

class EditorModel @JvmOverloads constructor(
    app: Application,
    private val recognizer: TextRecognizer = ChineseOcr(),
    extractor: EntityExtractor = RuleEntityExtractor(),
    private val relationResolver: RelationResolver = RuleRelationResolver(),
    private val codeDetector: CodeRegionDetector = MlKitCodeRegionDetector(),
) : AndroidViewModel(app) {
    private val resolver = app.contentResolver
    var image by mutableStateOf<UprightImage?>(null)
        private set
    var items by mutableStateOf(emptyList<RedactionItem>())
        private set
    private var history = EditHistory()
    private val drafts = mutableMapOf<ShareContext, EditHistory>()
    private val initializedDrafts = mutableSetOf<ShareContext>()
    private var editingContext: ShareContext? = null
    var editRevision by mutableLongStateOf(0)
        private set
    val overrides: List<UserOverride> get() = history.current.overrides
    var gestureActive by mutableStateOf(false)
        private set
    val interactionLocked: Boolean get() = busy || exportRequest != null
    var currentReview by mutableStateOf<RiskReviewResult?>(null)
        private set
    var reviewBusy by mutableStateOf(false)
        private set
    var reviewError by mutableStateOf("")
        private set
    private var reviewJob: Job? = null
    var exportPrompt by mutableStateOf<ExportPrompt?>(null)
        private set
    var exportRequest by mutableStateOf<ExportRequest?>(null)
        private set
    var exportPreparing by mutableStateOf(false)
        private set
    private var exportAttempt = 0L
    var canUndo by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set

    var codeDetection by mutableStateOf<CodeDetection?>(null)
        private set
    var codeDetectionBusy by mutableStateOf(false)
        private set
    private var perceptionRevision = 0L
    val codes: List<CodeRegion> get() = (codeDetection as? CodeDetection.Success)?.regions.orEmpty()
    var uncoveredCodeIds by mutableStateOf<Set<String>>(emptySet())
        private set
    private var manualExclusions = ManualExclusionHistory()
    val exclusionRevision: Long get() = manualExclusions.revision
    private val recognizedExclusions = linkedSetOf<ImageRegion>()
    private var recognizedExclusionOverflow = false
    var backgroundResults by mutableStateOf<Map<String, BackgroundSampling>>(emptyMap())
        private set
    var backgroundBusy by mutableStateOf(false)
        private set
    var backgroundPicking by mutableStateOf(false)
        private set
    var backgroundSelection by mutableStateOf<ImageRegion?>(null)
        private set
    private var backgroundJob: Job? = null
    private var backgroundAttempt = 0L
    var renderedFrame by mutableStateOf<RenderedFrame?>(null)
        private set
    var renderError by mutableStateOf("")
        private set
    private var frozenExportFrame: RenderedFrame? = null
    val renderReady: Boolean get() = renderedFrame?.key == currentRenderKey() && !backgroundBusy && !gestureActive
    private fun currentRenderKey(): RenderKey? = image?.let {
        RenderKey(it.document.sessionId, editRevision, assessmentRevision, perceptionRevision,
            exclusionRevision, backgroundAttempt)
    }
    private fun codeSuggestions() = image?.let { current -> codes.map { it.suggestion(current.document.uprightSize) } }.orEmpty()

    fun toggleBackgroundPicking() {
        if (!interactionLocked && !gestureActive) backgroundPicking = !backgroundPicking
    }

    fun selectBackground(region: ImageRegion?) {
        if (interactionLocked) return
        backgroundPicking = false
        if (history.commit(items, editContext(), region)) publishDraft() else prepareBackground()
    }

    /** All official previews and exports consume this one versioned CPU render. */
    fun prepareBackground() {
        if (interactionLocked || gestureActive) return
        val current = image ?: return
        val version = exportVersion() ?: return
        val masks = items
        val exclusionVersion = exclusionRevision
        val allExcluded = recognizedExclusions.toList() + fields.flatMap { it.regions } +
            codeSuggestions().flatMap { it.regions } + masks.filter { it.enabled }.flatMap { it.regions } + manualExclusions.snapshot()
        val complete = analysisProgress.complete && codeDetection is CodeDetection.Success && !codeDetectionBusy
        val sourceFields = fields
        val sourceRelations = relations
        val overflow = manualExclusions.overflow || recognizedExclusionOverflow
        val selection = backgroundSelection
        backgroundJob?.cancel()
        invalidateExportPrompt()
        val attempt = ++backgroundAttempt
        val key = currentRenderKey() ?: return
        fun active() = attempt == backgroundAttempt && version == exportVersion() && exclusionRevision == exclusionVersion
        renderedFrame = null
        renderError = ""
        backgroundBusy = true
        backgroundJob = viewModelScope.launch {
            var output: RenderedFrame? = null
            var published = false
            try {
                val protectedTargets = if (complete) try { withContext(Dispatchers.Default) {
                    com.team.anxiang.decision.FieldCoverageResolver.resolve(sourceFields, sourceRelations,
                        current.document.uprightSize).values.flatMap { it.regions }
                } } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null } else emptyList()
                val snapshot = RenderSnapshot.create(key, current.document.uprightSize, masks,
                    allExcluded + protectedTargets.orEmpty(), complete && protectedTargets != null, overflow, selection)
                val prepared = RenderCoordinator.prepare(current, snapshot)
                output = RenderCoordinator.render(current, prepared)
                ensureActive()
                if (active()) {
                    backgroundResults = prepared.sampling
                    renderedFrame = output
                    published = true
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (active()) {
                    backgroundResults = masks.filter { it.enabled }.associate { it.id to
                        BackgroundSampling.Fallback(SamplingFallback.INSUFFICIENT_BACKGROUND) }
                    renderError = "无法生成当前预览，请重试；编辑已保留。"
                }
            } catch (_: OutOfMemoryError) {
                if (active()) renderError = "生成预览时内存不足，请使用较小图片重试。"
            } finally {
                if (!published) output?.bitmap?.recycle()
                if (active()) backgroundBusy = false
            }
        }
    }

    private fun invalidateBackground() {
        backgroundAttempt++
        backgroundJob?.cancel()
        backgroundBusy = false
        backgroundResults = emptyMap()
        renderedFrame = null
        renderError = ""
    }

    private fun retainRecognizedRegions(regions: List<ImageRegion>) {
        if (recognizedExclusionOverflow) return
        for (region in regions) {
            recognizedExclusions += region
            if (recognizedExclusions.size > 16384) { recognizedExclusionOverflow = true; break }
        }
    }

    private val fieldPipeline = FieldAnalysisPipeline(extractor, relationResolver)
    var fields by mutableStateOf<List<FieldEntity>>(emptyList())
        private set
    var relations by mutableStateOf(ResolvedRelations(emptyList(), emptyList()))
        private set
    private val policyResolver: PolicyResolver = JsonSharePolicyResolver {
        withContext(Dispatchers.IO) { app.assets.open("policies/sharing-v1.json").bufferedReader().use { it.readText() } }
    }
    var sharePolicy by mutableStateOf<SelectedSharePolicy?>(null)
        private set
    var policyContext by mutableStateOf<ShareContext?>(null)
        private set
    var policyError by mutableStateOf("")
        private set
    private var policyJob: Job? = null

    private var resolvedPolicy: VersionedPolicy? = null
    private val constraintBuilder: ConstraintBuilder = RuleConstraintBuilder()
    private var assessmentJob: Job? = null
    private var assessmentRevision = 0L
    var decisionResult by mutableStateOf<DecisionResult?>(null)
        private set
    var decisionContext by mutableStateOf<DecisionContext?>(null)
        private set
    var riskAssessment by mutableStateOf<RiskAssessment?>(null)
        private set
    var assessmentContext by mutableStateOf<ShareContext?>(null)
        private set
    var assessmentError by mutableStateOf("")
        private set

    private fun clearAssessment() {
        assessmentJob?.cancel()
        assessmentRevision++
        invalidateExportPrompt()
        invalidateBackground()
        decisionResult = null
        decisionContext = null
        riskAssessment = null
        assessmentContext = null
        assessmentError = ""
        refreshReview()
    }

    private fun refreshAssessment() {
        clearAssessment()
        prepareBackground()
        if (!analysisProgress.complete) return
        val state = ocrState as? WorkState.Finished ?: return
        if (state.outcome !is Outcome.Success) return
        val currentImage = image ?: return
        val context = policyContext ?: return
        val policy = resolvedPolicy ?: return
        val sourceFields = fields
        val sourceRelations = relations
        val revision = assessmentRevision
        val retain = sharePolicy?.profile?.preferRetain?.toSet() ?: return
        fun active() = image === currentImage && fields === sourceFields && policyContext == context &&
            resolvedPolicy === policy && assessmentRevision == revision
        assessmentJob = viewModelScope.launch {
            try {
                val (assessment, prepared, decision) = withContext(Dispatchers.Default) {
                    val risk = constraintBuilder.assess(sourceFields, sourceRelations, context, policy)
                    val prepared = DecisionContext.create(currentImage.document.uprightSize,
                        "${currentImage.document.sessionId}:$analysisRevision:$revision", policy.version,
                        sourceFields, sourceRelations)
                    val costs = InformationLossEstimator.estimate(prepared, retain)
                    val decision = DecisionCoordinator.execute(prepared, sourceFields, risk, costs)
                    Triple(risk, prepared, decision)
                }
                if (active()) {
                    riskAssessment = assessment
                    assessmentContext = context
                    decisionContext = prepared
                    decisionResult = decision
                    if (initializedDrafts.add(context) && history.current.items.all { it.id.startsWith("code:") } && history.current.overrides.isEmpty())
                        history.initialize(decision.plan.items + codeSuggestions())
                    publishDraft()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (active()) assessmentError = "风险分析或遮挡决策失败，请重试或返回手动处理；未生成自动建议。"
            }
        }
    }

    fun selectPolicy(context: ShareContext) {
        if (interactionLocked || gestureActive) return
        if (policyContext == context && sharePolicy != null && assessmentError.isEmpty()) return
        if (editingContext != context) {
            if (editingContext == null && context !in drafts) drafts[context] = history
            history = drafts.getOrPut(context) { EditHistory() }
            editingContext = context
            publishDraft()
        }
        policyJob?.cancel()
        clearAssessment()
        resolvedPolicy = null
        sharePolicy = null
        policyContext = context
        policyError = ""
        policyJob = viewModelScope.launch {
            try {
                val policy = policyResolver.resolve(context)
                val selected = JsonSharePolicyResolver.decode(policy)
                if (policyContext == context) {
                    resolvedPolicy = policy
                    sharePolicy = selected
                    refreshAssessment()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { policyError = "策略加载失败，请重新打开图片或使用手动打码。" }
        }
    }

    private var ocrJob: Job? = null
    private var analysisRevision = 0L
    var analysisProgress by mutableStateOf(TextAnalysisProgress())
        private set
    var analysisError by mutableStateOf("")
        private set
    var ocrState by mutableStateOf<WorkState<List<OcrSpan>>>(WorkState.Idle)
        private set

    fun recognizeText() {
        val current = image ?: return
        if (interactionLocked || gestureActive || ocrState == WorkState.Loading) return
        clearAssessment()
        val revision = ++analysisRevision
        analysisError = ""
        analysisProgress = TextAnalysisProgress(ocr = StepStatus.RUNNING)
        fields = emptyList()
        relations = ResolvedRelations(emptyList(), emptyList())
        ocrState = WorkState.Loading
        ocrJob = viewModelScope.launch {
            fun active() = image === current && analysisRevision == revision
            try {
                codeDetectionBusy = true
                perceptionRevision++
                invalidateExportPrompt()
                invalidateBackground()
                val detected = try { codeDetector.detect(current) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { CodeDetection.Failure("码区域检测失败，请人工检查。") }
                ensureActive()
                if (!active()) return@launch
                codeDetection = if (detected is CodeDetection.Success)
                    CodeDetection.Success(retainCodeIdentities(codes, detected.regions)) else detected
                codeDetectionBusy = false
                perceptionRevision++
                retainRecognizedRegions(codeSuggestions().flatMap { it.regions })
                val newCodes = codeSuggestions().filter { suggestion -> items.none { it.id == suggestion.id } }
                // First analysis adds suggestions without inventing user operations. Re-analysis
                // preserves all explicit edits; missing candidates are appended as an undoable edit.
                if (newCodes.isNotEmpty()) {
                    if (items.isEmpty() && overrides.isEmpty()) history.initialize(newCodes)
                    else history.commit(items + newCodes, editContext())
                }
                publishDraft()
                val outcome = recognizer.recognize(current)
                if (!active()) return@launch
                if (outcome is Outcome.Failure) {
                    analysisProgress = TextAnalysisProgress(ocr = StepStatus.FAILED)
                    analysisError = "文字识别失败，可重试或返回手动处理。"
                    ocrState = WorkState.Finished(outcome)
                    return@launch
                }
                val spans = (outcome as Outcome.Success).value
                retainRecognizedRegions(spans.map { it.region })
                analysisProgress = TextAnalysisProgress(ocr = StepStatus.SUCCESS)
                val result = fieldPipeline.analyze(spans) { step, status ->
                    if (active()) analysisProgress = when (step) {
                        FieldAnalysisStep.EXTRACTION -> analysisProgress.copy(extraction = status)
                        FieldAnalysisStep.RELATIONS -> analysisProgress.copy(relations = status)
                    }
                }
                if (!active()) return@launch
                when (result) {
                    is FieldAnalysisResult.Success -> {
                        fields = result.fields
                        relations = result.relations
                        retainRecognizedRegions(fields.flatMap { it.regions })
                        invalidateBackground()
                        ocrState = WorkState.Finished(outcome)
                        refreshAssessment()
                    }
                    is FieldAnalysisResult.Failure -> {
                        analysisError = if (result.step == FieldAnalysisStep.EXTRACTION)
                            "字段提取失败，未生成自动建议；可重试或手动处理。"
                        else "字段关系分析失败，未生成自动建议；可重试或手动处理。"
                        // Legacy UI state represents the full text workflow. Per-step state is above.
                        ocrState = WorkState.Finished(Outcome.Failure(ProcessingError.EXTRACT))
                    }
                }
            } catch (cancelled: CancellationException) {
                if (active()) {
                    codeDetectionBusy = false
                    if (analysisProgress.ocr == StepStatus.RUNNING)
                        analysisProgress = analysisProgress.copy(ocr = StepStatus.CANCELLED)
                    ocrState = WorkState.Idle
                }
                throw cancelled
            } catch (_: Exception) {
                if (active()) {
                    analysisProgress = TextAnalysisProgress(ocr = StepStatus.FAILED)
                    analysisError = "文字分析失败，可重试或返回手动处理。"
                    ocrState = WorkState.Finished(Outcome.Failure(ProcessingError.OCR))
                }
            } finally {
                if (active()) prepareBackground()
            }
        }
    }

    var canRedo by mutableStateOf(false)
        private set
    var lastSaved by mutableStateOf<Uri?>(null)
        private set
    val records = mutableStateListOf<Uri>()

    fun dismissSaved() { lastSaved = null }

    private fun reset(next: UprightImage?) {
        analysisRevision++
        ocrJob?.cancel()
        policyJob?.cancel()
        clearAssessment()
        resolvedPolicy = null
        sharePolicy = null
        policyContext = null
        policyError = ""
        ocrState = WorkState.Idle
        analysisProgress = TextAnalysisProgress()
        analysisError = ""
        codeDetection = null
        codeDetectionBusy = false
        perceptionRevision++
        uncoveredCodeIds = emptySet()
        manualExclusions = ManualExclusionHistory()
        recognizedExclusions.clear()
        recognizedExclusionOverflow = false
        invalidateBackground()
        backgroundSelection = null
        backgroundPicking = false
        fields = emptyList()
        relations = ResolvedRelations(emptyList(), emptyList())
        image = next
        items = emptyList()
        history = EditHistory()
        drafts.clear()
        initializedDrafts.clear()
        editingContext = null
        editRevision++
        gestureActive = false
        invalidateExportPrompt()
        refreshReview()
        canRedo = false
        canUndo = false
        lastSaved = null
        message = ""
        frozenExportFrame = null
        prepareBackground()
    }

    fun close() { if (!interactionLocked) reset(null) }

    internal fun openSample(sample: QuickSample) {
        if (!interactionLocked) reset(sample.image())
    }

    fun open(uri: Uri) {
        if (interactionLocked) return
        busy = true
        message = "正在读取图片…"
        viewModelScope.launch {
            try {
                when (val result = LocalNormalizer(resolver).normalize(uri)) {
                    is Outcome.Success -> {
                        reset(result.value)
                    }
                    is Outcome.Failure -> message = when (result.error) {
                        ProcessingError.UNSUPPORTED_FORMAT -> "请选择 JPEG 或 PNG 图片"
                        ProcessingError.NORMALIZE -> "图片过大，请选择较小的图片"
                        else -> "无法读取这张图片，请重新选择"
                    }
                }
            } finally { busy = false; prepareBackground() }
        }
    }

    private fun editContext() = editingContext ?: ShareContext(null, null, null, ContextSource.UNKNOWN, "manual-v1")

    private fun publishDraft() {
        items = history.current.items
        backgroundSelection = history.current.backgroundSelection
        invalidateBackground()
        canUndo = history.canUndo
        canRedo = history.canRedo
        editRevision++
        invalidateExportPrompt()
        message = ""
        refreshReview()
        prepareBackground()
    }

    fun edit(next: List<RedactionItem>) {
        if (interactionLocked || next == items) return
        if (next.size > 4096 || next.sumOf { it.regions.size.toLong() } > 4096) {
            message = "遮挡框数量过多，请减少后重试。"
            return
        }
        // Old and new geometry remains sensitive even after moving, deleting or undoing.
        // Keeping automatic geometry too is conservative and also covers caller-created edits
        // that have not yet set userModified. Toggling a mask never shrinks the sampling union.
        manualExclusions.record((items + next).flatMap { it.regions })
        if (history.commit(next, editContext())) publishDraft()
    }

    fun toggleMasks(ids: Set<String>, enabled: Boolean) {
        edit(items.map { if (it.id in ids && it.enabled != enabled) it.copy(enabled = enabled, userModified = true) else it })
    }

    fun removeMask(id: String) {
        val item = items.firstOrNull { it.id == id } ?: return
        if (item.source == RedactionSource.MANUAL) edit(items.filterNot { it.id == id })
        else toggleMasks(setOf(id), false)
    }

    fun restoreSuggestions() {
        val suggestion = decisionResult ?: return
        edit(suggestion.plan.items + codeSuggestions())
    }

    fun undo() { if (!interactionLocked && !gestureActive && history.undo()) publishDraft() }
    fun redo() { if (!interactionLocked && !gestureActive && history.redo()) publishDraft() }

    fun updateGestureActive(active: Boolean) {
        val wasActive = gestureActive
        gestureActive = active
        if (active) invalidateExportPrompt()
        else if (wasActive && !renderReady) prepareBackground()
    }

    private fun invalidateExportPrompt() {
        exportAttempt++
        exportPrompt = null
        exportPreparing = false
    }

    private fun exportVersion(): ExportVersion? = image?.let {
        ExportVersion(it.document.sessionId, editRevision, assessmentRevision, perceptionRevision)
    }

    private fun refreshReview() {
        reviewJob?.cancel()
        currentReview = null
        reviewError = ""
        reviewBusy = false
        val context = decisionContext
        val assessment = riskAssessment
        val current = image ?: return
        val codeSnapshot = codes
        val version = exportVersion() ?: return
        val masks = items
        reviewBusy = true
        reviewJob = viewModelScope.launch {
            try {
                val (result, missingCodes) = withContext(Dispatchers.Default) {
                    val result = if (context != null && assessment != null)
                        RiskReviewEngine { ensureActive() }.review(context, assessment, masks, version.editRevision) else null
                    result to CodeProtectionReview.uncovered(codeSnapshot, current.document.uprightSize, masks) { ensureActive() }
                }
                if (exportVersion() == version && decisionContext === context) {
                    currentReview = result
                    uncoveredCodeIds = missingCodes
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (exportVersion() == version) reviewError = "风险复核失败，请人工核对当前方案。"
            } finally {
                if (exportVersion() == version) reviewBusy = false
            }
        }
    }

    val reviewSummary: String get() = when {
        gestureActive -> "当前方案：正在调整，放手后复核"
        reviewBusy -> "当前方案：正在复核…"
        reviewError.isNotEmpty() -> "当前方案：复核失败，请人工核对"
        codeDetectionBusy || codeDetection is CodeDetection.Failure -> "当前方案：码区域检测未完成，请人工检查"
        uncoveredCodeIds.isNotEmpty() -> "当前方案：仍有 ${uncoveredCodeIds.size} 个码候选区域未完整遮挡"
        currentReview == null -> "当前方案：仅按所选区域处理，尚未完成隐私分析"
        currentReview!!.unsatisfiedEvidenceIds.isNotEmpty() -> "当前方案：仍有 ${currentReview!!.unsatisfiedEvidenceIds.size} 项保护要求未满足"
        else -> "当前方案：已建模保护要求全部满足"
    }

    val reviewDetails: List<String> get() {
        val assessment = riskAssessment ?: return emptyList()
        val result = currentReview ?: return emptyList()
        val details = assessment.evidence.filter { it.id in result.unsatisfiedEvidenceIds }.take(4).map { it.basis }.toMutableList()
        if (result.unsatisfiedEvidenceIds.size > 4) details += "另有 ${result.unsatisfiedEvidenceIds.size - 4} 项，请查看保护要求。"
        val pending = assessment.evidence.count { it.status == EvidenceStatus.NEEDS_REVIEW }
        if (pending > 0) details += "另有 $pending 项信息待确认；满足约束不代表绝对安全。"
        return details
    }

    /** Independently rechecks the exact current version before opening the system picker. */
    fun requestExport() {
        if (interactionLocked || gestureActive || exportPreparing) return
        if (!renderReady && !backgroundBusy) prepareBackground()
        val version = exportVersion() ?: return
        val context = decisionContext
        val assessment = riskAssessment
        val masks = items
        val codeSnapshot = codes
        val codeState = codeDetection
        val detectingCodes = codeDetectionBusy
        val current = image ?: return
        val attempt = ++exportAttempt
        exportPrompt = null
        exportPreparing = true
        viewModelScope.launch {
            backgroundJob?.join()
            if (attempt != exportAttempt || exportVersion() != version || gestureActive) return@launch
            val frame = renderedFrame?.takeIf { renderReady } ?: run {
                exportPreparing = false
                message = renderError.ifEmpty { "当前预览尚未就绪，请重试保存。" }
                return@launch
            }
            var failed = false
            val review = try {
                if (context != null && assessment != null) withContext(Dispatchers.Default) {
                    RiskReviewEngine { ensureActive() }.review(context, assessment, masks, version.editRevision)
                } else null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true; null }
            if (attempt != exportAttempt || exportVersion() != version || gestureActive) return@launch
            var codeReviewFailed = false
            val missingCodes = try { withContext(Dispatchers.Default) {
                CodeProtectionReview.uncovered(codeSnapshot, current.document.uprightSize, masks) { ensureActive() }
            } } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { codeReviewFailed = true; emptySet() }
            if (attempt != exportAttempt || exportVersion() != version || gestureActive) return@launch
            exportPreparing = false
            val warnings = ExportReview.warnings(masks, assessment, review, failed) + buildList {
                if (codeState !is CodeDetection.Success || detectingCodes) add("码区域检测尚未成功完成，请人工检查二维码和条形码。")
                if (codeReviewFailed) add("码区域覆盖复核失败，请人工检查当前遮挡。")
                if (missingCodes.isNotEmpty()) add("有 ${missingCodes.size} 个码候选区域未完整遮挡，可能仍可被扫描，请确认。")
            }
            val id = UUID.randomUUID().toString()
            if (warnings.isEmpty()) {
                frozenExportFrame = frame
                exportRequest = ExportRequest(id, version, masks, frame.key)
            } else exportPrompt = ExportPrompt(id, version, warnings, frame.key)
        }
    }

    fun dismissExportPrompt() { invalidateExportPrompt() }

    fun confirmExport(id: String) {
        val prompt = exportPrompt ?: return
        if (prompt.id != id || exportVersion() != prompt.version || interactionLocked || gestureActive) return
        val frame = renderedFrame?.takeIf { renderReady && it.key == prompt.renderKey } ?: return
        exportPrompt = null
        frozenExportFrame = frame
        exportRequest = ExportRequest(prompt.id, prompt.version, items, frame.key)
    }

    /** Only a matching, single-use system-picker request is allowed to write. */
    fun completeExport(id: String, file: Uri?) {
        val request = exportRequest ?: return
        if (request.id != id) return
        val current = image
        val frame = frozenExportFrame
        if (file == null) { exportRequest = null; frozenExportFrame = null; return }
        if (current == null || exportVersion() != request.version || frame == null || frame.key != request.renderKey ||
            file.toString() == current.document.sourceUri) {
            exportRequest = null
            frozenExportFrame = null
            message = "图片或分析已更新，未写入文件，请重新保存；不能覆盖原图。"
            return
        }
        busy = true
        exportRequest = null
        frozenExportFrame = null
        saveFrozen(frame, file)
    }

    private fun saveFrozen(frame: RenderedFrame, file: Uri) {
        message = "正在保存…"
        viewModelScope.launch {
            try {
                val saved = DocumentDestination(resolver, file).save(frame.bitmap, ImageFormat.PNG)
                if (saved is Outcome.Success) {
                    records.add(0, saved.value)
                    lastSaved = saved.value
                }
                message = if (saved is Outcome.Success) "已保存 PNG 副本到所选文件夹"
                    else "保存失败，遮挡框已保留，可重新保存"
            } finally { busy = false }
        }
    }
}
