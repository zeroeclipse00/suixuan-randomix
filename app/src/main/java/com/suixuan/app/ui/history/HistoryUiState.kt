package com.suixuan.app.ui.history

import com.suixuan.app.data.HistoryCursor
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.domain.ToolType

/** Counts, rows, filter and cursor are supplied by the database-backed coordinator. */
data class HistoryUiState(
    val filter: ToolType? = null,
    val items: List<StoredDraw> = emptyList(),
    val totalCount: Int = 0,
    val filteredCount: Int = 0,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val nextCursor: HistoryCursor? = null,
    val error: String? = null,
)
