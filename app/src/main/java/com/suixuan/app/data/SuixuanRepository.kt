package com.suixuan.app.data

import androidx.room.withTransaction
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.InputValidator
import com.suixuan.app.domain.TemplateRef
import com.suixuan.app.domain.ToolType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

data class DraftState(
    val revision: Long = 0,
    val items: List<ChoiceItem> = emptyList(),
    val sourceTemplate: TemplateRef? = null,
)

data class ToolConfiguration(
    val revision: Long = 0,
    val diceCount: Int = 1,
    val useCustomAnswers: Boolean = false,
    val customAnswers: List<ChoiceItem> = emptyList(),
)

data class StoredDraw(
    val sequence: Long,
    val result: DrawResult,
    val committedAtMillis: Long = result.request.createdAtMillis,
)

class DraftConflictException : IllegalStateException("候选项已被更新，请重新载入后保存")
class ToolConfigurationConflictException : IllegalStateException("工具设置已被更新，请重新载入后保存")
class DrawConflictException : IllegalStateException("同一抽取编号对应了不同内容，未覆盖已有结果")

/** UI depends on this interface, so storage errors can be injected in coordinator tests. */
interface DecisionRepository {
    fun observeDraft(): Flow<DraftState>
    fun observeHistory(): Flow<List<StoredDraw>>
    fun observeHistoryOverview(): Flow<HistoryOverview>
    suspend fun historyPage(tool: ToolType? = null, cursor: HistoryCursor? = null, pageSize: Int = 30): HistoryPage
    suspend fun latestResults(): List<StoredDraw>
    fun observeToolConfiguration(): Flow<ToolConfiguration>
    fun observeTemplates(): Flow<List<DecisionTemplate>>
    suspend fun createTemplate(name: String, expectedDraftRevision: Long): TemplateDraftResult
    suspend fun updateTemplate(id: String, expectedRevision: Long, name: String, items: List<ChoiceItem>): DecisionTemplate
    suspend fun deleteTemplate(id: String, expectedRevision: Long)
    suspend fun applyTemplate(id: String, expectedTemplateRevision: Long, expectedDraftRevision: Long): DraftState
    suspend fun updateTemplateFromDraft(expectedDraftRevision: Long): TemplateDraftResult
    suspend fun importExampleTemplates(): Int
    suspend fun saveDraft(expectedRevision: Long, items: List<ChoiceItem>): DraftState
    suspend fun saveToolConfiguration(
        expectedRevision: Long,
        diceCount: Int,
        useCustomAnswers: Boolean,
        customAnswers: List<ChoiceItem>,
    ): ToolConfiguration
    suspend fun commit(result: DrawResult): StoredDraw
    suspend fun find(drawId: String): StoredDraw?
    suspend fun clearHistory()
}

class SuixuanRepository(private val database: SuixuanDatabase) : DecisionRepository, DrawRoundRepository {
    private val dao = database.dao()
    private val templates = TemplateStore(database)
    private val history = HistoryStore(database)
    private val rounds = DrawRoundStore(database)

    override fun observeRound(): Flow<DrawRound?> = rounds.observeRound()

    override suspend fun startRound(templateId: String, templateRevision: Long, expectedRoundId: String?,
        expectedRoundRevision: Long?): DrawRound =
        rounds.startRound(templateId, templateRevision, expectedRoundId, expectedRoundRevision)

    override suspend fun restartRound(id: String, expectedRevision: Long): DrawRound =
        rounds.restartRound(id, expectedRevision)

    override suspend fun commitRoundDraw(roundId: String, expectedRevision: Long, result: DrawResult): DrawRound =
        rounds.commitRoundDraw(roundId, expectedRevision, result)

    override fun observeHistoryOverview(): Flow<HistoryOverview> = history.observeOverview()

    override suspend fun historyPage(tool: ToolType?, cursor: HistoryCursor?, pageSize: Int): HistoryPage =
        history.page(tool, cursor, pageSize)

    override suspend fun latestResults(): List<StoredDraw> = history.latestResults()

    override fun observeTemplates(): Flow<List<DecisionTemplate>> = templates.observeTemplates()

    override suspend fun createTemplate(name: String, expectedDraftRevision: Long): TemplateDraftResult =
        templates.createTemplate(name, expectedDraftRevision)

    override suspend fun updateTemplate(id: String, expectedRevision: Long, name: String, items: List<ChoiceItem>): DecisionTemplate =
        templates.updateTemplate(id, expectedRevision, name, items)

    override suspend fun deleteTemplate(id: String, expectedRevision: Long) =
        templates.deleteTemplate(id, expectedRevision)

