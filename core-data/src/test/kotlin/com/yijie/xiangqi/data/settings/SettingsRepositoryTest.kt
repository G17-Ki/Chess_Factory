package com.yijie.xiangqi.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.Style
import com.yijie.xiangqi.training.explain.CoachTone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class SettingsRepositoryTest {
    private val dir: File = Files.createTempDirectory("settings").toFile()
    private val file = File(dir, "test.preferences_pb")
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = AesGcmCipher { key }

    private fun repo() = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }), cipher)

    @After fun tearDown() { scope.cancel(); dir.deleteRecursively() }

    @Test fun defaults() = runBlocking<Unit> {
        val s = repo().current()
        assertEquals(BoardTheme.WALNUT, s.theme)
        assertTrue(s.cloudEnabled)
        assertFalse(s.byok.isConfigured)
        assertEquals(Rank.L5, s.sparringRank)
        assertEquals(Style.SOLID, s.sparringStyle)
        assertTrue(s.sparringBlunderGuard)
        assertEquals(ClockPreset.UNLIMITED, s.sparringClock)
        assertFalse(s.sparringHideWdl)
        assertEquals(15, s.dailyNewCardLimit)
        assertFalse(s.proMode)
        assertEquals(CoachTone.DIRECT, s.coachTone)
        assertEquals(3, s.engine.multiPv)
        assertNull(s.engine.nnuePath)
    }

    @Test fun roundTripAllFields() = runBlocking<Unit> {
        val r = repo()
        r.update {
            it.copy(
                engine = EngineSettings(threads = 3, hashMb = 256, depth = 22, movetimeMs = 5_000, multiPv = 4, nnuePath = "/x/y.nnue"),
                cloudEnabled = false, theme = BoardTheme.JADE_NIGHT, soundOn = false, soundVolume = 0.3f, haptics = false,
                volumeKeyStepping = false, showCoordinates = false, animateMoves = false, sparringRank = Rank.L8,
                sparringStyle = Style.TRAPPY, sparringBlunderGuard = false, sparringClock = ClockPreset.RAPID_10_10,
                sparringHideWdl = true, proMode = true, coachTone = CoachTone.CALM,
                trainingRank = Rank.L7, dailyGoal = 55, dailyNewCardLimit = 20, mirrorRandom = true, reflexTimeLimitSec = 5,
                onboarded = true, courseFolderUri = "content://tree/primary%3AMovies", watchedLessons = setOf("C05", "C22.2"),
                learnedCourseVars = setOf("HDQ-C08-01", "HDQ-C08-02"), lastLessonId = "C07", lastCourseVarId = "HDQ-C08-02",
                dailyTrapTier = DailyTrapTier.L7_PLUS, dailyTrapSolvedDay = 20_500L,
                dailyTrapSolvedId = 42L, dailyTrapStreak = 7, recentDailyTraps = setOf("20500:42", "20499:18"),
            )
        }
        val s = r.current()
        assertEquals("content://tree/primary%3AMovies", s.courseFolderUri)
        assertEquals(setOf("C05", "C22.2"), s.watchedLessons)
        assertEquals(setOf("HDQ-C08-01", "HDQ-C08-02"), s.learnedCourseVars)
        assertEquals("C07", s.lastLessonId)
        assertEquals("HDQ-C08-02", s.lastCourseVarId)
        assertEquals(DailyTrapTier.L7_PLUS, s.dailyTrapTier)
        assertEquals(DailyTrapTier.L7_PLUS, s.effectiveDailyTrapTier)
        assertEquals(20_500L, s.dailyTrapSolvedDay)
        assertEquals(42L, s.dailyTrapSolvedId)
        assertEquals(7, s.dailyTrapStreak)
        assertEquals(setOf("20500:42", "20499:18"), s.recentDailyTraps)
        assertEquals(EngineSettings(3, 256, 22, 5_000, 4, "/x/y.nnue"), s.engine)
        assertEquals(3, s.engine.toEngineConfig().threads)
        assertEquals("/x/y.nnue", s.engine.toEngineConfig().customNnue)
        assertEquals(22, s.engine.searchLimit().depth)
        assertFalse(s.cloudEnabled)
        assertEquals(BoardTheme.JADE_NIGHT, s.theme)
        assertEquals(0.3f, s.soundVolume, 1e-6f)
        assertEquals(Rank.L8, s.sparringRank)
        assertEquals(Style.TRAPPY, s.sparringStyle)
        assertFalse(s.sparringBlunderGuard)
        assertEquals(ClockPreset.RAPID_10_10, s.sparringClock)
        assertTrue(s.sparringHideWdl)
        assertTrue(s.proMode)
        assertEquals(CoachTone.CALM, s.coachTone)
        assertEquals(Rank.L7, s.trainingRank)
        assertEquals(55, s.dailyGoal)
        assertEquals(20, s.dailyNewCardLimit)
        assertTrue(s.mirrorRandom)
        assertEquals(5, s.reflexTimeLimitSec)
        assertTrue(s.onboarded)
        assertFalse(r.cloudEnabled.first())

        // 越界值被夹紧
        r.update { it.copy(engine = it.engine.copy(threads = 999, multiPv = 0), soundVolume = 3f, dailyGoal = 0, dailyNewCardLimit = 500) }
        val c = r.current()
        assertEquals(64, c.engine.threads)
        assertEquals(1, c.engine.multiPv)
        assertEquals(1f, c.soundVolume, 0f)
        assertEquals(1, c.dailyGoal)
        assertEquals(200, c.dailyNewCardLimit)
    }

    @Test fun apiKeyIsEncryptedAtRest() = runBlocking<Unit> {
        val r = repo()
        val secret = "sk-test-SECRET-1234567890"
        r.setByok(ByokConfig("https://api.example.com", "gpt-x", secret))
        assertTrue(r.hasStoredKey())
        val b = r.byok.first()
        assertEquals(secret, b.apiKey)
        assertTrue(b.isConfigured)
        assertFalse(b.toString().contains(secret))
        val raw = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("明文 Key 不应出现在存储中", raw.contains(secret))
        assertTrue(raw.contains("api.example.com"))

        // 修改其它字段不会重新加密（密文不变）
        val before = file.readBytes().toString(Charsets.ISO_8859_1).substringAfter("byok_api_key_enc").take(40)
        r.setTheme(BoardTheme.PAPER)
        val after = file.readBytes().toString(Charsets.ISO_8859_1).substringAfter("byok_api_key_enc").take(40)
        assertEquals(before, after)
        assertEquals(secret, r.current().byok.apiKey)

        r.clearByokKey()
        assertFalse(r.hasStoredKey())
        assertEquals("", r.current().byok.apiKey)
        assertEquals("gpt-x", r.current().byok.model)
    }

    @Test fun undecryptableKeyReadsAsEmpty() = runBlocking<Unit> {
        val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        val r = SettingsRepository(store, cipher)
        r.setByok(ByokConfig("https://a", "m", "k1"))
        // 模拟 Keystore 密钥丢失（如重装恢复备份）：Key 读为空，其它设置不受影响
        val other = AesGcmCipher { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        val r2 = SettingsRepository(store, other)
        assertEquals("", r2.current().byok.apiKey)
        assertEquals("https://a", r2.current().byok.baseUrl)
        assertEquals("k1", r.current().byok.apiKey)
    }
}

class AesGcmCipherTest {
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val c = AesGcmCipher { key }

    @Test fun roundTripAndRandomIv() {
        val a = c.encrypt("你好 key")
        val b = c.encrypt("你好 key")
        assertNotEquals(a, b)
        assertEquals("你好 key", c.decrypt(a))
        assertEquals("你好 key", c.decrypt(b))
    }

    @Test fun tamperingIsDetected() {
        val raw = java.util.Base64.getDecoder().decode(c.encrypt("secret"))
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 1).toByte()
        assertNull(c.decrypt(java.util.Base64.getEncoder().encodeToString(raw)))
        assertNull(c.decrypt("not-base64!!"))
        assertNull(c.decrypt(""))
        val otherKey = AesGcmCipher { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        assertNull(otherKey.decrypt(c.encrypt("x")))
    }
}
