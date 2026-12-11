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
import com.suixuan.app.domain.RoundDrawRef
import com.suixuan.app.domain.TemplateRef
import com.suixuan.app.domain.ToolType
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawRoundRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: SuixuanDatabase
    private lateinit var repository: SuixuanRepository

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SuixuanDatabase::class.java).build()
        repository = SuixuanRepository(database)
    }

    @After fun tearDown() = database.close()

    @Test fun explicitStartFreezesSavedTemplateAndLeavesOrdinaryDraftUntouched() = runBlocking {
        assertNull(repository.observeRound().first())
        val template = template()
        val draft = repository.observeDraft().first()
        val started = repository.startRound(template.id, template.revision, null, null)
        assertEquals(1L, started.revision)
        assertEquals(TemplateRef(template.id, template.revision, template.name), started.source)
        assertEquals(template.items, started.items)
        assertEquals(template.items, started.remaining)
        assertTrue(started.pickedIds.isEmpty())
        assertEquals(started, repository.observeRound().first())
        assertEquals(draft, repository.observeDraft().first())
        assertTrue(repository.observeHistory().first().isEmpty())
    }

    @Test fun staleSourceAndStaleRoundCannotPartiallyReplaceTheCurrentRound() = runBlocking {
        val template = template()
        val original = repository.startRound(template.id, 1, null, null)
        repository.updateTemplate(template.id, 1, "新版来源", choices("新甲", "新乙"))
        expectFailure<TemplateConflictException> {
            repository.startRound(template.id, 1, original.id, original.revision)
        }
        expectFailure<TemplateNotFoundException> {
            repository.startRound("deleted-template", 1, original.id, original.revision)
        }
        expectFailure<RoundConflictException> { repository.startRound(template.id, 2, null, null) }
        expectFailure<IllegalArgumentException> { repository.startRound(template.id, 2, original.id, null) }
        assertEquals(original, repository.observeRound().first())
        val replacement = repository.startRound(template.id, 2, original.id, original.revision)
        assertNotEquals(original.id, replacement.id)
        assertEquals(original.revision + 1, replacement.revision)
        assertEquals(choices("新甲", "新乙"), replacement.items)
    }

    @Test fun eachCommitConsumesOneStableIdAndExhaustionHasNoDuplicates() = runBlocking {
        val template = template()
        var current = repository.startRound(template.id, 1, null, null)
        val original = current
        val picks = mutableListOf<String>()
        repeat(3) { index ->
            val result = result(current, "draw-$index", if (index == 0) 1 else 0)
            picks += requireNotNull(result.selectedItemId)
            val previous = current
            current = repository.commitRoundDraw(current.id, current.revision, result)
            assertEquals(previous.revision + 1, current.revision)
            assertEquals(original.items, current.items)
            assertEquals(picks, current.pickedIds)
            assertEquals(original.items.filterNot { it.id in picks }, current.remaining)
            assertEquals(index + 1, repository.find(result.request.id)!!.result.request.round!!.drawNumber)
        }
        assertTrue(current.remaining.isEmpty())
        assertEquals(3, current.pickedIds.toSet().size)
        assertEquals(3, repository.historyPage(ToolType.WHEEL).records.size)
        val old = result(original, "not-a-new-draw")
        expectFailure<RoundConflictException> { repository.commitRoundDraw(current.id, current.revision, old) }
        assertEquals(current, repository.observeRound().first())
        assertEquals(3, repository.observeHistoryOverview().first().totalCount)
    }

    @Test fun identicalRetryReturnsCurrentRoundAfterLaterDrawWithoutReconsuming() = runBlocking {
        val original = start()
        val firstResult = result(original, "first")
        val first = repository.commitRoundDraw(original.id, original.revision, firstResult)
        val second = repository.commitRoundDraw(first.id, first.revision, result(first, "second"))
        assertEquals(second, repository.commitRoundDraw(original.id, original.revision, firstResult))
        assertEquals(2, repository.observeHistoryOverview().first().totalCount)
        val changedSameId = result(original, "first", 1)
        expectFailure<DrawConflictException> {
            repository.commitRoundDraw(original.id, original.revision, changedSameId)
        }
        expectFailure<RoundConflictException> {
            repository.commitRoundDraw(original.id, original.revision, result(original, "stale-new-id"))
        }
        assertEquals(second, repository.observeRound().first())
    }

    @Test fun remainingSnapshotSourceAndDrawNumberAreCheckedInsideTheTransaction() = runBlocking {
        val original = start()
        val first = repository.commitRoundDraw(original.id, original.revision, result(original, "first"))
        val valid = result(first, "next")
        val wrongOrder = DrawEngine(RandomSource { 0 }).generate(valid.request.copy(items = first.remaining.reversed()))
        val wrongSource = valid.copy(request = valid.request.copy(sourceTemplate = first.source.copy(revision = 99)))
        val wrongNumber = valid.copy(request = valid.request.copy(round = RoundDrawRef(first.id, 1)))
        val includesPicked = DrawEngine(RandomSource { 0 }).generate(valid.request.copy(items = original.items))
        listOf(wrongOrder, wrongSource, wrongNumber, includesPicked).forEach { invalid ->
            expectFailure<RoundConflictException> { repository.commitRoundDraw(first.id, first.revision, invalid) }
        }
        expectFailure<IllegalArgumentException> {
            repository.commitRoundDraw(first.id, first.revision, valid.copy(selectedItemId = "not-in-pool"))
        }
        assertEquals(first, repository.observeRound().first())
        assertEquals(1, repository.observeHistoryOverview().first().totalCount)
    }

    @Test fun historyInsertFailureRollsBackConsumptionAndRetryUsesTheSameResult() = runBlocking {
        val original = start()
        val result = result(original, "rollback-result")
        database.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_round_history BEFORE INSERT ON draw_history BEGIN SELECT RAISE(ABORT, 'injected history failure'); END")
        expectFailure<android.database.sqlite.SQLiteException> {
            repository.commitRoundDraw(original.id, original.revision, result)
        }
        assertEquals(original, repository.observeRound().first())
        assertTrue(repository.observeHistory().first().isEmpty())
        database.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_round_history")
        val committed = repository.commitRoundDraw(original.id, original.revision, result)
        assertEquals(listOf(result.selectedItemId), committed.pickedIds)
        assertEquals(result, repository.find(result.request.id)!!.result)
    }

    @Test fun concurrentCommitsOfOneRevisionHaveExactlyOneWinner() = runBlocking {
        val original = start()
        val outcomes = coroutineScope {
            listOf("racing-first", "racing-second").map { id ->
                async(Dispatchers.IO) {
                    runCatching { repository.commitRoundDraw(original.id, original.revision, result(original, id)) }
                }
            }.map { it.await() }
        }
        assertEquals(1, outcomes.count { it.isSuccess })
        assertTrue(outcomes.single { it.isFailure }.exceptionOrNull() is RoundConflictException)
        assertEquals(1, repository.observeRound().first()!!.pickedIds.size)
        assertEquals(1, repository.observeHistoryOverview().first().totalCount)
    }

    @Test fun editedOrDeletedTemplateDoesNotChangeExistingRoundOrItsExplicitRestart() = runBlocking {
        val original = start()
        val saved = result(original, "frozen-source")
        val used = repository.commitRoundDraw(original.id, original.revision, saved)
        val changed = repository.updateTemplate(original.source.id, original.source.revision,
            "后来的名称", choices("后来的选项"))
        repository.deleteTemplate(changed.id, changed.revision)
        val restarted = repository.restartRound(used.id, used.revision)
        assertNotEquals(used.id, restarted.id)
        assertEquals(used.revision + 1, restarted.revision)
        assertEquals(original.source, restarted.source)
        assertEquals(original.items, restarted.remaining)
        assertTrue(restarted.pickedIds.isEmpty())
        assertEquals(saved, repository.find(saved.request.id)!!.result)
        expectFailure<RoundConflictException> { repository.restartRound(used.id, used.revision) }
        expectFailure<RoundConflictException> { repository.commitRoundDraw(used.id, used.revision, saved) }
        assertEquals(restarted, repository.observeRound().first())
    }

    @Test fun clearingHistoryKeepsRoundAndRetryReceiptsWithoutResurrectingDeletedRecords() = runBlocking {
        val original = start()
        val saved = result(original, "clear-round-result")
        val used = repository.commitRoundDraw(original.id, original.revision, saved)
        repository.clearHistory()
        assertEquals(used, repository.observeRound().first())
        assertEquals(used, repository.commitRoundDraw(original.id, original.revision, saved))
        assertNull(repository.find(saved.request.id))
        assertTrue(repository.observeHistory().first().isEmpty())
        val next = repository.commitRoundDraw(used.id, used.revision, result(used, "after-clear"))
        assertEquals(2, next.pickedIds.size)
        assertEquals(1, repository.observeHistoryOverview().first().totalCount)
    }

    @Test fun latestOrdinaryResultsExcludeRoundWinnersWhileWheelHistoryIncludesBoth() = runBlocking {
        val original = start()
        val ordinary = DrawEngine(RandomSource { 0 }).generate(DrawRequest("ordinary-wheel", ToolType.WHEEL, original.items))
        repository.commit(ordinary)
        val saved = result(original, "round-winner")
        expectFailure<IllegalArgumentException> { repository.commit(saved) }
        assertTrue(repository.observeRound().first()!!.pickedIds.isEmpty())
        repository.commitRoundDraw(original.id, original.revision, saved)
        assertEquals(listOf(ordinary), repository.latestResults().map { it.result })
        assertEquals(listOf(saved, ordinary), repository.historyPage(ToolType.WHEEL).records.map { it.result })
        assertFalse(database.dao().find(ordinary.request.id)!!.isRound)
        assertTrue(database.dao().find(saved.request.id)!!.isRound)
        repository.clearHistory()
        assertTrue(repository.latestResults().isEmpty())
    }

    @Test fun historyCapacityTrimDoesNotEraseRoundRetryReceipts() = runBlocking {
        val original = start()
        val saved = result(original, "trimmed-round-draw")
        val used = repository.commitRoundDraw(original.id, original.revision, saved)
        database.withTransaction {
            repeat(999) { index ->
                val ordinary = DrawEngine(RandomSource { 0 }).generate(DrawRequest("trim-seed-$index", ToolType.COIN))
                database.dao().insertHistory(HistoryEntity(drawId = ordinary.request.id,
                    snapshotJson = SnapshotCodec.encode(ordinary), committedAtMillis = 1, tool = ToolType.COIN.name))
            }
        }
        repository.commit(DrawEngine(RandomSource { 0 }).generate(DrawRequest("trim-newest", ToolType.COIN)))
        assertNull(repository.find(saved.request.id))
        assertEquals(1000, repository.observeHistoryOverview().first().totalCount)
        assertEquals(used, repository.commitRoundDraw(original.id, original.revision, saved))
        assertNull(repository.find(saved.request.id))
        assertEquals(1000, repository.observeHistoryOverview().first().totalCount)
    }

    @Test fun reopenRestoresFrozenInputOrderedPicksAndIdempotencyReceipt() = runBlocking {
        val name = "round-reopen-${UUID.randomUUID()}.db"
        var opened: SuixuanDatabase? = null
        try {
            val first = SuixuanDatabase.open(context, name)
            opened = first
            val before = SuixuanRepository(first)
            val draft = before.saveDraft(0, choices("甲", "乙", "丙"))
            val template = before.createTemplate("重开测试", draft.revision).template
            val original = before.startRound(template.id, 1, null, null)
            val saved = result(original, "persisted-round-result", 2)
            val used = before.commitRoundDraw(original.id, original.revision, saved)
            first.close()
            val second = SuixuanDatabase.open(context, name)
            opened = second
            val after = SuixuanRepository(second)
            assertEquals(used, after.observeRound().first())
            assertEquals(used, after.commitRoundDraw(original.id, original.revision, saved))
            assertEquals(saved, after.find(saved.request.id)!!.result)
            assertEquals(1, after.observeHistoryOverview().first().totalCount)
        } finally {
            opened?.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun exactVersionFourMigrationPreservesAllOldDataAndStartsWithoutAnImplicitRound() = runBlocking {
        val name = "round-migration-${UUID.randomUUID()}.db"
        val items = choices("迁移甲", "迁移乙")
        val source = TemplateRef("legacy-source", 3, "旧模板")
        val saved = DrawEngine(RandomSource { 1 }).generate(DrawRequest("legacy-v4-draw", ToolType.WHEEL,
            items, createdAtMillis = 100, sourceTemplate = source))
        val oldSnapshot = JSONObject(SnapshotCodec.encode(saved)).apply {
            put("snapshotVersion", 2)
            getJSONObject("request").remove("round")
        }.toString()
        var opened: SuixuanDatabase? = null
        try {
            createVersionFourDatabase(name, source, items, oldSnapshot)
            val migrated = SuixuanDatabase.open(context, name)
            opened = migrated
            val after = SuixuanRepository(migrated)
            assertEquals(DraftState(8, items, source), after.observeDraft().first())
            assertEquals(ToolConfiguration(9, 3, true, choices("旧答案")), after.observeToolConfiguration().first())
            assertEquals(DecisionTemplate(source.id, source.name, 3, items, 99), after.observeTemplates().first().single())
            val history = after.find(saved.request.id)!!
            assertEquals(55L, history.sequence)
            assertEquals(77L, history.committedAtMillis)
            assertEquals(saved, history.result)
            val entity = migrated.dao().find(saved.request.id)!!
            assertEquals(oldSnapshot, entity.snapshotJson)
            assertFalse(entity.isRound)
            assertEquals(ToolType.WHEEL.name, entity.tool)
            assertNull(after.observeRound().first())
            assertEquals(listOf(history), after.latestResults())
            assertEquals(5, migrated.openHelper.readableDatabase.version)
            val started = after.startRound(source.id, 3, null, null)
            val newHistory = result(started, "after-v5-upgrade")
            after.commitRoundDraw(started.id, started.revision, newHistory)
            assertEquals(56L, after.find(newHistory.request.id)!!.sequence)
            assertEquals(listOf(history), after.latestResults())
        } finally {
            opened?.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun snapshotVersionThreeRoundTripsAndVersionsOneAndTwoHaveNoRoundMetadata() {
        val items = choices("甲", "乙")
        val source = TemplateRef("source", 1, "来源")
        val round = DrawRound("round", source, items, emptyList(), 1)
        val current = result(round, "snapshot-result")
        assertEquals(current, SnapshotCodec.decode(SnapshotCodec.encode(current)))
        assertEquals(3, JSONObject(SnapshotCodec.encode(current)).getInt("snapshotVersion"))
        listOf(1, 2).forEach { version ->
            val legacy = JSONObject(SnapshotCodec.encode(current)).apply {
                put("snapshotVersion", version)
                getJSONObject("request").remove("round")
                if (version == 1) getJSONObject("request").remove("sourceTemplate")
            }
            val decoded = SnapshotCodec.decode(legacy.toString())
            assertNull(decoded.request.round)
            assertEquals(if (version == 1) null else source, decoded.request.sourceTemplate)
            assertEquals(current.displayText, decoded.displayText)
        }
    }

    private suspend fun template(): DecisionTemplate {
        val draft = repository.observeDraft().first()
        val saved = repository.saveDraft(draft.revision, choices("甲", "乙", "丙"))
        return repository.createTemplate("轮次来源", saved.revision).template
    }

    private suspend fun start(): DrawRound {
        val template = template()
        return repository.startRound(template.id, template.revision, null, null)
    }

    private fun choices(vararg labels: String) = labels.mapIndexed { index, label -> ChoiceItem("choice-$index", label) }

    private fun result(round: DrawRound, id: String, index: Int = 0): DrawResult =
        DrawEngine(RandomSource { index }).generate(DrawRequest(id, ToolType.WHEEL,
            round.remaining, createdAtMillis = 123, sourceTemplate = round.source,
            round = RoundDrawRef(round.id, round.pickedIds.size + 1)))

    private fun createVersionFourDatabase(name: String, source: TemplateRef, items: List<ChoiceItem>, snapshot: String) {
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            old.execSQL("CREATE TABLE IF NOT EXISTS `wheel_draft` (`singletonId` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `itemsJson` TEXT NOT NULL, `sourceTemplateId` TEXT, `sourceTemplateRevision` INTEGER, `sourceTemplateName` TEXT, PRIMARY KEY(`singletonId`))")
            old.execSQL("CREATE TABLE IF NOT EXISTS `draw_history` (`sequence` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `drawId` TEXT NOT NULL, `snapshotJson` TEXT NOT NULL, `committedAtMillis` INTEGER NOT NULL, `tool` TEXT NOT NULL DEFAULT 'WHEEL')")
            old.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_draw_history_drawId` ON `draw_history` (`drawId`)")
            old.execSQL("CREATE INDEX IF NOT EXISTS `index_draw_history_tool_sequence` ON `draw_history` (`tool`, `sequence`)")
            old.execSQL("CREATE TABLE IF NOT EXISTS `tool_configuration` (`singletonId` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `diceCount` INTEGER NOT NULL, `useCustomAnswers` INTEGER NOT NULL, `customAnswersJson` TEXT NOT NULL, PRIMARY KEY(`singletonId`))")
            old.execSQL("CREATE TABLE IF NOT EXISTS `decision_templates` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `revision` INTEGER NOT NULL, `itemsJson` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            old.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_decision_templates_nameKey` ON `decision_templates` (`nameKey`)")
            old.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            old.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42,'67af8d5ea10f55aef25489ea5ff4404d')")
            old.execSQL("INSERT INTO wheel_draft (singletonId,revision,itemsJson,sourceTemplateId,sourceTemplateRevision,sourceTemplateName) VALUES(1,8,?,?,?,?)",
                arrayOf<Any>(SnapshotCodec.encodeItems(items), source.id, source.revision, source.name))
            old.execSQL("INSERT INTO tool_configuration (singletonId,revision,diceCount,useCustomAnswers,customAnswersJson) VALUES(1,9,3,1,?)",
                arrayOf<Any>(SnapshotCodec.encodeItems(choices("旧答案"))))
            old.execSQL("INSERT INTO decision_templates (id,name,nameKey,revision,itemsJson,updatedAtMillis) VALUES(?,?,?,3,?,99)",
                arrayOf<Any>(source.id, source.name, source.name, SnapshotCodec.encodeItems(items)))
            old.execSQL("INSERT INTO draw_history (sequence,drawId,snapshotJson,committedAtMillis,tool) VALUES(55,?,?,77,'WHEEL')",
                arrayOf<Any>("legacy-v4-draw", snapshot))
            old.version = 4
        }
    }

    private suspend inline fun <reified T : Throwable> expectFailure(noinline action: suspend () -> Unit) {
        try {
            action()
        } catch (failure: Throwable) {
            if (failure is T) return
            throw AssertionError("Expected ${T::class.java.simpleName}, got ${failure::class.java.simpleName}", failure)
        }
        throw AssertionError("Expected ${T::class.java.simpleName}")
    }
}
