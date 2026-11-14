package mobile.example.bluewave

import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.DailyData
import mobile.example.bluewave.game.data.Enemies
import mobile.example.bluewave.game.data.Merchant
import mobile.example.bluewave.game.data.Pose
import mobile.example.bluewave.game.data.Stages
import mobile.example.bluewave.game.data.UnitStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 데이터가 어긋나면(필수 포즈 누락, 없는 스테이지 참조 등) 전투 중 죽기 전에 여기서 먼저 걸린다.
class GameDataTest {

    @Test
    fun 수호자_id는_겹치지_않고_필수_포즈가_있다() {
        assertEquals(Characters.all.size, Characters.all.map { it.id }.toSet().size)
        for (c in Characters.all) {
            for (pose in listOf(Pose.IDLE, Pose.MOVE)) {
                assertTrue("${c.id}에 $pose 그림이 없다", c.frames[pose].orEmpty().isNotEmpty())
            }
            assertTrue("${c.id} 능력치", c.stats.maxHp > 0 && c.stats.attackInterval > 0f && c.stats.range > 0f)
            assertTrue("${c.id} 소환 값", c.summonCost > 0 && c.summonCooldown > 0f)
        }
    }

    @Test
    fun 수호자_해금_방식은_하나이고_구출_스테이지가_실제로_있다() {
        for (c in Characters.all) {
            assertTrue("${c.id}: 스테이지 구출과 뽑기는 함께 쓸 수 없다", !(c.gacha && c.unlockStage != null))
            c.unlockStage?.let { assertNotNull("${c.id}가 없는 스테이지 $it 를 가리킨다", Stages.byId(it)) }
        }
        assertTrue("뽑기 풀이 비면 뽑기가 죽는다", Characters.gachaPool.isNotEmpty())
    }

    @Test
    fun 적_id는_겹치지_않고_필수_포즈가_있다() {
        assertEquals(Enemies.all.size, Enemies.all.map { it.id }.toSet().size)
        for (e in Enemies.all) {
            for (pose in listOf(Pose.IDLE, Pose.MOVE)) {
                assertTrue("${e.id}에 $pose 그림이 없다", e.frames[pose].orEmpty().isNotEmpty())
            }
            assertTrue("${e.id} 능력치", e.stats.maxHp > 0 && e.stats.attackInterval > 0f && e.drawHeight > 0f)
            if (e.mortar) assertTrue("${e.id}: 박격포는 사거리가 있어야 한다", e.stats.range > 0f)
        }
    }

    @Test
    fun 스테이지는_id가_겹치지_않고_선행_스테이지가_있다() {
        assertEquals(Stages.all.size, Stages.all.map { it.id }.toSet().size)
        for (s in Stages.all) {
            s.requires?.let {
                assertNotNull("${s.id}의 선행 $it 가 없다", Stages.byId(it))
                assertTrue("${s.id}가 자기 자신을 요구한다", it != s.id)
            }
            assertTrue("${s.id} 성 체력", s.enemyCastleHp > 0)
            assertTrue("${s.id}에 적 등장 규칙이 없다", s.spawns.isNotEmpty())
            for (sp in s.spawns) {
                assertTrue("${s.id} 등장 간격", sp.interval > 0f && sp.firstDelay >= 0f && sp.statScale > 0f)
            }
        }
    }

    @Test
    fun 선행_스테이지를_따라가면_처음_스테이지에_닿는다() {
        for (s in Stages.all) {
            var cur = s
            var steps = 0
            while (cur.requires != null) {
                cur = Stages.byId(cur.requires!!)!!
                assertTrue("${s.id}: 선행 스테이지가 순환한다", ++steps <= Stages.all.size)
            }
        }
    }

    @Test
    fun 문어_교환은_id가_겹치지_않고_해적이_더_후하다() {
        val trades = DailyData.TRADES
        assertEquals(trades.size, trades.map { it.id }.toSet().size)
        for (t in trades) {
            assertTrue("${t.id} 한도", t.limit > 0)
            assertTrue("${t.id} 재료", t.cost.isNotEmpty() && t.cost.values.all { it > 0 })
            assertTrue("${t.id} 보상", t.reward.shards + t.reward.pearl + t.reward.bottle > 0)
        }
        val bestNormal = trades.filter { it.merchant == Merchant.NORMAL }.maxOf { it.reward.shards }
        val bestPirate = trades.filter { it.merchant == Merchant.PIRATE }.maxOf { it.reward.shards }
        assertTrue("해적 문어의 정화 조각 보상이 더 커야 한다", bestPirate > bestNormal)
    }

    @Test
    fun 능력치_배율은_체력과_공격만_바꾼다() {
        val s = UnitStats(maxHp = 100, attack = 10, range = 120f, speed = 50f, attackInterval = 2f, attackHits = 2, lastHitPush = 100f)
        val same = s.scaled(1f)
        assertEquals(100, same.maxHp)
        assertEquals(10, same.attack)
        val up = s.scaled(1.55f)
        assertEquals(155, up.maxHp)
        assertEquals(16, up.attack)
        assertEquals(120f, up.range, 0f)
        assertEquals(50f, up.speed, 0f)
        assertEquals(2, up.attackHits)
        assertEquals(100f, up.lastHitPush, 0f)
    }
}
