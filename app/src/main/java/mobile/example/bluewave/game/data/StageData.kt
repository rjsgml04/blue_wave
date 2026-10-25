package mobile.example.bluewave.game.data

import androidx.annotation.DrawableRes
import mobile.example.bluewave.R

// 스테이지 팝업에 보여 줄 출현 적 한 종류
class EnemyPreview(
    val name: String,
    @param:DrawableRes val image: Int
)

// 스테이지 하나의 정보. 스테이지 선택 화면에서 블록을 누르면 이 정보로 팝업을 띄운다.
class StageInfo(
    val id: String,                    // 예: "1-1"
    val subtitle: String,              // 제목 옆 부제목
    val hint: String,                  // 팝업 아래 띠의 한 줄 안내
    val enemies: List<EnemyPreview>,   // 출현하는 적 (아군은 넣지 않는다)
    @param:DrawableRes val battleBackground: Int   // 전투 배경
) {
    // 팝업 제목. 예: "스테이지 1-1 : 첫 출동"
    val title: String get() = "스테이지 $id : $subtitle"
}

// 스테이지 목록. 지금은 1-1만 있다.
object Stages {
    // 1-1: 폐그물만 나온다.
    val stage1_1 = StageInfo(
        id = "1-1",
        subtitle = "첫 출동",
        hint = "적을 물리치고 깨끗한 바다를 지켜라!",
        enemies = listOf(
            EnemyPreview(Enemies.netBall.name, Enemies.netBall.frames.getValue(Pose.IDLE).first())
        ),
        battleBackground = R.drawable.background_battle_stage_1
    )
}
