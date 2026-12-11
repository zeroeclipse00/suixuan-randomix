package com.suixuan.app.data

import androidx.room.withTransaction
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.InputValidator
import com.suixuan.app.domain.RoundDrawRef
import com.suixuan.app.domain.TemplateRef
import com.suixuan.app.domain.ToolType
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray

/** The round, its bounded retry receipts and history are committed atomically. */
internal class DrawRoundStore(private val database: SuixuanDatabase) {
    private val dao = database.dao()

    fun observeRound(): Flow<DrawRound?> = dao.observeRound()
        .map { it?.toRound() }
        .flowOn(Dispatchers.IO)

    suspend fun startRound(
        templateId: String,
        templateRevision: Long,
        expectedRoundId: String?,
        expectedRoundRevision: Long?,
    ): DrawRound {
        require(templateId.isNotBlank() && templateRevision > 0) { "请选择有效的模板版本" }
        require((expectedRoundId == null) == (expectedRoundRevision == null)) { "轮次编号与预期版本必须同时提供" }
        require(expectedRoundId == null || (expectedRoundId.isNotBlank() && expectedRoundRevision!! > 0)) { "轮次版本不合法" }
        return database.withTransaction {
            val current = dao.getRound()
            if (current?.id != expectedRoundId || current?.revision != expectedRoundRevision) throw RoundConflictException()
            val template = dao.findTemplate(templateId) ?: throw TemplateNotFoundException()
            if (template.revision != templateRevision) throw TemplateConflictException()
            val frozen = template.toTemplate()
            val entity = newRound(
                TemplateRef(frozen.id, frozen.revision, frozen.name), frozen.items,
                Math.addExact(current?.revision ?: 0L, 1L),
            )
            dao.writeRound(entity)
            entity.toRound()
        }
    }

    suspend fun restartRound(id: String, expectedRevision: Long): DrawRound {
        require(id.isNotBlank() && expectedRevision > 0) { "轮次版本不合法" }
        return database.withTransaction {
            val current = requireCurrent(id, expectedRevision).toRound()
            // Deliberately do not look up the live template: restart uses the frozen original.
            val entity = newRound(current.source, current.items, Math.addExact(current.revision, 1L))
            dao.writeRound(entity)
            entity.toRound()
        }
    }

    suspend fun commitRoundDraw(roundId: String, expectedRevision: Long, result: DrawResult): DrawRound {
        require(roundId.isNotBlank() && expectedRevision > 0) { "轮次版本不合法" }
        SnapshotCodec.validate(result)
        require(result.request.round != null) { "抽签结果缺少轮次来源" }
        val json = SnapshotCodec.encode(result)
        val frozen = SnapshotCodec.decode(json)
        return database.withTransaction {
            val entity = dao.getRound() ?: throw RoundConflictException()
            val current = entity.toRound()
            if (current.id != roundId || frozen.request.round?.id != current.id) throw RoundConflictException()
            val receipts = stringsFromJson(entity.commitsJson)
            val committed = validateReceipts(current, receipts)
            val previous = committed.firstOrNull { it.request.id == frozen.request.id }
            if (previous != null) {
                if (previous != frozen) throw DrawConflictException()
                // Even after clear/trim, this receipt must not recreate history or consume again.
                return@withTransaction current
            }
            if (current.revision != expectedRevision) throw RoundConflictException()
            dao.find(frozen.request.id)?.let { existing ->
                if (existing.toStoredDraw().result != frozen) throw DrawConflictException()
                throw RoundConflictException()
            }
            val remaining = current.remaining
            if (remaining.isEmpty()) throw RoundConflictException()
            require(frozen.request.tool == ToolType.WHEEL && frozen.request.diceCount == 1) { "轮次仅接受标准转盘结果" }
            if (frozen.request.round != RoundDrawRef(current.id, current.pickedIds.size + 1) ||
                frozen.request.sourceTemplate != current.source || frozen.request.items != remaining) {
                throw RoundConflictException()
            }
            val selectedId = requireNotNull(frozen.selectedItemId)
            val next = entity.copy(
                pickedIdsJson = stringsToJson(current.pickedIds + selectedId),
                revision = Math.addExact(current.revision, 1L),
                commitsJson = stringsToJson(receipts + json),
            )
            dao.writeRound(next)
            dao.insertHistory(HistoryEntity(
                drawId = frozen.request.id, snapshotJson = json,
                committedAtMillis = System.currentTimeMillis(), tool = ToolType.WHEEL.name, isRound = true,
            ))
            dao.trimHistory(SuixuanRepository.HISTORY_LIMIT)
            next.toRound()
        }
    }

    private suspend fun requireCurrent(id: String, expectedRevision: Long): DrawRoundEntity {
        val current = dao.getRound() ?: throw RoundConflictException()
        if (current.id != id || current.revision != expectedRevision) throw RoundConflictException()
        return current
    }

    private fun newRound(source: TemplateRef, items: List<ChoiceItem>, revision: Long) = DrawRoundEntity(
        id = UUID.randomUUID().toString(), sourceTemplateId = source.id,
        sourceTemplateRevision = source.revision, sourceTemplateName = source.name,
        itemsJson = SnapshotCodec.encodeItems(InputValidator.wheelItems(items)),
        pickedIdsJson = "[]", revision = revision, commitsJson = "[]",
    )

    private fun validateReceipts(round: DrawRound, snapshots: List<String>): List<DrawResult> {
        require(snapshots.size == round.pickedIds.size) { "轮次提交记录不完整" }
        val results = snapshots.map(SnapshotCodec::decode)
        require(results.map { it.request.id }.distinct().size == results.size) { "轮次抽取编号重复" }
        val picked = mutableSetOf<String>()
        results.forEachIndexed { index, result ->
            require(result.request.round == RoundDrawRef(round.id, index + 1) &&
                result.request.sourceTemplate == round.source &&
                result.request.items == round.items.filterNot { it.id in picked } &&
                result.selectedItemId == round.pickedIds[index]) { "轮次提交快照与剩余池不一致" }
            picked += round.pickedIds[index]
        }
        return results
    }
}

private fun DrawRoundEntity.toRound(): DrawRound {
    require(id.isNotBlank() && revision > 0) { "已存轮次版本不合法" }
    require(sourceTemplateId.isNotBlank() && sourceTemplateRevision > 0 &&
        InputValidator.templateName(sourceTemplateName) == sourceTemplateName) { "已存轮次来源不合法" }
    val items = InputValidator.wheelItems(SnapshotCodec.decodeItems(itemsJson))
    val picked = stringsFromJson(pickedIdsJson)
    val itemIds = items.map { it.id }.toSet()
    require(picked.distinct().size == picked.size && picked.all { it in itemIds }) { "已抽取项目不合法" }
    return DrawRound(id, TemplateRef(sourceTemplateId, sourceTemplateRevision, sourceTemplateName),
        items, Collections.unmodifiableList(picked), revision)
}

private fun stringsFromJson(json: String): List<String> = JSONArray(json).let { array ->
    List(array.length()) { array.getString(it) }
}

private fun stringsToJson(values: List<String>): String = JSONArray().apply { values.forEach { put(it) } }.toString()
