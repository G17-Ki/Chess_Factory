package com.yijie.xiangqi.data.user

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.settings.AesGcmCipher
import com.yijie.xiangqi.data.settings.BoardTheme
import com.yijie.xiangqi.data.settings.ByokConfig
import com.yijie.xiangqi.data.settings.ClockPreset
import com.yijie.xiangqi.data.settings.DailyTrapTier
import com.yijie.xiangqi.data.settings.SettingsRepository
import com.yijie.xiangqi.data.testutil.FakeCardDao
import com.yijie.xiangqi.data.testutil.FakeDailyStatDao
import com.yijie.xiangqi.data.testutil.FakeExamDao
import com.yijie.xiangqi.data.testutil.FakeMistakeDao
import com.yijie.xiangqi.data.testutil.FakeRepertoireDao
import com.yijie.xiangqi.data.testutil.FakeReviewLogDao
import com.yijie.xiangqi.data.testutil.FakeUserGameDao
import com.yijie.xiangqi.data.testutil.FakeWeaponDao
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.training.fsrs.CardKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneOffset
import javax.crypto.KeyGenerator

class DailyQuotaAndBackupTest {
    private val dir: File = Files.createTempDirectory("quota-backup").toFile()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = AesGcmCipher { key }

    @After fun tearDown() { scope.cancel(); dir.deleteRecursively() }

    private fun openingCard(step: Int, reps: Int = 0, due: Long = 0L): CardEntity = CardEntity(
        kind = CardKind.OPENING.name,
        source = CardSources.LINE,
        sourceId = 100L + step,
        step = step,
        title = "测试谱 #$step",
        fen = Position.START_FEN,
        positionKey = step.toLong(),
        expectedMove = "h2e2",
        userSide = "red",
        encounterFreq = 1.0 - step * 0.005,
        reps = reps,
        stability = if (reps > 0) 2.0 else 0.0,
        difficulty = if (reps > 0) 5.0 else 0.0,
        due = due,
    )

