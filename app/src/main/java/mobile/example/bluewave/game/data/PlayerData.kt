package mobile.example.bluewave.game.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import kotlin.math.min

// 재화 종류. PEARL = 뽑기 재화(유료), CORAL = 수호자 강화 재화,
// BOTTLE = 유리병 편지(무료 뽑기 재화), SHARD = 정화 조각(10개 = 유리병 편지 1장, 보유량 0~9)
enum class Currency(val label: String) {
    PEARL("진주"),
    CORAL("산호"),
    BOTTLE("유리병 편지"),
    SHARD("정화 조각")
}

// 기지 강화 항목. 레벨마다 전투 시작 때 적용되는 값이 달라진다.
enum class BaseUpgrade(val key: String, val label: String) {
    SHELL_RATE("shell_rate", "조개 생산 속도"),
    SHELL_CAPACITY("shell_capacity", "조개 총량"),
    CASTLE_HP("castle_hp", "성 체력"),
    CASTLE_ATTACK("castle_attack", "성 공격력"),
    CASTLE_RANGE("castle_range", "성 공격 범위");

    // 레벨별 값 (1레벨 = 기본값)
    fun valueAt(level: Int): Int = when (this) {
        SHELL_RATE -> 50 + 5 * (level - 1)            // 초당 조개
        SHELL_CAPACITY -> 2000 + 500 * (level - 1)    // 최대 보유 조개
        CASTLE_HP -> 500 + 100 * (level - 1)          // 아군 성 체력
        CASTLE_ATTACK -> 50 + 10 * (level - 1)        // 성 공격의 피해
        CASTLE_RANGE -> 400 + 40 * (level - 1)        // 성 공격이 닿는 거리(성 가장자리부터)
    }

    // 화면에 보여 줄 효과 문구
    fun describe(level: Int): String = when (this) {
        SHELL_RATE -> "초당 ${valueAt(level)}개"
        SHELL_CAPACITY -> "최대 ${valueAt(level)}개"
        CASTLE_HP -> "체력 ${valueAt(level)}"
        CASTLE_ATTACK -> "공격력 ${valueAt(level)}"
        CASTLE_RANGE -> "범위 ${valueAt(level)}"
    }
}

// 성 공격 종류. 성 탭에서 하나를 골라 전투 버튼에 쓴다.
//  - 파도: 범위 안의 모든 적에게 피해를 주고 뒤로 민다.
// - 번개: 범위 안에서 가까운 적 몇 명에게 강한 피해를 준다.
enum class CastleAttack(val key: String, val label: String, val desc: String) {
    WAVE("wave", "파도 공격", "범위 안의 모든 적을 밀어낸다"),
    LIGHTNING("lightning", "번개 공격", "가까운 적 3명을 강하게 내리친다")
}

// 뽑기 한 장의 결과
class PullResult(
    val character: CharacterData,
    val kind: Kind,
    val level: Int = 1,    // LEVEL_UP이면 오른 뒤의 레벨
    val coral: Int = 0     // CORAL이면 대신 받은 산호
) {
    enum class Kind { NEW, LEVEL_UP, CORAL }
}

// 플레이어가 모은 재화와 수호자/기지 레벨. SharedPreferences에 저장해서 앱을 껐다 켜도 유지된다.
// MainActivity.onCreate에서 init() 후 사용한다.
object PlayerData {
    private const val FILE = "bluewave_player"
    const val START_PEARL = 50000    // 처음 시작할 때 받는 양 (시연용으로 넉넉하게)
    const val START_CORAL = 50000
    const val START_BOTTLE = 20

    const val MAX_LEVEL = 10
    const val SHARDS_PER_BOTTLE = 10

    // 행동력: 스테이지를 시작할 때 쓴다.
    const val STAMINA_MAX = 10
    const val STAMINA_SECONDS = 30

    private lateinit var prefs: SharedPreferences
    private val amounts = IntArray(Currency.entries.size)
    private var staminaNow = STAMINA_MAX      // 마지막으로 계산한 행동력
    private var staminaBase = 0L              // 다음 한 칸이 차기 시작한 시각(ms). 가득 차 있으면 의미 없다.

