package mobile.example.bluewave.game.scene

import mobile.example.bluewave.game.core.Gfx
import android.graphics.Color
import android.graphics.Paint
import mobile.example.bluewave.game.core.GPath
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH

// 시작 화면. 배경 이미지 위에 빛줄기, 기포, 먼지, 버튼 빛을 코드로 얹는다.
// "게임시작" 버튼을 누른 채 버튼 위에서 떼면 onStart()를 부른다.
class TitleScene(private val onStart: () -> Unit) : Scene {

    private val bg = Assets.bitmap(R.drawable.background_title)
    private val imgW = bg.width.toFloat()
    private val imgH = bg.height.toFloat()

    // 배경 이미지(1920x1072) 안의 "게임시작" 버튼 위치
    private val btnCx = 965f
    private val btnCy = 875f
    private val btnHalfW = 230f
    private val btnHalfH = 100f
    // 터치 인정 범위 (버튼보다 넓게)
    private val hitHalfW = 270f
    private val hitHalfH = 130f

    private var time = 0f
    private var pressed = false

    // 배경의 현재 배율과 위치. 천천히 확대/이동하면서 항상 화면을 채운다.
    private var s = 1f
    private var ox = 0f
    private var oy = 0f

    private class Bubble(var x: Float, var y: Float, val r: Float, val speed: Float, val phase: Float)

    private val rnd = Random(7)
    private val bubbles = List(36) { newBubble(randomY = true) }
    private val dust = List(40) {
        Bubble(rnd.nextFloat() * WORLD_WIDTH, rnd.nextFloat() * WORLD_HEIGHT, 1f + rnd.nextFloat() * 1.8f,
            4f + rnd.nextFloat() * 8f, rnd.nextFloat() * 6.28f)
    }

    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rayPath = GPath()
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bubbleLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val dustPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val dst = RectF()

    private fun newBubble(randomY: Boolean) = Bubble(
        x = rnd.nextFloat() * WORLD_WIDTH,
        y = if (randomY) rnd.nextFloat() * WORLD_HEIGHT else WORLD_HEIGHT + 20f,
        r = 3f + rnd.nextFloat() * 8f,
        speed = 25f + rnd.nextFloat() * 45f,
        phase = rnd.nextFloat() * 6.28f
    )

    override fun update(dt: Float) {
        time += dt

        for (b in bubbles) {
            b.y -= b.speed * dt
            if (b.y < -20f) {
                b.x = rnd.nextFloat() * WORLD_WIDTH
                b.y = WORLD_HEIGHT + 20f
            }
        }
        for (d in dust) {
            d.y -= d.speed * 0.3f * dt
            d.x += sin(time * 0.5f + d.phase) * 6f * dt
            if (d.y < -5f) d.y = WORLD_HEIGHT + 5f
        }

        // 배율 1.04 ± 0.02 (1.02 이상이라 움직여도 가장자리가 비지 않는다)
        val zoom = 1.04f + 0.02f * sin(time * 0.3f)
        s = max(WORLD_WIDTH / imgW, WORLD_HEIGHT / imgH) * zoom
        ox = WORLD_WIDTH / 2f - imgW * s / 2f + sin(time * 0.2f) * 10f
        oy = WORLD_HEIGHT / 2f - imgH * s / 2f + cos(time * 0.17f) * 6f
    }

    private fun worldX(ix: Float) = ox + ix * s
    private fun worldY(iy: Float) = oy + iy * s

    override fun draw(g: Gfx) {
        dst.set(ox, oy, ox + imgW * s, oy + imgH * s)
        g.bitmap(bg, null, dst, bgPaint)

        drawRays(g)
        drawBubbles(g)
        drawButtonGlow(g)
    }

    // 위에서 내려오는 빛줄기 5개 (밝기가 각자 변한다)
    private fun drawRays(g: Gfx) {
        for (i in 0 until 5) {
            val cx = 260f + i * 300f + sin(time * 0.25f + i) * 30f
            val topW = 50f + (i % 3) * 20f
            val botW = topW + 170f
            val lean = 150f + sin(time * 0.2f + i * 2f) * 30f
            val alpha = 0.04f + 0.035f * (0.5f + 0.5f * sin(time * 0.6f + i * 1.7f))
            rayPaint.alpha = (alpha * 255).toInt()
            rayPath.reset()
            rayPath.moveTo(cx - topW, 0f)
            rayPath.lineTo(cx + topW, 0f)
            rayPath.lineTo(cx + lean + botW, WORLD_HEIGHT * 0.85f)
            rayPath.lineTo(cx + lean - botW, WORLD_HEIGHT * 0.85f)
            rayPath.close()
            g.path(rayPath, rayPaint)
        }
    }

    private fun drawBubbles(g: Gfx) {
        for (b in bubbles) {
            val x = b.x + sin(time * 1.2f + b.phase) * 10f
            bubbleFill.alpha = 28
            bubbleLine.alpha = 120
            g.circle(x, b.y, b.r, bubbleFill)
            g.circle(x, b.y, b.r, bubbleLine)
        }
        for (d in dust) {
            dustPaint.alpha = (90 + 60 * sin(time * 1.5f + d.phase)).toInt().coerceIn(0, 255)
            g.circle(d.x, d.y, d.r, dustPaint)
        }
    }

    // 버튼 주위의 맥박 빛. 누르는 동안 버튼을 어둡게 한다.
    private fun drawButtonGlow(g: Gfx) {
        val cx = worldX(btnCx)
        val cy = worldY(btnCy)
        val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.8f)
        val radius = btnHalfW * s * (1.0f + 0.1f * pulse)

        glowPaint.shader = RadialGradient(
            cx, cy, radius,
            Color.argb((70 + 70 * pulse).toInt(), 120, 230, 255),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        g.circle(cx, cy, radius, glowPaint)

        if (pressed) {
            pressPaint.alpha = 90
            dst.set(
                cx - btnHalfW * s * 0.9f, cy - btnHalfH * s * 0.8f,
                cx + btnHalfW * s * 0.9f, cy + btnHalfH * s * 0.8f
            )
            g.roundRect(dst, 40f, pressPaint)
        }
    }

    private fun hitButton(x: Float, y: Float): Boolean {
        val cx = worldX(btnCx)
        val cy = worldY(btnCy)
        return x in (cx - hitHalfW * s)..(cx + hitHalfW * s) &&
            y in (cy - hitHalfH * s)..(cy + hitHalfH * s)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        when (action) {
            MotionEvent.ACTION_DOWN -> pressed = hitButton(x, y)
            MotionEvent.ACTION_MOVE -> if (pressed && !hitButton(x, y)) pressed = false
            MotionEvent.ACTION_UP -> {
                if (pressed && hitButton(x, y)) onStart()
                pressed = false
            }
            MotionEvent.ACTION_CANCEL -> pressed = false
        }
    }
}
