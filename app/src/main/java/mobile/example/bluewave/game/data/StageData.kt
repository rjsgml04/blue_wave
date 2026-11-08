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
    val rewardCoral: Int,              // 승리 보상: 산호(강화 재화)
    val requires: String? = null,      // 먼저 클리어해야 하는 스테이지 id (없으면 처음부터 열려 있다)
    val staminaCost: Int = 1           // 전투를 시작할 때 드는 행동력
) {
    // 팝업 제목. 예: "스테이지 1-1 : 첫 출동"
    val title: String get() = "스테이지 $id : $subtitle"

    // 팝업에 보여 줄 출현 적 (등장 규칙에서 종류별로 한 번씩)
    val enemies: List<EnemyPreview> = spawns.map { it.enemy }.distinctBy { it.id }
        .map { EnemyPreview(it.name, it.frames.getValue(Pose.IDLE).first()) }
}

// 스테이지 목록. 1-1, 1-2, 1-3, 2-1이 있다.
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

    // 1-2: 폐그물과 비닐 해파리가 번갈아 나오고, 중간에 정예 폐그물이 한 번씩 낀다. 1-1을 클리어해야 열린다.
    val stage1_2 = StageInfo(
        id = "1-2",
        subtitle = "비닐 해파리의 습격",
        hint = "정예 폐그물이 쓰러지면 주변 아군이 그물에 묶인다!",
        battleBackground = R.drawable.background_battle_stage_1,
        enemyCastleHp = 800,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 25f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 10f, interval = 20f),
            EnemySpawn(Enemies.eliteNetBall, firstDelay = 45f, interval = 60f)
        ),
        rewardPearl = 150,
        rewardCoral = 80,
        requires = "1-1"
    )

    // 1-3: 녹슨 드럼통이 처음 나온다. 느리지만 단단해서 딜량이 필요하다. 1-2를 클리어해야 열린다.
    val stage1_3 = StageInfo(
        id = "1-3",
        subtitle = "녹슨 드럼통",
        hint = "느리지만 아주 단단한 녹슨 드럼통이 나타났다!",
        battleBackground = R.drawable.background_battle_stage_1,
        enemyCastleHp = 1000,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 22f, statScale = 1.15f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 12f, interval = 22f, statScale = 1.15f),
            EnemySpawn(Enemies.rustDrum, firstDelay = 18f, interval = 40f)
        ),
        rewardPearl = 180,
        rewardCoral = 100,
        requires = "1-2"
    )

    // 2-1: 1-3을 클리어해야 열린다. 클리어하면 창기사를 구출한다. (적은 지금까지 나온 3종을 더 강하게 세운다.)
    val stage2_1 = StageInfo(
        id = "2-1",
        subtitle = "가라앉은 난파선",
        hint = "갇혀 있던 창기사가 도움을 기다린다!",
        battleBackground = R.drawable.background_battle_stage_2,
        enemyCastleHp = 1200,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 20f, statScale = 1.3f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 8f, interval = 18f, statScale = 1.3f),
            EnemySpawn(Enemies.eliteNetBall, firstDelay = 40f, interval = 55f, statScale = 1.3f)
        ),
        rewardPearl = 200,
        rewardCoral = 120,
        requires = "1-3"
    )

    // 스테이지 선택 화면이 id로 찾는다.
    val all = listOf(stage1_1, stage1_2, stage1_3, stage2_1)

    fun byId(id: String): StageInfo? = all.firstOrNull { it.id == id }
}
