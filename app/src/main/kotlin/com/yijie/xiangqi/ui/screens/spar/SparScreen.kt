package com.yijie.xiangqi.ui.screens.spar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.MasteryProfileChip
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.ConsumeNavRequests
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 进阶实战的页面状态：切换底部 Tab 时保留（对局 / 题目 / 残局关卡都不丢）。 */
class SparViewModel : ViewModel() {
    var section by mutableIntStateOf(0)
    /** 战术专题子模式：0=专项精练，1=连杀排雷生存赛。 */
    var puzzleSubMode by mutableIntStateOf(0)
    val sparring = SparringModel()
    val puzzles = PuzzleModel()
    val survival = SurvivalRushModel()
    val endgames = EndgameModel()
    var kb by mutableStateOf<KnowledgeBase?>(null)
    var kbError by mutableStateOf<String?>(null)
    /** 已读入设置中的陪练段位 / 风格。 */
    var sparSettingsLoaded = false
    /** 已播放终局音效的对局序号。 */
    var announcedSeq = -1
    var endgameAnnounced = -1

    /** 写库类操作：放在 ViewModel 作用域，切页不中断。 */
    fun persist(block: suspend () -> Unit): Job = viewModelScope.launch { block() }
}

/** 由 NavRequest.Spar 的 起始 FEN + UCI 序列 构造陪练设定（逐着经规则内核校验，遇非法着即截断）。 */
internal fun setupFrom(req: NavRequest.Spar, fallback: SparSetup): SparSetup {
    val start = runCatching { Fen.parse(req.startFen, strict = false) }.getOrNull()
    val fen = if (start == null) Position.START_FEN else Fen.format(start)
    val pos = Fen.parse(fen, strict = false)
    val prefix = ArrayList<Move>()
    for (u in req.moves) {
        val m = Move.parseOrNull(u) ?: break
        if (!pos.isLegal(m)) break
        pos.makeMove(m)
        prefix += m
    }
    return SparSetup(
        startFen = if (start == null || fen == Fen.format(Fen.parse(Position.START_FEN, strict = false))) Position.START_FEN else fen,
        prefix = prefix,
        title = req.title,
        source = req.source,
        referenceLine = req.referenceLine.mapNotNull(Move::parseOrNull),
        examId = req.examId,
        userSide = req.userSide,
        rank = req.rank ?: fallback.rank,
        style = fallback.style,
        blunderGuard = if (req.examId != null) false else fallback.blunderGuard,
        clock = fallback.clock,
    )
}

/**
 * 进阶实战：①定式断点实战陪练 ②中局审局与战术专题 ③业9 必会实用残局。
 */
@Composable
fun SparScreen(modifier: Modifier = Modifier) {
    val vm: SparViewModel = viewModel()
    val graph = LocalDataGraph.current
    val store = remember(graph) { SparProgressStore(graph.progress) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        vm.puzzles.syncStore(store)
        if (vm.kb == null) {
            try {
                vm.kb = graph.knowledge()
                vm.kbError = null
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                vm.kbError = "知识库不可用：${t.message}"
            }
        }
    }

    ConsumeNavRequests(AppTab.SPAR) { req ->
        when (req) {
            is NavRequest.Spar -> {
                vm.section = 0
                scope.launch {
                    val s = runCatching { graph.settings.current() }.getOrNull()
                    val base = SparSetup(
                        rank = s?.sparringRank ?: vm.sparring.setup.rank,
                        style = s?.sparringStyle ?: vm.sparring.setup.style,
                        blunderGuard = s?.sparringBlunderGuard ?: vm.sparring.setup.blunderGuard,
                        clock = s?.sparringClock ?: vm.sparring.setup.clock,
                    )
                    vm.sparring.start(setupFrom(req, base))
                }
            }
            is NavRequest.SparSection -> {
                vm.section = req.section.coerceIn(0, 2)
            }
            else -> Unit
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    Column(modifier.fillMaxSize()) {
        val sp = vm.sparring
        val (subtitle, pill) = when (vm.section) {
            0 -> "定式断点陪练 · 拟人化业5~业9" to
                if (sp.setup.isExam && sp.phase != SparringModel.Phase.SETUP) "考核局 · ${sp.setup.rank.label}" else sp.setup.rank.label + " · " + sp.setup.style.label
            1 -> if (vm.puzzleSubMode == 1) {
                "连杀排雷生存赛 · ${vm.survival.state.preset.label}" to "最佳 ${vm.survival.bestForCurrent} 题"
            } else {
                "中局审局与战术专题" to "等级分 ${vm.puzzles.rating}"
            }
            else -> "业9 必会实用残局 · 引擎防守通关" to "已通关 ${vm.endgames.stars.size}"
        }
        if (adaptive.isShortHeight) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "实战",
                    fontFamily = BrandKaiFamily,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    SegmentedTabs(listOf("实战陪练", "战术专题", "残局通关"), vm.section, onSelect = { vm.section = it })
                }
                Spacer(Modifier.width(6.dp))
                StatusPill(pill, color = MaterialTheme.colorScheme.primary, horizontalPadding = 8.dp, verticalPadding = 3.dp)
            }
        } else {
            ScreenHeader("进阶实战", subtitle) {
                StatusPill(pill, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(5.dp))
                MasteryProfileChip()
            }
            AdaptiveCenteredBox(maxWidth = if (adaptive.windowWidthDp >= 600) 720.dp else null) {
                SegmentedTabs(listOf("实战陪练", "战术专题", "残局通关"), vm.section, onSelect = { vm.section = it })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = if (adaptive.isShortHeight) 2.dp else 6.dp)) {
            when (vm.section) {
                0 -> SparringPane(vm, Modifier.fillMaxSize())
                1 -> PuzzlePane(vm, store, Modifier.fillMaxSize())
                else -> EndgamePane(vm, store, Modifier.fillMaxSize())
            }
        }
    }
}
