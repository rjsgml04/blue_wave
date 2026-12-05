package mobile.example.bluewave.game.data

import androidx.annotation.DrawableRes
import mobile.example.bluewave.R
import kotlin.random.Random

// 전투 동작(포즈). 포즈마다 그림(프레임) 목록이 있다.
enum class Pose { IDLE, MOVE, WINDUP, ATTACK, RECOVER }

// 전투 진영. 반대 진영끼리만 공격한다.
enum class Team { UNIT, ENEMY }

// 전투 능력치 (현재 임시 값). 거리 단위는 맵 길이.
class UnitStats(
    val maxHp: Int,
    val attack: Int,                  // 한 타의 피해
    val range: Float,                 // 대상이 이 거리 안이면 멈춰서 공격
    val speed: Float,                 // 이동 속도 (맵 길이/초)
    val attackInterval: Float,        // 공격 시작 후 다음 공격까지의 시간(초)
    val attackHits: Int = 1,          // 한 번 공격에 연달아 내는 타수
    val lastHitPush: Float = 0f,      // 마지막 타가 상대를 밀치는 거리 (0 = 안 밀침)
    val lastHitPushChance: Float = 1f // 마지막 타가 상대를 밀칠 확률 (0 ~ 1)
) {
    // 체력과 공격에 배율을 곱한 능력치 (스테이지 난이도, 수호자 레벨에 쓴다)
    fun scaled(scale: Float) = UnitStats(
        maxHp = (maxHp * scale + 0.5f).toInt(), attack = (attack * scale + 0.5f).toInt(), range = range, speed = speed,
        attackInterval = attackInterval, attackHits = attackHits, lastHitPush = lastHitPush,
        lastHitPushChance = lastHitPushChance
    )
}

// 수호자(아군 캐릭터) 한 명의 정보.
// 뽑기로 얻기 전(unlocked == false)에는 강화 화면 목록과 전투 소환 칸에 나오지 않는다.
class CharacterData(
    val id: String,
    val name: String,
    val grade: Grade,
    @param:DrawableRes val portrait: Int,        // 목록 카드의 얼굴 초상화
    val frames: Map<Pose, List<Int>>,            // 포즈별 그림
    val stats: UnitStats,
    val summonCost: Int,                         // 소환에 드는 조개
    val summonCooldown: Float,                   // 소환 쿨타임(초)
    val anchorX: Map<Int, Float> = emptyMap(),   // 그림별 발 위치(가로, 그림 픽셀). 없으면 그림 가운데
    val unlockStage: String? = null,             // 이 스테이지를 클리어하면 구출된다.
    val gacha: Boolean = false,                  // true면 뽑기에서 나온다. (unlockStage도 gacha도 아니면 처음부터 쓴다.)
    val guard: Boolean = false                   // true면 방패 수호 연출 (맞을 때 방어막이 번쩍인다.)
) {
    // 쓸 수 있는지: 뽑았거나 구출 스테이지를 클리어했으면 true. 둘 다 아닌 수호자는 처음부터
    // (Characters.UNLOCK_ALL이 true면 모두 처음부터 쓴다.)
    val unlocked: Boolean
        get() = Characters.UNLOCK_ALL || (!gacha && unlockStage == null) ||
            (gacha && PlayerData.isOwned(id)) || (unlockStage != null && PlayerData.isCleared(unlockStage))

    // 상세 패널에 보여 줄 전신 = 대기 포즈의 첫 그림
    @DrawableRes
    val fullBody: Int = frames.getValue(Pose.IDLE).first()
}

// 적 한 종류의 정보
class EnemyData(
    val id: String,
    val name: String,
    val frames: Map<Pose, List<Int>>,
    val stats: UnitStats,
    val shellReward: Int,  // 쓰러뜨렸을 때 얻는 조개
    val elite: Boolean = false,  // 정예 적이면 뒤에 보라색 오라가 깔린다.
    val drawHeight: Float = 150f, // 전투 화면에서 그림(캔버스)을 그리는 높이
    val anchorX: Map<Int, Float> = emptyMap(),   // 그림별 발 위치(가로, 그림 픽셀). 없으면 그림 가운데
    val death: List<Int> = emptyList(),          // 쓰러질 때 차례로 보여 줄 그림 (없으면 바로 사라진다.)
    val mortar: Boolean = false,                 // true면 공격이 박격포탄 (범위 피해)
    val plodFps: Float = 0f                      // 0보다 크면 뚜벅뚜벅 걷는다. (이동 그림이 넘어가는 속도. 3컷이 한 걸음이고, 발을 디딜 때마다 멈칫한다.)
)

