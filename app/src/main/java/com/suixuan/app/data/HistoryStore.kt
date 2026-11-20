package com.suixuan.app.data

import androidx.room.withTransaction
import com.suixuan.app.domain.ToolType
import java.util.Collections
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/** SQL keyset pagination; only the visible page's snapshots are decoded. */
internal class HistoryStore(private val database: SuixuanDatabase) {
    private val dao = database.dao()

    fun observeOverview(): Flow<HistoryOverview> = dao.observeHistoryOverview().distinctUntilChanged()

    suspend fun page(tool: ToolType?, cursor: HistoryCursor?, pageSize: Int): HistoryPage {
        require(pageSize in 1..100) { "每页数量必须为 1 到 100" }
        cursor?.let {
            require(it.tool == tool) { "历史游标不能跨工具使用" }
            require(it.anchorSequence > 0 && it.beforeSequence > 0 && it.beforeSequence <= it.anchorSequence) {
                "历史游标序号不合法"
            }
        }
        return database.withTransaction {
            val overview = if (cursor == null) dao.historyOverview() else null
            val anchor = cursor?.anchorSequence ?: overview?.latestSequence
            if (anchor == null) return@withTransaction HistoryPage(emptyList(), null, 0, 0, null)

            val total = overview?.totalCount ?: dao.countHistoryAtAnchor(anchor)
            val filtered = if (tool == null) total else dao.countToolHistoryAtAnchor(tool.name, anchor)
            val entities = if (tool == null) {
                dao.historyPage(anchor, cursor?.beforeSequence, pageSize + 1)
            } else {
                dao.toolHistoryPage(tool.name, anchor, cursor?.beforeSequence, pageSize + 1)
            }
            val visible = entities.take(pageSize)
            val next = if (entities.size > pageSize) {
                HistoryCursor(tool, anchor, visible.last().sequence)
            } else null
            HistoryPage(Collections.unmodifiableList(visible.map { it.toStoredDraw() }), next, total, filtered, anchor)
        }
    }

    suspend fun latestResults(): List<StoredDraw> =
        Collections.unmodifiableList(dao.latestResults().map { it.toStoredDraw() })
}

internal fun HistoryEntity.toStoredDraw(): StoredDraw {
    val result = SnapshotCodec.decode(snapshotJson)
    require(result.request.tool.name == tool) { "历史工具类型与结果快照不一致" }
    return StoredDraw(sequence, result, committedAtMillis)
}
