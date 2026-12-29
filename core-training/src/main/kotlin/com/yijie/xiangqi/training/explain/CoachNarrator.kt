package com.yijie.xiangqi.training.explain

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.analysis.GameReport
import com.yijie.xiangqi.training.analysis.MoveBadge
import com.yijie.xiangqi.training.analysis.PlyAnalysis
import kotlin.math.abs
import kotlin.math.roundToInt

/** 单步私教解说输出。 */
data class CoachComment(
    val headline: String,
    val body: String,
    val motifs: List<MotifHit> = emptyList(),
    val isAlert: Boolean = false,
    val isHighlight: Boolean = false,
)

/** 实战陪练「防漏自查」拦截卡片文案。 */
data class BlunderGuardCopy(
    val title: String,
    val body: String,
)

/** 复盘报告顶部 C 位「一句话病根 + 明日处方」诊断。 */
data class GameDiagnosis(
    val headline: String,
    val body: String,
    /** 定位本局头号转折点（1-based ply）；若全盘稳健无大漏则为 null。 */
    val fatalPly: Int?,
    val blunderCount: Int,
    val mistakeCount: Int,
)

/** 飞刀详情页大白话讲解拆分（标准模式取代枯燥数值模板）。 */
data class TrapNarration(
    val hook: String,
    val baitWarning: String,
    val safePlan: String,
)

/**
 * 双风格大白话私教内核（纯函数、确定性、零幻觉）：
 * 1. 根治“先夸后骂”：一旦出现大漏/漏着/防漏拦截，跳过己方表面动作，直接点破对手下一手惩罚威胁；
 * 2. 战场账翻译：默认视角将冰冷 cp 转成棋友一眼懂的得失（丢先手 / 白送马炮 / 白丢一车 / 直接中绝杀）；Pro 模式保留精确 cp / ACPL；
 * 3. 双口吻：默认「直白实战派」犀利短促，可选「沉稳名师派」儒雅克制，严格守住 DEC-005 品味红线（无油腻烂梗）。
 */
object CoachNarrator {

    /** 冰冷厘兵差 → 棋友秒懂的战场账（长句用）。 */
    fun cpToBattlefield(cpLoss: Int, isMate: Boolean = false): String = when {
        isMate || cpLoss >= 1200 -> "直接中绝杀或局势崩盘"
        cpLoss >= 500 -> "相当于白丢一车"
        cpLoss >= 250 -> "相当于白送马炮"
        cpLoss >= 100 -> "白白丢了先手"
        else -> "细节稍有偏差"
    }

    /** 冰冷厘兵差 → 紧凑标签（列表/标题用）。 */
    fun cpToShortLoss(cpLoss: Int, isMate: Boolean = false): String = when {
        isMate || cpLoss >= 1200 -> "中绝杀/崩盘"
        cpLoss >= 500 -> "白丢一车"
        cpLoss >= 250 -> "白送大子"
        cpLoss >= 100 -> "丢先手"
        else -> "稍有偏差"
    }

    /** 评估对手在 [after] 局面走出 [threat] 时的真实惩罚动作。 */
    fun describePunishment(after: Position, threat: Move): Pair<String, String> {
        val threatCn = Notation.toChinese(after, threat)
        val exp = runCatching { MotifExplainer.explain(after, threat) }.getOrNull()
        val captured = after[threat.to]
        val capType = if (captured != 0) Piece.type(captured) else null
        val capName = if (captured != 0) MotifExplainer.pieceName(captured) else null
        val motifs = exp?.motifs.orEmpty()

        val reason = when {
            motifs.any { it.motif == Motif.CHECKMATE } -> {
                val mateKind = motifs.firstOrNull {
                    it.motif in setOf(
                        Motif.MATE_DOUBLE_ROOK,
                        Motif.MATE_SMOTHERED,
                        Motif.MATE_HORSE_CANNON,
                        Motif.MATE_IRON_BOLT,
                        Motif.MATE_DOUBLE_CANNON,
                        Motif.WOCAO_HORSE,
                        Motif.GUAJIAO_HORSE,
                    )
                }?.motif?.label
                if (mateKind != null) "直接「$mateKind」叫杀" else "直接叫杀无解"
            }
            motifs.any { it.motif == Motif.DISCOVERED_CHECK } -> "借将军抽吃大子"
            motifs.any { it.motif == Motif.FORK } -> "一子双捉，你方必丢大子"
            capType == PieceType.ROOK -> "直接白吃你方大车"
            capType == PieceType.HORSE || capType == PieceType.CANNON -> "直接白吃你方${capName}"
            motifs.any { it.motif == Motif.WOCAO_HORSE } -> "卧槽马直扑九宫，杀势瞬间成型"
            motifs.any { it.motif == Motif.GUAJIAO_HORSE } -> "挂角马逼宫叫将"
            motifs.any { it.motif == Motif.EMPTY_CANNON } -> "架成空头炮锁死中路"
            motifs.any { it.motif == Motif.CHECK } -> "顺势将军抢攻，让你方应接不暇"
            motifs.any { it.motif == Motif.PIN } -> "把你方主力拴死在一条线上"
            capName != null -> "顺手吃掉你方${capName}并抢占先机"
            else -> motifs.firstOrNull()?.detail ?: "顺势强力反击"
        }
        return threatCn to reason
    }