object Characters {
    private fun still(frame: Int) = mapOf(
        Pose.IDLE to listOf(frame), Pose.MOVE to listOf(frame), Pose.WINDUP to listOf(frame),
        Pose.ATTACK to listOf(frame), Pose.RECOVER to listOf(frame)
    )

    val all = listOf(
        // 기본 캐릭터: 처음부터 쓴다.
        CharacterData(
            id = "fish_1",
            name = "새끼 물고기",
            grade = Grade.BASIC,
            portrait = R.drawable.character_fish_1_portrait,
            frames = still(R.drawable.character_fish_1),
            stats = UnitStats(maxHp = 60, attack = 7, range = 110f, speed = 85f, attackInterval = 2.2f),
            summonCost = 100,
            summonCooldown = 3f
        ),
        // 기본 캐릭터 2: 1-1 클리어로 구출. 물방울 3발을 쏘고, 맞은 적은 가끔 느려진다.
        CharacterData(
            id = "fish_2",
            name = "두건 물고기",
            grade = Grade.BASIC,
            portrait = R.drawable.character_fish_2_portrait,
            frames = still(R.drawable.character_fish_2),
            stats = UnitStats(maxHp = 45, attack = 5, range = 400f, speed = 75f, attackInterval = 3.2f),
            summonCost = 200,
            summonCooldown = 5f,
            unlockStage = "1-1"
        ),
        // 희귀: 뽑기로만 나온다. 단단한 수비형. 방패로 막고 방패 치기로 반격한다.
        CharacterData(
            id = "turtle",
            name = "방패 거북이",
            grade = Grade.RARE,
            portrait = R.drawable.character_turtle_portrait,
            frames = mapOf(
                Pose.IDLE to listOf(R.drawable.character_turtle_bash_1),   // 방패를 든 수비 자세
                Pose.MOVE to listOf(
                    R.drawable.character_turtle_move_1, R.drawable.character_turtle_move_2, R.drawable.character_turtle_move_3,
                    R.drawable.character_turtle_move_4, R.drawable.character_turtle_move_5, R.drawable.character_turtle_move_6
                ),
                Pose.WINDUP to listOf(R.drawable.character_turtle_bash_1, R.drawable.character_turtle_bash_2),
                Pose.ATTACK to listOf(R.drawable.character_turtle_bash_3, R.drawable.character_turtle_bash_4),   // 방패 치기
                Pose.RECOVER to listOf(R.drawable.character_turtle_bash_5, R.drawable.character_turtle_bash_6)
            ),
            stats = UnitStats(maxHp = 320, attack = 14, range = 120f, speed = 55f, attackInterval = 2.2f),
            summonCost = 500,
            summonCooldown = 12f,
            gacha = true,
            guard = true
        ),
        // 전설: 뽑기로만 나온다. 달려가 도약 공격.
        CharacterData(
            id = "war_tiger",
            name = "워 타이거",
            grade = Grade.LEGEND,
            portrait = R.drawable.character_war_tiger_portrait,
            frames = mapOf(
                Pose.IDLE to listOf(R.drawable.character_war_tiger_idle),
                Pose.MOVE to listOf(
                    R.drawable.character_war_tiger_run_1, R.drawable.character_war_tiger_run_2, R.drawable.character_war_tiger_run_3,
                    R.drawable.character_war_tiger_run_4, R.drawable.character_war_tiger_run_5, R.drawable.character_war_tiger_run_6
                ),
                Pose.WINDUP to listOf(R.drawable.character_war_tiger_windup),
                Pose.ATTACK to listOf(R.drawable.character_war_tiger_leap, R.drawable.character_war_tiger_strike),
                Pose.RECOVER to listOf(R.drawable.character_war_tiger_land, R.drawable.character_war_tiger_recover)
            ),
            stats = UnitStats(maxHp = 260, attack = 45, range = 280f, speed = 230f, attackInterval = 2.9f),
            summonCost = 900,
            summonCooldown = 20f,
            gacha = true
        ),
        // 전설: 뽑기로만 나온다. 멀리서 물의 용을 불러 내리꽂는다.
        CharacterData(
            id = "mermaid",
            name = "심해의 인어",
            grade = Grade.LEGEND,
            portrait = R.drawable.character_mermaid_portrait,
            frames = still(R.drawable.character_mermaid),
            stats = UnitStats(maxHp = 150, attack = 110, range = 560f, speed = 60f, attackInterval = 4.8f),
            summonCost = 1200,
            summonCooldown = 30f,
            gacha = true
        ),
        CharacterData(
            id = "spear_knight",
            name = "창기사",
            grade = Grade.HERO,
            portrait = R.drawable.character_spear_knight_portrait,
            frames = mapOf(
                // 대기: 첫 그림이 기본, 둘째 그림(눈 감음)은 깜빡일 때만 쓴다.
                Pose.IDLE to listOf(R.drawable.character_spear_knight_frame_2, R.drawable.character_spear_knight_frame_3),
                Pose.MOVE to listOf(R.drawable.character_spear_knight_frame_4),
                Pose.WINDUP to listOf(R.drawable.character_spear_knight_frame_6),    // 기를 모으는 자세
                Pose.ATTACK to listOf(R.drawable.character_spear_knight_frame_7),    // 창 찌르기
                Pose.RECOVER to listOf(R.drawable.character_spear_knight_frame_8)    // 공격 후 자세
            ),
            // 이동/공격 속도와 사거리는 모션 데모(spear_knight_demo.html)에 맞춘 값: 달리기 150, 공격 사이클 3.69초(2.95 / 0.8), 마지막 타 밀치기 148
            stats = UnitStats(maxHp = 120, attack = 25, range = 222f, speed = 150f, attackInterval = 3.69f, attackHits = 2, lastHitPush = 148f, lastHitPushChance = 0.2f),
            summonCost = 750,
            summonCooldown = 15f,
            // 그림별 발 위치 (데모의 기준 x를 이 그림 크기로 환산)
            anchorX = mapOf(
                R.drawable.character_spear_knight_frame_2 to 241.9f,
                R.drawable.character_spear_knight_frame_3 to 199.9f,
                R.drawable.character_spear_knight_frame_4 to 227.3f,
                R.drawable.character_spear_knight_frame_6 to 367.9f,
                R.drawable.character_spear_knight_frame_7 to 242.2f,
                R.drawable.character_spear_knight_frame_8 to 186.6f
            ),
            unlockStage = "2-1",  // 2-1을 클리어하면 구출된다.
            gacha = true          // 뽑기에서도 나온다.
        )
    )

