package com.yijie.xiangqi.ui.screens.mastery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.ConsumeNavRequests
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
 * 分区切换条放在底部，单手可达。接受 [NavRequest.Mastery] 跳转到指定分区。
 */
@Composable
fun MasteryScreen(modifier: Modifier = Modifier) {
    val graph = LocalDataGraph.current
    val snapshot by remember { graph.mastery.observe() }.collectAsState(null as MasterySnapshot?)
    val settings by remember { graph.settings.settings }.collectAsState(null as Settings?)
    var section by rememberSaveable { mutableStateOf(MasterySection.OVERVIEW) }
    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.ENGINE) }
    var drill by remember { mutableStateOf<DrillRequest?>(null) }

    ConsumeNavRequests(AppTab.MASTERY) { req ->
        if (req is NavRequest.Mastery) {
            drill = null
            section = req.section
        }
    }

    val active = drill
    if (active != null) {
        BackHandler { drill = null }
        Box(modifier.fillMaxSize()) { DrillSession(title = active.title, load = active.load, onExit = { drill = null }) }
        return
    }

    Column(modifier.fillMaxSize()) {
        val s = snapshot
        ScreenHeader("段位成长", subtitle(section, s, settings)) {
            if (s != null) RankSeal(MasteryLogic.sealLabel(s.currentRank), lit = true, size = 38.dp, fontSize = 13.sp)
        }
        Box(Modifier.weight(1f)) {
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
        SectionBar(section) { section = it }
    }
}

private fun subtitle(section: MasterySection, s: MasterySnapshot?, settings: Settings?): String = when (section) {
    MasterySection.OVERVIEW -> if (s == null) "业5 → 业9 · 五维能力晋级" else {
        val next = com.yijie.xiangqi.training.Rank.entries.getOrNull(s.currentRank.ordinal + 1)
        if (next == null) "已认证业9 · 保持状态" else "认证 ${s.currentRank.label} · 冲击 ${next.label}"
    }
    MasterySection.MISTAKES -> "实战漏招与练习错题 · FSRS 间隔复习"
    MasterySection.EXAMS -> "段位认证考核 · 对阵目标段位拟人陪练"
    MasterySection.SETTINGS -> "引擎 · 云库 · 教练 · 外观 · 训练 · 资产"
}

/** 底部分区切换条（单手可达）。 */
@Composable
private fun SectionBar(selected: MasterySection, onSelect: (MasterySection) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MasterySection.entries.forEach { sec ->
            val on = sec == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (on) scheme.primary else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(sec) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    sec.label(),
                    color = if (on) scheme.onPrimary else scheme.onSurface,
                    fontFamily = BrandKaiFamily,
                    fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}
