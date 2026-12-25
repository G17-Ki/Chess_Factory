package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.data.knowledge.OpeningSystem
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.settings.DailyTrapTier
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.data.user.DailyStatEntity
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.RepertoireEntity
import com.yijie.xiangqi.data.user.WeaponEntity
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一个开局体系的概要：骨架、枝叶（按频次排序）、课程深谱、各类线数量、骨架共同主干。 */
data class SystemSummary(
    val system: OpeningSystem,
    val skeletons: List<BookLine>,
    val deeper: List<BookLine>,
    val courseVars: List<CourseVariation> = emptyList(),
    val counts: Map<String, Int>,
    val trunk: List<Move>,
) {
    val totalLines: Int get() = counts.values.sum()
    val startFen: String get() = skeletons.firstOrNull()?.startFen ?: com.yijie.xiangqi.core.Position.START_FEN
}

/** 开局页的共享状态：知识库、体系概要、视频课程深谱、开局卡索引、开局库、设置与今日统计。 */
@Stable
class OpeningsModel(val graph: DataGraph, private val scope: CoroutineScope) {
    var kb by mutableStateOf<KnowledgeBase?>(null)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var systems by mutableStateOf<List<SystemSummary>>(emptyList())
        private set
    var courseLessons by mutableStateOf<List<CourseLesson>>(emptyList())
        private set
    var courseVars by mutableStateOf<List<CourseVariation>>(emptyList())
        private set
    var highDamageTraps by mutableStateOf<List<Trap>>(emptyList())
        private set
    var openMistakes by mutableStateOf<List<MistakeEntity>>(emptyList())
        internal set
    var cards by mutableStateOf(CardIndex.EMPTY)
        internal set
    var repertoire by mutableStateOf<List<RepertoireEntity>>(emptyList())
        internal set
    var weapons by mutableStateOf<List<WeaponEntity>>(emptyList())
        internal set
    var settings by mutableStateOf(Settings())
        internal set
    var today by mutableStateOf<DailyStatEntity?>(null)
        internal set
    var allDue by mutableIntStateOf(0)
        internal set
    var streak by mutableIntStateOf(0)
        internal set
    var learnedNewOpeningToday by mutableIntStateOf(0)
        internal set

    /** 底部提示条文本（短暂显示）。 */
    var message by mutableStateOf<String?>(null)
        private set
    private var messageJob: Job? = null

    fun toast(text: String) {
        message = text
        messageJob?.cancel()
        messageJob = scope.launch {
            delay(3200)
            message = null
        }
    }

    fun dismissMessage() {
        messageJob?.cancel()
        message = null
    }