    fun byId(id: String): CharacterData? = all.firstOrNull { it.id == id }

    // true면 보유 여부와 상관없이 모든 수호자를 편성하고 소환할 수 있다. (해금 규칙을 되살리려면 false)
    const val UNLOCK_ALL = true

    // 뽑기에서 나오는 수호자
    val gachaPool: List<CharacterData> get() = all.filter { it.gacha }

    // 등급별 뽑기 확률(%). 같은 등급의 수호자는 확률을 똑같이 나눠 갖는다.
    val GACHA_WEIGHTS: Map<Grade, Int> = mapOf(Grade.RARE to 70, Grade.HERO to 22, Grade.LEGEND to 8)

    // 뽑기 한 번: 등급을 확률대로 고른 뒤 그 등급의 수호자 하나를 고른다.
    fun rollGacha(random: Random = Random.Default): CharacterData {
        val byGrade = gachaPool.groupBy { it.grade }
        var roll = random.nextInt(byGrade.keys.sumOf { GACHA_WEIGHTS.getValue(it) })
        for ((grade, list) in byGrade) {
            roll -= GACHA_WEIGHTS.getValue(grade)
            if (roll < 0) return list.random(random)
        }
        error("뽑기 확률이 비어 있다")
    }

    // 이 스테이지를 클리어하면 구출되는 수호자
    fun rescuedBy(stageId: String): List<CharacterData> = all.filter { it.unlockStage == stageId }

