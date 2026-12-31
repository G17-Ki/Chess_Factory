package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.testutil.JdbcSqlDb
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.explain.CourseStepNote
import com.yijie.xiangqi.training.explain.StepNoteSource
import com.yijie.xiangqi.training.explain.StepQuality
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * 针对正式知识库（src/main/assets/xiangqi_knowledge.db）的查询层冒烟测试。
 * 资产不存在时（例如分支尚未合入正式库）自动跳过；也可用环境变量 YIJIE_KNOWLEDGE_DB 指定路径。
 */
class RealKnowledgeDbTest {
    private var kb: KnowledgeBase? = null

    private fun locate(): File? = listOfNotNull(
        System.getenv("YIJIE_KNOWLEDGE_DB")?.let(::File),
        File("src/main/assets/xiangqi_knowledge.db"),
        File("core-data/src/main/assets/xiangqi_knowledge.db"),
    ).firstOrNull { it.isFile && it.length() > 0 }

    @Before fun open() {
        val f = locate()
        assumeTrue("正式知识库不存在，跳过", f != null)
        // 只读打开，不改动资产
        kb = KnowledgeBase(JdbcSqlDb.openReadOnly(f!!))
    }

    @After fun close() { kb?.close() }

    @Test fun metaAndCounts() {
        val kb = kb!!
        assertEquals(KnowledgeBase.SUPPORTED_SCHEMA, kb.meta.schemaVersion)
        assertNotNull(kb.meta.builtAt)
        assertFalse(kb.meta.isQuickBuild)
        val s = kb.stats()
        assertTrue(s.positions > 1000 && s.edges > 1000)
        assertTrue(s.traps > 0 && s.puzzles > 0 && s.endgames > 0 && s.games > 0 && s.lines > 0)
        assertTrue(kb.systems().isNotEmpty())
        assertEquals(s.puzzles, kb.puzzleCount())
        assertEquals(s.endgames, kb.endgameCount())
    }

    @Test fun openingGraphAtStart() {
        val kb = kb!!
        val start = Position.startpos()
        val edges = kb.edges(start.canonicalKey)
        assertTrue(edges.size >= 5)
        val lookup = kb.graph.lookup(start)!!
        for (r in Rank.entries) {
            val freq = kb.graph.rankFrequencies(lookup, r)
            if (freq.isEmpty()) continue
            assertEquals(1.0, freq.values.sum(), 1e-6)
            for (m in freq.keys) assertTrue(start.isLegal(m))
        }
    }

    @Test fun presetsExistForEveryRankAndSide() {
        val kb = kb!!
        for (r in listOf(Rank.L5, Rank.L6, Rank.L7, Rank.L8, Rank.L9)) for (side in Side.entries) {
            val lines = kb.presetLines(r, side)
            assertTrue("preset $r $side", lines.isNotEmpty())
            assertTrue(lines.all { it.userSide == side })
        }
    }

    @Test fun allContentLegalUnderRules() {
        val kb = kb!!
        for (l in kb.lines(limit = 100_000)) assertEquals(l.moves.size + 1, l.positions().size)
        for (t in kb.traps(limit = 100_000)) {
            val p = Fen.parse(t.setupFen, strict = false)
            assertTrue("trap ${t.id}", p.isLegal(t.bait))
            assertTrue("trap ${t.id}", Fen.parse(t.baitFen, strict = false).isLegal(t.refutation))
        }
        var offset = 0
        while (true) {
            val page = kb.puzzles(limit = 500, offset = offset)
            if (page.isEmpty()) break
            for (pz in page) {
                val pos = Fen.parse(pz.fen, strict = false)
                for (m in pz.solution) { assertTrue("puzzle ${pz.id}", pos.isLegal(m)); pos.makeMove(m) }
            }
            offset += page.size
        }
        assertEquals(kb.puzzleCount(), offset)
        for (e in kb.endgames()) {
            val pos = Fen.parse(e.fen, strict = false)
            for (m in e.pv) { assertTrue("endgame ${e.id}", pos.isLegal(m)); pos.makeMove(m) }
        }
        assertTrue(kb.endgameCategories().isNotEmpty())
        val games = kb.games(limit = 50)
        assertEquals(50, games.size)
        for (g in games) {
            val full = kb.game(g.id)!!
            val pos = Fen.parse(full.startFen, strict = false)
            for (m in full.moves) { assertTrue("game ${g.id}", pos.isLegal(m)); pos.makeMove(m) }
        }
    }

