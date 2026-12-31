package com.example.core.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ModelRecordEntity::class, TranscriptionEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class VoxFlowDatabase : RoomDatabase() {
    abstract fun modelDao(): ModelDao
    abstract fun transcriptionDao(): TranscriptionDao

    companion object {
        @Volatile
        private var instance: VoxFlowDatabase? = null

        fun getInstance(context: Context): VoxFlowDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    VoxFlowDatabase::class.java,
                    "voxflow_local.db",
                ).build().also { instance = it }
            }
        }
    }
}
