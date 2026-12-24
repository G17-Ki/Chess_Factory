package com.yijie.xiangqi.ui.screens.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.engine.android.EngineState
import com.yijie.xiangqi.engine.android.PikafishManager
import com.yijie.xiangqi.training.Searcher

@Composable
fun rememberPikafish(): PikafishManager {
    val context = LocalContext.current
    return remember { PikafishManager.get(context) }
}

/** 供 core-training（陪练、复盘）使用的搜索适配。 */
fun PikafishManager.searcher(): Searcher = Searcher { fen, limit, multiPv -> search(fen, emptyList(), limit, multiPv) }

/** 引擎状态的中文短语。 */
@Composable
fun engineStatusText(manager: PikafishManager): String {
    val state by manager.state.collectAsState()
    return when (val s = state) {
        EngineState.Idle -> "引擎待命"
        EngineState.Preparing -> "引擎加载中…"
        is EngineState.Ready -> "Pikafish 就绪"
        is EngineState.Error -> "引擎异常：${s.message}"
    }
}

/** 交换走子方后的 FEN（用于“若轮到对方走”的威胁探测）；走子方被将军时返回 null。 */
fun passTurnFen(pos: Position): String? {
    if (pos.isInCheck(pos.sideToMove)) return null
    val parts = Fen.format(pos).split(' ').toMutableList()
    if (parts.size < 2) return null
    parts[1] = if (parts[1] == "w" || parts[1] == "r") "b" else "w"
    return parts.joinToString(" ")
}
