package com.darkkaiser.kotoba.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.darkkaiser.kotoba.data.local.dao.HanjaDao
import com.darkkaiser.kotoba.data.local.dao.StudyLogDao
import com.darkkaiser.kotoba.data.local.dao.StudyStateDao
import com.darkkaiser.kotoba.data.local.dao.WordDao
import com.darkkaiser.kotoba.data.local.dao.WordbookDao
import com.darkkaiser.kotoba.data.local.entity.HanjaEntity
import com.darkkaiser.kotoba.data.local.entity.StudyLogEntity
import com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity
import com.darkkaiser.kotoba.data.local.entity.WordEntity
import com.darkkaiser.kotoba.data.local.entity.WordExampleEntity
import com.darkkaiser.kotoba.data.local.entity.WordbookEntity
import com.darkkaiser.kotoba.data.local.entity.WordbookItemEntity

@Database(
    entities = [
        WordEntity::class,
        WordExampleEntity::class,
        HanjaEntity::class,
        UserStudyStateEntity::class,
        WordbookEntity::class,
        WordbookItemEntity::class,
        StudyLogEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class KotobaDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao
    abstract fun hanjaDao(): HanjaDao
    abstract fun studyStateDao(): StudyStateDao
    abstract fun wordbookDao(): WordbookDao
    abstract fun studyLogDao(): StudyLogDao

    companion object {
        const val DB_NAME = "kotoba_app.db"
    }
}
