package com.yijie.xiangqi.data.coach

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.settings.ByokConfig
import com.yijie.xiangqi.engine.PvInfo
import com.yijie.xiangqi.engine.SearchResult
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.Explanation
import com.yijie.xiangqi.training.explain.MotifExplainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** 讲解请求。move 为要讲解的着法（null 则讲解引擎最佳着）。 */
data class CoachRequest(
    val fen: String,
    val move: Move? = null,
    /** move 走之前局面的引擎多 PV 结果。 */
    val analysis: SearchResult? = null,
    /** 走后局面的红方评估（cp），用于判断得失。 */
    val evalAfterRed: Int? = null,
    /** 整盘复盘摘要（可选）。 */
    val report: GameReport? = null,
    /** 用户追问（可选）。 */
    val question: String? = null,
)

enum class CoachSource { REMOTE, LOCAL }

data class CoachReply(
    val text: String,
    val source: CoachSource,
    /** 本地解释（总是给出，UI 可同时展示母题标签）。 */
    val local: Explanation?,
    /** 远程失败的原因（成功或未配置时为 null）。 */
    val error: String? = null,
)

/**
 * BYOK 教练：用用户自己的 OpenAI 兼容接口生成讲解。
 * 提示词由 FEN、中文着法、本地 MotifExplainer 结论、引擎多 PV 与复盘摘要构成；
 * 未配置或任何失败（网络、HTTP、解析、空回复）时回退到本地确定性解释。绝不向 UI 抛异常（取消除外）。
 */