    @Test fun dailyNewQuotaEnforcedResetsNextDayAndAllowsExtraBatch() = runBlocking {
        val cards = FakeCardDao()
        val logs = FakeReviewLogDao()
        val rep = FakeRepertoireDao()
        val games = FakeUserGameDao()
        val mistakes = FakeMistakeDao()
        val daily = FakeDailyStatDao()

        val day1Noon = LocalDateTime.of(2026, 12, 25, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val day2Morning = LocalDateTime.of(2026, 12, 26, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        var now = day1Noon
        val repo = TrainingRepository(
            cards, logs, rep, games, mistakes, daily, Transactor.DIRECT,
            knowledge = { error("not needed") },
            clock = DayClock(ZoneOffset.UTC) { now },
        )

        val day0Noon = day1Noon - 86_400_000L
        // 插入 40 张新卡 + 3 张昨日已学过的到期复习卡（带昨日首次学习日志）
        cards.insertAll((1..40).map { openingCard(it) })
        val reviewedIds = cards.insertAll((101..103).map { openingCard(it, reps = 2, due = day1Noon - 60_000L) })
        for (cid in reviewedIds) {
            logs.insert(
                ReviewLogEntity(
                    cardId = cid, kind = CardKind.OPENING.name, at = day0Noon, rating = 3,
                    correct = true, latencyMs = 1200, stabilityAfter = 2.0, dueAfter = day1Noon - 60_000L,
                ),
            )
        }

        // 限额 15：3 张到期复习卡必须全部排入 + 最多 15 张新卡 = 18 张
        val b1 = repo.drillWithQuota(setOf(CardKind.OPENING), dailyNewLimit = 15, limit = 20)
        assertEquals(3, b1.dueCount)
        assertEquals(15, b1.newCount)
        assertEquals(18, b1.items.size)
        assertEquals(0, b1.learnedNewToday)
        assertFalse(b1.newQuotaExhausted)

        // 逐张作答（其中第 1 张新卡答错一次再答对一次，验证不重复计数）
        var firstNewDone = false
        for (it in b1.items) {
            if (it.card.memory.isNew && !firstNewDone) {
                firstNewDone = true
                // 故意答错，再重答（仍是同一张卡）
                val oWrong = repo.submit(it, "b2e2", 1200)
                assertTrue(oWrong.wasNew)
                now += 1000
                val reloaded = cards.get(it.card.id)!!
                repo.submit(it.copy(card = reloaded), "h2e2", 1000)
            } else {
                repo.submit(it, "h2e2", 1000)
            }
            now += 1000
        }

        assertEquals(15, repo.learnedNewToday(setOf(CardKind.OPENING)))

        // 再次取队列：到期已清 + 今日新卡额已用完 -> 队列为空且标记 newQuotaExhausted
        val b2 = repo.drillWithQuota(setOf(CardKind.OPENING), dailyNewLimit = 15, limit = 20)
        assertTrue(b2.items.isEmpty())
        assertEquals(15, b2.learnedNewToday)
        assertEquals(0, b2.remainingNewQuota)
        assertTrue(b2.newQuotaExhausted)
        assertEquals(25, b2.totalNewAvailable)

        // 手动加练 5 张新卡
        val bExtra = repo.drillWithQuota(setOf(CardKind.OPENING), dailyNewLimit = 15, limit = 20, extraNew = 5)
        assertEquals(5, bExtra.newCount)
        assertEquals(5, bExtra.items.size)

        // 跨日后配额自动重置为 0，再次可释放 15 张新卡
        now = day2Morning
        assertEquals(0, repo.learnedNewToday(setOf(CardKind.OPENING)))
        val bNextDay = repo.drillWithQuota(setOf(CardKind.OPENING), dailyNewLimit = 15, limit = 20)
        assertEquals(15, bNextDay.newCount)
        assertFalse(bNextDay.newQuotaExhausted)
    }

    @Test fun dueQueueWithQuotaSharesDailyNewCapAcrossAllCardKinds() = runBlocking {
        val cards = FakeCardDao()
        val logs = FakeReviewLogDao()
        val rep = FakeRepertoireDao()
        val games = FakeUserGameDao()
        val mistakes = FakeMistakeDao()
        val daily = FakeDailyStatDao()

        val day1Noon = LocalDateTime.of(2026, 12, 25, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        var now = day1Noon
        val repo = TrainingRepository(
            cards, logs, rep, games, mistakes, daily, Transactor.DIRECT,
            knowledge = { error("not needed") },
            clock = DayClock(ZoneOffset.UTC) { now },
        )

        // 插入 10 张开局新卡 + 10 张战术新卡 + 2 张已到期飞刀复习卡
        cards.insertAll((1..10).map { openingCard(it) })
        cards.insertAll((11..20).map {
            openingCard(it).copy(kind = CardKind.TACTIC.name, title = "战术 #$it")
        })
        val trapDueIds = cards.insertAll((21..22).map {
            openingCard(it, reps = 2, due = day1Noon - 60_000L).copy(kind = CardKind.TRAP.name, title = "飞刀 #$it")
        })
        val day0 = day1Noon - 86_400_000L
        for (cid in trapDueIds) {
            logs.insert(ReviewLogEntity(cardId = cid, kind = CardKind.TRAP.name, at = day0, rating = 3, correct = true, latencyMs = 900, stabilityAfter = 2.0, dueAfter = day1Noon - 60_000L))
        }

        // 先在 Tab 1 学 6 张开局新卡
        val openingBatch = repo.drillWithQuota(setOf(CardKind.OPENING), dailyNewLimit = 10, limit = 6)
        assertEquals(6, openingBatch.newCount)
        for (it in openingBatch.items) {
            repo.submit(it, "h2e2", 1000)
            now += 1000
        }

        // 切到 Tab 5「开始今日复习」：必须放行 2 张到期飞刀卡 + 最多只再释放 10 - 6 = 4 张新卡
        val allBatch = repo.dueQueueWithQuota(dailyNewLimit = 10, limit = 30)
        assertEquals(2, allBatch.dueCount)
        assertEquals(4, allBatch.newCount)
        assertEquals(6, allBatch.learnedNewToday)
        assertEquals(6, allBatch.items.size)
        for (it in allBatch.items) {
            repo.submit(it, "h2e2", 1000)
            now += 1000
        }

        // 今日 10 张新卡限额已满且到期复习已清 -> Tab 5 不再超发新卡，但支持显式 extraNew = 5
        val capped = repo.dueQueueWithQuota(dailyNewLimit = 10, limit = 30)
        assertTrue(capped.items.isEmpty())
        assertTrue(capped.newQuotaExhausted)
        assertEquals(10, capped.learnedNewToday)

        val extra = repo.dueQueueWithQuota(dailyNewLimit = 10, limit = 30, extraNew = 5)
        assertEquals(5, extra.newCount)
    }

    private class FakeProgressBridge(initial: ProgressSnapshot = ProgressSnapshot()) : ProgressBridge {
        var current: ProgressSnapshot = initial
        override fun snapshot(): ProgressSnapshot = current
        override fun restore(snapshot: ProgressSnapshot) { current = snapshot }
    }

    @Test fun backupExportRestorePreservesAllDataAndNeverLeaksApiKey() = runBlocking {
        val cards = FakeCardDao()
        val logs = FakeReviewLogDao()
        val rep = FakeRepertoireDao()
        val games = FakeUserGameDao()
        val mistakes = FakeMistakeDao()
        val daily = FakeDailyStatDao()
        val exams = FakeExamDao()
        val weapons = FakeWeaponDao()

        val settingsFile = File(dir, "s1.preferences_pb")
        val settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { settingsFile }),
            cipher,
        )
        val secretKey = "sk-TOP-SECRET-NEVER-EXPORT-987654"
        settings.update {
            it.copy(
                theme = BoardTheme.JADE_NIGHT,
                trainingRank = Rank.L7,
                sparringRank = Rank.L6,
                sparringStyle = Style.TRAPPY,
                sparringBlunderGuard = false,
                sparringClock = ClockPreset.BLITZ_5_0,
                sparringHideWdl = true,
                proMode = true,
                coachTone = CoachTone.CALM,
                dailyGoal = 40,
                dailyNewCardLimit = 10,
                watchedLessons = setOf("C03", "C10", "C22.2"),
                learnedCourseVars = setOf("HDQ-C08-01", "HDQ-C08-02", "HDQ-C09-01"),
                lastLessonId = "C22.2",
                lastCourseVarId = "HDQ-C08-02",
                lastLessonWatchedDay = 20812L,
                dailyTrapTier = DailyTrapTier.L7_PLUS,
                dailyTrapSolvedDay = 20815L,
                dailyTrapSolvedId = 42L,
                dailyTrapStreak = 6,
                recentDailyTraps = setOf("20814:11", "20815:42"),
                courseFolderUri = "content://local-only/folder",
                byok = ByokConfig("https://api.example.com/v1", "gpt-4o-mini", secretKey),
            )
        }

        val progress1 = FakeProgressBridge(
            ProgressSnapshot(
                puzzleRating = 1540,
                puzzleAttempts = 37,
                solvedPuzzles = listOf(101L, 205L, 309L),
                endgameStars = mapOf(12L to 3, 19L to 2),
                survivalBest = mapOf("std5m:mixed" to 26, "endless:mate" to 34),
                survivalBestStreak = mapOf("std5m:mixed" to 18, "endless:mate" to 22),
            ),
        )

        cards.insertAll(listOf(openingCard(1, reps = 3, due = 99999L)))
        logs.insert(ReviewLogEntity(cardId = 1, kind = CardKind.OPENING.name, at = 123456L, rating = 3, correct = true, latencyMs = 1500, stabilityAfter = 4.2, dueAfter = 99999L))
        rep.insert(RepertoireEntity(name = "中炮过河车", side = "red", startFen = Position.START_FEN, moves = "h2e2", source = "knowledge", sourceRef = "line:1:red"))
        games.insert(UserGameEntity(title = "陪练局", red = "我", black = "陪练业5", result = "1-0", startFen = Position.START_FEN, moves = "h2e2", source = "sparring", userSide = "red", playedAt = 123456L))
        mistakes.insert(MistakeEntity(fen = Position.START_FEN, positionKey = 1L, played = "b2e2", best = "h2e2", cpLoss = 320, origin = "game", createdAt = 100L, lastAt = 200L))
        daily.upsert(DailyStatEntity(day = 20800L, reviews = 12, correct = 10, newCards = 5, games = 1, puzzles = 3))
        exams.insert(ExamEntity(targetRank = Rank.L6.name, startedAt = 1000L, results = "1,0.5"))
        weapons.upsert(WeaponEntity(fen = Position.START_FEN, positionKey = 1L, move = "h2e2", chinese = "炮二平五", source = "engine", createdAt = 100L))

        val backup = BackupRepository(cards, logs, rep, games, mistakes, daily, exams, weapons, Transactor.DIRECT, settings, progress1)
        val (json, summary) = backup.exportJson(nowMs = 555_555L)
        assertEquals(1, summary.cards)
        assertEquals(1, summary.repertoire)
        assertEquals(1, summary.mistakes)
        assertEquals(1, summary.games)
        assertEquals(1, summary.dailyStats)
        assertEquals(1, summary.exams)
        assertEquals(1, summary.weapons)
        assertEquals(3, summary.watchedLessons)
        assertEquals(1540, summary.puzzleRating)
        assertEquals(3, summary.solvedPuzzles)
        assertEquals(2, summary.endgameCleared)
        assertEquals(2, summary.survivalRecords)
        assertFalse("备份文件绝不能包含 BYOK API Key", json.contains(secretKey))
        assertFalse("备份文件不应包含本机视频目录 URI", json.contains("content://local-only/folder"))

        // 模拟换机 / 清空数据库与本地进度 prefs 后的目标环境（带本机自己的 API Key 和视频目录）
        val cards2 = FakeCardDao()
        val logs2 = FakeReviewLogDao()
        val rep2 = FakeRepertoireDao()
        val games2 = FakeUserGameDao()
        val mistakes2 = FakeMistakeDao()
        val daily2 = FakeDailyStatDao()
        val exams2 = FakeExamDao()
        val weapons2 = FakeWeaponDao()
        val progress2 = FakeProgressBridge(ProgressSnapshot())
        val settings2 = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(dir, "s2.preferences_pb") }),
            cipher,
        )
        settings2.update {
            it.copy(
                courseFolderUri = "content://new-phone/videos",
                byok = ByokConfig("", "", "sk-NEW-DEVICE-KEY"),
            )
        }

        val backup2 = BackupRepository(cards2, logs2, rep2, games2, mistakes2, daily2, exams2, weapons2, Transactor.DIRECT, settings2, progress2)
        val restored = backup2.restoreJson(json)
        assertEquals(summary, restored)
        assertEquals(1, cards2.all().size)
        assertEquals(1, logs2.all().size)
        assertEquals("中炮过河车", rep2.all().single().name)
        assertEquals("陪练局", games2.all().single().title)
        assertEquals(320, mistakes2.all().single().cpLoss)
        assertEquals(12, daily2.get(20800L)?.reviews)
        assertEquals("1,0.5", exams2.listAll().single().results)
        assertEquals("炮二平五", weapons2.listAll().single().chinese)

        // 断言实战/残局/连杀排雷进度全字段零丢失
        assertEquals(progress1.current, progress2.current)

        val s2 = settings2.current()
        assertEquals(BoardTheme.JADE_NIGHT, s2.theme)
        assertEquals(Rank.L7, s2.trainingRank)
        assertEquals(ClockPreset.BLITZ_5_0, s2.sparringClock)
        assertFalse(s2.sparringBlunderGuard)
        assertTrue(s2.sparringHideWdl)
        assertTrue(s2.proMode)
        assertEquals(CoachTone.CALM, s2.coachTone)
        assertTrue("恢复备份后必须静默豁免首次引导", s2.onboarded)
        assertEquals(10, s2.dailyNewCardLimit)
        assertEquals(setOf("C03", "C10", "C22.2"), s2.watchedLessons)
        assertEquals(setOf("HDQ-C08-01", "HDQ-C08-02", "HDQ-C09-01"), s2.learnedCourseVars)
        assertEquals("C22.2", s2.lastLessonId)
        assertEquals("HDQ-C08-02", s2.lastCourseVarId)
        assertEquals(20812L, s2.lastLessonWatchedDay)
        // 断言 3A/3B 今日一刀偏好与连胜零丢失
        assertEquals(DailyTrapTier.L7_PLUS, s2.dailyTrapTier)
        assertEquals(20815L, s2.dailyTrapSolvedDay)
        assertEquals(42L, s2.dailyTrapSolvedId)
        assertEquals(6, s2.dailyTrapStreak)
        assertEquals(setOf("20814:11", "20815:42"), s2.recentDailyTraps)
        // 本机密钥与本地视频文件夹授权完好无损
        assertEquals("sk-NEW-DEVICE-KEY", s2.byok.apiKey)
        assertEquals("content://new-phone/videos", s2.courseFolderUri)
        assertEquals("https://api.example.com/v1", s2.byok.baseUrl)
    }

    @Test fun backupRestoreCycle1LegacyJsonUsesSafeDefaultsAndExemptsOnboarding() = runBlocking {
        val cards = FakeCardDao()
        val logs = FakeReviewLogDao()
        val rep = FakeRepertoireDao()
        val games = FakeUserGameDao()
        val mistakes = FakeMistakeDao()
        val daily = FakeDailyStatDao()
        val exams = FakeExamDao()
        val weapons = FakeWeaponDao()
        val existingProgress = ProgressSnapshot(puzzleRating = 1410, survivalBest = mapOf("std5m:mixed" to 19))
        val progress = FakeProgressBridge(existingProgress)
        val settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(dir, "legacy.preferences_pb") }),
            cipher,
        )
        // 旧版 Cycle 1 JSON 不含 proMode / coachTone / sparringHideWdl / dailyTrap* / progress 字段
        val legacyJson = """
            {
              "version": 1,
              "exportedAt": 1700000000000,
              "settings": {
                "theme": "PAPER",
                "trainingRank": "L6",
                "dailyGoal": 25
              }
            }
        """.trimIndent()
        val backup = BackupRepository(cards, logs, rep, games, mistakes, daily, exams, weapons, Transactor.DIRECT, settings, progress)
        backup.restoreJson(legacyJson)
        val s = settings.current()
        assertEquals(BoardTheme.PAPER, s.theme)
        assertEquals(Rank.L6, s.trainingRank)
        assertFalse(s.proMode)
        assertEquals(CoachTone.DIRECT, s.coachTone)
        assertFalse(s.sparringHideWdl)
        assertEquals(0, s.dailyTrapStreak)
        assertTrue(s.learnedCourseVars.isEmpty())
        assertEquals(null, s.lastCourseVarId)
        assertTrue("导入旧版备份后应自动跳过新户引导", s.onboarded)
        assertEquals("导入不含 progress 的旧 v1 备份不应误清本机已有战绩", existingProgress, progress.current)
    }

    @Test fun sparProgressMapCodecsRoundTripCleanly() {
        val stars = mapOf(1L to 3, 25L to 2, 108L to 1)
        assertEquals(stars, SparProgressRepository.parseLongIntMap(SparProgressRepository.encodeLongIntMap(stars)))
        val surv = mapOf("std5m:mixed" to 28, "blitz3m:mate" to 17, "endless:trap" to 35)
        assertEquals(surv, SparProgressRepository.parseStringIntMap(SparProgressRepository.encodeStringIntMap(surv)))
    }

    @Test fun onboardingPolicySilentlyExemptsExistingUsers() = runBlocking {
        val fresh = com.yijie.xiangqi.data.settings.Settings()
        // 纯新用户：触发 3 秒破冰
        assertFalse(OnboardingPolicy.shouldSkip(fresh, cardCount = 0, gameCount = 0))
        // 任一老用户痕迹均静默豁免
        assertTrue(OnboardingPolicy.shouldSkip(fresh.copy(onboarded = true), cardCount = 0, gameCount = 0))
        assertTrue(OnboardingPolicy.shouldSkip(fresh, cardCount = 1, gameCount = 0))
        assertTrue(OnboardingPolicy.shouldSkip(fresh, cardCount = 0, gameCount = 1))
        assertTrue(OnboardingPolicy.shouldSkip(fresh.copy(watchedLessons = setOf("C01")), cardCount = 0, gameCount = 0))
        assertTrue(OnboardingPolicy.shouldSkip(fresh.copy(courseFolderUri = "content://course"), cardCount = 0, gameCount = 0))

        val cards = FakeCardDao()
        val games = FakeUserGameDao()
        val repo = TrainingRepository(
            cards, FakeReviewLogDao(), FakeRepertoireDao(), games, FakeMistakeDao(), FakeDailyStatDao(),
            Transactor.DIRECT, knowledge = { error("not needed") },
        )
        assertTrue(repo.shouldShowOnboarding(fresh))
        assertFalse(repo.shouldShowOnboarding(fresh.copy(watchedLessons = setOf("C01"))))
        assertFalse(repo.shouldShowOnboarding(fresh.copy(courseFolderUri = "content://course")))
        cards.insertAll(listOf(openingCard(1)))
        assertFalse(repo.shouldShowOnboarding(fresh))
    }
}