    /**
     * 单步私教解说：
     * - 大漏/漏着：结果优先，跳过己方表面动作，直接点破对手惩罚着与战场账；
     * - 妙手/飞刀：棋理扎实的克制赞叹；
     * - 缓手/正招：讲清意图与改进方向，标准模式隐藏冷冰冰的 cp 数值。
     */
    fun narrateMove(
        before: Position,
        move: Move,
        badge: MoveBadge? = null,
        ctx: EngineContext = EngineContext(),
        tone: CoachTone = CoachTone.DIRECT,
        proMode: Boolean = false,
    ): CoachComment {
        require(before.isLegal(move)) { "非法着法 ${move.uci}" }
        val cn = Notation.toChinese(before, move)
        val mover = before.sideToMove
        val cpLoss = when {
            ctx.evalBeforeCp != null && ctx.evalAfterCp != null -> (ctx.evalBeforeCp - ctx.evalAfterCp).coerceAtLeast(0)
            else -> 0
        }
        val winDrop = if (ctx.winBefore != null && ctx.winAfter != null) (ctx.winBefore - ctx.winAfter).coerceAtLeast(0.0) else 0.0
        val isMateLoss = (ctx.evalAfterCp != null && ctx.evalAfterCp <= -1500) || (winDrop >= 0.35 && cpLoss >= 1200)
        val isBlunder = badge == MoveBadge.BLUNDER || cpLoss >= 300 || winDrop >= 0.20
        val isMistake = !isBlunder && (badge == MoveBadge.MISTAKE || cpLoss >= 120 || winDrop >= 0.10)
        val bestCn = ctx.bestMove?.takeIf { it != move && before.isLegal(it) }?.let { Notation.toChinese(before, it) }

        // 1. 大漏 / 漏着：严格结果优先，绝不先夸“吃掉中卒/架起中炮”再补“严重失误”
        if (isBlunder || isMistake) {
            val after = before.copy().also { it.makeMove(move) }
            val threat = ctx.pvAfter.firstOrNull()?.takeIf { after.isLegal(it) }
            val threatInfo = threat?.let { describePunishment(after, it) }
            val lossPhrase = cpToBattlefield(cpLoss.coerceAtLeast(if (isBlunder) 350 else 150), isMateLoss)
            val proTail = buildProMetricTail(mover, ctx, cpLoss, proMode)

            val headline = when (tone) {
                CoachTone.DIRECT -> when {
                    isMateLoss -> "致命漏着！「$cn」直接把杀势送进对手手里"
                    isBlunder -> "这步「$cn」走漏了！${cpToShortLoss(cpLoss.coerceAtLeast(350), isMateLoss)}"
                    else -> "「$cn」露出破绽，${cpToShortLoss(cpLoss.coerceAtLeast(150))}"
                }
                CoachTone.CALM -> when {
                    isBlunder -> "关键失误：$cn 留下严重破绽"
                    else -> "行棋失当：$cn 给出反击机会"
                }
            }
            val body = buildString {
                if (threatInfo != null) {
                    val (tCn, reason) = threatInfo
                    when (tone) {
                        CoachTone.DIRECT -> append("对手下一手「$tCn」$reason，$lossPhrase。")
                        CoachTone.CALM -> append("此着过后，对方可走「$tCn」$reason，局势$lossPhrase。")
                    }
                } else {
                    when (tone) {
                        CoachTone.DIRECT -> append("这步棋看似顺手，实则防线大开，$lossPhrase。")
                        CoachTone.CALM -> append("此着未能兼顾对手的反击手段，导致$lossPhrase。")
                    }
                }
                if (bestCn != null) {
                    when (tone) {
                        CoachTone.DIRECT -> append("实战应走「$bestCn」稳住阵脚。")
                        CoachTone.CALM -> append("建议改走「$bestCn」，可稳妥化解隐患。")
                    }
                }
                if (proTail.isNotEmpty()) append(proTail)
            }
            val threatMotifs = threat?.let { runCatching { MotifExplainer.explain(after, it).motifs.take(3) }.getOrNull() }.orEmpty()
            return CoachComment(headline = headline, body = body, motifs = threatMotifs, isAlert = true)
        }

        val exp = MotifExplainer.explain(before, move, ctx)
        val visibleMotifs = if (proMode) exp.motifs else exp.motifs.filter { it.motif != Motif.MOBILITY }
        val topMotif = visibleMotifs.firstOrNull()
        val topIntent = exp.intents.firstOrNull()
        val useIntentAsMain = topIntent != null && (topMotif == null || topIntent.motif == topMotif.motif || topIntent.priority >= topMotif.motif.priority)
        val mainDetail = when {
            useIntentAsMain -> if (tone == CoachTone.DIRECT) topIntent!!.directDetail else topIntent!!.calmDetail
            topMotif != null -> toneDetail(topMotif, tone)
            else -> if (tone == CoachTone.DIRECT) "稳健过渡，保持阵型弹性，先看对手如何出招" else "从容过渡，维系阵型弹性，静待对方表态"
        }
        val extraDetail = pickExtraDetail(visibleMotifs, exp.intents, topMotif, if (useIntentAsMain) topIntent else null, tone)
        val proTail = buildProMetricTail(mover, ctx, cpLoss, proMode)

        // 2. 妙手 / 飞刀高光
        if (badge == MoveBadge.BRILLIANT || badge == MoveBadge.STRIKE) {
            val isBrilliant = badge == MoveBadge.BRILLIANT
            val headline = when (tone) {
                CoachTone.DIRECT -> if (isBrilliant) "妙手拍案！「$cn」一锤定音" else "精准飞刀！「$cn」直插软肋"
                CoachTone.CALM -> if (isBrilliant) "精彩妙手：$cn" else "犀利出击：$cn"
            }
            val body = buildString {
                when (tone) {
                    CoachTone.DIRECT -> {
                        append(if (isBrilliant) "$mainDetail，走出局面唯一强解，彻底打穿对手防线。" else "$mainDetail，抓住对方破绽直接扩大战果。")
                    }
                    CoachTone.CALM -> {
                        append(if (isBrilliant) "$mainDetail，构思深远，兼具先手与杀势。" else "$mainDetail，准确惩罚了对手的松懈应对。")
                    }
                }
                if (extraDetail != null) append("同时$extraDetail。")
                if (proTail.isNotEmpty()) append(proTail)
            }
            return CoachComment(headline = headline, body = body, motifs = visibleMotifs, isHighlight = true)
        }

        // 3. 缓手
        if (badge == MoveBadge.INACCURACY) {
            val headline = when (tone) {
                CoachTone.DIRECT -> "这步「$cn」偏缓，给了对手喘息机会"
                CoachTone.CALM -> "细节可商榷：$cn 略失先手"
            }
            val body = buildString {
                when (tone) {
                    CoachTone.DIRECT -> {
                        append("「$cn」本身不算大亏，但力度偏软。")
                        if (bestCn != null) append("改走「$bestCn」会更有压迫感。")
                    }
                    CoachTone.CALM -> {
                        append("此着$mainDetail，但节奏稍缓。")
                        if (bestCn != null) append("若走「$bestCn」，子力呼应会更紧凑。")
                    }
                }
                if (proTail.isNotEmpty()) append(proTail)
            }
            return CoachComment(headline = headline, body = body, motifs = visibleMotifs)
        }

        // 4. 正常 / 正招（双风格 + 开局前瞻意图，零套话复读）
        val headline = when {
            useIntentAsMain -> "${if (tone == CoachTone.DIRECT) topIntent!!.directTag else topIntent!!.calmTag}：$cn"
            topMotif != null -> "${toneLabel(topMotif.motif, tone)}：$cn"
            else -> if (tone == CoachTone.DIRECT) "稳健过渡：$cn" else "从容应手：$cn"
        }
        val body = buildString {
            when (tone) {
                CoachTone.DIRECT -> {
                    append("$mainDetail。")
                    if (extraDetail != null) {
                        val trimmed = extraDetail.removePrefix("顺带").removePrefix("顺势").removePrefix("顺手")
                        append(if (trimmed.isNotBlank() && trimmed != extraDetail) "顺势$trimmed。" else "顺带$extraDetail。")
                    }
                }
                CoachTone.CALM -> {
                    append("${mover.short}方「$cn」，$mainDetail。")
                    if (extraDetail != null) append("同时$extraDetail。")
                }
            }
            if (bestCn != null && cpLoss >= 35) {
                append(if (tone == CoachTone.DIRECT) "更紧凑的走法是「$bestCn」。" else "另可考虑「$bestCn」。")
            }
            if (proTail.isNotEmpty()) append(proTail)
        }
        return CoachComment(headline = headline, body = body, motifs = visibleMotifs)
    }

