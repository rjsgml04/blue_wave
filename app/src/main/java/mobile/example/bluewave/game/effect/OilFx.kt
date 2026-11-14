package mobile.example.bluewave.game.effect

import android.graphics.Color
import android.graphics.Paint
import mobile.example.bluewave.game.core.Gfx
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

// 녹슨 드럼통의 기름 뿌리기: 앞으로 튀는 기름방울과, 떨어진 자리에 번지는 기름 자국.
// 전투 장면과 따로 움직이므로 위치(맵 좌표)만 받아서 쓴다. groundY는 적 발 높이(바닥선).
class OilFx(private val groundY: Float) {
    private class Drop(var x: Float, var y: Float, var vx: Float, var vy: Float, val r: Float) { var life = 0f }
    private class Splat(val x: Float, val rx: Float, var age: Float)   // age < 0 이면 아직 안 번졌다.

    private val drops = ArrayList<Drop>()
    private val splats = ArrayList<Splat>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rnd = Random(13)

    // 몸 앞(윗구멍)에서 대상 쪽으로 방울이 포물선을 그리며 날고, 대상 발치에 큰 기름 자국이 번진다.
    // sx, sy = 뿌리는 자리 / targetX = 대상 x / dir = 바라보는 방향(+1/-1)
    fun spray(sx: Float, sy: Float, targetX: Float, dir: Float) {
        val dist = abs(targetX - sx).coerceIn(140f, 420f)
        repeat(DROPS) {
            val vx = dir * dist * (0.55f + rnd.nextFloat() * 0.7f) / FLIGHT
            val vy = -(180f + rnd.nextFloat() * 260f)
            drops.add(Drop(sx + dir * rnd.nextFloat() * 30f, sy + (rnd.nextFloat() - 0.5f) * 36f, vx, vy, 5f + rnd.nextFloat() * 11f))
        }
        splats.add(Splat(targetX, 95f, -0.35f))
    }

    fun update(dt: Float) {
        val ground = groundY - 2f
        for (d in drops) {
            d.life += dt
            d.vy += GRAVITY * dt
            d.x += d.vx * dt
            d.y += d.vy * dt
            if (d.y >= ground && splats.size < MAX_SPLATS) {
                splats.add(Splat(d.x, 12f + d.r * 1.6f, 0f))
                d.life = DEAD
            }
        }
        drops.removeAll { it.life > 2f }
        for (s in splats) s.age += dt
        splats.removeAll { it.age > SPLAT_SECONDS }
    }

    // 바닥에 번진 기름 자국 (유닛 뒤에 깐다.)
    fun drawSplats(g: Gfx) {
        val y = groundY + 2f
        for (s in splats) {
            if (s.age < 0f) continue
            val grow = min(1f, s.age / 0.18f)
            val fade = 1f - (s.age / SPLAT_SECONDS).let { it * it }
            val rx = s.rx * (0.4f + 0.6f * grow)
            val ry = rx * 0.26f
            paint.color = Color.argb((215 * fade).toInt(), 22, 18, 28)
            g.oval(s.x - rx, y - ry, s.x + rx, y + ry, paint)
            paint.color = Color.argb((110 * fade).toInt(), 110, 90, 150)   // 기름 위의 무지갯빛 번들거림
            g.oval(s.x - rx * 0.55f, y - ry * 0.7f, s.x + rx * 0.2f, y - ry * 0.1f, paint)
        }
    }

    // 날아가는 기름방울 (유닛 앞에 그린다.)
    fun drawDrops(g: Gfx) {
        for (d in drops) {
            if (d.life > 1.9f) continue
            paint.color = Color.rgb(20, 16, 26)
            g.circle(d.x, d.y, d.r, paint)
            paint.color = Color.argb(170, 190, 200, 235)
            g.circle(d.x - d.r * 0.3f, d.y - d.r * 0.3f, d.r * 0.3f, paint)
        }
    }

    private companion object {
        const val DROPS = 26
        const val FLIGHT = 0.8f          // 방울이 날아가는 시간
        const val GRAVITY = 900f         // 기름방울이 떨어지는 가속
        const val SPLAT_SECONDS = 2.2f   // 기름 자국이 남아 있는 시간
        const val MAX_SPLATS = 40
        const val DEAD = 99f
    }
}
