package com.meridian.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds the series recording rules. Existing tables and the user's data are left as they are. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `series_recording_rules` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`normalizedShowTitle` TEXT NOT NULL, " +
                "`displayTitle` TEXT NOT NULL, " +
                "`channelId` TEXT, " +
                "`createdAtMs` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_series_recording_rules_normalizedShowTitle` " +
                "ON `series_recording_rules` (`normalizedShowTitle`)",
        )
    }
}

/** Adds the NAS path of an exported recording. Existing recordings were never exported, so they stay empty. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `recordings` ADD COLUMN `exportedPath` TEXT")
    }
}

/** Adds the TMDB and IMDb ids to cached movies and series. Existing rows are filled in as syncs return them. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `vod_items` ADD COLUMN `tmdbId` INTEGER")
        db.execSQL("ALTER TABLE `vod_items` ADD COLUMN `imdbId` TEXT")
    }
}