    // 해당 등급에서 사용 가능한 수호자
    fun owned(grade: Grade): List<CharacterData> = all.filter { it.grade == grade && it.unlocked }

    // 전투에 데려갈 수 있는 수호자 (뽑기로 얻은 것 전부, 등급 높은 순)
    fun ownedAll(): List<CharacterData> = all.filter { it.unlocked }.sortedByDescending { it.grade.ordinal }
}

object Enemies {
    val netBall = EnemyData(
        id = "net_ball",
        name = "폐그물",
        frames = mapOf(
            Pose.IDLE to listOf(R.drawable.enemy_net_frame_5),
            Pose.MOVE to listOf(R.drawable.enemy_net_frame_1, R.drawable.enemy_net_frame_2, R.drawable.enemy_net_frame_3, R.drawable.enemy_net_frame_4),
            Pose.WINDUP to listOf(R.drawable.enemy_net_frame_6),
            Pose.ATTACK to listOf(R.drawable.enemy_net_frame_7),     // 돌진
            Pose.RECOVER to listOf(R.drawable.enemy_net_frame_8)
        ),
        stats = UnitStats(maxHp = 60, attack = 8, range = 120f, speed = 60f, attackInterval = 1.5f),
        shellReward = 300
    )

    // 정예 폐그물: 일반 폐그물과 다른 개체. 그림은 같고 능력치(임시값)와 보라색 오라가 다르다.
    val eliteNetBall = EnemyData(
        id = "elite_net_ball",
        name = "정예 폐그물",
        frames = netBall.frames,
        stats = UnitStats(maxHp = 180, attack = 16, range = 120f, speed = 60f, attackInterval = 1.5f),
        shellReward = 600,
        elite = true
    )

    // 비닐 해파리: 몸을 오므렸다 펴며 떠다니고, 촉수에 힘을 모았다가 번개 촉수로 내리친다.
    // 공격 그림(WINDUP/RECOVER의 여러 장)은 동작 시간에 맞춰 차례로 넘어간다.
    val vinylJelly = EnemyData(
        id = "vinyl_jelly",
        name = "비닐 해파리",
        frames = mapOf(
            Pose.IDLE to listOf(R.drawable.enemy_vinyl_jelly_frame_1),
            // 이동: 힘을 뺀 몸 -> 오므리기 -> 전진 -> 유영
            Pose.MOVE to listOf(
                R.drawable.enemy_vinyl_jelly_frame_1, R.drawable.enemy_vinyl_jelly_frame_2,
                R.drawable.enemy_vinyl_jelly_frame_3, R.drawable.enemy_vinyl_jelly_frame_3,
                R.drawable.enemy_vinyl_jelly_frame_4, R.drawable.enemy_vinyl_jelly_frame_4,
                R.drawable.enemy_vinyl_jelly_frame_4
            ),
            Pose.WINDUP to listOf(R.drawable.enemy_vinyl_jelly_frame_5, R.drawable.enemy_vinyl_jelly_frame_6, R.drawable.enemy_vinyl_jelly_frame_6),
            Pose.ATTACK to listOf(R.drawable.enemy_vinyl_jelly_frame_7),     // 번개 촉수
            Pose.RECOVER to listOf(R.drawable.enemy_vinyl_jelly_frame_8, R.drawable.enemy_vinyl_jelly_frame_1)
        ),
        stats = UnitStats(maxHp = 90, attack = 12, range = 150f, speed = 50f, attackInterval = 2f),
        shellReward = 400,
        drawHeight = 190f
    )

