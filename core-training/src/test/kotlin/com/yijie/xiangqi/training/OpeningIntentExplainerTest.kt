package com.yijie.xiangqi.training

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.training.explain.CoachNarrator
import com.yijie.xiangqi.training.explain.CoachTone
import com.yijie.xiangqi.training.explain.CourseTranscriptSanitizer
import com.yijie.xiangqi.training.explain.EngineContext
import com.yijie.xiangqi.training.explain.Motif
import com.yijie.xiangqi.training.explain.MotifExplainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FB-002 7 项硬性回归门禁单测（对应 docs/governance/proposals/fb002_opening_explanation_spec.md §4.2）：
 * 直接加载 5 条《布局一点通》真实代表性主线（HDQ-C08-01 / C23-01 / C34-04 / C36-02 / C38-09）前 10–12 步，
 * 验证套话率 < 10%、零连续复读、MOBILITY 开局封禁、炮二平五假牵制根治、显式后续步骤点名、双风格差异化与 ASR 纠错。
 */
class OpeningIntentExplainerTest {

    private data class BenchmarkLine(val id: String, val uci: List<String>, val checkPlies: Int)

    private val benchmarks = listOf(
        // 第 7 讲：中炮过河车对屏风马主线
        BenchmarkLine(
            "HDQ-C08-01",
            "h2e2 h9g7 h0g2 i9h9 i0h0 g6g5 h0h6 b9c7 c3c4 h7i7 h6g6 i7i8 e3e4 i8g8 g6f6 d9e8 f6f8 b7b8".split(' '),
            checkPlies = 12,
        ),
        // 第 24 讲：中炮对反宫马（黑不挺 7 卒，红两头蛇与马三进四）
        BenchmarkLine(
            "HDQ-C23-01",
            "h2e2 b9c7 h0g2 h7f7 i0h0 h9g7 c3c4 c9e7 g3g4 d9e8 g2f4 a9d9 b0c2".split(' '),
            checkPlies = 10,
        ),
        // 第 35 讲：过宫炮打底士陷阱
        BenchmarkLine(
            "HDQ-C34-04",
            "h2d2 g6g5 h0g2 h9g7 i0h0 i9h9 h0h4 h7i7 h4d4 b7f7 d2d9 f9e8 d9b9 a9b9".split(' '),
            checkPlies = 12,
        ),
        // 第 37 讲：仕角炮对黑挺 7 卒（象 7 进 5 飞象保卒）
        BenchmarkLine(
            "HDQ-C36-02",
            "h2f2 g6g5 h0i2 h9g7 i0h0 i9h9 h0h6 h7i7 h6g6 g9e7 b0c2 b9a7".split(' '),
            checkPlies = 10,
        ),
        // 第 39 讲：仙人指路对卒底炮飞相局
        BenchmarkLine(
            "HDQ-C38-09",
            "c3c4 b7c7 c0e2 b9a7 b0c2 a9b9 b2a2 h7e7 h0g2 c6c5 c2d4 c5c4 d4e6".split(' '),
            checkPlies = 10,
        ),
    )

    private val clicheBlacklist = listOf(
        "调整子力位置",
        "调子稳阵",
        "调整子力阵型",
        "子力更为灵活",
        "己方可动着法由",
        "局面多变",
    )

    private data class StepEval(
        val lineId: String,
        val ply: Int,
        val cn: String,
        val expHeadline: String,
        val expText: String,
        val topMotif: Motif?,
        val directHeadline: String,
        val directBody: String,
        val calmHeadline: String,
        val calmBody: String,
    )

    private fun evaluateAll(): List<StepEval> {
        val out = ArrayList<StepEval>()
        for (b in benchmarks) {
            val moves = b.uci.map(Move::parse)
            val pos = Position.startpos()
            for (i in 0 until b.checkPlies) {
                val m = moves[i]
                assertTrue("${b.id} ply ${i + 1} 必须合法: ${m.uci}", pos.isLegal(m))
                val cn = Notation.toChinese(pos, m)
                val planned = moves.subList(i + 1, minOf(i + 6, moves.size))
                val ctx = EngineContext(plannedMoves = planned, ply = i + 1)
                val exp = MotifExplainer.explain(pos, m, ctx)
                val direct = CoachNarrator.narrateMove(pos, m, badge = null, ctx = ctx, tone = CoachTone.DIRECT, proMode = false)
                val calm = CoachNarrator.narrateMove(pos, m, badge = null, ctx = ctx, tone = CoachTone.CALM, proMode = false)
                out += StepEval(
                    lineId = b.id,
                    ply = i + 1,
                    cn = cn,
                    expHeadline = exp.headline,
                    expText = exp.text,
                    topMotif = exp.motifs.firstOrNull()?.motif,
                    directHeadline = direct.headline,
                    directBody = direct.body,
                    calmHeadline = calm.headline,
                    calmBody = calm.body,
                )
                pos.makeMove(m)
            }
        }
        return out
    }

