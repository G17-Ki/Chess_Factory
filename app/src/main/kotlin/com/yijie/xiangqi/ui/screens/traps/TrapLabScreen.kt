package com.yijie.xiangqi.ui.screens.traps

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yijie.xiangqi.ui.nav.AppTab
import com.yijie.xiangqi.ui.nav.ConsumeNavRequests
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.nav.NavRequest
import kotlinx.coroutines.delay

/**
 * 飞刀实验室（PROMPT 模块2）：
 * - 飞刀库：【主动飞刀（设伏）】/【排雷反飞刀（精准反杀）】双维度 × 开局体系 × 杀伤评级 × 段位遭遇率；名家经典 + 实战挖掘；
 * - 详情：主线（诱饵猩红 / 痛击翡翠金）与“不上当预案”逐步回放、讲解、加入复习、从此局开打、在打谱台打开；
 * - 高压实战诱导训练：业6~业8 模拟对手、限时看破、多步连贯验证（谱着或引擎认可），结果写入 FSRS。
 */
@Composable
fun TrapLabScreen(modifier: Modifier = Modifier) {
    val graph = LocalDataGraph.current
    // Activity 级 ViewModel：切换底部 Tab 后保留筛选、详情与训练进度
    val vm: TrapLabViewModel = viewModel(factory = viewModelFactory { initializer { TrapLabViewModel(graph) } })

    ConsumeNavRequests(AppTab.TRAPS) { req -> (req as? NavRequest.Trap)?.let { vm.openTrapById(it.trapId) } }
    BackHandler(enabled = vm.page != TrapPage.Library) { vm.back() }

    Box(modifier.fillMaxSize()) {
        when (val p = vm.page) {
            TrapPage.Library -> TrapLibrary(vm)
            is TrapPage.Detail -> TrapDetail(vm, p.trap)
            TrapPage.Drill -> TrapDrill(vm)
        }
        val msg = vm.message
        LaunchedEffect(msg) {
            if (msg != null) {
                delay(2600)
                vm.message = null
            }
        }
        AnimatedVisibility(
            visible = msg != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp, start = 24.dp, end = 24.dp),
        ) {
            Text(
                msg ?: "",
                color = MaterialTheme.colorScheme.inverseOnSurface,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}
