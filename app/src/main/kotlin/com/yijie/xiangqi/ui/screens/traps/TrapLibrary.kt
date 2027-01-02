package com.yijie.xiangqi.ui.screens.traps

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.Trap
import com.yijie.xiangqi.data.knowledge.isClassic
import com.yijie.xiangqi.data.knowledge.minedGames
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.ui.LocalAppPreferences
import com.yijie.xiangqi.ui.LocalReplayOnboarding
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.MasteryProfileChip
import com.yijie.xiangqi.ui.components.ProModePill
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.components.StatusPill
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import kotlinx.coroutines.launch

/** 飞刀库：双维度（主动飞刀 / 排雷反飞刀）× 开局体系 × 杀伤评级 × 段位遭遇率。 */
@Composable
internal fun TrapLibrary(vm: TrapLabViewModel, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val adaptive = LocalAdaptiveLayout.current
    val graph = LocalDataGraph.current
    val scope = rememberCoroutineScope()
    val proMode = LocalAppPreferences.current.proMode
    val replayOnboarding = LocalReplayOnboarding.current
    val due = vm.dueCount()
    val crimson = cinnabar()
    var showFilters by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        ScreenHeader("飞刀实验室", "名家陷阱 · 实战挖掘 · 共 ${vm.total} 把") {
            ProModePill(
                proMode = proMode,
                onToggle = { scope.launch { graph.settings.update { it.copy(proMode = !it.proMode) } } },
            )
            Spacer(Modifier.width(5.dp))
            StatusPill(if (due > 0) "待复习 $due" else "已清", color = if (due > 0) crimson else scheme.tertiary)
            Spacer(Modifier.width(5.dp))
            MasteryProfileChip()
        }
        val cols = adaptive.catalogColumns.coerceIn(1, 3)
        AdaptiveCenteredBox(Modifier.weight(1f), maxWidth = 1040.dp) {
            LazyColumn(Modifier.fillMaxSize()) {
                item("role") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SegmentCard(
                            TrapRole.ACTIVE.title, TrapRole.ACTIVE.tag,
                            "你执设陷方：布下诱饵、贪吃即痛击；不上当则按预案衔接",
                            vm.role == TrapRole.ACTIVE, crimson,
                        ) { vm.updateRole(TrapRole.ACTIVE) }
                        SegmentCard(
                            TrapRole.COUNTER.title, TrapRole.COUNTER.tag,
                            "你执被设陷方：看破诱饵，不吃并走出正着与后续",
                            vm.role == TrapRole.COUNTER, scheme.tertiary,
                        ) { vm.updateRole(TrapRole.COUNTER) }
                    }
                }
                item("filters") {
                    if (proMode) {
                        Filters(vm)
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TrapChip("30 秒破冰体验 ›", false, onClick = replayOnboarding, accent = crimson)
                        }
                    } else {
                        val activeFilterCount = listOfNotNull(
                            vm.userSide,
                            vm.systemId,
                            vm.minStars.takeIf { it > 1 },
                        ).size
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TrapChip(
                                if (showFilters) "收起筛选" else if (activeFilterCount > 0) "筛选（$activeFilterCount）" else "筛选条件",
                                selected = showFilters || activeFilterCount > 0,
                                onClick = { showFilters = !showFilters },
                            )
                            TrapChip("30 秒破冰体验 ›", false, onClick = replayOnboarding, accent = crimson)
                        }
                        if (showFilters) Filters(vm)
                    }
                }
                when {
                    vm.error != null -> item("err") { EmptyNote(vm.error!!) }
                    vm.loading && vm.classic.isEmpty() && vm.mined.isEmpty() -> item("loading") {
                        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                    vm.classic.isEmpty() && vm.mined.isEmpty() -> item("empty") { EmptyNote("当前筛选下没有飞刀，放宽星级或开局体系试试") }
                    else -> {
                        if (vm.classic.isNotEmpty()) {
                            item("h-classic") { SectionTitle("名家经典陷阱", "${vm.classic.size} 把") }
                            if (cols <= 1) {
                                items(vm.classic, key = { "c${it.id}" }) { t -> TrapCard(vm, t) }
                            } else {
                                items(vm.classic.chunked(cols), key = { row -> "crow-${row.first().id}" }) { row ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        row.forEach { t -> TrapCard(vm, t, Modifier.weight(1f), outerPadding = false) }
                                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                        if (vm.mined.isNotEmpty()) {
                            item("h-mined") { SectionTitle("实战挖掘高杀伤", "${vm.mined.size} 把 · ${if (vm.sortByFrequency) "按${vm.rank.label}遭遇率" else "按杀伤"}") }
                            if (cols <= 1) {
                                items(vm.mined, key = { "m${it.id}" }) { t -> TrapCard(vm, t) }
                            } else {
                                items(vm.mined.chunked(cols), key = { row -> "mrow-${row.first().id}" }) { row ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        row.forEach { t -> TrapCard(vm, t, Modifier.weight(1f), outerPadding = false) }
                                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                        item("tail") { Spacer(Modifier.height(12.dp)) }
                    }
                }
            }
        }
        // 底部操作栏：单手可达，宽屏适度居中限宽
        AdaptiveCenteredBox(maxWidth = if (adaptive.windowWidthDp >= 600) 720.dp else null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (adaptive.isShortHeight) 4.dp else 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SecondaryAction(if (due > 0) "今日复习 $due" else "今日复习", YiJieIcons.Mastery, onClick = { vm.drillDue() }, modifier = Modifier.weight(1f))
                PrimaryAction(
                    "${if (vm.role == TrapRole.ACTIVE) "设伏" else "排雷"}实战",
                    YiJieIcons.Decisive,
                    onClick = { vm.drillFiltered() },
                    modifier = Modifier.weight(1f),
                    enabled = vm.classic.isNotEmpty() || vm.mined.isNotEmpty(),
                    color = if (vm.role == TrapRole.ACTIVE) crimson else scheme.tertiary,
                )
            }
        }
    }
}

@Composable
private fun Filters(vm: TrapLabViewModel) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { TrapChip("双方", vm.userSide == null, { vm.updateSide(null) }) }
            item { TrapChip("我执红", vm.userSide == Side.RED, { vm.updateSide(Side.RED) }) }
            item { TrapChip("我执黑", vm.userSide == Side.BLACK, { vm.updateSide(Side.BLACK) }) }
            item { Spacer(Modifier.width(6.dp)) }
            item { TrapChip("按遭遇率", vm.sortByFrequency, { vm.updateSort(true) }) }
            item { TrapChip("按杀伤", !vm.sortByFrequency, { vm.updateSort(false) }) }
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { TrapChip("全部开局", vm.systemId == null, { vm.updateSystem(null) }) }
            items(vm.systems, key = { it.id }) { s -> TrapChip(s.name, vm.systemId == s.id, { vm.updateSystem(s.id) }) }
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items((1..5).toList()) { n ->
                TrapChip(if (n == 1) "杀伤不限" else "≥" + "★".repeat(n), vm.minStars == n, { vm.updateStars(n) }, accent = cinnabar())
            }
            item { Spacer(Modifier.width(6.dp)) }
            items(Rank.entries.toList()) { r -> TrapChip(r.label, vm.rank == r, { vm.updateRank(r) }, accent = MaterialTheme.colorScheme.tertiary) }
        }
    }
}

