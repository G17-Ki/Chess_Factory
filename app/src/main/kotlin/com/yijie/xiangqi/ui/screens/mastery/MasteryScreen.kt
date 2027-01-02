package com.yijie.xiangqi.ui.screens.mastery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.data.user.MasterySnapshot
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.nav.LocalAppNavigator
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.MasterySection
import com.yijie.xiangqi.ui.nav.NavRequest
import com.yijie.xiangqi.ui.theme.BrandKaiFamily

private fun MasterySection.label() = when (this) {
    MasterySection.OVERVIEW -> "总览"
    MasterySection.MISTAKES -> "错题本"
    MasterySection.EXAMS -> "考核"
    MasterySection.SETTINGS -> "设置"
}

/**
 * 段位成长：业5→业9 认证段位、五维雷达、进阶路线、热力日历（总览）；实战漏招错题本；段位认证考核；全部设置。
 * 顶部分段条置于抬头正下方，与「进阶实战」风格统一，消灭底部双栏叠放。接受 [NavRequest.Mastery] 跳转到指定分区。
 */
@Composable
fun MasteryScreen(
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val graph = LocalDataGraph.current
    val nav = LocalAppNavigator.current
    val snapshot by remember { graph.mastery.observe() }.collectAsState(null as MasterySnapshot?)
    val settings by remember { graph.settings.settings }.collectAsState(null as Settings?)
    var section by rememberSaveable { mutableStateOf(MasterySection.OVERVIEW) }
    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.LOOK) }
    var drill by remember { mutableStateOf<DrillRequest?>(null) }

    val pendingMastery = nav.pendingMastery
    LaunchedEffect(pendingMastery) {
        nav.consumeMastery()?.let { req ->
            drill = null
            section = req.section
            req.settingsTab?.let { name ->
                SettingsPage.entries.firstOrNull { it.name == name }?.let { settingsPage = it }
            }
        }
    }

    val active = drill
    if (active != null) {
        BackHandler { drill = null }
        Box(modifier.fillMaxSize()) { DrillSession(title = active.title, load = active.load, onExit = { drill = null }, loadBatch = active.loadBatch) }
        return
    }

    if (onBack != null) {
        BackHandler { onBack() }
    }

    val adaptive = LocalAdaptiveLayout.current
    Column(modifier.fillMaxSize()) {
        val s = snapshot
        ScreenHeader("段位成长", subtitle(section, s, settings), onBack = onBack) {
            if (s != null) RankSeal(MasteryLogic.sealLabel(s.currentRank), lit = true, size = if (adaptive.isShortHeight) 32.dp else 38.dp, fontSize = if (adaptive.isShortHeight) 12.sp else 13.sp)
        }
        AdaptiveCenteredBox(maxWidth = if (adaptive.windowWidthDp >= 600) 840.dp else null) {
            SectionBar(section, compact = adaptive.isShortHeight) { section = it }
        }
        AdaptiveCenteredBox(Modifier.weight(1f).padding(top = if (adaptive.isShortHeight) 2.dp else 4.dp), maxWidth = 840.dp) {
            AnimatedContent(section, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "mastery-section") { sec ->
                when (sec) {
                    MasterySection.OVERVIEW -> MasteryOverview(
                        snapshot = s,
                        settings = settings,
                        onOpenExams = { section = MasterySection.EXAMS },
                        onOpenMistakes = { section = MasterySection.MISTAKES },
                        onDrill = { drill = it },
                    )
                    MasterySection.MISTAKES -> MasteryMistakes(onDrill = { drill = it })
                    MasterySection.EXAMS -> MasteryExams(s)
                    MasterySection.SETTINGS -> MasterySettings(settings, settingsPage) { settingsPage = it }
                }
            }
        }
    }
}

private fun subtitle(section: MasterySection, s: MasterySnapshot?, settings: Settings?): String = when (section) {
    MasterySection.OVERVIEW -> if (s == null) "业5 → 业9 · 五维能力晋级" else {
        val next = com.yijie.xiangqi.training.Rank.entries.getOrNull(s.currentRank.ordinal + 1)
        if (next == null) "已认证业9 · 保持状态" else "认证 ${s.currentRank.label} · 冲击 ${next.label}"
    }
    MasterySection.MISTAKES -> if (settings?.proMode == true) "实战漏招与练习错题 · FSRS 间隔复习" else "实战漏招与练习错题 · 抗遗忘巩固"
    MasterySection.EXAMS -> "段位认证考核 · 对阵目标段位拟人陪练"
    MasterySection.SETTINGS -> if (settings?.proMode == true) "专业模式 · 引擎 · 云库 · 外观 · 训练 · 资产" else "界面模式 · 外观声效 · 私教训练 · 高级工具"
}

/** 顶部分区切换条（与 Tab 4「进阶实战」SegmentedTabs 风格统一）。 */
@Composable
private fun SectionBar(selected: MasterySection, compact: Boolean = false, onSelect: (MasterySection) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        MasterySection.entries.forEach { sec ->
            val on = sec == selected
            val bg by animateColorAsState(if (on) scheme.primaryContainer else Color.Transparent, label = "mastery-seg-bg")
            Box(
                Modifier
                    .weight(1f)
                    .height(if (compact) 32.dp else 38.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(bg)
                    .clickable(role = Role.Tab) { onSelect(sec) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    sec.label(),
                    color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    fontFamily = BrandKaiFamily,
                    fontSize = if (compact) 14.sp else 15.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}