    /** 复盘报告中对第 [plyIndex]（0-based）步生成私教解说，自动提取下一步对手惩罚着与后续计划。 */
    fun narratePly(
        report: GameReport,
        plyIndex: Int,
        tone: CoachTone = CoachTone.DIRECT,
        proMode: Boolean = false,
    ): CoachComment? {
        val p = report.plies.getOrNull(plyIndex) ?: return null
        val before = runCatching { Fen.parse(p.fenBefore, strict = false) }.getOrNull() ?: return null
        if (!before.isLegal(p.move)) return null
        val nextPly = report.plies.getOrNull(plyIndex + 1)
        val after = before.copy().also { it.makeMove(p.move) }
        val threatFromNext = nextPly?.bestMove?.takeIf { after.isLegal(it) }
            ?: nextPly?.move?.takeIf { after.isLegal(it) }
        val pvAfter = listOfNotNull(threatFromNext)
        val planned = report.plies.drop(plyIndex + 1).take(5).map { it.move }
        val sign = p.mover.sign
        return narrateMove(
            before = before,
            move = p.move,
            badge = p.badge,
            ctx = EngineContext(
                evalBeforeCp = p.evalBeforeRed * sign,
                evalAfterCp = p.evalAfterRed * sign,
                winBefore = p.winBefore,
                winAfter = p.winAfter,
                pvAfter = pvAfter,
                bestMove = p.bestMove,
                plannedMoves = planned,
                ply = p.ply,
            ),
            tone = tone,
            proMode = proMode,
        )
    }

