package com.meridian.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        SourceEntity::class,
        CategoryEntity::class,
        ChannelEntity::class,
        FavoriteEntity::class,
        EpgProgramEntity::class,
        RecordingEntity::class,
        VodItemEntity::class,
        ResumeItemEntity::class,
        SeriesRecordingRuleEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class MeridianDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun channelDao(): ChannelDao
    abstract fun epgDao(): EpgDao
    abstract fun recordingDao(): RecordingDao
    abstract fun vodDao(): VodDao
    abstract fun seriesRecordingDao(): SeriesRecordingDao

    companion object {
        const val NAME = "meridian.db"
    }
}