    @Test fun gate1_clicheRateStrictlyBelow10Percent() {
        val evals = evaluateAll()
        var directCliches = 0
        var calmCliches = 0
        for (e in evals) {
            val dAll = "${e.directHeadline} ${e.directBody} ${e.expText}"
            val cAll = "${e.calmHeadline} ${e.calmBody}"
            if (clicheBlacklist.any { it in dAll }) directCliches++
            if (clicheBlacklist.any { it in cAll }) calmCliches++
            println("[${e.lineId} #${e.ply} ${e.cn}] DIRECT: ${e.directHeadline} | ${e.directBody}")
        }
        val directRate = directCliches * 100.0 / evals.size
        val calmRate = calmCliches * 100.0 / evals.size
        println("Gate1 套话率: DIRECT=$directCliches/${evals.size} (${"%.1f".format(directRate)}%), CALM=$calmCliches/${evals.size} (${"%.1f".format(calmRate)}%)")
        assertTrue("直白派套话率必须 < 10%，实际 $directCliches/${evals.size}", directRate < 10.0)
        assertTrue("沉稳派套话率必须 < 10%，实际 $calmCliches/${evals.size}", calmRate < 10.0)
    }

    @Test fun gate2_zeroConsecutiveDuplicateHeadlinePrefixOrFallback() {
        val byLine = evaluateAll().groupBy { it.lineId }
        for ((lineId, steps) in byLine) {
            for (i in 1 until steps.size) {
                val prev = steps[i - 1]
                val cur = steps[i]
                val prevDPrefix = prev.directHeadline.substringBefore('：')
                val curDPrefix = cur.directHeadline.substringBefore('：')
                val prevCPrefix = prev.calmHeadline.substringBefore('：')
                val curCPrefix = cur.calmHeadline.substringBefore('：')
                assertNotEquals(
                    "$lineId 步 ${prev.ply}(${prev.cn}) 与 ${cur.ply}(${cur.cn}) 直白派主标题前缀连续重复: $prevDPrefix",
                    prevDPrefix,
                    curDPrefix,
                )
                assertNotEquals(
                    "$lineId 步 ${prev.ply}(${prev.cn}) 与 ${cur.ply}(${cur.cn}) 沉稳派主标题前缀连续重复: $prevCPrefix",
                    prevCPrefix,
                    curCPrefix,
                )
            }
        }
    }

    @Test fun gate3_mobilityForbiddenInOpeningAndStandardMode() {
        val evals = evaluateAll()
        for (e in evals) {
            assertNotEquals(
                "${e.lineId} #${e.ply} ${e.cn} 开局首位母题绝不能为 MOBILITY",
                Motif.MOBILITY,
                e.topMotif,
            )
            assertFalse("${e.lineId} #${e.ply} 标准模式直白派不得含「可动着法」: ${e.directBody}", "可动着法" in e.directBody)
            assertFalse("${e.lineId} #${e.ply} 标准模式沉稳派不得含「可动着法」: ${e.calmBody}", "可动着法" in e.calmBody)
        }
    }

    @Test fun gate4_centralCannonFixesFalsePinAndNamesFollowupThreat() {
        val evals = evaluateAll()
        for (lineId in listOf("HDQ-C08-01", "HDQ-C23-01")) {
            val step1 = evals.first { it.lineId == lineId && it.ply == 1 }
            assertEquals("炮二平五主母题必须为 CENTRAL_CANNON", Motif.CENTRAL_CANNON, step1.topMotif)
            assertFalse("不得再误报『牵制住对方卒』: ${step1.expText}", "牵制住对方卒" in step1.expText)
            assertFalse("直白派不得误报牵制卒: ${step1.directBody}", "牵制住对方卒" in step1.directBody)
            assertTrue("炮二平五须点明暗伏威胁「炮五进四」: ${step1.directBody}", "炮五进四" in step1.directBody)
            assertTrue("沉稳派炮二平五须点明「炮五进四」: ${step1.calmBody}", "炮五进四" in step1.calmBody)
        }
    }