    // 녹슨 드럼통: 느리고 단단한 탱커. 그림은 오른쪽을 보고 적은 뒤집어 그린다.
    // 이동 6컷 / 공격(준비 2컷 - 기름 뿜기 2컷 - 회복 2컷) / 사망 6컷
    val rustDrum = EnemyData(
        id = "rust_drum",
        name = "녹슨 드럼통",
        frames = mapOf(
            Pose.IDLE to listOf(R.drawable.enemy_drum_move_1),
            Pose.MOVE to listOf(
                R.drawable.enemy_drum_move_1, R.drawable.enemy_drum_move_2, R.drawable.enemy_drum_move_3,
                R.drawable.enemy_drum_move_4, R.drawable.enemy_drum_move_5, R.drawable.enemy_drum_move_6
            ),
            Pose.WINDUP to listOf(R.drawable.enemy_drum_attack_2, R.drawable.enemy_drum_attack_3),
            Pose.ATTACK to listOf(R.drawable.enemy_drum_attack_4, R.drawable.enemy_drum_attack_5),   // 기름 뿜기
            Pose.RECOVER to listOf(R.drawable.enemy_drum_attack_6, R.drawable.enemy_drum_attack_1)
        ),
        stats = UnitStats(maxHp = 220, attack = 14, range = 140f, speed = 44f, attackInterval = 2.4f),   // 걸음마다 속도가 오르내려 평균은 약 27
        plodFps = 3.6f,
        shellReward = 500,
        drawHeight = 200f,
        anchorX = mapOf(
            R.drawable.enemy_drum_move_1 to 119.4f,
            R.drawable.enemy_drum_move_2 to 157.1f,
            R.drawable.enemy_drum_move_3 to 169.2f,
            R.drawable.enemy_drum_move_4 to 126.2f,
            R.drawable.enemy_drum_move_5 to 141.8f,
            R.drawable.enemy_drum_move_6 to 116.8f,
            R.drawable.enemy_drum_attack_1 to 113.7f,
            R.drawable.enemy_drum_attack_2 to 153.4f,
            R.drawable.enemy_drum_attack_3 to 110.7f,
            R.drawable.enemy_drum_attack_4 to 122.3f,
            R.drawable.enemy_drum_attack_5 to 154.9f,
            R.drawable.enemy_drum_attack_6 to 165.6f,
            R.drawable.enemy_drum_death_1 to 125.8f,
            R.drawable.enemy_drum_death_2 to 133.2f,
            R.drawable.enemy_drum_death_3 to 202.2f,
            R.drawable.enemy_drum_death_4 to 205.0f,
            R.drawable.enemy_drum_death_5 to 203.4f,
            R.drawable.enemy_drum_death_6 to 222.8f
        ),
        death = listOf(
            R.drawable.enemy_drum_death_1, R.drawable.enemy_drum_death_2, R.drawable.enemy_drum_death_3,
            R.drawable.enemy_drum_death_4, R.drawable.enemy_drum_death_5, R.drawable.enemy_drum_death_6
        )
    )

    // 독성 캔: 멀리서 박격포탄을 쏘는 원거리 적. 그림은 오른쪽을 보고 적은 뒤집어 그린다.
    // 이동 6컷 / 공격(준비 2컷 - 발사 2컷 - 회복 2컷) / 사망 6컷
    val toxicCan = EnemyData(
        id = "toxic_can",
        name = "독성 캔",
        frames = mapOf(
            Pose.IDLE to listOf(R.drawable.enemy_can_move_1),
            Pose.MOVE to listOf(
                R.drawable.enemy_can_move_1, R.drawable.enemy_can_move_2, R.drawable.enemy_can_move_3,
                R.drawable.enemy_can_move_4, R.drawable.enemy_can_move_5, R.drawable.enemy_can_move_6
            ),
            Pose.WINDUP to listOf(R.drawable.enemy_can_attack_1, R.drawable.enemy_can_attack_2),
            Pose.ATTACK to listOf(R.drawable.enemy_can_attack_3, R.drawable.enemy_can_attack_4),   // 발사
            Pose.RECOVER to listOf(R.drawable.enemy_can_attack_5, R.drawable.enemy_can_attack_6)
        ),
        stats = UnitStats(maxHp = 70, attack = 16, range = 520f, speed = 40f, attackInterval = 3.6f),
        shellReward = 450,
        drawHeight = 180f,
        mortar = true,
        death = listOf(
            R.drawable.enemy_can_death_1, R.drawable.enemy_can_death_2, R.drawable.enemy_can_death_3,
            R.drawable.enemy_can_death_4, R.drawable.enemy_can_death_5, R.drawable.enemy_can_death_6
        )
    )

    val all = listOf(netBall, eliteNetBall, vinylJelly, rustDrum, toxicCan)
}
