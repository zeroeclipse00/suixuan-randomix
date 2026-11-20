package com.suixuan.app.ui

import com.suixuan.app.data.HistoryCursor
import com.suixuan.app.data.HistoryOverview
import com.suixuan.app.data.HistoryPage
import com.suixuan.app.data.StoredDraw
import com.suixuan.app.domain.ToolType

/** Small in-memory fixtures only. Production filtering and limits are tested against Room. */
internal fun fakeHistoryOverview(records: List<StoredDraw>) =
    HistoryOverview(records.size, records.maxOfOrNull { it.sequence })

internal fun fakeHistoryPage(records: List<StoredDraw>, tool: ToolType?, cursor: HistoryCursor?, pageSize: Int): HistoryPage {
    val anchor = cursor?.anchorSequence ?: records.maxOfOrNull { it.sequence }
        ?: return HistoryPage(emptyList(), null, 0, 0, null)
    val all = records.filter { it.sequence <= anchor }.sortedByDescending { it.sequence }
    val filtered = all.filter { tool == null || it.result.request.tool == tool }
    val available = filtered.filter { cursor == null || it.sequence < cursor.beforeSequence }
    val page = available.take(pageSize)
    val next = if (available.size > pageSize) HistoryCursor(tool, anchor, page.last().sequence) else null
    return HistoryPage(page, next, all.size, filtered.size, anchor)
}
