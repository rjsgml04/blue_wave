package mobile.example.bluewave.game.data

import androidx.annotation.DrawableRes
import mobile.example.bluewave.R

// 스테이지 팝업에 보여 줄 출현 적 한 종류
class EnemyPreview(
    val name: String,
    @param:DrawableRes val image: Int
)

// 적 등장 규칙 하나: firstDelay초 뒤에 처음 나오고, 이후 interval초마다 나온다.
// statScale은 같은 적의 체력/공격 배율이다.
class EnemySpawn(
    val enemy: EnemyData,
    val firstDelay: Float,
    val interval: Float,
    val statScale: Float = 1f
)

// 스테이지 하나의 정보. 스테이지 선택 화면에서 블록을 누르면 이 정보로 팝업을 띄우고, 전투 화면이 이 정보로 전투를 꾸린다.
// 새 스테이지는 Stages에 StageInfo 하나를 추가하면 된다.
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
    val staminaCost: Int = 1,          // 전투를 시작할 때 드는 행동력
    val boss: BossData? = null,        // 레이드 보스 (있으면 적 성 대신 보스를 쓰러뜨리는 전투)
    val mapScale: Float = 1f,          // 맵 길이 배율 (1 또는 2)
    val firstClearPearl: Int = 0       // 레이드 첫 클리어 보너스 진주
) {
    val isRaid: Boolean get() = id == "raid"
    // 팝업 제목. 예: "스테이지 1-1 : 첫 출동"
    val title: String get() = if (isRaid) "보스 레이드 : $subtitle" else "스테이지 $id : $subtitle"

    // 팝업에 보여 줄 출현 적 (등장 규칙에서 종류별로 한 번씩)
    val enemies: List<EnemyPreview> = spawns.map { it.enemy }.distinctBy { it.id }
        .map { EnemyPreview(it.name, it.frames.getValue(Pose.IDLE).first()) } +
        listOfNotNull(boss?.let { EnemyPreview(it.name, it.move.first()) })
}

// 스테이지 목록. 1-1 ~ 3-3 (3-3은 보스전)
object Stages {
    // true면 선행 스테이지를 클리어하지 않아도 모두 들어갈 수 있다. (시연용. 해금 규칙을 되살리려면 false)
    const val UNLOCK_ALL = true

    fun isOpen(info: StageInfo): Boolean = UNLOCK_ALL || info.requires == null || PlayerData.isCleared(info.requires)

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

