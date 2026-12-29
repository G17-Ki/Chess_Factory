package com.yijie.xiangqi.ui.screens.openings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.data.knowledge.CourseLesson
import com.yijie.xiangqi.data.settings.DailyTrapTier
import com.yijie.xiangqi.data.user.MistakeEntity
import com.yijie.xiangqi.data.user.MistakeOrigins
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.ui.board.ArrowKind
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.FocusedMiniBoard
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.screens.traps.TrapRole
import com.yijie.xiangqi.ui.screens.traps.cleanTrapTitle
import com.yijie.xiangqi.ui.screens.traps.starsText
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent

private enum class DailyDuelTab { REVENGE, DAILY_TRAP }

private data class MiniCheckItem(
    val title: String,
    val badge: String,
    val done: Boolean,
    val onClick: () -> Unit,
)

/**
 * 首页「今日开战台」（原地替换静态 TodayPlanCard，高度更紧凑）：
 * - 顶部双钩子切换：优先「昨日大漏复仇战 · 10 秒报仇」，无未解大漏或主动切换时展示「今日一刀 · 30 秒接招」（3 段位档可秒切）；
 * - 左侧局部放大 5×5 战术棋盘，一眼看清吃子/反杀焦点；
 * - 底部将旧 2×2 宫格折叠为 1 条紧凑 4 项打卡进度条（盲背 · 课程 · 算力 · 实战），绝不膨胀首页高度。
 */
