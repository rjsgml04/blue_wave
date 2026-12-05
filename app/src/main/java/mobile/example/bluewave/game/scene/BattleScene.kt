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
import mobile.example.bluewave.game.data.BattleOutcome
import mobile.example.bluewave.game.data.CastleAttack
import mobile.example.bluewave.game.data.CharacterData
import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.DailyData
import mobile.example.bluewave.game.data.EnemySpawn
import mobile.example.bluewave.game.data.PlayerData
import mobile.example.bluewave.game.data.BossData
import mobile.example.bluewave.game.data.Pose
import mobile.example.bluewave.game.data.Team
import mobile.example.bluewave.game.data.UnitStats
import mobile.example.bluewave.game.data.StageInfo
import mobile.example.bluewave.game.effect.FishMotion
import mobile.example.bluewave.game.effect.KnightFx
import mobile.example.bluewave.game.effect.MermaidMotion
import mobile.example.bluewave.game.effect.MortarFx
import mobile.example.bluewave.game.effect.OilFx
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

// 전투 화면. 가로로 긴 맵에서 아군과 적이 싸운다. (드래그 = 이동, 핀치 = 줌)
// UI: 왼쪽 위 일시정지 / 오른쪽 위 조개 / 가운데 아래 소환 칸(5x2)
// 끝: 적 성이 무너지면 승리(보상), 아군 성이 무너지면 패배.
//
// 좌표: 맵 x는 0 ~ MAP_WIDTH. cameraX = 화면 왼쪽 끝의 맵 x, zoom = 확대 배율.
//
// 배경: 그림 한 장을 좌우 반전해 이어 붙인다.
//   구간1 = 0~50% / 구간2 = 50~45% 반전 / 구간3 = 45~100%
class BattleScene(
    private val info: StageInfo,
    private val exit: () -> Unit
) : Scene {

    private val background = Assets.bitmap(info.battleBackground)
    private val allyTower = Assets.bitmap(R.drawable.character_ally_tower)
    private val enemyCastle = Assets.bitmap(R.drawable.enemy_castle)

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    // 그물 8컷: 던짐 / 펼침 / 덮임 / 정착 / 묶임 A, B / 풀림 / 사라짐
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

    // 레이드: 적 성 없이 보스를 쓰러뜨린다. 맵이 2배로 길다. (뒤쪽 절반은 배경을 뒤집어 이어 붙인다.)
    private val boss = info.boss
    private val mapWidth = MAP_WIDTH * info.mapScale
    private val segments = if (info.mapScale > 1f) SEGMENTS + MIRRORED_SEGMENTS else SEGMENTS

    // 요새 위치 (레이드에서 적 요새는 그리지 않고 맵 끝 자리만 쓴다.)
    private val allyRect = towerRect(allyTower.width, allyTower.height, ALLY_CENTER_X)
    private val enemyRect = towerRect(enemyCastle.width, enemyCastle.height, mapWidth - ALLY_CENTER_X)

    // ── 전투 유닛 ──
    // 아군/적/요새 모두 BattleUnit. 반대 진영의 가장 가까운 것을 공격한다.
    // 요새(structure)는 맞기만 한다.
    // 포즈: MOVE / IDLE / WINDUP -> ATTACK(피해) -> RECOVER -> IDLE
    // 넉백: 창기사 마지막 타와 성 파도 공격만. 밀리는 동안 공격이 끊긴다.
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
        val plodFps: Float = 0f,             // 0보다 크면 뚜벅뚜벅 걷는다.
        val mortar: Boolean = false,         // 공격이 박격포탄 (즉시 피해 대신 포탄을 쏜다.)
        val guard: Boolean = false,          // 방패 수호 (맞으면 방어막이 번쩍인다.)
        val boss: Boolean = false            // 레이드 보스 (넉백 면역, 패턴 공격)
    ) {
        var bossState = BossState.WALK
        var bossTime = 0f        // 보스 패턴 단계가 된 뒤 흐른 시간
        var bossFired = false    // 이번 단계의 피해를 이미 냈는가
        var forceFrame = 0       // 0이 아니면 포즈 대신 이 그림을 그린다. (보스)
        // 한 걸음 진행도 0~1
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
        var blockFlash = 0f      // 방어막이 번쩍이는 남은 시간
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

        // 포즈 전환 보간
        var prevFrame = 0        // 직전 포즈의 마지막 그림 (새 그림 위에 서서히 지우며 겹친다)
        var fadeTime = 1f        // 포즈가 바뀐 뒤 경과 시간
        var lookX = 0f           // 동작에 따른 앞(+)/뒤(-) 쏠림 (맵 길이)
        var lookLean = 0f        // 동작에 따른 앞(+)/뒤(-) 기울기 (도)
        val dir: Float get() = if (team == Team.UNIT) 1f else -1f   // 아군은 오른쪽, 적은 왼쪽으로 간다.
    }

    private val knightScale = SpearKnightMotion.scaleFor(ALLY_HEIGHT)
    private val knightFx = KnightFx(knightScale)
    // 물방울: 닿으면 피해, 일정 확률로 슬로우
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

    // 첫 클리어 시 구출되는 수호자
    private val rescued = if (!PlayerData.isCleared(info.id)) Characters.rescuedBy(info.id) else emptyList()
    private val firstClearBonus = if (info.isRaid && PlayerData.raidClears() == 0) info.firstClearPearl else 0   // 레이드 첫 클리어 보너스 (진주)

    // 수호자별 기여도: 딜량 / 처치 / 받은 피해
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
        add(BattleUnit(Team.UNIT, "ally_tower", emptyMap(), emptyMap(), towerStats(PlayerData.castleHp()), allyRect.centerX(), true, allyRect.width() / 2f))
        if (boss == null) {
            add(BattleUnit(Team.ENEMY, "enemy_castle", emptyMap(), emptyMap(), towerStats(info.enemyCastleHp), enemyRect.centerX(), true, enemyRect.width() / 2f))
        } else {
            add(BattleUnit(
                Team.ENEMY, "raid_boss", Pose.entries.associateWith { boss.move }, emptyMap(),
                UnitStats(maxHp = boss.hp, attack = 0, range = 0f, speed = boss.speed, attackInterval = 0f),
                mapWidth - BOSS_START_GAP, halfWidth = boss.halfWidth, drawHeight = boss.drawHeight, death = boss.death, boss = true
            ).also { it.pose = Pose.IDLE })
        }
    }
    private val breaths = ArrayList<Breath>()   // 날아가는 보스의 브레스
    private val ballFrames = boss?.ball?.map { Assets.bitmap(it) } ?: emptyList()
    private val corpses = ArrayList<BattleUnit>()   // 쓰러지는 동작을 보여 주는 중인 적

    private val oilFx = OilFx(GROUND_Y + 28f)   // 녹슨 드럼통의 기름 뿌리기
    private val mortarFx = MortarFx(GROUND_Y + 30f, (1..6).map { Assets.bitmap(MORTAR_SHELL[it - 1]) }, ::mortarLand)
    private val spawnTimers = FloatArray(info.spawns.size) { info.spawns[it].firstDelay }   // 등장 규칙별 남은 시간
    private val allyCastle = units[0]
    private val enemyCastleUnit = units[1]   // 레이드에서는 보스

    // 소환 칸 (null = 빈 칸). 편성 화면에서 정한 수호자
    private val slotUnits = PlayerData.formation().let { f -> Array(SLOT_COLS * SLOT_ROWS) { i -> f.ids.getOrNull(i)?.let { Characters.byId(it) } } }
    private val slotAreas = List(SLOT_COLS * SLOT_ROWS) { i ->
        PressArea { x, y -> !locked && slotUnits[i] != null && slotRect(i).contains(x, y) }
    }
    private val slotCooldown = FloatArray(SLOT_COLS * SLOT_ROWS)   // 칸별 남은 소환 쿨타임(초)
    private val slotFlash = FloatArray(SLOT_COLS * SLOT_ROWS)      // 쿨타임이 끝난 뒤 반짝이는 남은 시간
    private val slotRectCache = RectF()
    private val cdRect = RectF()
    private val boxRect = RectF()

    // 성 공격 (오른쪽 아래 버튼)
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
        !locked && hypot(x - castleBtnCx, y - castleBtnCy) <= CASTLE_BTN_R * 1.1f
    }

    // 조개 레벨업 버튼 (왼쪽 아래)
    private val shellUpRect = RectF(MARGIN, WORLD_HEIGHT - MARGIN - SHELL_UP_H, MARGIN + SHELL_UP_W, WORLD_HEIGHT - MARGIN)
    private val shellUpArea = PressArea { x, y -> !locked && shellUpRect.contains(x, y) }
    private var shellUpFlash = 0f

    private fun slotRect(i: Int): RectF {
        val l = summonPanel.left + SLOT_PAD + (i % SLOT_COLS) * (SLOT_SIZE + SLOT_GAP)
        val t = summonPanel.top + SLOT_PAD + (i / SLOT_COLS) * (SLOT_SIZE + SLOT_GAP)
        return slotRectCache.apply { set(l, t, l + SLOT_SIZE, t + SLOT_SIZE) }
    }

    // ── UI ──
    private val pauseCx = MARGIN + PAUSE_SIZE / 2f
    private val pauseCy = MARGIN + PAUSE_SIZE / 2f
    private val pauseButton = PressArea { x, y ->
        !locked && hypot(x - pauseCx, y - pauseCy) <= PAUSE_SIZE * 0.6f
    }
    private var paused = false
    private var confirmExit = false      // 일시정지에서 나가기를 눌러 한 번 더 묻는 중
    private var bossDefeated = false     // 보스를 쓰러뜨려 승리가 확정됐다. (쓰러지는 동작이 끝나면 결과 팝업)
    private val locked get() = paused || bossDefeated || result != null   // 전투 조작을 받지 않는 상태

    // 결과 팝업 (결과가 나면 전투 정지)
    private enum class Result { WIN, LOSE }
    private var result: Result? = null
    private val resultHeight = RESULT_H + if (rescued.isNotEmpty() || firstClearBonus > 0) RESCUE_EXTRA_H else 0f
    private val resultPanel = RectF(
        RESULT_LEFT, (WORLD_HEIGHT - resultHeight) / 2f,
        RESULT_LEFT + RESULT_W, (WORLD_HEIGHT + resultHeight) / 2f
    )
    private val graphRect = RectF(RESULT_LEFT + RESULT_W + 24f, 44f, WORLD_WIDTH - RESULT_LEFT, WORLD_HEIGHT - 44f)
    private val resultExit = RectF(
        resultPanel.centerX() - 170f, resultPanel.bottom - 120f, resultPanel.centerX() + 170f, resultPanel.bottom - 40f
    )
    private val resultExitArea = PressArea { x, y -> result != null && resultExit.contains(x, y) }

    // 일시정지 팝업
    private val pausePanel = RectF(
        (WORLD_WIDTH - PANEL_W) / 2f, (WORLD_HEIGHT - PANEL_H) / 2f,
        (WORLD_WIDTH + PANEL_W) / 2f, (WORLD_HEIGHT + PANEL_H) / 2f
    )
    private val pauseClose = RectF(pausePanel.right - 80f, pausePanel.top + 16f, pausePanel.right - 16f, pausePanel.top + 80f)
    private val pauseExit = RectF(
        pausePanel.centerX() - 170f, pausePanel.bottom - 120f, pausePanel.centerX() + 170f, pausePanel.bottom - 40f
    )
    private val closeArea = PressArea { x, y -> paused && !confirmExit && pauseClose.contains(x, y) }
    private val exitArea = PressArea { x, y -> paused && !confirmExit && pauseExit.contains(x, y) }
    private val stayRect = RectF(pausePanel.centerX() - 250f, pauseExit.top, pausePanel.centerX() - 20f, pauseExit.bottom)
    private val leaveRect = RectF(pausePanel.centerX() + 20f, pauseExit.top, pausePanel.centerX() + 250f, pauseExit.bottom)
    private val stayArea = PressArea { x, y -> confirmExit && stayRect.contains(x, y) }
    private val leaveArea = PressArea { x, y -> confirmExit && leaveRect.contains(x, y) }

    // 조개: 초당 shellRate씩 shellCapacity까지 충전
    private var shells = 0f
    private var shellLevel = 1   // 전투 중 올리는 조개 레벨 (1 ~ SHELL_MAX_LEVEL). 레벨마다 생산 속도와 총량이 조금씩 늘어난다.
    private val shellRate get() = PlayerData.shellPerSecond() * (1f + SHELL_RATE_BONUS * (shellLevel - 1))
    private val shellCapacity get() = PlayerData.shellCapacity() + SHELL_CAPACITY_BONUS * (shellLevel - 1)
    private val shellRect = RectF(WORLD_WIDTH - MARGIN - SHELL_W, MARGIN, WORLD_WIDTH - MARGIN, MARGIN + SHELL_H)
    // 성 체력 (화면 고정)
    private val allyHpRect = RectF(MARGIN, CASTLE_HP_TOP, MARGIN + CASTLE_HP_W, CASTLE_HP_TOP + CASTLE_HP_H)
    private val enemyHpRect = RectF(WORLD_WIDTH - MARGIN - CASTLE_HP_W, CASTLE_HP_TOP, WORLD_WIDTH - MARGIN, CASTLE_HP_TOP + CASTLE_HP_H)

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

    // ── 카메라 ──
    private var cameraX = 0f              // 시작은 맨 왼쪽 (아군 요새)
    private var zoom = DEFAULT_ZOOM       // 두 손가락으로 MIN_ZOOM ~ MAX_ZOOM 사이에서 바꾼다.
    private val viewWidth get() = WORLD_WIDTH / zoom                // 한 번에 보이는 맵 구간 (가로)
    private val cameraY get() = FEET_Y - FEET_SCREEN_Y / zoom       // 세로는 땅에 고정: 줌이 바뀌어도 발이 화면의 같은 높이에 있다.
    private val maxCameraX get() = mapWidth - viewWidth

    private var dragging = false
    private var lastTouchX = 0f           // 직전 터치 x (월드 좌표)
    private var dragDelta = 0f            // 이번 프레임에 손가락이 움직인 거리
    private var cameraSpeed = 0f          // 손을 뗀 뒤 미끄러지는 속도 (맵 좌표/초)

    private val dst = RectF()
    private val src = Rect()

    // 비율 유지, 높이 TOWER_HEIGHT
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
            val moved = -dragDelta / zoom
            cameraX += moved
            // 손 뗄 때의 관성 속도
            if (dt > 0f) cameraSpeed = cameraSpeed * 0.6f + (moved / dt) * 0.4f
            dragDelta = 0f
        } else {
            // 관성
            cameraX += cameraSpeed * dt
            cameraSpeed *= exp(-5f * dt)
            if (kotlin.math.abs(cameraSpeed) < 5f) cameraSpeed = 0f
        }
        val clamped = cameraX.coerceIn(0f, maxCameraX)
        if (clamped != cameraX) cameraSpeed = 0f
        cameraX = clamped
    }

    private fun spawnEnemy(s: EnemySpawn) {
        val e = s.enemy
        units.add(BattleUnit(Team.ENEMY, e.id, e.frames, e.anchorX, e.stats.scaled(s.statScale), enemyRect.left, shellReward = e.shellReward, elite = e.elite, drawHeight = e.drawHeight, death = e.death, plodFps = e.plodFps, mortar = e.mortar))
    }

    // 조개 충전, 쿨타임, 반짝임 타이머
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
            // 번개는 바닥에 닿을 때 피해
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

    // 뚜벅 걸음: 발 디딜 때 느리고 중간에 빠름
    private fun plodPulse(u: BattleUnit): Float {
        if (u.plodFps <= 0f || u.pose != Pose.MOVE) return 1f
        val s = sin(u.stepFrac * PI.toFloat())
        return 0.2f + 0.8f * s * s
    }

    // 쿨타임 끝 + 조개 충분하면 소환
    private fun trySummon(i: Int, c: CharacterData) {
        if (slotCooldown[i] > 0f || shells < c.summonCost) return
        shells -= c.summonCost
        slotCooldown[i] = c.summonCooldown
        summon(c)
    }

    // 조개 레벨업 비용
    private fun shellUpCost() = SHELL_UP_COST_BASE + SHELL_UP_COST_STEP * shellLevel

    private fun tryShellLevelUp() {
        if (shellLevel >= SHELL_MAX_LEVEL || shells < shellUpCost()) return
        shells -= shellUpCost()
        shellLevel++
        shellUpFlash = FLASH_SECONDS
    }

    // 성 공격. 파도 = 범위 내 전체 피해 + 넉백 / 번개 = 가까운 LIGHTNING_TARGETS명에게 강한 피해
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
        val u = BattleUnit(Team.UNIT, c.id, c.frames, c.anchorX, c.stats.scaled(PlayerData.characterScale(c.id)), allyRect.right, guard = c.guard)
        contrib.getOrPut(c.id) { Stat(c) }
        val motion = makeMotion(c, u)
        if (motion != null) {
            u.pose = Pose.IDLE   // 포즈는 쓰지 않는다. (몸 쏠림은 넉백에만 더해진다.)
            u.motion = motion
        }
        units.add(u)
    }

    // 수호자별 모션 (피해 순간에 콜백)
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

    // 피해를 주고 타격 이펙트 x를 돌려준다. (없으면 NaN)
    private fun unitHit(u: BattleUnit, offset: Float): Float {
        val t = u.target
        strike(u)
        return if (t == null) Float.NaN else t.x - (if (t.structure) t.halfWidth else offset)
    }

    // 물방울 한 발. index별로 위/가운데/아래로 퍼졌다 모인다.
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
                t = nearestEnemyTo(b.x)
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

    // x에서 가장 가까운 살아 있는 적. 물방울은 앞으로만 가므로 이미 지나친 적은 빼고 고른다.
    private fun nearestEnemyTo(x: Float): BattleUnit? {
        var best: BattleUnit? = null
        var bestDist = Float.MAX_VALUE
        for (o in units) {
            if (o.team != Team.ENEMY || o.hp <= 0 || o.x + o.halfWidth + BUBBLE_HIT_RANGE < x) continue
            val d = abs(o.x - x)
            if (d < bestDist) { best = o; bestDist = d }
        }
        return best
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

    // 슬로우 표시: 발밑 고리 + 머리 위 배지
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

    private fun knightHit(u: BattleUnit, index: Int): Float {
        val t = u.target
        strike(u)
        return if (t == null) Float.NaN else t.x - (if (t.halfWidth > 0f) t.halfWidth else 60f * knightScale)
    }

    private fun updateUnits(dt: Float) {
        if (!bossDefeated) for ((i, s) in info.spawns.withIndex()) {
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
            if (u.blockFlash > 0f) u.blockFlash -= dt
            u.fadeTime += dt
        }
        for (u in units) if (u.hp > 0 && !u.structure) {
            updateUnit(u, dt)
            updateLook(u, dt)
        }
        knightFx.update(dt * SpearKnightMotion.DEMO_SPEED)
        updateBubbles(dt)
        oilFx.update(dt)
        mortarFx.update(dt)
        updateBreaths(dt)
        shake = 0f
        flash = 0f
        for (u in units) u.motion?.let {
            shake = max(shake, it.shake)
            flash = max(flash, it.flash)
        }
        if (bossShake > 0f) {
            shake = max(shake, BOSS_SHAKE * bossShake / BOSS_SHAKE_SECONDS)
            bossShake -= dt
        }
        removeDead(dt)   // 이번 프레임의 모든 피해가 끝난 뒤에 정리한다.
        checkResult()
    }

    private fun removeDead(dt: Float) {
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
    }

    // ── 레이드 보스 ──
    // 걷다가 앞에 아군이 닿으면: 앞발 공격 -> (끝나면 즉시) 브레스 -> 휴식 -> 다시 걷기
    private enum class BossState { WALK, CLAW, BREATH, REST }

    // 브레스 연출 (피해는 뿜는 순간 범위 안 전체에 이미 들어갔다.)
    private class Breath(var x: Float, val dir: Float, val range: Float) {
        var age = 0f
        var traveled = 0f
    }

    private var bossShake = 0f

    private fun setBoss(u: BattleUnit, state: BossState) {
        u.bossState = state
        u.bossTime = 0f
        u.bossFired = false
    }

    private fun updateBoss(u: BattleUnit, b: BossData, dt: Float) {
        u.bossTime += dt
        val t = u.bossTime
        when (u.bossState) {
            BossState.WALK -> {
                val target = nearestOpponent(u)
                if (target != null && gap(u, target) <= b.clawRange) {
                    setBoss(u, BossState.CLAW)
                    return
                }
                u.x += u.dir * u.stats.speed * dt   // 번개/물방울 슬로우는 받지 않는다.
                u.forceFrame = b.move[(u.age * b.moveFps).toInt() % b.move.size]
            }
            BossState.CLAW -> {
                u.forceFrame = b.claw[min(b.claw.size - 1, (t / b.clawSeconds * b.claw.size).toInt())]
                if (!u.bossFired && t >= b.clawSeconds * b.clawHitAt) {
                    u.bossFired = true
                    bossShake = BOSS_SHAKE_SECONDS
                    val hitX = u.x + u.dir * b.clawPointX   // 앞발이 닿는 자리
                    for (o in units) {
                        if (o.team == Team.UNIT && o.hp > 0 && inZone(o, hitX, u.dir, CLAW_FRONT, CLAW_BACK)) dealHit("raid_boss", Team.ENEMY, o, b.clawDamage)
                    }
                }
                if (t >= b.clawSeconds) setBoss(u, BossState.BREATH)   // 앞발이 끝나면 곧바로 브레스
            }
            BossState.BREATH -> {
                u.forceFrame = b.breath[min(b.breath.size - 1, (t / b.breathSeconds * b.breath.size).toInt())]
                if (!u.bossFired && t >= b.breathSeconds * b.breathFireAt) {
                    u.bossFired = true
                    val mouthX = u.x + u.dir * b.mouthX
                    breaths.add(Breath(mouthX, u.dir, b.breathRange - ballFrames[0].width * b.ballScale / 2f))   // 불덩이 앞끝이 피해 범위 끝에 닿는다.
                    for (o in units) {   // 범위 공격: 입 기준 앞 breathRange + BREATH_EXTRA ~ 뒤 BREATH_BACK 안의 아군(요새 포함) 전체
                        if (o.team == Team.UNIT && o.hp > 0 && inZone(o, mouthX, u.dir, b.breathRange + BREATH_EXTRA, BREATH_BACK)) dealHit("raid_boss", Team.ENEMY, o, b.breathDamage)
                    }
                }
                if (t >= b.breathSeconds) setBoss(u, BossState.REST)
            }
            BossState.REST -> {
                u.forceFrame = b.move[0]
                if (t >= BOSS_REST_SECONDS) setBoss(u, BossState.WALK)
            }
        }
    }

    // 기준점 x에서 보스가 보는 방향으로 front, 반대로 back 안에 대상의 몸이 걸치면 true
    private fun inZone(o: BattleUnit, x: Float, dir: Float, front: Float, back: Float): Boolean {
        val d = (o.x - x) * dir
        val half = max(o.halfWidth, BODY_HALF_WIDTH)
        return d - half <= front && d + half >= -back
    }

    // 브레스 연출: 앞으로 뻗어 나가다 사라진다.
    private fun updateBreaths(dt: Float) {
        val iter = breaths.iterator()
        while (iter.hasNext()) {
            val br = iter.next()
            br.age += dt
            val step = BREATH_SPEED * dt
            br.x += br.dir * step
            br.traveled += step
            if (br.traveled >= br.range) iter.remove()
        }
    }

    private fun drawBreaths(g: Gfx) {
        val b = boss ?: return
        val cy = GROUND_Y + 30f - b.mouthY
        for (br in breaths) {
            val bmp = ballFrames[(br.age * BALL_FPS).toInt() % ballFrames.size]
            val w = bmp.width * b.ballScale
            val h = bmp.height * b.ballScale
            val fade = ((br.range - br.traveled) / BREATH_FADE_LENGTH).coerceIn(0f, 1f)
            g.glow(br.x, cy, 170f, Color.argb((80 * fade).toInt(), 150, 255, 70))
            bitmapPaint.alpha = (255 * fade).toInt()
            g.save()
            if (br.dir < 0f) g.scale(-1f, 1f, br.x, 0f)   // 그림은 오른쪽으로 날아간다.
            dst.set(br.x - w / 2f, cy - h / 2f, br.x + w / 2f, cy + h / 2f)
            g.bitmap(bmp, null, dst, bitmapPaint)
            g.restore()
            bitmapPaint.alpha = 255
        }
    }

    // 박격포: 입구에서 대상 위치로 포탄을 쏜다. 닿으면 그 주변의 아군 전체가 피해를 입는다.
    private fun fireMortar(u: BattleUnit) {
        u.hitIndex++
        val t = u.target ?: return
        if (t.hp <= 0) return
        mortarFx.fire(u.x + u.dir * MORTAR_MOUTH_X, GROUND_Y + 30f - MORTAR_MOUTH_Y, t.x, u.stats.attack)
    }

    private fun mortarLand(x: Float, damage: Int) {
        for (o in units) {
            if (o.team != Team.UNIT || o.hp <= 0) continue
            if (abs(o.x - x) <= MORTAR_RADIUS + o.halfWidth) dealHit("toxic_can", Team.ENEMY, o, damage)
        }
    }

    // 드럼통 기름 뿌리기
    private fun spawnOil(u: BattleUnit) {
        val targetX = u.target?.x ?: (u.x + u.dir * u.stats.range)
        oilFx.spray(u.x + u.dir * 70f, GROUND_Y + 30f - u.drawHeight * 0.75f, targetX, u.dir)
    }

    // 정예가 쓰러지면 주변 아군이 그물에 묶인다.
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

    // 성이 무너지면 종료. 보상은 한 번만.
    // 보스전은 보스 체력이 다한 순간 승리를 확정하고, 쓰러지는 동작을 다 보여 준 뒤에 결과를 띄운다.
    private fun checkResult() {
        if (!bossDefeated) {
            when (BattleOutcome.judge(allyCastle.hp, enemyCastleUnit.hp)) {
                BattleOutcome.WIN -> {
                    grantWin()
                    if (boss != null) {
                        bossDefeated = true
                        dragging = false
                    } else {
                        finish(Result.WIN)
                    }
                }
                BattleOutcome.LOSE -> {
                    DailyData.addKills(enemyKills)
                    finish(Result.LOSE)
                }
                BattleOutcome.ONGOING -> {}
            }
        }
        if (bossDefeated && !corpses.contains(enemyCastleUnit)) finish(Result.WIN)
    }

    private fun grantWin() {
        PlayerData.completeStage(info.id, info.isRaid, info.rewardPearl + firstClearBonus, info.rewardCoral)
        DailyData.addKills(enemyKills)
        DailyData.addClear()
    }

    private fun finish(r: Result) {
        result = r
        buildGraph()
    }

    // 기여도 그래프 (패배 시 힌트 포함)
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

    // 포즈별 쏠림/기울기로 보간 (준비·넉백 = 뒤, 공격 = 앞)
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

    // 현재 그림 (대기 2번째 = 눈 깜빡임, 공격 = 시간 비례)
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

    // 두 유닛의 간격 (요새는 가장자리 기준)
    private fun gap(a: BattleUnit, b: BattleUnit): Float = max(0f, abs(a.x - b.x) - a.halfWidth - b.halfWidth)

    // 피해 + 기여도 기록 (실제로 깎인 양만)
    private fun dealHit(ownerId: String, ownerTeam: Team, t: BattleUnit, damage: Int) {
        if (bossDefeated) return   // 승리가 확정된 뒤에는 더 피해가 없다.
        val dmg = if (t.guard) max(1, (damage * GUARD_DAMAGE_MUL).toInt()) else damage   // 방패 수호는 받는 피해가 줄어든다.
        val real = dmg.coerceIn(0, max(0, t.hp))
        hit(t, dmg)
        if (t.guard) t.blockFlash = BLOCK_FLASH_SECONDS
        if (ownerTeam == Team.UNIT) {
            contrib[ownerId]?.let { it.dealt += real }
            if (t.team == Team.ENEMY && !t.structure) t.lastHitBy = ownerId
        } else if (t.team == Team.UNIT && !t.structure) {
            contrib[t.id]?.let { it.taken += real }
        }
    }

    private fun hit(t: BattleUnit, damage: Int) {
        if (bossDefeated) return
        t.hp -= damage
    }

    // distance만큼 밀어내고 공격을 끊는다.
    private fun startKnockback(t: BattleUnit, distance: Float) {
        if (t.structure || t.boss || t.hp <= 0) return
        t.knockDistance = if (t.knockTime >= 0f) max(distance, t.knockDistance) else distance
        t.knockTime = 0f
        t.knockFromX = t.x
        t.hitIndex = 0
        setPose(t, Pose.IDLE)
    }

    // 공격 한 타 (마지막 타는 확률로 넉백)
    private fun strike(u: BattleUnit) {
        u.hitIndex++
        val t = u.target
        if (t == null || t.hp <= 0 || gap(u, t) > u.stats.range * HIT_MARGIN) return
        dealHit(u.id, u.team, t, u.stats.attack)
        if (u.hitIndex >= u.stats.attackHits && u.stats.lastHitPush > 0f && !t.structure && t.hp > 0 &&
            kotlin.random.Random.nextFloat() < u.stats.lastHitPushChance
        ) {
            startKnockback(t, u.stats.lastHitPush)
        }
    }

    // 넉백: 점점 느려지며 밀린다.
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

    // 모션 유닛: 동작은 모션이 맡고, 여기서는 행동만 정한다.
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
        if (u.boss) {
            boss?.let { updateBoss(u, it, dt) }
            return
        }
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
        // 공격 동작은 끝까지 진행
        when (u.pose) {
            // 연타 2타째부터 준비 단축
            Pose.WINDUP -> if (u.poseTime >= (if (u.hitIndex > 0) COMBO_WINDUP_SECONDS else WINDUP_SECONDS)) {
                setPose(u, Pose.ATTACK)
                if (u.mortar) fireMortar(u) else strike(u)   // 이 순간 피해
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
            // 사거리 안: 공격 (쿨타임 중엔 대기)
            if (u.cooldown <= 0f) {
                u.target = target
                u.hitIndex = 0
                u.cooldown = u.stats.attackInterval
                setPose(u, Pose.WINDUP)
            } else {
                setPose(u, Pose.IDLE)
            }
        } else {
            // 사거리 밖: 전진
            val stopX = if (u.team == Team.UNIT) enemyRect.left - ALLY_STOP_GAP else allyRect.right + NET_STOP_GAP
            val next = u.x + u.dir * speedOf(u) * dt
            val clamped = if (u.team == Team.UNIT) min(next, stopX) else max(next, stopX)
            val moving = clamped != u.x
            u.stepPhase += abs(clamped - u.x) / RUN_STEP_LENGTH   // 걸은 거리에 맞춰 다리를 움직인다. (발 미끄러짐 방지)
            u.x = clamped
            setPose(u, if (moving) Pose.MOVE else Pose.IDLE)
        }
    }

    // 가장 가까운 살아 있는 적 유닛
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
        oilFx.drawSplats(g)
        mortarFx.drawPuddles(g)
        for (c in corpses) drawCorpse(g, c)
        for (u in units) if (!u.structure) drawUnit(g, u)   // 요새는 drawTower로 그린다.
        oilFx.drawDrops(g)
        mortarFx.drawShells(g)
        drawBreaths(g)
        for (u in units) if (!u.structure) drawSlowMark(g, u)
        drawBubbles(g)
        knightFx.draw(g)
        drawCastleBlast(g)
    }

    // 파도 이펙트: 충격파 고리가 퍼진다. (p: 0~1)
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

    // 번개 이펙트 (줄기 끝 LIGHTNING_HIT_Y가 적 발밑에 닿게 놓는다)
    private fun drawLightning(g: Gfx) {
        val index = (castleBlast / BLAST_SECONDS * lightningFrames.size).toInt().coerceIn(0, lightningFrames.size - 1)
        val bmp = lightningFrames[index]
        val s = LIGHTNING_SCALE
        for (bx in boltXs) {
            dst.set(bx - bmp.width * s / 2f, GROUND_Y - LIGHTNING_HIT_Y * s, bx + bmp.width * s / 2f, GROUND_Y - LIGHTNING_HIT_Y * s + bmp.height * s)
            g.bitmap(bmp, null, dst, bitmapPaint)
        }
    }

    // 성 체력 (30% 이하면 바가 붉게 깜빡임)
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

    // 공통 패널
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
        drawFrame(g, u, if (u.forceFrame != 0) u.forceFrame else frameOf(u, u.pose), 255)
        if (u.guard) drawBarrier(g, u)
        // 직전 그림을 겹쳐 서서히 지운다.
        if (u.fadeTime < FADE_SECONDS) drawFrame(g, u, u.prevFrame, ((1f - u.fadeTime / FADE_SECONDS) * 255f).toInt())
        drawNetOn(g, u)
    }

    // 방패 거북이의 방어막: 수비 자세에서 앞에 옅게 떠 있고, 맞으면 번쩍이며 파동이 퍼진다.
    private fun drawBarrier(g: Gfx, u: BattleUnit) {
        val hit = (u.blockFlash / BLOCK_FLASH_SECONDS).coerceIn(0f, 1f)
        if (u.pose != Pose.IDLE && hit <= 0f) return
        val pulse = 0.5f + 0.5f * sin(time * 4f)
        val alpha = 0.22f + 0.12f * pulse + 0.7f * hit
        val cx = u.x + BARRIER_X
        val cy = GROUND_Y + 20f - BARRIER_Y
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeCap = Paint.Cap.ROUND
        uiPaint.strokeWidth = 4f + 6f * hit
        uiPaint.color = Color.argb((255 * alpha.coerceAtMost(1f)).toInt(), 120, 245, 255)
        arcPoints(cx, cy, 21f + 9f * hit, 85f)
        g.polyline(arcBuf, ARC_POINTS, uiPaint)
        if (hit > 0f) {
            val v = 1f - hit   // 0 = 막 맞음 ~ 1 = 끝
            uiPaint.strokeWidth = 4f * hit + 1f
            uiPaint.color = Color.argb((255 * hit).toInt(), 160, 250, 255)
            arcPoints(cx + 8f, cy, 20f + v * 60f, 40f + v * 85f)
            g.polyline(arcBuf, ARC_POINTS, uiPaint)
            g.glow(cx + 6f, cy, 60f * hit + 10f, Color.argb((230 * hit).toInt(), 150, 240, 255))
        }
        uiPaint.strokeCap = Paint.Cap.BUTT
        uiPaint.style = Paint.Style.FILL
    }

    // 앞쪽(오른쪽)을 향한 타원 호의 점들 (-66도 ~ 66도)
    private val arcBuf = FloatArray(ARC_POINTS * 2)
    private fun arcPoints(cx: Float, cy: Float, rx: Float, ry: Float) {
        for (i in 0 until ARC_POINTS) {
            val a = -1.15f + 2.3f * i / (ARC_POINTS - 1)
            arcBuf[i * 2] = cx + cos(a) * rx
            arcBuf[i * 2 + 1] = cy + sin(a) * ry
        }
    }

    // 그물에 묶인 유닛 위에 그물을 겹친다.
    //   날아감 -> 펼침 -> 덮임 -> 정착 -> 묶임(번갈아) -> 풀림 -> 사라짐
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

    // 정예 오라 (빛 두 겹 + 불씨)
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

    // 쓰러지는 적: 그림을 차례로 넘기고 서서히 사라진다.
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
        // 배율은 걷기 그림 높이 기준
        val ref = Assets.bitmap(u.frames.getValue(Pose.MOVE).first())
        val height = if (u.team == Team.UNIT) ALLY_HEIGHT else u.drawHeight
        // 뚜벅 걸음의 상하 움직임
        val stomp = if (u.plodFps > 0f && u.pose == Pose.MOVE) 7f * sin(u.stepFrac * PI.toFloat()) else 0f
        val bottom = GROUND_Y + (if (u.team == Team.UNIT) 20f else 30f) - stomp
        val s = height / ref.height
        val ax = u.anchors[frame] ?: (bmp.width / 2f)
        // 대기 중 숨쉬기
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
        // 맵 (줌 + 카메라)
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
        if (boss == null) drawTower(g, enemyCastle, enemyRect)
        drawUnits(g)
        g.restore()
        if (flash > 0f) {
            flashPaint.alpha = (flash * 255f).toInt()
            g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, flashPaint)
        }

        // 화면 고정 UI
        g.text(info.title, WORLD_WIDTH / 2f, 70f, titlePaint, shadow = true)
        drawMiniMap(g)
        drawPauseButton(g)
        drawShells(g)
        drawCastleHp(g, allyCastle, allyHpRect, "아군 성", Color.rgb(90, 220, 200))
        drawCastleHp(g, enemyCastleUnit, enemyHpRect, if (boss != null) "보스" else "적 성", Color.rgb(255, 120, 90))
        drawSummonPanel(g)
        drawShellUp(g)
        drawCastleButton(g)
        if (result != null) drawResultPopup(g) else if (paused) drawPausePopup(g)
    }

    private fun drawResultPopup(g: Gfx) {
        val win = result == Result.WIN
        drawPopupFrame(g, resultPanel, if (win) Color.rgb(255, 215, 110) else Color.rgb(150, 220, 250))

        uiTextPaint.textAlign = Paint.Align.CENTER
        uiTextPaint.textSize = 62f
        uiTextPaint.color = if (win) Color.rgb(255, 225, 130) else Color.WHITE
        g.text(if (win) "승리!" else "패배...", resultPanel.centerX(), resultPanel.top + 100f, uiTextPaint, shadow = true)
        uiTextPaint.color = Color.WHITE

        if (win) {
            drawReward(g, Currency.PEARL, info.rewardPearl + firstClearBonus, resultPanel.top + 175f)
            drawReward(g, Currency.CORAL, info.rewardCoral, resultPanel.top + 245f)
            if (firstClearBonus > 0) {   // 레이드를 처음 클리어했다.
                uiTextPaint.textAlign = Paint.Align.CENTER
                uiTextPaint.textSize = 30f
                uiTextPaint.color = Color.rgb(255, 225, 130)
                g.text("첫 클리어 보너스 +$firstClearBonus 포함!", resultPanel.centerX(), resultPanel.top + 340f, uiTextPaint, shadow = true)
                uiTextPaint.color = Color.WHITE
            }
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

        drawExitButton(g, resultExit, resultExitArea.pressed)

        graph?.draw(g)
    }

    // 어두운 배경 + 팝업 창
    private fun drawPopupFrame(g: Gfx, panel: RectF, border: Int) {
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(150, 0, 0, 0)
        g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, uiPaint)
        uiPaint.color = Color.rgb(20, 70, 110)
        g.roundRect(panel, 28f, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 5f
        uiPaint.color = border
        g.roundRect(panel, 28f, uiPaint)
    }

    private fun drawExitButton(g: Gfx, r: RectF, pressed: Boolean) {
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = if (pressed) Color.rgb(210, 120, 30) else Color.rgb(245, 150, 40)
        g.roundRect(r, r.height() / 2f, uiPaint)
        drawLabel(g, "스테이지 나가기", r.centerX(), r.centerY(), 40f)
    }

    // (x, y)가 글씨 세로 중앙. 쓴 뒤 정렬은 CENTER로 복귀
    private fun drawLabel(g: Gfx, text: String, x: Float, y: Float, size: Float, align: Paint.Align = Paint.Align.CENTER) {
        uiTextPaint.textSize = size
        uiTextPaint.textAlign = align
        val fm = uiTextPaint.fontMetrics
        g.text(text, x, y - (fm.ascent + fm.descent) / 2f, uiTextPaint, shadow = true)
        uiTextPaint.textAlign = Paint.Align.CENTER
    }

    private fun drawReward(g: Gfx, c: Currency, amount: Int, y: Float) {
        CurrencyIcon.draw(g, c, resultPanel.centerX() - 90f, y, 22f)
        drawLabel(g, "${c.label} +$amount", resultPanel.centerX() - 50f, y, 44f, Paint.Align.LEFT)
    }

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

    private fun drawShells(g: Gfx) {
        drawPanelBox(g, shellRect, SHELL_H / 2f)
        drawShellIcon(g, shellRect.left + SHELL_H / 2f + 4f, shellRect.centerY() + SHELL_H * 0.12f, SHELL_H * 0.36f)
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

    // 조개 아이콘 (cx, cy = 경첩)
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

    private fun drawSummonPanel(g: Gfx) {
        drawPanelBox(g, summonPanel, 18f)
        for (row in 0 until SLOT_ROWS) for (col in 0 until SLOT_COLS) {
            val l = summonPanel.left + SLOT_PAD + col * (SLOT_SIZE + SLOT_GAP)
            val t = summonPanel.top + SLOT_PAD + row * (SLOT_SIZE + SLOT_GAP)
            dst.set(l, t, l + SLOT_SIZE, t + SLOT_SIZE)
            uiPaint.style = Paint.Style.FILL
            uiPaint.color = Color.argb(120, 120, 200, 235)
            g.roundRect(dst, 10f, uiPaint)

            // 초상화 + 등급 색 테두리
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
                // 소환 비용 (모자라면 붉게)
                uiTextPaint.textAlign = Paint.Align.RIGHT
                uiTextPaint.textSize = 22f
                uiTextPaint.color = if (shells >= unit.summonCost) Color.WHITE else Color.rgb(255, 120, 110)
                g.text(unit.summonCost.toString(), dst.right - 5f, dst.bottom - 5f, uiTextPaint, shadow = true)
                uiTextPaint.color = Color.WHITE
            }
        }
    }

    // 조개 레벨업 버튼 (살 수 있으면 금빛 테두리)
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

    // 성 공격 버튼 (쿨타임 부채꼴)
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
            drawLabel(g, ceil(castleCooldown).toInt().toString(), cx, cy, 38f)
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

    // 쿨타임 부채꼴 + 남은 초 (칸 클립 안에서 호출)
    private fun drawCooldown(g: Gfx, box: RectF, left: Float, total: Float) {
        val r = SLOT_SIZE * 0.75f   // 칸 모서리까지 덮는 반지름
        cdRect.set(box.centerX() - r, box.centerY() - r, box.centerX() + r, box.centerY() + r)
        val remain = left / total
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(165, 0, 15, 30)
        g.arc(cdRect, -90f + 360f * (1f - remain), 360f * remain, uiPaint)
        drawLabel(g, ceil(left).toInt().toString(), box.centerX(), box.centerY(), 34f)
    }

    private fun drawPausePopup(g: Gfx) {
        drawPopupFrame(g, pausePanel, Color.rgb(150, 220, 250))
        if (confirmExit) {
            drawExitConfirm(g)
            return
        }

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

        drawExitButton(g, pauseExit, exitArea.pressed)
    }

    // 나가면 이미 쓴 것을 돌려받지 못한다는 확인
    private fun drawExitConfirm(g: Gfx) {
        val cx = pausePanel.centerX()
        drawLabel(g, "정말 나갈까요?", cx, pausePanel.top + 80f, 48f)
        drawLabel(g, if (info.isRaid) "행동력과 오늘의 도전 횟수 1회는" else "사용한 행동력은", cx, pausePanel.top + 150f, 30f)
        drawLabel(g, "돌려받지 못해요", cx, pausePanel.top + 192f, 30f)
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = if (stayArea.pressed) Color.rgb(45, 62, 92) else Color.rgb(60, 82, 118)
        g.roundRect(stayRect, stayRect.height() / 2f, uiPaint)
        uiPaint.color = if (leaveArea.pressed) Color.rgb(210, 120, 30) else Color.rgb(245, 150, 40)
        g.roundRect(leaveRect, leaveRect.height() / 2f, uiPaint)
        drawLabel(g, "계속 싸우기", stayRect.centerX(), stayRect.centerY(), 34f)
        drawLabel(g, "나가기", leaveRect.centerX(), leaveRect.centerY(), 34f)
    }

    // 배경 구간 (화면 밖은 건너뜀)
    private fun drawBackground(g: Gfx) {
        var x = 0f
        for (seg in segments) {
            val w = (seg.srcEnd - seg.srcStart).let { if (it < 0) -it else it } * IMAGE_WIDTH
            if (x + w >= cameraX && x <= cameraX + viewWidth) drawSegment(g, seg, x, w)
            x += w
        }
    }

    // srcStart~srcEnd를 x~x+w에 그린다. (srcStart > srcEnd면 반전)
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
        // 줌 아웃 시 빈 아래쪽을 맨 아래 띠를 뒤집어 채운다.
        src.set(left, background.height - (background.height * BG_EXTRA / WORLD_HEIGHT).toInt(), right, background.height)
        g.scale(1f, -1f, 0f, WORLD_HEIGHT)
        dst.set(x, WORLD_HEIGHT - BG_EXTRA, x + w, WORLD_HEIGHT)
        g.bitmap(background, src, dst, bitmapPaint)
        g.restore()
    }

    // 요새 (그림자 포함)
    private fun drawTower(g: Gfx, bitmap: Bitmap, rect: RectF) {
        dst.set(rect.left - 10f, rect.bottom - 22f, rect.right + 10f, rect.bottom + 14f)
        g.oval(dst, shadowPaint)
        g.bitmap(bitmap, null, rect, bitmapPaint)
    }

    // 미니맵 (파랑 = 아군 성, 갈색 = 적 성, 흰 테두리 = 현재 화면)
    private fun drawMiniMap(g: Gfx) {
        val barW = 360f
        val barH = 14f
        val left = (WORLD_WIDTH - barW) / 2f
        val top = 96f   // 아래쪽은 소환 칸이 차지해서 제목 밑에 둔다
        val scale = barW / mapWidth

        barPaint.style = Paint.Style.FILL
        barPaint.color = Color.argb(110, 0, 20, 40)
        dst.set(left, top, left + barW, top + barH)
        g.roundRect(dst, barH / 2f, barPaint)

        barPaint.color = Color.rgb(80, 190, 255)
        g.circle(left + allyRect.centerX() * scale, top + barH / 2f, 7f, barPaint)
        barPaint.color = Color.rgb(170, 110, 70)
        val foeX = if (boss != null) enemyCastleUnit.x else enemyRect.centerX()   // 레이드: 보스 위치
        g.circle(left + foeX * scale, top + barH / 2f, 7f, barPaint)

        barPaint.style = Paint.Style.STROKE
        barPaint.strokeWidth = 3f
        barPaint.color = Color.WHITE
        dst.set(left + cameraX * scale, top - 3f, left + (cameraX + viewWidth) * scale, top + barH + 3f)
        g.roundRect(dst, 6f, barPaint)
    }

    // 핀치 줌 (손가락 중심의 맵 위치 고정)
    override fun onPinch(factor: Float, x: Float, y: Float) {
        if (locked) return
        dragging = false
        cameraSpeed = 0f
        val focus = cameraX + x / zoom
        zoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        cameraX = (focus - x / zoom).coerceIn(0f, maxCameraX)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        if (result != null) {
            graph?.onTouch(action, x, y)
            if (resultExitArea.onTouch(action, x, y)) exit()
            return
        }
        if (paused) {
            if (confirmExit) {
                if (stayArea.onTouch(action, x, y)) confirmExit = false
                if (leaveArea.onTouch(action, x, y)) exit()
            } else {
                if (closeArea.onTouch(action, x, y)) paused = false
                if (exitArea.onTouch(action, x, y)) confirmExit = true
            }
            return
        }
        if (bossDefeated) {
            dragging = false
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
                // UI 위에서 시작한 터치는 드래그하지 않는다.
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
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false   // 이때 남은 cameraSpeed로 미끄러진다.
        }
    }

    // 뒤로가기: 결과 화면이면 나가고, 확인창은 닫고, 그 밖에는 일시정지를 켜고 끈다.
    override fun onBack(): Boolean {
        when {
            result != null -> exit()
            confirmExit -> confirmExit = false
            !bossDefeated -> {
                paused = !paused
                dragging = false
            }
        }
        return true
    }

    override fun onAppPause() {
        if (result == null && !bossDefeated) paused = true
        dragging = false
    }

    // 배경 한 구간 (srcStart/srcEnd = 그림 가로 0~1)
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
        const val SLOT_ROWS = 1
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

        // 한 걸음 거리 (창기사 달리기 속도에 맞춤)
        const val RUN_STEP_LENGTH = 35.6f
        const val RUN_TILT = 6.5f           // 달리는 적이 앞으로 기울이는 각도 (도)

        const val ALLY_HEIGHT = 170f
        const val BLOCK_FLASH_SECONDS = 0.45f   // 방어막이 번쩍이는 시간
        const val GUARD_DAMAGE_MUL = 0.5f       // 방패 수호가 받는 피해 배율
        const val BARRIER_X = 85f               // 방어막 위치 (몸 앞 / 바닥 위)
        const val BARRIER_Y = 100f
        const val ARC_POINTS = 14
        const val MORTAR_MOUTH_X = 86f     // 박격포 입구 위치 (몸 앞 / 바닥 위)
        const val MORTAR_MOUTH_Y = 141f
        const val MORTAR_RADIUS = 90f      // 포탄 폭발 반경
        val MORTAR_SHELL = intArrayOf(
            R.drawable.effect_can_shell_1, R.drawable.effect_can_shell_2, R.drawable.effect_can_shell_3,
            R.drawable.effect_can_shell_4, R.drawable.effect_can_shell_5, R.drawable.effect_can_shell_6
        )
        val DEATH_STEPS = floatArrayOf(0.14f, 0.16f, 0.18f, 0.22f, 0.26f, 0.36f)   // 쓰러지는 그림별 시간(초)
        val DEATH_TOTAL = DEATH_STEPS.sum() + 0.5f   // 마지막 그림에서 잠깐 머문다.
        const val DEATH_FADE = 0.5f
        const val IDLE_FPS = 4f             // 대기 프레임 전환 속도
        const val MOVE_FPS = 8f             // 걷기 프레임 전환 속도
        const val ALLY_STOP_GAP = 80f       // 적 요새 왼쪽에서 이만큼 떨어져 멈춤

        const val WINDUP_SECONDS = 0.3f     // 공격 동작: 준비 -> 공격(피해) -> 회복
        const val ATTACK_SECONDS = 0.15f
        const val RECOVER_SECONDS = 0.35f
        const val COMBO_WINDUP_SECONDS = 0.15f   // 연타의 2타째부터의 준비 시간
        const val HIT_MARGIN = 1.3f         // 공격 순간 대상이 사거리의 이 배수 안에 있으면 맞는다.

        // 포즈 보간: 겹침 시간 / 쏠림 / 기울기 / 따라가는 속도
        const val FADE_SECONDS = 0.12f
        const val LOOK_EASE = 22f
        const val WINDUP_PULL = 10f
        const val WINDUP_LEAN = 5f
        const val LUNGE = 26f
        const val LUNGE_LEAN = 8f
        const val KNOCK_PULL = 8f
        const val KNOCK_LEAN = 12f

        // 대기: 숨쉬기 / 눈 깜빡임
        const val BREATH_AMOUNT = 0.015f
        const val BREATH_SECONDS = 2.4f
        const val BLINK_PERIOD = 3.2f
        const val BLINK_SECONDS = 0.14f

        const val KNOCKBACK_SECONDS = 0.3f  // 밀려나는 데 걸리는 시간

        const val FLASH_SECONDS = 0.5f      // 소환 쿨타임이 끝났을 때 칸이 반짝이는 시간

        // 수호자 크기, 타격 위치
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

        // 물방울 슬로우 (확률 / 지속 / 속도 배율)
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

        // 조개 레벨업: 레벨당 속도 +10%, 총량 +250, 비용 = BASE + STEP x 레벨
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

        // 요새 능력치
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
        // 기본 배율에서 발이 오는 화면 y
        const val FEET_SCREEN_Y = (FEET_Y - (WORLD_HEIGHT - WORLD_HEIGHT / DEFAULT_ZOOM)) * DEFAULT_ZOOM
        // 레이드 보스: 걷기 속도 / 앞발 / 브레스 / 휴식 / 날아가는 브레스
        const val BOSS_START_GAP = 300f      // 맵 오른쪽 끝에서 이만큼 안쪽에서 시작
        const val CLAW_FRONT = 260f          // 앞발 피해 범위: 닿는 자리 기준 앞 / 뒤 (뒤는 몸통 안쪽에 붙은 아군까지)
        const val CLAW_BACK = 300f
        const val BREATH_BACK = 300f         // 브레스 피해 범위 뒤쪽 (입 기준, 몸통 안쪽까지)
        const val BREATH_EXTRA = 400f        // 피해 범위는 이펙트 끝보다 이만큼 더 길다.
        const val BOSS_REST_SECONDS = 3.5f   // 브레스 후 휴식
        const val BODY_HALF_WIDTH = 50f      // 일반 아군의 몸 반폭 (브레스 판정용)
        const val BREATH_SPEED = 1500f       // 연출이 뻗는 속도 (피해는 즉시)
        const val BREATH_FADE_LENGTH = 140f
        const val BALL_FPS = 14f
        const val BOSS_SHAKE = 16f
        const val BOSS_SHAKE_SECONDS = 0.3f
        val MIRRORED_SEGMENTS = listOf(Segment(1f, 0.45f), Segment(0.45f, 0.5f), Segment(0.5f, 0f))

        const val ALLY_CENTER_X = 200f   // 아군 요새 중심 x (적 요새는 MAP_WIDTH - 200)
    }
}
