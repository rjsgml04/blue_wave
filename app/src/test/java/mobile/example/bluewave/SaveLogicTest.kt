package mobile.example.bluewave

import mobile.example.bluewave.game.data.BattleOutcome
import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.DailyData
import mobile.example.bluewave.game.data.Grade
import mobile.example.bluewave.game.data.Merchant
import mobile.example.bluewave.game.data.PlayerData
import mobile.example.bluewave.game.data.PullResult
import mobile.example.bluewave.game.data.Trash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

// 저장, 뽑기, 하루 초기화, 승패 판정처럼 틀리면 재화나 기록이 어긋나는 로직
class SaveLogicTest {

    private val playerStore = MemoryPrefs()
    private val dailyStore = MemoryPrefs()
    private var wall = 1_000_000_000L
    private var up = 5_000L
    private var date = "20261205"
    private var hour = 13

    @Before
    fun setUp() {
        PlayerData.init(playerStore, { wall }, { up })
        DailyData.init(dailyStore, { date }, { hour })
    }

    private fun pass(seconds: Int) {
        wall += seconds * 1000L
        up += seconds * 1000L
    }

    private val turtle = Characters.byId("turtle")!!

    @Test
    fun 뽑기는_희귀_영웅_전설이_정한_확률로_나온다() {
        val random = Random(7)
        val n = 100_000
        val counts = List(n) { Characters.rollGacha(random) }.groupingBy { it.grade }.eachCount()
        assertEquals(0.70, counts.getValue(Grade.RARE) / n.toDouble(), 0.01)
        assertEquals(0.22, counts.getValue(Grade.HERO) / n.toDouble(), 0.01)
        assertEquals(0.08, counts.getValue(Grade.LEGEND) / n.toDouble(), 0.01)
    }

    @Test
    fun 처음_뽑으면_해금되고_다시_나오면_레벨이_오른다() {
        val results = PlayerData.gacha(500, List(3) { turtle }) { false }!!
        assertEquals(listOf(PullResult.Kind.NEW, PullResult.Kind.LEVEL_UP, PullResult.Kind.LEVEL_UP), results.map { it.kind })
        assertEquals(3, PlayerData.levelOf(turtle.id))
        assertTrue(PlayerData.isOwned(turtle.id))
    }

    @Test
    fun 최대_레벨에서_또_나오면_산호를_받는다() {
        playerStore.edit().putInt("level_${turtle.id}", PlayerData.MAX_LEVEL).apply()
        val coral = PlayerData.amount(Currency.CORAL)
        val result = PlayerData.gacha(100, listOf(turtle)) { true }!!.single()
        assertEquals(PullResult.Kind.CORAL, result.kind)
        assertEquals(coral + PlayerData.maxLevelCoral(Grade.RARE), PlayerData.amount(Currency.CORAL))
        assertEquals(PlayerData.MAX_LEVEL, PlayerData.levelOf(turtle.id))
    }

    @Test
    fun 뽑기는_편지를_먼저_쓰고_모자라면_진주를_쓰며_둘_다_모자라면_아무것도_바뀌지_않는다() {
        val pearl = PlayerData.amount(Currency.PEARL)
        PlayerData.gacha(100, listOf(turtle)) { true }
        assertEquals(PlayerData.START_BOTTLE - 1, PlayerData.amount(Currency.BOTTLE))
        assertEquals(pearl, PlayerData.amount(Currency.PEARL))

        PlayerData.spend(Currency.BOTTLE, PlayerData.amount(Currency.BOTTLE))
        PlayerData.spend(Currency.PEARL, PlayerData.amount(Currency.PEARL))
        val level = PlayerData.levelOf(turtle.id)
        assertNull(PlayerData.gacha(100, listOf(turtle)) { true })
        assertEquals(level, PlayerData.levelOf(turtle.id))
    }

    @Test
    fun 강화는_산호를_쓰고_저장된_값은_다시_불러와도_같다() {
        val coral = PlayerData.amount(Currency.CORAL)
        assertTrue(PlayerData.upgrade(turtle.id))
        PlayerData.init(playerStore, { wall }, { up })
        assertEquals(2, PlayerData.levelOf(turtle.id))
        assertEquals(coral - PlayerData.upgradeCost(1), PlayerData.amount(Currency.CORAL))
    }

    @Test
    fun 행동력은_시간이_지나면_차고_시계를_앞으로_돌리면_차지_않는다() {
        assertTrue(PlayerData.spendStamina(PlayerData.STAMINA_MAX))
        wall += 3_600_000L   // 기기 시계만 한 시간 앞으로
        assertEquals(0, PlayerData.stamina())
        wall -= 3_600_000L
        pass(PlayerData.STAMINA_SECONDS * 2)
        assertEquals(2, PlayerData.stamina())
    }

    @Test
    fun 일지는_하루에_한_번이고_날짜를_되돌려도_다시_받지_못한다() {
        assertTrue(DailyData.claimJournal() != null)
        assertNull(DailyData.claimJournal())
        date = "20261206"
        assertTrue(DailyData.claimJournal() != null)
        date = "20261205"
        assertNull(DailyData.claimJournal())
    }

    @Test
    fun 레이드_도전_횟수는_날짜가_앞으로_갈_때만_초기화된다() {
        repeat(DailyData.RAID_FREE_TRIES) { assertTrue(DailyData.useRaidTry()) }
        date = "20261201"
        assertFalse(DailyData.useRaidTry())
        date = "20261206"
        assertEquals(DailyData.RAID_FREE_TRIES, DailyData.raidTriesLeft())
    }

    @Test
    fun 문어_교환은_상인이_와_있는_시간에만_된다() {
        DailyData.init(dailyStore, { date }, { hour }, shopAlwaysOpen = false)
        DailyData.finishSort(0, mapOf(Trash.PLASTIC to 20))
        val trade = DailyData.TRADES.first { it.merchant == Merchant.NORMAL && Trash.PLASTIC in it.cost }
        hour = 16
        assertFalse(DailyData.exchange(trade))
        assertEquals(20, DailyData.material(Trash.PLASTIC))
        hour = 15
        assertTrue(DailyData.exchange(trade))
        assertEquals(10, DailyData.material(Trash.PLASTIC))
    }

    @Test
    fun 항상_열림이면_시간과_상관없이_두_상인_모두_거래할_수_있다() {
        DailyData.init(dailyStore, { date }, { hour }, shopAlwaysOpen = true)
        hour = 3
        assertTrue(Merchant.entries.all { DailyData.isOpen(it) })
        DailyData.finishSort(0, mapOf(Trash.METAL to 25))
        for (m in Merchant.entries) assertTrue(DailyData.exchange(DailyData.TRADES.first { it.merchant == m && it.cost.keys == setOf(Trash.METAL) }))
    }

    @Test
    fun 양쪽이_동시에_무너지면_승리다() {
        assertEquals(BattleOutcome.ONGOING, BattleOutcome.judge(1, 1))
        assertEquals(BattleOutcome.WIN, BattleOutcome.judge(0, 0))
        assertEquals(BattleOutcome.WIN, BattleOutcome.judge(10, -5))
        assertEquals(BattleOutcome.LOSE, BattleOutcome.judge(0, 10))
    }
}
