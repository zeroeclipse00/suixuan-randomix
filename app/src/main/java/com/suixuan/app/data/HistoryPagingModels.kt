package com.suixuan.app.data

import com.suixuan.app.domain.ToolType

data class HistoryOverview(val totalCount: Int = 0, val latestSequence: Long? = null)

data class HistoryCursor(
    val tool: ToolType?,
    val anchorSequence: Long,
    val beforeSequence: Long,
)

data class HistoryPage(
    val records: List<StoredDraw>,
    val nextCursor: HistoryCursor?,
    val totalCount: Int,
    val filteredCount: Int,
    val anchorSequence: Long?,
)