    @Test fun videoCourseLessons() {
        val kb = kb!!
        assertTrue(kb.hasCourses)
        val lessons = kb.courseLessons()
        assertEquals(48, lessons.size)
        assertEquals(lessons.sortedBy { it.seq }.map { it.id }, lessons.map { it.id })
        assertTrue(lessons.all { it.notes.isNotBlank() && it.chapter.isNotBlank() })
        assertEquals(setOf("22", "22.2", "22.3"), lessons.filter { it.videoKey.startsWith("22") }.map { it.videoKey }.toSet())
        assertEquals(47, lessons.count { it.variationCount > 0 })
        val c08 = kb.courseLesson("C08")!!
        val c08Vars = kb.courseVariations("C08")
        assertEquals(c08.variationCount, c08Vars.size)
        assertTrue(c08Vars.any { it.line.moves.size >= 31 && it.branchPly > 0 && it.verification == "video" })
        val allVars = kb.allCourseVariations()
        assertEquals(655, allVars.size)
        assertEquals(655, lessons.sumOf { it.variationCount })
        assertTrue("全部课程变化应经视频逐帧核验", allVars.all { it.verification == "video" })
        assertTrue("全部课程变化应从初始局面起完整展开", allVars.all { it.line.startFen == Position.START_FEN && it.line.moves.isNotEmpty() })
        assertTrue(allVars.maxOf { it.line.moves.size } >= 42)
        for (v in allVars) {
            val pos = Fen.parse(v.line.startFen, strict = false)
            for (m in v.line.moves) { assertTrue(v.id, pos.isLegal(m)); pos.makeMove(m) }
        }
        // 中炮首着后局面应能命中大量课程变化
        val afterCannon = Position.startpos().also { it.makeMove(com.yijie.xiangqi.core.Move.parse("h2e2")) }
        val hits = kb.courseMatchesAt(afterCannon.canonicalKey)
        assertTrue("炮二平五后应命中课程变化", hits.size >= 50)
        assertEquals(null, kb.courseLesson("C99"))
    }

    @Test fun onboardingTrapsArePresentAndLegal() {
        val kb = kb!!
        // 3 秒破冰三档预设飞刀：业3~4(ID=170)、业5~6(ID=41)、业7+(ID=34)
        for ((id, minUserMoves) in listOf(170L to 2, 41L to 2, 34L to 4)) {
            val trap = kb.trap(id)
            assertNotNull("破冰飞刀 ID=$id 必须存在于知识库", trap)
            val lines = trap!!.lines()
            val pos = Fen.parse(lines.startFen, strict = false)
            var userMoves = 0
            for ((idx, m) in lines.main.withIndex()) {
                assertTrue("破冰飞刀 ID=$id 第 $idx 步 ${m.uci} 必须合法", pos.isLegal(m))
                if (idx > lines.baitIndex && pos.sideToMove == trap.trapper) userMoves++
                pos.makeMove(m)
            }
            assertTrue("破冰飞刀 ID=$id 应包含至少 $minUserMoves 步用户反杀（实为 $userMoves）", userMoves >= minUserMoves)
        }
    }

