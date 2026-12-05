package mobile.example.bluewave.game.data

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

// 쓰레기 종류. 분류 게임에서 올바르게 넣은 만큼 재료로 쌓이고, 문어 상인에게 가져간다.
enum class Trash(val label: String) {
    PLASTIC("플라스틱"),
    METAL("금속"),
    GLASS("유리"),
    OIL("기름")
}

// 보상 한 건. 정화 조각이 기본이고 진주와 유리병 편지도 줄 수 있다.
data class Reward(val shards: Int = 0, val pearl: Int = 0, val bottle: Int = 0) {
    fun give() = PlayerData.receive(shards, pearl, bottle)
}

// ───────── 오늘의 수배서 ─────────

enum class BountyKind { KILL, CLEAR, SORT }

class Bounty(
    val slot: Int,             // 0 하, 1 중, 2 상
    val kind: BountyKind,
    val target: Int,
    val reward: Int,           // 정화 조각
    val progress: Int,
    val claimed: Boolean
) {
    val done get() = progress >= target
    val claimable get() = done && !claimed

    val grade get() = arrayOf("하", "중", "상")[slot]

    val title: String
        get() = when (kind) {
            BountyKind.KILL -> "오염된 적 ${target}마리 처치"
            BountyKind.CLEAR -> "스테이지 ${target}번 클리어"
            BountyKind.SORT -> "분류 게임 ${target}점 달성"
        }
}

// ───────── 떠돌이 문어 상인 ─────────

enum class Merchant(val label: String, val window: String, val startHour: Int, val endHour: Int) {
    NORMAL("떠돌이 문어", "12:00 ~ 16:00", 12, 16),
    PIRATE("해적 문어", "17:00 ~ 22:00", 17, 22)
}

// 교환 품목: 재료(cost)를 내고 보상(reward)을 받는다.
class Trade(val id: String, val merchant: Merchant, val cost: Map<Trash, Int>, val reward: Reward, val limit: Int)

// 하루 단위로 다시 시작하는 수급처(바다 일지, 수배서, 분류 게임, 문어 상인)의 기록. SharedPreferences에 저장한다.
// 날짜는 기기 시각(자정에 바뀐다.)이고, 시험할 때는 "debug_date"(yyyyMMdd) / "debug_octopus"(0 없음/1 일반/2 해적)로 바꿀 수 있다.
object DailyData {
    private const val FILE = "bluewave_daily"
    private lateinit var prefs: SharedPreferences

    // true면 시간과 상관없이 두 문어 상인이 모두 열려 있고 상점에서 골라 들어간다. (시연용. 시간 규칙을 되살리려면 false)
    const val SHOP_ALWAYS_OPEN = true
    private var alwaysOpen = SHOP_ALWAYS_OPEN

    const val SORT_FREE_PLAYS = 3
    const val RAID_FREE_TRIES = 3   // 레이드 하루 도전 횟수
    const val BOUNTY_BONUS = 10   // 3장을 모두 끝낸 보너스 (정화 조각)

    private var deviceDate: () -> String = ::systemDate
    private var deviceHour: () -> Int = ::systemHour