    /** 陪练「防漏自查」拦停文案：直接挑明对手惩罚，标准模式用战场账、Pro 模式保留精确分差。 */
    fun narrateBlunderGuard(
        before: Position,
        played: Move,
        cpLoss: Int,
        threatMove: Move?,
        showThreat: Boolean,
        tone: CoachTone = CoachTone.DIRECT,
        proMode: Boolean = false,
    ): BlunderGuardCopy {
        val playedCn = if (before.isLegal(played)) Notation.toChinese(before, played) else played.uci
        val lossTag = if (proMode) {
            "约亏 ${"%.1f".format(cpLoss / 100.0)} 分"
        } else {
            cpToShortLoss(cpLoss, cpLoss >= 1200)
        }
        val title = when (tone) {
            CoachTone.DIRECT -> "手慢点！「$playedCn」撞枪口上了（$lossTag）"
            CoachTone.CALM -> "请再三思：「$playedCn」留出了破绽（$lossTag）"
        }
        val body = if (showThreat && threatMove != null && before.isLegal(played)) {
            val after = before.copy().also { it.makeMove(played) }
            if (after.isLegal(threatMove)) {
                val (tCn, reason) = describePunishment(after, threatMove)
                when (tone) {
                    CoachTone.DIRECT -> "对手下一手「$tCn」$reason（红箭头），要不要撤回重算？"
                    CoachTone.CALM -> "对方下一手可走「$tCn」$reason（红箭头所示），建议撤回重新权衡。"
                }
            } else {
                "红箭头标出了对手下一手的强力反击，要不要撤回重想？"
            }
        } else {
            when (tone) {
                CoachTone.DIRECT -> "先别急着撒手，盯紧对手下一手要怎么杀进来？（暂不剧透正着，自己算透涨棋最快）"
                CoachTone.CALM -> "此着之后对方有严厉反击，不妨先推演对手的下一手应着，再决定是否撤回。"
            }
        }
        return BlunderGuardCopy(title, body)
    }

