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

class EditorModel(app: Application) : AndroidViewModel(app) {
    private val resolver = app.contentResolver
    var image by mutableStateOf<UprightImage?>(null)
        private set
    var items by mutableStateOf(emptyList<RedactionItem>())
        private set
    private val history = ArrayDeque<List<RedactionItem>>()
    var canUndo by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set

    private val recognizer: TextRecognizer = ChineseOcr()
    private val extractor: EntityExtractor = RuleEntityExtractor()
    var fields by mutableStateOf<List<FieldEntity>>(emptyList())
        private set
    private val relationResolver: RelationResolver = RuleRelationResolver()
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
    var riskAssessment by mutableStateOf<RiskAssessment?>(null)
        private set
    var assessmentContext by mutableStateOf<ShareContext?>(null)
        private set
    var assessmentError by mutableStateOf("")
        private set

    private fun clearAssessment() {
        assessmentJob?.cancel()
        riskAssessment = null
        assessmentContext = null
        assessmentError = ""
    }

    private fun refreshAssessment() {
        clearAssessment()
        val state = ocrState as? WorkState.Finished ?: return
        if (state.outcome !is Outcome.Success) return
        val currentImage = image ?: return
        val context = policyContext ?: return
        val policy = resolvedPolicy ?: return
        val sourceFields = fields
        val sourceRelations = relations
        assessmentJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    constraintBuilder.assess(sourceFields, sourceRelations, context, policy)
                }
                if (image === currentImage && fields === sourceFields && policyContext == context && resolvedPolicy === policy) {
                    riskAssessment = result
                    assessmentContext = context
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { assessmentError = "风险分析失败，请返回手动处理；未生成自动建议。" }
        }
    }

    fun selectPolicy(context: ShareContext) {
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
    var ocrState by mutableStateOf<WorkState<List<OcrSpan>>>(WorkState.Idle)
        private set

    fun recognizeText() {
        val current = image ?: return
        if (busy || ocrState == WorkState.Loading) return
        clearAssessment()
        fields = emptyList()
        relations = ResolvedRelations(emptyList(), emptyList())
        ocrState = WorkState.Loading
        ocrJob = viewModelScope.launch {
            val outcome = recognizer.recognize(current)
            val extracted = if (outcome is Outcome.Success) {
                withContext(Dispatchers.Default) { extractor.extract(outcome.value) }
            } else null
            val nextFields = (extracted as? Outcome.Success)?.value.orEmpty()
            val nextRelations = withContext(Dispatchers.Default) { relationResolver.resolve(nextFields) }
            if (image === current) {
                fields = nextFields
                relations = nextRelations
                ocrState = WorkState.Finished(outcome)
                refreshAssessment()
            }
        }
    }

    private val redoStack = ArrayDeque<List<RedactionItem>>()
    var canRedo by mutableStateOf(false)
        private set
    var lastSaved by mutableStateOf<Uri?>(null)
        private set
    val records = mutableStateListOf<Uri>()

    fun dismissSaved() { lastSaved = null }

    private fun reset(next: UprightImage?) {
        ocrJob?.cancel()
        policyJob?.cancel()
        clearAssessment()
        resolvedPolicy = null
        sharePolicy = null
        policyContext = null
        policyError = ""
        ocrState = WorkState.Idle
        fields = emptyList()
        relations = ResolvedRelations(emptyList(), emptyList())
        image = next
        items = emptyList()
        history.clear()
        redoStack.clear()
        canRedo = false
        canUndo = false
        lastSaved = null
        message = ""
    }

    fun close() { if (!busy) reset(null) }

    internal fun openSample(sample: QuickSample) {
        if (!busy) reset(sample.image())
    }

    fun open(uri: Uri) {
        if (busy) return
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
            } finally { busy = false }
        }
    }

    fun edit(next: List<RedactionItem>) {
        if (busy || next == items) return
        if (history.size == 40) history.removeFirst()
        history.addLast(items)
        redoStack.clear()
        canRedo = false
        items = next
        canUndo = true
        message = ""
    }

    fun undo() {
        if (busy || history.isEmpty()) return
        redoStack.addLast(items)
        canRedo = true
        items = history.removeLast()
        canUndo = history.isNotEmpty()
        message = ""
    }

    fun redo() {
        if (busy || redoStack.isEmpty()) return
        history.addLast(items)
        items = redoStack.removeLast()
        canRedo = redoStack.isNotEmpty()
        canUndo = true
        message = ""
    }

    fun save(file: Uri) {
        val current = image ?: return
        if (busy) return
        val masks = items
        busy = true
        message = "正在保存…"
        viewModelScope.launch {
            try {
                val rendered = SolidRenderer.render(current, masks)
                val saved = when (rendered) {
                    is Outcome.Failure -> rendered
                    is Outcome.Success -> try {
                        DocumentDestination(resolver, file).save(rendered.value, ImageFormat.PNG)
                    } finally { rendered.value.recycle() }
                }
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
