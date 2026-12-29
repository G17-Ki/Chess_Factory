package com.yijie.xiangqi.training

import com.yijie.xiangqi.training.explain.CourseNotesAnchor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gate 7 · `CourseNotesAnchor` 零跨分支幻觉单测（对应 SPEC-FB002 §4.2 第 7 条）：
 * 使用真实 `course_lessons.notes` 原文验证：
 * 1. HDQ-C08-01 第 10 步 `炮8平9` 精准命中含 `"炮 9 平 7"` 的讲义块；第 6 步 `卒7进1` 绝不误配黑方反击分支；
 * 2. HDQ-C23-01 第 9 步 `兵三进一` 精准命中含 `"两头蛇"` 的讲义块；第 12 步 `车1平4` 绝不误配五八炮打中卒兄弟分支；
 * 3. HDQ-C34-04 第 9 步 `车二平六` 精准命中含 `"打底士陷阱"` 的讲义块；
 * 4. 自动跳过代码块与管道表行，同一讲义块在单条变例内至多锚定 1 次。
 */
class CourseNotesAnchorTest {

    private val c08Notes = """
## 平炮兑车的共同基础

黑炮 8 平 9，红车二平三，黑炮 9 退 1。黑方准备炮 9 平 7 打车，以减轻七路马压力，并从红方三路线组织反击。

- 红方体系｜主要特点｜黑方共同任务
- 五九炮｜左翼车炮展开，容易各攻一侧｜以马 7 进 8、卒 7 进 1对抗

## 急进中兵

形成次序：

```text
红兵五进一
黑炮9平7
红车三平四
黑士4进5
红兵五进一
```

### 黑方分支

- **卒 7 进 1**：以对攻制进攻。
  - 红方若贪吃卒，黑方可借马 7 进 8、退马蹬车及炮车配合，使红方三路线暴露。
""".trimIndent()

    private val c23Notes = """
## 五八炮主线

基本次序：

```text
炮二平五 马2进3
马二进三 炮8平6
车一平二 马8进7
兵七进一 卒7进1
炮八进四
```

红方先挺七兵，既活通己方马路，也限制黑方三路马。黑方若不挺 7 卒，红方可再兵三进一形成两头蛇，配合马三进四和炮五平四，使黑方双马受制。因此黑方通常选择互挺一兵，红方再以炮八进四形成五八炮。

### 五八炮打中卒与黑方出车

黑方补士或补象后，红方打中卒，黑马换炮，红方再打掉形成空心炮。黑方象 3 进 5形成弹子炮防御，红方马八进七，黑方主要有两种出车：

- **车 1 平 4**：红方关键是兵五进一，既防止黑车抓双马，又稳住中炮，并可在必要时马三进五连环。
- **车 1 平 3**：课程认为更灵活，准备卒 3 进 1从三路线出车，兼顾攻击红方七路马和抓中炮。
""".trimIndent()

    private val c34Notes = """
## 黑挺 7 卒

炮二平六、卒 7 进 1、马二进三、马 8 进 7、车一平二、车 9 平 8。红方通常车二进四巡河车，以兑兵活马导入阵地战；卒林车缺少中炮配合，黑方反而可再挺 3 卒形成两头蛇。

黑炮 8 平 9后，红方两个平车方向意义不同：

- **车二平六**：黑方炮 2 平 6设置打底士陷阱。红方若炮六进七贪士，黑方补士、退炮、进车连续利用，红炮可能陷入。
- **车二平四**：课程推荐，控制七路马出路。
""".trimIndent()

    @Test fun c08AnchorsPly10AndRejectsCrossBranchPly6PawnPush() {
        val moves = "炮二平五 马8进7 马二进三 车9平8 车一平二 卒7进1 车二进六 马2进3 兵七进一 炮8平9 车二平三 炮9退1 兵五进一 炮9平7 车三平四 士4进5 车四进二 炮2退1".split(' ')
        val anchored = CourseNotesAnchor.anchor(c08Notes, moves, branchPly = 0)

        val ply10 = anchored[10]
        assertNotNull("HDQ-C08-01 第 10 步炮8平9必须命中讲义", ply10)
        assertTrue("第 10 步讲义必须含「炮 9 平 7」: ${ply10!!.text}", "炮 9 平 7" in ply10.text)

        val ply6 = anchored[6]
        assertNull("第 6 步卒7进1绝不可误配黑方急进中兵反击分支: $ply6", ply6)

        // 同一讲义块最多锚定 1 次，且不命中代码块与管道表行
        assertTrue("所有锚定讲义文本唯一", anchored.values.map { it.text }.distinct().size == anchored.size)
        assertTrue("绝不抓取管道表行", anchored.values.none { '｜' in it.text || '|' in it.text })
    }

    @Test fun c23AnchorsPly9SnakeAndRejectsSiblingBranchPly12Rook() {
        val moves = "炮二平五 马2进3 马二进三 炮8平6 车一平二 马8进7 兵七进一 象3进5 兵三进一 士4进5 马三进四 车1平4 马八进七".split(' ')
        val anchored = CourseNotesAnchor.anchor(c23Notes, moves, branchPly = 0)

        val ply9 = anchored[9]
        assertNotNull("HDQ-C23-01 第 9 步兵三进一必须命中讲义", ply9)
        assertTrue("第 9 步讲义必须含「两头蛇」: ${ply9!!.text}", "两头蛇" in ply9.text)

        val ply12 = anchored[12]
        assertNull("第 12 步车1平4绝不可误配五八炮打中卒兄弟分支: $ply12", ply12)
    }

    @Test fun c34AnchorsPly9BottomAdvisorTrap() {
        val moves = "炮二平六 卒7进1 马二进三 马8进7 车一平二 车9平8 车二进四 炮8平9 车二平六 炮2平6 炮六进七 士6进5 炮六平八 车1平2".split(' ')
        val anchored = CourseNotesAnchor.anchor(c34Notes, moves, branchPly = 9)

        val ply9 = anchored[9]
        assertNotNull("HDQ-C34-04 第 9 步车二平六必须命中讲义", ply9)
        assertTrue("第 9 步讲义必须含「打底士陷阱」: ${ply9!!.text}", "打底士陷阱" in ply9.text)
        assertFalse("同一讲义块不应重复锚定到第 10 步", anchored[10]?.text == ply9.text)
    }
}