    /**
     * 复盘报告顶部 C 位「一句话病根诊断」：
     * 结合对局阶段、头号转折母题、脱谱点与失误数，给棋友一句 3 秒能记住的复盘结论。
     */
    fun diagnoseGame(
        report: GameReport,
        userSide: Side,
        offBookPly: Int? = null,
        offBookName: String? = null,
        tone: CoachTone = CoachTone.DIRECT,
        proMode: Boolean = false,
    ): GameDiagnosis {
        val mine = report.plies.filter { it.mover == userSide }
        val blunders = mine.count { it.badge == MoveBadge.BLUNDER }
        val mistakes = mine.count { it.badge == MoveBadge.MISTAKE }
        val stats = if (userSide == Side.RED) report.red else report.black
        val fatal = mine
            .filter { it.badge == MoveBadge.BLUNDER || it.badge == MoveBadge.MISTAKE }
            .maxByOrNull { it.winDrop * 1000.0 + it.cpLoss }

        if (fatal == null) {
            val headline = when (tone) {
                CoachTone.DIRECT -> "全盘滴水不漏，你稳稳攥住了局面节奏！"
                CoachTone.CALM -> "整局行棋扎实稳健，全盘未现严重破绽。"
            }
            val body = buildString {
                val highlights = mine.count { it.badge == MoveBadge.BRILLIANT || it.badge == MoveBadge.STRIKE }
                if (highlights > 0) {
                    append(if (tone == CoachTone.DIRECT) "这盘还走出了 $highlights 步亮眼强手，攻守转换果断。" else "本局有 $highlights 着精彩出击，时机拿捏颇具章法。")
                } else {
                    append(if (tone == CoachTone.DIRECT) "整盘零大漏零漏着，基本功经得住实战考验。" else "全盘未见大漏，子力协调与防守意识均在线。")
                }
                if (offBookPly != null && offBookPly <= 16) {
                    val bookTag = offBookName?.let { "「$it」" } ?: "谱线"
                    append("仅在第${(offBookPly + 1) / 2}回合离开$bookTag，有空可顺手复核那一步。")
                }
                if (proMode) append("（己方准确率 ${"%.1f".format(stats.accuracy)}%，ACPL ${stats.acpl}）")
            }
            return GameDiagnosis(headline, body, fatalPly = null, blunderCount = 0, mistakeCount = 0)
        }

        val turn = (fatal.ply + 1) / 2
        val phase = phaseName(fatal.ply)
        val lossPhrase = cpToBattlefield(fatal.cpLoss, fatal.evalAfterRed * userSide.sign <= -1500)
        val nextPly = report.plies.getOrNull(fatal.ply) // fatal.ply is 1-based -> index of opponent's reply
        val punishment = runCatching {
            val before = Fen.parse(fatal.fenBefore, strict = false)
            if (!before.isLegal(fatal.move)) return@runCatching null
            val after = before.copy().also { it.makeMove(fatal.move) }
            val reply = nextPly?.bestMove?.takeIf { after.isLegal(it) } ?: nextPly?.move?.takeIf { after.isLegal(it) }
            reply?.let { describePunishment(after, it) }
        }.getOrNull()

        val headline = when (tone) {
            CoachTone.DIRECT -> {
                if (punishment != null) {
                    "头号病根在第${turn}回合${phase}：「${fatal.chinese}」漏看对方「${punishment.first}」，$lossPhrase。"
                } else {
                    "头号病根在第${turn}回合${phase}：「${fatal.chinese}」一步走漏，$lossPhrase。"
                }
            }
            CoachTone.CALM -> {
                if (punishment != null) {
                    "本局关键转折在第${turn}回合${phase}：「${fatal.chinese}」后遭对方「${punishment.first}」${punishment.second}。"
                } else {
                    "本局关键转折在第${turn}回合${phase}：「${fatal.chinese}」失误导致$lossPhrase。"
                }
            }
        }
        val body = buildString {
            val bestCn = fatal.bestMove?.let { bm ->
                runCatching {
                    val b = Fen.parse(fatal.fenBefore, strict = false)
                    if (b.isLegal(bm)) Notation.toChinese(b, bm) else null
                }.getOrNull()
            }
            if (bestCn != null) {
                append(if (tone == CoachTone.DIRECT) "当时改走「$bestCn」就能稳住。" else "当时若改走「$bestCn」，局势尚可维系。")
            }
            val totalErr = blunders + mistakes
            if (totalErr > 1) {
                append("全盘共出现 $blunders 次大漏、$mistakes 次漏着，优先把这 $totalErr 处收进错题快反。")
            } else {
                append("全盘其实只漏了这一处关键手，把它收进错题快反，下次遇到绝不再吃同一个亏。")
            }
            if (offBookPly != null && offBookPly <= 16) {
                val bookTag = offBookName?.let { "「$it」" } ?: "主线"
                append("另外第${(offBookPly + 1) / 2}回合已提前脱离$bookTag，建议顺手核对开局谱。")
            }
            if (proMode) append("（己方准确率 ${"%.1f".format(stats.accuracy)}%，ACPL ${stats.acpl}）")
        }
        return GameDiagnosis(
            headline = headline,
            body = body,
            fatalPly = fatal.ply,
            blunderCount = blunders,
            mistakeCount = mistakes,
        )
    }

