package com.team.anxiang.review

import com.team.anxiang.data.model.EditOperation
import com.team.anxiang.data.model.ImageRegion
import com.team.anxiang.data.model.RedactionItem
import com.team.anxiang.data.model.ShareContext
import com.team.anxiang.data.model.UserOverride
import java.util.Collections
import kotlin.random.Random

data class EditSnapshot(val items: List<RedactionItem>, val overrides: List<UserOverride>,
    val backgroundSelection: ImageRegion? = null)

/** Stores effective operations on the current branch; undo/redo restore their cursor and seeds. */
class EditHistory(private val limit: Int = 40, private val nextSeed: () -> Long = { Random.Default.nextLong() }) {
    init { require(limit > 0) }
    private val undo = ArrayDeque<EditSnapshot>()
    private val redo = ArrayDeque<EditSnapshot>()
    private var sequence = 0L
    var current = EditSnapshot(emptyList(), emptyList())
        private set
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun initialize(items: List<RedactionItem>) {
        current = EditSnapshot(freeze(items), emptyList())
        undo.clear()
        redo.clear()
    }

    fun commit(items: List<RedactionItem>, context: ShareContext,
        backgroundSelection: ImageRegion? = current.backgroundSelection): Boolean {
        require(items.map { it.id }.distinct().size == items.size) { "Duplicate mask IDs" }
        require(items.all { it.regions.size == 1 }) { "Editor masks must have one region each" }
        if (items == current.items && backgroundSelection == current.backgroundSelection) return false
        val previous = current.items.associateBy { it.id }
        val next = freeze(items.map { item ->
            if (item.renderSeed == null && previous[item.id]?.renderSeed != null)
                item.copy(renderSeed = previous.getValue(item.id).renderSeed) else item
        })
        if (next == current.items && backgroundSelection == current.backgroundSelection) return false
        val byId = next.associateBy { it.id }
        val changes = mutableListOf<UserOverride>()
        for (id in (previous.keys + byId.keys).sorted()) {
            val before = previous[id]
            val after = byId[id]
            if (before == after) continue
            val oldRegions = before?.takeIf { it.enabled }?.regions.orEmpty()
            val newRegions = after?.takeIf { it.enabled }?.regions.orEmpty()
            if (oldRegions.isEmpty() && newRegions.isEmpty()) continue
            val operation = when {
                newRegions.isEmpty() -> EditOperation.KEEP
                oldRegions.isEmpty() -> EditOperation.HIDE
                oldRegions != newRegions -> {
                    val a = oldRegions.single()
                    val b = newRegions.single()
                    if (a.right - a.left == b.right - b.left && a.bottom - a.top == b.bottom - b.top)
                        EditOperation.MOVE else EditOperation.RESIZE
                }
                else -> EditOperation.HIDE
            }
            changes += UserOverride(id, (before?.entityIds.orEmpty() + after?.entityIds.orEmpty()).toSet(),
                oldRegions.toList(), newRegions.toList(), operation, context, ++sequence)
        }
        if (undo.size == limit) undo.removeFirst()
        undo.addLast(current)
        redo.clear()
        current = EditSnapshot(next, Collections.unmodifiableList(current.overrides + changes), backgroundSelection)
        return true
    }

    fun undo(): Boolean {
        if (undo.isEmpty()) return false
        redo.addLast(current)
        current = undo.removeLast()
        return true
    }

    fun redo(): Boolean {
        if (redo.isEmpty()) return false
        if (undo.size == limit) undo.removeFirst()
        undo.addLast(current)
        current = redo.removeLast()
        return true
    }

    private fun freeze(items: List<RedactionItem>): List<RedactionItem> = Collections.unmodifiableList(items.map {
        it.copy(regions = Collections.unmodifiableList(it.regions.toList()),
            entityIds = Collections.unmodifiableSet(it.entityIds.toSet()), renderSeed = it.renderSeed ?: nextSeed())
    })
}
