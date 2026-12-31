package com.darkkaiser.kotoba.di

import android.content.Context
import androidx.room.Room
import com.darkkaiser.kotoba.data.local.KotobaDatabase
import com.darkkaiser.kotoba.data.local.dao.HanjaDao
import com.darkkaiser.kotoba.data.local.dao.StudyLogDao
import com.darkkaiser.kotoba.data.local.dao.StudyStateDao
import com.darkkaiser.kotoba.data.local.dao.WordDao
import com.darkkaiser.kotoba.data.local.dao.WordbookDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): KotobaDatabase =
        Room.databaseBuilder(context, KotobaDatabase::class.java, KotobaDatabase.DB_NAME)
            .build()

    @Provides fun provideWordDao(db: KotobaDatabase): WordDao = db.wordDao()
    @Provides fun provideHanjaDao(db: KotobaDatabase): HanjaDao = db.hanjaDao()
    @Provides fun provideStudyStateDao(db: KotobaDatabase): StudyStateDao = db.studyStateDao()
    @Provides fun provideWordbookDao(db: KotobaDatabase): WordbookDao = db.wordbookDao()
    @Provides fun provideStudyLogDao(db: KotobaDatabase): StudyLogDao = db.studyLogDao()
}
