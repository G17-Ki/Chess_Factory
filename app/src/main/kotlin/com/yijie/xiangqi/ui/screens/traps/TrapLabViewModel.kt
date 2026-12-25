package com.yijie.xiangqi.ui.screens.traps

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.data.knowledge.OpeningSystem
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.knowledge.TrapLines
import com.yijie.xiangqi.data.knowledge.isClassic
import com.yijie.xiangqi.data.knowledge.lines
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.data.user.CardEntity
import com.yijie.xiangqi.data.user.ReviewOutcome
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.fsrs.CardKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** 飞刀实验室内的页面。 */
sealed interface TrapPage {
    data object Library : TrapPage
    data class Detail(val trap: Trap) : TrapPage
    data object Drill : TrapPage
}

/** 某把飞刀在用户 FSRS 中的状态。 */
data class TrapCardInfo(val trapId: Long, val cards: List<CardEntity>) {
    val reps: Int get() = cards.sumOf { it.reps }
    val lapses: Int get() = cards.sumOf { it.lapses }
    fun dueNow(now: Long): Boolean = cards.any { !it.suspended && (it.reps == 0 || it.due <= now) }
}

/** 一题：一把飞刀 + 维度。 */
data class DrillTask(val trap: Trap, val role: TrapRole)

/** 训练回合（一组题）的统计。 */
class DrillSession(val title: String, val tasks: List<DrillTask>) {
    var index by mutableIntStateOf(0)
    var attempts by mutableIntStateOf(0)
    var solved by mutableIntStateOf(0)
    var streak by mutableIntStateOf(0)
    var bestStreak by mutableIntStateOf(0)
    var score by mutableIntStateOf(0)
    var lastPoints by mutableIntStateOf(0)
    var lastOutcome by mutableStateOf<ReviewOutcome?>(null)
    var outcomeNote by mutableStateOf<String?>(null)
    var finished by mutableStateOf(false)
    /** 已计入 FSRS 的题（每回合每题只记首次尝试）。 */
    val submitted = HashSet<Pair<Long, TrapRole>>()

    val current: DrillTask? get() = tasks.getOrNull(index)
    val accuracy: Float get() = if (attempts == 0) 0f else solved.toFloat() / attempts
}

/**
 * 飞刀实验室状态（Activity 级 ViewModel：切换底部 Tab 后筛选、详情与训练进度保留）。
 * 引擎相关的协程（实时分析、训练验算、对手应着）由界面在组合内启动，离开页面即取消。
 */
class TrapLabViewModel(private val graph: DataGraph) : ViewModel() {

    val settings: StateFlow<Settings> = graph.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    // ------------------------------------------------------------ 筛选
    var role by mutableStateOf(TrapRole.ACTIVE)
        private set
    /** 用户执子方；null 为双方。 */
    var userSide by mutableStateOf<Side?>(null)
        private set
    var systemId by mutableStateOf<String?>(null)
        private set
    var minStars by mutableIntStateOf(1)
        private set
    var rank by mutableStateOf(Rank.L7)
        private set
    var sortByFrequency by mutableStateOf(true)
        private set

    var systems by mutableStateOf<List<OpeningSystem>>(emptyList())
        private set
    var classic by mutableStateOf<List<Trap>>(emptyList())
        private set
    var mined by mutableStateOf<List<Trap>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var total by mutableIntStateOf(0)
        private set

    /** trapId → FSRS 卡片状态。 */
    var cardInfo by mutableStateOf<Map<Long, TrapCardInfo>>(emptyMap())
        private set

    // ------------------------------------------------------------ 页面
    var page by mutableStateOf<TrapPage>(TrapPage.Library)
        private set
    private val backStack = ArrayDeque<TrapPage>()

    // 详情
    var detailRole by mutableStateOf(TrapRole.ACTIVE)
    var detailSafeTab by mutableStateOf(false)
    var detailPly by mutableIntStateOf(0)
    var detailLines by mutableStateOf<TrapLines?>(null)
        private set

    // 训练
    var session by mutableStateOf<DrillSession?>(null)
        private set
    var controller by mutableStateOf<DrillController?>(null)
        private set
    var opponentRank by mutableStateOf(Rank.L7)
    var baitMode by mutableStateOf(BaitMode.RANDOM)
    var message by mutableStateOf<String?>(null)

    private var reloadJob: Job? = null
    private var initialized = false
    private val random = Random.Default

    init {
        viewModelScope.launch {
            val s = graph.settings.current()
            rank = s.trainingRank
            opponentRank = s.sparringRank.coerceIn(Rank.L6, Rank.L8)
            initialized = true
            reload()
        }
        viewModelScope.launch {
            runCatching {
                combine(graph.training.observeCardsOfKind(CardKind.TRAP), graph.training.observeCardsOfKind(CardKind.COUNTER_TRAP)) { a, b -> a + b }
                    .collect { all -> cardInfo = all.groupBy { it.sourceId }.mapValues { (id, cs) -> TrapCardInfo(id, cs) } }
            }
        }
    }

