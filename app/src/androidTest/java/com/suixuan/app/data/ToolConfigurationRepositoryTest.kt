package com.suixuan.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suixuan.app.domain.ChoiceItem
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.ToolType
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ToolConfigurationRepositoryTest {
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
    fun newDatabaseHasExplicitDefaultsAndAllowsAnEnabledEmptyCustomPool() = runBlocking {
        assertEquals(ToolConfiguration(), repository.observeToolConfiguration().first())

        val enabled = repository.saveToolConfiguration(0, 2, true, emptyList())
        assertEquals(ToolConfiguration(1, 2, true, emptyList()), enabled)
        assertEquals(enabled, repository.observeToolConfiguration().first())
        assertTrue(repository.observeHistory().first().isEmpty())
    }

    @Test
    fun configurationSaveNormalizesAndRejectsStaleVersionAtomically() = runBlocking {
        val saved = repository.saveToolConfiguration(0, 3, true, answers("  散步  ", "听音乐"))
        assertEquals(1L, saved.revision)
        assertEquals(listOf("散步", "听音乐"), saved.customAnswers.map { it.label })

        var conflicted = false
        try {
            repository.saveToolConfiguration(0, 1, false, answers("读书"))
        } catch (_: ToolConfigurationConflictException) {
            conflicted = true
        }
        assertTrue(conflicted)
        assertEquals(saved, repository.observeToolConfiguration().first())
    }

    @Test
    fun invalidConfigurationDoesNotOverwritePreviouslySavedValues() = runBlocking {
        val saved = repository.saveToolConfiguration(0, 2, true, answers("散步"))

        expectInvalid { repository.saveToolConfiguration(1, 0, false, emptyList()) }
        expectInvalid { repository.saveToolConfiguration(1, 4, false, emptyList()) }
        expectInvalid { repository.saveToolConfiguration(1, 1, true, answers(" ")) }
        expectInvalid { repository.saveToolConfiguration(1, 1, true, answers(" Yes ", "yes")) }
        expectInvalid {
            repository.saveToolConfiguration(1, 1, true,
                List(31) { ChoiceItem("answer-$it", "答案 $it") })
        }
        expectInvalid { repository.saveToolConfiguration(1, 1, true, answers("长".repeat(81))) }
        expectInvalid { repository.saveToolConfiguration(-1, 1, false, emptyList()) }
        assertEquals(saved, repository.observeToolConfiguration().first())

        // Length is measured in Unicode code points, not UTF-16 code units.
        val boundary = repository.saveToolConfiguration(1, 3, true, answers("🎲".repeat(80)))
        assertEquals(2L, boundary.revision)
        assertEquals("🎲".repeat(80), boundary.customAnswers.single().label)
    }

    @Test
    fun configurationSurvivesClosingAndReopeningTheDatabase() = runBlocking {
        val name = "suixuan-config-test-${UUID.randomUUID()}.db"
        var fileDatabase: SuixuanDatabase? = null
        try {
            val firstDatabase = SuixuanDatabase.open(context, name)
            fileDatabase = firstDatabase
            val before = SuixuanRepository(firstDatabase).saveToolConfiguration(0, 3, true, answers("散步", "听音乐"))
            firstDatabase.close()

            val reopened = SuixuanDatabase.open(context, name)
            fileDatabase = reopened
            assertEquals(before, SuixuanRepository(reopened).observeToolConfiguration().first())
        } finally {
            fileDatabase?.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun changingAnswersOrModeDoesNotRewriteHistoricalSnapshot() = runBlocking {
        val initial = repository.saveToolConfiguration(0, 2, true, answers("散步", "听音乐"))
        val result = DrawResult(
            request = DrawRequest("magic-history", ToolType.MAGIC_BALL, initial.customAnswers, createdAtMillis = 100),
            selectedItemId = initial.customAnswers.first().id,
            selectedIndex = 0,
            displayText = "散步",
        )
        val stored = repository.commit(result)

        repository.saveToolConfiguration(initial.revision, 3, false, answers("读书"))

        assertEquals(stored, repository.find("magic-history"))
        assertEquals(listOf("散步", "听音乐"),
            requireNotNull(repository.find("magic-history")).result.request.items.map { it.label })
        assertEquals("散步", requireNotNull(repository.find("magic-history")).result.displayText)
    }

    @Test
    fun migrationFromVersionOnePreservesDraftHistoryAndAddsDefaultConfiguration() = runBlocking {
        val name = "suixuan-migration-test-${UUID.randomUUID()}.db"
        val oldItems = listOf(ChoiceItem("legacy-option", "旧候选"))
        val oldResult = DrawResult(
            request = DrawRequest("legacy-draw", ToolType.WHEEL, oldItems, createdAtMillis = 100),
            selectedItemId = "legacy-option", selectedIndex = 0, displayText = "旧候选",
        )
        var upgraded: SuixuanDatabase? = null
        try {
            createVersionOneDatabase(name, oldItems, oldResult)
            val opened = SuixuanDatabase.open(context, name)
            upgraded = opened
            val migrated = SuixuanRepository(opened)

            assertEquals(ToolConfiguration(), migrated.observeToolConfiguration().first())
            assertEquals(DraftState(7, oldItems), migrated.observeDraft().first())
            assertEquals(StoredDraw(42, oldResult, 321), migrated.find("legacy-draw"))
            assertEquals(4, opened.openHelper.readableDatabase.version)

            val saved = migrated.saveToolConfiguration(0, 3, true, answers("新答案"))
            assertEquals(1L, saved.revision)
            assertEquals(StoredDraw(42, oldResult, 321), migrated.commit(oldResult))
            assertEquals(1, migrated.observeHistory().first().size)
        } finally {
            upgraded?.close()
            context.deleteDatabase(name)
        }
    }

    private fun createVersionOneDatabase(name: String, oldItems: List<ChoiceItem>, oldResult: DrawResult) {
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { legacy ->
            // Exact v1 tables and identity from the committed Room 1.json schema.
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `wheel_draft` (`singletonId` INTEGER NOT NULL, `revision` INTEGER NOT NULL, `itemsJson` TEXT NOT NULL, PRIMARY KEY(`singletonId`))")
            legacy.execSQL("CREATE TABLE IF NOT EXISTS `draw_history` (`sequence` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `drawId` TEXT NOT NULL, `snapshotJson` TEXT NOT NULL, `committedAtMillis` INTEGER NOT NULL)")
            legacy.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_draw_history_drawId` ON `draw_history` (`drawId`)")
            legacy.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            legacy.execSQL("INSERT INTO room_master_table (id,identity_hash) VALUES(42, 'fdf54b80de286ca50bb08dfd477fa6e4')")
            legacy.execSQL("INSERT INTO wheel_draft (singletonId,revision,itemsJson) VALUES(?,?,?)",
                arrayOf<Any>(1, 7L, SnapshotCodec.encodeItems(oldItems)))
            legacy.execSQL("INSERT INTO draw_history (sequence,drawId,snapshotJson,committedAtMillis) VALUES(?,?,?,?)",
                arrayOf<Any>(42L, oldResult.request.id, SnapshotCodec.encode(oldResult), 321L))
            legacy.version = 1
        }
    }

    private fun answers(vararg labels: String): List<ChoiceItem> =
        labels.mapIndexed { index, label -> ChoiceItem("answer-$index", label) }

    private suspend fun expectInvalid(block: suspend () -> Unit) {
        var rejected = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Expected configuration validation to reject the input", rejected)
    }
}
