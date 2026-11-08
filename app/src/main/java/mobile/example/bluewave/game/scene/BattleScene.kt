package mobile.example.bluewave.game.scene

import mobile.example.bluewave.game.core.Gfx
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import mobile.example.bluewave.R
import mobile.example.bluewave.game.component.ContributionEntry
import mobile.example.bluewave.game.component.ContributionGraph
import mobile.example.bluewave.game.component.CurrencyIcon
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.CastleAttack
import mobile.example.bluewave.game.data.CharacterData
import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.DailyData
import mobile.example.bluewave.game.data.EnemySpawn
import mobile.example.bluewave.game.data.PlayerData
import mobile.example.bluewave.game.data.Pose
import mobile.example.bluewave.game.data.Team
import mobile.example.bluewave.game.data.UnitStats
import mobile.example.bluewave.game.data.StageInfo
import mobile.example.bluewave.game.effect.FishMotion
import mobile.example.bluewave.game.effect.KnightFx
import mobile.example.bluewave.game.effect.MermaidMotion
import mobile.example.bluewave.game.effect.SeaFx
import mobile.example.bluewave.game.effect.SpearKnightMotion
import mobile.example.bluewave.game.effect.TigerMotion
import mobile.example.bluewave.game.effect.UnitMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min

// 전투 화면. 가로로 긴 맵(아군 요새 ~ 적 요새)에서 아군과 적이 싸운다. 맵은 손가락으로 끌어 둘러본다.
// 진입: StageSelectScene 팝업의 "전투 시작" -> MainActivity.showBattle. 일시정지 팝업의 "스테이지 나가기"로 onBack().
// UI: 왼쪽 위 일시정지 / 오른쪽 위 조개 재화 / 가운데 아래 소환 칸(5x2)
// 끝: 적 요새가 무너지면 승리(진주/산호 보상), 아군 요새가 무너지면 패배. 결과 팝업의 "스테이지 나가기"로 onBack().
// 창기사: 달리기, 2연속 찌르기, 이펙트를 SpearKnightMotion(모션 데모와 같은 값)이 맡고, 입자는 KnightFx가 그린다.
//
// 좌표: 맵 좌표는 왼쪽 끝이 x=0, 오른쪽 끝이 x=MAP_WIDTH다.
//   cameraX는 화면 왼쪽 끝의 맵 좌표이고, zoom배 확대해서 보여 주므로 한 번에 맵의 일부만 보인다. (zoom은 두 손가락으로 바꾼다.)
//
// 배경: 그림 한 장을 좌우로 뒤집어 이어 붙여 길게 만든다. (이음새는 같은 자리가 맞닿아 끊기지 않는다.)
//   구간1 = 그림 0~50% (왼쪽 끝, 아군 요새) / 구간2 = 50~45% 뒤집음 (가운데) / 구간3 = 45~100% (오른쪽 끝, 적 요새)
class BattleScene(
    private val info: StageInfo,
    private val onBack: () -> Unit
) : Scene {

    private val background = Assets.bitmap(info.battleBackground)
    private val allyTower = Assets.bitmap(R.drawable.character_ally_tower)
    private val enemyCastle = Assets.bitmap(R.drawable.enemy_castle)

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    // 정예 폐그물의 그물 8컷: 던지기 / 펼쳐짐 / 덮임 / 정착 / 묶임 A / 묶임 B / 풀림 / 사라짐
    private val netFx = listOf(
        R.drawable.effect_net_1, R.drawable.effect_net_2, R.drawable.effect_net_3, R.drawable.effect_net_4,
        R.drawable.effect_net_5, R.drawable.effect_net_6, R.drawable.effect_net_7, R.drawable.effect_net_8
    ).map { Assets.bitmap(it) }
    private val netFxScale = NET_FX_HEIGHT / netFx[4].height   // 묶임 그림의 높이를 기준으로 모든 컷에 같은 배율
    private val lightningFrames = listOf(
        R.drawable.effect_lightning_frame_1, R.drawable.effect_lightning_frame_2,
        R.drawable.effect_lightning_frame_3, R.drawable.effect_lightning_frame_4,
        R.drawable.effect_lightning_frame_5, R.drawable.effect_lightning_frame_6,
        R.drawable.effect_lightning_frame_7, R.drawable.effect_lightning_frame_8
    ).map { Assets.bitmap(it) }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 0, 0, 0) }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 40f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // 요새가 서는 자리 (맵 좌표, 아래쪽이 바닥)
    private val allyRect = towerRect(allyTower.width, allyTower.height, ALLY_CENTER_X)
    private val enemyRect = towerRect(enemyCastle.width, enemyCastle.height, MAP_WIDTH - ALLY_CENTER_X)

    // ───────── 전투 유닛 ─────────
    // 아군/적/요새가 모두 BattleUnit이고 units에 담긴다. 반대 진영 중 가장 가까운 것을 공격한다.
    // 요새(structure)는 공격 대상이 되지만 움직이거나 공격하지 않고 넉백도 없다.
    // 포즈: MOVE(걷기) / IDLE(대기) / WINDUP(준비) -> ATTACK(피해) -> RECOVER(회복) -> IDLE
    // 넉백: 창기사의 마지막 타와 성 파도 공격에만 있다. 밀려나는 동안 공격이 끊기고 뒤로 밀려난다.
    private class BattleUnit(
        val team: Team,
        val id: String,
        val frames: Map<Pose, List<Int>>,
        val anchors: Map<Int, Float>,
        val stats: UnitStats,
        var x: Float,
        val structure: Boolean = false,
        val halfWidth: Float = 0f,   // 요새의 가로 반폭 (사거리를 가장자리 기준으로 재기 위함)
        val shellReward: Int = 0,    // 쓰러졌을 때 아군이 얻는 조개 (적만)
        val elite: Boolean = false,  // 정예 적 (보라색 오라)
        val drawHeight: Float = NET_HEIGHT,  // 적 그림을 그리는 높이
        val death: List<Int> = emptyList(),  // 쓰러질 때 보여 줄 그림 (없으면 바로 사라진다.)
        val plodFps: Float = 0f              // 0보다 크면 뚜벅뚜벅 걷는다.
    ) {
        // 한 걸음(그림 3컷)의 진행도 0~1. 발을 디딜 때 0, 한가운데 0.5
        val stepFrac: Float get() = (age * plodFps / 3f) % 1f
        var hp = stats.maxHp
        var pose = Pose.MOVE
        var poseTime = 0f        // 현재 포즈가 된 뒤 흐른 시간
        var age = 0f             // 생성된 뒤 흐른 시간
        var cooldown = 0f        // 다음 공격까지 남은 시간
        var target: BattleUnit? = null
        var slowTime = 0f        // 번개에 맞아 느려진 채로 남은 시간
        var bubbleSlowTime = 0f  // 물방울에 맞아 느려진 채로 남은 시간 (이동과 공격이 절반 속도)
        var lastHitBy: String? = null   // 마지막으로 이 유닛을 때린 아군 수호자 (처치 기록용, 성 공격이면 null)
        var netTime = 0f         // 그물에 묶여 꼼짝 못 하는 남은 시간
        var netFromX = 0f        // 그물이 날아온 자리 (쓰러진 정예의 x)
        var netFly = 0f          // 그물이 날아오는 데 걸리는 시간
        var knockTime = -1f      // 밀려나는 중이면 경과 시간 (-1 = 아님)
        var knockFromX = 0f      // 밀려나기 시작한 자리
        var knockDistance = 0f   // 이번에 밀려나는 거리
        var hitIndex = 0         // 이번 공격에서 낸 타수
        var stepPhase = 0f       // 걸음 진행도 (걸은 거리에 비례, 1 = 한 걸음)
        var deathTime = 0f       // 쓰러진 뒤 흐른 시간 (쓰러지는 동작을 보여 주는 동안만 쓴다.)
        var motion: UnitMotion? = null   // 모션이 있는 유닛(창기사, 물고기, 워 타이거, 인어)은 포즈 대신 이 모션이 동작과 이펙트를 맡는다.

        // 포즈 전환을 부드럽게 잇는 값
        var prevFrame = 0        // 직전 포즈의 마지막 그림 (새 그림 위에 서서히 지우며 겹친다)
        var fadeTime = 1f        // 포즈가 바뀐 뒤 경과 시간
        var lookX = 0f           // 동작에 따른 앞(+)/뒤(-) 쏠림 (맵 길이)
        var lookLean = 0f        // 동작에 따른 앞(+)/뒤(-) 기울기 (도)
        val dir: Float get() = if (team == Team.UNIT) 1f else -1f   // 아군은 오른쪽, 적은 왼쪽으로 간다.
    }

    // 창기사 이펙트 입자와, 찌르는 순간의 화면 흔들림/번쩍임 (데모 픽셀 / 0~0.16)
    private val knightScale = SpearKnightMotion.scaleFor(ALLY_HEIGHT)
    private val knightFx = KnightFx(knightScale)
    // 물방울 물고기가 쏘는 물방울. 대상을 향해 날아가 닿으면 피해를 주고, 일정 확률로 대상을 느리게 만든다.
    private class Bubble(
        var x: Float, var y: Float,
        var target: BattleUnit?,
        val damage: Int,
        val spread: Float,        // 처음 위아래로 퍼지는 정도 (날아갈수록 대상 쪽으로 모인다.)
        val maxRadius: Float,
        val ownerId: String       // 쏜 수호자 (기여도 기록용)
    ) {
        var r = BUBBLE_START_R
        var life = 0f
        var baseY = y
        var dead = false
    }
    private val bubbles = ArrayList<Bubble>()
    private val bubbleFx = SeaFx(0.3f)
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    // 이번 전투를 처음 클리어하면 구출되는 수호자 (결과 팝업에 알린다.)
    private val rescued = if (!PlayerData.isCleared(info.id)) Characters.rescuedBy(info.id) else emptyList()

    // 기여도 기록: 이번 판에 소환한 수호자 종류별 (딜량 = 준 피해, 처치 = 정화량, 받은 피해 = 보호량)
    private class Stat(val data: CharacterData) {
        var dealt = 0
        var kills = 0
        var taken = 0
    }
    private val contrib = LinkedHashMap<String, Stat>()
    private var enemyKills = 0   // 이번 판에 쓰러뜨린 적 (오늘의 수배서에 전투가 끝날 때 한 번 반영한다.)
    private var graph: ContributionGraph? = null   // 결과가 나면 만든다.

    private var shake = 0f
    private var flash = 0f
    private var time = 0f
    private val flashPaint = Paint().apply { color = Color.rgb(220, 250, 255) }

    private val units = ArrayList<BattleUnit>().apply {
        // 아군 성 체력은 기지 강화, 적 성 체력은 스테이지 정보를 따른다.
        add(BattleUnit(Team.UNIT, "ally_tower", emptyMap(), emptyMap(), towerStats(PlayerData.castleHp()), allyRect.centerX(), true, allyRect.width() / 2f))
        add(BattleUnit(Team.ENEMY, "enemy_castle", emptyMap(), emptyMap(), towerStats(info.enemyCastleHp), enemyRect.centerX(), true, enemyRect.width() / 2f))
    }
    private val corpses = ArrayList<BattleUnit>()   // 쓰러지는 동작을 보여 주는 중인 적

    // 녹슨 드럼통의 기름 뿌리기: 앞으로 튀는 기름방울과, 떨어진 자리에 번지는 기름 자국
    private class OilDrop(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float) { var life = 0f }
    private class OilSplat(val x: Float, val rx: Float, var age: Float)   // age < 0 이면 아직 안 번졌다.
    private val oilDrops = ArrayList<OilDrop>()
    private val oilSplats = ArrayList<OilSplat>()
    private val oilPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spawnTimers = FloatArray(info.spawns.size) { info.spawns[it].firstDelay }   // 등장 규칙별 남은 시간
    private val allyCastle = units[0]
    private val enemyCastleUnit = units[1]

    // 소환 칸의 수호자 (null = 빈 칸). 편성 기능 전까지 모든 수호자를 등급 높은 순으로 채운다.
    private val slotUnits = arrayOfNulls<CharacterData>(SLOT_COLS * SLOT_ROWS).also {
        Characters.all.sortedByDescending { c -> c.grade.ordinal }.take(it.size).forEachIndexed { i, c -> it[i] = c }   // 시험용: 얻지 않은 수호자도 전부 편성한다.
    }
    private val slotAreas = List(SLOT_COLS * SLOT_ROWS) { i ->
        PressArea { x, y -> !paused && result == null && slotUnits[i] != null && slotRect(i).contains(x, y) }
    }
    private val slotCooldown = FloatArray(SLOT_COLS * SLOT_ROWS)   // 칸별 남은 소환 쿨타임(초)
    private val slotFlash = FloatArray(SLOT_COLS * SLOT_ROWS)      // 쿨타임이 끝난 뒤 반짝이는 남은 시간
    private val slotRectCache = RectF()
    private val cdRect = RectF()
    private val boxRect = RectF()

    // 성 공격: 오른쪽 아래 버튼. 쿨타임이 끝나면 아군 성 앞의 적에게 피해를 주고 밀어낸다. (범위/공격력은 강화 화면의 성 탭)
    private val castleRange = PlayerData.castleRange().toFloat()
    private val castleAttack = PlayerData.castleAttack()
    private val castleType = PlayerData.castleAttackType()
    private val boltTargets = ArrayList<BattleUnit>()   // 번개가 떨어지는 중인 적 (닿으면 피해)
    private val boltXs = ArrayList<Float>()   // 번개가 내리치는 x (맵 좌표)
    private var castleCooldown = 0f
    private var castleFlash = 0f
    private var castleBlast = -1f   // 성 공격 이펙트 경과 시간 (-1 = 없음)
    private val castleBtnCx = WORLD_WIDTH - MARGIN - CASTLE_BTN_R
    private val castleBtnCy = WORLD_HEIGHT - MARGIN - CASTLE_BTN_R
    private val castleBtnArea = PressArea { x, y ->
        !paused && result == null && hypot(x - castleBtnCx, y - castleBtnCy) <= CASTLE_BTN_R * 1.1f
    }

    // 조개 레벨업 버튼: 왼쪽 아래
    private val shellUpRect = RectF(MARGIN, WORLD_HEIGHT - MARGIN - SHELL_UP_H, MARGIN + SHELL_UP_W, WORLD_HEIGHT - MARGIN)
    private val shellUpArea = PressArea { x, y -> !paused && result == null && shellUpRect.contains(x, y) }
    private var shellUpFlash = 0f

    private fun slotRect(i: Int): RectF {
        val l = summonPanel.left + SLOT_PAD + (i % SLOT_COLS) * (SLOT_SIZE + SLOT_GAP)
        val t = summonPanel.top + SLOT_PAD + (i / SLOT_COLS) * (SLOT_SIZE + SLOT_GAP)
        return slotRectCache.apply { set(l, t, l + SLOT_SIZE, t + SLOT_SIZE) }
    }

    // ───────── UI ─────────
    private val pauseCx = MARGIN + PAUSE_SIZE / 2f
    private val pauseCy = MARGIN + PAUSE_SIZE / 2f
    private val pauseButton = PressArea { x, y ->
        !paused && result == null && hypot(x - pauseCx, y - pauseCy) <= PAUSE_SIZE * 0.6f
    }
    private var paused = false

    // 결과 팝업: 승리/패배와 보상. 결과가 나면 전투는 멈춘다.
    private enum class Result { WIN, LOSE }
    private var result: Result? = null
    private val resultHeight = RESULT_H + if (rescued.isNotEmpty()) RESCUE_EXTRA_H else 0f
    private val resultPanel = RectF(
        RESULT_LEFT, (WORLD_HEIGHT - resultHeight) / 2f,
        RESULT_LEFT + RESULT_W, (WORLD_HEIGHT + resultHeight) / 2f
    )
    // 기여도 그래프 카드: 결과 패널 오른쪽
    private val graphRect = RectF(RESULT_LEFT + RESULT_W + 24f, 44f, WORLD_WIDTH - RESULT_LEFT, WORLD_HEIGHT - 44f)
    private val resultExit = RectF(
        resultPanel.centerX() - 170f, resultPanel.bottom - 120f, resultPanel.centerX() + 170f, resultPanel.bottom - 40f
    )
    private val resultExitArea = PressArea { x, y -> result != null && resultExit.contains(x, y) }

    // 일시정지 팝업: 가운데 창 + X(닫기) + "스테이지 나가기"
    private val pausePanel = RectF(
        (WORLD_WIDTH - PANEL_W) / 2f, (WORLD_HEIGHT - PANEL_H) / 2f,
        (WORLD_WIDTH + PANEL_W) / 2f, (WORLD_HEIGHT + PANEL_H) / 2f
    )
    private val pauseClose = RectF(pausePanel.right - 80f, pausePanel.top + 16f, pausePanel.right - 16f, pausePanel.top + 80f)
    private val pauseExit = RectF(
        pausePanel.centerX() - 170f, pausePanel.bottom - 120f, pausePanel.centerX() + 170f, pausePanel.bottom - 40f
    )
    private val closeArea = PressArea { x, y -> paused && pauseClose.contains(x, y) }
    private val exitArea = PressArea { x, y -> paused && pauseExit.contains(x, y) }

    // 조개 재화: 초당 shellRate개씩 차서 shellCapacity까지 모이고, 소환에 쓴다. (기지 강화로 바뀐다)
    private var shells = 0f
    private var shellLevel = 1   // 전투 중 올리는 조개 레벨 (1 ~ SHELL_MAX_LEVEL). 레벨마다 생산 속도와 총량이 조금씩 늘어난다.
    private val shellRate get() = PlayerData.shellPerSecond() * (1f + SHELL_RATE_BONUS * (shellLevel - 1))
    private val shellCapacity get() = PlayerData.shellCapacity() + SHELL_CAPACITY_BONUS * (shellLevel - 1)
    private val shellRect = RectF(WORLD_WIDTH - MARGIN - SHELL_W, MARGIN, WORLD_WIDTH - MARGIN, MARGIN + SHELL_H)
    // 성 체력: 화면에 고정해서 카메라가 어디를 보든 보인다. (왼쪽 = 아군 성, 오른쪽 = 적 성. 조개 표시 아래)
    private val allyHpRect = RectF(MARGIN, CASTLE_HP_TOP, MARGIN + CASTLE_HP_W, CASTLE_HP_TOP + CASTLE_HP_H)
    private val enemyHpRect = RectF(WORLD_WIDTH - MARGIN - CASTLE_HP_W, CASTLE_HP_TOP, WORLD_WIDTH - MARGIN, CASTLE_HP_TOP + CASTLE_HP_H)

    // 소환 칸: 가운데 아래, 5 x 2
    private val summonPanel = RectF().apply {
        val w = SLOT_COLS * SLOT_SIZE + (SLOT_COLS - 1) * SLOT_GAP + SLOT_PAD * 2
        val h = SLOT_ROWS * SLOT_SIZE + (SLOT_ROWS - 1) * SLOT_GAP + SLOT_PAD * 2
        set((WORLD_WIDTH - w) / 2f, WORLD_HEIGHT - 16f - h, (WORLD_WIDTH + w) / 2f, WORLD_HEIGHT - 16f)
    }

    private val uiPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val uiTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
    }

    // ───────── 카메라 ─────────
    private var cameraX = 0f              // 시작은 맨 왼쪽 (아군 요새)
    private var zoom = DEFAULT_ZOOM       // 두 손가락으로 MIN_ZOOM ~ MAX_ZOOM 사이에서 바꾼다.
    private val viewWidth get() = WORLD_WIDTH / zoom                // 한 번에 보이는 맵 구간 (가로)
    private val cameraY get() = FEET_Y - FEET_SCREEN_Y / zoom       // 세로는 땅에 고정: 줌이 바뀌어도 발이 화면의 같은 높이에 있다.
    private val maxCameraX get() = MAP_WIDTH - viewWidth

    private var dragging = false
    private var lastTouchX = 0f           // 직전 터치 x (월드 좌표)
    private var dragDelta = 0f            // 이번 프레임에 손가락이 움직인 거리
    private var cameraSpeed = 0f          // 손을 뗀 뒤 미끄러지는 속도 (맵 좌표/초)

    private val dst = RectF()
    private val src = Rect()

    // 이미지 비율을 유지해 높이를 TOWER_HEIGHT로 맞춘 사각형
    private fun towerRect(bitmapWidth: Int, bitmapHeight: Int, centerX: Float): RectF {
        val w = bitmapWidth * TOWER_HEIGHT / bitmapHeight
        return RectF(centerX - w / 2f, GROUND_Y - TOWER_HEIGHT, centerX + w / 2f, GROUND_Y)
    }

    override fun update(dt: Float) {
        if (result != null) {
            graph?.update(dt)
            return
        }
        if (paused) return
        time += dt
        updateSummon(dt)
        updateUnits(dt)
        if (dragging) {
            // 손가락이 오른쪽으로 가면 카메라는 왼쪽으로 간다.
            val moved = -dragDelta / zoom
            cameraX += moved
            // 손을 뗄 때 쓸 속도 (이전 값과 섞어 부드럽게)
            if (dt > 0f) cameraSpeed = cameraSpeed * 0.6f + (moved / dt) * 0.4f
            dragDelta = 0f
        } else {
            // 손을 뗀 뒤에는 미끄러지며 느려진다.
            cameraX += cameraSpeed * dt
            cameraSpeed *= exp(-5f * dt)
            if (kotlin.math.abs(cameraSpeed) < 5f) cameraSpeed = 0f
        }
        // 맵 밖으로 나가지 못하게 막는다.
        val clamped = cameraX.coerceIn(0f, maxCameraX)
        if (clamped != cameraX) cameraSpeed = 0f
        cameraX = clamped
    }

    private fun spawnEnemy(s: EnemySpawn) {
        val e = s.enemy
        units.add(BattleUnit(Team.ENEMY, e.id, e.frames, e.anchorX, e.stats.scaled(s.statScale), enemyRect.left, shellReward = e.shellReward, elite = e.elite, drawHeight = e.drawHeight, death = e.death, plodFps = e.plodFps))
    }

    // 조개 충전과 소환 쿨타임. 쿨타임이 끝나는 순간 칸이 한 번 반짝인다.
    private fun updateSummon(dt: Float) {
        shells = min(shellCapacity.toFloat(), shells + shellRate * dt)
        if (shellUpFlash > 0f) shellUpFlash = max(0f, shellUpFlash - dt)
        if (castleFlash > 0f) castleFlash = max(0f, castleFlash - dt)
        if (castleCooldown > 0f) {
            castleCooldown -= dt
            if (castleCooldown <= 0f) {
                castleCooldown = 0f
                castleFlash = FLASH_SECONDS
            }
        }
        if (castleBlast >= 0f) {
            castleBlast += dt
            // 번개는 줄기가 바닥에 닿는 순간에 피해를 준다.
            if (boltTargets.isNotEmpty() && castleBlast >= LIGHTNING_HIT_TIME) {
                for (u in boltTargets) {
                    if (u.hp <= 0) continue
                    u.lastHitBy = null   // 성 공격으로 잡으면 어느 수호자의 처치도 아니다.
                    hit(u, castleAttack * LIGHTNING_DAMAGE_MUL)
                    if (u.hp > 0) u.slowTime = PlayerData.lightningSlowSeconds()   // 살아남은 적은 잠깐 거의 멈춘다.
                }
                boltTargets.clear()
            }
            if (castleBlast >= BLAST_SECONDS) castleBlast = -1f
        }
        for (i in slotCooldown.indices) {
            if (slotFlash[i] > 0f) slotFlash[i] = max(0f, slotFlash[i] - dt)
            if (slotCooldown[i] > 0f) {
                slotCooldown[i] -= dt
                if (slotCooldown[i] <= 0f) {
                    slotCooldown[i] = 0f
                    slotFlash[i] = FLASH_SECONDS
                }
            }
        }
    }

    private fun speedOf(u: BattleUnit): Float = plodPulse(u) * when {
        u.slowTime > 0f -> LIGHTNING_SLOW_SPEED                       // 번개: 거의 멈춘다.
        u.bubbleSlowTime > 0f -> u.stats.speed * BUBBLE_SLOW_MUL      // 물방울: 절반 속도
        else -> u.stats.speed
    }

    // 뚜벅뚜벅 걷는 적은 발을 디딜 때 멈칫하고 걸음 가운데에서 가장 빠르다.
    private fun plodPulse(u: BattleUnit): Float {
        if (u.plodFps <= 0f || u.pose != Pose.MOVE) return 1f
        val s = sin(u.stepFrac * PI.toFloat())
        return 0.2f + 0.8f * s * s
    }

    // 쿨타임이 끝났고 조개가 충분하면 조개를 쓰고 소환한다.
    private fun trySummon(i: Int, c: CharacterData) {
        if (slotCooldown[i] > 0f || shells < c.summonCost) return
        shells -= c.summonCost
        slotCooldown[i] = c.summonCooldown
        summon(c)
    }

    // 다음 조개 레벨까지 드는 조개
    private fun shellUpCost() = SHELL_UP_COST_BASE + SHELL_UP_COST_STEP * shellLevel

    private fun tryShellLevelUp() {
        if (shellLevel >= SHELL_MAX_LEVEL || shells < shellUpCost()) return
        shells -= shellUpCost()
        shellLevel++
        shellUpFlash = FLASH_SECONDS
    }

    // 성 공격 (테스트용 기능): 성 가장자리에서 castleRange 안의 적 유닛에게 피해를 주고 뒤로 민다.
    // 파도: 범위 안의 모든 적을 때리고 민다. 번개: 범위 안에서 가장 가까운 적 LIGHTNING_TARGETS명에게 강한 피해.
    private fun fireCastle() {
        if (castleCooldown > 0f) return
        castleCooldown = CASTLE_COOLDOWN
        castleBlast = 0f
        val inRange = units.filter { it.team == Team.ENEMY && !it.structure && it.hp > 0 && it.x - allyRect.right <= castleRange }
        boltXs.clear()
        boltTargets.clear()
        if (castleType == CastleAttack.LIGHTNING) {
            for (u in inRange.sortedBy { it.x }.take(LIGHTNING_TARGETS)) {
                boltTargets.add(u)
                boltXs.add(u.x)
            }
            if (boltXs.isEmpty()) boltXs.add(allyRect.right + castleRange * 0.6f)   // 맞을 적이 없어도 한 줄기는 내리친다.
        } else {
            for (u in inRange) {
                u.lastHitBy = null
                hit(u, castleAttack)
                startKnockback(u, CASTLE_PUSH)
            }
        }
    }

    private fun summon(c: CharacterData) {
        // 수호자 레벨만큼 체력/공격이 강해진다.
        val u = BattleUnit(Team.UNIT, c.id, c.frames, c.anchorX, c.stats.scaled(PlayerData.characterScale(c.id)), allyRect.right)
        contrib.getOrPut(c.id) { Stat(c) }
        val motion = makeMotion(c, u)
        if (motion != null) {
            u.pose = Pose.IDLE   // 포즈는 쓰지 않는다. (몸 쏠림은 넉백에만 더해진다.)
            u.motion = motion
        }
        units.add(u)
    }

    // 수호자마다 고유한 모션. 피해를 주는 순간에 모션이 콜백을 부른다.
    private fun makeMotion(c: CharacterData, u: BattleUnit): UnitMotion? = when (c.id) {
        "spear_knight" -> SpearKnightMotion(c.frames, u.x, ALLY_HEIGHT, knightFx) { index -> knightHit(u, index) }
        "fish_1" -> FishMotion(
            Assets.bitmap(c.frames.getValue(Pose.IDLE).first()), shooter = false, unitWidth = FISH_1_WIDTH, demoScale = 0.95f, hover = FISH_HOVER,
            onHit = { unitHit(u, FISH_HIT_OFFSET) }, onShoot = { _, _, _ -> }
        )
        "fish_2" -> FishMotion(
            Assets.bitmap(c.frames.getValue(Pose.IDLE).first()), shooter = true, unitWidth = FISH_2_WIDTH, demoScale = 1.15f, hover = FISH_HOVER,
            mouthX = 428f, mouthY = 197f,
            onHit = { Float.NaN }, onShoot = { index, mx, my -> shootBubble(u, index, mx, my) }
        )
        "war_tiger" -> TigerMotion(c.frames) { unitHit(u, TIGER_HIT_OFFSET) }
        "mermaid" -> MermaidMotion(
            c.frames.getValue(Pose.IDLE).first(),
            listOf(
                R.drawable.effect_mermaid_dragon_1, R.drawable.effect_mermaid_dragon_2, R.drawable.effect_mermaid_dragon_3,
                R.drawable.effect_mermaid_dragon_4, R.drawable.effect_mermaid_dragon_5, R.drawable.effect_mermaid_dragon_6,
                R.drawable.effect_mermaid_dragon_7, R.drawable.effect_mermaid_dragon_8
            ),
            MERMAID_HEIGHT, u.x
        ) { unitHit(u, MERMAID_HIT_OFFSET) }
        else -> null
    }

    // 모션이 피해를 줄 순간: 피해를 주고, 타격 이펙트를 낼 x(맵 좌표)를 돌려준다. (대상 앞 offset 자리)
    private fun unitHit(u: BattleUnit, offset: Float): Float {
        val t = u.target
        strike(u)
        return if (t == null) Float.NaN else t.x - (if (t.structure) t.halfWidth else offset)
    }

    // 물방울 한 발: 입에서 나가 대상을 향해 날아간다. index마다 위/가운데/아래로 퍼졌다가 모인다.
    private fun shootBubble(u: BattleUnit, index: Int, mx: Float, my: Float) {
        val spread = (index - 1) * BUBBLE_SPREAD
        val max = BUBBLE_MAX_R[index.coerceIn(0, BUBBLE_MAX_R.lastIndex)]
        bubbles.add(Bubble(mx, my, u.target, u.stats.attack, spread, max, u.id))
    }

    private fun updateBubbles(dt: Float) {
        for (b in bubbles) {
            b.life += dt
            b.r = min(b.maxRadius, b.r + BUBBLE_GROW * dt)
            var t = b.target
            if (t == null || t.hp <= 0) {   // 대상이 쓰러졌으면 가장 가까운 다른 적으로 바꾼다.
                t = units.filter { it.team == Team.ENEMY && it.hp > 0 }.minByOrNull { abs(it.x - b.x) }
                b.target = t
            }
            if (t == null) {
                b.dead = true
                continue
            }
            val reach = t.halfWidth + BUBBLE_HIT_RANGE
            val aimY = GROUND_Y - BUBBLE_AIM_HEIGHT
            b.baseY += (aimY - b.baseY) * min(1f, dt * 3f)
            b.y = b.baseY + b.spread * exp(-b.life * 3.2f) + sin(b.life * 9f + b.spread) * 3f
            b.x += BUBBLE_SPEED * dt
            if (b.x >= t.x - reach) {   // 닿았다: 피해를 주고, 일정 확률로 슬로우를 건다.
                dealHit(b.ownerId, Team.UNIT, t, b.damage)
                if (kotlin.random.Random.nextFloat() < BUBBLE_SLOW_CHANCE) t.bubbleSlowTime = BUBBLE_SLOW_SECONDS
                bubbleFx.ring(b.x, b.y)
                bubbleFx.puff(b.x, b.y, 5, -1f)
                b.dead = true
            } else if (b.life > BUBBLE_LIFE) {
                b.dead = true
            }
        }
        bubbles.removeAll { it.dead }
        bubbleFx.update(dt)
    }

    private fun drawBubbles(g: Gfx) {
        for (b in bubbles) {
            bubbleFill.color = Color.argb(150, 190, 230, 248)
            g.circle(b.x, b.y, b.r, bubbleFill)
            bubbleFill.color = Color.argb(120, 110, 185, 220)
            g.circle(b.x + b.r * 0.15f, b.y + b.r * 0.15f, b.r * 0.7f, bubbleFill)
            bubbleStroke.color = Color.argb(240, 70, 140, 180)
            bubbleStroke.strokeWidth = 2.5f
            g.circle(b.x, b.y, b.r, bubbleStroke)
            bubbleFill.color = Color.argb(235, 255, 255, 255)
            g.circle(b.x - b.r * 0.38f, b.y - b.r * 0.38f, b.r * 0.22f, bubbleFill)
        }
        bubbleFx.draw(g)
    }

    // 느려진 유닛 표시: 발밑에 푸른 고리, 머리 위에 아래 화살표가 든 작은 물방울 배지 (끝나기 직전에 서서히 사라진다.)
    private fun drawSlowMark(g: Gfx, u: BattleUnit) {
        val left = max(u.slowTime, u.bubbleSlowTime)
        if (left <= 0f) return
        val ally = u.team == Team.UNIT
        val height = if (ally) ALLY_HEIGHT else u.drawHeight
        val feet = GROUND_Y + if (ally) 20f else 30f
        val a = if (left < SLOW_MARK_FADE) left / SLOW_MARK_FADE else 1f
        val pulse = 0.5f + 0.5f * sin(time * 6f)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 3f
        uiPaint.color = Color.argb((130 * a * (0.6f + 0.4f * pulse)).toInt(), 130, 215, 255)
        g.oval(u.x - 38f, feet - 7f, u.x + 38f, feet + 9f, uiPaint)

        val cx = u.x
        val cy = feet - height - 24f + sin(time * 4f) * 2f
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb((215 * a).toInt(), 28, 86, 150)
        g.circle(cx, cy, 13f, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 2.5f
        uiPaint.color = Color.argb((255 * a).toInt(), 150, 225, 255)
        g.circle(cx, cy, 13f, uiPaint)
        uiPaint.strokeWidth = 3f
        uiPaint.strokeCap = Paint.Cap.ROUND
        uiPaint.color = Color.argb((255 * a).toInt(), 225, 247, 255)
        g.line(cx - 6f, cy - 6f, cx, cy - 1f, uiPaint)
        g.line(cx, cy - 1f, cx + 6f, cy - 6f, uiPaint)
        g.line(cx - 6f, cy + 1f, cx, cy + 6f, uiPaint)
        g.line(cx, cy + 6f, cx + 6f, cy + 1f, uiPaint)
        uiPaint.strokeCap = Paint.Cap.BUTT
        uiPaint.style = Paint.Style.FILL
    }

    // 창기사가 찌르는 순간: 피해를 주고, 타격 이펙트를 낼 x(맵 좌표)를 돌려준다.
    private fun knightHit(u: BattleUnit, index: Int): Float {
        val t = u.target
        strike(u)
        return if (t == null) Float.NaN else t.x - (if (t.structure) t.halfWidth else 60f * knightScale)
    }

    private fun updateUnits(dt: Float) {
        for ((i, s) in info.spawns.withIndex()) {
            spawnTimers[i] -= dt
            if (spawnTimers[i] <= 0f) {
                spawnEnemy(s)
                spawnTimers[i] += s.interval
            }
        }
        for (u in units) {
            u.age += dt
            u.poseTime += dt
            u.cooldown -= dt * (if (u.bubbleSlowTime > 0f) BUBBLE_SLOW_MUL else 1f)   // 물방울에 맞으면 공격도 느려진다.
            if (u.slowTime > 0f) u.slowTime -= dt
            if (u.bubbleSlowTime > 0f) u.bubbleSlowTime -= dt
            if (u.netTime > 0f) u.netTime -= dt
            u.fadeTime += dt
        }
        for (u in units) if (u.hp > 0 && !u.structure) {
            updateUnit(u, dt)
            updateLook(u, dt)
        }
        for (u in units) {   // 쓰러진 적은 조개를 남긴다. (총량까지만 쌓인다)
            if (u.hp <= 0 && u.team == Team.ENEMY && !u.structure) {
                shells = min(shellCapacity.toFloat(), shells + u.shellReward)
                enemyKills++
                u.lastHitBy?.let { contrib[it]?.let { s -> s.kills++ } }   // 마지막으로 때린 수호자가 처치
            }
            if (u.hp <= 0 && u.elite) netNearbyAllies(u)
        }
        for (u in units) if (u.hp <= 0 && !u.structure && u.death.isNotEmpty()) {   // 쓰러지는 동작이 있는 적은 그 자리에서 한 번 보여 준다.
            u.pose = Pose.RECOVER
            u.lookX = 0f
            u.lookLean = 0f
            corpses.add(u)
        }
        units.removeAll { it.hp <= 0 && !it.structure }   // 체력이 다한 유닛은 사라진다. (요새는 남는다.)
        for (c in corpses) c.deathTime += dt
        corpses.removeAll { it.deathTime >= DEATH_TOTAL + DEATH_FADE }

        knightFx.update(dt * SpearKnightMotion.DEMO_SPEED)
        updateBubbles(dt)
        updateOil(dt)
        shake = 0f
        flash = 0f
        for (u in units) u.motion?.let {
            shake = max(shake, it.shake)
            flash = max(flash, it.flash)
        }
        checkResult()
    }

    // 드럼통이 기름을 뿌린다: 몸 앞(윗구멍)에서 대상 쪽으로 방울이 포물선을 그리며 날고, 대상 발치에 큰 기름 자국이 번진다.
    private fun spawnOil(u: BattleUnit) {
        val sx = u.x + u.dir * 70f
        val sy = GROUND_Y + 30f - u.drawHeight * 0.75f
        val tx = u.target?.x ?: (u.x + u.dir * u.stats.range)
        val dist = abs(tx - sx).coerceIn(140f, 420f)
        repeat(26) {
            val flight = 0.8f
            val vx = u.dir * dist * (0.55f + Math.random().toFloat() * 0.7f) / flight
            val vy = -(180f + Math.random().toFloat() * 260f)
            oilDrops.add(OilDrop(sx + u.dir * Math.random().toFloat() * 30f, sy + (Math.random().toFloat() - 0.5f) * 36f, vx, vy, 5f + Math.random().toFloat() * 11f))
        }
        oilSplats.add(OilSplat(tx, 95f, -0.35f))
    }

    private fun updateOil(dt: Float) {
        val ground = GROUND_Y + 28f
        for (d in oilDrops) {
            d.life += dt
            d.vy += OIL_GRAVITY * dt
            d.x += d.vx * dt
            d.y += d.vy * dt
            if (d.y >= ground && oilSplats.size < 40) {
                oilSplats.add(OilSplat(d.x, 12f + d.r * 1.6f, 0f))
                d.life = 99f
            }
        }
        oilDrops.removeAll { it.life > 2f }
        for (s in oilSplats) s.age += dt
        oilSplats.removeAll { it.age > OIL_SPLAT_SECONDS }
    }

    // 바닥에 번진 기름 자국 (유닛 뒤에 깐다.)
    private fun drawOilSplats(g: Gfx) {
        val y = GROUND_Y + 30f
        for (s in oilSplats) {
            if (s.age < 0f) continue
            val grow = min(1f, s.age / 0.18f)
            val fade = 1f - (s.age / OIL_SPLAT_SECONDS).let { it * it }
            val rx = s.rx * (0.4f + 0.6f * grow)
            val ry = rx * 0.26f
            oilPaint.color = Color.argb((215 * fade).toInt(), 22, 18, 28)
            g.oval(s.x - rx, y - ry, s.x + rx, y + ry, oilPaint)
            oilPaint.color = Color.argb((110 * fade).toInt(), 110, 90, 150)   // 기름 위의 무지갯빛 번들거림
            g.oval(s.x - rx * 0.55f, y - ry * 0.7f, s.x + rx * 0.2f, y - ry * 0.1f, oilPaint)
        }
    }

    // 날아가는 기름방울 (유닛 앞에 그린다.)
    private fun drawOilDrops(g: Gfx) {
        for (d in oilDrops) {
            if (d.life > 1.9f) continue
            oilPaint.color = Color.rgb(20, 16, 26)
            g.circle(d.x, d.y, d.r, oilPaint)
            oilPaint.color = Color.argb(170, 190, 200, 235)
            g.circle(d.x - d.r * 0.3f, d.y - d.r * 0.3f, d.r * 0.3f, oilPaint)
        }
    }

    // 정예 적이 쓰러지면 주변 아군이 그물에 묶인다.
    private fun netNearbyAllies(dead: BattleUnit) {
        for (o in units) {
            if (o.team != Team.UNIT || o.structure || o.hp <= 0) continue
            if (abs(o.x - dead.x) <= ELITE_NET_RANGE) {
                o.netTime = ELITE_NET_SECONDS
                o.netFromX = dead.x
                o.netFly = max(NET_FLY_MIN, abs(o.x - dead.x) / NET_FLY_SPEED)
            }
        }
    }

    // 요새 체력이 다하면 전투가 끝난다. 승리하면 보상을 한 번만 준다.
    private fun checkResult() {
        if (units.first { it.structure && it.team == Team.ENEMY }.hp <= 0) {
            result = Result.WIN
            PlayerData.markCleared(info.id)
            DailyData.addKills(enemyKills)
            DailyData.addClear()
            PlayerData.add(Currency.PEARL, info.rewardPearl)
            PlayerData.add(Currency.CORAL, info.rewardCoral)
            buildGraph()
        } else if (units.first { it.structure && it.team == Team.UNIT }.hp <= 0) {
            result = Result.LOSE
            DailyData.addKills(enemyKills)
            buildGraph()
        }
    }

    // 결과 화면의 기여도 그래프: 소환한 수호자별 기록. 졌으면 원인 힌트 한 줄을 붙인다.
    private fun buildGraph() {
        val entries = contrib.values.map { ContributionEntry(it.data.name, it.data.portrait, it.dealt, it.kills, it.taken) }
        graph = ContributionGraph(entries, if (result == Result.LOSE) defeatHint() else null, graphRect)
    }

    private fun defeatHint(): String {
        val list = contrib.values.toList()
        if (list.isEmpty()) return "수호자를 한 번도 소환하지 못했어요. 조개가 모이면 바로 소환해 보세요"
        val taken = list.sumOf { it.taken }
        val top = list.maxBy { it.taken }
        return if (taken > 0 && top.taken * 2 >= taken) {
            "${top.data.name}이(가) 가장 많이 맞았어요. 앞에서 버텨 줄 수호자를 함께 써 보세요"
        } else {
            "적에게 준 피해가 부족했어요. 딜량이 높은 수호자를 더 소환해 보세요"
        }
    }

    // 포즈에 맞는 쏠림/기울기로 부드럽게 다가간다. (준비: 뒤로 / 공격: 앞으로 / 달리기: 앞으로 기욺 / 넉백: 뒤로)
    private fun updateLook(u: BattleUnit, dt: Float) {
        var x = 0f
        var lean = 0f
        when {
            u.knockTime >= 0f -> { x = -KNOCK_PULL; lean = -KNOCK_LEAN }
            u.pose == Pose.WINDUP -> { x = -WINDUP_PULL; lean = -WINDUP_LEAN }
            u.pose == Pose.ATTACK -> { x = LUNGE; lean = LUNGE_LEAN }
            u.pose == Pose.MOVE -> lean = RUN_TILT
        }
        val k = 1f - exp(-LOOK_EASE * dt)
        u.lookX += (x - u.lookX) * k
        u.lookLean += (lean - u.lookLean) * k
    }

    // 현재 그림. 대기는 첫 그림이 기본이고 둘째 그림은 눈 깜빡임에만 쓴다.
    // 공격 동작(준비/공격/회복)에 그림이 여러 장이면 동작 시간에 맞춰 차례로 넘긴다.
    private fun frameOf(u: BattleUnit, pose: Pose): Int {
        val frames = u.frames.getValue(pose)
        if (pose == Pose.IDLE && frames.size > 1) {
            return if (u.age % BLINK_PERIOD < BLINK_SECONDS) frames[1] else frames[0]
        }
        if (frames.size > 1 && (pose == Pose.WINDUP || pose == Pose.ATTACK || pose == Pose.RECOVER)) {
            val seconds = when (pose) {
                Pose.WINDUP -> WINDUP_SECONDS
                Pose.ATTACK -> ATTACK_SECONDS
                else -> RECOVER_SECONDS
            }
            return frames[min(frames.size - 1, (u.poseTime / seconds * frames.size).toInt())]
        }
        val fps = if (pose == Pose.MOVE) (if (u.plodFps > 0f) u.plodFps else MOVE_FPS) else IDLE_FPS
        return frames[(u.age * fps).toInt() % frames.size]
    }

    // 두 유닛 사이의 거리 (요새는 가장자리 기준)
    private fun gap(a: BattleUnit, b: BattleUnit): Float = max(0f, abs(a.x - b.x) - a.halfWidth - b.halfWidth)

    // 피해를 주고 기록한다. 아군이 때리면 딜량(그리고 마지막 타격자), 적이 아군을 때리면 맞은 쪽의 보호량.
    // 실제로 깎인 양만 센다. (남은 체력보다 큰 피해는 남은 체력까지만)
    private fun dealHit(ownerId: String, ownerTeam: Team, t: BattleUnit, damage: Int) {
        val real = damage.coerceIn(0, max(0, t.hp))
        hit(t, damage)
        if (ownerTeam == Team.UNIT) {
            contrib[ownerId]?.let { it.dealt += real }
            if (t.team == Team.ENEMY && !t.structure) t.lastHitBy = ownerId
        } else if (t.team == Team.UNIT && !t.structure) {
            contrib[t.id]?.let { it.taken += real }
        }
    }

    // 피해를 준다. (맞아서 밀려나지는 않는다. 밀치기는 창기사의 마지막 타와 성 파도 공격만 한다.)
    private fun hit(t: BattleUnit, damage: Int) {
        t.hp -= damage
    }

    // 대상을 distance만큼 밀어내고 하던 공격을 끊는다. (이미 밀리는 중이면 더 먼 거리를 따른다)
    private fun startKnockback(t: BattleUnit, distance: Float) {
        if (t.structure || t.hp <= 0) return
        t.knockDistance = if (t.knockTime >= 0f) max(distance, t.knockDistance) else distance
        t.knockTime = 0f
        t.knockFromX = t.x
        t.hitIndex = 0
        setPose(t, Pose.IDLE)
    }

    // 공격 한 타. 마지막 타는 상대를 밀친다.
    private fun strike(u: BattleUnit) {
        u.hitIndex++
        val t = u.target
        if (t == null || t.hp <= 0 || gap(u, t) > u.stats.range * HIT_MARGIN) return
        dealHit(u.id, u.team, t, u.stats.attack)
        if (u.hitIndex >= u.stats.attackHits && u.stats.lastHitPush > 0f && !t.structure && t.hp > 0 &&
            Math.random() < u.stats.lastHitPushChance
        ) {
            startKnockback(t, u.stats.lastHitPush)
        }
    }

    // 밀려나는 동안 처음엔 빠르게, 끝으로 갈수록 느리게 뒤로 간다. (두 요새 사이에서만)
    private fun updateKnockback(u: BattleUnit, dt: Float) {
        u.knockTime += dt
        val p = min(1f, u.knockTime / KNOCKBACK_SECONDS)
        val ease = 1f - (1f - p) * (1f - p)
        u.x = (u.knockFromX - u.dir * u.knockDistance * ease).coerceIn(allyRect.right, enemyRect.left)
        if (p >= 1f) u.knockTime = -1f
    }

    private fun setPose(u: BattleUnit, pose: Pose) {
        if (u.pose != pose) {
            u.prevFrame = frameOf(u, u.pose)   // 직전 그림을 기억해 서서히 지운다.
            u.fadeTime = 0f
            u.pose = pose
            u.poseTime = 0f
        }
    }

    // 모션이 있는 유닛(창기사, 물고기, 워 타이거, 인어): 달리기 / 공격 / 대기를 모션이 맡는다. 여기서는 언제 무엇을 할지만 정한다.
    private fun updateMotionUnit(u: BattleUnit, m: UnitMotion, dt: Float) {
        m.extraX = u.lookX
        m.extraLean = u.lookLean
        val bottom = GROUND_Y + 20f
        if (u.knockTime >= 0f) {   // 밀려나는 동안 공격 동작은 끊긴다.
            m.interrupt()
            updateKnockback(u, dt)
            m.update(dt, u.x, bottom, false, u.stepPhase)
            return
        }
        if (u.netTime > 0f) {   // 그물에 묶이면 공격 동작이 끊기고 제자리에서 꼼짝 못 한다.
            m.interrupt()
            u.hitIndex = 0
            m.update(dt, u.x, bottom, false, u.stepPhase)
            return
        }
        if (m.attacking) {   // 시작한 공격은 끝까지 진행한다.
            m.update(dt, u.x, bottom, false, u.stepPhase)
            return
        }
        val target = nearestOpponent(u)
        if (target != null && gap(u, target) <= u.stats.range) {
            if (u.cooldown <= 0f) {   // 사거리 안: 멈춰서 공격한다. 쿨타임 중에는 대기한다.
                u.target = target
                u.hitIndex = 0
                u.cooldown = u.stats.attackInterval
                m.startAttack(gap(u, target))
            }
            m.update(dt, u.x, bottom, false, u.stepPhase)
        } else {
            val stopX = enemyRect.left - ALLY_STOP_GAP
            val next = min(u.x + u.dir * speedOf(u) * dt, stopX)
            val moving = next != u.x
            u.stepPhase += abs(next - u.x) / RUN_STEP_LENGTH
            u.x = next
            m.update(dt, u.x, bottom, moving, u.stepPhase)
        }
    }

    private fun updateUnit(u: BattleUnit, dt: Float) {
        val motion = u.motion
        if (motion != null) {
            updateMotionUnit(u, motion, dt)
            return
        }
        if (u.knockTime >= 0f) {
            updateKnockback(u, dt)
            return
        }
        if (u.netTime > 0f) {
            u.hitIndex = 0
            setPose(u, Pose.IDLE)
            return
        }
        // 공격 동작은 시작하면 끝까지 진행한다.
        when (u.pose) {
            // 연타는 2타째부터 짧게 준비한다.
            Pose.WINDUP -> if (u.poseTime >= (if (u.hitIndex > 0) COMBO_WINDUP_SECONDS else WINDUP_SECONDS)) {
                setPose(u, Pose.ATTACK)
                strike(u)   // 이 순간 피해
                if (u.id == "rust_drum") spawnOil(u)
            }
            Pose.ATTACK -> if (u.poseTime >= ATTACK_SECONDS) {
                setPose(u, if (u.hitIndex < u.stats.attackHits) Pose.WINDUP else Pose.RECOVER)
            }
            Pose.RECOVER -> if (u.poseTime >= RECOVER_SECONDS) setPose(u, Pose.IDLE)
            else -> {}
        }
        if (u.pose == Pose.WINDUP || u.pose == Pose.ATTACK || u.pose == Pose.RECOVER) return

        val target = nearestOpponent(u)
        if (target != null && gap(u, target) <= u.stats.range) {
            // 사거리 안: 멈춰서 공격한다. 쿨타임 중에는 대기한다.
            if (u.cooldown <= 0f) {
                u.target = target
                u.hitIndex = 0
                u.cooldown = u.stats.attackInterval
                setPose(u, Pose.WINDUP)
            } else {
                setPose(u, Pose.IDLE)
            }
        } else {
            // 대상이 멀다: 상대 요새 쪽으로 걷고, 요새 앞에서 멈춘다.
            val stopX = if (u.team == Team.UNIT) enemyRect.left - ALLY_STOP_GAP else allyRect.right + NET_STOP_GAP
            val next = u.x + u.dir * speedOf(u) * dt
            val clamped = if (u.team == Team.UNIT) min(next, stopX) else max(next, stopX)
            val moving = clamped != u.x
            u.stepPhase += abs(clamped - u.x) / RUN_STEP_LENGTH   // 걸은 거리에 맞춰 다리를 움직인다. (발 미끄러짐 방지)
            u.x = clamped
            setPose(u, if (moving) Pose.MOVE else Pose.IDLE)
        }
    }

    // 반대 진영에서 가장 가까운 살아 있는 유닛 (없으면 null)
    private fun nearestOpponent(u: BattleUnit): BattleUnit? {
        var best: BattleUnit? = null
        var bestDist = Float.MAX_VALUE
        for (o in units) {
            if (o.team == u.team || o.hp <= 0) continue
            val d = gap(u, o)
            if (d < bestDist) {
                best = o
                bestDist = d
            }
        }
        return best
    }

    private fun drawUnits(g: Gfx) {
        drawOilSplats(g)
        for (c in corpses) drawCorpse(g, c)
        for (u in units) if (!u.structure) drawUnit(g, u)   // 요새는 drawTower로 그린다.
        drawOilDrops(g)
        for (u in units) if (!u.structure) drawSlowMark(g, u)
        drawBubbles(g)
        knightFx.draw(g)
        drawCastleBlast(g)
    }

    // 성 공격 이펙트: 성 앞 바닥에서 충격파 고리가 범위 끝까지 퍼진다. (p: 0 시작 ~ 1 끝)
    private fun drawCastleBlast(g: Gfx) {
        if (castleBlast < 0f) return
        if (castleType == CastleAttack.LIGHTNING) {
            drawLightning(g)
            return
        }
        val p = castleBlast / BLAST_SECONDS
        val fade = 1f - p
        val x0 = allyRect.right
        val rx = castleRange * (0.15f + 0.85f * p)
        val ry = 38f + 46f * p
        val cy = GROUND_Y + 6f
        g.save()
        boxRect.set(x0, 0f, x0 + castleRange + 80f, WORLD_HEIGHT)
        g.clipRect(boxRect)   // 성 안쪽으로는 번지지 않는다.
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb((70 * fade).toInt(), 150, 235, 255)
        g.oval(x0 - rx, cy - ry, x0 + rx, cy + ry, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 12f * fade + 2f
        uiPaint.color = Color.argb((255 * fade).toInt(), 190, 245, 255)
        g.oval(x0 - rx, cy - ry, x0 + rx, cy + ry, uiPaint)
        uiPaint.strokeWidth = 5f * fade + 1f
        uiPaint.color = Color.argb((200 * fade).toInt(), 255, 255, 255)
        g.oval(x0 - rx * 0.82f, cy - ry * 0.82f, x0 + rx * 0.82f, cy + ry * 0.82f, uiPaint)
        g.restore()
    }

    // 번개 이펙트: 스프라이트 8컷이 하늘에서 적 위치까지 내리꽂히고, 맞은 자리에서 불꽃이 퍼지며 사라진다.
    // 그림의 번개 줄기 끝(LIGHTNING_HIT_Y)이 적 발밑에 닿도록 놓는다.
    private fun drawLightning(g: Gfx) {
        val index = (castleBlast / BLAST_SECONDS * lightningFrames.size).toInt().coerceIn(0, lightningFrames.size - 1)
        val bmp = lightningFrames[index]
        val s = LIGHTNING_SCALE
        for (bx in boltXs) {
            dst.set(bx - bmp.width * s / 2f, GROUND_Y - LIGHTNING_HIT_Y * s, bx + bmp.width * s / 2f, GROUND_Y - LIGHTNING_HIT_Y * s + bmp.height * s)
            g.bitmap(bmp, null, dst, bitmapPaint)
        }
    }

    // 성 체력 표시(화면 고정): 위 줄에 이름과 "현재 / 최대", 아래에 체력 바. 체력이 30% 이하면 바가 붉게 깜빡인다.
    private fun drawCastleHp(g: Gfx, c: BattleUnit, r: RectF, label: String, accent: Int) {
        drawPanelBox(g, r, 16f, accent)
        val ratio = (c.hp.toFloat() / c.stats.maxHp).coerceIn(0f, 1f)
        uiTextPaint.textSize = 24f
        uiTextPaint.textAlign = Paint.Align.LEFT
        uiTextPaint.color = accent
        g.text(label, r.left + 18f, r.top + 26f, uiTextPaint, shadow = true)
        uiTextPaint.textAlign = Paint.Align.RIGHT
        uiTextPaint.color = Color.WHITE
        g.text("${max(0, c.hp)} / ${c.stats.maxHp}", r.right - 18f, r.top + 26f, uiTextPaint, shadow = true)
        val l = r.left + 14f
        val rr = r.right - 14f
        val top = r.bottom - 22f
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(170, 0, 0, 0)
        g.roundRect(l, top, rr, top + 11f, 5.5f, uiPaint)
        if (ratio > 0f) {
            val low = ratio <= 0.3f
            uiPaint.color = if (low) Color.rgb(255, (70 + 70 * (0.5f + 0.5f * sin(time * 9f))).toInt(), 60) else accent
            g.roundRect(l, top, l + (rr - l) * ratio, top + 11f, 5.5f, uiPaint)
        }
        uiTextPaint.textAlign = Paint.Align.CENTER
    }

    // 공통 패널: 반투명 남색 바탕 + 위쪽 밝은 띠 + 테두리
    private fun drawPanelBox(g: Gfx, r: RectF, radius: Float, accent: Int = Color.rgb(140, 215, 245)) {
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(190, 0, 28, 58)
        g.roundRect(r, radius, uiPaint)
        uiPaint.color = Color.argb(36, 255, 255, 255)
        g.roundRect(r.left + 4f, r.top + 4f, r.right - 4f, r.top + r.height() * 0.42f, max(2f, radius - 4f), uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 3f
        uiPaint.color = accent
        g.roundRect(r, radius, uiPaint)
        uiPaint.style = Paint.Style.FILL
    }

    private fun drawUnit(g: Gfx, u: BattleUnit) {
        val motion = u.motion
        if (motion != null) {
            motion.draw(g)
            drawNetOn(g, u)
            return
        }
        if (u.elite) drawEliteAura(g, u)
        drawFrame(g, u, frameOf(u, u.pose), 255)
        // 포즈가 바뀐 직후에는 직전 그림을 위에 겹쳐 서서히 지운다. (뚝 끊겨 보이는 것을 막는다)
        if (u.fadeTime < FADE_SECONDS) drawFrame(g, u, u.prevFrame, ((1f - u.fadeTime / FADE_SECONDS) * 255f).toInt())
        drawNetOn(g, u)
    }

    // 그물에 묶인 유닛 위에 그물 그림을 겹친다. (그물코는 투명해서 유닛이 비쳐 보인다.)
    //   날아가기(1) -> 펼쳐짐(2) -> 덮임(3) -> 정착(4) -> 묶임(5, 6 번갈아) -> 풀림(7) -> 사라짐(8, 서서히 투명)
    private fun drawNetOn(g: Gfx, u: BattleUnit) {
        if (u.netTime <= 0f) return
        val age = ELITE_NET_SECONDS - u.netTime   // 그물이 걸린 뒤 흐른 시간
        val fly = u.netFly
        val ground = GROUND_Y + 20f
        val top = ground - ALLY_HEIGHT * 1.05f    // 펼쳐진 그물이 유닛 위에 걸리는 높이
        var cx = u.x
        var y = ground      // 그림의 아래(바닥) 또는 가운데(공중) 높이
        var floating = false
        var flip = false
        var alpha = 255
        val index: Int
        if (age < fly) {   // 정예가 쓰러진 자리에서 날아온다. (오른쪽에서 왼쪽으로)
            val p = age / fly
            cx = u.netFromX + (u.x - u.netFromX) * p
            y = ground - NET_HEIGHT * 0.5f + (top - (ground - NET_HEIGHT * 0.5f)) * p - sin(p * PI.toFloat()) * 40f
            floating = true
            flip = true
            index = 0
        } else {
            val t = age - fly
            when {
                u.netTime <= NET_FADE_SECONDS -> { index = 7; alpha = (u.netTime / NET_FADE_SECONDS * 255f).toInt() }
                u.netTime <= NET_BREAK_SECONDS -> index = 6
                t < NET_SPREAD_SECONDS -> { index = 1; y = top; floating = true }
                t < NET_SPREAD_SECONDS + NET_COVER_SECONDS -> index = 2
                t < NET_SPREAD_SECONDS + NET_COVER_SECONDS + NET_SETTLE_SECONDS -> index = 3
                else -> index = 4 + ((t / NET_STRUGGLE_SECONDS).toInt() and 1)   // 묶임 5, 6 번갈아 (갇힌 유닛이 버둥대는 느낌)
            }
        }
        val bmp = netFx[index]
        val w = bmp.width * netFxScale
        val h = bmp.height * netFxScale
        dst.set(cx - w / 2f, if (floating) y - h / 2f else y - h, cx + w / 2f, if (floating) y + h / 2f else y)
        bitmapPaint.alpha = alpha
        g.save()
        if (flip) g.scale(-1f, 1f, cx, 0f)
        g.bitmap(netFx[index], null, dst, bitmapPaint)
        g.restore()
        bitmapPaint.alpha = 255
    }

    // 정예 적의 보라색 오라: 몸 뒤에서 숨 쉬듯 일렁이는 빛 두 겹과 위로 올라가는 불씨
    private fun drawEliteAura(g: Gfx, u: BattleUnit) {
        val cx = u.x + u.dir * u.lookX
        val cy = GROUND_Y + 30f - NET_HEIGHT * 0.5f
        val pulse = 0.5f + 0.5f * sin(u.age * 2f * PI.toFloat() / 1.4f)
        g.glow(cx, cy, NET_HEIGHT * (0.95f + 0.12f * pulse), Color.argb(110, 150, 60, 230))
        g.glow(cx, cy, NET_HEIGHT * (0.55f + 0.08f * pulse), Color.argb(130, 205, 130, 255))
        for (i in 0 until 5) {
            val t = (u.age * 0.5f + i * 0.2f) % 1f   // 0 = 발치, 1 = 머리 위
            val px = cx + sin(u.age * 2f + i * 1.7f) * NET_HEIGHT * 0.3f
            val py = GROUND_Y + 30f - t * NET_HEIGHT * 1.2f
            g.glow(px, py, 9f, Color.argb(((1f - t) * 200f).toInt(), 220, 160, 255))
        }
    }

    // 쓰러지는 적: 그림이 차례로 넘어가고(앞뒤 그림은 섞는다.), 끝까지 간 뒤 서서히 사라진다.
    private fun drawCorpse(g: Gfx, u: BattleUnit) {
        val n = u.death.size
        var i = 0
        var start = 0f
        while (i < n - 1 && u.deathTime >= start + DEATH_STEPS[min(i, DEATH_STEPS.lastIndex)]) {
            start += DEATH_STEPS[min(i, DEATH_STEPS.lastIndex)]
            i++
        }
        val fade = if (u.deathTime > DEATH_TOTAL) 1f - (u.deathTime - DEATH_TOTAL) / DEATH_FADE else 1f
        val a = (255 * fade.coerceIn(0f, 1f)).toInt()
        drawFrame(g, u, u.death[i], a)
        if (i < n - 1) {
            val len = DEATH_STEPS[min(i, DEATH_STEPS.lastIndex)]
            val k = ((u.deathTime - start) / len - 0.5f) / 0.5f   // 컷의 뒤쪽 절반에서 다음 그림이 겹쳐 나온다.
            if (k > 0f) drawFrame(g, u, u.death[i + 1], (a * k.coerceIn(0f, 1f)).toInt())
        }
    }

    private fun drawFrame(g: Gfx, u: BattleUnit, frame: Int, alpha: Int) {
        val bmp = Assets.bitmap(frame)
        // 배율은 걷기 그림 높이 기준으로 모든 포즈에 똑같이 쓴다. (그림마다 크기가 다르다)
        val ref = Assets.bitmap(u.frames.getValue(Pose.MOVE).first())
        val height = if (u.team == Team.UNIT) ALLY_HEIGHT else u.drawHeight
        // 뚜벅뚜벅: 걸음 가운데에서 몸이 살짝 들렸다가 발을 디디며 내려앉는다.
        val stomp = if (u.plodFps > 0f && u.pose == Pose.MOVE) 7f * sin(u.stepFrac * PI.toFloat()) else 0f
        val bottom = GROUND_Y + (if (u.team == Team.UNIT) 20f else 30f) - stomp
        val s = height / ref.height
        val ax = u.anchors[frame] ?: (bmp.width / 2f)
        // 대기 중에는 숨 쉬듯 발 기준으로 늘었다 줄어든다.
        val breath = if (u.pose == Pose.IDLE) 1f + BREATH_AMOUNT * sin(u.age * 2f * PI.toFloat() / BREATH_SECONDS) else 1f
        g.save()
        g.translate(u.x + u.dir * u.lookX, bottom)
        g.rotate(u.dir * u.lookLean, 0f, 0f)   // 발을 축으로 기운다.
        if (u.dir < 0f) g.scale(-1f, 1f)       // 그림은 오른쪽을 보므로 적은 뒤집는다.
        g.scale(s, s * breath)
        dst.set(-ax, -bmp.height.toFloat(), bmp.width - ax, 0f)
        bitmapPaint.alpha = alpha
        g.bitmap(bmp, null, dst, bitmapPaint)
        bitmapPaint.alpha = 255
        g.restore()
    }

    override fun draw(g: Gfx) {
        // 맵: 확대하고 카메라만큼 옮긴 좌표계
        g.save()
        if (shake > 0f) {   // 창기사가 강하게 찌르면 화면이 흔들린다. (가장자리가 비지 않게 살짝 확대)
            val pad = 1f + shake * 0.0012f
            g.scale(pad, pad, WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f)
            g.translate(sin(time * 38f) * shake * 0.5f, cos(time * 31f) * shake * 0.35f)
        }
        g.scale(zoom, zoom)
        g.translate(-cameraX, -cameraY)

        drawBackground(g)
        drawTower(g, allyTower, allyRect)
        drawTower(g, enemyCastle, enemyRect)
        drawUnits(g)
        g.restore()
        if (flash > 0f) {
            flashPaint.alpha = (flash * 255f).toInt()
            g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, flashPaint)
        }

        // 화면 고정 요소 (제목, UI, 미니맵)
        g.text(info.title, WORLD_WIDTH / 2f, 70f, titlePaint, shadow = true)
        drawMiniMap(g)
        drawPauseButton(g)
        drawShells(g)
        drawCastleHp(g, allyCastle, allyHpRect, "아군 성", Color.rgb(90, 220, 200))
        drawCastleHp(g, enemyCastleUnit, enemyHpRect, "적 성", Color.rgb(255, 120, 90))
        drawSummonPanel(g)
        drawShellUp(g)
        drawCastleButton(g)
        if (result != null) drawResultPopup(g) else if (paused) drawPausePopup(g)
    }

    // 결과 팝업: 승리면 받은 보상을 보여 준다.
    private fun drawResultPopup(g: Gfx) {
        val win = result == Result.WIN
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(150, 0, 0, 0)
        g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, uiPaint)

        uiPaint.color = Color.rgb(20, 70, 110)
        g.roundRect(resultPanel, 28f, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 5f
        uiPaint.color = if (win) Color.rgb(255, 215, 110) else Color.rgb(150, 220, 250)
        g.roundRect(resultPanel, 28f, uiPaint)

        uiTextPaint.textAlign = Paint.Align.CENTER
        uiTextPaint.textSize = 62f
        uiTextPaint.color = if (win) Color.rgb(255, 225, 130) else Color.WHITE
        g.text(if (win) "승리!" else "패배...", resultPanel.centerX(), resultPanel.top + 100f, uiTextPaint, shadow = true)
        uiTextPaint.color = Color.WHITE

        if (win) {
            drawReward(g, Currency.PEARL, info.rewardPearl, resultPanel.top + 175f)
            drawReward(g, Currency.CORAL, info.rewardCoral, resultPanel.top + 245f)
            if (rescued.isNotEmpty()) {   // 처음 클리어해서 수호자를 구출했다.
                uiTextPaint.textAlign = Paint.Align.CENTER
                uiTextPaint.textSize = 40f
                uiTextPaint.color = Color.rgb(255, 225, 130)
                g.text(rescued.joinToString(", ") { it.name } + " 구출!", resultPanel.centerX(), resultPanel.top + 330f, uiTextPaint, shadow = true)
                uiTextPaint.textSize = 30f
                uiTextPaint.color = Color.WHITE
                g.text("이제 전투에서 사용할 수 있어요", resultPanel.centerX(), resultPanel.top + 378f, uiTextPaint, shadow = true)
            }
        } else {
            uiTextPaint.textSize = 40f
            g.text("다시 도전해 보세요", resultPanel.centerX(), resultPanel.top + 205f, uiTextPaint, shadow = true)
        }

        uiPaint.style = Paint.Style.FILL
        uiPaint.color = if (resultExitArea.pressed) Color.rgb(210, 120, 30) else Color.rgb(245, 150, 40)
        g.roundRect(resultExit, resultExit.height() / 2f, uiPaint)
        uiTextPaint.textSize = 40f
        val fm = uiTextPaint.fontMetrics
        g.text("스테이지 나가기", resultExit.centerX(), resultExit.centerY() - (fm.ascent + fm.descent) / 2f, uiTextPaint, shadow = true)

        graph?.draw(g)
    }

    // "아이콘 +개수" 한 줄 (가운데 정렬)
    private fun drawReward(g: Gfx, c: Currency, amount: Int, y: Float) {
        CurrencyIcon.draw(g, c, resultPanel.centerX() - 90f, y, 22f)
        uiTextPaint.textSize = 44f
        uiTextPaint.textAlign = Paint.Align.LEFT
        val fm = uiTextPaint.fontMetrics
        g.text("${c.label} +$amount", resultPanel.centerX() - 50f, y - (fm.ascent + fm.descent) / 2f, uiTextPaint, shadow = true)
        uiTextPaint.textAlign = Paint.Align.CENTER
    }

    // 일시정지 버튼
    private fun drawPauseButton(g: Gfx) {
        val r = PAUSE_SIZE / 2f * (if (pauseButton.pressed) 0.92f else 1f)
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(150, 0, 30, 60)
        g.circle(pauseCx, pauseCy, r, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 4f
        uiPaint.color = Color.WHITE
        g.circle(pauseCx, pauseCy, r, uiPaint)
        uiPaint.style = Paint.Style.FILL
        val h = r * 0.42f
        val w = r * 0.14f
        dst.set(pauseCx - r * 0.3f - w, pauseCy - h, pauseCx - r * 0.3f + w, pauseCy + h)
        g.roundRect(dst, 5f, uiPaint)
        dst.set(pauseCx + r * 0.3f - w, pauseCy - h, pauseCx + r * 0.3f + w, pauseCy + h)
        g.roundRect(dst, 5f, uiPaint)
    }

    // 재화 표시: 조개 아이콘 + 개수
    private fun drawShells(g: Gfx) {
        drawPanelBox(g, shellRect, SHELL_H / 2f)
        drawShellIcon(g, shellRect.left + SHELL_H / 2f + 4f, shellRect.centerY() + SHELL_H * 0.12f, SHELL_H * 0.36f)
        // "현재 / 총량": 총량(생산 가능한 최대치)은 작게 오른쪽에 붙인다.
        uiTextPaint.textAlign = Paint.Align.RIGHT
        uiTextPaint.textSize = 26f
        uiTextPaint.color = Color.rgb(170, 225, 240)
        val capText = "/ $shellCapacity"
        val baseline = shellRect.centerY() + 10f
        g.text(capText, shellRect.right - 26f, baseline, uiTextPaint, shadow = true)
        val capW = uiTextPaint.measureText(capText)
        uiTextPaint.textSize = 44f
        uiTextPaint.color = Color.WHITE
        g.text(shells.toInt().toString(), shellRect.right - 26f - capW - 10f, baseline + 6f, uiTextPaint, shadow = true)
    }

    // 조개 아이콘 (cx, cy = 경첩 자리, r = 반지름)
    private fun drawShellIcon(g: Gfx, cx: Float, cy: Float, r: Float) {
        dst.set(cx - r, cy - r, cx + r, cy + r)
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.rgb(255, 196, 214)
        g.arc(dst, 180f, 180f, uiPaint)   // 위쪽 반원
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 2.5f
        uiPaint.color = Color.rgb(210, 110, 150)
        for (i in 1..4) {                                // 부챗살 줄무늬
            val a = Math.toRadians(180.0 + 36.0 * i)
            g.line(cx, cy, cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat(), uiPaint)
        }
    }

    // 소환 칸
    private fun drawSummonPanel(g: Gfx) {
        drawPanelBox(g, summonPanel, 18f)
        for (row in 0 until SLOT_ROWS) for (col in 0 until SLOT_COLS) {
            val l = summonPanel.left + SLOT_PAD + col * (SLOT_SIZE + SLOT_GAP)
            val t = summonPanel.top + SLOT_PAD + row * (SLOT_SIZE + SLOT_GAP)
            dst.set(l, t, l + SLOT_SIZE, t + SLOT_SIZE)
            uiPaint.style = Paint.Style.FILL
            uiPaint.color = Color.argb(120, 120, 200, 235)
            g.roundRect(dst, 10f, uiPaint)

            // 수호자가 있으면 초상화를 칸 모양으로 잘라 넣고 등급 색 테두리를 두른다.
            val idx = row * SLOT_COLS + col
            val unit = slotUnits[idx]
            if (unit != null) {
                g.save()
                g.clipRoundRect(dst, 10f)
                g.bitmap(Assets.bitmap(unit.portrait), null, dst, bitmapPaint)
                if (slotAreas[idx].pressed) {
                    uiPaint.color = Color.argb(70, 0, 0, 0)
                    g.roundRect(dst, 10f, uiPaint)
                }
                if (slotCooldown[idx] > 0f) drawCooldown(g, dst, slotCooldown[idx], unit.summonCooldown)
                if (slotFlash[idx] > 0f) {   // 쿨타임이 끝난 순간의 반짝임
                    uiPaint.style = Paint.Style.FILL
                    uiPaint.color = Color.argb((170 * slotFlash[idx] / FLASH_SECONDS).toInt(), 255, 255, 255)
                    g.rect(dst, uiPaint)
                }
                g.restore()
            }
            uiPaint.style = Paint.Style.STROKE
            uiPaint.strokeWidth = 3f
            uiPaint.color = unit?.grade?.color ?: Color.argb(200, 220, 245, 255)
            g.roundRect(dst, 10f, uiPaint)
            if (unit != null) {
                if (slotFlash[idx] > 0f) {   // 바깥으로 번지는 흰 테두리
                    val k = slotFlash[idx] / FLASH_SECONDS
                    val e = (1f - k) * 10f
                    uiPaint.strokeWidth = 3f + 5f * k
                    uiPaint.color = Color.argb((255 * k).toInt(), 255, 255, 255)
                    g.roundRect(dst.left - e, dst.top - e, dst.right + e, dst.bottom + e, 10f + e, uiPaint)
                }
                // 소환에 드는 조개 (모자라면 붉게)
                uiTextPaint.textAlign = Paint.Align.RIGHT
                uiTextPaint.textSize = 22f
                uiTextPaint.color = if (shells >= unit.summonCost) Color.WHITE else Color.rgb(255, 120, 110)
                g.text(unit.summonCost.toString(), dst.right - 5f, dst.bottom - 5f, uiTextPaint, shadow = true)
                uiTextPaint.color = Color.WHITE
            }
        }
    }

    // 조개 레벨업 버튼(왼쪽 아래): 레벨과 다음 레벨까지의 조개. 살 수 있으면 금빛 테두리가 깜빡인다.
    private fun drawShellUp(g: Gfx) {
        val r = shellUpRect
        val maxed = shellLevel >= SHELL_MAX_LEVEL
        val can = !maxed && shells >= shellUpCost()
        drawPanelBox(g, r, 20f, if (can) Color.rgb(255, 210, 100) else Color.rgb(140, 215, 245))
        if (can) {
            val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.2f)
            uiPaint.style = Paint.Style.STROKE
            uiPaint.strokeWidth = 4f
            uiPaint.color = Color.argb((40 + 110 * pulse).toInt(), 255, 220, 120)
            g.roundRect(r.left - 5f, r.top - 5f, r.right + 5f, r.bottom + 5f, 24f, uiPaint)
        }
        if (shellUpArea.pressed) {
            uiPaint.style = Paint.Style.FILL
            uiPaint.color = Color.argb(80, 0, 0, 0)
            g.roundRect(r, 20f, uiPaint)
        }
        uiTextPaint.textAlign = Paint.Align.CENTER
        uiTextPaint.color = Color.WHITE
        uiTextPaint.textSize = 26f
        g.text(if (maxed) "조개 Lv.$shellLevel MAX" else "조개 Lv.$shellLevel", r.centerX(), r.top + 38f, uiTextPaint, shadow = true)
        uiTextPaint.textSize = 18f
        uiTextPaint.color = Color.rgb(170, 225, 240)
        g.text("생산 · 총량 증가", r.centerX(), r.top + 62f, uiTextPaint, shadow = true)
        if (!maxed) {
            drawShellIcon(g, r.centerX() - 40f, r.top + 96f, 14f)
            uiTextPaint.textAlign = Paint.Align.LEFT
            uiTextPaint.textSize = 28f
            uiTextPaint.color = if (shells >= shellUpCost()) Color.WHITE else Color.rgb(255, 120, 110)
            g.text(shellUpCost().toString(), r.centerX() - 18f, r.top + 104f, uiTextPaint, shadow = true)
        }
        uiTextPaint.textAlign = Paint.Align.CENTER
        uiTextPaint.color = Color.WHITE
        if (shellUpFlash > 0f) {
            val k = shellUpFlash / FLASH_SECONDS
            uiPaint.style = Paint.Style.FILL
            uiPaint.color = Color.argb((150 * k).toInt(), 255, 255, 255)
            g.roundRect(r, 20f, uiPaint)
        }
    }

    // 성 공격 버튼(오른쪽 아래): 쿨타임 동안 부채꼴과 남은 초가 보이고, 끝나면 한 번 반짝인다.
    private fun drawCastleButton(g: Gfx) {
        val cx = castleBtnCx
        val cy = castleBtnCy
        val r = CASTLE_BTN_R * (if (castleBtnArea.pressed) 0.94f else 1f)
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(80, 0, 0, 0)
        g.circle(cx, cy + 6f, r, uiPaint)
        uiPaint.color = Color.argb(230, 62, 28, 12)
        g.circle(cx, cy, r, uiPaint)
        uiPaint.color = Color.argb(46, 255, 200, 120)
        g.circle(cx, cy - r * 0.2f, r * 0.72f, uiPaint)

        // 아이콘: 터지는 불꽃
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 5f
        uiPaint.strokeCap = Paint.Cap.ROUND
        uiPaint.color = Color.rgb(255, 220, 120)
        for (i in 0 until 8) {
            val a = i * (PI.toFloat() / 4f)
            g.line(cx + cos(a) * r * 0.2f, cy - r * 0.2f + sin(a) * r * 0.2f, cx + cos(a) * r * 0.46f, cy - r * 0.2f + sin(a) * r * 0.46f, uiPaint)
        }
        uiPaint.strokeCap = Paint.Cap.BUTT
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.rgb(255, 245, 210)
        g.circle(cx, cy - r * 0.2f, r * 0.13f, uiPaint)
        uiTextPaint.textAlign = Paint.Align.CENTER
        uiTextPaint.textSize = 22f
        uiTextPaint.color = Color.WHITE
        g.text("성 공격", cx, cy + r * 0.74f, uiTextPaint, shadow = true)

        if (castleCooldown > 0f) {
            val remain = castleCooldown / CASTLE_COOLDOWN
            cdRect.set(cx - r, cy - r, cx + r, cy + r)
            uiPaint.color = Color.argb(170, 0, 15, 30)
            g.arc(cdRect, -90f + 360f * (1f - remain), 360f * remain, uiPaint)
            uiTextPaint.textSize = 38f
            val fm = uiTextPaint.fontMetrics
            g.text(ceil(castleCooldown).toInt().toString(), cx, cy - (fm.ascent + fm.descent) / 2f, uiTextPaint, shadow = true)
        }
        val ready = castleCooldown <= 0f
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 5f
        uiPaint.color = if (ready) Color.rgb(255, 170, 60) else Color.rgb(150, 110, 70)
        g.circle(cx, cy, r, uiPaint)
        if (castleFlash > 0f) {
            val k = castleFlash / FLASH_SECONDS
            uiPaint.strokeWidth = 3f + 6f * k
            uiPaint.color = Color.argb((255 * k).toInt(), 255, 255, 255)
            g.circle(cx, cy, r + (1f - k) * 14f, uiPaint)
            uiPaint.style = Paint.Style.FILL
            uiPaint.color = Color.argb((150 * k).toInt(), 255, 255, 255)
            g.circle(cx, cy, r, uiPaint)
        }
    }

    // 쿨타임: 12시에서 시계 방향으로 어두운 부채꼴이 줄어들고 가운데에 남은 초가 보인다. (칸 모양 클립 안에서 호출)
    private fun drawCooldown(g: Gfx, box: RectF, left: Float, total: Float) {
        val r = SLOT_SIZE * 0.75f   // 칸 모서리까지 덮는 반지름
        cdRect.set(box.centerX() - r, box.centerY() - r, box.centerX() + r, box.centerY() + r)
        val remain = left / total
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(165, 0, 15, 30)
        g.arc(cdRect, -90f + 360f * (1f - remain), 360f * remain, uiPaint)
        uiTextPaint.textAlign = Paint.Align.CENTER
        uiTextPaint.textSize = 34f
        val fm = uiTextPaint.fontMetrics
        g.text(ceil(left).toInt().toString(), box.centerX(), box.centerY() - (fm.ascent + fm.descent) / 2f, uiTextPaint, shadow = true)
    }

    // 일시정지 팝업
    private fun drawPausePopup(g: Gfx) {
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(150, 0, 0, 0)
        g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, uiPaint)

        uiPaint.color = Color.rgb(20, 70, 110)
        g.roundRect(pausePanel, 28f, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 5f
        uiPaint.color = Color.rgb(150, 220, 250)
        g.roundRect(pausePanel, 28f, uiPaint)

        uiTextPaint.textAlign = Paint.Align.CENTER
        uiTextPaint.textSize = 54f
        g.text("일시정지", pausePanel.centerX(), pausePanel.top + 100f, uiTextPaint, shadow = true)

        uiPaint.style = Paint.Style.FILL
        uiPaint.color = if (closeArea.pressed) Color.rgb(160, 60, 60) else Color.rgb(205, 80, 80)
        g.circle(pauseClose.centerX(), pauseClose.centerY(), pauseClose.width() / 2f, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 7f
        uiPaint.strokeCap = Paint.Cap.ROUND
        uiPaint.color = Color.WHITE
        val d = pauseClose.width() * 0.2f
        g.line(pauseClose.centerX() - d, pauseClose.centerY() - d, pauseClose.centerX() + d, pauseClose.centerY() + d, uiPaint)
        g.line(pauseClose.centerX() + d, pauseClose.centerY() - d, pauseClose.centerX() - d, pauseClose.centerY() + d, uiPaint)
        uiPaint.strokeCap = Paint.Cap.BUTT

        uiPaint.style = Paint.Style.FILL
        uiPaint.color = if (exitArea.pressed) Color.rgb(210, 120, 30) else Color.rgb(245, 150, 40)
        g.roundRect(pauseExit, pauseExit.height() / 2f, uiPaint)
        uiTextPaint.textSize = 40f
        val fm = uiTextPaint.fontMetrics
        g.text("스테이지 나가기", pauseExit.centerX(), pauseExit.centerY() - (fm.ascent + fm.descent) / 2f, uiTextPaint, shadow = true)
    }

    // 배경 세 구간을 이어 붙여 그린다. (화면 밖 구간은 건너뜀)
    private fun drawBackground(g: Gfx) {
        var x = 0f
        for (seg in SEGMENTS) {
            val w = (seg.srcEnd - seg.srcStart).let { if (it < 0) -it else it } * IMAGE_WIDTH
            if (x + w >= cameraX && x <= cameraX + viewWidth) drawSegment(g, seg, x, w)
            x += w
        }
    }

    // 그림의 srcStart~srcEnd 부분을 맵 x ~ x+w에 그린다. (srcStart > srcEnd면 좌우 반전)
    private fun drawSegment(g: Gfx, seg: Segment, x: Float, w: Float) {
        val from = min(seg.srcStart, seg.srcEnd)
        val to = max(seg.srcStart, seg.srcEnd)
        val left = (from * background.width).toInt()
        val right = (to * background.width).toInt()
        g.save()
        if (seg.srcStart > seg.srcEnd) g.scale(-1f, 1f, x + w / 2f, 0f)   // 구간 가운데 기준으로 뒤집기
        src.set(left, 0, right, background.height)
        dst.set(x, 0f, x + w, WORLD_HEIGHT)
        g.bitmap(background, src, dst, bitmapPaint)
        // 줌 아웃하면 그림 아래가 비므로, 그림 맨 아래 띠를 아래로 뒤집어 이어 붙인다.
        src.set(left, background.height - (background.height * BG_EXTRA / WORLD_HEIGHT).toInt(), right, background.height)
        g.scale(1f, -1f, 0f, WORLD_HEIGHT)
        dst.set(x, WORLD_HEIGHT - BG_EXTRA, x + w, WORLD_HEIGHT)
        g.bitmap(background, src, dst, bitmapPaint)
        g.restore()
    }

    // 요새: 그림자 위에 그린다.
    private fun drawTower(g: Gfx, bitmap: Bitmap, rect: RectF) {
        dst.set(rect.left - 10f, rect.bottom - 22f, rect.right + 10f, rect.bottom + 14f)
        g.oval(dst, shadowPaint)
        g.bitmap(bitmap, null, rect, bitmapPaint)
    }

    // 아래쪽 가운데의 작은 표시줄: 맵 전체에서 지금 어디를 보고 있는지 알려 준다.
    // 파란 점 = 아군 요새, 갈색 점 = 적 요새, 흰 테두리 = 현재 화면
    private fun drawMiniMap(g: Gfx) {
        val barW = 360f
        val barH = 14f
        val left = (WORLD_WIDTH - barW) / 2f
        val top = 96f   // 아래쪽은 소환 칸이 차지해서 제목 밑에 둔다
        val scale = barW / MAP_WIDTH

        barPaint.style = Paint.Style.FILL
        barPaint.color = Color.argb(110, 0, 20, 40)
        dst.set(left, top, left + barW, top + barH)
        g.roundRect(dst, barH / 2f, barPaint)

        barPaint.color = Color.rgb(80, 190, 255)
        g.circle(left + allyRect.centerX() * scale, top + barH / 2f, 7f, barPaint)
        barPaint.color = Color.rgb(170, 110, 70)
        g.circle(left + enemyRect.centerX() * scale, top + barH / 2f, 7f, barPaint)

        barPaint.style = Paint.Style.STROKE
        barPaint.strokeWidth = 3f
        barPaint.color = Color.WHITE
        dst.set(left + cameraX * scale, top - 3f, left + (cameraX + viewWidth) * scale, top + barH + 3f)
        g.roundRect(dst, 6f, barPaint)
    }

    // 두 손가락 확대/축소: 손가락 가운데에 있던 맵 자리가 그대로 그 자리에 머물도록 카메라를 옮긴다.
    override fun onPinch(factor: Float, x: Float, y: Float) {
        if (paused || result != null) return
        dragging = false
        cameraSpeed = 0f
        val focus = cameraX + x / zoom
        zoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        cameraX = (focus - x / zoom).coerceIn(0f, maxCameraX)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        if (result != null) {
            graph?.onTouch(action, x, y)
            if (resultExitArea.onTouch(action, x, y)) onBack()
            return
        }
        if (paused) {
            if (closeArea.onTouch(action, x, y)) paused = false
            if (exitArea.onTouch(action, x, y)) onBack()
            return
        }
        for ((i, area) in slotAreas.withIndex()) {
            if (area.onTouch(action, x, y)) slotUnits[i]?.let { trySummon(i, it) }   // 소환
        }
        if (shellUpArea.onTouch(action, x, y)) tryShellLevelUp()
        if (castleBtnArea.onTouch(action, x, y)) fireCastle()
        if (pauseButton.onTouch(action, x, y)) {
            paused = true
            dragging = false
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                // 일시정지 버튼, 재화, 소환 칸 위에서 시작한 터치는 화면을 끌지 않는다.
                dragging = !(hypot(x - pauseCx, y - pauseCy) <= PAUSE_SIZE * 0.7f ||
                    summonPanel.contains(x, y) || shellRect.contains(x, y) || shellUpRect.contains(x, y) ||
                    allyHpRect.contains(x, y) || enemyHpRect.contains(x, y) ||
                    hypot(x - castleBtnCx, y - castleBtnCy) <= CASTLE_BTN_R * 1.1f)
                lastTouchX = x
                dragDelta = 0f
                cameraSpeed = 0f
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                dragDelta += x - lastTouchX
                lastTouchX = x
            }
            MotionEvent.ACTION_UP -> dragging = false   // 이때 남은 cameraSpeed로 미끄러진다.
        }
    }

    // 배경 그림의 한 구간. srcStart/srcEnd는 그림 가로를 0~1로 봤을 때의 위치.
    private class Segment(val srcStart: Float, val srcEnd: Float)

    private companion object {
        const val MARGIN = 36f
        const val PAUSE_SIZE = 104f

        const val PANEL_W = 620f         // 일시정지 팝업 크기
        const val PANEL_H = 360f
        const val RESULT_H = 440f        // 결과 팝업 높이
        const val SHELL_W = 330f         // 재화 표시 크기 ("현재 / 총량"이 들어갈 폭)
        const val SHELL_H = 84f
        const val CASTLE_HP_W = 330f     // 성 체력 표시 크기
        const val CASTLE_HP_H = 68f
        const val CASTLE_HP_TOP = 152f   // 조개 표시(맨 위) 바로 아래

        const val SLOT_COLS = 5          // 소환 칸 (가로 x 세로)
        const val SLOT_ROWS = 2
        const val SLOT_SIZE = 84f
        const val SLOT_GAP = 8f
        const val SLOT_PAD = 10f

        const val DEFAULT_ZOOM = 1.3f                  // 처음 배율
        const val MIN_ZOOM = 1.0f                      // 가장 줄인 배율 (맵 가로의 대부분이 보인다)
        const val MAX_ZOOM = 2.0f                      // 가장 키운 배율
        const val BG_EXTRA = 60f                       // 줌 아웃으로 비는 배경 아래를 채우는 띠 높이

        const val IMAGE_WIDTH = WORLD_WIDTH            // 그림 한 장이 맵에서 차지하는 가로 길이
        val SEGMENTS = listOf(Segment(0f, 0.5f), Segment(0.5f, 0.45f), Segment(0.45f, 1f))
        const val MAP_WIDTH = IMAGE_WIDTH * (0.5f + 0.05f + 0.55f)   // 맵 전체 가로 길이 (1760)

        // 한 걸음 동안 나아가는 거리 (맵 길이). 창기사는 달리기 속도 150과 데모의 걸음 주기(0.19 / 0.8초)에 맞춘 값이다.
        const val RUN_STEP_LENGTH = 35.6f
        const val RUN_TILT = 6.5f           // 달리는 적이 앞으로 기울이는 각도 (도)

        const val ALLY_HEIGHT = 170f
        val DEATH_STEPS = floatArrayOf(0.14f, 0.16f, 0.18f, 0.22f, 0.26f, 0.36f)   // 쓰러지는 그림별 시간(초)
        val DEATH_TOTAL = DEATH_STEPS.sum() + 0.5f   // 마지막 그림에서 잠깐 머문다.
        const val DEATH_FADE = 0.5f
        const val OIL_GRAVITY = 900f          // 기름방울이 떨어지는 가속
        const val OIL_SPLAT_SECONDS = 2.2f    // 기름 자국이 남아 있는 시간
        const val IDLE_FPS = 4f             // 대기 프레임 전환 속도
        const val MOVE_FPS = 8f             // 걷기 프레임 전환 속도
        const val ALLY_STOP_GAP = 80f       // 적 요새 왼쪽에서 이만큼 떨어져 멈춤

        const val WINDUP_SECONDS = 0.3f     // 공격 동작: 준비 -> 공격(피해) -> 회복
        const val ATTACK_SECONDS = 0.15f
        const val RECOVER_SECONDS = 0.35f
        const val COMBO_WINDUP_SECONDS = 0.15f   // 연타의 2타째부터의 준비 시간
        const val HIT_MARGIN = 1.3f         // 공격 순간 대상이 사거리의 이 배수 안에 있으면 맞는다.

        // 동작 연결: 포즈 전환 때 그림 겹침 시간 / 동작별 몸 쏠림(맵 길이)과 기울기(도) / 따라가는 속도
        const val FADE_SECONDS = 0.12f
        const val LOOK_EASE = 22f
        const val WINDUP_PULL = 10f
        const val WINDUP_LEAN = 5f
        const val LUNGE = 26f
        const val LUNGE_LEAN = 8f
        const val KNOCK_PULL = 8f
        const val KNOCK_LEAN = 12f

        // 대기 동작: 숨 쉬기 / 눈 깜빡임
        const val BREATH_AMOUNT = 0.015f
        const val BREATH_SECONDS = 2.4f
        const val BLINK_PERIOD = 3.2f
        const val BLINK_SECONDS = 0.14f

        const val KNOCKBACK_SECONDS = 0.3f  // 밀려나는 데 걸리는 시간

        const val FLASH_SECONDS = 0.5f      // 소환 쿨타임이 끝났을 때 칸이 반짝이는 시간

        // 수호자 그림 크기와 타격 위치
        const val FISH_1_WIDTH = 150f       // 기본 캐릭터(박치기) 그림 가로
        const val FISH_2_WIDTH = 135f       // 기본 캐릭터 2(물방울) 그림 가로
        const val FISH_HOVER = 52f          // 물고기가 바닥에서 떠 있는 높이
        const val FISH_HIT_OFFSET = 40f     // 대상 앞 이만큼 앞에서 부딪힌 것으로 그린다.
        const val TIGER_HIT_OFFSET = 100f
        const val MERMAID_HEIGHT = 260f
        const val MERMAID_HIT_OFFSET = 40f
        const val RESULT_LEFT = 44f         // 결과 화면: 왼쪽 패널(승패/보상)의 왼쪽 여백과 가로
        const val RESULT_W = 460f
        const val RESCUE_EXTRA_H = 100f     // 수호자를 구출하는 클리어 결과 팝업이 더 길어지는 높이

        // 물방울: 닿으면 BUBBLE_SLOW_CHANCE 확률로 BUBBLE_SLOW_SECONDS 동안 BUBBLE_SLOW_MUL배 속도(이동/공격)가 된다.
        const val BUBBLE_SLOW_CHANCE = 0.10f
        const val BUBBLE_SLOW_SECONDS = 2f
        const val BUBBLE_SLOW_MUL = 0.5f
        const val SLOW_MARK_FADE = 0.4f     // 슬로우 표시가 사라지는 데 걸리는 시간
        const val BUBBLE_SPEED = 520f
        const val BUBBLE_START_R = 6f
        const val BUBBLE_GROW = 90f
        val BUBBLE_MAX_R = floatArrayOf(14f, 18f, 15f)
        const val BUBBLE_SPREAD = 36f
        const val BUBBLE_AIM_HEIGHT = 70f   // 물방울이 노리는 높이 (바닥 위)
        const val BUBBLE_HIT_RANGE = 24f
        const val BUBBLE_LIFE = 2.2f

        // 조개 레벨업: 레벨당 생산 속도 +10%, 총량 +250. 다음 레벨 비용 = BASE + STEP x 현재 레벨
        const val SHELL_MAX_LEVEL = 8
        const val SHELL_RATE_BONUS = 0.1f
        const val SHELL_CAPACITY_BONUS = 250
        const val SHELL_UP_COST_BASE = 300
        const val SHELL_UP_COST_STEP = 150
        const val SHELL_UP_W = 190f
        const val SHELL_UP_H = 118f

        // 성 공격
        const val CASTLE_BTN_R = 70f
        const val CASTLE_COOLDOWN = 20f
        const val CASTLE_PUSH = 120f        // 맞은 적이 밀려나는 거리
        const val BLAST_SECONDS = 0.7f
        const val LIGHTNING_TARGETS = 3     // 번개가 한 번에 내리치는 적 수
        const val LIGHTNING_DAMAGE_MUL = 2  // 번개는 파도보다 한 명에게 강하다
        const val LIGHTNING_HIT_TIME = BLAST_SECONDS * 0.6f   // 충격 컷(5번째)이 터진 직후
        const val LIGHTNING_SLOW_SPEED = 1f                  // 번개에 맞은 적의 이동 속도
        const val LIGHTNING_SCALE = 1.1f    // 번개 그림 배율 (줄기가 하늘 끝에서 바닥까지 닿는다)
        const val LIGHTNING_HIT_Y = 775f    // 번개 그림 안에서 줄기 끝(맞는 자리)의 y

        // 요새 능력치. 움직이거나 공격하지 않고 넉백도 없다.
        fun towerStats(hp: Int) = UnitStats(maxHp = hp, attack = 0, range = 0f, speed = 0f, attackInterval = 0f)

        const val NET_HEIGHT = 150f
        const val NET_STOP_GAP = 60f        // 아군 요새 오른쪽에서 이만큼 떨어져 멈춤
        const val ELITE_NET_RANGE = 380f    // 정예 폐그물이 쓰러질 때 그물이 날아가는 범위 (가운데 기준 좌우)
        const val ELITE_NET_SECONDS = 4f    // 그물에 묶여 꼼짝 못 하는 시간 (날아오는 시간부터 센다)
        const val NET_FX_HEIGHT = 190f      // 묶임 그물(돔)의 높이
        const val NET_FLY_SPEED = 1500f     // 그물이 날아가는 속도
        const val NET_FLY_MIN = 0.12f
        const val NET_SPREAD_SECONDS = 0.12f   // 펼쳐짐 / 덮임 / 정착 컷의 시간
        const val NET_COVER_SECONDS = 0.12f
        const val NET_SETTLE_SECONDS = 0.1f
        const val NET_STRUGGLE_SECONDS = 0.28f // 묶임 A/B가 바뀌는 간격
        const val NET_BREAK_SECONDS = 0.45f    // 남은 시간이 이 아래면 풀리는 컷(7)
        const val NET_FADE_SECONDS = 0.22f     // 남은 시간이 이 아래면 사라지는 컷(8)

        const val GROUND_Y = 595f        // 바닥 높이 (소환 칸(가운데 아래)이 캐릭터를 가리지 않도록 높게 둔다)
        const val TOWER_HEIGHT = 310f    // 요새를 그리는 높이

        const val FEET_Y = GROUND_Y + 30f   // 적의 발 높이(맵 좌표). 줌이 바뀌어도 이 높이가 화면의 같은 자리에 온다.
        // 처음 배율에서 맵 아래를 화면 아래에 맞췄을 때 발이 오는 화면 높이
        const val FEET_SCREEN_Y = (FEET_Y - (WORLD_HEIGHT - WORLD_HEIGHT / DEFAULT_ZOOM)) * DEFAULT_ZOOM
        const val ALLY_CENTER_X = 200f   // 아군 요새 중심 x (적 요새는 MAP_WIDTH - 200)
    }
}