    @Test fun positionLookupHitsTrapAndCourseInNormalAndMirroredOrientations() {
        val kb = kb!!
        val trap170 = kb.trap(170L)!!
        val setupPos = Fen.parse(trap170.setupFen, strict = false)
        val baitPos = Fen.parse(trap170.baitFen, strict = false)

        // 1. 正常朝向命中 ON_SETUP 与 AFTER_BAIT
        val setupRes = kb.lookupPosition(setupPos)
        val setupHit = setupRes.traps.firstOrNull { it.trap.id == 170L && it.stage == TrapHitStage.ON_SETUP }
        assertNotNull("原始设伏盘面应命中 ID=170", setupHit)
        assertTrue(setupPos.isLegal(setupHit!!.bait))

        val baitRes = kb.lookupPosition(baitPos)
        val baitHit = baitRes.traps.firstOrNull { it.trap.id == 170L && it.stage == TrapHitStage.AFTER_BAIT }
        assertNotNull("原始诱着盘面应命中 ID=170", baitHit)
        assertTrue(baitPos.isLegal(baitHit!!.refutation))

        // 2. 左右镜像朝向同样 O(1) 命中，且反镜像后的破招合法
        val mirroredBait = baitPos.mirrored()
        val mirrorRes = kb.lookupPosition(mirroredBait)
        val mirrorHit = mirrorRes.traps.firstOrNull { it.trap.id == 170L && it.stage == TrapHitStage.AFTER_BAIT }
        assertNotNull("左右镜像盘面也必须命中 ID=170", mirrorHit)
        assertTrue("反镜像后的破招 ${mirrorHit!!.refutation.uci} 必须合法", mirroredBait.isLegal(mirrorHit.refutation))

        // 3. 镜像开局（炮八平五 b2e2，而非炮二平五 h2e2）应同样命中 48 讲课程与开局库
        val leftCannon = Position.startpos().also { it.makeMove(com.yijie.xiangqi.core.Move.parse("b2e2")) }
        val courseLookup = kb.lookupPosition(leftCannon)
        assertTrue("左中炮（镜像朝向）也应命中 48 讲课程", courseLookup.courses.isNotEmpty())
        courseLookup.courses.take(5).forEach { c ->
            c.actualNextMove?.let { m -> assertTrue("反镜像课程推荐招 ${m.uci} 必须合法", leftCannon.isLegal(m)) }
        }
    }

    @Test fun guogongAndShijiaoBasicLinesAndSystemBlurbsAreCorrect() {
        val kb = kb!!
        val c03Vars = kb.courseVariations("C03")
        val guogongVar = c03Vars.firstOrNull { it.title == "过宫炮基本形" }
        val shijiaoVar = c03Vars.firstOrNull { it.title == "仕角炮基本形" }
        assertNotNull("C03 必须存在过宫炮基本形", guogongVar)
        assertNotNull("C03 必须存在仕角炮基本形", shijiaoVar)

        // FB-001: 过宫炮 = 炮二平六 (h2d2 / guogong)；仕角炮 = 炮二平四 (h2f2 / shijiao)
        assertEquals("guogong", guogongVar!!.line.systemId)
        assertEquals(listOf("h2d2"), guogongVar.line.moves.map { it.uci })
        assertEquals(listOf("炮二平六"), guogongVar.line.chinese)

        assertEquals("shijiao", shijiaoVar!!.line.systemId)
        assertEquals(listOf("h2f2"), shijiaoVar.line.moves.map { it.uci })
        assertEquals(listOf("炮二平四"), shijiaoVar.line.chinese)

        // 局面反查 course_pos 与走法完全对齐
        val afterGuogong = Position.startpos().also { it.makeMove(com.yijie.xiangqi.core.Move.parse("h2d2")) }
        val guogongHits = kb.courseMatchesAt(afterGuogong.canonicalKey).map { it.varId }.toSet()
        assertTrue("炮二平六后必须命中 HDQ-C03-01", "HDQ-C03-01" in guogongHits)
        assertFalse("炮二平六后不得误命中 HDQ-C03-02", "HDQ-C03-02" in guogongHits)

        val afterShijiao = Position.startpos().also { it.makeMove(com.yijie.xiangqi.core.Move.parse("h2f2")) }
        val shijiaoHits = kb.courseMatchesAt(afterShijiao.canonicalKey).map { it.varId }.toSet()
        assertTrue("炮二平四后必须命中 HDQ-C03-02", "HDQ-C03-02" in shijiaoHits)
        assertFalse("炮二平四后不得误命中 HDQ-C03-01", "HDQ-C03-01" in shijiaoHits)

        // systems.shijiao 简介不得含“炮八进四”笔误
        val shijiaoSys = kb.systems().firstOrNull { it.id == "shijiao" }
        assertNotNull("systems.shijiao 必须存在", shijiaoSys)
        assertFalse("仕角炮简介不得包含错误着法 炮八进四", shijiaoSys!!.blurb.contains("炮八进四"))
        assertTrue("仕角炮简介应写明炮二平四", shijiaoSys.blurb.contains("炮二平四"))
    }

