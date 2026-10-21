package mobile.example.bluewave.game.data

import androidx.annotation.DrawableRes
import mobile.example.bluewave.R

// 캐릭터의 동작(포즈). 전투 화면에서 상태에 맞는 프레임 목록을 골라 쓴다.
enum class Pose { IDLE, MOVE, WINDUP, ATTACK, RECOVER }

// 수호자(내 캐릭터) 한 명의 정보.
// unlocked: 사용함(true) / 사용안함(false). 사용안함이면 강화 화면 목록에 나오지 않는다.
//           지금은 창기사를 사용함으로 고정해 두었고, 뽑기가 생기면 뽑았을 때 Characters.unlock(id)로 바꾼다.
class CharacterData(
    val id: String,
    val name: String,
    val grade: Grade,
    @param:DrawableRes val portrait: Int,        // 목록 카드에 쓰는 얼굴 초상화
    val frames: Map<Pose, List<Int>>,            // 포즈별 프레임 이미지
    unlocked: Boolean
) {
    var unlocked = unlocked

    // 상세 패널에 보여 주는 전체 모습 = 대기 포즈의 첫 프레임
    @DrawableRes
    val fullBody: Int = frames.getValue(Pose.IDLE).first()
}

// 적 한 종류의 정보. 적은 뽑기로 얻지 않으므로 사용함/사용안함 상태가 없다.
class EnemyData(
    val id: String,
    val name: String,
    val frames: Map<Pose, List<Int>>
)

object Characters {
    val all = listOf(
        CharacterData(
            id = "spear_knight",
            name = "창기사",
            grade = Grade.HERO,
            portrait = R.drawable.character_spear_knight_portrait,
            frames = mapOf(
                // f3은 눈을 감은 프레임이라 대기 동작에서 깜빡임으로 쓴다.
                Pose.IDLE to listOf(R.drawable.character_spear_knight_frame_2, R.drawable.character_spear_knight_frame_3, R.drawable.character_spear_knight_frame_4),
                Pose.MOVE to listOf(R.drawable.character_spear_knight_frame_4),
                Pose.WINDUP to listOf(R.drawable.character_spear_knight_frame_6),    // 기를 모으는 자세
                Pose.ATTACK to listOf(R.drawable.character_spear_knight_frame_7),    // 창 찌르기
                Pose.RECOVER to listOf(R.drawable.character_spear_knight_frame_8)    // 공격 후 자세
            ),
            unlocked = true   // 사용함 고정. 뽑기 개발 후에는 뽑았을 때만 true
        )
    )

    // 해당 등급에서 사용함인 수호자만
    fun owned(grade: Grade): List<CharacterData> = all.filter { it.grade == grade && it.unlocked }

    // 뽑기에서 나왔을 때 호출한다.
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
        )
    )

    val all = listOf(netBall)
}
