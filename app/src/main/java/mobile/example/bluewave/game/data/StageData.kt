package mobile.example.bluewave.game.data

import androidx.annotation.DrawableRes
import mobile.example.bluewave.R

// 스테이지 정보 팝업에 "이런 적이 나온다"고 보여 줄 적 한 종류.
// name: 화면에 표시할 이름, image: 전신 이미지
class EnemyPreview(
    val name: String,
    @param:DrawableRes val image: Int
)

// 스테이지 하나의 정보. 스테이지 선택 화면에서 블록을 누르면 이 정보로 팝업을 띄운다.
class StageInfo(
    val id: String,                    // 예: "1-1"
    val subtitle: String,              // 제목 옆에 붙는 짧은 부제목
    val hint: String,                  // 팝업 아래 띠에 적는 한 줄 안내
    val enemies: List<EnemyPreview>,   // 출현하는 적 목록 (적만! 아군은 넣지 않는다)
    @param:DrawableRes val battleBackground: Int   // 전투가 벌어지는 배경 그림
) {
    // 팝업 맨 위에 쓰는 제목. 예: "스테이지 1-1 : 첫 출동"
    val title: String get() = "스테이지 $id : $subtitle"
}

// 스테이지 정보 모음. 지금은 1-1만 있다. 다른 스테이지는 같은 방식으로 여기에 추가한다.
object Stages {
    // 1-1: 폐그물만 나온다. 적이 늘어나면 enemies에 EnemyPreview를 추가한다.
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
