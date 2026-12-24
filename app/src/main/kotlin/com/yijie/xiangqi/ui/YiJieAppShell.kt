package com.yijie.xiangqi.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.ui.icons.YiJieIcons
import com.yijie.xiangqi.ui.screens.mastery.MasteryScreen
import com.yijie.xiangqi.ui.screens.openings.OpeningsScreen
import com.yijie.xiangqi.ui.screens.spar.SparScreen
import com.yijie.xiangqi.ui.screens.study.StudyScreen
import com.yijie.xiangqi.ui.screens.traps.TrapLabScreen
import com.yijie.xiangqi.ui.theme.LocalAppTheme

/** 底部导航五个一级页面。 */
enum class AppTab(val label: String, val icon: () -> ImageVector) {
    OPENINGS("开局背谱", { YiJieIcons.Openings }),
    TRAPS("飞刀实验室", { YiJieIcons.Traps }),
    STUDY("高速打谱", { YiJieIcons.Study }),
    SPAR("进阶实战", { YiJieIcons.Spar }),
    MASTERY("段位成长", { YiJieIcons.Mastery }),
}

/** App 外壳：材质渐变背景 + 五页底部导航（页面间淡入淡出）。 */
@Composable
fun YiJieAppShell(initialTab: AppTab = AppTab.OPENINGS) {
    var tabIndex by rememberSaveable { mutableIntStateOf(initialTab.ordinal) }
    val theme = LocalAppTheme.current
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(theme.backdrop)),
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                NavigationBar(containerColor = scheme.surfaceContainer.copy(alpha = 0.96f), tonalElevation = 0.dp) {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = tab.ordinal == tabIndex,
                            onClick = { tabIndex = tab.ordinal },
                            icon = { Icon(tab.icon(), contentDescription = tab.label) },
                            label = {
                                Text(
                                    tab.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (tab.ordinal == tabIndex) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = scheme.onPrimaryContainer,
                                selectedTextColor = scheme.primary,
                                indicatorColor = scheme.primaryContainer,
                                unselectedIconColor = scheme.onSurfaceVariant,
                                unselectedTextColor = scheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            },
        ) { inner ->
            AnimatedContent(
                targetState = AppTab.entries[tabIndex],
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "tab",
                modifier = Modifier.padding(inner),
            ) { tab ->
                val m = Modifier.fillMaxSize()
                when (tab) {
                    AppTab.OPENINGS -> OpeningsScreen(m)
                    AppTab.TRAPS -> TrapLabScreen(m)
                    AppTab.STUDY -> StudyScreen(m)
                    AppTab.SPAR -> SparScreen(m)
                    AppTab.MASTERY -> MasteryScreen(m)
                }
            }
        }
    }
}
