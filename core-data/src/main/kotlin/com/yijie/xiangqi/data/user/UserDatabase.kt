package com.yijie.xiangqi.data.user

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 用户数据库（可写，参与备份）。结构变化须递增 version 并提供 Migration；
 * 导出的结构 JSON 位于 core-data/schemas，用于审阅与迁移测试。
 */
@Database(
    entities = [
        CardEntity::class,
        ReviewLogEntity::class,
        RepertoireEntity::class,
        RepertoireMoveEntity::class,
        UserGameEntity::class,
        MistakeEntity::class,
        DailyStatEntity::class,
        ExamEntity::class,
        WeaponEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun cards(): CardDao
    abstract fun reviewLogs(): ReviewLogDao
    abstract fun repertoire(): RepertoireDao
    abstract fun games(): UserGameDao
    abstract fun mistakes(): MistakeDao
    abstract fun dailyStats(): DailyStatDao
    abstract fun exams(): ExamDao
    abstract fun weapons(): WeaponDao

    companion object {
        const val NAME = "yijie_user.db"

        fun build(context: Context, name: String = NAME): UserDatabase =
            Room.databaseBuilder(context.applicationContext, UserDatabase::class.java, name)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()

        /** 内存库（仪器测试 / 预览）。 */
        fun inMemory(context: Context): UserDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, UserDatabase::class.java).build()
    }
}