@Composable
private fun TrapCard(
    vm: TrapLabViewModel,
    t: Trap,
    modifier: Modifier = Modifier,
    outerPadding: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val crimson = cinnabar()
    val proMode = LocalAppPreferences.current.proMode
    val info = vm.cardInfo[t.id]
    val now = System.currentTimeMillis()
    val shape = RoundedCornerShape(18.dp)
    val userSide = vm.role.userSide(t)
    Column(
        modifier
            .fillMaxWidth()
            .then(if (outerPadding) Modifier.padding(horizontal = 12.dp, vertical = 5.dp) else Modifier)
            .clip(shape)
            .background(scheme.surfaceContainer.copy(alpha = 0.88f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), shape)
            .clickable { vm.openTrap(t) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                cleanTrapTitle(t.name),
                fontFamily = BrandKaiFamily,
                fontSize = 17.sp,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(starsText(t.stars), color = crimson, fontSize = 13.sp, letterSpacing = 0.sp)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SideDot(userSide)
            Spacer(Modifier.width(5.dp))
            val games = t.minedGames
            val freqLabel = if (t.isClassic && t.frequency(vm.rank) <= 0.0) {
                "名家经典"
            } else {
                "${vm.rank.label}遭遇 ${freqText(t.frequency(vm.rank))}"
            }
            val damageLabel = if (proMode) "骤降 ${t.cpDrop}" else CoachNarrator.cpToShortLoss(t.cpDrop, t.cpDrop >= 1200)
            Text(
                listOfNotNull(
                    vm.systemName(t.systemId),
                    "你执${if (userSide == Side.RED) "红" else "黑"}",
                    damageLabel,
                    if (proMode || t.isClassic) freqLabel else null,
                    if (proMode) games?.let { "$it 局" } else null,
                ).joinToString(" · "),
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Top) {
            val prefs = LocalAppPreferences.current
            val previewText = remember(t.id, t.explanation, t.cpDrop, prefs.coachTone, proMode) {
                CoachNarrator.narrateTrapPreview(
                    t.explanation,
                    t.cpDrop,
                    prefs.coachTone,
                    proMode,
                    baitCaptures = t.baitCaptures,
                )
            }
            Text(
                previewText,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            val (label, color) = when {
                info == null || info.cards.isEmpty() -> "未入复习" to scheme.outline
                info.dueNow(now) -> "待复习" to crimson
                else -> "已练 ${info.reps} 次" to scheme.tertiary
            }
            Text(label, fontSize = 11.sp, color = color, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun SideDot(side: Side) {
    val color = if (side == Side.RED) cinnabar() else MaterialTheme.colorScheme.onSurface
    Box(Modifier.width(8.dp).height(8.dp).clip(RoundedCornerShape(50)).background(color))
}

@Composable
private fun EmptyNote(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().padding(28.dp),
    )
}