    // ------------------------------------------------------------ 库
    fun updateRole(r: TrapRole) { if (r != role) { role = r; reload() } }
    fun updateSide(s: Side?) { if (s != userSide) { userSide = s; reload() } }
    fun updateSystem(id: String?) { if (id != systemId) { systemId = id; reload() } }
    fun updateStars(n: Int) { if (n != minStars) { minStars = n; reload() } }
    fun updateRank(r: Rank) { if (r != rank) { rank = r; reload() } }
    fun updateSort(byFreq: Boolean) { if (byFreq != sortByFrequency) { sortByFrequency = byFreq; reload() } }

    fun reload() {
        if (!initialized) return
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            loading = true
            try {
                val kb = graph.knowledge()
                val r = role
                val (sys, list, count) = withContext(Dispatchers.IO) {
                    val trapper = userSide?.let { r.trapperFor(it) }
                    val l = kb.traps(systemId, trapper, minStars, if (sortByFrequency) rank else null, limit = 1000).filter { r.supports(it) }
                    Triple(kb.systems(), l, kb.stats().traps)
                }
                systems = sys
                total = count
                classic = list.filter { it.isClassic }.sortedByDescending { it.cpDrop }
                mined = list.filter { !it.isClassic }
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = "知识库加载失败：${e.message ?: e::class.simpleName}"
            } finally {
                loading = false
            }
        }
    }

    fun systemName(id: String?): String = systems.firstOrNull { it.id == id }?.name ?: "其他开局"

    fun dueCount(now: Long = System.currentTimeMillis()): Int = cardInfo.values.sumOf { info ->
        info.cards.count { !it.suspended && !it.mirrored && (it.reps == 0 || it.due <= now) }
    }

    // ------------------------------------------------------------ 导航
    private fun push(p: TrapPage) {
        if (page != p) backStack.addLast(page)
        page = p
    }

    /** @return 是否处理了返回 */
    fun back(): Boolean {
        if (page == TrapPage.Library) return false
        val prev = backStack.removeLastOrNull() ?: TrapPage.Library
        if (page == TrapPage.Drill) controller = null
        page = prev
        if (prev == TrapPage.Library) backStack.clear()
        return true
    }

    fun openTrap(trap: Trap, viewRole: TrapRole = if (role.supports(trap)) role else TrapRole.ACTIVE) {
        val lines = trap.lines()
        detailLines = lines
        detailRole = viewRole
        detailSafeTab = false
        detailPly = lines.baitIndex
        push(TrapPage.Detail(trap))
    }

    /** 跨 Tab 请求：打开指定飞刀。 */
    fun openTrapById(id: Long) {
        viewModelScope.launch {
            val trap = runCatching { val kb = graph.knowledge(); withContext(Dispatchers.IO) { kb.trap(id) } }.getOrNull()
            if (trap == null) { message = "未找到该飞刀（#$id）"; return@launch }
            backStack.clear()
            page = TrapPage.Library
            openTrap(trap)
        }
    }

    // ------------------------------------------------------------ 复习
    fun addToReview(trap: Trap) {
        viewModelScope.launch {
            message = try {
                val n = graph.training.addTrap(trap, rank)
                if (n > 0) "已加入复习：$n 张卡（痛击卡${if (trap.safeMove != null) " + 反飞刀卡" else ""}）" else "这把飞刀已在复习队列中"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                "加入失败：${e.message}"
            }
        }
    }

    // ------------------------------------------------------------ 训练
    fun startDrill(tasks: List<DrillTask>, title: String) {
        val list = tasks.filter { it.role.supports(it.trap) }
        if (list.isEmpty()) { message = "没有可练的飞刀"; return }
        val s = DrillSession(title, list)
        session = s
        newController(s.current!!, keepBranch = null)
        push(TrapPage.Drill)
    }

    fun drillSingle(trap: Trap, r: TrapRole) = startDrill(listOf(DrillTask(trap, r)), cleanTrapTitle(trap.name))

    /** 按当前筛选随机抽题（经典 + 挖掘）。 */
    fun drillFiltered() {
        val pool = (classic + mined).shuffled(random).take(SESSION_SIZE)
        startDrill(pool.map { DrillTask(it, role) }, "${role.title} · 随机实战")
    }

    /** 今日到期的飞刀卡（FSRS 队列）。 */
    fun drillDue() {
        viewModelScope.launch {
            try {
                val items = graph.training.drill(setOf(CardKind.TRAP, CardKind.COUNTER_TRAP), limit = SESSION_SIZE)
                val kb = graph.knowledge()
                val tasks = withContext(Dispatchers.IO) {
                    items.filter { !it.card.mirrored }
                        .mapNotNull { item -> TrapRole.of(item.kind)?.let { r -> kb.trap(item.card.sourceId)?.let { DrillTask(it, r) } } }
                        .distinctBy { it.trap.id to it.role }
                }
                if (tasks.isEmpty()) message = "今天没有到期的飞刀卡，去库里挑几把加入复习吧"
                else startDrill(tasks, "今日飞刀复习")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "读取复习队列失败：${e.message}"
            }
        }
    }

    fun retry() {
        val s = session ?: return
        val c = controller ?: return
        newController(s.current ?: return, keepBranch = c.script.branch)
    }

    fun next() {
        val s = session ?: return
        if (s.index + 1 >= s.tasks.size) {
            s.finished = true
            controller = null
            return
        }
        s.index++
        s.lastOutcome = null
        s.outcomeNote = null
        newController(s.current!!, keepBranch = null)
    }

    fun restartSession() {
        val s = session ?: return
        startDrillReplace(DrillSession(s.title, s.tasks.shuffled(random)))
    }

    private fun startDrillReplace(s: DrillSession) {
        session = s
        newController(s.current!!, keepBranch = null)
    }

    fun cycleOpponentRank() {
        val i = OPPONENT_RANKS.indexOf(opponentRank)
        opponentRank = OPPONENT_RANKS[(i + 1).mod(OPPONENT_RANKS.size)]
    }

    fun cycleBaitMode() {
        baitMode = BaitMode.entries[(baitMode.ordinal + 1) % BaitMode.entries.size]
    }

    fun setTimeLimit(sec: Int) {
        val v = sec.coerceIn(MIN_TIME_SEC, MAX_TIME_SEC)
        viewModelScope.launch { graph.settings.update { it.copy(reflexTimeLimitSec = v) } }
    }

    private fun newController(task: DrillTask, keepBranch: DrillBranch?) {
        val branch = keepBranch ?: when (baitMode) {
            BaitMode.ALWAYS -> DrillBranch.BAIT
            BaitMode.NEVER -> DrillBranch.SAFE
            BaitMode.RANDOM -> if (random.nextDouble() < baitProbability(opponentRank)) DrillBranch.BAIT else DrillBranch.SAFE
        }
        val limit = settings.value.reflexTimeLimitSec.coerceIn(MIN_TIME_SEC, MAX_TIME_SEC) * 1000L
        controller = DrillController(task.trap, task.role, opponentRank, branch, limit)
    }

    /** 训练结束（成功或失败）：计分并把首次尝试写入 FSRS。每个控制器只调用一次。 */
    fun report(c: DrillController) {
        val s = session ?: return
        if (c.reported || !c.finished) return
        c.reported = true
        val r = c.result()
        s.attempts++
        if (r.success) {
            s.solved++
            s.streak++
            s.bestStreak = maxOf(s.bestStreak, s.streak)
            val pts = DrillScoring.points(c.trap.stars, r.keyRemainingFraction, r.usedHint, s.streak)
            s.lastPoints = pts
            s.score += pts
        } else {
            s.streak = 0
            s.lastPoints = 0
        }
        val key = c.trap.id to c.role
        if (!c.script.recordsCard) {
            s.outcomeNote = "“对手不上当”分支只计入本回合成绩"
            return
        }
        if (!r.reachedKey) {
            s.outcomeNote = "尚未走到关键着，不计入复习记录"
            return
        }
        if (key in s.submitted) {
            s.outcomeNote = "本回合已记录过这把飞刀，重练不重复计分"
            return
        }
        s.submitted += key
        viewModelScope.launch {
            try {
                val cards = graph.training.ensureTrapCards(c.trap, rank)
                val card = cards.firstOrNull { it.cardKind == c.role.cardKind && !it.mirrored } ?: return@launch
                val item = graph.training.reviewItemOf(card)
                val outcome = graph.training.submit(
                    item = item,
                    playedMove = r.keyPlayed?.uci,
                    latencyMs = r.keyLatencyMs,
                    retries = if (r.continuationFailed) 1 else 0,
                    usedHint = r.usedHint,
                    timedOut = r.timedOut,
                    cpLoss = r.cpLoss,
                    engineAccepted = r.keyEngineAccepted,
                )
                s.lastOutcome = outcome
                s.outcomeNote = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                s.outcomeNote = "复习记录写入失败：${e.message}"
            }
        }
    }

    companion object {
        const val SESSION_SIZE = 10
        const val MIN_TIME_SEC = 3
        const val MAX_TIME_SEC = 60
    }
}
