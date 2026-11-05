package mobile.example.bluewave.game.data

import android.content.Context
import android.content.SharedPreferences

// 재화 종류. PEARL = 뽑기 재화, CORAL = 수호자 강화 재화
enum class Currency(val label: String) {
    PEARL("진주"),
    CORAL("산호")
}

// 기지 강화 항목. 레벨마다 전투 시작 때 적용되는 값이 달라진다. (산호로 강화)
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
//  - 번개: 범위 안에서 가까운 적 몇 명에게 강한 피해를 준다. (밀어내지 않는다)
enum class CastleAttack(val key: String, val label: String, val desc: String) {
    WAVE("wave", "파도 공격", "범위 안의 모든 적을 밀어낸다"),
    LIGHTNING("lightning", "번개 공격", "가까운 적 3명을 강하게 내리친다")
}

// 플레이어가 모은 재화와 수호자/기지 레벨. SharedPreferences에 저장해서 앱을 껐다 켜도 유지된다.
// MainActivity.onCreate에서 init() 후 사용한다.
object PlayerData {
    private const val FILE = "bluewave_player"
    private const val START_PEARL = 1000   // 처음 시작할 때 받는 양 (임시)
    private const val START_CORAL = 300

    const val MAX_LEVEL = 10

    private lateinit var prefs: SharedPreferences
    private val amounts = IntArray(Currency.entries.size)

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        for (c in Currency.entries) {
            amounts[c.ordinal] = prefs.getInt(c.name, if (c == Currency.PEARL) START_PEARL else START_CORAL)
        }
    }

    fun amount(c: Currency): Int = amounts[c.ordinal]

    fun add(c: Currency, n: Int) {
        amounts[c.ordinal] += n
        prefs.edit().putInt(c.name, amounts[c.ordinal]).apply()
    }

    // 모자라면 아무것도 하지 않고 false
    fun spend(c: Currency, n: Int): Boolean {
        if (amounts[c.ordinal] < n) return false
        amounts[c.ordinal] -= n
        prefs.edit().putInt(c.name, amounts[c.ordinal]).apply()
        return true
    }

    // ───────── 스테이지 클리어 ─────────

    fun isCleared(stageId: String): Boolean = prefs.getBoolean("cleared_$stageId", false)

    fun markCleared(stageId: String) {
        prefs.edit().putBoolean("cleared_$stageId", true).apply()
    }

    // ───────── 수호자 보유 (뽑기로만 얻는다) ─────────

    fun isOwned(id: String): Boolean = prefs.getBoolean("owned_$id", false)

    fun setOwned(id: String) {
        prefs.edit().putBoolean("owned_$id", true).apply()
    }

    // ───────── 수호자 레벨 ─────────

    fun levelOf(id: String): Int = prefs.getInt("level_$id", 1)

    // 다음 레벨로 올리는 데 드는 산호
    fun upgradeCost(level: Int): Int = 30 * level

    // 산호를 쓰고 레벨을 올린다. 최대 레벨이거나 산호가 모자라면 false
    fun upgrade(id: String): Boolean {
        val level = levelOf(id)
        if (level >= MAX_LEVEL || !spend(Currency.CORAL, upgradeCost(level))) return false
        prefs.edit().putInt("level_$id", level + 1).apply()
        return true
    }

    // 수호자 레벨 1당 체력/공격 +10%
    fun characterScale(id: String): Float = 1f + 0.1f * (levelOf(id) - 1)

    // ───────── 기지 레벨 ─────────

    fun levelOf(u: BaseUpgrade): Int = prefs.getInt("base_${u.key}", 1)

    // 산호를 쓰고 기지 레벨을 올린다. 최대 레벨이거나 산호가 모자라면 false
    fun upgrade(u: BaseUpgrade): Boolean {
        val level = levelOf(u)
        if (level >= MAX_LEVEL || !spend(Currency.CORAL, upgradeCost(level))) return false
        prefs.edit().putInt("base_${u.key}", level + 1).apply()
        return true
    }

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
