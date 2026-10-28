package mobile.example.bluewave.game.data

import androidx.annotation.DrawableRes
import mobile.example.bluewave.R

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
    val knockbackHpRatio: Float = 0f, // 최대 체력의 이 비율이 깎일 때마다 뒤로 밀려남 (0 = 안 밀림, 요새는 0)
    val attackHits: Int = 1,          // 한 번 공격에 연달아 내는 타수
    val lastHitPush: Float = 0f,      // 마지막 타가 상대를 밀치는 거리 (0 = 안 밀침)
    val lastHitPushChance: Float = 1f // 마지막 타가 상대를 밀칠 확률 (0 ~ 1)
) {
    // 체력과 공격에 배율을 곱한 능력치 (스테이지 난이도, 수호자 레벨에 쓴다)
    fun scaled(scale: Float) = UnitStats(
        maxHp = (maxHp * scale + 0.5f).toInt(), attack = (attack * scale + 0.5f).toInt(), range = range, speed = speed,
        attackInterval = attackInterval, knockbackHpRatio = knockbackHpRatio, attackHits = attackHits, lastHitPush = lastHitPush,
        lastHitPushChance = lastHitPushChance
    )
}

// 수호자(아군 캐릭터) 한 명의 정보.
// unlocked가 false면 강화 화면 목록에 나오지 않는다. (뽑기가 생기면 Characters.unlock(id)로 연다.)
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
    unlocked: Boolean
) {
    var unlocked = unlocked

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
    val drawHeight: Float = 150f // 전투 화면에서 그림(캔버스)을 그리는 높이
)

object Characters {
    val all = listOf(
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
            stats = UnitStats(maxHp = 120, attack = 25, range = 222f, speed = 150f, attackInterval = 3.69f, knockbackHpRatio = 0.34f, attackHits = 2, lastHitPush = 148f, lastHitPushChance = 0.2f),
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
            unlocked = true   // 뽑기 구현 전까지 고정
        )
    )

    // 해당 등급에서 사용 가능한 수호자
    fun owned(grade: Grade): List<CharacterData> = all.filter { it.grade == grade && it.unlocked }

    // 뽑기에서 얻었을 때 호출
    fun unlock(id: String) {
        all.firstOrNull { it.id == id }?.unlocked = true
    }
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
        stats = UnitStats(maxHp = 60, attack = 8, range = 120f, speed = 60f, attackInterval = 1.5f, knockbackHpRatio = 0.5f),
        shellReward = 300
    )

    // 정예 폐그물: 일반 폐그물과 다른 개체. 그림은 같고 능력치(임시값)와 보라색 오라가 다르다.
    val eliteNetBall = EnemyData(
        id = "elite_net_ball",
        name = "정예 폐그물",
        frames = netBall.frames,
        stats = UnitStats(maxHp = 180, attack = 16, range = 120f, speed = 60f, attackInterval = 1.5f, knockbackHpRatio = 0.5f),
        shellReward = 600,
        elite = true
    )

    // 비닐 해파리: 몸을 오므렸다 펴며 떠다니고, 촉수에 힘을 모았다가 번개 촉수로 내리친다.
    // 공격 그림(WINDUP/RECOVER의 여러 장)은 동작 시간에 맞춰 차례로 넘어간다. (BattleScene.frameOf)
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
        stats = UnitStats(maxHp = 90, attack = 12, range = 150f, speed = 50f, attackInterval = 2f, knockbackHpRatio = 0.5f),
        shellReward = 400,
        drawHeight = 190f
    )

    val all = listOf(netBall, eliteNetBall, vinylJelly)
}
