package mobile.example.bluewave.game.scene

import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import mobile.example.bluewave.R
import mobile.example.bluewave.game.component.CurrencyHud
import mobile.example.bluewave.game.component.CurrencyIcon
import mobile.example.bluewave.game.component.ImageButton
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.GPath
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.CharacterData
import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.PlayerData
import mobile.example.bluewave.game.data.PullResult

// 수호자 뽑기 화면. 대기 -> (1회/5회 버튼) -> 확인 팝업 -> 소환 연출 -> 카드 공개 -> 대기 순서로 흐른다.
// 배경 그림에 제단과 "1회 뽑기 / 5회 뽑기" 버튼이 포함되어 있어서, 버튼은 위치(비율)만 정해 터치를 처리한다.
// 대기 연출(빛줄기, 소환진, 물방울 빛, 기포, 반짝임)과 뽑기 연출은 모두 코드로 그린다.
// 뽑기는 진주를 쓴다.
class GachaScene(private val exit: () -> Unit) : Scene {

    private enum class Phase { IDLE, CONFIRM, SUMMON, REVEAL }

    private val bg = Assets.bitmap(R.drawable.background_gacha)
    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private val rnd = Random(21)

    private var time = 0f
    private var phase = Phase.IDLE
    private var phaseT = 0f        // 현재 단계가 시작된 뒤 지난 시간
    private var pendingCount = 1   // 확인 팝업에서 묻고 있는 뽑기 횟수
    private var results: List<PullResult> = emptyList()
    private var resultColor = Color.WHITE   // 이번 뽑기 최고 등급 색

    private var flash = 0f         // 화면 전체 흰 번쩍임 (0~1)
    private var shockT = -1f       // 충격파 진행 시간 (음수면 없음)
    private var revealT = 0f
    private var revealed = BooleanArray(0)

    // ───────── 터치 영역 ─────────

    private fun ratio(l: Float, t: Float, r: Float, b: Float) =
        RectF(l * WORLD_WIDTH, t * WORLD_HEIGHT, r * WORLD_WIDTH, b * WORLD_HEIGHT)

    // 배경 그림에 그려진 두 버튼의 위치
    private val singleRect = ratio(0.505f, 0.780f, 0.733f, 0.935f)
    private val fiveRect = ratio(0.747f, 0.778f, 0.972f, 0.935f)
    private val singleArea = PressArea { x, y -> singleRect.contains(x, y) }
    private val fiveArea = PressArea { x, y -> fiveRect.contains(x, y) }

    // 확인 팝업
    private val popRect = RectF(
        (WORLD_WIDTH - POP_W) / 2f, (WORLD_HEIGHT - POP_H) / 2f,
        (WORLD_WIDTH + POP_W) / 2f, (WORLD_HEIGHT + POP_H) / 2f
    )
    private val okRect = RectF(popRect.centerX() + 20f, popRect.bottom - 120f, popRect.centerX() + 20f + 230f, popRect.bottom - 40f)
    private val cancelRect = RectF(popRect.centerX() - 20f - 230f, okRect.top, popRect.centerX() - 20f, okRect.bottom)
    private val okArea = PressArea { x, y -> okRect.contains(x, y) }
    private val cancelArea = PressArea { x, y -> cancelRect.contains(x, y) }

    private val closeArea = PressArea { _, _ -> true }   // 카드 공개 중 아무 곳이나 누르면 진행/닫기

    private val back = ImageButton(
        Assets.bitmap(R.drawable.interface_button_back), MARGIN + BACK_SIZE / 2f, MARGIN + BACK_SIZE / 2f, BACK_SIZE
    ) { exit() }