    /** 在页面作用域执行用户操作，异常转为提示。 */
    fun launch(block: suspend CoroutineScope.() -> Unit): Job = scope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast("操作失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun system(id: String?): SystemSummary? = systems.firstOrNull { it.system.id == id }
    fun lesson(id: String): CourseLesson? = courseLessons.firstOrNull { it.id == id }
    fun maxCoursePly(): Int = courseVars.maxOfOrNull { it.line.moves.size } ?: 0

    /** 开局卡（未暂停）中已到期的复习数 / 未学新卡数 / 今日配额内可释放新卡数。 */
    fun openingDue(now: Long = System.currentTimeMillis()): Int = cards.all.count { !it.suspended && it.reps > 0 && it.due <= now }
    fun openingNew(): Int = cards.all.count { !it.suspended && it.reps == 0 }
    fun openingTotal(): Int = cards.all.count { !it.suspended }
    fun remainingNewOpeningQuota(): Int = (settings.dailyNewCardLimit - learnedNewOpeningToday).coerceAtLeast(0)
    fun todayNewOpeningAvailable(): Int = minOf(openingNew(), remainingNewOpeningQuota())

    fun playableLessons(): List<CourseLesson> = courseLessons.filter { it.variationCount > 0 }.sortedBy { it.seq }

    /** 下一讲待学《布局一点通》：若上次未标已学则续看，否则取下一讲未学；全学完返回第一讲。 */
    fun nextUnwatchedLesson(): CourseLesson? {
        val playable = playableLessons()
        if (playable.isEmpty()) return null
        val watched = settings.watchedLessons
        val last = settings.lastLessonId?.let { id -> playable.firstOrNull { it.id == id } }
        if (last != null && last.id !in watched) return last
        return playable.firstOrNull { it.id !in watched } ?: playable.first()
    }

    fun watchedLessonsCount(): Int {
        val watched = settings.watchedLessons
        return playableLessons().count { it.id in watched }
    }

    fun refreshDailyQuota() {
        launch {
            learnedNewOpeningToday = graph.training.learnedNewToday(setOf(CardKind.OPENING))
        }
    }

    fun setDailyTrapTier(tier: DailyTrapTier) {
        launch {
            graph.settings.update { it.copy(dailyTrapTier = tier) }
        }
    }

    internal suspend fun load() {
        try {
            val base = graph.knowledge()
            val loaded = withContext(Dispatchers.IO) {
                val lessons = base.courseLessons()
                val vars = base.allCourseVariations()
                val traps = base.traps(minStars = 3, limit = 500)
                listOf(lessons, vars, buildSummaries(base, vars), traps)
            }
            kb = base
            @Suppress("UNCHECKED_CAST")
            courseLessons = loaded[0] as List<CourseLesson>
            @Suppress("UNCHECKED_CAST")
            courseVars = loaded[1] as List<CourseVariation>
            @Suppress("UNCHECKED_CAST")
            systems = loaded[2] as List<SystemSummary>
            @Suppress("UNCHECKED_CAST")
            highDamageTraps = loaded[3] as List<Trap>
            loadError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: e.javaClass.simpleName
        }
    }

    companion object {
        fun buildSummaries(
            base: KnowledgeBase,
            allCourseVars: List<CourseVariation> = base.allCourseVariations(),
        ): List<SystemSummary> {
            val courseBySys = allCourseVars.groupBy { it.line.systemId }
            return base.systems().map { s ->
                val all = base.lines(systemId = s.id, limit = 5000)
                val skeletons = OpeningLogic.distinctLines(all.filter { it.kind == LineKinds.SKELETON })
                    .sortedByDescending { it.games }
                SystemSummary(
                    system = s,
                    skeletons = skeletons,
                    deeper = OpeningLogic.deeperLines(all, skeletons).filter { it.kind != LineKinds.COURSE },
                    courseVars = courseBySys[s.id].orEmpty(),
                    counts = all.groupingBy { it.kind }.eachCount(),
                    trunk = OpeningLogic.trunk(skeletons),
                )
            }
        }
    }
}

@Composable
fun rememberOpeningsModel(): OpeningsModel {
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val model = remember(graph) { OpeningsModel(graph, scope) }
    LaunchedEffect(model) { model.load() }
    LaunchedEffect(model) {
        graph.training.observeCardsOfKind(CardKind.OPENING)
            .map { CardIndex(it) }
            .flowOn(Dispatchers.Default)
            .collect { model.cards = it }
    }
    LaunchedEffect(model) { graph.library.observeRepertoire().collect { model.repertoire = it } }
    LaunchedEffect(model) { graph.library.observeWeapons().collect { model.weapons = it } }
    LaunchedEffect(model) { graph.training.observeOpenMistakes().collect { model.openMistakes = it } }
    LaunchedEffect(model) { graph.settings.settings.collect { model.settings = it } }
    LaunchedEffect(model) { graph.training.observeDueCount().collect { model.allDue = it } }
    LaunchedEffect(model) {
        graph.training.observeToday().collect {
            model.today = it
            model.streak = runCatching { graph.training.streak() }.getOrDefault(model.streak)
            model.learnedNewOpeningToday = runCatching {
                graph.training.learnedNewToday(setOf(CardKind.OPENING))
            }.getOrDefault(model.learnedNewOpeningToday)
        }
    }
    LaunchedEffect(model) {
        model.learnedNewOpeningToday = runCatching {
            graph.training.learnedNewToday(setOf(CardKind.OPENING))
        }.getOrDefault(0)
    }
    return model
}
