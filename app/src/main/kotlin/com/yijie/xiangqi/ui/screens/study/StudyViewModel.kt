package com.yijie.xiangqi.ui.screens.study

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.coach.CoachReply
import com.yijie.xiangqi.data.coach.CoachRequest
import com.yijie.xiangqi.data.importer.ImportResult
import com.yijie.xiangqi.data.importer.Importers
import com.yijie.xiangqi.data.importer.ObkBook
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.knowledge.CoursePositionHit
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.GameSummary
import com.yijie.xiangqi.data.knowledge.OpeningSystem
import com.yijie.xiangqi.data.user.GameAnalysisJson
import com.yijie.xiangqi.data.user.MistakeCardsResult
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.RepertoireEntity
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.analysis.GameAnalyzer
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.Explanation
import com.yijie.xiangqi.training.explain.MotifExplainer
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.nav.NavRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** 猜招范围。 */
enum class GuessSides(val label: String) {
    RED("猜红方"), BLACK("猜黑方"), BOTH("猜双方");

    fun includes(s: Side): Boolean = this == BOTH || (this == RED && s == Side.RED) || (this == BLACK && s == Side.BLACK)
}

sealed interface GuessPhase {
    data object Waiting : GuessPhase
    data class Evaluating(val move: Move) : GuessPhase
    data class Result(val outcome: GuessOutcome) : GuessPhase
}

/** 视频跳转请求。 */
data class VideoSeek(val ms: Long, val token: Int)

/** 复盘时在前 24 步定位到的《布局一点通》脱谱点与补课推荐。 */
data class CourseOffBook(
    val lastInCoursePly: Int,
    val deviationPly: Int,
    val hit: CoursePositionHit,
    val playedChinese: String?,
    val expectedChinese: String?,
)

/** 一次导入（一个文件或一段粘贴文本）的结果。 */
data class ImportEntry(
    val id: Int,
    val name: String,
    val format: String,
    val message: String,
    val error: Boolean,
    /** 已入库的棋谱（id, 棋谱树），最多保留前 30 盘供直接打开。 */
    val games: List<Pair<Long?, GameTree>> = emptyList(),
    val book: ObkBook? = null,
    val bookName: String = "",
    val bookSaved: Boolean = false,
    val fen: String? = null,
)

/**
 * 打谱台状态（挂在 Activity 的 ViewModelStore 上，切换 Tab 不丢失）。
 * 引擎工作：整盘复盘在 [viewModelScope] 中运行，页面离开组合时由 [onHidden] 暂停、回来后断点续跑（结果逐局面缓存）。
 */
class StudyViewModel(private val graph: DataGraph) : ViewModel() {

