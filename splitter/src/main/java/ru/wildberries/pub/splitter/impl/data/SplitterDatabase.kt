package ru.wildberries.pub.splitter.impl.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SplitterPropertyEntity::class, SplitterFetchMetadataEntity::class],
    version = 1,
    exportSchema = true,
)
internal abstract class SplitterDatabase : RoomDatabase() {
    abstract fun splitterPropertyDao(): SplitterPropertyDao

    companion object {

        @Volatile
        private var instance: SplitterDatabase? = null

        fun getInstance(context: Context): SplitterDatabase = instance ?: synchronized(this) {
            val instance = Room.databaseBuilder(
                context.applicationContext,
                SplitterDatabase::class.java,
                "ru.wildberries.pub.splitter.lib.db"
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
            this.instance = instance
            instance
        }
    }
}
