package com.suixuan.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.suixuan.app.domain.ToolType
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

@Entity(tableName = "wheel_draft")
data class DraftEntity(
    @PrimaryKey val singletonId: Int = 1,
    val revision: Long,
    val itemsJson: String,
    val sourceTemplateId: String? = null,
    val sourceTemplateRevision: Long? = null,
    val sourceTemplateName: String? = null,
)

@Entity(tableName = "decision_templates", indices = [Index(value = ["nameKey"], unique = true)])
data class TemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nameKey: String,
    val revision: Long,
    val itemsJson: String,
    val updatedAtMillis: Long,
)

@Entity(tableName = "tool_configuration")
data class ToolConfigurationEntity(
    @PrimaryKey val singletonId: Int = 1,
    val revision: Long,
    val diceCount: Int,
    val useCustomAnswers: Boolean,
    val customAnswersJson: String,
)

@Entity(tableName = "draw_round")
data class DrawRoundEntity(
    @PrimaryKey val singletonId: Int = 1,
    val id: String,
    val sourceTemplateId: String,
    val sourceTemplateRevision: Long,
    val sourceTemplateName: String,
    val itemsJson: String,
    val pickedIdsJson: String,
    val revision: Long,
    val commitsJson: String,
)

@Entity(
    tableName = "draw_history",
    indices = [Index(value = ["drawId"], unique = true), Index(value = ["tool", "sequence"])],
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val drawId: String,
    val snapshotJson: String,
    val committedAtMillis: Long,
    @ColumnInfo(defaultValue = "'WHEEL'") val tool: String,
    @ColumnInfo(defaultValue = "0") val isRound: Boolean = false,
)

@Dao
interface SuixuanDao {
    @Query("SELECT * FROM draw_round WHERE singletonId = 1")
    fun observeRound(): Flow<DrawRoundEntity?>

    @Query("SELECT * FROM draw_round WHERE singletonId = 1")
    suspend fun getRound(): DrawRoundEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun writeRound(round: DrawRoundEntity)

    @Query("SELECT * FROM decision_templates ORDER BY updatedAtMillis DESC, nameKey ASC, id ASC")
    fun observeTemplates(): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM decision_templates WHERE id = :id LIMIT 1")
    suspend fun findTemplate(id: String): TemplateEntity?

    @Query("SELECT * FROM decision_templates WHERE nameKey = :nameKey LIMIT 1")
    suspend fun findTemplateByNameKey(nameKey: String): TemplateEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTemplate(template: TemplateEntity)

    @Update(onConflict = OnConflictStrategy.ABORT)
    suspend fun updateTemplate(template: TemplateEntity): Int

    @Query("DELETE FROM decision_templates WHERE id = :id AND revision = :expectedRevision")
    suspend fun deleteTemplate(id: String, expectedRevision: Long): Int

    @Query("SELECT * FROM tool_configuration WHERE singletonId = 1")
    fun observeToolConfiguration(): Flow<ToolConfigurationEntity?>

    @Query("SELECT * FROM tool_configuration WHERE singletonId = 1")
    suspend fun getToolConfiguration(): ToolConfigurationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun writeToolConfiguration(configuration: ToolConfigurationEntity)

    @Query("SELECT * FROM wheel_draft WHERE singletonId = 1")
    fun observeDraft(): Flow<DraftEntity?>

    @Query("SELECT * FROM wheel_draft WHERE singletonId = 1")
    suspend fun getDraft(): DraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun writeDraft(draft: DraftEntity)

    @Query("SELECT * FROM draw_history ORDER BY sequence DESC")
    fun observeHistory(): Flow<List<HistoryEntity>>

    @Query("SELECT COUNT(*) AS totalCount, MAX(sequence) AS latestSequence FROM draw_history")
    fun observeHistoryOverview(): Flow<HistoryOverview>

    @Query("SELECT COUNT(*) AS totalCount, MAX(sequence) AS latestSequence FROM draw_history")
    suspend fun historyOverview(): HistoryOverview

    @Query("SELECT COUNT(*) FROM draw_history WHERE sequence <= :anchor")
    suspend fun countHistoryAtAnchor(anchor: Long): Int

    @Query("SELECT COUNT(*) FROM draw_history WHERE tool = :tool AND sequence <= :anchor")
    suspend fun countToolHistoryAtAnchor(tool: String, anchor: Long): Int

    @Query("SELECT * FROM draw_history WHERE sequence <= :anchor AND (:before IS NULL OR sequence < :before) ORDER BY sequence DESC LIMIT :limit")
    suspend fun historyPage(anchor: Long, before: Long?, limit: Int): List<HistoryEntity>

