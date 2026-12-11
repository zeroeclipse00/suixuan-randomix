package com.suixuan.app.data

import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.TemplateRef
import java.util.Collections
import kotlinx.coroutines.flow.Flow

/** Frozen template input and ordered consumption; ordinary wheel drafts are independent. */
data class DrawRound(
    val id: String,
    val source: TemplateRef,
    val items: List<ChoiceItem>,
    val pickedIds: List<String>,
    val revision: Long,
) {
    val remaining: List<ChoiceItem>
        get() {
            val picked = pickedIds.toSet()
            return Collections.unmodifiableList(items.filterNot { it.id in picked })
        }
}

class RoundConflictException : IllegalStateException("抽签轮次已变化，请刷新后确认当前轮次")

/** A separate port keeps round consumption out of ordinary random-tool commits. */
interface DrawRoundRepository {
    fun observeRound(): Flow<DrawRound?>
    suspend fun startRound(
        templateId: String,
        templateRevision: Long,
        expectedRoundId: String?,
        expectedRoundRevision: Long?,
    ): DrawRound
    suspend fun restartRound(id: String, expectedRevision: Long): DrawRound
    suspend fun commitRoundDraw(roundId: String, expectedRevision: Long, result: DrawResult): DrawRound
}