    /** 飞刀列表卡片的大白话预览（标准模式剥离冷冰冰的引擎分差模板，按是否吃子区分「贪吃」与「误走」，Pro 模式保留全文）。 */
    fun narrateTrapPreview(
        rawExplanation: String,
        cpDrop: Int,
        tone: CoachTone = CoachTone.DIRECT,
        proMode: Boolean = false,
        baitCaptures: Boolean = false,
    ): String {
        val clean = rawExplanation.trim()
        if (proMode || !isRawEngineTrapTemplate(clean)) return clean
        val bait = TRAP_BAIT_REGEX.find(clean)?.groupValues?.getOrNull(1)?.trim()
        val ref = TRAP_REF_REGEX.find(clean)?.groupValues?.getOrNull(1)?.trim()
        val damage = cpToBattlefield(cpDrop, cpDrop >= 1200)
        val verb = if (baitCaptures) "贪吃" else "误走"
        return if (!bait.isNullOrEmpty() && !ref.isNullOrEmpty()) {
            when (tone) {
                CoachTone.DIRECT -> "对方若$verb「$bait」，一记「$ref」重锤痛击，$damage！"
                CoachTone.CALM -> "对手若$verb「$bait」，我方以「$ref」精准反击，对手$damage。"
            }
        } else {
            when (tone) {
                CoachTone.DIRECT -> "一着${if (baitCaptures) "贪吃" else "误走"}即落圈套，反手痛击$damage！"
                CoachTone.CALM -> "此局暗藏精准反击手段，对手${if (baitCaptures) "贪吃" else "失手"}将$damage。"
            }
        }
    }

