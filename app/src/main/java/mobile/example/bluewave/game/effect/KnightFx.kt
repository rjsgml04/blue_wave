package mobile.example.bluewave.game.effect

import android.graphics.Color
import android.graphics.Paint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import mobile.example.bluewave.game.core.Gfx

// 창기사 모션의 입자 이펙트: 타격 불꽃, 충격 고리, 창끝으로 모이는 알갱이, 대기 중 기포, 바닥 물결.
// 데모(spear_knight_demo.html)의 입자를 옮긴 것이다. 속도/크기/중력은 데모 화면 픽셀 기준이라 k를 곱해 맵 길이로 바꾸고,
// 시간은 데모 시간(초)이다. (update에는 dt * SpearKnightMotion.DEMO_SPEED를 넘긴다.)
class KnightFx(private val k: Float) {

    private enum class Kind { SPARK, RING, GATHER, BUBBLE, RIPPLE }

    private class P(val kind: Kind, var x: Float, var y: Float, var vx: Float, var vy: Float,
                    val gravity: Float, var r: Float, val grow: Float, val life: Float, val phase: Float = 0f) {
        var left = life
    }

    private val list = ArrayList<P>()
    private val rnd = Random(9)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private fun between(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

    // 한 점에서 부채꼴로 튀는 불꽃 (pow: 데모 속도)
    fun spark(x: Float, y: Float, count: Int, pow: Float) {
        repeat(count) {
            if (list.size >= MAX) return
            val a = between(-PI.toFloat() * 0.9f, PI.toFloat() * 0.9f)
            val v = between(0.3f, 1f) * pow
            list.add(P(Kind.SPARK, x, y, cos(a) * v * k, (sin(a) * v - 80f) * k, 900f * k,
                between(2f, 6f) * k * SIZE, 0f, between(0.25f, 0.6f)))
        }
    }

    // 퍼지는 충격 고리 (pow: 데모 속도)
    fun ring(x: Float, y: Float, pow: Float) {
        list.add(P(Kind.RING, x, y, 0f, 0f, 0f, 20f * k, pow * k, 0.35f))
    }

    // (x, y) 주변의 알갱이가 이 점으로 빨려 든다. (기모으기)
    fun gather(x: Float, y: Float, count: Int) {
        repeat(count) {
            if (list.size >= MAX) return
            val a = between(0f, 6.28f)
            val d = between(90f, 200f)
            val t = between(0.25f, 0.4f)
            list.add(P(Kind.GATHER, x + cos(a) * d * k, y + sin(a) * d * k, -cos(a) * d / t * k, -sin(a) * d / t * k, 0f,
                between(3f, 6f) * k * SIZE, 0f, t * 1.4f))
        }
    }

    // 창끝에서 뒤로 흩어지는 잔불꽃 (찌르는 동안)
    fun trail(x: Float, y: Float) {
        if (list.size >= MAX) return
        list.add(P(Kind.SPARK, x, y, between(-200f, -40f) * k, between(-40f, 40f) * k, 0f, between(2f, 5f) * k * SIZE, 0f, 0.3f))
    }

    // 위로 떠오르는 기포 (대기)
    fun bubble(x: Float, y: Float) {
        if (list.size >= MAX) return
        val life = between(1.8f, 3f)
        list.add(P(Kind.BUBBLE, x, y, 0f, -between(35f, 80f) * k, 0f, between(4f, 11f) * k * SIZE, 0f, life, between(0f, 6f)))
    }

    // 바닥에서 퍼지는 물결 (대기)
    fun ripple(x: Float, y: Float, radius: Float, speed: Float, life: Float) {
        list.add(P(Kind.RIPPLE, x, y, 0f, 0f, 0f, radius * k, speed * k, life))
    }

    fun update(dt: Float) {
        for (p in list) {
            p.left -= dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            when (p.kind) {
                Kind.RING, Kind.RIPPLE -> p.r += p.grow * dt
                Kind.BUBBLE -> p.x += sin((p.life - p.left) * 2.4f + p.phase) * 18f * k * dt   // 좌우로 일렁인다.
                else -> if (p.gravity != 0f) p.vy += p.gravity * dt
            }
        }
        list.removeAll { it.left <= 0f }
    }

    fun draw(g: Gfx) {
        for (p in list) {
            val a = p.left / p.life   // 1 -> 0
            when (p.kind) {
                Kind.BUBBLE -> {
                    val al = min(1f, (p.life - p.left) / 0.4f) * min(1f, p.left / 0.6f)
                    fill.color = Color.argb(alpha(0.12f * al), 200, 250, 255)
                    g.circle(p.x, p.y, p.r, fill)
                    stroke.color = Color.argb(alpha(0.7f * al), 170, 240, 255)
                    stroke.strokeWidth = line(2.5f)
                    g.circle(p.x, p.y, p.r, stroke)
                    fill.color = Color.argb(alpha(0.8f * al), 255, 255, 255)
                    g.circle(p.x - p.r * 0.35f, p.y - p.r * 0.35f, p.r * 0.22f, fill)
                }
                Kind.RIPPLE -> {
                    stroke.color = Color.argb(alpha(0.55f * a), 150, 235, 255)
                    stroke.strokeWidth = line(4f * a + 1f)
                    g.oval(p.x - p.r, p.y - p.r * 0.2f, p.x + p.r, p.y + p.r * 0.2f, stroke)
                }
                Kind.RING -> {
                    stroke.color = Color.argb(alpha(0.9f * a), 180, 245, 255)
                    stroke.strokeWidth = line(10f * a + 1f)
                    g.oval(p.x - p.r * 0.55f, p.y - p.r, p.x + p.r * 0.55f, p.y + p.r, stroke)   // 세로로 긴 타원
                }
                Kind.GATHER -> {
                    fill.color = Color.argb(alpha((1f - a) * 0.9f + 0.1f), 150, 240, 255)
                    g.circle(p.x, p.y, p.r, fill)
                }
                Kind.SPARK -> {
                    fill.color = Color.argb(alpha(a), 160, 240, 255)
                    g.circle(p.x, p.y, p.r, fill)
                }
            }
        }
    }

    private fun alpha(f: Float) = (f * 255f).toInt().coerceIn(0, 255)
    private fun line(demoWidth: Float) = maxOf(1.2f, demoWidth * k * SIZE)   // 데모 선 굵기 -> 맵 길이 (너무 가늘어지지 않게)

    private companion object {
        const val MAX = 420
        const val SIZE = 1.5f   // 작은 입자가 사라지지 않게 키우는 배율
    }
}
