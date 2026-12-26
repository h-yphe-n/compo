package app.taskdav.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CollectionEntity::class,
        TaskEntity::class,
        EventEntity::class,
        NoteEntity::class,
        SyncMetaEntity::class,
    ],
    version = 13,
    exportSchema = false,
)
abstract class TaskDavDatabase : RoomDatabase() {
    abstract fun collections(): CollectionDao
    abstract fun tasks(): TaskDao
    abstract fun events(): EventDao
    abstract fun notes(): NoteDao
    abstract fun syncMeta(): SyncMetaDao

    companion object {
        /** Adds reminders (tasks, events) and attendees (events) without wiping local data. */
        val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN reminderMinutes INTEGER")
                db.execSQL("ALTER TABLE tasks ADD COLUMN reminderSound INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE events ADD COLUMN reminderMinutes INTEGER")
                db.execSQL("ALTER TABLE events ADD COLUMN reminderSound INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE events ADD COLUMN attendees TEXT")
            }
        }

        /** Multiple accounts + "sync only when changed" bookkeeping. */
        val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE collections ADD COLUMN accountId TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE collections ADD COLUMN lastPulledCtag TEXT")
            }
        }

        /** User-chosen calendar colours. */
        val MIGRATION_9_10 = object : androidx.room.migration.Migration(9, 10) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE collections ADD COLUMN colorLocked INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Recurring tasks and time-zone aware recurring events. */
        val MIGRATION_10_11 = object : androidx.room.migration.Migration(10, 11) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN rrule TEXT")
                db.execSQL("ALTER TABLE events ADD COLUMN tzid TEXT")
                db.execSQL("ALTER TABLE events ADD COLUMN floating INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_11_12 = object : androidx.room.migration.Migration(11, 12) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE events ADD COLUMN exdates TEXT")
                db.execSQL("ALTER TABLE events ADD COLUMN overrides TEXT")
            }
        }

        val MIGRATION_12_13 = object : androidx.room.migration.Migration(12, 13) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN dependsOnUid TEXT")
            }
        }

        @Volatile
        private var instance: TaskDavDatabase? = null

        fun get(context: Context): TaskDavDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TaskDavDatabase::class.java,
                    "taskdav.db",
                ).addMigrations(MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13)
                    // Only very old, unsupported schemas are rebuilt; everything else migrates and keeps data.
                    .fallbackToDestructiveMigrationFrom(1, 2, 3, 4, 5, 6)
                    .build().also { instance = it }
            }
        }
    }
}
