package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.user.ExamEntity
import com.yijie.xiangqi.data.user.MasterySnapshot
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.mastery.RankModel
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.LocalBoardPalette
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.floor
import kotlin.math.roundToInt

private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
internal fun formatTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DATE_FMT)

/** 段位认证考核挑战赛：报名、逐局对阵目标段位陪练、证书与历史。 */
@Composable
internal fun MasteryExams(snapshot: MasterySnapshot?) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val scope = rememberCoroutineScope()
    val exams by remember { graph.mastery.observeExams() }.collectAsState(emptyList())
    val active = exams.firstOrNull { it.finishedAt == null }
    var confirmForfeit by remember { mutableStateOf<ExamEntity?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun launchGame(e: ExamEntity) {
        val p = MasteryLogic.examProgress(e)
        if (p.finished || p.played >= p.need) return
        val side = MasteryLogic.examSide(p.played)
        nav.open(
            NavRequest.Spar(
                title = "晋${p.target.label}考核 · 第 ${p.played + 1}/${p.need} 局",
                rank = p.target,
                source = "段位考核",
                examId = e.id,
                userSide = side,
            ),
        )
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        CertificateCard(exams)

        if (active != null) {
            ActiveExamCard(active, onPlay = { launchGame(active) }, onForfeit = { confirmForfeit = active })
        } else {
            EnrollCard(snapshot, busy, message) {
                busy = true
                scope.launch {
                    val id = runCatching { graph.mastery.startExam() }.getOrNull()
                    busy = false
                    message = if (id == null) "暂不满足报名条件：五维能力需全部达到目标段位要求" else null
                }
            }
        }

        HistoryCard(exams)
        Spacer(Modifier.height(12.dp))
    }

    confirmForfeit?.let { e ->
        val p = MasteryLogic.examProgress(e)
        AlertDialog(
            onDismissRequest = { confirmForfeit = null },
            title = { Text("放弃本次考核？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("剩余 ${p.remaining} 局按负计分后结算；当前积分 ${MasteryLogic.formatPoints(p.points)}，需 ${MasteryLogic.formatPoints(p.pointsNeeded)}。")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmForfeit = null
                    scope.launch { graph.mastery.forfeitExam(e.id) }
                }) { Text("放弃并结算") }
            },
            dismissButton = { TextButton(onClick = { confirmForfeit = null }) { Text("继续考核") } },
        )
    }
}