    // 1-2: 폐그물 + 비닐 해파리, 정예 폐그물 섞임. 1-1 클리어 시 열림
    val stage1_2 = StageInfo(
        id = "1-2",
        subtitle = "비닐 해파리의 습격",
        hint = "정예 폐그물이 쓰러지면 주변 아군이 그물에 묶인다!",
        battleBackground = R.drawable.background_battle_stage_1,
        enemyCastleHp = 800,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 25f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 10f, interval = 20f),
            EnemySpawn(Enemies.eliteNetBall, firstDelay = 25f, interval = 60f)
        ),
        rewardPearl = 150,
        rewardCoral = 80,
        requires = "1-1"
    )

    // 1-3: 녹슨 드럼통 첫 등장. 1-2 클리어 시 열림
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

    // 2-1: 1-3 클리어 시 열림. 클리어하면 창기사 구출
    val stage2_1 = StageInfo(
        id = "2-1",
        subtitle = "가라앉은 난파선",
        hint = "멀리서 독성 캔이 포탄을 쏜다! 갇혀 있던 창기사가 도움을 기다린다!",
        battleBackground = R.drawable.background_battle_stage_2,
        enemyCastleHp = 1200,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 20f, statScale = 1.3f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 8f, interval = 18f, statScale = 1.3f),
            EnemySpawn(Enemies.eliteNetBall, firstDelay = 40f, interval = 55f, statScale = 1.3f),
            EnemySpawn(Enemies.toxicCan, firstDelay = 25f, interval = 35f, statScale = 1.3f)
        ),
        rewardPearl = 200,
        rewardCoral = 120,
        requires = "1-3"
    )

    // 2-2: 독성 캔과 녹슨 드럼통이 함께 나온다.
    val stage2_2 = StageInfo(
        id = "2-2",
        subtitle = "독성 안개",
        hint = "독성 캔과 녹슨 드럼통이 함께 몰려온다!",
        battleBackground = R.drawable.background_battle_stage_2,
        enemyCastleHp = 1500,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 18f, statScale = 1.3f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 6f, interval = 16f, statScale = 1.3f),
            EnemySpawn(Enemies.toxicCan, firstDelay = 20f, interval = 30f, statScale = 1.3f),
            EnemySpawn(Enemies.rustDrum, firstDelay = 30f, interval = 38f, statScale = 1.2f)
        ),
        rewardPearl = 230,
        rewardCoral = 140,
        requires = "2-1"
    )

    // 2-3: 정예 폐그물이 다시 섞여 나온다.
    val stage2_3 = StageInfo(
        id = "2-3",
        subtitle = "쓰레기 산사태",
        hint = "정예 폐그물과 독성 캔이 한꺼번에 밀려온다!",
        battleBackground = R.drawable.background_battle_stage_2,
        enemyCastleHp = 1800,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 16f, statScale = 1.4f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 6f, interval = 15f, statScale = 1.4f),
            EnemySpawn(Enemies.eliteNetBall, firstDelay = 30f, interval = 45f, statScale = 1.4f),
            EnemySpawn(Enemies.toxicCan, firstDelay = 15f, interval = 26f, statScale = 1.4f),
            EnemySpawn(Enemies.rustDrum, firstDelay = 25f, interval = 34f, statScale = 1.3f)
        ),
        rewardPearl = 260,
        rewardCoral = 160,
        requires = "2-2"
    )

    // 3-1: 심해 입구. 모든 적이 한꺼번에 나온다.
    val stage3_1 = StageInfo(
        id = "3-1",
        subtitle = "심해의 입구",
        hint = "어둠 속에서 모든 적이 몰려온다!",
        battleBackground = R.drawable.background_battle_stage_2,
        enemyCastleHp = 2100,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 14f, statScale = 1.6f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 5f, interval = 14f, statScale = 1.6f),
            EnemySpawn(Enemies.rustDrum, firstDelay = 15f, interval = 30f, statScale = 1.5f),
            EnemySpawn(Enemies.toxicCan, firstDelay = 12f, interval = 22f, statScale = 1.5f),
            EnemySpawn(Enemies.eliteNetBall, firstDelay = 35f, interval = 40f, statScale = 1.5f)
        ),
        rewardPearl = 300,
        rewardCoral = 180,
        requires = "2-3"
    )

    // 3-2: 독성 캔의 집중 포격
    val stage3_2 = StageInfo(
        id = "3-2",
        subtitle = "어둠 속의 포격",
        hint = "독성 캔의 포탄이 쉴 새 없이 쏟아진다!",
        battleBackground = R.drawable.background_battle_stage_2,
        enemyCastleHp = 2400,
        spawns = listOf(
            EnemySpawn(Enemies.vinylJelly, firstDelay = 0f, interval = 12f, statScale = 1.7f),
            EnemySpawn(Enemies.netBall, firstDelay = 4f, interval = 14f, statScale = 1.7f),
            EnemySpawn(Enemies.toxicCan, firstDelay = 8f, interval = 16f, statScale = 1.7f),
            EnemySpawn(Enemies.rustDrum, firstDelay = 12f, interval = 26f, statScale = 1.6f),
            EnemySpawn(Enemies.eliteNetBall, firstDelay = 25f, interval = 35f, statScale = 1.6f)
        ),
        rewardPearl = 340,
        rewardCoral = 200,
        requires = "3-1"
    )

    // 3-3: 마지막 보스 사이버 레비아탄. 적 성 없이 보스를 쓰러뜨리면 승리
    val stage3_3 = StageInfo(
        id = "3-3",
        subtitle = "심해의 레비아탄",
        hint = "꼬리 후려치기 뒤에 곧바로 물대포가 날아온다!",
        battleBackground = R.drawable.background_battle_stage_2,
        enemyCastleHp = 0,
        spawns = listOf(
            EnemySpawn(Enemies.netBall, firstDelay = 0f, interval = 22f, statScale = 1.8f),
            EnemySpawn(Enemies.vinylJelly, firstDelay = 8f, interval = 20f, statScale = 1.8f),
            EnemySpawn(Enemies.toxicCan, firstDelay = 25f, interval = 35f, statScale = 1.7f),
            EnemySpawn(Enemies.eliteNetBall, firstDelay = 45f, interval = 60f, statScale = 1.7f)
        ),
        rewardPearl = 600,
        rewardCoral = 400,
        requires = "3-2",
        boss = Bosses.whale
    )

    // 스테이지 선택 화면이 id로 찾는다.
    val all = listOf(stage1_1, stage1_2, stage1_3, stage2_1, stage2_2, stage2_3, stage3_1, stage3_2, stage3_3)

    fun byId(id: String): StageInfo? = all.firstOrNull { it.id == id }
}
