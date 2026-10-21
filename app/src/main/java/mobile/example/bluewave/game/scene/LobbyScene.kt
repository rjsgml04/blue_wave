package mobile.example.bluewave.game.scene

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.component.PressArea

// 대기화면(로비). 시작 화면의 "게임시작"을 누르면 나온다.
// 역할: 오른쪽 메뉴 4개를 보여 주고, 왼쪽에는 물고기·해파리·기포·비치볼 연출을 둔다.
// 흐름: TitleScene -> 이 Scene -> "탐사개시" -> StageSelectScene / "수호자 강화" -> UpgradeScene
// 메뉴 버튼은 배경 이미지에 그려져 있어서, 버튼 자리를 비율(0~1)로 적어 두고 터치만 처리한다.
class LobbyScene(
    private val onExplore: () -> Unit,
    private val onUpgrade: () -> Unit
) : Scene {

    private val bg = Assets.bitmap(R.drawable.background_lobby)
    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private var time = 0f

    // ───────── 메뉴 버튼 ─────────

    // 4개 버튼은 가로 범위가 같고 세로 위치(비율)만 다르다.
    private class MenuButton(top: Float, bottom: Float, val onClick: () -> Unit) {
        val rect = RectF(MENU_LEFT * WORLD_WIDTH, top * WORLD_HEIGHT, MENU_RIGHT * WORLD_WIDTH, bottom * WORLD_HEIGHT)
        val area = PressArea { x, y -> rect.contains(x, y) }
    }

    private var toastTime = 0f  // "준비 중" 안내가 남은 시간

    private val menus = listOf(
        MenuButton(0.045f, 0.285f) { onExplore() },                    // 탐사개시
        MenuButton(0.295f, 0.505f) { onUpgrade() },                    // 수호자 강화
        MenuButton(0.520f, 0.735f) { toastTime = TOAST_SECONDS },      // 수호자 편성
        MenuButton(0.755f, 0.965f) { toastTime = TOAST_SECONDS }       // 수호자 뽑기
    )

    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; alpha = 90 }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f
        color = Color.rgb(255, 170, 60)
    }
    private val toastBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(4, 24, 44) }
    private val toastText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 40f
        textAlign = Paint.Align.CENTER
    }

    // ───────── 왼쪽 연출: 물고기, 해파리, 기포 ─────────

    private val rnd = Random(11)

    private class Fish(var x: Float, val baseY: Float, val speed: Float, val size: Float,
                       val color: Int, var dir: Float, val phase: Float)

    private class Jelly(val x: Float, val baseY: Float, val size: Float, val phase: Float)

    private class Bubble(var x: Float, var y: Float, val r: Float, val speed: Float, val phase: Float)

    private val fishes = listOf(
        Fish(120f, 250f, 55f, 20f, Color.rgb(255, 160, 50), 1f, 0f),
        Fish(600f, 330f, 40f, 15f, Color.rgb(255, 215, 80), -1f, 2f),
        Fish(380f, 160f, 70f, 12f, Color.rgb(90, 190, 240), 1f, 4f),
        Fish(780f, 400f, 48f, 17f, Color.rgb(255, 120, 130), -1f, 1f)
    )
    private val jellies = listOf(
        Jelly(150f, 140f, 26f, 0f),
        Jelly(520f, 90f, 20f, 2.2f),
        Jelly(840f, 230f, 23f, 4.1f)
    )
    private val bubbles = List(18) { newBubble(randomY = true) }

    private val fishPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val eyeWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val eyeBlack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 30, 50) }
    private val bodyRect = RectF()
    private val tailPath = Path()
    private val jellyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(230, 190, 255) }
    private val tentaclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(230, 190, 255)
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }
    private val tentaclePath = Path()
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = 35 }
    private val bubbleLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 140
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }

    private fun newBubble(randomY: Boolean) = Bubble(
        x = BALL_MIN_X + rnd.nextFloat() * (BALL_MAX_X - BALL_MIN_X),
        y = if (randomY) rnd.nextFloat() * WORLD_HEIGHT else FLOOR_BOTTOM,
        r = 3f + rnd.nextFloat() * 6f,
        speed = 30f + rnd.nextFloat() * 40f,
        phase = rnd.nextFloat() * 6.28f
    )

    // ───────── 비치볼 ─────────
    // 잡아 끌었다 놓으면 던져지고, 톡 누르면 누른 반대쪽 위로 튄다.

    private var ballX = 520f
    private var ballY = FLOOR_Y
    private var ballVx = 0f
    private var ballVy = 0f
    private var ballAngle = 0f   // 도(degree)

    private var grabbed = false
    private var grabDx = 0f      // 잡은 위치와 공 중심의 차이 (잡을 때 공이 튀지 않게)
    private var grabDy = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var tapX = 0f        // 처음 누른 x. 톡 쳤을 때 튀는 방향에 씀

    private val ballColors = intArrayOf(
        Color.rgb(235, 70, 70), Color.WHITE, Color.rgb(250, 200, 60),
        Color.WHITE, Color.rgb(60, 140, 230), Color.WHITE
    )
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ballOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(30, 50, 90)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(240, 240, 250) }
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = 110 }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(120, 90, 40) }
    private val ballRect = RectF()

    private fun ballContains(x: Float, y: Float) = hypot(x - ballX, y - ballY) <= BALL_R * 1.3f

    // ───────── Scene ─────────

    override fun update(dt: Float) {
        time += dt
        if (toastTime > 0f) toastTime -= dt

        updateAmbient(dt)
        updateBall(dt)
    }

    private fun updateAmbient(dt: Float) {
        for (f in fishes) {
            f.x += f.dir * f.speed * dt
            if (f.x > BALL_MAX_X - 20f) f.dir = -1f  // 끝에 닿으면 방향 전환
            if (f.x < BALL_MIN_X) f.dir = 1f
        }
        for (b in bubbles) {
            b.y -= b.speed * dt
            if (b.y < -10f) {
                b.x = BALL_MIN_X + rnd.nextFloat() * (BALL_MAX_X - BALL_MIN_X)
                b.y = FLOOR_BOTTOM
            }
        }
    }

    private fun updateBall(dt: Float) {
        if (grabbed) {
            // 손가락을 따라가며 움직인 속도를 기억해 둔다. (놓을 때 던지는 힘)
            val tx = (touchX + grabDx).coerceIn(BALL_MIN_X, BALL_MAX_X)
            val ty = (touchY + grabDy).coerceIn(BALL_MIN_Y, FLOOR_Y)
            val nx = ballX + (tx - ballX) * min(1f, dt * 25f)
            val ny = ballY + (ty - ballY) * min(1f, dt * 25f)
            if (dt > 0.0005f) {
                ballVx = ((nx - ballX) / dt).coerceIn(-MAX_SPEED, MAX_SPEED)
                ballVy = ((ny - ballY) / dt).coerceIn(-MAX_SPEED, MAX_SPEED)
            }
            ballX = nx
            ballY = ny
        } else {
            ballVy += GRAVITY * dt
            val drag = 1f - WATER_DRAG * dt  // 물속이라 속도가 줄어듦
            ballVx *= drag
            ballVy *= drag
            ballX += ballVx * dt
            ballY += ballVy * dt

            if (ballY > FLOOR_Y) {  // 바닥: 튕기고, 닿아 있으면 굴러가며 멈춤
                ballY = FLOOR_Y
                ballVy = if (ballVy > 60f) -ballVy * 0.62f else 0f
                ballVx *= 1f - 3f * dt
            }
            if (ballY < BALL_MIN_Y) {
                ballY = BALL_MIN_Y
                ballVy = abs(ballVy) * 0.5f
            }
            if (ballX < BALL_MIN_X) {
                ballX = BALL_MIN_X
                ballVx = abs(ballVx) * 0.7f
            }
            if (ballX > BALL_MAX_X) {
                ballX = BALL_MAX_X
                ballVx = -abs(ballVx) * 0.7f
            }
        }
        ballAngle += ballVx / BALL_R * dt * (180f / PI.toFloat())  // 가로 이동량만큼 회전
    }

    override fun draw(canvas: Canvas) {
        dst.set(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT)
        canvas.drawBitmap(bg, null, dst, bgPaint)

        drawBubbles(canvas)
        for (j in jellies) drawJelly(canvas, j)
        for (f in fishes) drawFish(canvas, f)
        drawBall(canvas)
        drawMenuFeedback(canvas)
    }

    private fun drawBubbles(canvas: Canvas) {
        for (b in bubbles) {
            val x = b.x + sin(time * 1.3f + b.phase) * 8f
            canvas.drawCircle(x, b.y, b.r, bubbleFill)
            canvas.drawCircle(x, b.y, b.r, bubbleLine)
        }
    }

    private fun drawFish(canvas: Canvas, f: Fish) {
        val y = f.baseY + sin(time * 1.5f + f.phase) * 10f
        val s = f.size
        val wag = sin(time * 8f + f.phase) * s * 0.25f  // 꼬리 흔들림
        canvas.save()
        canvas.translate(f.x, y)
        canvas.scale(f.dir, 1f)  // 가는 방향으로 좌우 반전

        fishPaint.color = f.color
        tailPath.reset()
        tailPath.moveTo(-s * 0.7f, 0f)
        tailPath.lineTo(-s * 1.5f, -s * 0.55f + wag)
        tailPath.lineTo(-s * 1.5f, s * 0.55f + wag)
        tailPath.close()
        canvas.drawPath(tailPath, fishPaint)

        bodyRect.set(-s, -s * 0.55f, s, s * 0.55f)
        canvas.drawOval(bodyRect, fishPaint)
        canvas.drawCircle(s * 0.5f, -s * 0.12f, s * 0.2f, eyeWhite)
        canvas.drawCircle(s * 0.56f, -s * 0.12f, s * 0.1f, eyeBlack)
        canvas.restore()
    }

    private fun drawJelly(canvas: Canvas, j: Jelly) {
        val y = j.baseY + sin(time * 0.8f + j.phase) * 22f
        val pulse = 1f + 0.12f * sin(time * 2.2f + j.phase)  // 머리가 오므라들었다 펴짐
        val s = j.size

        tentaclePaint.alpha = 150
        for (i in -1..2) {
            val tx = j.x + (i - 0.5f) * s * 0.55f
            tentaclePath.reset()
            tentaclePath.moveTo(tx, y)
            for (k in 1..4) {
                tentaclePath.lineTo(tx + sin(time * 2f + j.phase + k + i) * 5f, y + k * s * 0.4f)
            }
            canvas.drawPath(tentaclePath, tentaclePaint)
        }

        jellyPaint.alpha = 170
        bodyRect.set(j.x - s, y - s * pulse, j.x + s, y + s * pulse)
        canvas.drawArc(bodyRect, 180f, 180f, true, jellyPaint)
    }

    private fun drawBall(canvas: Canvas) {
        // 그림자: 바닥에서 멀수록 작고 옅어짐
        val height = (FLOOR_Y - ballY).coerceAtLeast(0f)
        val k = 1f - min(height / 320f, 1f)
        shadowPaint.alpha = (70 * k).toInt()
        bodyRect.set(
            ballX - BALL_R * (0.5f + 0.5f * k), FLOOR_BOTTOM - 8f,
            ballX + BALL_R * (0.5f + 0.5f * k), FLOOR_BOTTOM + 8f
        )
        canvas.drawOval(bodyRect, shadowPaint)

        // 6조각 부채꼴을 함께 회전
        ballRect.set(ballX - BALL_R, ballY - BALL_R, ballX + BALL_R, ballY + BALL_R)
        canvas.save()
        canvas.rotate(ballAngle, ballX, ballY)
        for (i in 0 until 6) {
            ballPaint.color = ballColors[i]
            canvas.drawArc(ballRect, i * 60f, 60f, true, ballPaint)
        }
        canvas.drawCircle(ballX, ballY, BALL_R * 0.17f, capPaint)
        canvas.restore()

        canvas.drawCircle(ballX, ballY, BALL_R, ballOutline)
        // 빛 반사는 회전하지 않고 왼쪽 위에 고정
        bodyRect.set(ballX - BALL_R * 0.6f, ballY - BALL_R * 0.72f, ballX - BALL_R * 0.1f, ballY - BALL_R * 0.35f)
        canvas.drawOval(bodyRect, shinePaint)
    }

    private fun drawMenuFeedback(canvas: Canvas) {
        // 탐사개시는 주황 테두리가 깜빡임
        val explore = menus[0]
        val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.6f)
        glowPaint.alpha = (60 + 130 * pulse).toInt()
        canvas.drawRoundRect(explore.rect, 44f, 44f, glowPaint)

        for (m in menus) {
            if (m.area.pressed) canvas.drawRoundRect(m.rect, 44f, 44f, pressPaint)
        }

        if (toastTime > 0f) {
            val a = min(1f, toastTime / 0.4f)  // 마지막 0.4초 동안 사라짐
            toastBg.alpha = (190 * a).toInt()
            toastText.alpha = (255 * a).toInt()
            bodyRect.set(310f, 300f, 610f, 360f)  // 왼쪽 영역 중앙
            canvas.drawRoundRect(bodyRect, 30f, 30f, toastBg)
            canvas.drawText("준비 중입니다", bodyRect.centerX(), bodyRect.centerY() + 14f, toastText)
        }
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        for (m in menus) {
            if (m.area.onTouch(action, x, y)) m.onClick()
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                if (ballContains(x, y)) {
                    grabbed = true
                    grabDx = ballX - x
                    grabDy = ballY - y
                    tapX = x
                    ballVx = 0f
                    ballVy = 0f
                }
                touchX = x
                touchY = y
            }
            MotionEvent.ACTION_MOVE -> {
                touchX = x
                touchY = y
            }
            MotionEvent.ACTION_UP -> {
                if (grabbed) {
                    grabbed = false
                    // 거의 안 움직이고 뗐으면 톡 친 것: 누른 반대쪽 위로 튀게 함
                    if (hypot(ballVx, ballVy) < TAP_SPEED) {
                        ballVx = (ballX - tapX) * 6f
                        ballVy = -TAP_KICK
                    }
                }
            }
        }
    }

    private companion object {
        // 메뉴 가로 범위(이미지 비율), 안내 문구 표시 시간
        const val MENU_LEFT = 0.585f
        const val MENU_RIGHT = 0.945f
        const val TOAST_SECONDS = 1.6f

        // 비치볼이 움직이는 왼쪽 영역(월드 좌표). 오른쪽 메뉴 앞까지만
        const val BALL_R = 54f
        const val BALL_MIN_X = 30f + BALL_R
        const val BALL_MAX_X = 910f - BALL_R
        const val BALL_MIN_Y = 20f + BALL_R
        const val FLOOR_BOTTOM = 735f  // 공이 닿는 모래바닥 높이
        const val FLOOR_Y = FLOOR_BOTTOM - BALL_R

        const val GRAVITY = 420f
        const val WATER_DRAG = 0.9f
        const val MAX_SPEED = 1800f
        const val TAP_SPEED = 90f
        const val TAP_KICK = 520f
    }
}
