package com.suixuan.app.data

import androidx.room.withTransaction
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.InputValidator
import com.suixuan.app.domain.TemplateRef
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Template writes and draft association changes share the same Room transaction. */
internal class TemplateStore(private val database: SuixuanDatabase) {
    private val dao = database.dao()

    fun observeTemplates(): Flow<List<DecisionTemplate>> = dao.observeTemplates()
        .map { records -> records.map { it.toTemplate() } }
        .flowOn(Dispatchers.IO)

    suspend fun createTemplate(name: String, expectedDraftRevision: Long): TemplateDraftResult {
        require(expectedDraftRevision >= 0) { "候选项版本不能为负数" }
        val normalizedName = InputValidator.templateName(name)
        val nameKey = InputValidator.duplicateKey(normalizedName)
        return database.withTransaction {
            val draft = currentDraft(expectedDraftRevision)
            val items = InputValidator.wheelItems(draft.items)
            ensureUniqueName(nameKey)
            val template = TemplateEntity(
                id = UUID.randomUUID().toString(), name = normalizedName, nameKey = nameKey,
                revision = 1, itemsJson = SnapshotCodec.encodeItems(items), updatedAtMillis = System.currentTimeMillis(),
            )
            dao.insertTemplate(template)
            val associated = writeAssociatedDraft(draft, items, template.toTemplate())
            TemplateDraftResult(template.toTemplate(), associated)
        }
    }

    suspend fun updateTemplate(
        id: String,
        expectedRevision: Long,
        name: String,
        items: List<ChoiceItem>,
    ): DecisionTemplate {
        require(expectedRevision > 0) { "模板版本必须为正数" }
        val normalizedName = InputValidator.templateName(name)
        val nameKey = InputValidator.duplicateKey(normalizedName)
        val frozenItems = InputValidator.wheelItems(items)
        return database.withTransaction {
            val existing = templateAtRevision(id, expectedRevision)
            ensureUniqueName(nameKey, excludingId = id)
            val updated = existing.copy(
                name = normalizedName, nameKey = nameKey, revision = Math.addExact(existing.revision, 1),
                itemsJson = SnapshotCodec.encodeItems(frozenItems), updatedAtMillis = System.currentTimeMillis(),
            )
            check(dao.updateTemplate(updated) == 1) { "模板更新未完成" }
            updated.toTemplate()
        }
    }

    suspend fun deleteTemplate(id: String, expectedRevision: Long) {
        require(expectedRevision > 0) { "模板版本必须为正数" }
        database.withTransaction {
            templateAtRevision(id, expectedRevision)
            if (dao.deleteTemplate(id, expectedRevision) != 1) throw TemplateConflictException()
        }
    }

    suspend fun applyTemplate(
        id: String,
        expectedTemplateRevision: Long,
        expectedDraftRevision: Long,
    ): DraftState {
        require(expectedDraftRevision >= 0) { "候选项版本不能为负数" }
        require(expectedTemplateRevision > 0) { "模板版本必须为正数" }
        return database.withTransaction {
            val draft = currentDraft(expectedDraftRevision)
            val template = templateAtRevision(id, expectedTemplateRevision).toTemplate()
            writeAssociatedDraft(draft, template.items, template)
        }
    }

    suspend fun updateTemplateFromDraft(expectedDraftRevision: Long): TemplateDraftResult {
        require(expectedDraftRevision >= 0) { "候选项版本不能为负数" }
        return database.withTransaction {
            val draft = currentDraft(expectedDraftRevision)
            val source = draft.sourceTemplate ?: throw MissingTemplateSourceException()
            val existing = templateAtRevision(source.id, source.revision)
            val items = InputValidator.wheelItems(draft.items)
            val updated = existing.copy(
                revision = Math.addExact(existing.revision, 1),
                itemsJson = SnapshotCodec.encodeItems(items), updatedAtMillis = System.currentTimeMillis(),
            )
            check(dao.updateTemplate(updated) == 1) { "模板更新未完成" }
            val template = updated.toTemplate()
            val associated = writeAssociatedDraft(draft, items, template)
            TemplateDraftResult(template, associated)
        }
    }

    suspend fun importExampleTemplates(): Int = database.withTransaction {
        var imported = 0
        examples().forEach { example ->
            if (dao.findTemplate(example.id) == null && dao.findTemplateByNameKey(example.nameKey) == null) {
                dao.insertTemplate(example)
                imported += 1
            }
        }
        imported
    }

    private suspend fun currentDraft(expectedRevision: Long): DraftState {
        val draft = dao.getDraft()?.toDraftState() ?: DraftState()
        if (draft.revision != expectedRevision) throw DraftConflictException()
        return draft
    }

    private suspend fun templateAtRevision(id: String, expectedRevision: Long): TemplateEntity {
        val template = dao.findTemplate(id) ?: throw TemplateNotFoundException()
        if (template.revision != expectedRevision) throw TemplateConflictException()
        return template
    }

    private suspend fun ensureUniqueName(nameKey: String, excludingId: String? = null) {
        val duplicate = dao.findTemplateByNameKey(nameKey)
        if (duplicate != null && duplicate.id != excludingId) throw TemplateNameConflictException()
    }

    private suspend fun writeAssociatedDraft(
        current: DraftState,
        items: List<ChoiceItem>,
        template: DecisionTemplate,
    ): DraftState {
        val entity = DraftEntity(
            revision = Math.addExact(current.revision, 1),
            itemsJson = SnapshotCodec.encodeItems(items),
            sourceTemplateId = template.id,
            sourceTemplateRevision = template.revision,
            sourceTemplateName = template.name,
        )
        dao.writeDraft(entity)
        return entity.toDraftState()
    }

    private fun examples(): List<TemplateEntity> {
        val now = System.currentTimeMillis()
        return listOf(
            Triple("example-meals-v1", "今天吃什么", listOf("食堂", "面馆", "盖饭", "水饺")),
            Triple("example-weekend-v1", "周末做什么", listOf("散步", "看电影", "逛展", "休息")),
        ).map { (id, name, labels) ->
            val items = labels.mapIndexed { index, label -> ChoiceItem("$id-option-$index", label) }
            TemplateEntity(id, name, InputValidator.duplicateKey(name), 1, SnapshotCodec.encodeItems(items), now)
        }
    }
}

internal fun DraftEntity.toDraftState(): DraftState {
    val ref = if (sourceTemplateId == null && sourceTemplateRevision == null && sourceTemplateName == null) {
        null
    } else {
        require(sourceTemplateId != null && sourceTemplateRevision != null && sourceTemplateName != null) {
            "草稿模板来源不完整"
        }
        require(sourceTemplateId.isNotBlank() && sourceTemplateRevision > 0) { "草稿模板来源不合法" }
        require(InputValidator.templateName(sourceTemplateName) == sourceTemplateName) { "草稿模板来源名称不合法" }
        TemplateRef(sourceTemplateId, sourceTemplateRevision, sourceTemplateName)
    }
    return DraftState(revision, InputValidator.wheelItems(SnapshotCodec.decodeItems(itemsJson), allowEmpty = true), ref)
}

internal fun TemplateEntity.toTemplate() = DecisionTemplate(
    id = id,
    name = InputValidator.templateName(name),
    revision = revision,
    items = InputValidator.wheelItems(SnapshotCodec.decodeItems(itemsJson)),
    updatedAtMillis = updatedAtMillis,
)
