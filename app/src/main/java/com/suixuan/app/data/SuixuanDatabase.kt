package com.suixuan.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "wheel_draft")
data class DraftEntity(
    @PrimaryKey val singletonId: Int = 1,
    val revision: Long,
    val itemsJson: String,
)

@Entity(tableName = "tool_configuration")
data class ToolConfigurationEntity(
    @PrimaryKey val singletonId: Int = 1,
    val revision: Long,
    val diceCount: Int,
    val useCustomAnswers: Boolean,
    val customAnswersJson: String,
)

@Entity(tableName = "draw_history", indices = [Index(value = ["drawId"], unique = true)])
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val drawId: String,
    val snapshotJson: String,
    val committedAtMillis: Long,
)

@Dao
interface SuixuanDao {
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
    entities = [DraftEntity::class, HistoryEntity::class, ToolConfigurationEntity::class],
    version = 2,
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

        fun open(context: Context, name: String = "suixuan.db"): SuixuanDatabase =
            Room.databaseBuilder(context.applicationContext, SuixuanDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
