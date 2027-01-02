package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.audio.LocalGameFeedback
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.cloud.CloudResult
import com.yijie.xiangqi.data.knowledge.CoursePositionHit
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.user.WeaponEntity
import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.GameRecord
import com.yijie.xiangqi.ui.board.MoveListStrip
import com.yijie.xiangqi.ui.board.WdlBar
import com.yijie.xiangqi.ui.board.XiangqiBoard
import com.yijie.xiangqi.ui.board.rememberBoardState
import com.yijie.xiangqi.ui.components.AdaptiveBoardScaffold
import com.yijie.xiangqi.ui.components.BoardWithSidebar
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.components.ToolBar
import com.yijie.xiangqi.ui.components.ToolButton
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 星图中一个子节点（谱内着法）。 */
internal data class TreeChild(
    val move: Move,
    val chinese: String,
    val name: String?,
    val eco: String?,
    val games: Int,
    val pct: Double,
    val red: Int,
    val draw: Int,
    val black: Int,
    val evalRed: Int?,
    val cpLoss: Int?,
    val heat: MasteryHeat,
    val weapon: Boolean,
    val courseTag: String? = null,
    val isCourseOnly: Boolean = false,
)

/** 星图当前节点。 */
internal data class TreeNode(
    val fen: String,
    val inBook: Boolean,
    val evalRed: Int?,
    val wdl: IntArray?,
    val games: Int,
    val children: List<TreeChild>,
    val systemName: String?,
    val lastName: String?,
    val heat: MasteryHeat,
    val courseHits: List<CoursePositionHit> = emptyList(),
)

internal fun buildTreeNode(
    kb: KnowledgeBase,
    record: GameRecord,
    cursor: Int,
    preferMirror: Boolean,
    cards: CardIndex,
    weapons: List<WeaponEntity>,
): TreeNode {
    val pos = record.positionAt(cursor)
    val look = kb.graph.lookup(pos)
    val courseHits = kb.courseMatchesAt(pos.canonicalKey)
    val hitsByCanonMove = courseHits.filter { it.nextMoveUci != null }.groupBy { it.nextMoveUci!! }
    val weaponSet = weapons.filter { it.positionKey == pos.canonicalKey }.mapNotNull { w ->
        val wp = runCatching { Fen.parse(w.fen, strict = false) }.getOrNull() ?: return@mapNotNull null
        val wm = Move.parseOrNull(w.move) ?: return@mapNotNull null
        OpeningLogic.canonicalMove(wp, wm).uci
    }.toSet()
    val children = if (look == null) emptyList() else kb.edgesDetailed(look.key).mapNotNull { e ->
        val m = OpeningLogic.displayMove(pos, e.move, preferMirror) ?: return@mapNotNull null
        val canonUci = OpeningLogic.canonicalMove(pos, m).uci
        val moveHits = hitsByCanonMove[canonUci].orEmpty()
        val distinctLessons = moveHits.map { it.lessonNumber }.distinct()
        val tag = when {
            distinctLessons.isEmpty() -> if ("course" in e.source) "课程" else null
            distinctLessons.size == 1 -> "第${distinctLessons.first()}讲"
            else -> "第${distinctLessons.first()}讲+${distinctLessons.size - 1}"
        }
        TreeChild(
            move = m,
            chinese = Notation.toChinese(pos, m),
            name = e.name,
            eco = e.eco,
            games = e.games,
            pct = e.pct,
            red = e.redWins,
            draw = e.draws,
            black = e.blackWins,
            evalRed = kb.position(e.toKey)?.evalCp,
            cpLoss = e.cpLoss,
            heat = cards.heatOfMove(pos, m),
            weapon = canonUci in weaponSet,
            courseTag = tag,
            isCourseOnly = e.games == 0 && "course" in e.source,
        )
    }.distinctBy { it.move }.sortedWith(compareByDescending<TreeChild> { it.games }.thenByDescending { it.courseTag != null })
    // 沿路径寻找最近的体系与定式名
    var systemId: String? = null
    var lastName: String? = null
    for (i in 0 until cursor) {
        val p = record.positionAt(i)
        val m = record.moves[i]
        val bm = kb.graph.lookup(p)?.moves?.firstOrNull { OpeningLogic.canonicalMove(p, it.move) == OpeningLogic.canonicalMove(p, m) }
        if (bm?.systemId != null) systemId = bm.systemId
        lastName = bm?.name
    }
    return TreeNode(
        fen = Fen.format(pos),
        inBook = children.isNotEmpty(),
        evalRed = look?.evalCpRed,
        wdl = look?.wdlRed,
        games = look?.games ?: 0,
        children = children,
        systemName = systemId?.let { kb.system(it)?.name },
        lastName = lastName,
        heat = cards.heatAt(pos.canonicalKey),
        courseHits = courseHits,
    )
}

