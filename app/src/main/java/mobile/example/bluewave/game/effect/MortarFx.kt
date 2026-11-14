package mobile.example.bluewave.game.effect

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import mobile.example.bluewave.game.core.Gfx
import kotlin.math.PI
import kotlin.math.sin

// 독성 캔의 박격포탄: 포물선으로 날아가 땅에 닿으면 터지고, 독 웅덩이가 잠깐 남는다.
// 닿는 순간 onLand(x, damage)를 부른다. (피해 판정은 전투 화면이 한다.)
class MortarFx(
    private val groundY: Float,
    private val frames: List<Bitmap>,
    private val onLand: (x: Float, damage: Int) -> Unit
) {
    private class Shell(val x0: Float, val y0: Float, val x1: Float, val damage: Int, val flight: Float) { var t = 0f }
    private class Puddle(val x: Float) { var age = 0f }

    private val shells = ArrayList<Shell>()
    private val puddles = ArrayList<Puddle>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private var time = 0f

    fun fire(x0: Float, y0: Float, x1: Float, damage: Int) {
        val flight = (kotlin.math.abs(x1 - x0) / SPEED).coerceIn(MIN_FLIGHT, MAX_FLIGHT)
        shells.add(Shell(x0, y0, x1, damage, flight))
    }

    fun update(dt: Float) {
        time += dt
        val it = shells.iterator()
        while (it.hasNext()) {
            val s = it.next()
            s.t += dt
            if (s.t >= s.flight) {
                puddles.add(Puddle(s.x1))
                onLand(s.x1, s.damage)
                it.remove()
            }
        }
        for (p in puddles) p.age += dt
        puddles.removeAll { it.age > PUDDLE_SECONDS }
    }

    private fun shellX(s: Shell) = s.x0 + (s.x1 - s.x0) * (s.t / s.flight)
    private fun shellY(s: Shell): Float {
        val u = s.t / s.flight
        return s.y0 + (groundY - s.y0) * u - sin(u * PI.toFloat()) * ARC
    }

    // 바닥의 독 웅덩이와 폭발 (유닛 뒤에 깐다.)
    fun drawPuddles(g: Gfx) {
        for (p in puddles) {
            val u = p.age / PUDDLE_SECONDS
            val grow = minOf(1f, p.age / 0.2f)
            val fade = 1f - u * u
            val rx = 40f + 90f * grow
            paint.style = Paint.Style.FILL
            paint.color = Color.argb((140 * fade).toInt(), 120, 210, 30)
            g.oval(p.x - rx, groundY - 8f - 14f * grow, p.x + rx, groundY + 8f + 14f * grow, paint)
            paint.color = Color.argb((130 * fade).toInt(), 190, 255, 70)
            g.oval(p.x - rx * 0.55f, groundY - 5f, p.x + rx * 0.55f, groundY + 5f, paint)
            if (p.age < 0.4f) {   // 터지는 순간의 빛
                val v = p.age / 0.4f
                g.glow(p.x, groundY - 30f, 150f * (1f - v) + 40f, Color.argb((230 * (1f - v)).toInt(), 230, 255, 120))
            }
        }
    }

    // 날아가는 포탄 (유닛 앞에 그린다.)
    fun drawShells(g: Gfx) {
        for (s in shells) {
            val x = shellX(s)
            val y = shellY(s)
            g.glow(x, y, 46f, Color.argb(110, 130, 255, 50))
            val bmp = frames[(time * FPS).toInt() % frames.size]
            val w = bmp.width * SCALE
            val h = bmp.height * SCALE
            dst.set(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f)
            g.bitmap(bmp, null, dst, imgPaint)
        }
    }

    private companion object {
        const val SPEED = 600f           // 포탄이 날아가는 속도 (비행 시간 계산용)
        const val MIN_FLIGHT = 0.5f
        const val MAX_FLIGHT = 1.2f
        const val ARC = 95f              // 포물선 높이
        const val SCALE = 0.5f           // 포탄 그림 배율
        const val FPS = 14f
        const val PUDDLE_SECONDS = 1.6f
    }
}