    @Test fun cycle3cFullCourseBackfillGate() {
        val kb = kb!!
        // 1. Schema 与构建时间戳门禁 + 非课程表零改动门禁
        assertEquals(1, kb.meta.schemaVersion)
        val builtAt = kb.meta.builtAt
        assertNotNull("meta.built_at 必须非空", builtAt)
        assertTrue("meta.built_at 应已刷新: $builtAt", builtAt!! >= "2026-12-29")

        val stats = kb.stats()
        assertEquals(27_659, stats.positions)
        assertEquals(29_218, stats.edges)
        assertEquals(321, stats.traps)
        assertEquals(1_183, stats.puzzles)
        assertEquals(400, stats.endgames)
        assertEquals(2_400, stats.games)
        assertEquals(1_595, stats.lines)
        assertEquals(8, kb.systems().size)
        assertEquals(48, kb.courseLessons().size)

        // 2. 全量 655 变例 × 11,178 步逐着精讲、性质标签与原话完整性 + 零裸 Markdown + 零脏词
        val allVars = kb.allCourseVariations()
        assertEquals(655, allVars.size)
        val dirtyWords = listOf("视角炮", "反攻马", "足邻居", "两桶水", "窝心帽", "逐帧核验")
        val validNaturePrefixes = listOf("✅", "⚔", "⚖", "🧭", "⚠", "❌")
        var totalMoves = 0
        var voiceCount = 0
        var basisCount = 0

        for (v in allVars) {
            val moves = v.line.moves
            val comments = v.line.comments
            assertEquals("${v.id} comments 长度必须等于着法步数", moves.size, comments.size)
            totalMoves += moves.size

            val quote = v.quote.orEmpty()
            val expl = v.explanation.orEmpty()
            assertTrue("${v.id} quote 必须非空", quote.isNotBlank())
            assertTrue("${v.id} explanation 必须非空", expl.isNotBlank())
            assertTrue("${v.id} explanation 必须带规范性质色标: $expl", validNaturePrefixes.any { expl.startsWith(it) })
            assertFalse("${v.id} quote 不得含裸 Markdown", "**" in quote || "`" in quote)
            assertFalse("${v.id} explanation 不得含裸 Markdown", "**" in expl || "`" in expl)
            for (dw in dirtyWords) {
                assertFalse("${v.id} quote 不得含脏词 $dw", dw in quote)
                assertFalse("${v.id} explanation 不得含脏词 $dw", dw in expl)
            }

            for ((idx, raw) in comments.withIndex()) {
                assertFalse("${v.id} 第 ${idx + 1} 步逐着文案不得为空", raw.isNullOrBlank())
                val text = raw!!
                assertFalse("${v.id} 第 ${idx + 1} 步不得含裸 Markdown", "**" in text || "`" in text)
                for (dw in dirtyWords) {
                    assertFalse("${v.id} 第 ${idx + 1} 步不得含脏词 $dw", dw in text)
                }
                val parsed = CourseStepNote.parse(text)
                assertNotNull("${v.id} 第 ${idx + 1} 步必须通过 CourseStepNote 解析", parsed)
                assertTrue("${v.id} 第 ${idx + 1} 步 summary 必须非空", parsed!!.summary.isNotBlank())
                when (parsed.source) {
                    StepNoteSource.ORIGINAL_VOICE -> voiceCount++
                    StepNoteSource.OPENING_BASIS -> basisCount++
                    StepNoteSource.PLAIN -> error("${v.id} 第 ${idx + 1} 步缺失 [原声]/[基础] 标记")
                }
            }
        }
        assertEquals(11_178, totalMoves)
        assertEquals(totalMoves, voiceCount + basisCount)
        assertTrue("原声精讲应占主体（实为 $voiceCount）", voiceCount >= 8_000)

        // 3. C02 原理讲三大原则已回灌且无裸 Markdown 表格或反引号
        val c02 = kb.courseLesson("C02")!!
        assertEquals(0, c02.variationCount)
        assertTrue("C02 应包含原则一", c02.notes.contains("快速出动大子"))
        assertTrue("C02 应包含原则二", c02.notes.contains("占据有利地形"))
        assertTrue("C02 应包含原则三", c02.notes.contains("活通子力"))
        assertFalse("C02 讲义不得含裸 Markdown 竖线表格", c02.notes.contains("|---"))
        assertFalse("C02 讲义不得含裸反引号", c02.notes.contains("`"))
    }

