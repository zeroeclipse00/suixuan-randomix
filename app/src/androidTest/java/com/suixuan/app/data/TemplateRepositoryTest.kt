package com.suixuan.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.RandomSource
import com.suixuan.app.domain.TemplateRef
import com.suixuan.app.domain.ToolType
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TemplateRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: SuixuanDatabase
    private lateinit var repository: SuixuanRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SuixuanDatabase::class.java).build()
        repository = SuixuanRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun createUsesSavedNonEmptyDraftAndAssociatesItsNewRevision() = runBlocking {
        assertTrue(repository.observeTemplates().first().isEmpty())
        expectFailure<IllegalArgumentException> { repository.createTemplate("空模板", 0) }
        val before = repository.saveDraft(0, choices("食堂", "面馆"))

        val created = repository.createTemplate("  今天吃什么  ", before.revision)

        assertEquals("今天吃什么", created.template.name)
        assertEquals(1L, created.template.revision)
        assertEquals(before.items, created.template.items)
        assertEquals(before.revision + 1, created.draft.revision)
        assertEquals(TemplateRef(created.template.id, 1, "今天吃什么"), created.draft.sourceTemplate)
        assertEquals(created.draft, repository.observeDraft().first())
        assertEquals(listOf(created.template), repository.observeTemplates().first())
        assertTrue(repository.observeHistory().first().isEmpty())
    }

    @Test
    fun draftEditsPreserveSourceAndOnlyExplicitUpdateChangesTemplate() = runBlocking {
        val before = repository.saveDraft(0, choices("食堂", "面馆"))
        val created = repository.createTemplate("餐饮", before.revision)
        val edited = repository.saveDraft(created.draft.revision, choices("盖饭", "水饺"))
        assertEquals(created.draft.sourceTemplate, edited.sourceTemplate)
        assertEquals(created.template, repository.observeTemplates().first().single())

        val updated = repository.updateTemplateFromDraft(edited.revision)

        assertEquals(created.template.id, updated.template.id)
        assertEquals(2L, updated.template.revision)
        assertEquals(edited.items, updated.template.items)
        assertEquals(edited.revision + 1, updated.draft.revision)
        assertEquals(TemplateRef(updated.template.id, 2, "餐饮"), updated.draft.sourceTemplate)
        assertEquals(updated.draft, repository.observeDraft().first())
    }

    @Test
    fun applyChecksBothVersionsAndDoesNotPartiallyReplaceDraftOnConflict() = runBlocking {
        val initial = repository.saveDraft(0, choices("食堂"))
        val created = repository.createTemplate("餐饮", initial.revision)
        val changed = repository.updateTemplate(created.template.id, 1, "新餐饮", choices("盖饭", "水饺"))
        val untouched = repository.observeDraft().first()

        expectFailure<TemplateConflictException> {
            repository.applyTemplate(changed.id, 1, untouched.revision)
        }
        expectFailure<DraftConflictException> {
            repository.applyTemplate(changed.id, changed.revision, untouched.revision - 1)
        }
        assertEquals(untouched, repository.observeDraft().first())

        val applied = repository.applyTemplate(changed.id, changed.revision, untouched.revision)
        assertEquals(changed.items, applied.items)
        assertEquals(TemplateRef(changed.id, changed.revision, changed.name), applied.sourceTemplate)
        assertEquals(untouched.revision + 1, applied.revision)
    }

    @Test
    fun normalizedNamesAreUniqueAndInvalidNamesCannotChangeStoredTemplates() = runBlocking {
        val initial = repository.saveDraft(0, choices("食堂"))
        val first = repository.createTemplate("  Weekend  ", initial.revision)
        expectFailure<TemplateNameConflictException> { repository.createTemplate("weekend", first.draft.revision) }
        expectFailure<IllegalArgumentException> { repository.createTemplate(" ", first.draft.revision) }
        expectFailure<IllegalArgumentException> { repository.createTemplate("长".repeat(31), first.draft.revision) }

        val second = repository.createTemplate("另一个", first.draft.revision)
        expectFailure<TemplateNameConflictException> {
            repository.updateTemplate(second.template.id, 1, " WEEKEND ", choices("水饺"))
        }
        assertEquals(setOf("Weekend", "另一个"), repository.observeTemplates().first().map { it.name }.toSet())
        assertEquals(second.draft, repository.observeDraft().first())
    }

    @Test
    fun staleEditDeleteAndSourceUpdateCannotOverwriteNewTemplateVersion() = runBlocking {
        val initial = repository.saveDraft(0, choices("食堂"))
        val created = repository.createTemplate("餐饮", initial.revision)
        val latest = repository.updateTemplate(created.template.id, 1, "餐饮新版", choices("水饺"))

        expectFailure<TemplateConflictException> {
            repository.updateTemplate(created.template.id, 1, "旧编辑", choices("旧内容"))
        }
        expectFailure<TemplateConflictException> { repository.deleteTemplate(created.template.id, 1) }
        expectFailure<TemplateConflictException> { repository.updateTemplateFromDraft(created.draft.revision) }
        assertEquals(latest, repository.observeTemplates().first().single())
        assertEquals(created.draft, repository.observeDraft().first())
    }

    @Test
    fun renameAndDeleteDoNotRewriteDraftOrHistoricalSourceAndSaveAsStillWorks() = runBlocking {
        val initial = repository.saveDraft(0, choices("食堂", "面馆"))
        val created = repository.createTemplate("原餐饮", initial.revision)
        val result = DrawEngine(RandomSource { 0 }).generate(DrawRequest(
            "template-draw", ToolType.WHEEL, created.draft.items,
            createdAtMillis = 100, sourceTemplate = created.draft.sourceTemplate,
        ))
        val historical = repository.commit(result)
        val renamed = repository.updateTemplate(created.template.id, 1, "新名称", choices("水饺"))
        repository.deleteTemplate(renamed.id, renamed.revision)

        assertTrue(repository.observeTemplates().first().isEmpty())
        assertEquals(created.draft, repository.observeDraft().first())
        assertEquals(historical, repository.find("template-draw"))
        assertEquals(TemplateRef(created.template.id, 1, "原餐饮"),
            requireNotNull(repository.find("template-draw")).result.request.sourceTemplate)
        expectFailure<TemplateNotFoundException> { repository.updateTemplateFromDraft(created.draft.revision) }

        val savedAs = repository.createTemplate("另存的餐饮", created.draft.revision)
        assertNotEquals(created.template.id, savedAs.template.id)
        assertEquals(created.draft.items, savedAs.template.items)
        assertEquals(historical, repository.find("template-draw"))
    }

    @Test
    fun exampleImportIsExplicitIdempotentAndNeverOverwritesUserNameOrEditedExample() = runBlocking {
        val initial = repository.saveDraft(0, choices("自己选择"))
        val userTemplate = repository.createTemplate("今天吃什么", initial.revision)
        assertEquals(1, repository.importExampleTemplates())
        val imported = repository.observeTemplates().first().single { it.id != userTemplate.template.id }
        val renamed = repository.updateTemplate(imported.id, imported.revision, "我的周末", choices("自定义活动"))

        assertEquals(0, repository.importExampleTemplates())
        assertEquals(setOf(userTemplate.template, renamed), repository.observeTemplates().first().toSet())
        assertEquals(userTemplate.draft, repository.observeDraft().first())
        assertTrue(repository.observeHistory().first().isEmpty())
    }

    @Test
    fun draftWriteFailureRollsBackTemplateCreation() = runBlocking {
        val initial = repository.saveDraft(0, choices("食堂"))
        rejectDraftWrites()

        expectFailure<RuntimeException> { repository.createTemplate("不得残留", initial.revision) }

        assertTrue(repository.observeTemplates().first().isEmpty())
        assertEquals(initial, repository.observeDraft().first())
    }

    @Test
    fun draftWriteFailureRollsBackUpdatingSourceTemplate() = runBlocking {
        val initial = repository.saveDraft(0, choices("食堂"))
        val created = repository.createTemplate("餐饮", initial.revision)
        val edited = repository.saveDraft(created.draft.revision, choices("水饺"))
        rejectDraftWrites()

        expectFailure<RuntimeException> { repository.updateTemplateFromDraft(edited.revision) }

        assertEquals(created.template, repository.observeTemplates().first().single())
        assertEquals(edited, repository.observeDraft().first())
    }

    @Test
    fun templatesDraftSourceAndSourceSnapshotSurviveDatabaseReopen() = runBlocking {
        val name = "suixuan-template-test-${UUID.randomUUID()}.db"
        var current: SuixuanDatabase? = null
        try {
            val first = SuixuanDatabase.open(context, name)
            current = first
            val before = SuixuanRepository(first)
            val draft = before.saveDraft(0, choices("食堂", "面馆"))
            val template = before.createTemplate("餐饮", draft.revision)
            val historical = before.commit(DrawEngine(RandomSource { 0 }).generate(DrawRequest(
                "persisted-template-draw", ToolType.WHEEL, template.draft.items,
                sourceTemplate = template.draft.sourceTemplate,
            )))
            first.close()

            val reopened = SuixuanDatabase.open(context, name)
            current = reopened
            val after = SuixuanRepository(reopened)
            assertEquals(listOf(template.template), after.observeTemplates().first())
            assertEquals(template.draft, after.observeDraft().first())
            assertEquals(historical, after.find("persisted-template-draw"))
        } finally {
            current?.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun oldVersionOneSnapshotHasNoSourceAndNewSnapshotRoundTripsSource() {
        val old = SnapshotCodec.decode(legacySnapshot)
        assertNull(old.request.sourceTemplate)
        assertEquals("旧候选", old.displayText)

        val withSource = old.copy(request = old.request.copy(sourceTemplate = TemplateRef("source-one", 4, "原名称")))
        val encoded = SnapshotCodec.encode(withSource)
        assertTrue(encoded.contains("\"snapshotVersion\":3"))
        assertEquals(withSource, SnapshotCodec.decode(encoded))
    }

    @Test
    fun exactVersionOneDatabaseMigratesThroughTwoToThreeWithoutLosingOldData() = runBlocking {
        verifyLegacyMigration(1)
    }

    @Test
    fun exactVersionTwoDatabaseMigratesToThreeWithoutLosingConfigurationOrOldSnapshot() = runBlocking {
        verifyLegacyMigration(2)
    }

    private suspend fun verifyLegacyMigration(version: Int) {
        val name = "suixuan-template-migration-test-${UUID.randomUUID()}.db"
        var upgraded: SuixuanDatabase? = null
        try {
            createLegacyDatabase(name, version)
            val opened = SuixuanDatabase.open(context, name)
            upgraded = opened
            val migrated = SuixuanRepository(opened)
            val oldResult = SnapshotCodec.decode(legacySnapshot)
            assertTrue(migrated.observeTemplates().first().isEmpty())
            assertEquals(DraftState(9, choices("旧候选")), migrated.observeDraft().first())
            val oldHistory = requireNotNull(migrated.find("legacy-draw"))
            assertEquals(StoredDraw(55, oldResult, 123), oldHistory)
            assertNull(oldHistory.result.request.sourceTemplate)
            assertEquals(if (version == 1) ToolConfiguration() else ToolConfiguration(4, 2, true, choices("旧答案")),
                migrated.observeToolConfiguration().first())
            assertEquals(5, opened.openHelper.readableDatabase.version)

            val created = migrated.createTemplate("迁移后可创建", 9)
            assertEquals(10L, created.draft.revision)
            assertEquals(oldHistory, migrated.commit(oldResult))
            assertEquals(listOf(oldHistory), migrated.observeHistory().first())
        } finally {
            upgraded?.close()
            context.deleteDatabase(name)
        }
    }

    private fun createLegacyDatabase(name: String, version: Int) {
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { legacy ->
            // These SQL definitions and identities are from the committed 1.json and 2.json.
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `wheel_draft` (`singletonId` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `itemsJson` TEXT NOT NULL, PRIMARY KEY(`singletonId`))")
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `draw_history` (`sequence` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `drawId` TEXT NOT NULL, `snapshotJson` TEXT NOT NULL, `committedAtMillis` INTEGER NOT NULL)")
            legacy.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_draw_history_drawId` ON `draw_history` (`drawId`)")
            if (version == 2) {
                legacy.execSQL("CREATE TABLE IF NOT EXISTS `tool_configuration` (`singletonId` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `diceCount` INTEGER NOT NULL, `useCustomAnswers` INTEGER NOT NULL, `customAnswersJson` TEXT NOT NULL, PRIMARY KEY(`singletonId`))")
                legacy.execSQL("INSERT INTO tool_configuration (singletonId,revision,diceCount,useCustomAnswers,customAnswersJson) VALUES(1,4,2,1,?)",
                    arrayOf<Any>(SnapshotCodec.encodeItems(choices("旧答案"))))
            }
            legacy.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            val identity = if (version == 1) "fdf54b80de286ca50bb08dfd477fa6e4" else "bbf798b7f2a561872bfcd8732efff35e"
            legacy.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42,?)", arrayOf<Any>(identity))
            legacy.execSQL("INSERT INTO wheel_draft (singletonId,revision,itemsJson) VALUES(1,9,?)",
                arrayOf<Any>(SnapshotCodec.encodeItems(choices("旧候选"))))
            legacy.execSQL("INSERT INTO draw_history (sequence,drawId,snapshotJson,committedAtMillis) VALUES(55,'legacy-draw',?,123)",
                arrayOf<Any>(legacySnapshot))
            legacy.version = version
        }
    }

    private fun rejectDraftWrites() {
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_draft_write BEFORE INSERT ON wheel_draft BEGIN SELECT RAISE(ABORT, 'injected draft write failure'); END",
        )
    }

    private fun choices(vararg labels: String): List<ChoiceItem> =
        labels.mapIndexed { index, label -> ChoiceItem("option-$index", label) }

    private suspend inline fun <reified T : Throwable> expectFailure(noinline block: suspend () -> Unit) {
        try {
            block()
        } catch (error: Throwable) {
            if (error is T) return
            throw error
        }
        throw AssertionError("Expected ${T::class.java.simpleName}")
    }

    private val legacySnapshot = """{"snapshotVersion":1,"request":{"id":"legacy-draw","tool":"WHEEL","items":[{"id":"option-0","label":"旧候选","position":0}],"diceCount":1,"createdAtMillis":100},"selectedItemId":"option-0","selectedIndex":0,"values":[],"displayText":"旧候选"}"""
}
