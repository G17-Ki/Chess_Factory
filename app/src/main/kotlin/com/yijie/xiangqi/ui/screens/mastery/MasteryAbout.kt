package com.yijie.xiangqi.ui.screens.mastery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.data.knowledge.KnowledgeMeta
import com.yijie.xiangqi.data.knowledge.KnowledgeStats
import com.yijie.xiangqi.data.settings.Settings
import com.yijie.xiangqi.engine.android.EngineState
import com.yijie.xiangqi.engine.android.PikafishManager
import com.yijie.xiangqi.ui.components.SectionCard
import com.yijie.xiangqi.ui.nav.LocalDataGraph
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class KbInfo(val meta: KnowledgeMeta, val stats: KnowledgeStats)

/** 关于：版本、引擎与网络指纹、知识库统计、开源许可。 */
@Composable
internal fun AboutPage(settings: Settings) {
    val graph = LocalDataGraph.current
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val engineState by graph.engine.state.collectAsState()
    val version = remember {
        runCatching {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            "${pi.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi)})"
        }.getOrDefault("—")
    }
    val kb by produceState<Result<KbInfo>?>(null) {
        value = runCatching { withContext(Dispatchers.IO) { val k = graph.knowledge(); KbInfo(k.meta, k.stats()) } }
    }
    var license by remember { mutableStateOf<Pair<String, String>?>(null) }

    SectionCard("弈阶 · Xiangqi Mastery") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RankSeal("弈阶", lit = true, size = 52.dp, fontSize = 16.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("版本 $version", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Caption("全离线象棋训练：开局谱系 · 飞刀陷阱 · 打谱复盘 · 拟人陪练 · 段位成长")
            }
        }
    }

    SectionCard("引擎") {
        KeyValue("引擎", PikafishManager.ENGINE_VERSION)
        KeyValue("运行状态", when (val s = engineState) {
            EngineState.Idle -> "待命（按需启动）"
            EngineState.Preparing -> "加载中"
            is EngineState.Ready -> "${s.id.name} · ${s.id.author}"
            is EngineState.Error -> "异常：${s.message}"
        })
        KeyValue("当前网络", settings.engine.nnuePath?.substringAfterLast('/') ?: "内置 pikafish.nnue")
        KeyValue("内置网络 SHA-256", PikafishManager.BUNDLED_NNUE_SHA256, mono = true)
        KeyValue("内置网络大小", MasteryLogic.formatBytes(PikafishManager.BUNDLED_NNUE_SIZE))
        KeyValue("参数", "${settings.engine.threads} 线程 · Hash ${settings.engine.hashMb} MB · MultiPV ${settings.engine.multiPv}")
    }

    SectionCard("知识库") {
        when (val r = kb) {
            null -> Caption("读取知识库…")
            else -> r.fold(
                { info ->
                    val st = info.stats
                    Row(Modifier.fillMaxWidth()) {
                        StatBlock("${st.positions}", "局面", Modifier.weight(1f))
                        StatBlock("${st.edges}", "着法边", Modifier.weight(1f))
                        StatBlock("${st.lines}", "定式", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth()) {
                        StatBlock("${st.traps}", "飞刀", Modifier.weight(1f))
                        StatBlock("${st.puzzles}", "习题", Modifier.weight(1f))
                        StatBlock("${st.endgames}", "残局", Modifier.weight(1f))
                        StatBlock("${st.games}", "名局", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    val m = info.meta
                    KeyValue("Schema", "v${m.schemaVersion}" + if (m.isQuickBuild) " · 快速构建" else "")
                    m.builtAt?.let { KeyValue("构建时间", it) }
                    m.engine?.let { KeyValue("校验引擎", it) }
                    m.nnueSha256?.let { KeyValue("校验网络 SHA-256", it, mono = true) }
                    Caption("知识库中每一步着法均经规则内核校验与 Pikafish 复核后才收录。")
                },
                { e -> Caption("知识库读取失败：${e.message}", color = MaterialTheme.colorScheme.error) },
            )
        }
    }

    SectionCard("开源许可与致谢") {
        LicenseRow("Pikafish", "GNU GPL v3 · 象棋引擎（UCI，NDK 编译内置）", "查看源码") { runCatching { uri.openUri("https://github.com/official-pikafish/Pikafish") } }
        LicenseRow("GPL v3 全文", "本应用随附的引擎按 GPL v3 分发，可获取对应源码", "打开") { runCatching { uri.openUri("https://www.gnu.org/licenses/gpl-3.0.html") } }
        LicenseRow("弈阶楷 YiJie Kai", "SIL Open Font License 1.1 · 基于霞鹜文楷子集重命名", "许可全文") {
            license = "SIL Open Font License 1.1" to runCatching {
                context.assets.open("licenses/OFL-YiJieKai.txt").bufferedReader().use { it.readText() }
            }.getOrElse { "无法读取许可文件：${it.message}" }
        }
        LicenseRow("象棋云库 chessdb.cn", "在线候选着查询（可在设置中关闭）", "访问") { runCatching { uri.openUri("https://www.chessdb.cn/") } }
        Caption("音效为程序化合成，不含第三方采样。", Modifier.padding(top = 6.dp))
    }

    license?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = { license = null },
            confirmButton = { TextButton({ license = null }) { Text("关闭") } },
            title = { Text(title, fontFamily = BrandKaiFamily) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            },
        )
    }
}

@Composable
private fun KeyValue(k: String, v: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(
            v, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f),
            fontFamily = if (mono) FontFamily.Monospace else null, fontSize = if (mono) 10.sp else MaterialTheme.typography.bodySmall.fontSize,
        )
    }
}

@Composable
private fun LicenseRow(name: String, desc: String, action: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Caption(desc)
        }
        Spacer(Modifier.width(8.dp))
        Pill(action, selected = false, onClick = onClick)
    }
}