@Composable
private fun CertificateCard(exams: List<ExamEntity>) {
    val passed = exams.filter { it.passed == true }
    SectionCard("段位证书") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Rank.entries.forEach { r ->
                val e = passed.filter { it.targetRank == r.name }.minByOrNull { it.finishedAt ?: it.startedAt }
                val lit = r == Rank.L5 || e != null
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    RankSeal(MasteryLogic.sealLabel(r), lit = lit, size = 54.dp, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            r == Rank.L5 -> "起点"
                            e != null -> Instant.ofEpochMilli(e.finishedAt ?: e.startedAt).atZone(ZoneId.systemDefault()).toLocalDate().let { "${it.year % 100}.${it.monthValue}.${it.dayOfMonth}" }
                            else -> "未获"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EnrollCard(s: MasterySnapshot?, busy: Boolean, message: String?, onEnroll: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val target = s?.currentRank?.next
    SectionCard("报名晋级考核") {
        if (s == null) {
            Caption("正在计算资格…")
            return@SectionCard
        }
        if (target == null) {
            Text("已获得业9认证，已是最高段位。", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
            return@SectionCard
        }
        val req = RankModel.requirementFor(target)!!
        Row(verticalAlignment = Alignment.CenterVertically) {
            RankSeal(MasteryLogic.sealLabel(target), lit = s.eligibleForExam, size = 60.dp, fontSize = 18.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("晋${target.label}考核", fontFamily = BrandKaiFamily, fontSize = 22.sp, color = scheme.onSurface)
                Caption("对阵${target.label}拟人陪练 ${req.examGames} 局，红黑交替（首局执红），积分 ≥ ${MasteryLogic.formatPoints(req.examPoints)} 即通过（胜 1 · 和 0.5 · 负 0）")
            }
        }
        Spacer(Modifier.height(10.dp))
        SubTitle("报名门槛：五维能力全部达到${target.label}要求")
        MasteryLogic.dimStatus(s.radar, target).forEach { st ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Text(st.dim.label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurface, modifier = Modifier.width(72.dp))
                ThinProgress(st.ratio.toFloat(), Modifier.weight(1f), color = if (st.met) LocalBoardPalette.current.redInk else scheme.tertiary)
                Text(
                    "${floor(st.score).toInt()}/${st.need.roundToInt()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (st.met) scheme.onSurfaceVariant else scheme.tertiary,
                    modifier = Modifier.width(56.dp).padding(start = 8.dp),
                )
            }
        }
        message?.let { Spacer(Modifier.height(6.dp)); Caption(it, color = scheme.tertiary) }
        Spacer(Modifier.height(12.dp))
        InkButton(
            when {
                busy -> "报名中…"
                s.eligibleForExam -> "立即报名晋${target.label}考核"
                else -> "尚未达标（差 ${MasteryLogic.dimStatus(s.radar, target).count { !it.met }} 项）"
            },
            Modifier.fillMaxWidth(),
            enabled = s.eligibleForExam && !busy,
            onClick = onEnroll,
        )
    }
}

@Composable
private fun ActiveExamCard(e: ExamEntity, onPlay: () -> Unit, onForfeit: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val p = MasteryLogic.examProgress(e)
    SectionCard("进行中：晋${p.target.label}考核") {
        Caption("报名于 ${formatTime(e.startedAt)}")
        Spacer(Modifier.height(10.dp))
        ResultSlots(e, p.need)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("积分 ${MasteryLogic.formatPoints(p.points)} / ${MasteryLogic.formatPoints(p.pointsNeeded)}", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, modifier = Modifier.weight(1f))
            when {
                p.secured -> StatusPill("已锁定通过", color = LocalBoardPalette.current.redInk)
                p.hopeless -> StatusPill("已无法达标", color = scheme.tertiary)
                else -> StatusPill("还剩 ${p.remaining} 局", color = scheme.primary)
            }
        }
        ThinProgress((p.points / p.pointsNeeded).toFloat(), Modifier.fillMaxWidth().padding(top = 6.dp))
        Spacer(Modifier.height(12.dp))
        val side = MasteryLogic.examSide(p.played)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InkButton("放弃", primary = false, onClick = onForfeit)
            InkButton("开始第 ${p.played + 1} 局 · 执${if (side == Side.RED) "红" else "黑"}", Modifier.weight(1f), onClick = onPlay)
        }
        Caption("对局在「进阶实战」进行，终局后自动计入本次考核。", Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun ResultSlots(e: ExamEntity, need: Int) {
    val scheme = MaterialTheme.colorScheme
    val ink = LocalBoardPalette.current.redInk
    val nav = LocalAppNavigator.current
    val results = e.resultList
    val gameIds = e.gameIds.split(',').mapNotNull { it.trim().toLongOrNull() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        (0 until need).forEach { i ->
            val r = results.getOrNull(i)
            val gid = gameIds.getOrNull(i)
            val color = when {
                r == null -> scheme.outlineVariant
                r >= 1.0 -> ink
                r >= 0.5 -> scheme.primary
                else -> scheme.onSurfaceVariant
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (r == null) Color.Transparent else color.copy(alpha = 0.16f))
                        .border(1.5.dp, color, RoundedCornerShape(12.dp))
                        .clickable(enabled = gid != null && gid > 0) { nav.open(NavRequest.Study(userGameId = gid, title = "考核第 ${i + 1} 局")) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(r?.let(MasteryLogic::resultGlyph) ?: "${i + 1}", fontFamily = BrandKaiFamily, fontSize = 18.sp, color = if (r == null) scheme.onSurfaceVariant else color, fontWeight = FontWeight.Bold)
                }
                Text(if (MasteryLogic.examSide(i) == Side.RED) "执红" else "执黑", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun HistoryCard(exams: List<ExamEntity>) {
    val scheme = MaterialTheme.colorScheme
    val done = exams.filter { it.finishedAt != null }
    SectionCard("考核记录") {
        if (done.isEmpty()) {
            Caption("还没有完成的考核。五维达标后即可报名，通过即获得段位证书。")
            return@SectionCard
        }
        done.forEach { e ->
            val p = MasteryLogic.examProgress(e)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RankSeal(MasteryLogic.sealLabel(p.target), lit = e.passed == true, size = 38.dp, fontSize = 12.sp, tilt = 0f)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("晋${p.target.label} · ${e.resultList.joinToString(" ") { MasteryLogic.resultGlyph(it) }}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                    Caption("${formatTime(e.finishedAt ?: e.startedAt)} · 积分 ${MasteryLogic.formatPoints(p.points)}/${MasteryLogic.formatPoints(p.pointsNeeded)}")
                }
                StatusPill(if (e.passed == true) "通过" else "未通过", color = if (e.passed == true) LocalBoardPalette.current.redInk else scheme.onSurfaceVariant)
            }
        }
    }
}