    /** 飞刀详情页大白话讲解（标准模式取代“局势骤降 N cp / 引擎评估”模板，并区分吃子与非吃子诱着）。 */
    fun narrateTrap(
        rawExplanation: String,
        baitCn: String?,
        safeCn: String?,
        refutationCn: String?,
        cpDrop: Int,
        safeTab: Boolean,
        tone: CoachTone = CoachTone.DIRECT,
        proMode: Boolean = false,
        baitCaptures: Boolean = false,
    ): TrapNarration {
        val damage = cpToBattlefield(cpDrop, cpDrop >= 1200)
        val cleanRaw = rawExplanation.trim()
        val verb = if (baitCaptures) "贪吃" else "误走"
        val calmVerb = if (baitCaptures) "贪吃" else "随手走"
        val hook = if (proMode || (cleanRaw.length >= 26 && !isRawEngineTrapTemplate(cleanRaw))) {
            cleanRaw
        } else {
            when {
                safeTab && safeCn != null -> {
                    if (tone == CoachTone.DIRECT) {
                        "对手若不上当、稳走「$safeCn」，千万别急着硬攻——顺着预案平稳出子，你方阵型依然扎实。"
                    } else {
                        "若对方识破圈套而改走「$safeCn」，我方按预案稳步展开子力，局势仍可保持均衡主动。"
                    }
                }
                baitCn != null && refutationCn != null -> {
                    if (tone == CoachTone.DIRECT) {
                        "核心陷阱：对方一旦$verb「$baitCn」，紧接着一记「$refutationCn」重锤痛击，$damage！"
                    } else {
                        "此局暗藏伏笔，若对手$calmVerb「$baitCn」，我方顺势走出「$refutationCn」，对手$damage。"
                    }
                }
                else -> cleanRaw
            }
        }
        val baitWarning = when {
            baitCn != null && refutationCn != null -> "$verb「$baitCn」即中「$refutationCn」，$damage"
            baitCn != null -> "切忌$verb「$baitCn」，一走便落入圈套"
            else -> "此局面暗藏反击，切忌${if (baitCaptures) "盲目贪子" else "随手落套"}"
        }
        val safePlan = if (safeCn != null) {
            "正着应走「$safeCn」化解暗箭，随后按预案平稳过渡中局"
        } else {
            "对手不上当时按常规出子即可，切忌强行开火"
        }
        return TrapNarration(hook = hook, baitWarning = baitWarning, safePlan = safePlan)
    }

    /** BYOK 远程私教系统提示词：与离线双风格完全同步，严守零幻觉与 DEC-005 品味红线。 */
    fun systemPrompt(tone: CoachTone, rank: Rank = Rank.L5): String {
        val persona = when (tone) {
            CoachTone.DIRECT -> "你是一位言辞犀利、懂实战的中国象棋私教（直白实战派），面向${rank.label}棋友。" +
                "风格要求：短促有力、带实战拍案感、多用直观战场账（如丢先手、白送马炮、白丢一车、中绝杀），" +
                "绝不油腻、严禁使用低俗或过时网络烂梗。"
            CoachTone.CALM -> "你是一位儒雅克制、重棋理的中国象棋名师（沉稳名师派），面向${rank.label}棋友。" +
                "风格要求：娓娓道来、条理清晰，既讲战术母题也点出对局心理与后续计划。"
        }
        return persona +
            "严格规则：只依据提供的局面、引擎数据与本地分析作答，绝不编造着法；所有着法必须使用中文纵线记谱（如“炮二平五”）。" +
            "若该着是大漏或失误，必须结果优先，直接点破对手下一手惩罚威胁，不要先夸奖表面动作再转折批评。" +
            "先给一句核心结论，再用 2~4 句说明战术要点与后续计划，总长不超过 200 字。"
    }

    private val TRAP_BAIT_REGEX = Regex("对方若走([^（(，,。\\s]+)")
    private val TRAP_REF_REGEX = Regex("即遭([^\\s，,。]+)\\s*痛击")

    private fun isRawEngineTrapTemplate(text: String): Boolean =
        text.contains("惩罚着领先") ||
            text.contains("引擎评估") ||
            text.contains("局面约损失") ||
            text.contains("cp", ignoreCase = true)

    private fun phaseName(ply: Int): String = when {
        ply <= 16 -> "开局"
        ply <= 48 -> "中局"
        else -> "残局"
    }

