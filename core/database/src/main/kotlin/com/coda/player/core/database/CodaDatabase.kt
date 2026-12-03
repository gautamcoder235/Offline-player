package com.coda.player.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.coda.player.core.database.dao.AppStateKvDao
import com.coda.player.core.database.dao.LibraryDao
import com.coda.player.core.database.dao.LikedTracksDao
import com.coda.player.core.database.dao.PlayHistoryDao
import com.coda.player.core.database.dao.PlaylistDao
import com.coda.player.core.database.entity.AppStateKvEntity
import com.coda.player.core.database.entity.LikedTrackEntity
import com.coda.player.core.database.entity.PlayHistoryEntity
import com.coda.player.core.database.entity.PlaylistEntity
import com.coda.player.core.database.entity.PlaylistTrackEntity
import com.coda.player.core.database.entity.TrackEntity

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        PlayHistoryEntity::class,
        LikedTrackEntity::class,
        AppStateKvEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class CodaDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun playHistoryDao(): PlayHistoryDao
    abstract fun likedTracksDao(): LikedTracksDao
    abstract fun appStateKvDao(): AppStateKvDao

    companion object {
        const val DATABASE_NAME = "coda_library.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `play_history_new` (
                        `id` TEXT NOT NULL,
                        `track_id` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `duration_played` REAL NOT NULL,
                        `completed` INTEGER NOT NULL,
                        `was_replay` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `play_history_new` (`id`, `track_id`, `timestamp`, `duration_played`, `completed`, `was_replay`)
                    SELECT `id`, `track_id`, `timestamp`, `duration_played`, `completed`, `was_replay` FROM `play_history`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `play_history`")
                db.execSQL("ALTER TABLE `play_history_new` RENAME TO `play_history`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_history_timestamp` ON `play_history` (`timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_history_track_id` ON `play_history` (`track_id`)")
            }
        }

        val WAL_AND_FK_CALLBACK = object : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL("PRAGMA foreign_keys=ON;")
                db.execSQL("PRAGMA synchronous=NORMAL;")
            }
        }
    }
}