    @Test fun cycle4aCourseSeriesCatalogAndCompleteFormQuery() {
        val kb = kb!!
        val allSeries = CourseSeriesCatalog.all
        assertEquals(2, allSeries.size)
        val hdq = CourseSeriesCatalog.byId(CourseSeriesCatalog.HDQ_BUJU_ID)!!
        val dajing = CourseSeriesCatalog.byId(CourseSeriesCatalog.DAJING_ID)!!
        assertEquals(CourseSeriesStatus.AVAILABLE, hdq.status)
        assertEquals("黄丹青", hdq.lecturer)
        assertEquals("布局一点通", hdq.dbCourseKey)
        assertEquals(CourseSeriesStatus.COMING_SOON, dajing.status)
        assertEquals("大境象棋", dajing.lecturer)
        assertEquals(null, dajing.dbCourseKey)
        assertTrue(dajing.plannedTopics.isNotEmpty())

        // 完全体核验：按 dbCourseKey 查询不漏 1 讲、不漏 1 变、不漏 1 步
        val lessons = kb.courseLessons(hdq.dbCourseKey)
        val vars = kb.courseVariationsByCourse(hdq.dbCourseKey!!)
        assertEquals(48, lessons.size)
        assertEquals("C02", lessons.first().id)
        assertEquals(655, vars.size)
        assertEquals(11_178, vars.sumOf { it.line.moves.size })
        assertEquals(12, vars.count { it.lessonId == "C08" })
        assertEquals(14, vars.count { it.lessonId == "C09" })
    }

