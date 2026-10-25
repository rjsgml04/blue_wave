package mobile.example.bluewave.game.data

import androidx.annotation.DrawableRes
import mobile.example.bluewave.R

// 스테이지 팝업에 보여 줄 출현 적 한 종류
class EnemyPreview(
    val name: String,
    @param:DrawableRes val image: Int
)

// 적 등장 규칙 하나: firstDelay초 뒤에 처음 나오고, 이후 interval초마다 나온다.
// statScale은 같은 적의 체력/공격 배율이다. (스테이지가 어려울수록 키운다)
class EnemySpawn(
    val enemy: EnemyData,
    val firstDelay: Float,
    val interval: Float,
    val statScale: Float = 1f
)

// 스테이지 하나의 정보. 스테이지 선택 화면에서 블록을 누르면 이 정보로 팝업을 띄우고, 전투 화면이 이 정보로 전투를 꾸린다.
// 새 스테이지는 Stages에 StageInfo 하나를 추가하면 된다. (적 종류, 등장 규칙, 배율, 성 체력, 보상만 정한다)
class StageInfo(
    val id: String,                    // 예: "1-1"
    val subtitle: String,              // 제목 옆 부제목
    val hint: String,                  // 팝업 아래 띠의 한 줄 안내
    @param:DrawableRes val battleBackground: Int,  // 전투 배경
    val enemyCastleHp: Int,            // 적 성 체력
    val spawns: List<EnemySpawn>,      // 적 등장 규칙
    val rewardPearl: Int,              // 승리 보상: 진주(뽑기 재화)
    val rewardCoral: Int               // 승리 보상: 산호(강화 재화)
) {
    // 팝업 제목. 예: "스테이지 1-1 : 첫 출동"
    val title: String get() = "스테이지 $id : $subtitle"

    // 팝업에 보여 줄 출현 적 (등장 규칙에서 종류별로 한 번씩)
    val enemies: List<EnemyPreview> = spawns.map { it.enemy }.distinctBy { it.id }
        .map { EnemyPreview(it.name, it.frames.getValue(Pose.IDLE).first()) }
}

// 스테이지 목록. 지금은 1-1만 있다.
object Stages {
    // 1-1: 폐그물만 나온다. 시작하자마자 한 마리, 이후 30초마다 한 마리.
    val stage1_1 = StageInfo(
        id = "1-1",
        subtitle = "첫 출동",
        hint = "적을 물리치고 깨끗한 바다를 지켜라!",
        battleBackground = R.drawable.background_battle_stage_1,
        enemyCastleHp = 500,
        spawns = listOf(EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 30f)),
        rewardPearl = 100,
        rewardCoral = 50
    )
}