    private fun toneLabel(motif: Motif, tone: CoachTone): String = when (tone) {
        CoachTone.DIRECT -> when (motif) {
            Motif.CROSS_RIVER_ROOK -> "过河车压境"
            Motif.PATROL_ROOK -> "巡河车控线"
            Motif.RIB_ROOK -> "平车占肋"
            Motif.PANHE_HORSE -> "跃马盘河"
            Motif.INITIATIVE -> "抢先施压"
            Motif.FORK -> "一子双捉"
            Motif.CAPTURE -> "果断吃子"
            Motif.BREAK_ADVISOR -> "强攻破士"
            Motif.BREAK_ELEPHANT -> "顺手破象"
            Motif.BLOCK_HORSE_LEG -> "压马蹩腿"
            Motif.ESCAPE -> "灵活避捉"
            else -> motif.label
        }
        CoachTone.CALM -> when (motif) {
            Motif.CROSS_RIVER_ROOK -> "直车渡河"
            Motif.PATROL_ROOK -> "车巡河口"
            Motif.RIB_ROOK -> "肋道控线"
            Motif.PANHE_HORSE -> "进马盘河"
            Motif.INITIATIVE -> "先手施压"
            Motif.FORK -> "双捉得先"
            Motif.CAPTURE -> "顺势吃子"
            Motif.BREAK_ADVISOR -> "破士削防"
            Motif.BREAK_ELEPHANT -> "破象开路"
            Motif.BLOCK_HORSE_LEG -> "蹩腿制马"
            Motif.ESCAPE -> "从容避锋"
            else -> motif.label
        }
    }

    private fun toneDetail(hit: MotifHit, tone: CoachTone): String = when (tone) {
        CoachTone.DIRECT -> when (hit.motif) {
            Motif.CROSS_RIVER_ROOK -> "直车直接杀过河压住对方卒林线，抢先卡死敌方出子空间"
            Motif.PATROL_ROOK -> "占住巡河要道左右策应，攻守两端都握在手里"
            Motif.RIB_ROOK -> "顺势转占肋道要冲，直指对方九宫侧翼"
            Motif.PANHE_HORSE -> "跃马盘河控制要津，随时准备渡河联合车炮施压"
            else -> hit.detail
        }
        CoachTone.CALM -> when (hit.motif) {
            Motif.CROSS_RIVER_ROOK -> "直车渡河占据卒林线，有效压缩对手前线子力展开空间"
            Motif.PATROL_ROOK -> "大车巡河兼顾两翼，进退自如、攻守均衡"
            Motif.RIB_ROOK -> "大车占领肋道通道，遥制对方九宫侧翼"
            Motif.PANHE_HORSE -> "进马盘河占据前线要道，既固河口又蓄势过河"
            else -> hit.detail
        }
    }

    private fun pickExtraDetail(
        visibleMotifs: List<MotifHit>,
        intents: List<OpeningIntent>,
        topMotif: MotifHit?,
        usedIntent: OpeningIntent?,
        tone: CoachTone,
    ): String? {
        // 优先补充带有具体后续着法名的前瞻意图（如过河车 + 下步车二平三、平炮亮车 + 下步炮9退1）
        val secondaryIntent = intents.firstOrNull { it != usedIntent && it.followupMoveCn != null && it.motif != topMotif?.motif }
        if (secondaryIntent != null) {
            return if (tone == CoachTone.DIRECT) secondaryIntent.directDetail else secondaryIntent.calmDetail
        }
        val extraMotif = visibleMotifs.firstOrNull {
            it != topMotif &&
                it.motif != usedIntent?.motif &&
                it.motif != Motif.OPENING_DEVELOPMENT &&
                it.motif != Motif.MOBILITY
        }
        if (extraMotif != null) return toneDetail(extraMotif, tone)
        return null
    }

    private fun buildProMetricTail(mover: Side, ctx: EngineContext, cpLoss: Int, proMode: Boolean): String {
        if (!proMode) return ""
        val parts = ArrayList<String>()
        if (ctx.winBefore != null && ctx.winAfter != null) {
            val b = (ctx.winBefore * 100).roundToInt()
            val a = (ctx.winAfter * 100).roundToInt()
            parts += "${mover.short}胜率 $b%→$a%"
        } else if (ctx.evalAfterCp != null) {
            parts += "${mover.short}评估 ${MotifExplainer.formatCp(ctx.evalAfterCp)}"
        }
        if (cpLoss >= 50) parts += "亏 ${cpLoss} cp"
        return if (parts.isEmpty()) "" else "（${parts.joinToString(" · ")}）"
    }
}