class ByokCoach(
    client: OkHttpClient = OkHttpClient(),
    private val config: suspend () -> ByokConfig,
    connectTimeoutMs: Long = 10_000,
    readTimeoutMs: Long = 60_000,
    private val tone: suspend () -> CoachTone = { CoachTone.DIRECT },
    private val rank: suspend () -> Rank = { Rank.L5 },
    private val proMode: suspend () -> Boolean = { false },
) {
    private val http = client.newBuilder()
        .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(readTimeoutMs + connectTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    suspend fun explain(req: CoachRequest): CoachReply {
        val activeTone = try { tone() } catch (e: CancellationException) { throw e } catch (_: Exception) { CoachTone.DIRECT }
        val activeRank = try { rank() } catch (e: CancellationException) { throw e } catch (_: Exception) { Rank.L5 }
        val activePro = try { proMode() } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
        val prompt = runCatching { PromptBuilder.build(req, activeTone, activePro) }.getOrElse { e ->
            return CoachReply("局面或着法无效：${e.message}", CoachSource.LOCAL, null, e.message)
        }
        val cfg = try { config() } catch (e: CancellationException) { throw e } catch (e: Exception) { ByokConfig() }
        if (!cfg.isConfigured) return CoachReply(prompt.localText, CoachSource.LOCAL, prompt.local)
        val sysPrompt = CoachNarrator.systemPrompt(activeTone, activeRank)
        return try {
            val text = withContext(Dispatchers.IO) { call(cfg, sysPrompt, prompt) }
            CoachReply(text, CoachSource.REMOTE, prompt.local)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CoachReply(prompt.localText, CoachSource.LOCAL, prompt.local, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun call(cfg: ByokConfig, systemPrompt: String, p: Prompt): String {
        val body = ChatRequest(
            model = cfg.model,
            messages = listOf(ChatMessage("system", systemPrompt), ChatMessage("user", p.user)),
            temperature = 0.3,
        )
        val req = Request.Builder()
            .url(endpoint(cfg.baseUrl))
            .header("Authorization", "Bearer ${cfg.apiKey}")
            .header("Content-Type", "application/json")
            .post(json.encodeToString(body).toRequestBody(JSON_TYPE))
            .build()
        http.newCall(req).execute().use { resp ->
            val s = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("教练接口 HTTP ${resp.code}")
            val parsed = json.decodeFromString<ChatResponse>(s)
            val text = parsed.choices.firstOrNull()?.message?.content?.trim().orEmpty()
            if (text.isEmpty()) throw IllegalStateException("教练接口返回空内容")
            return text
        }
    }

    companion object {
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

        const val SYSTEM_PROMPT = "你是一位耐心的中国象棋教练，面向业余 5~9 级棋手。" +
            "只依据提供的局面、引擎数据与本地分析作答，不要编造着法；所有着法使用中文纵线记谱（如“炮二平五”）。" +
            "先给一句结论，再用 2~4 句说明战术母题与后续计划，总长不超过 200 字。"

        /** `{baseUrl}/v1/chat/completions`，容忍 baseUrl 已以 /v1 结尾或带尾斜杠。 */
        fun endpoint(baseUrl: String): String {
            val b = baseUrl.trim().trimEnd('/')
            return when {
                b.endsWith("/chat/completions") -> b
                b.endsWith("/v1") -> "$b/chat/completions"
                else -> "$b/v1/chat/completions"
            }
        }
    }

    @Serializable
    internal data class ChatMessage(val role: String, val content: String)

    @Serializable
    internal data class ChatRequest(val model: String, val messages: List<ChatMessage>, val temperature: Double)

    @Serializable
    internal data class ChatChoice(val message: ChatMessage? = null, @SerialName("finish_reason") val finishReason: String? = null)

    @Serializable
    internal data class ChatResponse(val choices: List<ChatChoice> = emptyList())
}

/** 构造好的提示词与本地回退文本。 */
data class Prompt(val user: String, val localText: String, val local: Explanation?)

/** 提示词构造（纯函数，可单测）。 */
object PromptBuilder {

    fun build(req: CoachRequest, tone: CoachTone = CoachTone.DIRECT, proMode: Boolean = false): Prompt {
        val pos = Fen.parse(req.fen, strict = false)
        val a = req.analysis
        val bestPv = a?.best
        val bestMove = bestPv?.move?.let(Move::parseOrNull)?.takeIf { pos.isLegal(it) }
        val move = req.move ?: bestMove
        if (move != null) require(pos.isLegal(move)) { "着法 ${move.uci} 在该局面不合法" }

        val evalBeforeRed = a?.let { it.redCp() }
        val stm = pos.sideToMove
        val moveCtx = move?.let {
            val pvAfter = pvAfterMove(pos, a, it)
            // EngineContext 的评估为着法执行方视角
            val before = a?.best?.score?.toCp()
            val after = req.evalAfterRed?.let { red -> red * stm.sign }
                ?: a?.lines?.firstOrNull { l -> l.move == it.uci }?.score?.toCp()
            EngineContext(
                evalBeforeCp = before,
                evalAfterCp = after,
                pvAfter = pvAfter,
                bestMove = bestMove,
                plannedMoves = pvAfter,
                ply = (pos.fullmoveNumber - 1) * 2 + if (stm == Side.RED) 1 else 2,
            )
        }
        val explanation = if (move != null && moveCtx != null) MotifExplainer.explain(pos, move, moveCtx) else null
        val narrated = if (move != null && moveCtx != null) {
            CoachNarrator.narrateMove(pos, move, badge = null, ctx = moveCtx, tone = tone, proMode = proMode)
        } else null

        val user = buildString {
            appendLine("局面 FEN：${Fen.format(pos)}")
            appendLine("轮到：${pos.sideToMove.chineseName}")
            if (move != null) appendLine("讲解着法：${Notation.toChinese(pos, move)}（${move.uci}）")
            if (evalBeforeRed != null) appendLine("引擎评估（红方视角）：${MotifExplainer.formatCp(evalBeforeRed)}")
            req.evalAfterRed?.let { appendLine("走后评估（红方视角）：${MotifExplainer.formatCp(it)}") }
            val lines = a?.lines.orEmpty().take(4)
            if (lines.isNotEmpty()) {
                appendLine("引擎候选（多 PV）：")
                for (l in lines) appendLine("  ${l.multipv}. ${pvChinese(pos, l, 8)}  ${scoreText(l, pos.sideToMove)}")
            }
            if (explanation != null) {
                appendLine("本地战术分析：${explanation.headline}")
                if (explanation.motifs.isNotEmpty()) appendLine("母题：${explanation.motifs.joinToString("、") { it.motif.label + "（" + it.detail + "）" }}")
                appendLine("本地解释：${explanation.text}")
            }
            req.report?.let { appendLine("整盘复盘：${reportSummary(it)}") }
            appendLine()
            append(req.question?.takeIf { it.isNotBlank() } ?: "请讲解这步棋的意图、好坏与后续计划。")
        }
        return Prompt(user, localText(pos, move, explanation, a, req.report, narrated, proMode), explanation)
    }

    /** 未配置或远程失败时的确定性回退文本（与离线私教双风格保持一致）。 */
    fun localText(
        pos: Position,
        move: Move?,
        e: Explanation?,
        a: SearchResult?,
        report: GameReport?,
        narrated: com.yijie.xiangqi.training.explain.CoachComment? = null,
        proMode: Boolean = false,
    ): String = buildString {
        if (narrated != null) {
            append(narrated.headline.trimEnd('。')).append("。")
            if (narrated.body.isNotBlank()) append(narrated.body.trimEnd('。')).append("。")
        } else if (e != null) {
            append(e.headline)
            if (e.text.isNotBlank() && e.text != e.headline) append("。").append(e.text.trimEnd('。')).append("。")
        } else if (move != null) {
            append("${Notation.toChinese(pos, move)}。")
        } else {
            append("${pos.sideToMove.chineseName}走棋，子力：红 ${pos.material(Side.RED)} / 黑 ${pos.material(Side.BLACK)}。")
        }
        a?.best?.let { b ->
            val pv = pvChinese(pos, b, 6)
            if (pv.isNotEmpty()) {
                append("引擎主变：").append(pv)
                if (proMode) append("（").append(scoreText(b, pos.sideToMove)).append("）")
                append("。")
            }
        }
        report?.let { append("复盘：").append(reportSummary(it)).append("。") }
    }.trim()

    private fun pvAfterMove(pos: Position, a: SearchResult?, move: Move): List<Move> {
        val line = a?.lines?.firstOrNull { it.move == move.uci } ?: return emptyList()
        return legalPrefix(pos, line.pv).drop(1)
    }

    private fun legalPrefix(pos: Position, pv: List<String>): List<Move> {
        val p = pos.copy()
        val out = ArrayList<Move>()
        for (s in pv) {
            val m = Move.parseOrNull(s) ?: break
            if (!p.isLegal(m)) break
            p.makeMove(m)
            out += m
        }
        return out
    }

    fun pvChinese(pos: Position, line: PvInfo, max: Int): String =
        Notation.lineToChinese(pos, legalPrefix(pos, line.pv).take(max)).joinToString(" ")

    private fun scoreText(l: PvInfo, stm: Side): String {
        val s = l.score
        val mate = s.mate
        if (mate != null) {
            val winner = if (mate > 0) stm else stm.opponent
            return "${winner.short}方${abs(mate)}步杀"
        }
        val red = (s.cp ?: 0) * stm.sign
        return "红方 ${MotifExplainer.formatCp(red)}"
    }

    fun reportSummary(r: GameReport): String = buildString {
        append("红方准确率 ${"%.1f".format(r.red.accuracy)}%（平均损失 ${r.red.acpl}，表现 ${r.red.performance.label}），")
        append("黑方准确率 ${"%.1f".format(r.black.accuracy)}%（平均损失 ${r.black.acpl}，表现 ${r.black.performance.label}）")
        val tps = r.turningPoints.mapNotNull { ply -> r.plies.getOrNull(ply - 1)?.let { "第${(ply + 1) / 2}回合${it.chinese}" } }
        if (tps.isNotEmpty()) append("；胜负手：").append(tps.joinToString("、"))
    }
}
