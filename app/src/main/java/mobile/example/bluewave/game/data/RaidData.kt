package mobile.example.bluewave.game.data

import androidx.annotation.DrawableRes
import mobile.example.bluewave.R

// 보스. 오른쪽을 보는 그림 (적은 왼쪽으로 오므로 전투에서 뒤집어 그린다.)
// 패턴: 걷다가 아군이 닿으면 근접 공격(claw) -> 곧바로 원거리 범위 공격(breath) -> 휴식 -> 반복
class BossData(
    val name: String,
    val hp: Int,
    val speed: Float,
    val drawHeight: Float,
    val halfWidth: Float,          // 몸 가로 반폭 (아군 사거리를 가장자리 기준으로 잰다.)
    val clawDamage: Int,
    val clawRange: Float,          // 이 거리 안(몸 가장자리부터)에 아군이 들어오면 근접 공격을 시작한다.
    val breathDamage: Int,
    val breathRange: Float,        // 원거리 공격 피해/이펙트가 입에서 앞으로 닿는 거리
    val mouthX: Float,             // 입 위치 (몸 중심에서 앞 / 바닥 위)
    val mouthY: Float,
    val clawPointX: Float,         // 근접 공격이 닿는 자리 (몸 중심에서 앞)
    val ballScale: Float,          // 날아가는 이펙트 배율
    val clawSeconds: Float,
    val clawHitAt: Float,          // 근접 공격이 맞는 순간 (0~1)
    val breathSeconds: Float,
    val breathFireAt: Float,       // 원거리 공격이 나가는 순간 (0~1)
    val moveFps: Float,
    @param:DrawableRes val move: List<Int>,
    @param:DrawableRes val claw: List<Int>,
    @param:DrawableRes val breath: List<Int>,
    @param:DrawableRes val death: List<Int>,
    @param:DrawableRes val ball: List<Int>
)

object Bosses {
    private fun frames(vararg ids: Int) = ids.toList()

    // 레이드 보스: 오염된 심해룡 (앞발 -> 브레스)
    val dragon = BossData(
        name = "오염된 심해룡",
        hp = 3000,
        speed = 38f,
        drawHeight = 480f,
        halfWidth = 125f,
        clawDamage = 50,
        clawRange = 100f,
        breathDamage = 35,
        breathRange = 1300f,
        mouthX = 185f,
        mouthY = 212f,
        clawPointX = 190f,
        ballScale = 1.8f,
        clawSeconds = 1.0f,
        clawHitAt = 0.5f,
        breathSeconds = 1.6f,
        breathFireAt = 0.5f,
        moveFps = 10f,
        move = frames(
            R.drawable.enemy_dragon_move_1, R.drawable.enemy_dragon_move_2, R.drawable.enemy_dragon_move_3,
            R.drawable.enemy_dragon_move_4, R.drawable.enemy_dragon_move_5, R.drawable.enemy_dragon_move_6,
            R.drawable.enemy_dragon_move_7, R.drawable.enemy_dragon_move_8, R.drawable.enemy_dragon_move_9,
            R.drawable.enemy_dragon_move_10, R.drawable.enemy_dragon_move_11, R.drawable.enemy_dragon_move_12
        ),
        claw = frames(
            R.drawable.enemy_dragon_claw_1, R.drawable.enemy_dragon_claw_2, R.drawable.enemy_dragon_claw_3,
            R.drawable.enemy_dragon_claw_4, R.drawable.enemy_dragon_claw_5, R.drawable.enemy_dragon_claw_6
        ),
        breath = frames(
            R.drawable.enemy_dragon_breath_1, R.drawable.enemy_dragon_breath_2, R.drawable.enemy_dragon_breath_3,
            R.drawable.enemy_dragon_breath_4, R.drawable.enemy_dragon_breath_5, R.drawable.enemy_dragon_breath_6
        ),
        death = frames(
            R.drawable.enemy_dragon_death_1, R.drawable.enemy_dragon_death_2, R.drawable.enemy_dragon_death_3,
            R.drawable.enemy_dragon_death_4, R.drawable.enemy_dragon_death_5, R.drawable.enemy_dragon_death_6
        ),
        ball = frames(
            R.drawable.effect_dragon_breath_ball_1, R.drawable.effect_dragon_breath_ball_2, R.drawable.effect_dragon_breath_ball_3,
            R.drawable.effect_dragon_breath_ball_4, R.drawable.effect_dragon_breath_ball_5, R.drawable.effect_dragon_breath_ball_6
        )
    )

    // 3-3 마지막 보스: 사이버 레비아탄 (꼬리 후려치기 -> 오염 물대포)
    val whale = BossData(
        name = "사이버 레비아탄",
        hp = 4500,
        speed = 30f,
        drawHeight = 490f,
        halfWidth = 230f,
        clawDamage = 60,
        clawRange = 120f,
        breathDamage = 45,
        breathRange = 900f,
        mouthX = 270f,
        mouthY = 270f,
        clawPointX = 100f,
        ballScale = 2.0f,
        clawSeconds = 1.2f,
        clawHitAt = 0.67f,
        breathSeconds = 1.6f,
        breathFireAt = 0.33f,
        moveFps = 6f,
        move = frames(
            R.drawable.enemy_whale_move_1, R.drawable.enemy_whale_move_2, R.drawable.enemy_whale_move_3,
            R.drawable.enemy_whale_move_4, R.drawable.enemy_whale_move_5, R.drawable.enemy_whale_move_6
        ),
        claw = frames(
            R.drawable.enemy_whale_claw_1, R.drawable.enemy_whale_claw_2, R.drawable.enemy_whale_claw_3,
            R.drawable.enemy_whale_claw_4, R.drawable.enemy_whale_claw_5, R.drawable.enemy_whale_claw_6
        ),
        breath = frames(
            R.drawable.enemy_whale_breath_1, R.drawable.enemy_whale_breath_2, R.drawable.enemy_whale_breath_3,
            R.drawable.enemy_whale_breath_4, R.drawable.enemy_whale_breath_5, R.drawable.enemy_whale_breath_6
        ),
        death = frames(
            R.drawable.enemy_whale_death_1, R.drawable.enemy_whale_death_2, R.drawable.enemy_whale_death_3,
            R.drawable.enemy_whale_death_4, R.drawable.enemy_whale_death_5, R.drawable.enemy_whale_death_6
        ),
        ball = frames(
            R.drawable.effect_whale_ball_1, R.drawable.effect_whale_ball_2, R.drawable.effect_whale_ball_3,
            R.drawable.effect_whale_ball_4, R.drawable.effect_whale_ball_5, R.drawable.effect_whale_ball_6
        )
    )
}

object Raid {
    // 레이드 전투. 적 성 없이 보스를 쓰러뜨리면 승리. 맵은 2배 길다. (진주 300 + 산호 200, 첫 클리어는 진주 500 더. 하루 3회)
    val stage = StageInfo(
        id = "raid",
        subtitle = "오염된 심해룡",
        hint = "",
        battleBackground = R.drawable.background_battle_stage_2,
        enemyCastleHp = 0,
        spawns = emptyList(),
        rewardPearl = 300,
        rewardCoral = 200,
        boss = Bosses.dragon,
        mapScale = 2f,
        firstClearPearl = 500
    )
}