/** 引擎/云库候选一行。 */
internal data class CandidateRow(
    val move: Move,
    val chinese: String,
    val evalRed: Int?,
    val detail: String,
    val inBook: Boolean,
    val cloudScore: Int? = null,
    val cloudRank: Int? = null,
    val winrate: Double? = null,
)

internal sealed interface Remote {
    data object Idle : Remote
    data object Loading : Remote
    data class Failed(val reason: String) : Remote
    data class Ok(val rows: List<CandidateRow>) : Remote
}

/**
 * 交互式变例星图：任一局面列出谱内着法（定式名、实战占比、引擎评估、个人掌握热力），可上下钻取；
 * 支持云库延伸、引擎补充（出谱局面）、收录到武器库、从此局面开打陪练。
 */
@Composable
internal fun OpeningTreePane(model: OpeningsModel, page: OpeningsPage.Tree, onBack: () -> Unit) {
    val kb = model.kb
    if (kb == null) {
        Column(Modifier.fillMaxSize()) {
            PaneHeader("变例星图", null, onBack)
            LoadingBox(model.loadError?.let { "谱库载入失败：$it" } ?: "正在载入开局谱库…")
        }
        return
    }
    val feedback = LocalGameFeedback.current
    val navigator = LocalAppNavigator.current
    val start0 = remember(page) { runCatching { Fen.parse(page.startFen, strict = false) }.getOrElse { Position.startpos() } }
    var start by remember(page) { mutableStateOf(start0) }
    var path by remember(page) { mutableStateOf(OpeningLogic.legalPrefix(Fen.format(start0), page.moves)) }
    var cursor by remember(page) { mutableIntStateOf(page.cursor.coerceIn(0, path.size)) }
    var preferMirror by remember(page) { mutableStateOf(page.preferMirror) }
    var orientation by remember(page) { mutableStateOf(page.orientation) }
    var cloudOpen by remember(page) { mutableStateOf(false) }
    var showCollect by remember { mutableStateOf(false) }
    val record = remember(start, path) { GameRecord.of(start, path) }
    val pos = record.positionAt(cursor)
    val fen = Fen.format(pos)
    var showAllCourseHits by remember(fen) { mutableStateOf(false) }
    val node by produceState<TreeNode?>(null, record, cursor, preferMirror, model.cards, model.weapons) {
        value = withContext(Dispatchers.IO) { buildTreeNode(kb, record, cursor, preferMirror, model.cards, model.weapons) }
    }
    val current = node?.takeIf { it.fen == fen }
    val bookMoves = current?.children.orEmpty()

    // 出谱局面：自动请 Pikafish 给出候选（离开页面 / 换局面即取消）
    val engine by produceState<Remote>(Remote.Idle, fen, current?.inBook) {
        if (current == null || current.inBook || pos.terminalStatus() != null) {
            value = Remote.Idle
            return@produceState
        }
        value = Remote.Loading
        value = try {
            val r = model.graph.engine.search(fen, emptyList(), SearchLimit(movetimeMs = 1500), 3)
            val rows = r.lines.mapNotNull { pv ->
                val m = pv.move?.let(Move::parseOrNull)?.takeIf { pos.isLegal(it) } ?: return@mapNotNull null
                val pvMoves = OpeningLogic.legalPrefix(fen, pv.pv.mapNotNull(Move::parseOrNull)).take(6)
                CandidateRow(m, Notation.toChinese(pos, m), r.redCp(pv), Notation.lineToChinese(pos, pvMoves).joinToString(" "), false)
            }
            if (rows.isEmpty()) Remote.Failed("引擎未给出着法") else Remote.Ok(rows)
        } catch (e: CancellationException) {
            model.graph.engine.stop()
            throw e
        } catch (e: Exception) {
            Remote.Failed("引擎不可用：${e.message ?: "未知错误"}")
        }
    }

    // 云库延伸（按需）
    val cloud by produceState<Remote>(Remote.Idle, fen, cloudOpen, model.settings.cloudEnabled, current != null) {
        if (!cloudOpen) {
            value = Remote.Idle
            return@produceState
        }
        if (!model.settings.cloudEnabled) {
            value = Remote.Failed("云库已在设置中关闭（我的 → 设置 → 云库）")
            return@produceState
        }
        value = Remote.Loading
        value = when (val r = model.graph.cloud.queryAll(fen)) {
            is CloudResult.Unavailable -> Remote.Failed("云库暂不可用：${r.reason}。谱内数据仍可离线使用。")
            is CloudResult.Ok -> {
                val bookCanon = bookMoves.map { OpeningLogic.canonicalMove(pos, it.move).uci }.toSet()
                val rows = r.value.moves.filter { pos.isLegal(it.move) }.map { cm ->
                    val red = cm.score?.let { if (pos.sideToMove == Side.RED) it else -it }
                    val rankText = when (cm.rank) { 2 -> "上佳"; 1 -> "可行"; else -> "欠佳" }
                    val wr = cm.winrate?.let { String.format(" · 胜率 %.1f%%", it) }.orEmpty()
                    CandidateRow(
                        move = cm.move, chinese = cm.chinese.ifBlank { Notation.toChinese(pos, cm.move) }, evalRed = red,
                        detail = rankText + wr + if (cm.note.isNotBlank()) " · ${cm.note}" else "",
                        inBook = OpeningLogic.canonicalMove(pos, cm.move).uci in bookCanon,
                        cloudScore = cm.score, cloudRank = cm.rank, winrate = cm.winrate,
                    )
                }
                if (rows.isEmpty()) Remote.Failed("云库暂无此局面的着法") else Remote.Ok(rows)
            }
        }
    }

    fun play(m: Move) {
        if (!pos.isLegal(m)) return
        feedback.move(pos, m)
        if (cursor < path.size && path[cursor] == m) {
            cursor++
        } else {
            path = path.take(cursor) + m
            cursor = path.size
        }
    }

    val title = current?.systemName ?: if (cursor == 0) "变例星图" else "自由变例"
    val subtitle = buildString {
        append(if (cursor == 0) "起始局面" else "第 ${(cursor + 1) / 2} 回合 · ${record.label(cursor)}")
        current?.lastName?.let { append(" · ").append(it) }
    }
    val usedPath = path.take(cursor)

    val adaptive = LocalAdaptiveLayout.current
    AdaptiveBoardScaffold(
        hasSidebar = true,
        header = {
            PaneHeader(title, subtitle, onBack) {
                HeatDot(current?.heat ?: MasteryHeat.UNSEEN, size = 12.dp)
            }
        },
        board = { maxBoard ->
            BoardWithSidebar(
                maxBoardHeight = maxBoard,
                sidebar = { m ->
                    val w = current?.wdl
                    val sums = bookMoves.fold(IntArray(3)) { acc, c -> acc[0] += c.red; acc[1] += c.draw; acc[2] += c.black; acc }
                    when {
                        w != null && w.size == 3 && w.sum() > 0 -> WdlBar(w[0].toFloat(), w[1].toFloat(), w[2].toFloat(), m, orientation)
                        sums.sum() > 0 -> WdlBar(sums[0].toFloat(), sums[1].toFloat(), sums[2].toFloat(), m, orientation)
                        else -> WdlBar(null, m, orientation)
                    }
                },
            ) { m ->
                val arrows = bookMoves.take(3).mapIndexed { i, c -> BoardArrow(c.move, if (i == 0) ArrowKind.PRIMARY else ArrowKind.SECONDARY) }
                XiangqiBoard(
                    position = pos,
                    modifier = m,
                    orientation = orientation,
                    lastMove = record.lastMoveAt(cursor),
                    arrows = arrows,
                    state = rememberBoardState(),
                    onSwipe = { d -> cursor = (cursor + d).coerceIn(0, path.size) },
                    onIllegalMove = { feedback.error() },
                    onMove = { play(it) },
                )
            }
        },
        body = {
            MoveListStrip(labels = record.notation, currentPly = cursor, onSelectPly = { cursor = it.coerceIn(0, path.size) })
            ChipRow(Modifier.padding(vertical = 2.dp)) {
                StatusPill("评估 ${OpeningLogic.evalText(current?.evalRed)}", color = OpeningColors.Indigo)
                if ((current?.games ?: 0) > 0) StatusPill("实战 ${OpeningLogic.gamesText(current!!.games)}", color = OpeningColors.Ochre)
                SmallAction("左右镜像", onClick = {
                    val (f, ms) = OpeningLogic.mirrorPath(Fen.format(start), path)
                    start = Fen.parse(f, strict = false)
                    path = ms
                    preferMirror = !preferMirror
                }, icon = YiJieIcons.Mirror, color = OpeningColors.Indigo)
                if (cursor > 0) SmallAction("回到开局", onClick = { cursor = 0 }, icon = YiJieIcons.First, color = OpeningColors.Indigo)
                SmallAction("打谱台", onClick = {
                    navigator.open(NavRequest.Study(startFen = Fen.format(start), moves = path.map { it.uci }, title = current?.lastName ?: "开局变例", startPly = cursor))
                }, icon = YiJieIcons.Study, color = OpeningColors.Indigo)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (current == null) {
                    item { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } }
                } else if (current.inBook) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("谱内着法 ${bookMoves.size}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            HeatLegend()
                        }
                    }
                    items(bookMoves, key = { "b" + it.move.uci }) { c -> TreeChildRow(c, pos.sideToMove) { play(c.move) } }
                } else {
                    item {
                        NoteBlock(
                            "已出谱",
                            if (pos.terminalStatus() != null) "对局已结束。" else "开局库在此局面没有记录。下方为 Pikafish 实时候选；也可点「云库」延伸探索。",
                            accent = OpeningColors.Ochre,
                        )
                    }
                    remoteSection("引擎候选", engine, pos, ::play, null)
                }
                if (current != null && current.courseHits.isNotEmpty()) {
                    val hits = if (showAllCourseHits) current.courseHits else current.courseHits.take(4)
                    item(key = "ch-header") {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "布局一点通 · 课程深化 (${current.courseHits.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = redSideAccent(),
                                modifier = Modifier.weight(1f),
                            )
                            if (current.courseHits.size > 4) {
                                TextButton(onClick = { showAllCourseHits = !showAllCourseHits }) {
                                    Text(if (showAllCourseHits) "收起" else "展开全部")
                                }
                            }
                        }
                    }
                    items(hits, key = { "ch-${it.varId}-${it.ply}" }) { h ->
                        CourseHitRow(
                            hit = h,
                            onExtend = {
                                model.launch {
                                    val line = withContext(Dispatchers.IO) { kb.line(h.lineId) }
                                    if (line != null && line.moves.isNotEmpty()) {
                                        val lineStart = Fen.parse(line.startFen, strict = false)
                                        val check = lineStart.copy()
                                        for (m in line.moves.take(h.ply)) { if (check.isLegal(m)) check.makeMove(m) }
                                        val needMirror = check.key != pos.key && check.mirrorKey == pos.key
                                        val (newFen, newMoves) = if (needMirror) OpeningLogic.mirrorPath(line.startFen, line.moves) else (line.startFen to line.moves)
                                        start = Fen.parse(newFen, strict = false)
                                        path = newMoves
                                        cursor = h.ply.coerceIn(0, newMoves.size)
                                        preferMirror = OpeningLogic.inferPreferMirror(newFen, newMoves)
                                        model.toast("已载入「第${h.lessonNumber}讲 · ${h.varTitle}」（延展至 ${newMoves.size} 步）")
                                    }
                                }
                            },
                            onVideo = {
                                navigator.open(NavRequest.Course(lessonId = h.lessonId, variationId = h.varId, autoSeek = true))
                            },
                        )
                    }
                }
                if (cloudOpen) {
                    remoteSection("云库延伸 · ChessDB", cloud, pos, ::play) { row ->
                        model.launch {
                            model.graph.library.saveWeapon(
                                fen, row.move, note = current?.lastName.orEmpty(), score = row.cloudScore,
                                cloudRank = row.cloudRank, winrate = row.winrate, source = "chessdb",
                            )
                            model.toast("已存入秘密武器：${row.chinese}")
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        },
        footer = {
            ToolBar(Modifier.padding(bottom = 6.dp)) {
                ToolButton(OpeningIcons.Up, "回退", onClick = { cursor = (cursor - 1).coerceAtLeast(0) }, enabled = cursor > 0)
                ToolButton(YiJieIcons.Next, "前进", onClick = { cursor = (cursor + 1).coerceAtMost(path.size) }, enabled = cursor < path.size)
                ToolButton(YiJieIcons.Flip, "翻转", onClick = { orientation = orientation.opponent })
                ToolButton(OpeningIcons.Cloud, "云库", onClick = { cloudOpen = !cloudOpen }, selected = cloudOpen)
                ToolButton(OpeningIcons.Collect, "收录", onClick = { showCollect = true }, enabled = cursor > 0)
                ToolButton(YiJieIcons.Spar, "开打", onClick = {
                    val cont = runCatching { OpeningLogic.bookContinuation(kb.graph, pos) }.getOrDefault(emptyList())
                    val label = listOfNotNull(current?.systemName, current?.lastName).joinToString(" · ").ifBlank { "自由局面" }
                    navigator.open(
                        NavRequest.Spar(
                            startFen = Fen.format(start),
                            moves = usedPath.map { it.uci },
                            title = "开局陪练 · $label",
                            source = "开局 · $label",
                            referenceLine = (usedPath + cont).map { it.uci },
                        ),
                    )
                })
            }
        },
        singlePaneBoardHeightProvider = { viewportH ->
            adaptive.singlePaneStudyBoardBudgetDp(viewportH.value, 0.50f, 220f, 380f).dp
        },
        scrollableSinglePane = false,
        scrollableTwoPaneBody = false,
    )

    if (showCollect && cursor > 0) {
        CollectDialog(
            defaultName = current?.lastName ?: Notation.lineToChinese(start, usedPath).takeLast(4).joinToString(" "),
            defaultSide = orientation,
            lastMoveText = record.label(cursor),
            onDismiss = { showCollect = false },
            onAddLine = { name, side, mirror ->
                showCollect = false
                model.launch {
                    val entity = OpeningLogic.userEntity(name, Fen.format(start), usedPath, side)
                    val (_, n) = model.graph.training.addRepertoireLine(entity, model.settings.trainingRank, mirror)
                    model.toast(if (n > 0) "已收录「$name」，新增 $n 张背诵卡" else "「$name」已在武器库中（或此方无需应着）")
                }
            },
            onSaveWeapon = { note ->
                showCollect = false
                model.launch {
                    val before = record.positionAt(cursor - 1)
                    val m = usedPath.last()
                    val beforeEval = withContext(Dispatchers.IO) { kb.graph.lookup(record.positionAt(cursor))?.evalCpRed }
                    val stmScore = beforeEval?.let { if (before.sideToMove == Side.RED) it else -it }
                    model.graph.library.saveWeapon(Fen.format(before), m, note = note, score = stmScore, source = "book")
                    model.toast("已存入秘密武器：${record.label(cursor)}")
                }
            },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.remoteSection(
    title: String,
    state: Remote,
    pos: Position,
    onPlay: (Move) -> Unit,
    onSave: ((CandidateRow) -> Unit)?,
) {
    item(key = "h$title") {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 2.dp))
    }
    when (state) {
        Remote.Idle -> Unit
        Remote.Loading -> item(key = "l$title") {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
        }
        is Remote.Failed -> item(key = "f$title") { NoteBlock(null, state.reason, accent = redSideAccent()) }
        is Remote.Ok -> items(state.rows, key = { title + it.move.uci }) { r -> CandidateRowView(r, pos.sideToMove, onPlay, onSave) }
    }
}

@Composable
private fun TreeChildRow(c: TreeChild, mover: Side, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalBoardPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainer.copy(alpha = 0.85f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeatDot(c.heat, size = 12.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.chinese,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (mover == Side.RED) palette.redInk else scheme.onSurface,
                )
                if (c.weapon) {
                    Spacer(Modifier.width(4.dp))
                    Icon(OpeningIcons.Star, contentDescription = "秘密武器", tint = OpeningColors.Ochre, modifier = Modifier.size(16.dp))
                }
                if (c.courseTag != null) {
                    Spacer(Modifier.width(6.dp))
                    StatusPill(c.courseTag, color = redSideAccent())
                }
                Spacer(Modifier.width(8.dp))
                if (c.isCourseOnly) {
                    Text("课程深谱", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = OpeningColors.Pine)
                } else {
                    Text(OpeningLogic.pctText(c.pct), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = OpeningColors.Ochre, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(6.dp))
                    Text(OpeningLogic.gamesText(c.games), fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
            }
            val name = listOfNotNull(c.eco?.takeIf { it.isNotBlank() }, c.name?.takeIf { it.isNotBlank() }).joinToString(" ")
            if (name.isNotEmpty()) {
                Text(name, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!c.isCourseOnly && (c.red + c.draw + c.black) > 0) {
                Spacer(Modifier.height(4.dp))
                WdlStrip(c.red, c.draw, c.black, Modifier.fillMaxWidth(0.9f))
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 56.dp)) {
            Text(OpeningLogic.evalText(c.evalRed), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = evalColor(c.evalRed))
            if (c.cpLoss != null && c.cpLoss > 0) Text("损 ${c.cpLoss}", fontSize = 11.sp, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CandidateRowView(r: CandidateRow, mover: Side, onPlay: (Move) -> Unit, onSave: ((CandidateRow) -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalBoardPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow.copy(alpha = 0.9f))
            .clickable(role = Role.Button) { onPlay(r.move) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.chinese, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (mover == Side.RED) palette.redInk else scheme.onSurface)
                if (r.inBook) {
                    Spacer(Modifier.width(6.dp))
                    Text("谱内", fontSize = 11.sp, color = OpeningColors.Pine)
                }
            }
            if (r.detail.isNotBlank()) Text(r.detail, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(OpeningLogic.evalText(r.evalRed), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = evalColor(r.evalRed))
        if (onSave != null) {
            Spacer(Modifier.width(6.dp))
            SmallAction("存", onClick = { onSave(r) }, icon = OpeningIcons.Star, color = OpeningColors.Ochre)
        }
    }
}

@Composable
private fun CourseHitRow(hit: CoursePositionHit, onExtend: () -> Unit, onVideo: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(redSideAccent().copy(alpha = 0.08f))
            .clickable(role = Role.Button, onClick = onExtend)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "第${hit.lessonNumber}讲 · ${hit.varTitle}",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(hit.lessonTitle)
                    append(" · 延展至 ${hit.totalPlies} 步")
                    hit.startSec?.let { append(" · ${formatVideoSec(it)}") }
                },
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        SmallAction("延伸", onClick = onExtend, color = OpeningColors.Pine)
        Spacer(Modifier.width(6.dp))
        SmallAction("视频", onClick = onVideo, icon = YiJieIcons.Play, color = OpeningColors.Indigo)
    }
}

@Composable
internal fun evalColor(redCp: Int?) = when {
    redCp == null -> MaterialTheme.colorScheme.onSurfaceVariant
    redCp > 30 -> LocalBoardPalette.current.redInk
    redCp < -30 -> MaterialTheme.colorScheme.onSurface
    else -> OpeningColors.Pine
}

@Composable
private fun CollectDialog(
    defaultName: String,
    defaultSide: Side,
    lastMoveText: String,
    onDismiss: () -> Unit,
    onAddLine: (String, Side, Boolean) -> Unit,
    onSaveWeapon: (String) -> Unit,
) {
    var name by remember { mutableStateOf(defaultName) }
    var side by remember { mutableStateOf(defaultSide) }
    var mirror by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("收录到武器库") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text("名称 / 批注") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("我执", modifier = Modifier.padding(end = 8.dp))
                    PillChoice(listOf("红方", "黑方"), if (side == Side.RED) 0 else 1, { side = if (it == 0) Side.RED else Side.BLACK })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { mirror = !mirror }) {
                    Checkbox(checked = mirror, onCheckedChange = { mirror = it })
                    Text("同时生成左右镜像卡")
                }
                Text("「背诵线」把从开局到当前的整条着法加入 FSRS 盲背；「单步武器」只收藏最后一着 $lastMoveText。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = { onAddLine(name.ifBlank { "自建变例" }, side, mirror) }) { Text("加入背诵线") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSaveWeapon(name) }) { Text("存单步武器") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}
