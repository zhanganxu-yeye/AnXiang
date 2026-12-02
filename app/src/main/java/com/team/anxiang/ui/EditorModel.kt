package com.team.anxiang.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.team.anxiang.data.*
import com.team.anxiang.data.model.*
import com.team.anxiang.image.*
import kotlinx.coroutines.launch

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

    private val redoStack = ArrayDeque<List<RedactionItem>>()
    var canRedo by mutableStateOf(false)
        private set
    var lastSaved by mutableStateOf<Uri?>(null)
        private set
    val records = mutableStateListOf<Uri>()

    fun dismissSaved() { lastSaved = null }

    private fun reset(next: UprightImage?) {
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

    fun save(folder: Uri) {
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
                        FolderDestination(resolver, folder).save(rendered.value, ImageFormat.PNG)
                    } finally { rendered.value.recycle() }
                }
                if (saved is Outcome.Success) {
                    records.add(0, saved.value)
                    lastSaved = saved.value
                }
                message = if (saved is Outcome.Success) "已保存 PNG 副本到所选文件夹" else "保存失败，遮挡框已保留，可重新保存"
            } finally { busy = false }
        }
    }
}