@Composable
internal fun DailyDuelCard(
    revengeMistake: MistakeEntity?,
    revengeCount: Int,
    dailyTrap: DailyTrapPick?,
    dailyTrapSolvedToday: Boolean,
    selectedTier: DailyTrapTier,
    onSelectTier: (DailyTrapTier) -> Unit,
    streak: Int,
    streakAtRisk: Boolean,
    tone: CoachTone,
    proMode: Boolean,
    due: Int,
    todayNewAvail: Int,
    reviewsDone: Int,
    reviewGoal: Int,
    hasAnyCards: Boolean,
    nextLesson: CourseLesson?,
    watchedCount: Int,
    totalLessons: Int,
    learnedLessonToday: Boolean,
    puzzlesToday: Int,
    gamesToday: Int,
    onStartRevenge: (MistakeEntity) -> Unit,
    onStartDailyTrap: (DailyTrapPick) -> Unit,
    onShareDailyTrap: (DailyTrapPick) -> Unit,
    onReview: () -> Unit,
    onLesson: () -> Unit,
    onPuzzles: () -> Unit,
    onSpar: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val amber = Color(0xFFD97706)
    val shape = RoundedCornerShape(22.dp)

    var userPickedTab by rememberSaveable { mutableStateOf<DailyDuelTab?>(null) }
    val activeTab = when {
        revengeMistake == null -> DailyDuelTab.DAILY_TRAP
        userPickedTab != null -> userPickedTab!!
        else -> DailyDuelTab.REVENGE
    }

    val pendingReview = due + todayNewAvail
    val reviewDone = (hasAnyCards && pendingReview == 0) || reviewsDone >= reviewGoal
    val lessonDone = totalLessons > 0 && (watchedCount >= totalLessons || learnedLessonToday)
    val puzzlesDone = puzzlesToday >= 3
    val gameDone = gamesToday >= 1

    val checkItems = listOf(
        MiniCheckItem(
            title = "盲背",
            badge = when {
                !hasAnyCards -> "收谱"
                reviewDone -> "已清"
                due > 0 -> "到期$due"
                else -> "新$todayNewAvail"
            },
            done = reviewDone,
            onClick = onReview,
        ),
        MiniCheckItem(
            title = "课程",
            badge = when {
                nextLesson == null -> "48讲"
                lessonDone -> "已学"
                else -> "第${nextLesson.number}讲"
            },
            done = lessonDone,
            onClick = onLesson,
        ),
        MiniCheckItem(
            title = "算力",
            badge = "$puzzlesToday/3",
            done = puzzlesDone,
            onClick = onPuzzles,
        ),
        MiniCheckItem(
            title = "实战",
            badge = if (gameDone) "${gamesToday}局" else "0/1",
            done = gameDone,
            onClick = onSpar,
        ),
    )

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.95f))
            .border(
                1.dp,
                if (streakAtRisk) amber.copy(alpha = 0.55f) else scheme.outlineVariant.copy(alpha = 0.6f),
                shape,
            )
            .padding(12.dp),
    ) {
        // 顶排：双钩子轻切换 + 连胜保火提示
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (revengeMistake != null) {
                DuelTabPill(
                    label = if (revengeCount > 1) "昨日大漏复仇($revengeCount)" else "昨日大漏复仇",
                    selected = activeTab == DailyDuelTab.REVENGE,
                    accent = crimson,
                    onClick = { userPickedTab = DailyDuelTab.REVENGE },
                )
            }
            DuelTabPill(
                label = if (dailyTrapSolvedToday) "今日一刀 ✓" else "今日一刀",
                selected = activeTab == DailyDuelTab.DAILY_TRAP,
                accent = if (dailyTrapSolvedToday) OpeningColors.Pine else OpeningColors.Ochre,
                onClick = { userPickedTab = DailyDuelTab.DAILY_TRAP },
            )
            Spacer(Modifier.weight(1f))
            if (streakAtRisk) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(amber.copy(alpha = 0.16f))
                        .border(1.dp, amber.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(
                        "10秒保火种",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = amber,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else if (dailyTrapSolvedToday && activeTab == DailyDuelTab.DAILY_TRAP) {
                Text(
                    "已点亮今日",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpeningColors.Pine,
                    maxLines = 1,
                )
            }
        }

        // 「今日一刀」态：3 段位档轻切换条（业3~4 / 业5~6 / 业7+）
        if (activeTab == DailyDuelTab.DAILY_TRAP) {
            Spacer(Modifier.height(7.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("档位", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                DailyTrapTier.entries.forEach { tier ->
                    val on = tier == selectedTier
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (on) crimson.copy(alpha = 0.14f) else scheme.surface.copy(alpha = 0.7f))
                            .border(
                                1.dp,
                                if (on) crimson.copy(alpha = 0.75f) else scheme.outlineVariant.copy(alpha = 0.45f),
                                RoundedCornerShape(8.dp),
                            )
                            .clickable(role = Role.Tab) { onSelectTier(tier) }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            tier.label,
                            fontSize = 11.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            color = if (on) crimson else scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (dailyTrap != null) {
                    Text(
                        if (dailyTrap.role == TrapRole.ACTIVE) "设伏痛击" else "排雷反杀",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OpeningColors.Ochre,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // 核心区：左侧局部放大 5×5 棋盘 + 右侧私教痛点文案与一击开战按钮
        when {
            activeTab == DailyDuelTab.REVENGE && revengeMistake != null -> {
                RevengeHeroBody(
                    mistake = revengeMistake,
                    tone = tone,
                    proMode = proMode,
                    crimson = crimson,
                    onStart = { onStartRevenge(revengeMistake) },
                )
            }
            dailyTrap != null -> {
                DailyTrapHeroBody(
                    pick = dailyTrap,
                    solvedToday = dailyTrapSolvedToday,
                    tone = tone,
                    proMode = proMode,
                    crimson = crimson,
                    onStart = { onStartDailyTrap(dailyTrap) },
                    onShare = { onShareDailyTrap(dailyTrap) },
                )
            }
            else -> {
                Text(
                    "正在加载今日开战局面…",
                    fontSize = 13.sp,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            }
        }

        Spacer(Modifier.height(9.dp))

        // 底部紧凑 1 行 4 项打卡条（原地替换旧 2×2 宫格，释放垂直空间）
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            checkItems.forEach { item ->
                MiniCheckPill(item, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RevengeHeroBody(
    mistake: MistakeEntity,
    tone: CoachTone,
    proMode: Boolean,
    crimson: Color,
    onStart: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val pos = remember(mistake.id, mistake.fen) { runCatching { Fen.parse(mistake.fen, strict = false) }.getOrNull() }
    val played = remember(mistake.id, mistake.played, pos) {
        Move.parseOrNull(mistake.played)?.takeIf { pos != null && pos.isLegal(it) }
    }
    val playedCn = remember(pos, played) {
        if (pos != null && played != null) Notation.toChinese(pos, played) else null
    }
    val focusSquares = remember(mistake.id) { DailyDuelLogic.focusSquaresForMistake(mistake) }
    val lossLabel = if (proMode) "亏 ${mistake.cpLoss} cp" else CoachNarrator.cpToShortLoss(mistake.cpLoss, mistake.cpLoss >= 1200)
    val originTag = when (mistake.origin) {
        MistakeOrigins.OCR -> "识盘复仇"
        MistakeOrigins.EDITOR -> "摆盘复仇"
        MistakeOrigins.SURVIVAL -> "连杀复仇"
        MistakeOrigins.GAME -> if (mistake.ply > 0) "实战第${mistake.ply}手" else "实战大漏"
        else -> "错题复仇"
    }
    val title = when {
        playedCn != null -> "「$playedCn」$lossLabel"
        mistake.origin == MistakeOrigins.OCR -> "截屏识盘复仇战"
        mistake.origin == MistakeOrigins.EDITOR -> "摆盘破招复仇战"
        mistake.origin == MistakeOrigins.SURVIVAL -> "连杀绊脚石复仇战"
        else -> "关键失误复仇战"
    }
    val hookCopy = when (tone) {
        CoachTone.DIRECT -> when {
            playedCn != null && mistake.count > 1 -> "这个坑已经栽了 ${mistake.count} 回！直接走正解把场子找回来。"
            playedCn != null -> "上次随手走「$playedCn」直接$lossLabel，10 秒走对一雪前耻！"
            else -> "刚收进来的实战难局，10 秒亲手走出破招刻进肌肉记忆！"
        }
        CoachTone.CALM -> when {
            playedCn != null -> "此前在此局面行「$playedCn」导致$lossLabel，不妨趁热复盘走对正招。"
            else -> "此局面已收录至复仇队列，静心找准第一反击着即可过关。"
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pos != null) {
            FocusedMiniBoard(
                position = pos,
                focusSquares = focusSquares,
                orientation = pos.sideToMove,
                arrows = listOfNotNull(played?.let { BoardArrow(it, ArrowKind.THREAT) }),
                highlightSquare = played?.to ?: focusSquares.firstOrNull(),
                modifier = Modifier
                    .size(106.dp)
                    .clickable(role = Role.Button, onClick = onStart),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                TagBadge(originTag, crimson)
                if (mistake.count > 1) TagBadge("重犯×${mistake.count}", Color(0xFFD97706))
            }
            Text(
                title,
                fontFamily = BrandKaiFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                hookCopy,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            DuelPrimaryButton(
                label = "10 秒报仇",
                color = crimson,
                onClick = onStart,
            )
        }
    }
}

@Composable
private fun DailyTrapHeroBody(
    pick: DailyTrapPick,
    solvedToday: Boolean,
    tone: CoachTone,
    proMode: Boolean,
    crimson: Color,
    onStart: () -> Unit,
    onShare: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val trap = pick.trap
    val cleanTitle = remember(trap.id) { cleanTrapTitle(trap.name) }
    val pos = remember(pick.trap.id, pick.role) {
        runCatching { Fen.parse(pick.challengeFen, strict = false) }.getOrNull()
    }
    val baitCn = remember(trap.id) {
        runCatching {
            val setupPos = Fen.parse(trap.setupFen, strict = false)
            if (setupPos.isLegal(trap.bait)) Notation.toChinese(setupPos, trap.bait) else ""
        }.getOrDefault("")
    }
    val focusSquares = remember(pick.trap.id, pick.role, solvedToday) {
        if (solvedToday) listOf(pick.expectedMove.to, pick.expectedMove.from)
        else DailyDuelLogic.focusSquaresForTrap(pick)
    }
    val arrows = remember(pick.trap.id, pick.role, solvedToday) {
        when {
            solvedToday -> listOf(BoardArrow(pick.expectedMove, ArrowKind.PRIMARY))
            pick.role == TrapRole.ACTIVE -> listOf(BoardArrow(trap.bait, ArrowKind.THREAT))
            else -> emptyList()
        }
    }
    val lossText = if (proMode) "骤降 ${trap.cpDrop} cp" else CoachNarrator.cpToShortLoss(trap.cpDrop, trap.cpDrop >= 1200)
    val hookCopy = if (solvedToday) {
        if (tone == CoachTone.DIRECT) "今日飞刀已亲手斩落！顺手晒张破刀战报给棋友瞧瞧。"
        else "已稳妥识破今日飞刀要点，可生成战报留念或再次温习。"
    } else if (pick.role == TrapRole.ACTIVE) {
        val verb = if (runCatching { trap.baitCaptures }.getOrDefault(false)) "贪吃" else "误走"
        val moveSpan = if (baitCn.isNotBlank()) "「$baitCn」" else ""
        if (tone == CoachTone.DIRECT) "对手刚$verb${moveSpan}落套！30 秒内打出反杀重锤（$lossText）。"
        else "对手已走出诱着${moveSpan}露出破绽，请于 30 秒内找出精准痛击招法。"
    } else {
        if (tone == CoachTone.DIRECT) "前方暗藏高杀伤飞刀（$lossText），千万别贪吃，找出化解正招！"
        else "此局面暗伏反击陷阱，请识破诱饵并走出稳健化解正着。"
    }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (pos != null) {
            FocusedMiniBoard(
                position = pos,
                focusSquares = focusSquares,
                orientation = pick.userSide,
                arrows = arrows,
                highlightSquare = when {
                    solvedToday -> pick.expectedMove.to
                    pick.role == TrapRole.ACTIVE -> trap.bait.to
                    else -> trap.bait.from
                },
                modifier = Modifier
                    .size(106.dp)
                    .clickable(role = Role.Button, onClick = onStart),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                TagBadge(starsText(trap.stars).take(trap.stars), OpeningColors.Ochre)
                TagBadge(lossText, if (solvedToday) OpeningColors.Pine else crimson)
            }
            Text(
                cleanTitle,
                fontFamily = BrandKaiFamily,
                fontSize = 17.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                hookCopy,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            if (solvedToday) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    DuelPrimaryButton(
                        label = "晒今日破刀图",
                        color = OpeningColors.Pine,
                        modifier = Modifier.weight(1f),
                        onClick = onShare,
                    )
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.surface.copy(alpha = 0.85f))
                            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClick = onStart)
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                    ) {
                        Text("重练", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                    }
                }
            } else {
                DuelPrimaryButton(
                    label = "30 秒接招",
                    color = crimson,
                    onClick = onStart,
                )
            }
        }
    }
}

@Composable
private fun DuelTabPill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, if (selected) accent.copy(alpha = 0.72f) else scheme.outlineVariant.copy(alpha = 0.45f), shape)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else scheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun TagBadge(text: String, color: Color) {
    Text(
        text,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.13f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun DuelPrimaryButton(
    label: String,
    color: Color,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onClick: () -> Unit,
) {
    val lum = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    val fg = if (lum > 0.55f) Color(0xFF1A1612) else Color.White
    Row(
        modifier
            .clip(RoundedCornerShape(11.dp))
            .background(color)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(YiJieIcons.Play, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun MiniCheckPill(item: MiniCheckItem, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val accent = if (item.done) OpeningColors.Pine else scheme.outlineVariant
    Row(
        modifier
            .clip(shape)
            .background(if (item.done) OpeningColors.Pine.copy(alpha = 0.10f) else scheme.surface.copy(alpha = 0.72f))
            .border(1.dp, accent.copy(alpha = if (item.done) 0.45f else 0.42f), shape)
            .clickable(role = Role.Button, onClick = item.onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (item.done) {
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(OpeningColors.Pine),
                contentAlignment = Alignment.Center,
            ) {
                Icon(YiJieIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp))
            }
            Spacer(Modifier.width(4.dp))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                item.title,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (item.done) OpeningColors.Pine else scheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                item.badge,
                fontSize = 9.sp,
                color = if (item.done) OpeningColors.Pine else scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
