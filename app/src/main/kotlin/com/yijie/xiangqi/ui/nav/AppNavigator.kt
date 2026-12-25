package com.yijie.xiangqi.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.data.DataGraph
import com.yijie.xiangqi.training.Rank

/** 底部导航五个一级页面。 */
enum class AppTab(val label: String) {
    OPENINGS("开局背谱"),
    TRAPS("飞刀实验室"),
    STUDY("高速打谱"),
    SPAR("进阶实战"),
    MASTERY("段位成长"),
}

/**
 * 跨 Tab 跳转请求（“从此局开打”、“在打谱台打开”、“去练这把飞刀”等）。
 * 局面统一以 起始 FEN + UCI 着法序列 表示，接收方自行回放（全部经过规则内核校验）。
 */
sealed interface NavRequest {
    val tab: AppTab

    /** 从任意局面开打陪练。rank 为空时用设置中的陪练段位。 */
    data class Spar(
        val startFen: String = Position.START_FEN,
        val moves: List<String> = emptyList(),
        val title: String,
        val rank: Rank? = null,
        /** 来源标签（如 “开局 · 中炮过河车”）用于赛后脱谱点定位。 */
        val source: String = "",
        /** 赛后“第一手脱谱点”比对所用的参考主线（UCI，自 startFen 起）；可空。 */
        val referenceLine: List<String> = emptyList(),
        /** 段位认证考核局：非空时赛后调用 MasteryRepository.recordExamGame(examId, gameId, score)。 */
        val examId: Long? = null,
        /** 用户执哪一方；null = 轮到谁走用户就执谁（从局面开打的默认）。 */
        val userSide: com.yijie.xiangqi.core.Side? = null,
    ) : NavRequest { override val tab get() = AppTab.SPAR }

    /** 在打谱台打开一盘棋：知识库名局 / 用户对局 / 视频课程某讲某变化 / 任意着法序列。 */
    data class Study(
        val masterGameId: Long? = null,
        val userGameId: Long? = null,
        val lessonId: String? = null,
        val variationId: String? = null,
        val autoSeek: Boolean = false,
        val startFen: String = Position.START_FEN,
        val moves: List<String> = emptyList(),
        val title: String = "",
        val startPly: Int = 0,
        /** true 时打开后立即在后台触发倒序 TT 全盘复盘（剪贴板/导局一键抓漏专用）。 */
        val autoAnalyze: Boolean = false,
        val userSide: com.yijie.xiangqi.core.Side? = null,
        val redName: String? = null,
        val blackName: String? = null,
    ) : NavRequest { override val tab get() = AppTab.STUDY }

    /** 切换到进阶实战下的指定分段（0=实战陪练，1=战术专题，2=残局精练，3=对局记录），不重置进行中的对局。 */
    data class SparSection(val section: Int) : NavRequest { override val tab get() = AppTab.SPAR }

    /** 打开飞刀实验室的指定飞刀。 */
    data class Trap(val trapId: Long) : NavRequest { override val tab get() = AppTab.TRAPS }

    /** 在开局树中定位局面（startFen + moves，[cursor] 为空时停在末尾），打开某条 line，或直达某条课程变化速背。 */
    data class Opening(
        val startFen: String = Position.START_FEN,
        val moves: List<String> = emptyList(),
        val lineId: Long? = null,
        val cursor: Int? = null,
        val courseVarId: String? = null,
    ) : NavRequest { override val tab get() = AppTab.OPENINGS }

    /** 打开段位成长下的某个子页（如错题本、设置；[settingsTab] 可选直达某设置页如 "TRAINING"）。 */
    data class Mastery(val section: MasterySection, val settingsTab: String? = null) : NavRequest { override val tab get() = AppTab.MASTERY }
}

enum class MasterySection { OVERVIEW, MISTAKES, EXAMS, SETTINGS }

/** App 级导航状态：当前 Tab + 待目标 Tab 消费的请求。 */
@Stable
class AppNavigator(initial: AppTab = AppTab.OPENINGS) {
    var tab: AppTab by mutableStateOf(initial)
    var pending: NavRequest? by mutableStateOf(null)
        private set

    fun select(t: AppTab) { tab = t }

    fun open(request: NavRequest) {
        pending = request
        tab = request.tab
    }

    /** 由目标 Tab 调用：取出并清空属于自己的请求。 */
    fun consume(t: AppTab): NavRequest? {
        val p = pending
        return if (p != null && p.tab == t) { pending = null; p } else null
    }
}

val LocalAppNavigator = staticCompositionLocalOf<AppNavigator> { error("AppNavigator not provided") }

/** 数据层容器（进程单例）。预览/测试外不可缺省。 */
val LocalDataGraph = staticCompositionLocalOf<DataGraph> { error("DataGraph not provided") }

/** 在 Tab 页面里接收跨页请求：每当有发给 [tab] 的请求时回调一次。 */
@Composable
fun ConsumeNavRequests(tab: AppTab, onRequest: (NavRequest) -> Unit) {
    val nav = LocalAppNavigator.current
    val cb by rememberUpdatedState(onRequest)
    val p = nav.pending
    LaunchedEffect(p) {
        nav.consume(tab)?.let { cb(it) }
    }
}