    @Query("SELECT * FROM draw_history WHERE tool = :tool AND sequence <= :anchor AND (:before IS NULL OR sequence < :before) ORDER BY sequence DESC LIMIT :limit")
    suspend fun toolHistoryPage(tool: String, anchor: Long, before: Long?, limit: Int): List<HistoryEntity>

    @Query("SELECT * FROM draw_history WHERE isRound = 0 AND sequence IN (SELECT MAX(sequence) FROM draw_history WHERE isRound = 0 GROUP BY tool) ORDER BY sequence DESC LIMIT 5")
    suspend fun latestResults(): List<HistoryEntity>

    @Query("SELECT * FROM draw_history WHERE drawId = :drawId LIMIT 1")
    suspend fun find(drawId: String): HistoryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertHistory(record: HistoryEntity): Long

    @Query("DELETE FROM draw_history WHERE sequence NOT IN (SELECT sequence FROM draw_history ORDER BY sequence DESC LIMIT :limit)")
    suspend fun trimHistory(limit: Int)

    @Query("DELETE FROM draw_history")
    suspend fun clearHistory()
}

@Database(
    entities = [DraftEntity::class, HistoryEntity::class, ToolConfigurationEntity::class, TemplateEntity::class, DrawRoundEntity::class],
    version = 5,
    exportSchema = true,
)
abstract class SuixuanDatabase : RoomDatabase() {
    abstract fun dao(): SuixuanDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """CREATE TABLE IF NOT EXISTS `tool_configuration` (
                        `singletonId` INTEGER NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `diceCount` INTEGER NOT NULL,
                        `useCustomAnswers` INTEGER NOT NULL,
                        `customAnswersJson` TEXT NOT NULL,
                        PRIMARY KEY(`singletonId`)
                    )""".trimIndent(),
                )
                database.execSQL(
                    """INSERT OR IGNORE INTO `tool_configuration`
                        (`singletonId`, `revision`, `diceCount`, `useCustomAnswers`, `customAnswersJson`)
                        VALUES (1, 0, 1, 0, '[]')""".trimIndent(),
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `wheel_draft` ADD COLUMN `sourceTemplateId` TEXT")
                database.execSQL("ALTER TABLE `wheel_draft` ADD COLUMN `sourceTemplateRevision` INTEGER")
                database.execSQL("ALTER TABLE `wheel_draft` ADD COLUMN `sourceTemplateName` TEXT")
                database.execSQL(
                    """CREATE TABLE IF NOT EXISTS `decision_templates` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `nameKey` TEXT NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `itemsJson` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )""".trimIndent(),
                )
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_decision_templates_nameKey` ON `decision_templates` (`nameKey`)")
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `draw_history` ADD COLUMN `tool` TEXT NOT NULL DEFAULT 'WHEEL'")
                // Android API 26 does not guarantee SQLite JSON1. Decode in Kotlin,
                // preserving the original snapshot bytes and existing sequence values.
                database.query("SELECT `sequence`, `snapshotJson` FROM `draw_history`").use { cursor ->
                    while (cursor.moveToNext()) {
                        val sequence = cursor.getLong(0)
                        val name = JSONObject(cursor.getString(1)).getJSONObject("request").getString("tool")
                        val tool = ToolType.valueOf(name)
                        database.execSQL("UPDATE `draw_history` SET `tool` = ? WHERE `sequence` = ?",
                            arrayOf<Any>(tool.name, sequence))
                    }
                }
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_draw_history_tool_sequence` ON `draw_history` (`tool`, `sequence`)")
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `draw_history` ADD COLUMN `isRound` INTEGER NOT NULL DEFAULT 0")
                database.execSQL(
                    """CREATE TABLE IF NOT EXISTS `draw_round` (
                        `singletonId` INTEGER NOT NULL,
                        `id` TEXT NOT NULL,
                        `sourceTemplateId` TEXT NOT NULL,
                        `sourceTemplateRevision` INTEGER NOT NULL,
                        `sourceTemplateName` TEXT NOT NULL,
                        `itemsJson` TEXT NOT NULL,
                        `pickedIdsJson` TEXT NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `commitsJson` TEXT NOT NULL,
                        PRIMARY KEY(`singletonId`)
                    )""".trimIndent(),
                )
            }
        }

        fun open(context: Context, name: String = "suixuan.db"): SuixuanDatabase =
            Room.databaseBuilder(context.applicationContext, SuixuanDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
    }
}