    private val hud = CurrencyHud(listOf(Currency.BOTTLE, Currency.PEARL), WORLD_WIDTH - MARGIN - CurrencyHud.widthFor(2), MARGIN)
    private var toastTime = 0f   // "진주나 편지가 부족합니다" 안내 남은 시간
    private val toastBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(4, 24, 44) }
    private val toastRect = RectF(WORLD_WIDTH / 2f - 190f, 300f, WORLD_WIDTH / 2f + 190f, 364f)

    // ───────── 페인트 ─────────

    private val addMode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val addPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = addMode }
    private val addStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = addMode
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; alpha = 90 }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.rgb(255, 215, 110)
    }
    private val dimPaint = Paint().apply { color = Color.BLACK }
    private val flashPaint = Paint().apply { color = Color.WHITE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private val rayPath = GPath()
    private val starPath = GPath()
    private val dashPoints = FloatArray((DASH_STEPS + 1) * 2)
    private val wavePoints = FloatArray(25 * 2)

    // ───────── 연출 입자 ─────────

    private class Bubble(var x: Float, var y: Float, val r: Float, val speed: Float, val phase: Float)

    private class Spark(var x: Float, var y: Float, val vx: Float, val vy: Float, val life: Float,
                        val size: Float, val color: Int, val star: Boolean) {
        var age = 0f
    }

    private val bubbles = List(16) { newBubble(randomY = true) }
    private val sparks = ArrayList<Spark>()
    private var idleAcc = 0f
    private var chargeAcc = 0f

    private fun newBubble(randomY: Boolean) = Bubble(
        x = rnd.nextFloat() * WORLD_WIDTH,
        y = if (randomY) rnd.nextFloat() * WORLD_HEIGHT else WORLD_HEIGHT + 10f,
        r = 3f + rnd.nextFloat() * 7f,
        speed = 22f + rnd.nextFloat() * 38f,
        phase = rnd.nextFloat() * 6.28f
    )

    // ───────── 단계 전환 ─────────

    private fun costOf(count: Int) = if (count == 1) COST_SINGLE else COST_FIVE

    // 진주가 모자라면 팝업을 열지 않고 안내만 띄운다.
    private fun openConfirm(count: Int) {
        if (!PlayerData.canPayGacha(count, costOf(count))) {
            toastTime = TOAST_SECONDS
            return
        }
        pendingCount = count
        phase = Phase.CONFIRM
        phaseT = 0f
    }

    // 확인을 누르면 결과를 정하고 값을 낸 뒤 소환 연출을 시작한다.
    private fun startSummon() {
        val pulled = PlayerData.gacha(costOf(pendingCount), List(pendingCount) { Characters.rollGacha() })
        if (pulled == null) {
            phase = Phase.IDLE
            toastTime = TOAST_SECONDS
            return
        }
        results = pulled
        resultColor = results.maxBy { it.character.grade.ordinal }.character.grade.color
        phase = Phase.SUMMON
        phaseT = 0f
        chargeAcc = 0f
    }

    private fun startReveal() {
        phase = Phase.REVEAL
        phaseT = 0f
        revealT = 0f
        revealed = BooleanArray(results.size)
        shockT = 0f
        burst(ORB_X, ORB_Y, resultColor, 70)
    }

    private fun revealDoneAt() = revealStart(results.size - 1) + FLIP_SECONDS + 0.3f
    private fun revealStart(i: Int) = REVEAL_DELAY + i * REVEAL_STAGGER

    // ───────── Scene ─────────

    override fun update(dt: Float) {
        time += dt
        phaseT += dt
        back.visible = phase == Phase.IDLE
        if (toastTime > 0f) toastTime -= dt

        for (b in bubbles) {
            b.y -= b.speed * dt
            if (b.y < -10f) {
                b.x = rnd.nextFloat() * WORLD_WIDTH
                b.y = WORLD_HEIGHT + 10f
            }
        }
        updateSparks(dt)
        if (shockT >= 0f) {
            shockT += dt
            if (shockT > SHOCK_SECONDS) shockT = -1f
        }

        when (phase) {
            Phase.IDLE, Phase.CONFIRM -> spawnIdleSparks(dt)
            Phase.SUMMON -> {
                flash = chargeProgress().let { it * it * it * it * it }
                spawnChargeSparks(dt)
                if (phaseT >= SUMMON_SECONDS) {
                    startReveal()
                    flash = 1f
                }
            }
            Phase.REVEAL -> {
                flash = max(0f, flash - dt * 2.2f)
                revealT += dt
                for (i in results.indices) {
                    if (!revealed[i] && flipOf(i) >= 0.5f) {
                        revealed[i] = true
                        burst(cardCenterX(i), CARD_CY, results[i].character.grade.color, 36)
                    }
                }
            }
        }
    }

    private fun chargeProgress() = min(1f, phaseT / SUMMON_SECONDS)

    private fun updateSparks(dt: Float) {
        val iter = sparks.iterator()
        while (iter.hasNext()) {
            val s = iter.next()
            s.age += dt
            if (s.age >= s.life) {
                iter.remove()
                continue
            }
            s.x += s.vx * dt
            s.y += s.vy * dt
        }
    }

    // 대기 중: 소환진 위에서 반짝임이 천천히 올라간다.
    private fun spawnIdleSparks(dt: Float) {
        idleAcc += IDLE_SPARK_RATE * dt
        while (idleAcc >= 1f) {
            idleAcc -= 1f
            if (sparks.size >= MAX_SPARKS) break
            val a = rnd.nextFloat() * 2f * PI.toFloat()
            sparks.add(
                Spark(
                    RING_X + cos(a) * RING_RX * 0.9f, RING_Y + sin(a) * RING_RY * 0.9f,
                    (rnd.nextFloat() - 0.5f) * 14f, -(30f + rnd.nextFloat() * 45f), 1.6f + rnd.nextFloat() * 1.2f,
                    5f + rnd.nextFloat() * 6f, Color.rgb(170, 235, 255), rnd.nextFloat() < 0.5f
                )
            )
        }
    }

    // 소환 중: 사방의 빛 알갱이가 물방울로 빨려 든다.
    private fun spawnChargeSparks(dt: Float) {
        chargeAcc += (40f + 140f * chargeProgress()) * dt
        while (chargeAcc >= 1f) {
            chargeAcc -= 1f
            if (sparks.size >= MAX_SPARKS) break
            val a = rnd.nextFloat() * 2f * PI.toFloat()
            val dist = 260f + rnd.nextFloat() * 220f
            val x = ORB_X + cos(a) * dist
            val y = ORB_Y + sin(a) * dist * 0.7f
            val life = 0.7f + rnd.nextFloat() * 0.4f
            val color = if (rnd.nextFloat() < 0.5f) resultColor else Color.WHITE
            sparks.add(Spark(x, y, (ORB_X - x) / life, (ORB_Y - y) / life, life, 4f + rnd.nextFloat() * 4f, color, false))
        }
    }

    private fun burst(x: Float, y: Float, color: Int, count: Int) {
        repeat(count) {
            val a = rnd.nextFloat() * 2f * PI.toFloat()
            val speed = 90f + rnd.nextFloat() * 260f
            if (sparks.size < MAX_SPARKS + 80) {
                sparks.add(
                    Spark(x, y, cos(a) * speed, sin(a) * speed, 0.7f + rnd.nextFloat() * 0.7f,
                        5f + rnd.nextFloat() * 7f, if (rnd.nextFloat() < 0.3f) Color.WHITE else color, rnd.nextFloat() < 0.55f)
                )
            }
        }
    }

    // ───────── 그리기 ─────────

    override fun draw(g: Gfx) {
        val charge = if (phase == Phase.SUMMON) chargeProgress() else 0f

        g.save()
        if (phase == Phase.SUMMON) {   // 소환 중에는 화면이 점점 크게 떨린다. (가장자리가 비지 않게 살짝 확대)
            val shake = 7f * charge
            g.scale(1.02f, 1.02f, WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f)
            g.translate(sin(time * 53f) * shake, cos(time * 47f) * shake)
        }
        dst.set(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT)
        g.bitmap(bg, null, dst, bgPaint)
        drawRays(g, charge)
        drawAltar(g, charge)
        drawBubbles(g)
        g.restore()

        if (phase != Phase.REVEAL) drawButtonFeedback(g)
        hud.draw(g)
        if (phase == Phase.REVEAL) drawReveal(g)
        drawSparks(g)
        drawShock(g)
        back.draw(g)
        if (phase == Phase.CONFIRM) drawConfirm(g)
        drawToast(g)

        if (flash > 0f) {
            flashPaint.alpha = alpha(flash)
            g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, flashPaint)
        }
    }

    // 위에서 내려오는 빛줄기. 천천히 흔들리고 밝기가 숨 쉰다.
    private fun drawRays(g: Gfx, charge: Float) {
        for (i in 0 until RAY_COUNT) {
            val sway = sin(time * 0.5f + i * 1.9f)
            val top = WORLD_WIDTH / 2f + (i - 3) * 55f + sway * 20f
            val bottom = WORLD_WIDTH / 2f + (i - 3) * 190f + sway * 50f
            val half = 18f + (i % 3) * 8f
            val a = (0.05f + 0.04f * (0.5f + 0.5f * sin(time * 0.9f + i * 1.3f))) * (1f + charge * 3f)
            addPaint.color = Color.rgb(170, 235, 255)
            // 아래로 갈수록 옅어지도록 띠 여러 개로 나눠 그린다.
            for (k in 0 until RAY_BANDS) {
                val t0 = k.toFloat() / RAY_BANDS
                val t1 = (k + 1).toFloat() / RAY_BANDS
                addPaint.alpha = alpha(a * (1f - (t0 + t1) / 2f))
                rayPath.reset()
                rayPath.moveTo(lerp(top - half * 0.3f, bottom - half * 3f, t0), RAY_BOTTOM * t0)
                rayPath.lineTo(lerp(top + half * 0.3f, bottom + half * 3f, t0), RAY_BOTTOM * t0)
                rayPath.lineTo(lerp(top + half * 0.3f, bottom + half * 3f, t1), RAY_BOTTOM * t1)
                rayPath.lineTo(lerp(top - half * 0.3f, bottom - half * 3f, t1), RAY_BOTTOM * t1)
                rayPath.close()
                g.path(rayPath, addPaint)
            }
        }
    }

    // 소환진 링이 돌고, 물결이 퍼지고, 물방울이 빛난다.
    private fun drawAltar(g: Gfx, charge: Float) {
        val pulse = 0.5f + 0.5f * sin(time * 2f)
        val color = if (phase == Phase.SUMMON) lerpColor(Color.rgb(120, 230, 255), resultColor, charge) else Color.rgb(120, 230, 255)

        // 바닥에서 퍼지는 물결
        val period = 3.2f - 2.2f * charge
        for (k in 0 until 3) {
            val t = ((time / period) + k / 3f) % 1f
            addStroke.color = color
            addStroke.alpha = alpha((1f - t) * (0.35f + 0.4f * charge))
            addStroke.strokeWidth = 3f
            g.oval(RING_X - RING_RX * (0.3f + 0.75f * t), RING_Y - RING_RY * (0.3f + 0.75f * t),
                RING_X + RING_RX * (0.3f + 0.75f * t), RING_Y + RING_RY * (0.3f + 0.75f * t), addStroke)
        }

        // 돌아가는 룬 링
        val speed = 14f + 160f * charge * charge
        addStroke.color = color
        addStroke.alpha = alpha(0.55f + 0.3f * pulse + 0.15f * charge)
        addStroke.strokeWidth = 3.5f
        drawDashedEllipse(g, RING_X, RING_Y, RING_RX * 0.98f, RING_RY * 0.98f, time * speed, 18)
        addStroke.alpha = alpha(0.5f + 0.3f * pulse)
        drawDashedEllipse(g, RING_X, RING_Y, RING_RX * 0.66f, RING_RY * 0.66f, -time * speed * 1.4f, 12)

        // 물방울 빛
        val radius = (86f + 12f * pulse) * (1f + charge * 2.4f)
        g.glow(ORB_X, ORB_Y, radius, withAlpha(color, alpha(0.3f + 0.2f * pulse + 0.5f * charge)))
        g.glow(ORB_X, ORB_Y, radius * 0.45f, withAlpha(Color.WHITE, alpha(0.25f + 0.45f * charge)))
    }

    // 점선처럼 끊어진 타원. 각 조각을 꺾은선으로 그린다.
    private fun drawDashedEllipse(g: Gfx, cx: Float, cy: Float, rx: Float, ry: Float, rotate: Float, dashes: Int) {
        val span = 360f / dashes * 0.55f
        for (d in 0 until dashes) {
            val start = rotate + d * 360f / dashes
            for (k in 0..DASH_STEPS) {
                val a = (start + span * k / DASH_STEPS) * PI.toFloat() / 180f
                dashPoints[k * 2] = cx + cos(a) * rx
                dashPoints[k * 2 + 1] = cy + sin(a) * ry
            }
            g.polyline(dashPoints, DASH_STEPS + 1, addStroke)
        }
    }

    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = 30 }
    private val bubbleLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 130
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }

    private fun drawBubbles(g: Gfx) {
        for (b in bubbles) {
            val x = b.x + sin(time * 1.3f + b.phase) * 8f
            g.circle(x, b.y, b.r, bubbleFill)
            g.circle(x, b.y, b.r, bubbleLine)
        }
    }

    private fun drawSparks(g: Gfx) {
        for (s in sparks) {
            val env = sin(s.age / s.life * PI.toFloat())   // 나타났다 사라지는 정도
            addPaint.color = s.color
            addPaint.alpha = alpha(0.9f * env)
            if (s.star) drawStar(g, s.x, s.y, s.size * (0.4f + 0.6f * env)) else g.circle(s.x, s.y, s.size * (0.6f + 0.4f * env), addPaint)
        }
    }

    // 네 갈래 별 + 은은한 빛 번짐
    private fun drawStar(g: Gfx, x: Float, y: Float, r: Float) {
        starPath.reset()
        for (k in 0 until 8) {
            val ang = k * (PI.toFloat() / 4f)
            val rr = if (k % 2 == 0) r else r * 0.28f
            if (k == 0) starPath.moveTo(x + cos(ang) * rr, y + sin(ang) * rr) else starPath.lineTo(x + cos(ang) * rr, y + sin(ang) * rr)
        }
        starPath.close()
        g.path(starPath, addPaint)
        val a = addPaint.alpha
        addPaint.alpha = a / 4
        g.circle(x, y, r * 0.9f, addPaint)
        addPaint.alpha = a
    }

    // 소환 직후 화면 가운데에서 퍼져 나가는 충격파
    private fun drawShock(g: Gfx) {
        if (shockT < 0f) return
        val t = shockT / SHOCK_SECONDS
        addStroke.color = resultColor
        addStroke.alpha = alpha(0.8f * (1f - t))
        addStroke.strokeWidth = 14f * (1f - t) + 2f
        val r = 80f + 900f * (1f - (1f - t) * (1f - t))
        g.circle(WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f, r, addStroke)
    }

    // 버튼 그림에는 진주 값이 그려져 있다.
    private fun drawBottleCost(g: Gfx, l: Float, r: Float, color: Int, count: Int) {
        if (!PlayerData.paysWithBottle(count)) return
        fillPaint.color = color
        fillPaint.alpha = 255
        dst.set(l, 698f, r, 734f)
        g.roundRect(dst, 18f, fillPaint)
        CurrencyIcon.draw(g, Currency.BOTTLE, l + 30f, 716f, 15f)
        drawText(g, count.toString(), (l + r) / 2f + 14f, 716f, 30f, Color.WHITE, false)
    }

    // 두 버튼 테두리가 은은하게 반짝이고, 누르는 동안 어두워진다.
    private fun drawButtonFeedback(g: Gfx) {
        if (phase == Phase.IDLE || phase == Phase.CONFIRM) {
            drawBottleCost(g, 957f, 1096f, Color.rgb(0, 63, 148), 1)
            drawBottleCost(g, 1342f, 1483f, Color.rgb(118, 6, 92), 5)
        }
        if (phase == Phase.IDLE || phase == Phase.CONFIRM) {
            val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.8f)
            glowPaint.alpha = alpha(0.15f + 0.4f * pulse)
            g.roundRect(singleRect, singleRect.height() / 2f, glowPaint)
            g.roundRect(fiveRect, fiveRect.height() / 2f, glowPaint)
        }
        if (phase == Phase.IDLE) {
            if (singleArea.pressed) g.roundRect(singleRect, singleRect.height() / 2f, pressPaint)
            if (fiveArea.pressed) g.roundRect(fiveRect, fiveRect.height() / 2f, pressPaint)
        }
    }

    private fun drawToast(g: Gfx) {
        if (toastTime <= 0f) return
        val a = min(1f, toastTime / 0.4f)   // 마지막 0.4초 동안 사라진다.
        toastBg.alpha = alpha(0.75f * a)
        g.roundRect(toastRect, 32f, toastBg)
        drawText(g, "진주나 편지가 부족합니다", toastRect.centerX(), toastRect.centerY(), 36f, withAlpha(Color.WHITE, alpha(a)), false)
    }

    // ───────── 확인 팝업 ─────────

    private fun drawConfirm(g: Gfx) {
        val open = min(1f, phaseT / OPEN_SECONDS)
        dimPaint.alpha = alpha(0.6f * open)
        g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, dimPaint)

        val scale = 0.85f + 0.15f * easeOut(open)
        g.save()
        g.scale(scale, scale, WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f)

        fillPaint.color = Color.rgb(6, 30, 56)
        fillPaint.alpha = 240
        g.roundRect(popRect, 36f, fillPaint)
        strokePaint.color = Color.rgb(255, 215, 110)
        strokePaint.strokeWidth = 6f
        g.roundRect(popRect, 36f, strokePaint)
        strokePaint.color = Color.rgb(90, 200, 240)
        strokePaint.alpha = 140
        strokePaint.strokeWidth = 2f
        dst.set(popRect.left + 14f, popRect.top + 14f, popRect.right - 14f, popRect.bottom - 14f)
        g.roundRect(dst, 26f, strokePaint)

        drawText(g, "${pendingCount}회 뽑기", popRect.centerX(), popRect.top + 70f, 54f, Color.rgb(255, 225, 130), true)
        drawText(g, "수호자를 뽑으시겠습니까?", popRect.centerX(), popRect.top + 135f, 40f, Color.WHITE, false)
        val bottle = PlayerData.paysWithBottle(pendingCount)   // 유리병 편지가 있으면 편지로 낸다.
        CurrencyIcon.draw(g, if (bottle) Currency.BOTTLE else Currency.PEARL, popRect.centerX() - 62f, popRect.top + 205f, 20f)
        drawText(g, (if (bottle) pendingCount else costOf(pendingCount)).toString(), popRect.centerX() + 20f, popRect.top + 205f, 40f, Color.WHITE, true)

        drawPopButton(g, cancelRect, "취소", Color.rgb(60, 82, 118), cancelArea.pressed)
        drawPopButton(g, okRect, "확인", Color.rgb(30, 150, 195), okArea.pressed)
        g.restore()
    }

    private fun drawPopButton(g: Gfx, r: RectF, label: String, color: Int, pressed: Boolean) {
        fillPaint.color = color
        fillPaint.alpha = 255
        g.roundRect(r, r.height() / 2f, fillPaint)
        strokePaint.color = Color.WHITE
        strokePaint.alpha = 200
        strokePaint.strokeWidth = 3f
        g.roundRect(r, r.height() / 2f, strokePaint)
        if (pressed) g.roundRect(r, r.height() / 2f, pressPaint)
        drawText(g, label, r.centerX(), r.centerY(), 42f, Color.WHITE, true)
    }

    // ───────── 카드 공개 ─────────

    // 카드가 뒤집히는 정도 (0 = 뒷면, 1 = 앞면)
    private fun flipOf(i: Int) = ((revealT - revealStart(i)) / FLIP_SECONDS).coerceIn(0f, 1f)

    private fun cardCenterX(i: Int): Float {
        val n = results.size
        return if (n == 1) WORLD_WIDTH / 2f else WORLD_WIDTH / 2f + (i - (n - 1) / 2f) * (CARD_W + CARD_GAP)
    }

    private fun drawReveal(g: Gfx) {
        dimPaint.alpha = alpha(0.68f * min(1f, revealT / 0.4f))
        g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, dimPaint)

        val n = results.size
        val baseScale = if (n == 1) 1.3f else 1f
        for (i in 0 until n) {
            val appear = easeOut(((revealT - i * 0.08f) / 0.3f).coerceIn(0f, 1f))
            if (appear <= 0f) continue
            val flip = flipOf(i)
            val cx = cardCenterX(i)

            if (flip >= 0.5f) {   // 앞면이 나온 뒤 등급 색 빛이 뒤에서 퍼진다.
                val k = (flip - 0.5f) * 2f
                g.glow(cx, CARD_CY, (CARD_H * 0.75f + 30f * sin(time * 3f + i)) * baseScale,
                    withAlpha(results[i].character.grade.color, alpha(0.55f * k)))
            }

            val s = baseScale * appear * (1f + 0.12f * sin(flip * PI.toFloat()))   // 뒤집히며 살짝 커진다.
            g.save()
            g.scale(s * max(0.02f, abs(cos(flip * PI.toFloat()))), s, cx, CARD_CY)
            dst.set(cx - CARD_W / 2f, CARD_CY - CARD_H / 2f, cx + CARD_W / 2f, CARD_CY + CARD_H / 2f)
            if (flip < 0.5f) drawCardBack(g, dst) else drawCardFront(g, results[i], dst)
            g.restore()
        }

        if (revealT >= revealStart(0) + FLIP_SECONDS) {
            drawText(g, "수호자 획득!", WORLD_WIDTH / 2f, 92f, 62f, Color.WHITE, true)
        }
        if (revealT >= revealDoneAt()) {
            drawText(g, "화면을 터치해 닫기", WORLD_WIDTH / 2f, WORLD_HEIGHT - 52f, 34f, withAlpha(Color.WHITE, alpha(0.55f + 0.4f * sin(time * 3f))), false)
        }
    }

    private fun drawCardBack(g: Gfx, r: RectF) {
        fillPaint.color = Color.rgb(10, 48, 88)
        fillPaint.alpha = 255
        g.roundRect(r, 24f, fillPaint)
        strokePaint.color = Color.rgb(255, 215, 110)
        strokePaint.alpha = 255
        strokePaint.strokeWidth = 6f
        g.roundRect(r, 24f, strokePaint)
        strokePaint.color = Color.rgb(90, 200, 240)
        strokePaint.alpha = 150
        strokePaint.strokeWidth = 2f
        g.roundRect(r.left + 14f, r.top + 14f, r.right - 14f, r.bottom - 14f, 16f, strokePaint)

        // 물결 무늬 세 줄
        for (k in 0 until 3) {
            val y = r.centerY() + 60f + k * 22f
            for (j in 0..24) {
                val x = r.left + 28f + (r.width() - 56f) * j / 24f
                wavePoints[j * 2] = x
                wavePoints[j * 2 + 1] = y + sin(j * 0.9f + k) * 6f
            }
            g.polyline(wavePoints, 25, strokePaint)
        }
        // 진주
        g.glow(r.centerX(), r.centerY() - 24f, 70f, Color.argb(90, 150, 230, 255))
        fillPaint.color = Color.rgb(238, 246, 255)
        g.circle(r.centerX(), r.centerY() - 24f, 30f, fillPaint)
        fillPaint.color = Color.WHITE
        g.circle(r.centerX() - 10f, r.centerY() - 36f, 8f, fillPaint)
    }

    private fun drawCardFront(g: Gfx, pull: PullResult, r: RectF) {
        val c = pull.character
        fillPaint.color = Color.rgb(6, 28, 52)
        fillPaint.alpha = 255
        g.roundRect(r, 24f, fillPaint)

        // 초상화: 칸을 꽉 채우도록 가로나 세로를 잘라서 그린다.
        val bmp = Assets.bitmap(c.portrait)
        val art = RectF(r.left + 12f, r.top + 12f, r.right - 12f, r.bottom - 98f)
        val ratio = art.width() / art.height()
        val src = if (ratio < 1f) {
            val w = (bmp.height * ratio).toInt()
            Rect((bmp.width - w) / 2, 0, (bmp.width + w) / 2, bmp.height)
        } else {
            val h = (bmp.width / ratio).toInt()
            Rect(0, (bmp.height - h) / 2, bmp.width, (bmp.height + h) / 2)
        }
        g.bitmap(bmp, src, art, bgPaint)

        drawText(g, c.name, r.centerX(), r.bottom - 64f, 36f, Color.WHITE, true)
        val outcome = when (pull.kind) {
            PullResult.Kind.NEW -> "NEW"
            PullResult.Kind.LEVEL_UP -> "Lv.${pull.level - 1} → ${pull.level}"
            PullResult.Kind.CORAL -> "산호 +${pull.coral}"
        }
        drawText(g, "${c.grade.label} · $outcome", r.centerX(), r.bottom - 30f, 24f, c.grade.color, false)

        strokePaint.color = c.grade.color
        strokePaint.alpha = 255
        strokePaint.strokeWidth = 6f
        g.roundRect(r, 24f, strokePaint)
    }

    // ───────── 글씨 / 도우미 ─────────

    // (cx, cy)가 글씨의 세로 가운데가 되도록 그린다.
    private fun drawText(g: Gfx, text: String, cx: Float, cy: Float, size: Float, color: Int, shadow: Boolean) {
        textPaint.color = color
        textPaint.textSize = size
        val fm = textPaint.fontMetrics
        g.text(text, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint, shadow)
    }

    private fun alpha(f: Float) = (f * 255f).toInt().coerceIn(0, 255)
    private fun withAlpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)
    private fun easeOut(t: Float) = 1f - (1f - t) * (1f - t)
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun lerpColor(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
    )

    override fun onTouch(action: Int, x: Float, y: Float) {
        hud.onTouch(action, x, y)
        when (phase) {
            Phase.IDLE -> {
                back.onTouch(action, x, y)
                if (singleArea.onTouch(action, x, y)) openConfirm(1)
                if (fiveArea.onTouch(action, x, y)) openConfirm(5)
            }
            Phase.CONFIRM -> {
                if (phaseT < OPEN_SECONDS) return   // 열리는 동안은 터치를 받지 않는다.
                if (okArea.onTouch(action, x, y)) startSummon()
                else if (cancelArea.onTouch(action, x, y)) phase = Phase.IDLE
            }
            Phase.SUMMON -> {}
            Phase.REVEAL -> {
                if (!closeArea.onTouch(action, x, y)) return
                if (revealT < revealDoneAt()) revealT = revealDoneAt() else phase = Phase.IDLE   // 처음엔 건너뛰기, 그다음엔 닫기
            }
        }
    }

    override fun onBack(): Boolean {
        when (phase) {
            Phase.IDLE -> exit()
            Phase.CONFIRM -> phase = Phase.IDLE
            Phase.SUMMON, Phase.REVEAL -> {}   // 연출 중에는 무시한다.
        }
        return true
    }

    private companion object {
        const val MARGIN = 36f
        const val BACK_SIZE = 104f

        // 배경 그림 속 제단 위치 (월드 좌표)
        const val ORB_X = 800f
        const val ORB_Y = 362f
        const val RING_X = 800f
        const val RING_Y = 528f
        const val RING_RX = 300f
        const val RING_RY = 40f
        const val RAY_COUNT = 7
        const val RAY_BOTTOM = 620f
        const val RAY_BANDS = 6
        const val DASH_STEPS = 6

        const val IDLE_SPARK_RATE = 9f
        const val MAX_SPARKS = 320

        // 확인 팝업
        const val POP_W = 640f
        const val POP_H = 400f
        const val OPEN_SECONDS = 0.2f

        const val COST_SINGLE = 100   // 진주
        const val COST_FIVE = 500
        const val TOAST_SECONDS = 1.4f

        // 연출 시간 (초)
        const val SUMMON_SECONDS = 1.9f
        const val SHOCK_SECONDS = 0.9f
        const val REVEAL_DELAY = 0.5f
        const val REVEAL_STAGGER = 0.4f
        const val FLIP_SECONDS = 0.5f

        // 카드
        const val CARD_W = 220f
        const val CARD_H = 330f
        const val CARD_GAP = 36f
        const val CARD_CY = 395f
    }
}