    @Test fun gate5_explicitFollowupStepsNamedOnCoreCases() {
        val evals = evaluateAll()
        fun step(id: String, ply: Int) = evals.first { it.lineId == id && it.ply == ply }

        val c08p3 = step("HDQ-C08-01", 3) // 马二进三 -> 车一平二
        assertTrue("HDQ-C08-01 #3 马二进三须点名「车一平二」: ${c08p3.directBody}", "车一平二" in c08p3.directBody)

        val c08p5 = step("HDQ-C08-01", 5) // 车一平二 -> 车二进六
        assertTrue("HDQ-C08-01 #5 车一平二须点名「车二进六」: ${c08p5.directBody}", "车二进六" in c08p5.directBody)

        val c08p12 = step("HDQ-C08-01", 12) // 炮9退1 -> 炮9平7
        assertTrue("HDQ-C08-01 #12 炮9退1须点名「炮9平7」: ${c08p12.directBody}", "炮9平7" in c08p12.directBody)
        assertFalse("HDQ-C08-01 #12 炮9退1不得含「灵活」: ${c08p12.directBody}", "灵活" in c08p12.directBody)

        val c23p9 = step("HDQ-C23-01", 9) // 兵三进一 -> 两头蛇 + 马三进四
        assertTrue("HDQ-C23-01 #9 兵三进一须含「两头蛇」: ${c23p9.directHeadline} ${c23p9.directBody}", "两头蛇" in "${c23p9.directHeadline} ${c23p9.directBody}")
        assertTrue("HDQ-C23-01 #9 兵三进一须点名「马三进四」: ${c23p9.directBody}", "马三进四" in c23p9.directBody)

        val c36p10 = step("HDQ-C36-02", 10) // 象7进5 飞象保卒
        val c36Text = "${c36p10.directHeadline} ${c36p10.directBody}"
        assertTrue("HDQ-C36-02 #10 象7进5须含「护」或「保」: $c36Text", "护" in c36Text || "保" in c36Text)

        // 加验 HDQ-C34-04 #10 炮2平6 设伏陷阱
        val c34p10 = step("HDQ-C34-04", 10)
        assertTrue("HDQ-C34-04 #10 炮2平6须点名后续反制着法「士6进5」: ${c34p10.directBody}", "士6进5" in c34p10.directBody)
    }

    @Test fun gate6_dualToneDifferentiationAbove80Percent() {
        val evals = evaluateAll()
        val distinct = evals.count { it.directHeadline != it.calmHeadline || it.directBody != it.calmBody }
        val rate = distinct * 100.0 / evals.size
        println("Gate6 双风格差异化: $distinct/${evals.size} (${"%.1f".format(rate)}%)")
        assertTrue("双风格差异化率必须 >= 80%，实际 ${"%.1f".format(rate)}%", rate >= 80.0)
    }

    @Test fun transcriptSanitizerFixesHighFrequencyAsrTypos() {
        assertEquals(
            "反宫马的特点在于仕角炮、单提马与卒林车配合，不像两头蛇或跳边马走五七炮。",
            CourseTranscriptSanitizer.sanitize("反攻马的特点在于视角炮、单体马与足邻居配合，不像两桶水或跳编码走武器炮。"),
        )
        assertEquals(
            "黑方可以平炮兑车。",
            CourseTranscriptSanitizer.sanitize("黑方可以评炮兑车。"),
        )
    }

    @Test fun copyPolishPreventsStraySpacesAndDuplicateConjunctions() {
        val evals = evaluateAll()
        for (e in evals) {
            val texts = listOf(e.expHeadline, e.expText, e.directHeadline, e.directBody, e.calmHeadline, e.calmBody)
            for (t in texts) {
                assertFalse("${e.lineId} #${e.ply} 不得出现『顺带顺势』叠词: $t", "顺带顺势" in t)
                assertFalse("${e.lineId} #${e.ply} 不得出现『顺带顺手』叠词: $t", "顺带顺手" in t)
                assertFalse("${e.lineId} #${e.ply} 不得出现『挺卒 』多余空格: $t", "挺卒 " in t)
                assertFalse("${e.lineId} #${e.ply} 不得出现『挺兵 』多余空格: $t", "挺兵 " in t)
            }
        }
    }
}
