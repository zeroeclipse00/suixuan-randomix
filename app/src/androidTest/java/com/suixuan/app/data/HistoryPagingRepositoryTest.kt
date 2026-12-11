package com.suixuan.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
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
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryPagingRepositoryTest {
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
    fun emptyHistoryHasNoAnchorCursorOrLatestResults() = runBlocking {
        assertEquals(HistoryOverview(), repository.observeHistoryOverview().first())
        assertEquals(HistoryPage(emptyList(), null, 0, 0, null), repository.historyPage())
        assertEquals(HistoryPage(emptyList(), null, 0, 0, null), repository.historyPage(ToolType.COIN))
        assertTrue(repository.latestResults().isEmpty())
    }

    @Test
    fun keysetPagesHaveNoDuplicatesOrGapsWhenEveryTimestampIsIdentical() = runBlocking {
        val original = List(47) { result("same-time-$it", ToolType.WHEEL) }
        seed(original)
        val records = mutableListOf<StoredDraw>()
        var cursor: HistoryCursor? = null
        do {
            val page = repository.historyPage(cursor = cursor, pageSize = 7)
            assertEquals(47, page.totalCount)
            assertEquals(47, page.filteredCount)
            assertEquals(47L, page.anchorSequence)
            assertTrue(page.records.size <= 7)
            records += page.records
            cursor = page.nextCursor
        } while (cursor != null)

        assertEquals(original.asReversed(), records.map { it.result })
        assertEquals(47, records.map { it.sequence }.toSet().size)
        assertEquals((47L downTo 1L).toList(), records.map { it.sequence })
        assertTrue(records.all { it.committedAtMillis == 77L })
    }

    @Test
    fun toolFilterIsAppliedInSqlAcrossAllPagesWithSeparateCounts() = runBlocking {
        val original = List(51) { result("mixed-$it", ToolType.entries[it % ToolType.entries.size]) }
        seed(original)
        val records = mutableListOf<StoredDraw>()
        val expected = original.filter { it.request.tool == ToolType.COIN }.asReversed()
        var cursor: HistoryCursor? = null
        do {
            val page = repository.historyPage(ToolType.COIN, cursor, 4)
            assertEquals(51, page.totalCount)
            assertEquals(expected.size, page.filteredCount)
            assertTrue(page.records.all { it.result.request.tool == ToolType.COIN })
            page.nextCursor?.let { assertEquals(ToolType.COIN, it.tool) }
            records += page.records
            cursor = page.nextCursor
        } while (cursor != null)
        assertEquals(expected, records.map { it.result })
    }

    @Test
    fun invalidPageSizesAndCrossToolOrInvalidSequenceCursorsAreRejected() = runBlocking {
        seed(List(6) { result("coin-$it", ToolType.COIN) })
        val cursor = requireNotNull(repository.historyPage(ToolType.COIN, pageSize = 2).nextCursor)
        expectInvalid { repository.historyPage(pageSize = 0) }
        expectInvalid { repository.historyPage(pageSize = 101) }
        expectInvalid { repository.historyPage(ToolType.DICE, cursor) }
        expectInvalid { repository.historyPage(null, cursor) }
        expectInvalid { repository.historyPage(ToolType.COIN, cursor.copy(anchorSequence = 0)) }
        expectInvalid { repository.historyPage(ToolType.COIN, cursor.copy(beforeSequence = 0)) }
        expectInvalid { repository.historyPage(ToolType.COIN, cursor.copy(beforeSequence = cursor.anchorSequence + 1)) }
        assertEquals(1, repository.historyPage(pageSize = 1).records.size)
        assertEquals(6, repository.historyPage(pageSize = 100).records.size)
    }

    @Test
    fun insertsBetweenPagesDoNotEnterExistingAnchorOrInflateAnchoredCounts() = runBlocking {
        val original = List(12) { result("anchored-$it", ToolType.WHEEL) }
        seed(original)
        val first = repository.historyPage(pageSize = 5)
        repository.commit(result("newer-one", ToolType.COIN))
        repository.commit(result("newer-two", ToolType.LETTER))
        assertEquals(HistoryOverview(14, 14), repository.observeHistoryOverview().first())

        val records = first.records.toMutableList()
        var cursor = first.nextCursor
        while (cursor != null) {
            val page = repository.historyPage(cursor = cursor, pageSize = 5)
            assertEquals(12L, page.anchorSequence)
            assertEquals(12, page.totalCount)
            records += page.records
            cursor = page.nextCursor
        }
        assertEquals(original.asReversed(), records.map { it.result })
        val refreshed = repository.historyPage(pageSize = 5)
        assertEquals(14L, refreshed.anchorSequence)
        assertEquals(14, refreshed.totalCount)
        assertEquals("newer-two", refreshed.records.first().result.request.id)
    }

    @Test
    fun clearMakesExistingCursorEmptyWithoutDeletingDraftConfigurationOrTemplates() = runBlocking {
        val draft = repository.saveDraft(0, listOf(ChoiceItem("choice", "保留候选")))
        val template = repository.createTemplate("保留模板", draft.revision)
        val configuration = repository.saveToolConfiguration(0, 3, true, listOf(ChoiceItem("answer", "保留答案")))
        seed(List(8) { result("clear-$it", ToolType.COIN) })
        val first = repository.historyPage(ToolType.COIN, pageSize = 3)

        repository.clearHistory()
        val after = repository.historyPage(ToolType.COIN, requireNotNull(first.nextCursor), 3)

        assertTrue(after.records.isEmpty())
        assertEquals(0, after.totalCount)
        assertEquals(0, after.filteredCount)
        assertEquals(first.anchorSequence, after.anchorSequence)
        assertNull(after.nextCursor)
        assertNull(repository.historyPage().anchorSequence)
        assertEquals(HistoryOverview(), repository.observeHistoryOverview().first())
        assertTrue(repository.latestResults().isEmpty())
        assertEquals(template.draft, repository.observeDraft().first())
        assertEquals(listOf(template.template), repository.observeTemplates().first())
        assertEquals(configuration, repository.observeToolConfiguration().first())
    }

    @Test
    fun capacityTrimmingCreatesNoDuplicatesOrResurrectedRowsWithinAnOldAnchor() = runBlocking {
        seed(List(1000) { result("capacity-$it", ToolType.WHEEL) })
        val first = repository.historyPage(pageSize = 10)
        repository.commit(result("capacity-newest", ToolType.WHEEL))

        val records = first.records.toMutableList()
        var cursor = first.nextCursor
        while (cursor != null) {
            val page = repository.historyPage(cursor = cursor, pageSize = 100)
            assertEquals(999, page.totalCount)
            assertEquals(1000L, page.anchorSequence)
            records += page.records
            cursor = page.nextCursor
        }
        assertEquals(999, records.size)
        assertEquals(999, records.map { it.sequence }.toSet().size)
        assertEquals((1000L downTo 2L).toList(), records.map { it.sequence })
        assertEquals(HistoryOverview(1000, 1001), repository.observeHistoryOverview().first())
        assertEquals("capacity-newest", repository.historyPage().records.first().result.request.id)
        assertNull(repository.find("capacity-0"))
    }

    @Test
    fun startupLatestResultsReturnsOnlyTheNewestRecordForEachTool() = runBlocking {
        val original = ToolType.entries.flatMap { tool -> List(3) { result("latest-${tool.name}-$it", tool) } }
        seed(original)
        val latest = repository.latestResults()
        assertEquals(5, latest.size)
        assertEquals(ToolType.entries.toSet(), latest.map { it.result.request.tool }.toSet())
        assertEquals(original.groupBy { it.request.tool }.mapValues { it.value.last() },
            latest.associate { it.result.request.tool to it.result })
        assertEquals(latest.map { it.sequence }.sortedDescending(), latest.map { it.sequence })
    }

    @Test
    fun overviewFilteredPageAndLatestQueriesDoNotDecodeUnrequestedOldSnapshots() = runBlocking {
        database.dao().insertHistory(HistoryEntity(
            drawId = "unread-old-snapshot", snapshotJson = "not a valid snapshot", committedAtMillis = 77, tool = ToolType.WHEEL.name,
        ))
        seed(listOf(result("valid-wheel", ToolType.WHEEL), result("valid-coin", ToolType.COIN)))

        assertEquals(HistoryOverview(3, 3), repository.observeHistoryOverview().first())
        val page = repository.historyPage(pageSize = 2)
        assertEquals(listOf("valid-coin", "valid-wheel"), page.records.map { it.result.request.id })
        assertTrue(page.nextCursor != null) // The extra SQL row is not decoded.
        val filtered = repository.historyPage(ToolType.COIN, pageSize = 1)
        assertEquals(listOf("valid-coin"), filtered.records.map { it.result.request.id })
        assertEquals(3, filtered.totalCount)
        assertEquals(1, filtered.filteredCount)
        assertEquals(setOf("valid-coin", "valid-wheel"), repository.latestResults().map { it.result.request.id }.toSet())
    }

    @Test
    fun exactVersionThreeDatabaseBackfillsAllToolsAndPreservesEverySnapshotAndOtherTable() = runBlocking {
        val name = "suixuan-history-migration-test-${UUID.randomUUID()}.db"
        val source = TemplateRef("legacy-template", 2, "旧模板")
        val legacy = ToolType.entries.mapIndexed { index, tool ->
            val generated = result("legacy-${tool.name}", tool).let {
                if (tool == ToolType.WHEEL) it.copy(request = it.request.copy(sourceTemplate = source)) else it
            }
            val snapshot = if (tool == ToolType.COIN || tool == ToolType.DICE) {
                JSONObject(SnapshotCodec.encode(generated)).apply {
                    put("snapshotVersion", 1)
                    getJSONObject("request").remove("sourceTemplate")
                }.toString()
            } else SnapshotCodec.encode(generated)
            LegacyHistory((index + 1) * 10L, generated, snapshot)
        }
        var upgraded: SuixuanDatabase? = null
        try {
            createVersionThreeDatabase(name, legacy, source)
            val opened = SuixuanDatabase.open(context, name)
            upgraded = opened
            val migrated = SuixuanRepository(opened)
            assertEquals(HistoryOverview(5, 50), migrated.observeHistoryOverview().first())
            assertEquals(5, opened.openHelper.readableDatabase.version)
            assertEquals(source, migrated.observeDraft().first().sourceTemplate)
            assertEquals(7L, migrated.observeDraft().first().revision)
            assertEquals(ToolConfiguration(4, 3, true, listOf(ChoiceItem("old-answer", "旧答案"))),
                migrated.observeToolConfiguration().first())
            assertEquals("旧模板", migrated.observeTemplates().first().single().name)
            legacy.forEach { previous ->
                val entity = requireNotNull(opened.dao().find(previous.result.request.id))
                assertEquals(previous.sequence, entity.sequence)
                assertEquals(77L, entity.committedAtMillis)
                assertEquals(previous.snapshot, entity.snapshotJson)
                assertEquals(previous.result.request.tool.name, entity.tool)
                assertEquals(previous.result, requireNotNull(migrated.find(entity.drawId)).result)
            }
            assertEquals(5, migrated.latestResults().size)
            ToolType.entries.forEach { tool ->
                val page = migrated.historyPage(tool, pageSize = 2)
                assertEquals(1, page.filteredCount)
                assertEquals(tool, page.records.single().result.request.tool)
            }
            val newest = migrated.commit(result("after-upgrade", ToolType.LETTER))
            assertEquals(51L, newest.sequence)
        } finally {
            upgraded?.close()
            context.deleteDatabase(name)
        }
    }

    private suspend fun seed(results: List<DrawResult>) {
        database.withTransaction {
            results.forEach { result ->
                database.dao().insertHistory(HistoryEntity(
                    drawId = result.request.id, snapshotJson = SnapshotCodec.encode(result),
                    committedAtMillis = 77, tool = result.request.tool.name,
                ))
            }
        }
    }

    private fun result(id: String, tool: ToolType): DrawResult = DrawEngine(RandomSource { 0 }).generate(DrawRequest(
        id, tool,
        items = if (tool == ToolType.WHEEL || tool == ToolType.MAGIC_BALL) {
            listOf(ChoiceItem("first", "第一个"), ChoiceItem("second", "第二个"))
        } else emptyList(),
        diceCount = if (tool == ToolType.DICE) 2 else 1,
        createdAtMillis = 100,
    ))

    private data class LegacyHistory(val sequence: Long, val result: DrawResult, val snapshot: String)

    private fun createVersionThreeDatabase(name: String, records: List<LegacyHistory>, source: TemplateRef) {
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { legacy ->
            // Exact definitions and identity of the committed v3 Room schema.
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `wheel_draft` (`singletonId` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `itemsJson` TEXT NOT NULL, `sourceTemplateId` TEXT, `sourceTemplateRevision` INTEGER, `sourceTemplateName` TEXT, PRIMARY KEY(`singletonId`))")
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `draw_history` (`sequence` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `drawId` TEXT NOT NULL, `snapshotJson` TEXT NOT NULL, `committedAtMillis` INTEGER NOT NULL)")
            legacy.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_draw_history_drawId` ON `draw_history` (`drawId`)")
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `tool_configuration` (`singletonId` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `diceCount` INTEGER NOT NULL, `useCustomAnswers` INTEGER NOT NULL, `customAnswersJson` TEXT NOT NULL, PRIMARY KEY(`singletonId`))")
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `decision_templates` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `revision` INTEGER NOT NULL, `itemsJson` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            legacy.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_decision_templates_nameKey` ON `decision_templates` (`nameKey`)")
            legacy.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            legacy.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42,'0ae79a81e11fb52d1853c18c33f067ab')")
            val items = records.first { it.result.request.tool == ToolType.WHEEL }.result.request.items
            legacy.execSQL("INSERT INTO wheel_draft (singletonId,revision,itemsJson,sourceTemplateId,sourceTemplateRevision,sourceTemplateName) VALUES(1,7,?,?,?,?)",
                arrayOf<Any>(SnapshotCodec.encodeItems(items), source.id, source.revision, source.name))
            legacy.execSQL("INSERT INTO tool_configuration (singletonId,revision,diceCount,useCustomAnswers,customAnswersJson) VALUES(1,4,3,1,?)",
                arrayOf<Any>(SnapshotCodec.encodeItems(listOf(ChoiceItem("old-answer", "旧答案")))))
            legacy.execSQL("INSERT INTO decision_templates (id,name,nameKey,revision,itemsJson,updatedAtMillis) VALUES(?,?,?,2,?,99)",
                arrayOf<Any>(source.id, source.name, source.name, SnapshotCodec.encodeItems(items)))
            records.forEach { record ->
                legacy.execSQL("INSERT INTO draw_history (sequence,drawId,snapshotJson,committedAtMillis) VALUES(?,?,?,77)",
                    arrayOf<Any>(record.sequence, record.result.request.id, record.snapshot))
            }
            legacy.version = 3
        }
    }

    private suspend fun expectInvalid(action: suspend () -> Unit) {
        try {
            action()
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected invalid history page arguments to be rejected")
    }
}