    private var wallClock: () -> Long = System::currentTimeMillis
    private var upTime: () -> Long = SystemClock::elapsedRealtime
    private var anchorWall = 0L   // 불러온 순간의 기기 시각
    private var anchorUp = 0L     // 불러온 순간의 부팅 후 경과 시간

    fun init(context: Context) = init(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    // 테스트에서는 저장소와 시계를 바꿔 넣는다.
    internal fun init(
        store: SharedPreferences,
        wall: () -> Long = System::currentTimeMillis,
        up: () -> Long = SystemClock::elapsedRealtime
    ) {
        prefs = store
        wallClock = wall
        upTime = up
        anchorWall = wall()
        anchorUp = up()
        for (c in Currency.entries) {
            amounts[c.ordinal] = prefs.getInt(c.name, when (c) { Currency.PEARL -> START_PEARL; Currency.CORAL -> START_CORAL; Currency.BOTTLE -> START_BOTTLE; else -> 0 }).coerceAtLeast(0)
        }
        staminaNow = prefs.getInt("stamina", STAMINA_MAX).coerceIn(0, STAMINA_MAX)
        staminaBase = prefs.getLong("stamina_time", wallClock())
        refreshStamina()
    }

    // 행동력 계산에 쓰는 시각. 실행 중에 기기 시계를 앞으로 돌려도 실제로 흐른 시간까지만 인정한다.
    private fun now(): Long = min(wallClock(), anchorWall + (upTime() - anchorUp))

    // ───────── 행동력 ─────────

    // 흐른 시간만큼 행동력을 채운다.
    private fun refreshStamina() {
        val now = now()
        val before = staminaNow
        val period = STAMINA_SECONDS * 1000L
        if (staminaNow >= STAMINA_MAX) {
            staminaBase = now
        } else {
            if (now < staminaBase) staminaBase = now
            val gained = ((now - staminaBase) / period).toInt()
            if (gained > 0) {
                staminaNow = min(STAMINA_MAX, staminaNow + gained)
                staminaBase += gained * period
                if (staminaNow >= STAMINA_MAX) staminaBase = now
            }
        }
        if (staminaNow != before) saveStamina()
    }

    private fun saveStamina() {
        prefs.edit().putInt("stamina", staminaNow).putLong("stamina_time", staminaBase).apply()
    }

    fun stamina(): Int {
        refreshStamina()
        return staminaNow
    }

    // 다음 한 칸이 찰 때까지 남은 시간(초). 가득 차 있으면 0
    fun staminaSecondsLeft(): Float {
        refreshStamina()
        if (staminaNow >= STAMINA_MAX) return 0f
        val left = STAMINA_SECONDS * 1000L - (now() - staminaBase)
        return (left / 1000f).coerceIn(0f, STAMINA_SECONDS.toFloat())
    }

    // 모자라면 아무것도 하지 않고 false. 가득 찬 상태에서 쓰면 그때부터 충전을 센다.
    fun spendStamina(n: Int): Boolean {
        refreshStamina()
        if (staminaNow < n) return false
        if (staminaNow >= STAMINA_MAX) staminaBase = now()
        staminaNow -= n
        saveStamina()
        return true
    }

    fun amount(c: Currency): Int = amounts[c.ordinal]

    fun add(c: Currency, n: Int) {
        val e = prefs.edit()
        put(e, c, amounts[c.ordinal] + n)
        e.apply()
    }

    // 재화 값을 바꾸고 editor에 담는다. (apply는 부른 쪽에서 한 번에)
    private fun put(e: SharedPreferences.Editor, c: Currency, value: Int) {
        amounts[c.ordinal] = value
        e.putInt(c.name, value)
    }

    // 정화 조각을 받는다. 10개가 모일 때마다 유리병 편지 1장으로 바뀐다.
    fun addShards(n: Int) = receive(shards = n)

    // 보상을 한 번에 저장한다.
    fun receive(shards: Int = 0, pearl: Int = 0, bottle: Int = 0) {
        val e = prefs.edit()
        val total = amounts[Currency.SHARD.ordinal] + shards
        put(e, Currency.SHARD, total % SHARDS_PER_BOTTLE)
        put(e, Currency.BOTTLE, amounts[Currency.BOTTLE.ordinal] + total / SHARDS_PER_BOTTLE + bottle)
        put(e, Currency.PEARL, amounts[Currency.PEARL.ordinal] + pearl)
        e.apply()
    }

    // 뽑기 값: 유리병 편지가 뽑는 횟수만큼 있으면 편지로, 아니면 진주로 낸다.
    fun canPayGacha(count: Int, pearlCost: Int) = amounts[Currency.BOTTLE.ordinal] >= count || amounts[Currency.PEARL.ordinal] >= pearlCost

    fun paysWithBottle(count: Int) = amounts[Currency.BOTTLE.ordinal] >= count

    // 값을 내고 뽑힌 수호자들을 적용한다. 결제와 결과를 한 번에 저장하며, 재화가 모자라면 null.
    // 이미 쓸 수 있는 수호자가 나오면 레벨이 1 오르고, 최대 레벨이면 대신 산호를 받는다.
    fun gacha(
        pearlCost: Int,
        pulls: List<CharacterData>,
        isUnlocked: (CharacterData) -> Boolean = { it.unlocked }
    ): List<PullResult>? {
        val bottle = paysWithBottle(pulls.size)
        val currency = if (bottle) Currency.BOTTLE else Currency.PEARL
        val cost = if (bottle) pulls.size else pearlCost
        if (amounts[currency.ordinal] < cost) return null

        val have = pulls.filter(isUnlocked).mapTo(HashSet()) { it.id }
        val levels = HashMap<String, Int>()
        var coral = 0
        val results = pulls.map { c ->
            if (have.add(c.id)) {
                PullResult(c, PullResult.Kind.NEW)
            } else {
                val level = levels[c.id] ?: levelOf(c.id)
                if (level < MAX_LEVEL) {
                    levels[c.id] = level + 1
                    PullResult(c, PullResult.Kind.LEVEL_UP, level = level + 1)
                } else {
                    val amount = maxLevelCoral(c.grade)
                    coral += amount
                    PullResult(c, PullResult.Kind.CORAL, level = level, coral = amount)
                }
            }
        }

        val e = prefs.edit()
        put(e, currency, amounts[currency.ordinal] - cost)
        put(e, Currency.CORAL, amounts[Currency.CORAL.ordinal] + coral)
        for (c in pulls) e.putBoolean("owned_${c.id}", true)
        for ((id, level) in levels) e.putInt("level_$id", level)
        e.apply()
        return results
    }

    // 최대 레벨인 수호자가 또 나왔을 때 대신 받는 산호
    fun maxLevelCoral(grade: Grade): Int = when (grade) {
        Grade.LEGEND -> 400
        Grade.HERO -> 200
        else -> 100
    }

    // 모자라면 아무것도 하지 않고 false
    fun spend(c: Currency, n: Int): Boolean {
        if (amounts[c.ordinal] < n) return false
        add(c, -n)
        return true
    }

    // ───────── 스테이지 클리어 ─────────

    fun isCleared(stageId: String): Boolean = prefs.getBoolean("cleared_$stageId", false)

    // 승리 기록과 보상을 한 번에 저장한다. (레이드는 클리어 횟수를 센다.)
    fun completeStage(stageId: String, isRaid: Boolean, pearl: Int, coral: Int) {
        val e = prefs.edit()
        if (isRaid) e.putInt("raid_clears", raidClears() + 1) else e.putBoolean("cleared_$stageId", true)
        put(e, Currency.PEARL, amounts[Currency.PEARL.ordinal] + pearl)
        put(e, Currency.CORAL, amounts[Currency.CORAL.ordinal] + coral)
        e.apply()
    }

    // 레이드 클리어 누적 횟수 (0이면 첫 클리어 보너스를 받는다.)
    fun raidClears(): Int = prefs.getInt("raid_clears", 0)

    // ───────── 수호자 보유 (뽑기로 얻은 기록) ─────────

    fun isOwned(id: String): Boolean = prefs.getBoolean("owned_$id", false)

    // ───────── 전투 편성 ─────────

    // 전투 소환 칸 5개에 넣은 수호자 id (null = 빈 칸). 저장된 적이 없으면 보유한 수호자를 등급 높은 순으로 채운다.
    // 보유하지 않았거나 없어진 수호자, 중복은 걸러낸다.
    fun formation(): Formation {
        val saved = prefs.getString("formation", null)
        val ids = if (saved == null) Characters.ownedAll().map { it.id } else saved.split(',').map { it.trim() }
        val seen = HashSet<String>()
        return Formation(ids.take(Formation.SIZE).map { id ->
            id.takeIf { Characters.byId(it)?.unlocked == true && seen.add(it) }
        })
    }

    fun setFormation(f: Formation) {
        prefs.edit().putString("formation", f.ids.joinToString(",") { it ?: "-" }).apply()
    }

    // ───────── 수호자 레벨 ─────────

    fun levelOf(id: String): Int = prefs.getInt("level_$id", 1).coerceIn(1, MAX_LEVEL)

    // 다음 레벨로 올리는 데 드는 산호
    fun upgradeCost(level: Int): Int = 30 * level

    // 산호를 쓰고 레벨을 올린다. 최대 레벨이거나 산호가 모자라면 false
    fun upgrade(id: String): Boolean = buyLevel("level_$id", levelOf(id))

    // 산호 차감과 레벨 상승을 한 번에 저장한다.
    private fun buyLevel(key: String, level: Int): Boolean {
        val cost = upgradeCost(level)
        if (level >= MAX_LEVEL || amounts[Currency.CORAL.ordinal] < cost) return false
        val e = prefs.edit().putInt(key, level + 1)
        put(e, Currency.CORAL, amounts[Currency.CORAL.ordinal] - cost)
        e.apply()
        return true
    }

    // 수호자 레벨 1당 체력/공격 +10%
    fun characterScale(id: String): Float = 1f + 0.1f * (levelOf(id) - 1)

    // ───────── 기지 레벨 ─────────

    fun levelOf(u: BaseUpgrade): Int = prefs.getInt("base_${u.key}", 1).coerceIn(1, MAX_LEVEL)

    // 산호를 쓰고 기지 레벨을 올린다. 최대 레벨이거나 산호가 모자라면 false
    fun upgrade(u: BaseUpgrade): Boolean = buyLevel("base_${u.key}", levelOf(u))

    fun shellPerSecond(): Float = BaseUpgrade.SHELL_RATE.valueAt(levelOf(BaseUpgrade.SHELL_RATE)).toFloat()

    fun shellCapacity(): Int = BaseUpgrade.SHELL_CAPACITY.valueAt(levelOf(BaseUpgrade.SHELL_CAPACITY))

    fun castleHp(): Int = BaseUpgrade.CASTLE_HP.valueAt(levelOf(BaseUpgrade.CASTLE_HP))

    fun castleAttack(): Int = BaseUpgrade.CASTLE_ATTACK.valueAt(levelOf(BaseUpgrade.CASTLE_ATTACK))

    // 번개에 맞고 살아남은 적이 느려지는 시간. 성 공격력을 강화할 때마다 0.1초씩 늘어난다.
    fun lightningSlowSeconds(): Float = 1f + 0.1f * (levelOf(BaseUpgrade.CASTLE_ATTACK) - 1)

    fun castleAttackType(): CastleAttack {
        val key = prefs.getString("castle_attack_type", CastleAttack.WAVE.key)
        return CastleAttack.entries.firstOrNull { it.key == key } ?: CastleAttack.WAVE
    }

    fun setCastleAttackType(t: CastleAttack) {
        prefs.edit().putString("castle_attack_type", t.key).apply()
    }

    fun castleRange(): Int = BaseUpgrade.CASTLE_RANGE.valueAt(levelOf(BaseUpgrade.CASTLE_RANGE))
}
