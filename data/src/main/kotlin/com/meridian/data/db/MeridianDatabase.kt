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
    ],
    version = 1,
    exportSchema = true,
)
abstract class MeridianDatabase : RoomDatabase() {
    abstract fun sourceDao(): SourceDao
    abstract fun channelDao(): ChannelDao
    abstract fun epgDao(): EpgDao
    abstract fun recordingDao(): RecordingDao
    abstract fun vodDao(): VodDao

    companion object {
        const val NAME = "meridian.db"
    }
}