    private fun systemDate(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    private fun systemHour(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    fun init(context: Context) = init(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    // 테스트에서는 저장소와 날짜/시각을 바꿔 넣는다.
    internal fun init(
        store: SharedPreferences,
        date: () -> String = ::systemDate,
        hour: () -> Int = ::systemHour,
        shopAlwaysOpen: Boolean = SHOP_ALWAYS_OPEN
    ) {
        alwaysOpen = shopAlwaysOpen
        prefs = store
        deviceDate = date
        deviceHour = hour
    }

    // 시험용 값 (adb로 prefs에 넣어 둔다.) 없으면 기본값
    fun debugFloat(key: String, default: Float): Float = prefs.getFloat(key, default)

    // 오늘 날짜. 지금까지 본 가장 늦은 날짜보다 앞으로는 돌아가지 않는다. (시계를 되돌려 다시 받지 못하게)
    fun today(): String {
        prefs.getString("debug_date", null)?.takeIf { it.toIntOrNull() != null }?.let { return it }
        val now = deviceDate()
        val latest = prefs.getString("latest_date", "") ?: ""
        if (now <= latest) return latest
        prefs.edit().putString("latest_date", now).apply()
        return now
    }

    // ───────── 바다 일지 ─────────

    // 7일 주기. 1~6일차는 정화 조각, 7일차는 큰 진주 조개(조각 + 진주). 하루 결석해도 이어서 진행한다.
    val JOURNAL: List<Reward> = listOf(
        Reward(shards = 5), Reward(shards = 5), Reward(shards = 8),
        Reward(shards = 8), Reward(shards = 10), Reward(shards = 10),
        Reward(shards = 20, pearl = 5)
    )

    // 이번 주기에서 이미 연 조개 수 (0~6). 다음에 열 조개의 번호이기도 하다.
    fun journalDay(): Int = prefs.getInt("journal_day", 0).coerceIn(0, 6)

    fun journalClaimedToday(): Boolean = prefs.getString("journal_last", "") == today()

    // 오늘의 조개를 연다. 오늘 이미 열었으면 null
    fun claimJournal(): Reward? {
        if (journalClaimedToday()) return null
        val day = journalDay()
        val reward = JOURNAL[day]
        // 받은 기록을 먼저 남긴다. (중간에 꺼져도 두 번 받지 않게)
        prefs.edit().putInt("journal_day", (day + 1) % JOURNAL.size).putString("journal_last", today()).apply()
        reward.give()
        return reward
    }

    // ───────── 오늘의 수배서 ─────────

    private fun refreshBounty() {
        if (prefs.getString("bounty_date", "") == today()) return
        prefs.edit().putString("bounty_date", today())
            .putInt("bounty_0", 0).putInt("bounty_1", 0).putInt("bounty_2", 0)
            .putBoolean("bounty_claim_0", false).putBoolean("bounty_claim_1", false).putBoolean("bounty_claim_2", false)
            .putBoolean("bounty_bonus", false).apply()
    }

    // 날짜로 정한 오늘의 수배서 3장 (같은 날에는 언제 열어도 같다.)
    fun bounties(): List<Bounty> {
        refreshBounty()
        val rnd = Random(today().toInt())
        val targets = listOf(
            Triple(BountyKind.KILL, listOf(20, 30, 40), 5),
            Triple(BountyKind.CLEAR, listOf(1, 2), 8),
            Triple(BountyKind.SORT, listOf(600, 900, 1200), 12)
        )
        return targets.mapIndexed { i, (kind, list, reward) ->
            Bounty(i, kind, list[rnd.nextInt(list.size)], reward, prefs.getInt("bounty_$i", 0), prefs.getBoolean("bounty_claim_$i", false))
        }
    }

    private fun addProgress(kind: BountyKind, n: Int, max: Boolean = false) {
        if (n <= 0) return
        for (b in bounties()) {
            if (b.kind != kind || b.claimed) continue
            val v = if (max) maxOf(b.progress, n) else b.progress + n
            prefs.edit().putInt("bounty_${b.slot}", v).apply()
        }
    }

    // 전투가 끝날 때 쓰러뜨린 적 수를 한 번에 반영한다.
    fun addKills(n: Int) = addProgress(BountyKind.KILL, n)

    fun addClear() = addProgress(BountyKind.CLEAR, 1)

    fun reportSortScore(score: Int) = addProgress(BountyKind.SORT, score, max = true)

    // 받을 수 있는 수배서가 있나 (로비 알림 점)
    fun bountyAlert(): Boolean = bounties().any { it.claimable } || bountyBonusReady()

    fun claimBounty(slot: Int): Boolean {
        val b = bounties().getOrNull(slot) ?: return false
        if (!b.claimable) return false
        prefs.edit().putBoolean("bounty_claim_$slot", true).apply()
        PlayerData.addShards(b.reward)
        return true
    }

    fun bountyBonusReady(): Boolean = bounties().all { it.claimed } && !prefs.getBoolean("bounty_bonus", false)

    fun bountyBonusClaimed(): Boolean = prefs.getBoolean("bounty_bonus", false)

    fun claimBountyBonus(): Boolean {
        if (!bountyBonusReady()) return false
        prefs.edit().putBoolean("bounty_bonus", true).apply()
        PlayerData.addShards(BOUNTY_BONUS)
        return true
    }

    // ───────── 레이드 ─────────

    fun raidTriesLeft(): Int = if (prefs.getString("raid_date", "") == today()) maxOf(0, RAID_FREE_TRIES - prefs.getInt("raid_used", 0)) else RAID_FREE_TRIES

    // 도전 한 번을 쓴다. 남은 횟수가 없으면 false (자정에 초기화)
    fun useRaidTry(): Boolean {
        if (raidTriesLeft() <= 0) return false
        val used = if (prefs.getString("raid_date", "") == today()) prefs.getInt("raid_used", 0) else 0
        prefs.edit().putString("raid_date", today()).putInt("raid_used", used + 1).apply()
        return true
    }

    // ───────── 쓰레기 분류 게임 ─────────

    fun sortPlaysLeft(): Int = if (prefs.getString("sort_date", "") == today()) maxOf(0, SORT_FREE_PLAYS - prefs.getInt("sort_used", 0)) else SORT_FREE_PLAYS

    fun useSortPlay(): Boolean {
        if (sortPlaysLeft() <= 0) return false
        val used = if (prefs.getString("sort_date", "") == today()) prefs.getInt("sort_used", 0) else 0
        prefs.edit().putString("sort_date", today()).putInt("sort_used", used + 1).apply()
        return true
    }

    fun sortBest(): Int = prefs.getInt("sort_best", 0)

    // 최고 점수와 모은 재료를 한 번에 저장한다.
    fun finishSort(score: Int, gained: Map<Trash, Int> = emptyMap()) {
        val e = prefs.edit()
        if (score > sortBest()) e.putInt("sort_best", score)
        for ((t, n) in gained) if (n > 0) e.putInt("mat_${t.name}", material(t) + n)
        e.apply()
        reportSortScore(score)
    }

    // 모은 재료
    fun material(t: Trash): Int = prefs.getInt("mat_${t.name}", 0)

    // ───────── 떠돌이 문어 상인 ─────────

    val TRADES: List<Trade> = listOf(
        Trade("n_plastic", Merchant.NORMAL, mapOf(Trash.PLASTIC to 10), Reward(shards = 3), 3),
        Trade("n_metal", Merchant.NORMAL, mapOf(Trash.METAL to 10), Reward(shards = 3), 3),
        Trade("n_glass", Merchant.NORMAL, mapOf(Trash.GLASS to 10), Reward(shards = 4), 3),
        Trade("n_oil", Merchant.NORMAL, mapOf(Trash.OIL to 10), Reward(shards = 5), 3),
        // 해적 문어는 더 좋은 보상을 준다. (대신 재료를 더 많이 가져가야 한다.)
        Trade("p_metal", Merchant.PIRATE, mapOf(Trash.METAL to 15), Reward(shards = 10), 2),
        Trade("p_oil", Merchant.PIRATE, mapOf(Trash.OIL to 15), Reward(shards = 12), 2),
        Trade("p_all", Merchant.PIRATE, Trash.entries.associateWith { 10 }, Reward(pearl = 3), 1),
        Trade("p_bottle", Merchant.PIRATE, mapOf(Trash.PLASTIC to 20, Trash.GLASS to 20), Reward(bottle = 1), 1)
    )

    // 지금 와 있는 상인. 없으면 null
    fun merchantNow(): Merchant? {
        when (prefs.getInt("debug_octopus", 0)) {
            1 -> return Merchant.NORMAL
            2 -> return Merchant.PIRATE
        }
        val hour = deviceHour()
        return Merchant.entries.firstOrNull { hour >= it.startHour && hour < it.endHour }
    }

    // 지금 그 상인과 거래할 수 있나
    fun isOpen(m: Merchant): Boolean = alwaysOpen || m == merchantNow()

    fun exchangedToday(t: Trade): Int = prefs.getInt("oct_${today()}_${t.id}", 0)

    // 그 상인의 상점이 열려 있고, 한도와 재료가 남아 있어야 한다.
    fun canExchange(t: Trade): Boolean =
        isOpen(t.merchant) && exchangedToday(t) < t.limit && t.cost.all { (k, v) -> material(k) >= v }

    fun exchange(t: Trade): Boolean {
        if (!canExchange(t)) return false
        val e = prefs.edit()
        for ((k, v) in t.cost) e.putInt("mat_${k.name}", material(k) - v)
        e.putInt("oct_${today()}_${t.id}", exchangedToday(t) + 1).apply()
        t.reward.give()
        return true
    }
}