    // ------------------------------------------------------------------ 当前棋局
    var game by mutableStateOf<StudyGame?>(null); private set
    var record by mutableStateOf(GameRecord.of()); private set
    var ply by mutableIntStateOf(0); private set
    var loading by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)

    /** 当前 record 是否偏离原谱主线（走了变着 / 自己的着法）。 */
    val branched: Boolean get() = game?.let { record.moves != it.moves } ?: false

    // ------------------------------------------------------------------ 复盘
    private val nodeCache = ConcurrentHashMap<String, GameAnalyzer.NodeEval>()
    private val reports = LinkedHashMap<String, GameReport>()
    var report by mutableStateOf<GameReport?>(null); private set
    var partialEvals by mutableStateOf<List<Int?>>(emptyList()); private set
    var analysisWanted by mutableStateOf(false); private set
    var analysisRunning by mutableStateOf(false); private set
    var analysisDone by mutableIntStateOf(0); private set
    var analysisTotal by mutableIntStateOf(0); private set
    var analysisError by mutableStateOf<String?>(null); private set
    var courseOffBook by mutableStateOf<CourseOffBook?>(null); private set
    var reportMistakeSaving by mutableStateOf(false); private set
    var reportMistakeSaved by mutableStateOf<Map<Side, MistakeCardsResult>>(emptyMap()); private set
    var claimingGameSide by mutableStateOf(false); private set
    private var analysisJob: Job? = null
    private var offBookJob: Job? = null
    private var visible = true
    private var analysisLimit: SearchLimit? = null

    // ------------------------------------------------------------------ 猜招
    var guessOn by mutableStateOf(false); private set
    var guessSides by mutableStateOf(GuessSides.RED); private set
    var guessPhase by mutableStateOf<GuessPhase>(GuessPhase.Waiting); private set
    var tally by mutableStateOf(GuessTally()); private set
    private var guessJob: Job? = null

    // ------------------------------------------------------------------ 教练
    var coachBusy by mutableStateOf(false); private set
    var coachThread by mutableStateOf<List<Pair<String, CoachReply>>>(emptyList()); private set
    private var coachJob: Job? = null

    // ------------------------------------------------------------------ 棋库
    var libQuery by mutableStateOf(""); private set
    var libSystem by mutableStateOf<String?>(null); private set
    var libGames by mutableStateOf<List<GameSummary>>(emptyList()); private set
    var libTotal by mutableIntStateOf(0); private set
    var libLoading by mutableStateOf(false); private set
    var systems by mutableStateOf<List<Pair<OpeningSystem, Int>>>(emptyList()); private set
    private var libJob: Job? = null
    private var libEnd = false

    var imports by mutableStateOf<List<ImportEntry>>(emptyList()); private set
    var importing by mutableStateOf(false); private set
    private var importSeq = 0

    // ------------------------------------------------------------------ 视频课程
    var courseLessons by mutableStateOf<List<CourseLesson>>(emptyList()); private set
    /** 当前打开的讲次；打开名局 / 自己的棋谱时清空。 */
    var lesson by mutableStateOf<CourseLesson?>(null); private set
    var lessonVars by mutableStateOf<List<CourseVariation>>(emptyList()); private set
    var currentVar by mutableStateOf<CourseVariation?>(null); private set
    /** 同讲内跨变例切换回溯栈：(variationId, ply)，切讲或打开非课程棋谱时清空。 */
    var varBackStack by mutableStateOf<List<Pair<String, Int>>>(emptyList()); private set
    /** 归一编号 → 本地视频。 */
    var videos by mutableStateOf<Map<String, Uri>>(emptyMap()); private set
    /** 编号匹配上、但不是标准视频格式的文件（归一编号）。 */
    var unsupportedVideos by mutableStateOf<Set<String>>(emptySet()); private set
    var videoScanning by mutableStateOf(false); private set
    var videoFolderError by mutableStateOf<String?>(null); private set
    /** 视频跳转请求（token 递增，保证重复点同一变化也触发）。 */
    var seekRequest by mutableStateOf<VideoSeek?>(null); private set
    private var seekToken = 0
    private var scannedFolder: String? = null

    // ================================================================== 打开棋局

    /** 打谱台首次进入：优先打开最近一盘「我的棋谱」，无对局时打开空白自由打谱盘（不再自动加载视频课程）。 */
    fun ensureInitialGame() {
        if (game != null || loading != null) return
        loading = "正在载入打谱台…"
        viewModelScope.launch {
            try {
                val latest = withContext(Dispatchers.IO) {
                    runCatching { graph.library.observeGames().first().firstOrNull() }.getOrNull()
                }
                if (game == null) {
                    if (latest != null) {
                        open(StudyGame.fromUser(latest), 0)
                    } else {
                        open(StudyGame.fromLine(Fen.format(Position.startpos()), emptyList(), "自由打谱"))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "打谱台载入失败：${e.message}"
                if (game == null) open(StudyGame.fromLine(Fen.format(Position.startpos()), emptyList(), "自由打谱"))
            } finally {
                loading = null
            }
        }
    }

    // ================================================================== 视频课程

    private suspend fun loadCourseList(): List<CourseLesson> {
        if (courseLessons.isEmpty()) courseLessons = withContext(Dispatchers.IO) { graph.knowledge().courseLessons() }
        return courseLessons
    }

    fun loadCourses() {
        if (courseLessons.isNotEmpty()) return
        viewModelScope.launch { runCatching { loadCourseList() }.onFailure { message = "课程目录读取失败：${it.message}" } }
    }

    /** 打开某一讲：有逐着变化则把（指定的 / 第一条）变化摆上棋盘，并停在该变化的分支起点。 */
    fun openLesson(id: String, variationId: String? = null, autoSeek: Boolean = false) {
        loading = "正在打开课程…"
        viewModelScope.launch {
            try {
                val l = loadCourseList().firstOrNull { it.id == id } ?: withContext(Dispatchers.IO) { graph.knowledge().courseLesson(id) }
                if (l == null) message = "未找到第 ${id.removePrefix("C")} 讲" else openLessonNow(l, variationId, remember = true, autoSeek = autoSeek)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "课程打开失败：${e.message}"
            } finally {
                loading = null
            }
        }
    }

    private suspend fun openLessonNow(l: CourseLesson, variationId: String?, remember: Boolean, autoSeek: Boolean = false) {
        val vars = withContext(Dispatchers.IO) { graph.knowledge().courseVariations(l.id) }
        val v = vars.firstOrNull { it.id == variationId } ?: vars.firstOrNull()
        val g = StudyGame.fromCourse(l, v)
        val maxStart = (g.moves.size - 1).coerceAtLeast(0)
        val startPly = (v?.branchPly ?: 0).coerceIn(0, maxStart)
        open(g, startPly, keepLesson = true)
        lesson = l
        lessonVars = vars
        currentVar = v
        varBackStack = emptyList()
        seekRequest = null
        if (autoSeek && v != null) seekToVariation(v)
        if (remember) runCatching {
            graph.settings.update { it.copy(lastLessonId = l.id, lastCourseVarId = v?.id) }
        }
    }

    /** 切换到本讲的另一条变化；[seek] 为 true 时视频跳到该变化的讲解处。 */
    fun selectVariation(v: CourseVariation, seek: Boolean = true, targetPly: Int? = null, pushBackStack: Boolean = true) {
        selectVariationKeepingPly(
            v = v,
            targetPly = targetPly ?: v.branchPly,
            pushBackStack = pushBackStack,
            seek = seek,
        )
    }

    /** 同讲内切换变例并精确定位到指定步数（支持兄弟变招原地切换与分叉口直入 ply+1）。 */
    fun selectVariationKeepingPly(
        v: CourseVariation,
        targetPly: Int,
        pushBackStack: Boolean = true,
        seek: Boolean = false,
    ) {
        val l = lesson ?: return
        val prevVar = currentVar
        if (prevVar?.id == v.id && !branched) {
            goTo(targetPly)
            if (seek) seekToVariation(v)
            return
        }
        if (pushBackStack && prevVar != null) {
            val entry = prevVar.id to ply
            if (varBackStack.lastOrNull() != entry) {
                varBackStack = (varBackStack + entry).takeLast(20)
            }
        }
        val g = StudyGame.fromCourse(l, v)
        open(g, targetPly.coerceIn(0, g.moves.size), keepLesson = true)
        currentVar = v
        if (seek) seekToVariation(v)
        viewModelScope.launch {
            runCatching { graph.settings.update { it.copy(lastLessonId = l.id, lastCourseVarId = v.id) } }
        }
    }

    /** 一键弹回切变前的上一条课程变例与步数。 */
    fun popVariationBack(seek: Boolean = false) {
        val last = varBackStack.lastOrNull() ?: return
        varBackStack = varBackStack.dropLast(1)
        val target = lessonVars.firstOrNull { it.id == last.first } ?: return
        selectVariationKeepingPly(target, targetPly = last.second, pushBackStack = false, seek = seek)
    }

    fun seekToVariation(v: CourseVariation? = currentVar) {
        val s = v?.startSec ?: return
        seekRequest = VideoSeek(s * 1000L, ++seekToken)
    }

    fun clearSeek(token: Int) {
        if (seekRequest?.token == token) seekRequest = null
    }

    fun nextLesson(delta: Int) {
        val l = lesson ?: return
        val i = courseLessons.indexOfFirst { it.id == l.id }
        courseLessons.getOrNull(i + delta)?.let { openLesson(it.id) }
    }

    fun setWatched(id: String, watched: Boolean) {
        viewModelScope.launch {
            runCatching {
                val today = java.time.LocalDate.now().toEpochDay()
                graph.settings.update { s ->
                    s.copy(
                        watchedLessons = if (watched) s.watchedLessons + id else s.watchedLessons - id,
                        lastLessonWatchedDay = when {
                            watched -> today
                            s.lastLessonId == id && s.lastLessonWatchedDay == today -> 0L
                            else -> s.lastLessonWatchedDay
                        },
                    )
                }
            }.onFailure { message = "保存失败：${it.message}" }
        }
    }

    fun setCourseFolder(uri: Uri) {
        scannedFolder = null
        viewModelScope.launch {
            runCatching { graph.settings.update { it.copy(courseFolderUri = uri.toString()) } }
                .onFailure { message = "保存失败：${it.message}" }
        }
    }

    /** 扫描课程文件夹（同一文件夹只扫一次，[force] 强制重扫）。 */
    fun scanVideos(context: Context, folder: String?, force: Boolean = false) {
        if (folder == null) { videos = emptyMap(); unsupportedVideos = emptySet(); videoFolderError = null; scannedFolder = null; return }
        if (!force && folder == scannedFolder) return
        scannedFolder = folder
        val app = context.applicationContext
        videoScanning = true
        viewModelScope.launch {
            try {
                val tree = Uri.parse(folder)
                val found = withContext(Dispatchers.IO) {
                    if (!CourseVideoLocator.hasPermission(app, tree)) null else CourseVideoLocator.scan(app, tree)
                }
                if (found == null) {
                    videos = emptyMap()
                    unsupportedVideos = emptySet()
                    videoFolderError = "文件夹访问权限已失效，请重新选择"
                } else {
                    videos = found.playable
                    unsupportedVideos = found.unsupported
                    videoFolderError = when {
                        found.playable.isEmpty() && found.unsupported.isEmpty() -> "所选文件夹里没有找到以编号开头的视频（如“05、….mp4”）"
                        found.unsupported.isNotEmpty() -> "${found.unsupported.size} 个视频文件不是标准视频格式（文件头被改写，疑似课程平台的加密/专用格式），系统播放器无法播放；请换成平台导出的标准 MP4"
                        else -> null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                videos = emptyMap()
                unsupportedVideos = emptySet()
                videoFolderError = "扫描失败：${e.message}"
            } finally {
                videoScanning = false
            }
        }
    }

    fun videoFor(l: CourseLesson?): Uri? = l?.let { CourseVideoMatcher.find(videos, it.videoKey) }

    fun videoUnsupported(l: CourseLesson?): Boolean =
        l != null && CourseVideoMatcher.normalize(l.videoKey)?.let { it in unsupportedVideos } == true

    private var videoController: CourseVideoController? = null

    /** 当前讲的播放器状态（挂在 ViewModel 上：切 Tab、收起再展开都能续播）。 */
    fun controllerFor(uri: Uri?): CourseVideoController? {
        if (uri == null) return null
        videoController?.takeIf { it.uri == uri }?.let { return it }
        return CourseVideoController(uri).also { videoController = it }
    }

    fun handle(req: NavRequest.Study) {
        when {
            req.lessonId != null -> openLesson(req.lessonId, req.variationId, req.autoSeek)
            req.masterGameId != null -> openMaster(req.masterGameId, req.startPly, req.autoAnalyze)
            req.userGameId != null -> openUser(req.userGameId, req.startPly, req.autoAnalyze)
            else -> {
                open(
                    StudyGame.fromLine(
                        startFen = req.startFen,
                        uci = req.moves,
                        title = req.title,
                        userSide = req.userSide,
                        redName = req.redName,
                        blackName = req.blackName,
                    ),
                    req.startPly,
                )
                if (req.autoAnalyze && record.size > 0 && report == null) {
                    analysisWanted = true
                    startAnalysis(0)
                }
            }
        }
    }

    fun openMaster(id: Long, startPly: Int = 0, autoAnalyze: Boolean = false) {
        loading = "正在载入名局…"
        viewModelScope.launch {
            try {
                val g = withContext(Dispatchers.IO) { graph.knowledge().game(id) }
                if (g == null) {
                    message = "名局 #$id 不存在"
                } else {
                    open(StudyGame.fromMaster(g), startPly)
                    if (autoAnalyze && record.size > 0 && report == null) {
                        analysisWanted = true
                        startAnalysis(0)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "载入失败：${e.message}"
            } finally {
                loading = null
            }
        }
    }

    fun openUser(id: Long, startPly: Int = 0, autoAnalyze: Boolean = false) {
        loading = "正在载入对局…"
        viewModelScope.launch {
            try {
                val e = withContext(Dispatchers.IO) { graph.library.game(id) }
                if (e == null) {
                    message = "对局已删除"
                } else {
                    open(StudyGame.fromUser(e), startPly)
                    if (autoAnalyze && record.size > 0 && report == null) {
                        analysisWanted = true
                        startAnalysis(0)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "载入失败：${e.message}"
            } finally {
                loading = null
            }
        }
    }

    fun open(g: StudyGame, startPly: Int = 0, keepLesson: Boolean = false) {
        if (!keepLesson) { lesson = null; lessonVars = emptyList(); currentVar = null; varBackStack = emptyList(); seekRequest = null }
        stopAnalysis()
        exitGuessInternal()
        coachJob?.cancel(); coachBusy = false; coachThread = emptyList()
        game = g
        record = safeRecord(g.startPosition, g.moves)
        ply = startPly.coerceIn(0, record.size)
        analysisWanted = false
        analysisError = null
        partialEvals = emptyList()
        val stored = g.storedAnalysis?.let { GameAnalysisJson.decode(it) }?.toReport(g.startFen, record.moves)
        stored?.let { putReport(lineKey(record), it) }
        report = reports[lineKey(record)]
        reportMistakeSaved = emptyMap()
        refreshCourseOffBook(record, isCourseView = keepLesson)
    }

    // ================================================================== 翻步与分支

    fun goTo(target: Int) {
        ply = target.coerceIn(0, record.size)
    }

    /** 在当前步走出一着：与原谱相同则前进，否则开辟变着。 */
    fun play(move: Move) {
        val before = record.positionAt(ply)
        if (!before.isLegal(move)) return
        setRecord(record.play(ply, move), ply + 1)
    }

    fun enterVariation(v: StudyVariation) {
        val g = game ?: return
        val base = g.moves.take(v.ply)
        setRecord(safeRecord(g.startPosition, base + v.moves), v.ply + 1)
    }

    fun backToMainline() {
        val g = game ?: return
        // 保持在与主线共同的前缀上
        val common = record.moves.zip(g.moves).takeWhile { (a, b) -> a == b }.size
        setRecord(safeRecord(g.startPosition, g.moves), minOf(ply, common))
    }

    fun truncateHere() {
        if (ply < record.size) setRecord(record.truncate(ply), ply)
    }

    private fun setRecord(r: GameRecord, newPly: Int) {
        val changed = r.moves != record.moves
        record = r
        ply = newPly.coerceIn(0, r.size)
        if (changed) {
            coachThread = emptyList()
            report = reports[lineKey(r)]
            partialEvals = emptyList()
            reportMistakeSaved = emptyMap()
            refreshCourseOffBook(r, isCourseView = lesson != null && !branched)
            if (analysisWanted && report == null) startAnalysis(debounceMs = 600)
            else if (report != null) stopAnalysisJob()
        }
    }

    // ================================================================== 复盘

    /** 当前步可显示的胜率曲线（红方 cp）：复盘结果 > 进行中的部分结果 > 知识库预计算（仅主线前缀）。 */
    fun evalCurve(): List<Int?> {
        val n = record.size + 1
        report?.let { return it.evalCurve }
        val partial = partialEvals.takeIf { it.size == n }
        val preset = game?.presetEvals
        val common = game?.let { g -> record.moves.zip(g.moves).takeWhile { (a, b) -> a == b }.size } ?: 0
        return List(n) { i -> partial?.getOrNull(i) ?: preset?.takeIf { i <= common }?.getOrNull(i) }
    }

    fun turningPoints(): List<Int> {
        val g = game
        val onMain = g != null && !branched
        return TurningPoints.of(report, if (onMain) g?.presetEvals else null, if (onMain) g?.presetTurningPly ?: 0 else 0, record.size)
    }

    fun toggleAnalysis() {
        if (analysisJob?.isActive == true) {
            analysisWanted = false
            stopAnalysisJob()
        } else if (report == null) {
            analysisWanted = true
            startAnalysis(0)
        }
    }

    fun onHidden() {
        visible = false
        stopAnalysisJob()
        guessJob?.cancel()
        if (guessPhase is GuessPhase.Evaluating) guessPhase = GuessPhase.Waiting
        coachJob?.cancel(); coachBusy = false
    }

    fun onShown() {
        visible = true
        if (analysisWanted && report == null && !guessOn) startAnalysis(300)
    }

    private fun startAnalysis(debounceMs: Long) {
        stopAnalysisJob()
        if (!visible || record.size == 0) {
            if (record.size == 0) message = "没有着法可复盘"
            return
        }
        val target = record
        val g = game
        analysisError = null
        analysisJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            analysisRunning = true
            analysisDone = 0
            analysisTotal = target.size + 1
            val evals = MutableList<Int?>(target.size + 1) { null }
            partialEvals = evals.toList()
            try {
                val limit = analysisLimit ?: run {
                    val e = graph.settings.settings.first().engine
                    SearchLimit(depth = e.depth.coerceIn(8, 14), movetimeMs = e.movetimeMs.coerceIn(400L, 1500L)).also { analysisLimit = it }
                }
                if (nodeCache.size > 20_000) nodeCache.clear()
                var doneCount = 0
                val r = withContext(Dispatchers.Default) {
                    GameAnalyzer(graph.engine.searcher()).analyzeCached(
                        startFen = Fen.format(target.start), moves = target.moves, limit = limit, cache = nodeCache, explain = true,
                    ) { i, cp, total ->
                        evals[i] = cp
                        val doneNow = ++doneCount
                        viewModelScope.launch(Dispatchers.Main) {
                            if (record === target) {
                                partialEvals = evals.toList()
                                analysisDone = doneNow
                                analysisTotal = total
                            }
                        }
                    }
                }
                putReport(lineKey(target), r)
                if (record === target) {
                    report = r
                    partialEvals = emptyList()
                }
                // 用户对局（含导入）落库：漏着 / 大漏进入错题本与 FSRS
                val id = g?.userGameId
                if (id != null && g.moves == target.moves) {
                    runCatching { withContext(Dispatchers.IO) { graph.training.attachAnalysis(id, r) } }
                        .onFailure { message = "复盘结果保存失败：${it.message}" }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                analysisError = e.message ?: "引擎不可用"
                analysisWanted = false
            } finally {
                analysisRunning = false
            }
        }
    }

    private fun stopAnalysisJob() {
        analysisJob?.cancel()
        analysisJob = null
        analysisRunning = false
    }

    private fun stopAnalysis() {
        stopAnalysisJob()
        analysisWanted = false
    }

    /** 异步遍历前 24 步规范局面，查询《布局一点通》course_pos 定位脱谱点。 */
    private fun refreshCourseOffBook(target: GameRecord, isCourseView: Boolean) {
        offBookJob?.cancel()
        courseOffBook = null
        if (isCourseView || target.size < 3) return
        offBookJob = viewModelScope.launch {
            val found = runCatching {
                withContext(Dispatchers.IO) { findCourseOffBook(target) }
            }.getOrNull()
            if (record === target) courseOffBook = found
        }
    }

    private suspend fun findCourseOffBook(target: GameRecord): CourseOffBook? {
        val kb = graph.knowledge()
        val maxPly = minOf(24, target.size)
        var lastPly = -1
        var lastHits: List<CoursePositionHit> = emptyList()
        for (p in 1..maxPly) {
            val hits = kb.courseMatchesAt(target.positionAt(p).canonicalKey)
            if (hits.isNotEmpty()) {
                lastPly = p
                lastHits = hits
            }
        }
        // 至少匹配 2 个半回合（1 个完整回合）且后续存在脱谱着法，避免无意义推荐
        if (lastPly < 2 || lastPly >= target.size || lastHits.isEmpty()) return null
        val bestHit = lastHits.sortedWith(
            compareByDescending<CoursePositionHit> { it.nextMoveUci != null }
                .thenByDescending { it.ply == lastPly }
                .thenByDescending { it.verification == "video" }
                .thenByDescending { it.totalPlies },
        ).first()
        val before = target.positionAt(lastPly)
        val played = target.moves[lastPly]
        val playedCn = runCatching { Notation.toChinese(before, played) }.getOrNull()
        val expectedMove = bestHit.nextMoveUci?.let(Move::parseOrNull)?.let { m ->
            when {
                before.isLegal(m) -> m
                before.isLegal(m.mirror()) -> m.mirror()
                else -> null
            }
        }
        val expectedCn = expectedMove?.let { runCatching { Notation.toChinese(before, it) }.getOrNull() }
        return CourseOffBook(
            lastInCoursePly = lastPly,
            deviationPly = lastPly + 1,
            hit = bestHit,
            playedChinese = playedCn,
            expectedChinese = expectedCn,
        )
    }

    /**
     * 显性将当前外部导入/个人对局记为“我的对局（执红/执黑）”：
     * 持久化 user_side，重算准确率/ACPL 并自动同步个人错题与 Tab 5 涨棋体检；名局/课程严禁调用。
     */
    fun claimGameAsMine(side: Side) {
        val g = game ?: return
        val gid = g.userGameId ?: return
        if (!g.canClaimAsMine || branched || claimingGameSide) return
        val currentReport = report
        claimingGameSide = true
        viewModelScope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    graph.training.claimGameSide(gid, side, currentReport)
                }
                if (ok) {
                    game = g.copy(userSide = side)
                    val sideLabel = if (side == Side.RED) "红" else "黑"
                    message = if (currentReport != null) {
                        "已记为我的对局（执$sideLabel），同步计入涨棋体检与首页复仇战！"
                    } else {
                        "已记为我的对局（执$sideLabel），复盘后将自动计入涨棋体检。"
                    }
                } else {
                    message = "该棋谱属于参考棋谱，不计入个人实战统计"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "认领失败：${e.message}"
            } finally {
                claimingGameSide = false
            }
        }
    }

    /** 一键将当前复盘报告中指定一方的 `?`/`??` 写入错题本并生成 FSRS 错题卡。 */
    fun collectReportMistakes(side: Side) {
        val r = report ?: return
        if (reportMistakeSaving) return
        val g = game
        val badPlies = r.plies.filter { it.mover == side && (it.badge == MoveBadge.MISTAKE || it.badge == MoveBadge.BLUNDER) }
        if (badPlies.isEmpty()) {
            message = "${if (side == Side.RED) "红方" else "黑方"}本局无 ?/?? 失误"
            return
        }
        reportMistakeSaving = true
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val items = badPlies.map { p ->
                    val pos = Fen.parse(p.fenBefore, strict = false)
                    MistakeEntity(
                        fen = p.fenBefore,
                        positionKey = pos.canonicalKey,
                        played = p.move.uci,
                        best = p.bestMove?.uci,
                        cpLoss = p.cpLoss,
                        winDrop = p.winDrop,
                        origin = "game",
                        gameId = g?.userGameId,
                        ply = p.ply,
                        explanation = p.explanation?.text.orEmpty(),
                        createdAt = now,
                        lastAt = now,
                    )
                }
                val res = withContext(Dispatchers.IO) { graph.training.addMistakeCards(items) }
                reportMistakeSaved = reportMistakeSaved + (side to res)
                message = when {
                    res.created > 0 && res.existing > 0 -> "已新增 ${res.created} 张错题卡（${res.existing} 张已在复习队列）"
                    res.created > 0 -> "已新增 ${res.created} 张错题卡，已进入 FSRS 复习"
                    res.existing > 0 -> "这 ${res.existing} 处失误已在错题本队列中"
                    else -> "本方暂无可生成错题卡的漏着"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "收录错题失败：${e.message}"
            } finally {
                reportMistakeSaving = false
            }
        }
    }

    private fun putReport(key: String, r: GameReport) {
        reports.remove(key)
        reports[key] = r
        while (reports.size > 24) reports.remove(reports.keys.first())
    }

    /** 当前局面已缓存的引擎多 PV（复盘时 MultiPV=2）。 */
    fun cachedLines(pos: Position): List<PvInfo> {
        val limit = analysisLimit ?: return emptyList()
        return nodeCache[GameAnalyzer.cacheKey(pos, limit)]?.lines.orEmpty()
    }

    /** 当前步的着法讲解：复盘自带 > 本地母题解说（不依赖引擎）。 */
    fun explanationAt(p: Int): Explanation? {
        if (p <= 0 || p > record.size) return null
        report?.plies?.getOrNull(p - 1)?.explanation?.let { return it }
        val before = record.positionAt(p - 1)
        val m = record.moves[p - 1]
        val ev = evalCurve()
        val stm = before.sideToMove
        val ctx = EngineContext(
            evalBeforeCp = ev.getOrNull(p - 1)?.let { it * stm.sign },
            evalAfterCp = ev.getOrNull(p)?.let { it * stm.sign },
            plannedMoves = record.moves.drop(p).take(5),
            ply = p,
        )
        return runCatching { MotifExplainer.explain(before, m, ctx) }.getOrNull()
    }

    // ================================================================== 猜招

    fun startGuess(sides: GuessSides) {
        val g = game ?: return
        if (g.moves.isEmpty()) { message = "这盘棋没有着法可猜"; return }
        stopAnalysisJob()
        if (branched) {
            val common = record.moves.zip(g.moves).takeWhile { (a, b) -> a == b }.size
            record = safeRecord(g.startPosition, g.moves)
            ply = minOf(ply, common)
            report = reports[lineKey(record)]
        }
        if (ply >= record.size) ply = 0
        guessSides = sides
        guessOn = true
        guessPhase = GuessPhase.Waiting
        tally = GuessTally()
    }

    fun exitGuess() {
        exitGuessInternal()
        if (analysisWanted && report == null) startAnalysis(300)
    }

    private fun exitGuessInternal() {
        guessJob?.cancel()
        guessOn = false
        guessPhase = GuessPhase.Waiting
    }

    /** 当前是否轮到用户猜。 */
    fun isGuessTurn(): Boolean =
        guessOn && guessPhase == GuessPhase.Waiting && ply < record.size && guessSides.includes(record.positionAt(ply).sideToMove)

    /** 非猜招方的着法自动走出。 */
    fun autoStep() {
        if (guessOn && guessPhase == GuessPhase.Waiting && ply < record.size && !isGuessTurn()) ply += 1
    }

    fun submitGuess(move: Move) {
        if (!isGuessTurn()) return
        val before = record.positionAt(ply)
        if (!before.isLegal(move)) return
        val master = record.moves[ply]
        val atPly = ply + 1
        guessPhase = GuessPhase.Evaluating(move)
        guessJob = viewModelScope.launch {
            val outcome = evaluateGuess(before, move, master, atPly)
            tally = tally.plus(outcome)
            guessPhase = GuessPhase.Result(outcome)
        }
    }

    fun revealGuess() {
        if (!isGuessTurn()) return
        val before = record.positionAt(ply)
        val master = record.moves[ply]
        val o = GuessOutcome(
            ply = ply + 1, mover = before.sideToMove, user = master, userChinese = Notation.toChinese(before, master),
            master = master, masterChinese = Notation.toChinese(before, master), engineBest = null, engineChinese = null,
            userCp = null, masterCp = null, bestCp = null, revealed = true,
        )
        tally = tally.plus(o)
        guessPhase = GuessPhase.Result(o)
    }

    /** 看完点评后走出大师着法，继续。 */
    fun continueGuess() {
        if (guessPhase !is GuessPhase.Result) return
        guessPhase = GuessPhase.Waiting
        ply = (ply + 1).coerceAtMost(record.size)
    }

    private suspend fun evaluateGuess(before: Position, user: Move, master: Move, atPly: Int): GuessOutcome {
        val fen = Fen.format(before)
        val chinese = { m: Move -> Notation.toChinese(before, m) }
        var best: Move? = null
        var bestCp: Int? = null
        var userCp: Int? = null
        var masterCp: Int? = null
        try {
            val e = graph.settings.settings.first().engine
            val limit = SearchLimit(depth = e.depth.coerceIn(8, 16), movetimeMs = e.movetimeMs.coerceIn(500L, 2500L))
            val res = graph.engine.search(fen, emptyList(), limit, 3)
            best = res.best?.move?.let(Move::parseOrNull)?.takeIf { before.isLegal(it) }
            bestCp = res.best?.let { clampCp(it.score.toCp()) }
            suspend fun cpOf(m: Move): Int? {
                res.lines.firstOrNull { it.move == m.uci }?.let { return clampCp(it.score.toCp()) }
                val after = before.copy().also { it.makeMove(m) }
                if (after.terminalStatus() != null) return 2000 // 将死 / 困毙对方
                val r2 = graph.engine.search(fen, listOf(m.uci), limit, 1)
                return r2.best?.let { -clampCp(it.score.toCp()) }
            }
            userCp = cpOf(user)
            masterCp = if (master == user) userCp else cpOf(master)
            // 一选可能被更深的单着搜索超越：以三者最大值为“最佳”
            bestCp = listOfNotNull(bestCp, userCp, masterCp).maxOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = "引擎不可用，仅比对大师着法（${e.message}）"
        }
        return GuessOutcome(
            ply = atPly, mover = before.sideToMove, user = user, userChinese = chinese(user),
            master = master, masterChinese = chinese(master), engineBest = best, engineChinese = best?.let(chinese),
            userCp = userCp, masterCp = masterCp, bestCp = bestCp,
        )
    }

    // ================================================================== AI 教练

    fun askCoach(question: String?) {
        if (coachBusy) return
        val p = ply
        val r = record
        val before = if (p > 0) r.positionAt(p - 1) else r.positionAt(0)
        val move = if (p > 0) r.moves[p - 1] else null
        val lines = cachedLines(before)
        val analysis = if (lines.isNotEmpty()) {
            SearchResult(Fen.format(before), lines.first().move, null, lines, before.sideToMove)
        } else null
        val req = CoachRequest(
            fen = Fen.format(before),
            move = move,
            analysis = analysis,
            evalAfterRed = evalCurve().getOrNull(p),
            report = report,
            question = question?.takeIf { it.isNotBlank() },
        )
        val label = question?.takeIf { it.isNotBlank() } ?: if (move != null) "教练长评：${r.label(p)}" else "教练长评：开局"
        coachBusy = true
        coachJob = viewModelScope.launch {
            try {
                val reply = graph.coach.explain(req)
                coachThread = (coachThread + (label to reply)).takeLast(6)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "教练暂不可用：${e.message}"
            } finally {
                coachBusy = false
            }
        }
    }

    // ================================================================== 跨页与收藏

    fun sparRequest(): NavRequest.Spar {
        val g = game
        return NavRequest.Spar(
            startFen = Fen.format(record.start),
            moves = record.moves.take(ply).map { it.uci },
            title = "打谱续战：${g?.title ?: "自由局面"}",
            source = "打谱 · ${g?.title.orEmpty()} 第${ply}步",
            referenceLine = record.moves.map { it.uci },
        )
    }

    fun openingRequest(fullLine: Boolean = false): NavRequest.Opening {
        val ms = if (fullLine) record.moves else record.moves.take(ply)
        val cur = if (fullLine) ply.coerceIn(0, record.size) else ms.size
        return NavRequest.Opening(Fen.format(record.start), ms.map { it.uci }, cursor = cur)
    }

    /** 收录开局部分到开局库（生成 FSRS 复习卡）。[side] 为用户执的一方。 */
    fun saveOpening(side: Side) {
        val v = currentVar
        if (v != null && !branched) {
            viewModelScope.launch {
                try {
                    val rank = graph.settings.settings.first().trainingRank
                    val cards = withContext(Dispatchers.IO) { graph.training.addLine(v.line, side, rank, withMirror = false) }
                    val sideLabel = if (side == Side.RED) "红" else "黑"
                    message = if (cards > 0) {
                        "已收录课程深谱「${v.title}」（执$sideLabel，全线 ${v.line.moves.size} 步，新增 $cards 张复习卡）"
                    } else {
                        "「${v.title}」（执$sideLabel）已在武器库中"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = "收录失败：${e.message}"
                }
            }
            return
        }
        val g = game ?: return
        val n = (if (ply >= 4) ply else minOf(record.size, 20)).coerceAtMost(40)
        if (n < 2) { message = "至少需要两步着法才能收录"; return }
        val moves = record.moves.take(n)
        val chinese = Notation.lineToChinese(record.start, moves)
        val uci = moves.joinToString(" ") { it.uci }
        viewModelScope.launch {
            try {
                val rank = graph.settings.settings.first().trainingRank
                val line = RepertoireEntity(
                    name = "${g.title.take(16)} · 前${n}步",
                    side = if (side == Side.RED) "red" else "black",
                    startFen = Fen.format(record.start),
                    moves = uci,
                    chinese = chinese.joinToString(" "),
                    systemId = g.systemId,
                    source = "study",
                    sourceRef = "${g.key}|$uci",
                )
                val (_, cards) = withContext(Dispatchers.IO) { graph.training.addRepertoireLine(line, rank) }
                message = "已收录到开局库（执${if (side == Side.RED) "红" else "黑"}，前 $n 步，新增 $cards 张复习卡）"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "收录失败：${e.message}"
            }
        }
    }

    /** 把当前棋谱（含当前变着）存入“我的棋谱”。 */
    fun saveToLibrary() {
        val g = game ?: return
        val tree = toTree()
        viewModelScope.launch {
            try {
                val id = withContext(Dispatchers.IO) { graph.library.saveImportedGames(listOf(tree), source = "study") }.firstOrNull()
                if (id != null && id > 0) {
                    if (!branched) {
                        game = g.copy(userGameId = id, key = "user:$id")
                        // 已有复盘则一并写入
                        report?.let { r -> withContext(Dispatchers.IO) { graph.training.attachAnalysis(id, r) } }
                    }
                    message = "已存入我的棋谱"
                } else message = "保存失败"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "保存失败：${e.message}"
            }
        }
    }

    fun toTree(): GameTree {
        val g = game
        val t = GameTree.fromMoves(Fen.format(record.start), record.moves)
        t.headers["Event"] = g?.title ?: "打谱"
        if (g != null && !branched) t.headers["Result"] = g.result
        return t
    }

    fun pgnText(): String = Importers.toPgn(toTree())

    // ================================================================== 名局库

    fun loadSystems() {
        if (systems.isNotEmpty()) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val kb = graph.knowledge()
                    kb.systems().map { it to kb.countGames(systemId = it.id) }.filter { it.second > 0 }
                }
            }.onSuccess { systems = it }
        }
    }

    fun setLibraryFilter(query: String = libQuery, system: String? = libSystem) {
        libQuery = query
        libSystem = system
        libJob?.cancel()
        libEnd = false
        libJob = viewModelScope.launch {
            delay(250)
            libLoading = true
            try {
                val (list, total) = withContext(Dispatchers.IO) {
                    val kb = graph.knowledge()
                    kb.findGames(query, system, PAGE, 0) to kb.countGames(query, system)
                }
                libGames = list
                libTotal = total
                libEnd = list.size >= total
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "检索失败：${e.message}"
            } finally {
                libLoading = false
            }
        }
    }

    fun loadMoreGames() {
        if (libLoading || libEnd || libJob?.isActive == true) return
        val q = libQuery
        val s = libSystem
        val offset = libGames.size
        libJob = viewModelScope.launch {
            libLoading = true
            try {
                val more = withContext(Dispatchers.IO) { graph.knowledge().findGames(q, s, PAGE, offset) }
                libGames = libGames + more
                libEnd = more.size < PAGE || libGames.size >= libTotal
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "加载失败：${e.message}"
            } finally {
                libLoading = false
            }
        }
    }

    fun deleteUserGame(id: Long) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { graph.library.deleteGame(id) } }
                .onSuccess { if (game?.userGameId == id) game = game?.copy(userGameId = null, storedAnalysis = null); message = "已删除" }
                .onFailure { message = "删除失败：${it.message}" }
        }
    }

    // ================================================================== 导入

    /** 导入一个文件 / 一段文本：棋谱存入“我的棋谱”，单局面直接打开，开局库待选择执子方后保存。 */
    fun importBytes(name: String, bytes: ByteArray, openFirst: Boolean = true) {
        importing = true
        viewModelScope.launch {
            val id = ++importSeq
            val entry = try {
                when (val r = graph.importers.import(bytes, name)) {
                    is ImportResult.Games -> {
                        val ids = withContext(Dispatchers.IO) { graph.library.saveImportedGames(r.games, source = "import") }
                        val pairs = r.games.take(30).mapIndexed { i, t -> ids.getOrNull(i)?.takeIf { it > 0 } to t }
                        if (openFirst) pairs.firstOrNull()?.let { (gid, t) -> open(StudyGame.fromTree(t, gid, name)) }
                        ImportEntry(
                            id, name, r.format.label,
                            "已存入我的棋谱 ${r.games.size} 局" + (if (r.failures > 0) "，${r.failures} 局解析失败已跳过" else "") +
                                (if (r.games.any { it.nodeCount() > it.mainline().size + 1 }) "（含变着）" else ""),
                            error = false, games = pairs,
                        )
                    }
                    is ImportResult.SinglePosition -> {
                        if (openFirst) open(StudyGame.fromLine(r.fen, emptyList(), "导入局面：$name"))
                        ImportEntry(id, name, r.format.label, "已在棋盘上打开该局面，可自由走子研究", error = false, fen = r.fen)
                    }
                    is ImportResult.Book -> ImportEntry(
                        id, name, r.format.label,
                        "开局库：${r.book.lines.size} 条变化、${r.book.positions} 个局面" + (if (r.book.illegal > 0) "（${r.book.illegal} 条非法记录已丢弃）" else "") + "。请选择执子方保存：",
                        error = false, book = r.book, bookName = r.name,
                    )
                    is ImportResult.Failed -> ImportEntry(id, name, r.format?.label ?: "未知格式", "导入失败：${r.reason}", error = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ImportEntry(id, name, "—", "导入失败：${e.message ?: e.javaClass.simpleName}", error = true)
            }
            imports = listOf(entry) + imports
            importing = false
        }
    }

    fun importFailed(name: String, reason: String) {
        imports = listOf(ImportEntry(++importSeq, name, "—", "读取失败：$reason", error = true)) + imports
    }

    fun saveBook(entry: ImportEntry, side: Side) {
        val book = entry.book ?: return
        viewModelScope.launch {
            try {
                val n = withContext(Dispatchers.IO) { graph.library.saveBook(book, entry.bookName.substringBeforeLast('.'), side) }
                imports = imports.map {
                    if (it.id == entry.id) it.copy(bookSaved = true, message = "开局库已保存（执${if (side == Side.RED) "红" else "黑"}），写入 $n 条开局线，可在“开局背谱”中练习") else it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "开局库保存失败：${e.message}"
            }
        }
    }

    fun clearImports() { imports = emptyList() }

    override fun onCleared() {
        analysisJob?.cancel()
        guessJob?.cancel()
        coachJob?.cancel()
    }

    companion object {
        const val PAGE = 40

        fun lineKey(r: GameRecord): String = Fen.format(r.start) + "|" + r.moves.joinToString("") { it.uci }

        /** 构造棋谱；遇到非法着法时截断（防御损坏数据）。 */
        fun safeRecord(start: Position, moves: List<Move>): GameRecord {
            val pos = start.copy()
            var n = 0
            for (m in moves) {
                if (!pos.isLegal(m)) break
                pos.makeMove(m)
                n++
            }
            return GameRecord.of(start, moves.take(n))
        }
    }
}
