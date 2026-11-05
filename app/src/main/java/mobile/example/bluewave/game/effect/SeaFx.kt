package mobile.example.bluewave.game.effect

import android.graphics.Color
import android.graphics.Paint
import mobile.example.bluewave.game.core.Gfx
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// 물고기/호랑이/인어 모션이 함께 쓰는 작은 입자 효과: 물방울 퍼프, 충격 고리, 불꽃.
// 좌표는 맵 좌표이고, 크기와 속도는 scale(맵 길이 / 모션 데모 픽셀)을 곱해 쓴다.
class SeaFx(private val scale: Float) {
    private class P(
        var kind: Int,            // 0 = 퍼프(물방울), 1 = 고리, 2 = 불꽃
        var x: Float, var y: Float,
        var vx: Float, var vy: Float,
        var r: Float, var grow: Float,
        var life: Float, val max: Float,
        var gravity: Float, var color: Int
    )

    private val list = ArrayList<P>()
    private val rnd = Random(7)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    // 물방울이 dir 방향으로 흩어진다.
    fun puff(x: Float, y: Float, n: Int, dir: Float) {
        for (i in 0 until n) {
            val l = rnd.nextFloat() * 0.4f + 0.5f
            list.add(P(0, x + (rnd.nextFloat() * 20f - 10f) * scale, y + (rnd.nextFloat() * 100f - 50f) * scale,
                dir * (60f + rnd.nextFloat() * 200f) * scale, (rnd.nextFloat() * 120f - 60f) * scale,
                (5f + rnd.nextFloat() * 8f) * scale, 0f, l, l, 0f, 0))
        }
    }

    // 납작한 충격 고리. speed는 데모 픽셀/초.
    fun ring(x: Float, y: Float, speed: Float = 520f, flat: Boolean = false) {
        list.add(P(1, x, y, 0f, if (flat) 1f else 0f, 30f * scale, speed * scale, 0.4f, 0.4f, 0f, 0))
    }

    // 위로 튀는 불꽃. rgb는 Color.rgb 값.
    fun spark(x: Float, y: Float, n: Int, power: Float, rgb: Int) {
        for (i in 0 until n) {
            val a = -Math.PI.toFloat() * (0.05f + 0.9f * rnd.nextFloat())
            val v = (0.3f + 0.7f * rnd.nextFloat()) * power * scale
            val l = 0.3f + rnd.nextFloat() * 0.4f
            list.add(P(2, x + (rnd.nextFloat() * 60f - 30f) * scale, y, cos(a) * v, sin(a) * v,
                (3f + rnd.nextFloat() * 5f) * scale, 0f, l, l, 1100f * scale, rgb))
        }
    }

    // (x, y)로 빨려드는 불꽃. 반지름 radius 주변에서 나타나 center까지 모인다.
    fun gather(x: Float, y: Float, n: Int, radius: Float, spread: Float, rgb: Int) {
        for (i in 0 until n) {
            val a = rnd.nextFloat() * 2f * Math.PI.toFloat()
            val d = (radius * (0.6f + 0.6f * rnd.nextFloat()) + spread) * scale
            val t = 0.22f + rnd.nextFloat() * 0.14f
            list.add(P(2, x + cos(a) * d, y + sin(a) * d, -cos(a) * d / t, -sin(a) * d / t,
                (3f + rnd.nextFloat() * 4f) * scale, 0f, t, t, 0f, rgb))
        }
    }

    fun update(dt: Float) {
        for (p in list) {
            p.life -= dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            if (p.kind == 1) p.r += p.grow * dt
            if (p.kind == 2) p.vy += p.gravity * dt
        }
        list.removeAll { it.life <= 0f }
    }

    fun draw(g: Gfx) {
        for (p in list) {
            val a = (p.life / p.max).coerceIn(0f, 1f)
            when (p.kind) {
                0 -> {
                    fill.color = Color.argb((130 * a).toInt(), 255, 255, 255)
                    g.circle(p.x, p.y, p.r, fill)
                    stroke.color = Color.argb((230 * a).toInt(), 120, 190, 215)
                    stroke.strokeWidth = maxOf(1f, 2.5f * scale)
                    g.circle(p.x, p.y, p.r, stroke)
                }
                1 -> {
                    stroke.color = Color.argb((210 * a).toInt(), 235, 250, 255)
                    stroke.strokeWidth = maxOf(1.5f, (8f * a + 1f) * scale)
                    g.oval(p.x - p.r, p.y - p.r * 0.35f, p.x + p.r, p.y + p.r * 0.35f, stroke)
                }
                else -> {
                    fill.color = Color.argb((255 * a).toInt(), Color.red(p.color), Color.green(p.color), Color.blue(p.color))
                    g.circle(p.x, p.y, p.r * a + 1f, fill)
                }
            }
        }
    }
}