    @Test fun cycle4cDualSourceStepQualityAuditGate() {
        val kb = kb!!
        // 1. built_at 已刷新至 Cycle 4C 审计构建日期，且非课程表行数零变化
        val builtAt = kb.meta.builtAt
        assertNotNull(builtAt)
        assertTrue("meta.built_at 应已刷新至 Cycle 4C: $builtAt", builtAt!! >= "2026-12-31")
        val stats = kb.stats()
        assertEquals(27_659, stats.positions)
        assertEquals(29_218, stats.edges)
        assertEquals(321, stats.traps)
        assertEquals(1_183, stats.puzzles)
        assertEquals(400, stats.endgames)
        assertEquals(2_400, stats.games)
        assertEquals(1_595, stats.lines)

        // 2. 全部 655 变例 / 11,178 步 100% 携带 6 档单步 StepQuality
        val allVars = kb.allCourseVariations()
        assertEquals(655, allVars.size)
        var totalPlies = 0
        var taggedPlies = 0
        var warningPlies = 0
        for (v in allVars) {
            for ((idx, raw) in v.line.comments.withIndex()) {
                totalPlies++
                val note = CourseStepNote.parse(raw)
                assertNotNull("${v.id} ply ${idx + 1} 必须可解析", note)
                assertNotNull("${v.id} ply ${idx + 1} 必须含单步 StepQuality", note!!.quality)
                taggedPlies++
                if (note.quality!!.isWarning) warningPlies++
            }
        }
        assertEquals(11_178, totalPlies)
        assertEquals(11_178, taggedPlies)
        assertTrue("全库警示步应覆盖全部反例与引擎兜底（实为 $warningPlies）", warningPlies >= 600)

        // 3. 标杆案 HDQ-C08-10（红贪打中卒陷阱 / 黑现代好棋）精准执方定性
        val varsById = allVars.associateBy { it.id }
        fun stepQualityAt(varId: String, ply1Based: Int): StepQuality {
            val v = varsById[varId] ?: error("缺少变例 $varId")
            return CourseStepNote.parse(v.line.comments[ply1Based - 1])?.quality
                ?: error("$varId 第 $ply1Based 步缺少 StepQuality")
        }

        val c08_10 = varsById.getValue("HDQ-C08-10")
        val expl = c08_10.explanation.orEmpty()
        assertTrue("HDQ-C08-10 变例头必须反映红陷阱/黑好棋双面定性: $expl", expl.contains("红") && expl.contains("黑") && expl.contains("/"))
        assertEquals("HDQ-C08-10 第23步红炮五进三必须标为 ❌", StepQuality.MISTAKE, stepQualityAt("HDQ-C08-10", 23))
        for (blackIdx in listOf(21, 23, 25, 27, 29)) {
            val q = CourseStepNote.parse(c08_10.line.comments[blackIdx])!!.quality!!
            assertFalse("HDQ-C08-10 第${blackIdx + 1}步黑方反击正着不得标为警示，实为 $q", q.isWarning)
        }

        // 4. 审计精度回归门禁：锁定典型正着/好棋零误杀 + 典型真陷阱精准标警
        assertEquals("HDQ-C06-12 第6步黑车9进1（避开误区正着）必须为 ✅", StepQuality.GOOD, stepQualityAt("HDQ-C06-12", 6))
        assertEquals("HDQ-C08-08 第25步红兵五平六（流行强攻变）必须为 ⚔️", StepQuality.SHARP, stepQualityAt("HDQ-C08-08", 25))
        assertFalse("HDQ-C18-05 第25步红炮五平四（妙手拆中炮且+184大优）不得标为警示", stepQualityAt("HDQ-C18-05", 25).isWarning)
        assertEquals("HDQ-C24-16 第19步红炮五平四（第10回合正解）必须为 ✅", StepQuality.GOOD, stepQualityAt("HDQ-C24-16", 19))
        assertFalse("HDQ-C46-05 第15步红兵一进一（妙手送边兵诱黑中计）不得标为警示", stepQualityAt("HDQ-C46-05", 15).isWarning)
        assertTrue("HDQ-C08-03 第19步红兵三进一（贪吃七卒中计）必须标为警示", stepQualityAt("HDQ-C08-03", 19).isWarning)
        assertTrue("HDQ-C08-03 第21步红马三进五（忽视三路线牵制）必须标为警示", stepQualityAt("HDQ-C08-03", 21).isWarning)

        // 5. 变例总标头零失真门禁：严禁对「不当/误区/反证/更亏」子段错误冠以 ✅
        val distortedHeaderRegex = Regex("✅[^/]*(不当|误区|反证|更亏)")
        val distortedHeaders = allVars.filter { v ->
            val head = v.explanation.orEmpty().substringBefore("｜")
            distortedHeaderRegex.containsMatchIn(head)
        }
        assertTrue(
            "全库不得存在 ✅+(不当|误区|反证|更亏) 失真变例头，发现 ${distortedHeaders.size} 条: " +
                distortedHeaders.take(5).map { "${it.id}: ${it.explanation?.substringBefore("｜")}" },
            distortedHeaders.isEmpty(),
        )

        // 6. 全库 47 讲共享前缀边 StepQuality 一致性门禁：同一讲同一前缀着法绝不同时出现警示与非警示
        val edgeQualities = LinkedHashMap<String, MutableSet<Boolean>>()
        for (v in allVars) {
            val pref = StringBuilder("${v.lessonId}:${v.line.startFen}:")
            for ((idx, mv) in v.line.moves.withIndex()) {
                pref.append(mv.uci).append(' ')
                val q = CourseStepNote.parse(v.line.comments[idx])!!.quality!!
                edgeQualities.getOrPut(pref.toString()) { LinkedHashSet() } += q.isWarning
            }
        }
        val conflicts = edgeQualities.filterValues { it.size > 1 }
        assertTrue("共享前缀边不得存在警示/非警示定性冲突，发现 ${conflicts.size} 处: ${conflicts.keys.take(5)}", conflicts.isEmpty())
    }
}
