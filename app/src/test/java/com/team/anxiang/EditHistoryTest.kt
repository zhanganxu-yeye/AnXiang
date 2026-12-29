package com.team.anxiang

import com.team.anxiang.data.model.*
import com.team.anxiang.review.EditHistory
import org.junit.Assert.*
import org.junit.Test

class EditHistoryTest {
    private val context = ShareContext("微信", "亲友", "私聊", ContextSource.STRUCTURED, "v1")
    private fun item(id: String = "mask", enabled: Boolean = true, seed: Long? = 12L) =
        RedactionItem(id, listOf(ImageRegion(10, 10, 20, 20)), enabled = enabled, renderSeed = seed)

    @Test fun initializationIsNotAUserEditAndNoopDoesNotConsumeHistory() {
        val history = EditHistory()
        history.initialize(listOf(item()))
        assertTrue(history.current.overrides.isEmpty())
        assertFalse(history.canUndo)
        assertFalse(history.commit(listOf(item()), context))
        assertFalse(history.canUndo)
    }

    @Test fun togglesKeepFullSnapshotAndUndoRedoRestoreOperationCursor() {
        val history = EditHistory()
        history.initialize(listOf(item()))
        history.commit(listOf(item(enabled = false)), context)
        assertEquals(EditOperation.KEEP, history.current.overrides.single().operation)
        assertTrue(history.current.overrides.single().after.isEmpty())
        assertEquals(context, history.current.overrides.single().context)
        history.undo()
        assertTrue(history.current.items.single().enabled)
        assertEquals(12L, history.current.items.single().renderSeed)
        assertTrue(history.current.overrides.isEmpty())
        history.redo()
        assertFalse(history.current.items.single().enabled)
        assertEquals(1, history.current.overrides.size)
    }

    @Test fun moveAndResizePreserveSeedsAndRecordActualGeometry() {
        val history = EditHistory()
        history.initialize(listOf(item()))
        val moved = item().copy(regions = listOf(ImageRegion(30, 30, 40, 40)), userModified = true)
        history.commit(listOf(moved), context)
        assertEquals(EditOperation.MOVE, history.current.overrides.last().operation)
        val resized = moved.copy(regions = listOf(ImageRegion(30, 30, 50, 45)))
        history.commit(listOf(resized), context)
        assertEquals(EditOperation.RESIZE, history.current.overrides.last().operation)
        assertEquals(moved.regions, history.current.overrides.last().before)
        assertEquals(resized.regions, history.current.overrides.last().after)
        assertEquals(12L, history.current.items.single().renderSeed)
        history.undo()
        assertEquals(moved, history.current.items.single())
        history.redo()
        assertEquals(resized, history.current.items.single())
    }

    @Test fun newlyDrawnRegionGetsOneSeedRestoredOnRedo() {
        var seeds = 100L
        val history = EditHistory(nextSeed = { ++seeds })
        history.commit(listOf(item(seed = null)), context)
        assertEquals(101L, history.current.items.single().renderSeed)
        assertEquals(EditOperation.HIDE, history.current.overrides.single().operation)
        history.undo()
        assertTrue(history.current.items.isEmpty())
        history.redo()
        assertEquals(101L, history.current.items.single().renderSeed)
        assertEquals(101L, seeds)
    }

    @Test fun aNewBranchDropsRedoButDoesNotReuseSequenceNumbers() {
        val history = EditHistory()
        history.initialize(listOf(item()))
        history.commit(listOf(item(enabled = false)), context)
        val abandoned = history.current.overrides.last().sequence
        history.undo()
        history.commit(listOf(item().copy(regions = listOf(ImageRegion(30, 30, 40, 40)))), context)
        assertFalse(history.canRedo)
        assertTrue(history.current.overrides.last().sequence > abandoned)
    }

    @Test fun fortyStepLimitAndSeparateContextHistoriesAreIndependent() {
        val first = EditHistory()
        val second = EditHistory()
        first.initialize(listOf(item()))
        repeat(45) { i -> first.commit(listOf(item().copy(regions = listOf(ImageRegion(i + 1, 0, i + 11, 10)))), context) }
        var count = 0
        while (first.undo()) count++
        assertEquals(40, count)
        assertTrue(second.current.items.isEmpty())
        assertFalse(second.canUndo)
    }

    @Test fun groupToggleIsOneUndoStepAndDeletedItemCanBeRestored() {
        val history = EditHistory()
        history.initialize(listOf(item("a"), item("b")))
        history.commit(history.current.items.map { it.copy(enabled = false) }, context)
        assertEquals(2, history.current.overrides.size)
        history.undo()
        assertTrue(history.current.items.all { it.enabled })
        assertFalse(history.canUndo)
        history.commit(emptyList(), context)
        assertEquals(setOf(EditOperation.KEEP), history.current.overrides.map { it.operation }.toSet())
        history.undo()
        assertEquals(2, history.current.items.size)
    }

    @Test fun callerMutationCannotChangeHistorySnapshot() {
        val regions = mutableListOf(ImageRegion(10, 10, 20, 20))
        val items = mutableListOf(item().copy(regions = regions))
        val history = EditHistory()
        history.commit(items, context)
        regions.clear()
        items.clear()
        assertEquals(listOf(ImageRegion(10, 10, 20, 20)), history.current.items.single().regions)
        assertEquals(listOf(ImageRegion(10, 10, 20, 20)), history.current.overrides.single().after)
    }
}
