package com.suixuan.app.ui

import com.suixuan.app.data.DecisionRepository
import com.suixuan.app.data.DecisionTemplate
import com.suixuan.app.data.DraftState
import com.suixuan.app.data.HistoryCursor
import com.suixuan.app.data.HistoryOverview
import com.suixuan.app.data.HistoryPage
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.data.TemplateDraftResult
import com.suixuan.app.data.ToolConfiguration
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.RandomSource
import com.suixuan.app.domain.ToolType
import com.suixuan.app.ui.history.HistoryUiState
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryPagingControllerTest {
    private lateinit var dispatcher: TestDispatcher
    private lateinit var controllerScope: CoroutineScope

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        controllerScope = CoroutineScope(SupervisorJob() + dispatcher)
    }

    @After
    fun tearDown() {
        controllerScope.cancel()
    }

    @Test
    fun firstScreenRequestsOnlyThirtyRecordsThroughPagingPort() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(120, 120))
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()

        assertEquals(listOf(PageRequest(null, null, 30)), repository.requests)
        assertEquals(30, harness.state.items.size)
        assertEquals((120L downTo 91L).toList(), harness.state.items.map { it.sequence })
        assertEquals(120, harness.state.totalCount)
        assertEquals(120, harness.state.filteredCount)
        assertFalse(harness.state.loading)
        assertEquals(HistoryCursor(null, 120, 91), harness.state.nextCursor)
        assertEquals(listOf(HistoryOverview(120, 120)), harness.overviews)
    }

    @Test
    fun rapidLoadMoreClicksStartOnlyOneSecondPageRequest() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(65, 65))
        val gate = CompletableDeferred<Unit>()
        repository.pageHandler = { request ->
            if (request.cursor == null) firstPage(65, 65) else {
                gate.await()
                page(rows(35L downTo 6L), null, 65, 65, hasMore = true)
            }
        }
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()

        harness.controller.loadMore()
        harness.controller.loadMore()
        harness.controller.loadMore()
        assertTrue(harness.state.loadingMore)
        assertEquals(1, repository.requests.size)
        runCurrent()
        assertEquals(2, repository.requests.size)
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(2, repository.requests.size)
        assertEquals(60, harness.state.items.size)
        assertEquals(60, harness.state.items.map { it.sequence }.toSet().size)
        assertFalse(harness.state.loadingMore)
    }

    @Test
    fun secondPageFailureKeepsRowsAndCursorAndRetriesExactlyTheFailedRequest() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(50, 50))
        var fail = true
        repository.pageHandler = { request ->
            if (request.cursor == null) firstPage(50, 50) else {
                if (fail) throw IOException("Injected second page failure")
                page(rows(20L downTo 1L), null, 50, 50)
            }
        }
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()
        val originalRows = harness.state.items
        val originalCursor = harness.state.nextCursor

        harness.controller.loadMore()
        advanceUntilIdle()
        assertEquals(originalRows, harness.state.items)
        assertEquals(originalCursor, harness.state.nextCursor)
        assertTrue(harness.state.error != null)
        assertFalse(harness.state.loadingMore)
        harness.controller.loadMore()
        advanceUntilIdle()
        assertEquals(2, repository.requests.size)

        fail = false
        harness.controller.retry()
        advanceUntilIdle()
        assertEquals(repository.requests[1], repository.requests[2])
        assertEquals(50, harness.state.items.size)
        assertEquals((50L downTo 1L).toList(), harness.state.items.map { it.sequence })
        assertNull(harness.state.nextCursor)
        assertNull(harness.state.error)
    }

    @Test
    fun filterChangeRejectsAnOldResponseEvenWhenItsRepositoryWorkIgnoresCancellation() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(60, 60))
        val oldGate = CompletableDeferred<Unit>()
        val coinRows = (59L downTo 4L step 5).map { record(it, ToolType.COIN) }
        repository.pageHandler = { request ->
            if (request.tool == null) {
                withContext(NonCancellable) { oldGate.await() }
                firstPage(60, 60)
            } else page(coinRows, ToolType.COIN, 60, 60, filtered = coinRows.size)
        }
        val harness = Harness(repository)
        harness.controller.start()
        runCurrent()
        assertEquals(1, repository.requests.size)

        harness.controller.selectFilter(ToolType.COIN)
        advanceUntilIdle()
        assertEquals(coinRows, harness.state.items)
        oldGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(ToolType.COIN, harness.state.filter)
        assertEquals(coinRows, harness.state.items)
        assertEquals(coinRows.size, harness.state.filteredCount)
        assertNull(harness.state.nextCursor)
        assertNull(harness.state.error)
    }

    @Test
    fun countOrMaximumChangeInvalidatesOldPagesAndReloadsOnlyTheNewFirstPage() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(60, 60))
        val oldGate = CompletableDeferred<Unit>()
        repository.pageHandler = { request ->
            if (request.cursor != null) {
                withContext(NonCancellable) { oldGate.await() }
                page(rows(30L downTo 1L), null, 60, 60)
            } else {
                val overview = repository.overview.value
                firstPage(requireNotNull(overview.latestSequence).toInt(), overview.totalCount)
            }
        }
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()
        harness.controller.loadMore()
        runCurrent()

        repository.overview.value = HistoryOverview(61, 61)
        advanceUntilIdle()
        assertEquals((61L downTo 32L).toList(), harness.state.items.map { it.sequence })
        repository.overview.value = HistoryOverview(61, 62) // Capacity trim can keep COUNT unchanged.
        advanceUntilIdle()
        val newestRows = harness.state.items
        assertEquals((62L downTo 33L).toList(), newestRows.map { it.sequence })
        assertEquals(61, harness.state.totalCount)

        oldGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(newestRows, harness.state.items)
        assertEquals(listOf(null, HistoryCursor(null, 60, 31), null, null), repository.requests.map { it.cursor })
        assertEquals(HistoryCursor(null, 62, 33), harness.state.nextCursor)
    }

    @Test
    fun pauseAndSuccessfulClearPreventAnOldPageFromResurrectingDeletedRows() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(60, 60))
        val oldGate = CompletableDeferred<Unit>()
        repository.pageHandler = { request ->
            if (request.cursor != null) {
                withContext(NonCancellable) { oldGate.await() }
                page(rows(30L downTo 1L), null, 60, 60)
            } else if (repository.overview.value.totalCount == 0) {
                HistoryPage(emptyList(), null, 0, 0, null)
            } else firstPage(60, 60)
        }
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()
        harness.controller.loadMore()
        runCurrent()

        harness.controller.pauseForClear()
        harness.controller.loadMore()
        repository.overview.value = HistoryOverview()
        advanceUntilIdle()
        assertEquals(2, repository.requests.size)
        harness.controller.resumeAfterClear(success = true)
        advanceUntilIdle()
        assertTrue(harness.state.items.isEmpty())
        assertEquals(0, harness.state.totalCount)

        oldGate.complete(Unit)
        advanceUntilIdle()
        assertTrue(harness.state.items.isEmpty())
        assertNull(harness.state.nextCursor)
        assertNull(harness.state.error)
        assertEquals(3, repository.requests.size)
    }

    @Test
    fun emptyOrFinishedPageCannotIssueRepeatedLoadMoreRequests() = runTest(dispatcher) {
        val repository = repository(HistoryOverview())
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()

        repeat(12) { harness.controller.loadMore() }
        advanceUntilIdle()
        assertEquals(1, repository.requests.size)
        assertTrue(harness.state.items.isEmpty())
        assertNull(harness.state.nextCursor)
        assertFalse(harness.state.loading)

        repository.overview.value = HistoryOverview(2, 2)
        advanceUntilIdle()
        assertEquals(2, harness.state.items.size)
        repeat(12) { harness.controller.loadMore() }
        advanceUntilIdle()
        assertEquals(2, repository.requests.size)
        assertNull(harness.state.nextCursor)
    }

    @Test
    fun failedOverviewSubscriptionCanBeRetriedAndContinuesObservingChanges() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(45, 45)).apply { failOverviewOnce = true }
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()
        assertFalse(harness.state.loading)
        assertTrue(harness.state.error != null)
        assertTrue(repository.requests.isEmpty())

        harness.controller.retry()
        advanceUntilIdle()
        assertEquals(2, repository.overviewSubscriptions)
        assertEquals(30, harness.state.items.size)
        assertNull(harness.state.error)
        repository.overview.value = HistoryOverview(46, 46)
        advanceUntilIdle()
        assertEquals(46L, harness.state.items.first().sequence)
        assertEquals(2, repository.requests.size)
        assertEquals(listOf(HistoryOverview(45, 45), HistoryOverview(46, 46)), harness.overviews)
    }

    @Test
    fun selectingFilterAfterOverviewFailureResubscribesAndLeavesLoadMoreUsable() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(65, 65)).apply { failOverviewOnce = true }
        repository.pageHandler = { request ->
            if (request.cursor == null) firstPage(65, 65, ToolType.COIN) else {
                page(rows(35L downTo 6L, ToolType.COIN), ToolType.COIN, 65, 65, hasMore = true)
            }
        }
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()
        assertTrue(harness.state.error != null)
        assertTrue(repository.requests.isEmpty())

        harness.controller.selectFilter(ToolType.COIN)
        advanceUntilIdle()

        assertEquals(2, repository.overviewSubscriptions)
        assertEquals(ToolType.COIN, harness.state.filter)
        assertEquals(30, harness.state.items.size)
        assertEquals(listOf(PageRequest(ToolType.COIN, null, 30)), repository.requests)
        assertNull(harness.state.error)

        harness.controller.loadMore()
        advanceUntilIdle()
        assertEquals(2, repository.requests.size)
        assertEquals(HistoryCursor(ToolType.COIN, 65, 36), repository.requests.last().cursor)
        assertEquals(60, harness.state.items.size)
        assertTrue(harness.state.items.all { it.result.request.tool == ToolType.COIN })
        assertFalse(harness.state.loadingMore)
        assertNull(harness.state.error)
    }

    @Test
    fun firstPageFailureRetriesWithoutRestartingOverviewOrPretendingSuccess() = runTest(dispatcher) {
        val repository = repository(HistoryOverview(35, 35))
        var fail = true
        repository.pageHandler = {
            if (fail) throw IOException("Injected first page failure")
            firstPage(35, 35)
        }
        val harness = Harness(repository)
        harness.controller.start()
        advanceUntilIdle()
        assertTrue(harness.state.items.isEmpty())
        assertTrue(harness.state.error != null)
        assertFalse(harness.state.loading)

        fail = false
        harness.controller.retry()
        advanceUntilIdle()
        assertEquals(1, repository.overviewSubscriptions)
        assertEquals(listOf(PageRequest(null, null, 30), PageRequest(null, null, 30)), repository.requests)
        assertEquals(30, harness.state.items.size)
        assertNull(harness.state.error)
    }

    private inner class Harness(repository: DecisionRepository, filter: ToolType? = null) {
        var state = HistoryUiState(filter = filter)
        val overviews = mutableListOf<HistoryOverview>()
        val controller = HistoryPagingController(repository, controllerScope, filter,
            changed = { state = it }, overviewChanged = { overviews += it })
    }

    private fun repository(initial: HistoryOverview): FakeRepository = FakeRepository(initial).apply {
        pageHandler = { request ->
            val latest = overview.value.latestSequence?.toInt() ?: 0
            firstPage(latest, overview.value.totalCount, request.tool)
        }
    }

    private fun firstPage(top: Int, total: Int, tool: ToolType? = null): HistoryPage {
        if (top == 0) return HistoryPage(emptyList(), null, 0, 0, null)
        val records = rows(top.toLong() downTo maxOf(1L, top - 29L), tool ?: ToolType.WHEEL)
        return page(records, tool, top.toLong(), total, hasMore = total > records.size)
    }

    private fun page(records: List<StoredDraw>, tool: ToolType?, anchor: Long, total: Int,
        filtered: Int = total, hasMore: Boolean = false): HistoryPage = HistoryPage(
        records, if (hasMore) HistoryCursor(tool, anchor, records.last().sequence) else null,
        total, filtered, anchor,
    )

    private fun rows(sequences: LongProgression, tool: ToolType = ToolType.WHEEL): List<StoredDraw> =
        sequences.map { record(it, tool) }

    private fun record(sequence: Long, tool: ToolType): StoredDraw {
        val result = DrawEngine(RandomSource { 0 }).generate(DrawRequest(
            "row-${tool.name}-$sequence", tool,
            items = if (tool == ToolType.WHEEL || tool == ToolType.MAGIC_BALL) listOf(ChoiceItem("one", "选项")) else emptyList(),
            createdAtMillis = 100,
        ))
        return StoredDraw(sequence, result, 77)
    }

    private data class PageRequest(val tool: ToolType?, val cursor: HistoryCursor?, val pageSize: Int)

    /** Scripted ports, not a second SQL implementation. Unexpected full-history reads fail. */
    private class FakeRepository(val overview: MutableStateFlow<HistoryOverview>) : DecisionRepository {
        constructor(initial: HistoryOverview) : this(MutableStateFlow(initial))

        val requests = mutableListOf<PageRequest>()
        lateinit var pageHandler: suspend (PageRequest) -> HistoryPage
        var failOverviewOnce = false
        var overviewSubscriptions = 0

        override fun observeHistoryOverview(): Flow<HistoryOverview> = flow {
            overviewSubscriptions += 1
            if (failOverviewOnce) {
                failOverviewOnce = false
                throw IOException("Injected overview read failure")
            }
            emitAll(overview)
        }

        override suspend fun historyPage(tool: ToolType?, cursor: HistoryCursor?, pageSize: Int): HistoryPage {
            val request = PageRequest(tool, cursor, pageSize)
            requests += request
            return pageHandler(request)
        }

        override fun observeHistory(): Flow<List<StoredDraw>> = error("Legacy full-history port must not be called")
        override suspend fun latestResults(): List<StoredDraw> = error("Not used by paging controller")
        override fun observeDraft(): Flow<DraftState> = error("Not used by paging controller")
        override fun observeToolConfiguration(): Flow<ToolConfiguration> = error("Not used by paging controller")
        override fun observeTemplates(): Flow<List<DecisionTemplate>> = error("Not used by paging controller")
        override suspend fun createTemplate(name: String, expectedDraftRevision: Long): TemplateDraftResult = error("Not used by paging controller")
        override suspend fun updateTemplate(id: String, expectedRevision: Long, name: String, items: List<ChoiceItem>): DecisionTemplate = error("Not used by paging controller")
        override suspend fun deleteTemplate(id: String, expectedRevision: Long) { error("Not used by paging controller") }
        override suspend fun applyTemplate(id: String, expectedTemplateRevision: Long, expectedDraftRevision: Long): DraftState = error("Not used by paging controller")
        override suspend fun updateTemplateFromDraft(expectedDraftRevision: Long): TemplateDraftResult = error("Not used by paging controller")
        override suspend fun importExampleTemplates(): Int = error("Not used by paging controller")
        override suspend fun saveDraft(expectedRevision: Long, items: List<ChoiceItem>): DraftState = error("Not used by paging controller")
        override suspend fun saveToolConfiguration(expectedRevision: Long, diceCount: Int, useCustomAnswers: Boolean, customAnswers: List<ChoiceItem>): ToolConfiguration = error("Not used by paging controller")
        override suspend fun commit(result: DrawResult): StoredDraw = error("Not used by paging controller")
        override suspend fun find(drawId: String): StoredDraw? = error("Not used by paging controller")
        override suspend fun clearHistory() { error("Controller pauses for clear; owner writes through repository") }
    }
}
