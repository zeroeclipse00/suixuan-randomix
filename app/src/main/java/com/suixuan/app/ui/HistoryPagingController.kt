package com.suixuan.app.ui

import com.suixuan.app.data.DecisionRepository
import com.suixuan.app.data.HistoryCursor
import com.suixuan.app.data.HistoryOverview
import com.suixuan.app.domain.ToolType
import com.suixuan.app.ui.history.HistoryUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** SQL pages are scoped to one filter and database overview; stale responses cannot append. */
internal class HistoryPagingController(
    private val repository: DecisionRepository,
    private val scope: CoroutineScope,
    initialFilter: ToolType?,
    private val changed: (HistoryUiState) -> Unit,
    private val overviewChanged: (HistoryOverview) -> Unit,
) {
    private var current = HistoryUiState(filter = initialFilter)
    private var overview: HistoryOverview? = null
    private var overviewJob: Job? = null
    private var pageJob: Job? = null
    private var generation = 0L
    private var paused = false
    private var overviewFailed = false
    private var pageFailed = false
    private var failedCursor: HistoryCursor? = null

    fun start() {
        overviewJob?.cancel()
        overviewFailed = false
        publish(current.copy(loading = true, error = null))
        overviewJob = scope.launch {
            try {
                var first = true
                repository.observeHistoryOverview().collect { next ->
                    val invalidate = first || next != overview
                    first = false
                    overview = next
                    publish(current.copy(totalCount = next.totalCount))
                    if (invalidate && !paused) refresh()
                    overviewChanged(next)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                overviewFailed = true
                generation++
                pageJob?.cancel()
                publish(current.copy(loading = false, loadingMore = false, error = "历史读取失败，请重试。"))
            }
        }
    }

    fun selectFilter(filter: ToolType?) {
        if (filter == current.filter) return
        publish(current.copy(filter = filter, items = emptyList(), filteredCount = 0, nextCursor = null))
        refresh()
    }

    fun refresh() {
        if (overviewFailed) {
            start()
            return
        }
        generation++
        pageJob?.cancel()
        pageFailed = false
        failedCursor = null
        publish(current.copy(items = emptyList(), filteredCount = 0, nextCursor = null,
            loading = !paused, loadingMore = false, error = null))
        if (!paused) requestPage(null)
    }

    fun loadMore() {
        if (paused || current.loading || current.loadingMore || pageFailed || overviewFailed) return
        val cursor = current.nextCursor ?: return
        requestPage(cursor)
    }

    fun retry() {
        if (paused || current.loading || current.loadingMore) return
        when {
            overviewFailed -> start()
            pageFailed -> requestPage(failedCursor)
            else -> refresh()
        }
    }

    fun pauseForClear() {
        paused = true
        generation++
        pageJob?.cancel()
        publish(current.copy(loading = false, loadingMore = false))
    }

    fun resumeAfterClear(success: Boolean) {
        paused = false
        if (success) publish(current.copy(items = emptyList(), totalCount = 0,
            filteredCount = 0, nextCursor = null, error = null))
        if (overviewFailed) start() else refresh()
    }

    private fun requestPage(cursor: HistoryCursor?) {
        val expectedGeneration = generation
        val filter = current.filter
        pageFailed = false
        failedCursor = null
        publish(current.copy(loading = cursor == null, loadingMore = cursor != null, error = null))
        pageJob = scope.launch {
            try {
                val page = repository.historyPage(filter, cursor, PAGE_SIZE)
                if (paused || generation != expectedGeneration || current.filter != filter) return@launch
                val records = if (cursor == null) page.records else current.items + page.records
                publish(current.copy(items = records.distinctBy { it.sequence }, nextCursor = page.nextCursor,
                    totalCount = page.totalCount, filteredCount = page.filteredCount,
                    loading = false, loadingMore = false, error = null))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (paused || generation != expectedGeneration || current.filter != filter) return@launch
                pageFailed = true
                failedCursor = cursor
                publish(current.copy(loading = false, loadingMore = false,
                    error = if (cursor == null) "历史加载失败，请重试。" else "更多记录加载失败，请重试；已显示的记录会保留。"))
            }
        }
    }

    private fun publish(next: HistoryUiState) {
        current = next
        changed(next)
    }

    companion object { const val PAGE_SIZE = 30 }
}