    override suspend fun applyTemplate(id: String, expectedTemplateRevision: Long, expectedDraftRevision: Long): DraftState =
        templates.applyTemplate(id, expectedTemplateRevision, expectedDraftRevision)

    override suspend fun updateTemplateFromDraft(expectedDraftRevision: Long): TemplateDraftResult =
        templates.updateTemplateFromDraft(expectedDraftRevision)

    override suspend fun importExampleTemplates(): Int = templates.importExampleTemplates()

    override fun observeDraft(): Flow<DraftState> = dao.observeDraft()
        .map { it?.toState() ?: DraftState() }
        .flowOn(Dispatchers.IO)

    override fun observeHistory(): Flow<List<StoredDraw>> = dao.observeHistory()
        .map { records -> records.map { it.toStoredDraw() } }
        .flowOn(Dispatchers.IO)

    override fun observeToolConfiguration(): Flow<ToolConfiguration> = dao.observeToolConfiguration()
        .map { it?.toConfiguration() ?: ToolConfiguration() }
        .flowOn(Dispatchers.IO)

    override suspend fun saveToolConfiguration(
        expectedRevision: Long,
        diceCount: Int,
        useCustomAnswers: Boolean,
        customAnswers: List<ChoiceItem>,
    ): ToolConfiguration {
        require(expectedRevision >= 0) { "工具设置版本不能为负数" }
        val validDiceCount = InputValidator.diceCount(diceCount)
        val answers = InputValidator.magicAnswers(customAnswers, allowEmpty = true)
        val answersJson = SnapshotCodec.encodeItems(answers)
        return database.withTransaction {
            val currentRevision = dao.getToolConfiguration()?.revision ?: 0
            if (currentRevision != expectedRevision) throw ToolConfigurationConflictException()
            val next = ToolConfigurationEntity(
                revision = Math.addExact(currentRevision, 1),
                diceCount = validDiceCount,
                useCustomAnswers = useCustomAnswers,
                customAnswersJson = answersJson,
            )
            dao.writeToolConfiguration(next)
            next.toConfiguration()
        }
    }

    override suspend fun saveDraft(expectedRevision: Long, items: List<ChoiceItem>): DraftState {
        require(expectedRevision >= 0) { "候选项版本不能为负数" }
        val normalized = InputValidator.wheelItems(items, allowEmpty = true)
        val json = SnapshotCodec.encodeItems(normalized)
        return database.withTransaction {
            val current = dao.getDraft()
            val currentRevision = current?.revision ?: 0
            if (currentRevision != expectedRevision) throw DraftConflictException()
            val next = DraftEntity(
                revision = Math.addExact(currentRevision, 1), itemsJson = json,
                sourceTemplateId = current?.sourceTemplateId,
                sourceTemplateRevision = current?.sourceTemplateRevision,
                sourceTemplateName = current?.sourceTemplateName,
            )
            dao.writeDraft(next)
            next.toState()
        }
    }

    override suspend fun commit(result: DrawResult): StoredDraw {
        require(result.request.round == null) { "轮次结果必须与剩余池在同一事务内提交" }
        SnapshotCodec.validate(result)
        // Encode before suspending to isolate the operation from mutable caller lists.
        val snapshotJson = SnapshotCodec.encode(result)
        val frozen = SnapshotCodec.decode(snapshotJson)
        return database.withTransaction {
            val existing = dao.find(frozen.request.id)
            if (existing != null) {
                val stored = existing.toStoredDraw()
                if (stored.result != frozen) throw DrawConflictException()
                return@withTransaction stored
            }
            val pending = HistoryEntity(
                drawId = frozen.request.id,
                snapshotJson = snapshotJson,
                committedAtMillis = System.currentTimeMillis(),
                tool = frozen.request.tool.name,
            )
            val sequence = dao.insertHistory(pending)
            dao.trimHistory(HISTORY_LIMIT)
            pending.copy(sequence = sequence).toStoredDraw()
        }
    }

    override suspend fun find(drawId: String): StoredDraw? = dao.find(drawId)?.toStoredDraw()

    override suspend fun clearHistory() {
        database.withTransaction { dao.clearHistory() }
    }

    private fun DraftEntity.toState() = toDraftState()

    private fun ToolConfigurationEntity.toConfiguration() = ToolConfiguration(
        revision = revision,
        diceCount = InputValidator.diceCount(diceCount),
        useCustomAnswers = useCustomAnswers,
        customAnswers = InputValidator.magicAnswers(SnapshotCodec.decodeItems(customAnswersJson), allowEmpty = true),
    )

    companion object {
        const val HISTORY_LIMIT = 1000
    }
}
