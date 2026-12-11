package com.suixuan.app.ui.rounds

import com.suixuan.app.data.DrawRound
import com.suixuan.app.data.DrawRoundRepository
import com.suixuan.app.data.RoundConflictException
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.TemplateRef
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoundControllerTest {
    private val template = TemplateRef("template", 1, "讨论顺序")
    private val initial = DrawRound("round-a", template,
        listOf(ChoiceItem("a", "第一组"), ChoiceItem("b", "第二组"), ChoiceItem("c", "第三组")), emptyList(), 1)

    @Test fun rapidClicksAndSaveRetryUseExactlyOneRandomResult() = runTest {
        val store = FakeRepository(initial)
        var calls = 0
        var state = RoundUiState()
        val controller = RoundController(store, DrawEngine { calls++; 0 }, backgroundScope) { state = it }
        controller.load()
        runCurrent()

        controller.draw()
        controller.draw()
        runCurrent()
        assertTrue(state.pending)
        assertEquals(emptyList<String>(), state.session?.pickedIds)
        controller.draw()
        controller.retry()
        controller.retry()
        runCurrent()

        assertEquals(1, calls)
        assertEquals(2, store.requests.size)
        assertEquals(store.requests[0], store.requests[1])
        assertEquals(listOf("a"), state.session?.pickedIds)
        assertFalse(state.pending)
    }

    @Test fun lateObservationCannotUndoTheCommittedRoundOrItsReplacement() = runTest {
        val store = FakeRepository(initial).also { it.failOnce = false }
        var state = RoundUiState()
        val controller = RoundController(store, DrawEngine { 0 }, backgroundScope) { state = it }
        controller.load()
        runCurrent()
        controller.draw()
        runCurrent()
        val old = requireNotNull(state.session)
        controller.restart(old.id, old.revision)
        runCurrent()
        assertEquals("round-b", state.session?.id)
        store.snapshots.value = old
        runCurrent()
        assertEquals("round-b", state.session?.id)
        assertEquals(3, state.session?.remaining?.size)
    }

    @Test fun revisionConflictRequiresAnotherExplicitDraw() = runTest {
        val store = FakeRepository(initial).also { it.conflict = true }
        var calls = 0
        var state = RoundUiState()
        val controller = RoundController(store, DrawEngine { calls++; 0 }, backgroundScope) { state = it }
        controller.load()
        runCurrent()
        controller.draw()
        runCurrent()
        assertFalse(state.pending)
        assertTrue(state.error.orEmpty().contains("已更新"))
        assertFalse(state.editable)
        controller.draw()
        controller.retry()
        runCurrent()
        assertTrue(state.editable)
        assertEquals(1, calls)
        assertEquals(1, store.requests.size)
    }

    private class FakeRepository(initial: DrawRound) : DrawRoundRepository {
        val snapshots = MutableStateFlow<DrawRound?>(initial)
        private var latest = initial
        var failOnce = true
        var conflict = false
        val requests = mutableListOf<DrawResult>()

        override fun observeRound() = snapshots
        override suspend fun startRound(templateId: String, templateRevision: Long,
            expectedRoundId: String?, expectedRoundRevision: Long?): DrawRound = error("Unused by this test")

        override suspend fun restartRound(id: String, expectedRevision: Long): DrawRound {
            latest = latest.copy(id = "round-b", pickedIds = emptyList(), revision = latest.revision + 1)
            return latest
        }

        override suspend fun commitRoundDraw(roundId: String, expectedRevision: Long, result: DrawResult): DrawRound {
            requests += result
            if (conflict) throw RoundConflictException()
            if (failOnce) {
                failOnce = false
                throw IOException("Synthetic save failure")
            }
            latest = latest.copy(pickedIds = latest.pickedIds + requireNotNull(result.selectedItemId),
                revision = latest.revision + 1)
            return latest
        }
    }
}
