package mobile.example.bluewave.game.effect

import mobile.example.bluewave.game.core.Gfx
import android.graphics.Color
import android.graphics.Paint
import mobile.example.bluewave.game.core.GPath
import android.graphics.RectF
import kotlin.math.sin
import kotlin.random.Random

// 지정한 영역(areas) 안에서만 그려지는 물고기와 기포. fishCounts[i], bubbleCounts[i]가 areas[i]의 개수다.
class SeaLife(
    private val areas: List<RectF>,
    fishCounts: IntArray,
    bubbleCounts: IntArray
) {
    private class Fish(var x: Float, val baseY: Float, val speed: Float, val size: Float,
                       val color: Int, var dir: Float, val phase: Float, val area: Int)

    private class Bubble(var x: Float, var y: Float, val r: Float, val speed: Float,
                         val phase: Float, val area: Int)

    private val rnd = Random(21)
    private val palette = intArrayOf(
        Color.rgb(255, 160, 50), Color.rgb(255, 215, 80),
        Color.rgb(90, 190, 240), Color.rgb(255, 120, 130)
    )
    private val fishes = ArrayList<Fish>()
    private val bubbles = ArrayList<Bubble>()
    private var time = 0f

    private val fishPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val eyeWhite = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val eyeBlack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(20, 30, 50) }
    private val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = 35 }
    private val bubbleLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 140
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val bodyRect = RectF()
    private val tailPath = GPath()

    init {
        for ((i, a) in areas.withIndex()) {
            repeat(fishCounts[i]) {
                fishes.add(
                    Fish(
                        x = a.left + 40f + rnd.nextFloat() * (a.width() - 80f),
                        baseY = a.top + a.height() * (0.12f + 0.7f * rnd.nextFloat()),
                        speed = 25f + rnd.nextFloat() * 35f,
                        size = 10f + rnd.nextFloat() * 6f,
                        color = palette[rnd.nextInt(palette.size)],
                        dir = if (rnd.nextBoolean()) 1f else -1f,
                        phase = rnd.nextFloat() * 6.28f,
                        area = i
                    )
                )
            }
            repeat(bubbleCounts[i]) { bubbles.add(newBubble(i, randomY = true)) }
        }
    }

    private fun newBubble(area: Int, randomY: Boolean): Bubble {
        val a = areas[area]
        return Bubble(
            x = a.left + rnd.nextFloat() * a.width(),
            y = if (randomY) a.top + rnd.nextFloat() * a.height() else a.bottom + 10f,
            r = 3f + rnd.nextFloat() * 6f,
            speed = 25f + rnd.nextFloat() * 35f,
            phase = rnd.nextFloat() * 6.28f,
            area = area
        )
    }

    fun update(dt: Float) {
        time += dt
        for (f in fishes) {
            val a = areas[f.area]
            f.x += f.dir * f.speed * dt
            if (f.x > a.right - f.size * 1.2f) f.dir = -1f   // 끝에 닿으면 방향 전환
            if (f.x < a.left + f.size * 1.8f) f.dir = 1f
        }
        for (i in bubbles.indices) {
            val b = bubbles[i]
            b.y -= b.speed * dt
            if (b.y < areas[b.area].top - 10f) bubbles[i] = newBubble(b.area, randomY = false)
        }
    }

    fun draw(g: Gfx) {
        for ((i, a) in areas.withIndex()) {
            g.save()
            g.clipRect(a)
            for (b in bubbles) if (b.area == i) drawBubble(g, b)
            for (f in fishes) if (f.area == i) drawFish(g, f)
            g.restore()
        }
    }

    private fun drawBubble(g: Gfx, b: Bubble) {
        val x = b.x + sin(time * 1.3f + b.phase) * 8f
        g.circle(x, b.y, b.r, bubbleFill)
        g.circle(x, b.y, b.r, bubbleLine)
    }

    private fun drawFish(g: Gfx, f: Fish) {
        val y = f.baseY + sin(time * 1.5f + f.phase) * 10f
        val s = f.size
        val wag = sin(time * 8f + f.phase) * s * 0.25f  // 꼬리 흔들림
        g.save()
        g.translate(f.x, y)
        g.scale(f.dir, 1f)  // 가는 방향으로 좌우 반전

        fishPaint.color = f.color
        fishPaint.alpha = 215  // 살짝 투명하게
        tailPath.reset()
        tailPath.moveTo(-s * 0.7f, 0f)
        tailPath.lineTo(-s * 1.5f, -s * 0.55f + wag)
        tailPath.lineTo(-s * 1.5f, s * 0.55f + wag)
        tailPath.close()
        g.path(tailPath, fishPaint)

        bodyRect.set(-s, -s * 0.55f, s, s * 0.55f)
        g.oval(bodyRect, fishPaint)
        g.circle(s * 0.5f, -s * 0.12f, s * 0.2f, eyeWhite)
        g.circle(s * 0.56f, -s * 0.12f, s * 0.1f, eyeBlack)
        g.restore()
    }
}
