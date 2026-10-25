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
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.CharacterData
import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.Enemies
import mobile.example.bluewave.game.data.Pose
import mobile.example.bluewave.game.data.Team
import mobile.example.bluewave.game.data.UnitStats
import mobile.example.bluewave.game.data.StageInfo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min

// 전투 화면. 가로로 긴 맵(아군 요새 ~ 적 요새)에서 아군과 적이 싸운다. 맵은 손가락으로 끌어 둘러본다.
// 진입: StageSelectScene 팝업의 "전투 시작" -> MainActivity.showBattle. 일시정지 팝업의 "스테이지 나가기"로 onBack().
// UI: 왼쪽 위 일시정지 / 오른쪽 위 조개 재화 / 가운데 아래 소환 칸(5x2)
//
// 좌표: 맵 좌표는 왼쪽 끝이 x=0, 오른쪽 끝이 x=MAP_WIDTH다.
//   cameraX는 화면 왼쪽 끝의 맵 좌표이고, ZOOM배 확대해서 보여 주므로 한 번에 맵의 일부만 보인다.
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
    // 넉백: 체력이 knockbackHpRatio만큼 깎일 때마다 공격이 끊기고 뒤로 밀려난다.
    private class BattleUnit(
        val team: Team,
        val id: String,
        val frames: Map<Pose, List<Int>>,
        val anchors: Map<Int, Float>,
        val stats: UnitStats,
        var x: Float,
        val structure: Boolean = false,
        val halfWidth: Float = 0f    // 요새의 가로 반폭 (사거리를 가장자리 기준으로 재기 위함)
    ) {
        var hp = stats.maxHp
        var pose = Pose.MOVE
        var poseTime = 0f        // 현재 포즈가 된 뒤 흐른 시간
        var age = 0f             // 생성된 뒤 흐른 시간
        var cooldown = 0f        // 다음 공격까지 남은 시간
        var target: BattleUnit? = null
        var knockbacks = 0       // 지금까지 밀려난 횟수
        var knockTime = -1f      // 밀려나는 중이면 경과 시간 (-1 = 아님)
        var knockFromX = 0f      // 밀려나기 시작한 자리
        var knockDistance = 0f   // 이번에 밀려나는 거리
        var hitIndex = 0         // 이번 공격에서 낸 타수
        var stepPhase = 0f       // 걸음 진행도 (걸은 거리에 비례, 1 = 한 걸음)

        // 포즈 전환을 부드럽게 잇는 값
        var prevFrame = 0        // 직전 포즈의 마지막 그림 (새 그림 위에 서서히 지우며 겹친다)
        var fadeTime = 1f        // 포즈가 바뀐 뒤 경과 시간
        var lookX = 0f           // 동작에 따른 앞(+)/뒤(-) 쏠림 (맵 길이)
        var lookLean = 0f        // 동작에 따른 앞(+)/뒤(-) 기울기 (도)
        val dir: Float get() = if (team == Team.UNIT) 1f else -1f   // 아군은 오른쪽, 적은 왼쪽으로 간다.
    }

    // 밀치기 이펙트 (맞은 자리에서 잠깐 터진다)
    private class PushEffect(val x: Float, val y: Float, val dir: Float) {
        var age = 0f
    }
    private val effects = ArrayList<PushEffect>()
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val units = ArrayList<BattleUnit>().apply {
        add(BattleUnit(Team.UNIT, "ally_tower", emptyMap(), emptyMap(), TOWER_STATS, allyRect.centerX(), true, allyRect.width() / 2f))
        add(BattleUnit(Team.ENEMY, "enemy_castle", emptyMap(), emptyMap(), TOWER_STATS, enemyRect.centerX(), true, enemyRect.width() / 2f))
    }
    private var spawnTimer = 0f   // 적 등장 타이머 (시작하자마자 한 마리, 이후 30초마다)

    // 소환 칸의 수호자 (null = 빈 칸). 편성 기능 전까지 1번 칸에 창기사를 고정한다.
    private val slotUnits = arrayOfNulls<CharacterData>(SLOT_COLS * SLOT_ROWS).also {
        it[0] = Characters.all.first { c -> c.id == "spear_knight" }
    }
    private val slotAreas = List(SLOT_COLS * SLOT_ROWS) { i ->
        PressArea { x, y -> !paused && slotUnits[i] != null && slotRect(i).contains(x, y) }
    }
    private val slotRectCache = RectF()

    private fun slotRect(i: Int): RectF {
        val l = summonPanel.left + SLOT_PAD + (i % SLOT_COLS) * (SLOT_SIZE + SLOT_GAP)
        val t = summonPanel.top + SLOT_PAD + (i / SLOT_COLS) * (SLOT_SIZE + SLOT_GAP)
        return slotRectCache.apply { set(l, t, l + SLOT_SIZE, t + SLOT_SIZE) }
    }

    // ───────── UI ─────────
    private val pauseCx = MARGIN + PAUSE_SIZE / 2f
    private val pauseCy = MARGIN + PAUSE_SIZE / 2f
    private val pauseButton = PressArea { x, y ->
        !paused && hypot(x - pauseCx, y - pauseCy) <= PAUSE_SIZE * 0.6f
    }
    private var paused = false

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

    // 조개 재화 (소환용, 아직 얻는 규칙 없음)
    private var shells = 0
    private val shellRect = RectF(WORLD_WIDTH - MARGIN - SHELL_W, MARGIN, WORLD_WIDTH - MARGIN, MARGIN + SHELL_H)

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
    private val cameraY = WORLD_HEIGHT - VIEW_HEIGHT   // 세로는 땅에 고정
    private val maxCameraX = MAP_WIDTH - VIEW_WIDTH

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
        if (paused) return
        updateUnits(dt)
        if (dragging) {
            // 손가락이 오른쪽으로 가면 카메라는 왼쪽으로 간다.
            val moved = -dragDelta / ZOOM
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

    private fun spawnEnemy() {
        val e = Enemies.netBall
        units.add(BattleUnit(Team.ENEMY, e.id, e.frames, emptyMap(), e.stats, enemyRect.left))
    }

    private fun summon(c: CharacterData) {
        units.add(BattleUnit(Team.UNIT, c.id, c.frames, c.anchorX, c.stats, allyRect.right))
    }

    private fun updateUnits(dt: Float) {
        spawnTimer -= dt
        if (spawnTimer <= 0f) {
            spawnEnemy()
            spawnTimer += NET_SPAWN_SECONDS
        }
        for (u in units) {
            u.age += dt
            u.poseTime += dt
            u.cooldown -= dt
            u.fadeTime += dt
        }
        for (u in units) if (u.hp > 0 && !u.structure) {
            updateUnit(u, dt)
            updateLook(u, dt)
        }
        units.removeAll { it.hp <= 0 && !it.structure }   // 체력이 다한 유닛은 사라진다. (요새는 남는다.)
        for (e in effects) e.age += dt
        effects.removeAll { it.age >= PUSH_FX_SECONDS }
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
    private fun frameOf(u: BattleUnit, pose: Pose): Int {
        val frames = u.frames.getValue(pose)
        if (pose == Pose.IDLE && frames.size > 1) {
            return if (u.age % BLINK_PERIOD < BLINK_SECONDS) frames[1] else frames[0]
        }
        return frames[(u.age * (if (pose == Pose.MOVE) MOVE_FPS else IDLE_FPS)).toInt() % frames.size]
    }

    // 두 유닛 사이의 거리 (요새는 가장자리 기준)
    private fun gap(a: BattleUnit, b: BattleUnit): Float = max(0f, abs(a.x - b.x) - a.halfWidth - b.halfWidth)

    // 피해를 주고, 체력이 넉백 기준만큼 더 깎였으면 밀어낸다.
    private fun hit(t: BattleUnit, damage: Int) {
        t.hp -= damage
        val ratio = t.stats.knockbackHpRatio
        if (t.structure || ratio <= 0f || t.hp <= 0) return
        val steps = ((t.stats.maxHp - t.hp) / (t.stats.maxHp * ratio)).toInt()
        if (steps > t.knockbacks) {
            t.knockbacks = steps
            startKnockback(t, KNOCKBACK_DISTANCE)
        }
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

    // 공격 한 타. 마지막 타는 상대를 밀치고 이펙트를 낸다.
    private fun strike(u: BattleUnit) {
        u.hitIndex++
        val t = u.target
        if (t == null || t.hp <= 0 || gap(u, t) > u.stats.range * HIT_MARGIN) return
        hit(t, u.stats.attack)
        if (u.hitIndex >= u.stats.attackHits && u.stats.lastHitPush > 0f && !t.structure && t.hp > 0) {
            startKnockback(t, u.stats.lastHitPush)
            effects.add(PushEffect(t.x - u.dir * PUSH_FX_BACK, GROUND_Y - PUSH_FX_HEIGHT, u.dir))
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

    private fun updateUnit(u: BattleUnit, dt: Float) {
        if (u.knockTime >= 0f) {
            updateKnockback(u, dt)
            return
        }
        // 공격 동작은 시작하면 끝까지 진행한다.
        when (u.pose) {
            // 연타는 2타째부터 짧게 준비한다.
            Pose.WINDUP -> if (u.poseTime >= (if (u.hitIndex > 0) COMBO_WINDUP_SECONDS else WINDUP_SECONDS)) {
                setPose(u, Pose.ATTACK)
                strike(u)   // 이 순간 피해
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
            val next = u.x + u.dir * u.stats.speed * dt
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
        for (u in units) if (!u.structure) drawUnit(g, u)   // 요새는 drawTower로 그린다.
        for (e in effects) drawPushEffect(g, e)
    }

    private fun drawUnit(g: Gfx, u: BattleUnit) {
        val frame = frameOf(u, u.pose)
        val bmp = Assets.bitmap(frame)
        if (u.team == Team.UNIT && u.id == "spear_knight" && u.pose == Pose.MOVE) {
            drawKnightRun(g, u, bmp, u.anchors[frame] ?: (bmp.width / 2f))
        } else {
            drawFrame(g, u, frame, 255)
        }
        // 포즈가 바뀐 직후에는 직전 그림을 위에 겹쳐 서서히 지운다. (뚝 끊겨 보이는 것을 막는다)
        if (u.fadeTime < FADE_SECONDS) drawFrame(g, u, u.prevFrame, ((1f - u.fadeTime / FADE_SECONDS) * 255f).toInt())
    }

    private fun drawFrame(g: Gfx, u: BattleUnit, frame: Int, alpha: Int) {
        val bmp = Assets.bitmap(frame)
        // 배율은 걷기 그림 높이 기준으로 모든 포즈에 똑같이 쓴다. (그림마다 크기가 다르다)
        val ref = Assets.bitmap(u.frames.getValue(Pose.MOVE).first())
        val height = if (u.team == Team.UNIT) ALLY_HEIGHT else NET_HEIGHT
        val bottom = GROUND_Y + if (u.team == Team.UNIT) 20f else 30f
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

    // 밀치기 이펙트: 흰 섬광 + 퍼지는 파란 충격 고리 + 밀치는 방향의 불꽃 (p: 0 시작 ~ 1 끝)
    private fun drawPushEffect(g: Gfx, e: PushEffect) {
        val p = e.age / PUSH_FX_SECONDS
        val fade = 1f - p
        fxPaint.style = Paint.Style.FILL
        fxPaint.color = Color.argb((220 * fade * fade).toInt(), 255, 255, 255)
        g.circle(e.x, e.y, 34f * (1f - p * 0.5f), fxPaint)

        fxPaint.style = Paint.Style.STROKE
        fxPaint.strokeWidth = 12f * fade + 1f
        fxPaint.color = Color.argb((255 * fade).toInt(), 110, 225, 255)
        g.circle(e.x, e.y, 26f + 90f * p, fxPaint)

        fxPaint.strokeCap = Paint.Cap.ROUND
        fxPaint.strokeWidth = 6f * fade + 1f
        for (i in 0 until PUSH_FX_SPARKS) {
            // 밀치는 방향 반원(-80° ~ +80°)으로 퍼진다.
            val a = Math.toRadians((-80.0 + 160.0 * i / (PUSH_FX_SPARKS - 1)))
            val dx = (cos(a) * e.dir).toFloat()
            val dy = sin(a).toFloat()
            val r0 = 40f + 70f * p
            val r1 = r0 + 26f * fade + 8f
            g.line(e.x + dx * r0, e.y + dy * r0, e.x + dx * r1, e.y + dy * r1, fxPaint)
        }
        fxPaint.strokeCap = Paint.Cap.BUTT
    }

    // 창기사 달리기: 걷기 그림 한 장을 상체 / 뒤 다리 / 앞 다리로 잘라 다리를 번갈아 흔들고 몸을 출렁인다.
    // 수치는 데모(spear_knight_demo.html)의 달리기 값.
    private fun drawKnightRun(g: Gfx, a: BattleUnit, bmp: Bitmap, anchorX: Float) {
        val w = bmp.width.toFloat()
        val h = bmp.height.toFloat()
        val s = ALLY_HEIGHT / h                 // 그림 픽셀 -> 맵 길이
        val demoToImage = 0.75f                 // 데모 길이 -> 이 그림 길이
        val p = a.stepPhase                     // 걸음 진행도 (1 = 한 걸음)
        val cut = h * LEG_CUT
        val rearL = w * REAR_LEG_L
        val rearR = w * REAR_LEG_R
        val frontL = w * FRONT_LEG_L

        g.save()
        g.translate(a.x + a.dir * a.lookX, GROUND_Y + 20f - 7f * (1f - cos(p * 2f * PI.toFloat())) * s * demoToImage)   // 출렁임
        g.rotate(a.lookLean, 0f, 0f)   // 앞으로 기울임
        g.scale(s, s)
        g.translate(-anchorX, -h)   // (0,0) = 그림 왼쪽 위

        drawKnightLeg(g, bmp, rearL, rearR, cut, w * REAR_PIVOT_X, h * REAR_PIVOT_Y, p / 2f, demoToImage)
        drawKnightLeg(g, bmp, frontL, w, cut, w * FRONT_PIVOT_X, h * FRONT_PIVOT_Y, p / 2f + 0.5f, demoToImage)

        // 상체: 위쪽 전체 + 다리 자리를 뺀 아래쪽 양옆 (다리 조각이 4px 겹쳐 이음새를 덮는다)
        drawPiece(g, bmp, 0f, 0f, w, cut)
        drawPiece(g, bmp, 0f, cut, rearL, h)
        drawPiece(g, bmp, rearR, cut, frontL, h)
        g.restore()
    }

    // 다리 한 쪽: 그림의 (l, cut)~(r, h) 부분을 pivot(무릎)을 축으로 흔든다.
    private fun drawKnightLeg(g: Gfx, bmp: Bitmap, l: Float, r: Float, cut: Float,
                              pivotX: Float, pivotY: Float, phase: Float, demoToImage: Float) {
        val q = phase - floor(phase)
        val amp = RUN_SWING
        val angle: Float       // 라디안 (양수 = 뒤로)
        val lift: Float
        val shrink: Float
        if (q < RUN_STANCE) {   // 디딤: 바닥을 밀며 뒤로
            angle = amp * (1f - 2f * q / RUN_STANCE) * 0.9f
            lift = 0f
            shrink = 1f
        } else {                // 내딛기: 뒤로 차올렸다가 무릎을 접어 앞으로
            val u = (q - RUN_STANCE) / (1f - RUN_STANCE)
            val e = 0.5f - 0.5f * cos(PI.toFloat() * u)
            val sn = sin(PI.toFloat() * u)
            angle = -amp + 2f * amp * e - 0.38f * sn * (1f - u)
            lift = sn * 24f * demoToImage
            shrink = 1f - 0.26f * sn
        }
        g.save()
        g.translate(pivotX, pivotY - lift)
        g.rotate(-angle * 180f / PI.toFloat(), 0f, 0f)
        g.scale(1f, shrink)
        drawPiece(g, bmp, l, cut - LEG_OVERLAP, r, bmp.height.toFloat(), -pivotX, -pivotY)
        g.restore()
    }

    // 그림의 (l, t)~(r, b) 부분을 (offX, offY)만큼 옮겨 그린다.
    private fun drawPiece(g: Gfx, bmp: Bitmap, l: Float, t: Float, r: Float, b: Float, offX: Float = 0f, offY: Float = 0f) {
        src.set(l.toInt(), t.toInt(), r.toInt(), b.toInt())
        dst.set(l + offX, t + offY, r + offX, b + offY)
        g.bitmap(bmp, src, dst, bitmapPaint)
    }

    override fun draw(g: Gfx) {
        // 맵: 확대하고 카메라만큼 옮긴 좌표계
        g.save()
        g.scale(ZOOM, ZOOM)
        g.translate(-cameraX, -cameraY)

        drawBackground(g)
        drawTower(g, allyTower, allyRect)
        drawTower(g, enemyCastle, enemyRect)
        drawUnits(g)
        g.restore()

        // 화면 고정 요소 (제목, UI, 미니맵)
        g.text(info.title, WORLD_WIDTH / 2f, 70f, titlePaint, shadow = true)
        drawMiniMap(g)
        drawPauseButton(g)
        drawShells(g)
        drawSummonPanel(g)
        if (paused) drawPausePopup(g)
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
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(150, 0, 30, 60)
        g.roundRect(shellRect, SHELL_H / 2f, uiPaint)
        drawShellIcon(g, shellRect.left + SHELL_H / 2f + 4f, shellRect.centerY() + SHELL_H * 0.12f, SHELL_H * 0.36f)
        uiTextPaint.textSize = 44f
        uiTextPaint.textAlign = Paint.Align.RIGHT
        val fm = uiTextPaint.fontMetrics
        g.text(shells.toString(), shellRect.right - 28f, shellRect.centerY() - (fm.ascent + fm.descent) / 2f, uiTextPaint, shadow = true)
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
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(130, 0, 25, 50)
        g.roundRect(summonPanel, 18f, uiPaint)
        for (row in 0 until SLOT_ROWS) for (col in 0 until SLOT_COLS) {
            val l = summonPanel.left + SLOT_PAD + col * (SLOT_SIZE + SLOT_GAP)
            val t = summonPanel.top + SLOT_PAD + row * (SLOT_SIZE + SLOT_GAP)
            dst.set(l, t, l + SLOT_SIZE, t + SLOT_SIZE)
            uiPaint.style = Paint.Style.FILL
            uiPaint.color = Color.argb(120, 120, 200, 235)
            g.roundRect(dst, 10f, uiPaint)

            // 수호자가 있으면 초상화를 칸 모양으로 잘라 넣고 등급 색 테두리를 두른다.
            val unit = slotUnits[row * SLOT_COLS + col]
            if (unit != null) {
                g.save()
                g.clipRoundRect(dst, 10f)
                g.bitmap(Assets.bitmap(unit.portrait), null, dst, bitmapPaint)
                if (slotAreas[row * SLOT_COLS + col].pressed) {
                    uiPaint.color = Color.argb(70, 0, 0, 0)
                    g.roundRect(dst, 10f, uiPaint)
                }
                g.restore()
            }
            uiPaint.style = Paint.Style.STROKE
            uiPaint.strokeWidth = 3f
            uiPaint.color = unit?.grade?.color ?: Color.argb(200, 220, 245, 255)
            g.roundRect(dst, 10f, uiPaint)
        }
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
            if (x + w >= cameraX && x <= cameraX + VIEW_WIDTH) drawSegment(g, seg, x, w)
            x += w
        }
    }

    // 그림의 srcStart~srcEnd 부분을 맵 x ~ x+w에 그린다. (srcStart > srcEnd면 좌우 반전)
    private fun drawSegment(g: Gfx, seg: Segment, x: Float, w: Float) {
        val from = min(seg.srcStart, seg.srcEnd)
        val to = max(seg.srcStart, seg.srcEnd)
        src.set((from * background.width).toInt(), 0, (to * background.width).toInt(), background.height)
        dst.set(x, 0f, x + w, WORLD_HEIGHT)
        if (seg.srcStart > seg.srcEnd) {
            g.save()
            g.scale(-1f, 1f, x + w / 2f, 0f)   // 구간 가운데 기준으로 뒤집기
            g.bitmap(background, src, dst, bitmapPaint)
            g.restore()
        } else {
            g.bitmap(background, src, dst, bitmapPaint)
        }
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
        dst.set(left + cameraX * scale, top - 3f, left + (cameraX + VIEW_WIDTH) * scale, top + barH + 3f)
        g.roundRect(dst, 6f, barPaint)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        if (paused) {
            if (closeArea.onTouch(action, x, y)) paused = false
            if (exitArea.onTouch(action, x, y)) onBack()
            return
        }
        for ((i, area) in slotAreas.withIndex()) {
            if (area.onTouch(action, x, y)) slotUnits[i]?.let { summon(it) }   // 소환
        }
        if (pauseButton.onTouch(action, x, y)) {
            paused = true
            dragging = false
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                // 일시정지 버튼, 재화, 소환 칸 위에서 시작한 터치는 화면을 끌지 않는다.
                dragging = !(hypot(x - pauseCx, y - pauseCy) <= PAUSE_SIZE * 0.7f ||
                    summonPanel.contains(x, y) || shellRect.contains(x, y))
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
        const val SHELL_W = 220f         // 재화 표시 크기
        const val SHELL_H = 84f

        const val SLOT_COLS = 5          // 소환 칸 (가로 x 세로)
        const val SLOT_ROWS = 2
        const val SLOT_SIZE = 84f
        const val SLOT_GAP = 8f
        const val SLOT_PAD = 10f

        const val ZOOM = 1.3f                          // 확대 배율
        const val VIEW_WIDTH = WORLD_WIDTH / ZOOM      // 한 번에 보이는 맵 구간 (가로)
        const val VIEW_HEIGHT = WORLD_HEIGHT / ZOOM    // 한 번에 보이는 맵 구간 (세로)

        const val IMAGE_WIDTH = WORLD_WIDTH            // 그림 한 장이 맵에서 차지하는 가로 길이
        val SEGMENTS = listOf(Segment(0f, 0.5f), Segment(0.5f, 0.45f), Segment(0.45f, 1f))
        const val MAP_WIDTH = IMAGE_WIDTH * (0.5f + 0.05f + 0.55f)   // 맵 전체 가로 길이 (1760)

        // 창기사 달리기 모션 (RUN_STEP_LENGTH 외에는 데모의 값)
        const val RUN_STEP_LENGTH = 28f     // 한 걸음 동안 나아가는 거리 (맵 길이)
        const val RUN_SWING = 0.4f          // 다리가 흔들리는 각도 (라디안)
        const val RUN_STANCE = 0.38f        // 한 걸음 중 바닥을 딛고 있는 비율
        const val RUN_TILT = 6.5f           // 앞으로 기울이는 각도 (도)
        const val LEG_CUT = 0.822f          // 상체와 다리를 가르는 높이 (그림 높이 대비)
        const val LEG_OVERLAP = 4f
        const val REAR_LEG_L = 0.329f       // 뒤 다리 가로 범위
        const val REAR_LEG_R = 0.458f
        const val FRONT_LEG_L = 0.6f        // 앞 다리는 여기부터 오른쪽 끝까지
        const val REAR_PIVOT_X = 0.382f     // 다리를 흔드는 축 (그림 대비)
        const val REAR_PIVOT_Y = 0.822f
        const val FRONT_PIVOT_X = 0.684f
        const val FRONT_PIVOT_Y = 0.829f

        const val ALLY_HEIGHT = 170f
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

        // 밀치기 이펙트
        const val PUSH_FX_SECONDS = 0.4f
        const val PUSH_FX_SPARKS = 7
        const val PUSH_FX_BACK = 30f     // 맞은 유닛 가운데에서 공격한 쪽으로 이만큼 떨어진 자리
        const val PUSH_FX_HEIGHT = 60f   // 바닥에서의 높이 (가슴)

        const val KNOCKBACK_DISTANCE = 120f // 한 번 밀려나는 거리
        const val KNOCKBACK_SECONDS = 0.3f  // 밀려나는 데 걸리는 시간

        // 요새 능력치 (임시). 움직이거나 공격하지 않고 넉백도 없다.
        val TOWER_STATS = UnitStats(maxHp = 500, attack = 0, range = 0f, speed = 0f, attackInterval = 0f)

        const val NET_SPAWN_SECONDS = 30f   // 폐그물이 나오는 간격
        const val NET_HEIGHT = 150f
        const val NET_STOP_GAP = 60f        // 아군 요새 오른쪽에서 이만큼 떨어져 멈춤

        const val GROUND_Y = 730f        // 바닥 높이
        const val TOWER_HEIGHT = 310f    // 요새를 그리는 높이
        const val ALLY_CENTER_X = 200f   // 아군 요새 중심 x (적 요새는 MAP_WIDTH - 200)
    }
}
