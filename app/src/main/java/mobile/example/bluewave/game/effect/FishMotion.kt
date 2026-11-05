package mobile.example.bluewave.game.effect

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import mobile.example.bluewave.game.core.Gfx
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// 물고기 두 마리의 모션. 데모(fish_demo.html / fish2_demo.html)의 swimState / attackState를 옮겼다.
// 그림 한 장을 세로 70조각으로 잘라 꼬리 쪽일수록 크게 물결치게 해 헤엄친다. (시간은 데모 시간 = 실제 시간)
//   몸통 박치기형(기본 캐릭터): 뒤로 움츠렸다가 앞으로 튕겨 나가며 부딪힌다. onHit(1)이 부딪히는 순간이고, 맞은 x(맵)를 돌려준다.
//   물방울형(기본 캐릭터 2): 볼을 부풀렸다 입을 열어 물방울 3발을 쏜다. onShoot(번호, 입 x, 입 y)이 발사되는 순간이다.
class FishMotion(
    private val bmp: Bitmap,
    private val shooter: Boolean,
    unitWidth: Float,                     // 그림 가로를 맵에서 얼마로 그릴지
    private val demoScale: Float,         // 데모에서 그림을 그린 배율 (데모 픽셀 -> 맵 길이 변환에 쓴다)
    private val hover: Float,             // 바닥에서 떠 있는 높이 (맵 길이)
    private val mouthX: Float = 0f,       // 입 위치 (그림 픽셀, 물방울형만)
    private val mouthY: Float = 0f,
    private val onHit: (Int) -> Float,
    private val onShoot: (Int, Float, Float) -> Unit
) : UnitMotion {
    private val sc = unitWidth / bmp.width     // 그림 픽셀 -> 맵 길이
    private val off = sc / demoScale           // 데모 픽셀 -> 맵 길이
    private val fx = SeaFx(off)

    override var extraX = 0f
    override var extraLean = 0f
    override var shake = 0f
    override var flash = 0f
    override val attacking: Boolean get() = inAttack

    private var inAttack = false
    private var atk = 0f
    private var prevAtk = 0f
    private var clock = 0f
    private var x = 0f
    private var groundY = 0f

    // 이번 프레임의 모습 (데모 픽셀)
    private var sx = 0f
    private var sy = 0f
    private var rot = 0f
    private var sca = 1f
    private var wave = 1f
    private var ph = 0f
    private var open = 0f

    private var mouthWx = 0f
    private var mouthWy = 0f

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val src = Rect()
    private val dst = RectF()

    override fun startAttack(gap: Float) {
        inAttack = true
        atk = 0f
        prevAtk = 0f
    }

    override fun interrupt() {
        inAttack = false
    }

    override fun update(dt: Float, x: Float, groundY: Float, moving: Boolean, steps: Float) {
        this.x = x
        this.groundY = groundY
        clock += dt
        if (inAttack) {
            prevAtk = atk
            atk += dt
            if (atk >= (if (shooter) SHOOT_ATK else MELEE_ATK)) inAttack = false
        }
        solve()
        events()
        fx.update(dt)
    }

    // 데모의 swimState / attackState
    private fun solve() {
        val t = clock
        ph = TWO_PI * 0.7f * t
        val fy = -14f * sin(ph * 0.6f)
        val frot = 2.2f * sin(ph * 0.6f - 0.8f)
        sx = 0f; sy = fy; rot = frot; sca = 1f; wave = 1f; open = 0f
        if (!inAttack) return
        val c = atk
        if (!shooter) {
            val ax: Float; val ay: Float; val ar: Float; val asc: Float; val aw: Float
            when {
                c < 0.45f -> { val u = ease(c / 0.45f); ax = -60f * u; ay = -6f * u; ar = -5f * u; asc = 1f - 0.07f * u; aw = 1f + 1.2f * u }
                c < 0.58f -> { val u = outc((c - 0.45f) / 0.13f); ax = lerp(-60f, 190f, u); ay = lerp(-6f, 6f, u); ar = lerp(-5f, 3f, u); asc = lerp(0.93f, 1.12f, u); aw = 2.2f - 1.2f * u }
                c < 1.05f -> { val u = ease((c - 0.58f) / 0.47f); ax = lerp(190f, 16f, u); ay = lerp(6f, 0f, u); ar = lerp(3f, 0f, u); asc = lerp(1.12f, 0.99f, u); aw = 1.2f }
                else -> { val u = ease(min(1f, (c - 1.05f) / 0.35f)); ax = lerp(16f, 0f, u); ay = 0f; ar = 0f; asc = lerp(0.99f, 1f, u); aw = 1.2f - 0.2f * u }
            }
            val k = min(1f, c / 0.2f) * (if (c > 1.0f) max(0f, 1f - (c - 1.0f) / 0.4f) else 1f)
            sx = ax + 0f * (1f - k); sy = ay + fy * (1f - k); rot = ar + frot * (1f - k); sca = asc; wave = aw
        } else {
            var inflate = 0f; var op = 0f; var rec = 0f
            val u = (c - B0) / BD
            if (u in 0f..1.25f) {
                if (u < 0.5f) {
                    inflate = ease(u / 0.5f)
                } else {
                    val v = min(1f, (u - 0.5f) / 0.5f)
                    op = sin(min(1f, v * 1.15f) * PI.toFloat() * 0.9f)
                    inflate = max(inflate, 1f - ease(min(1f, v * 1.5f)))
                    rec = sin(min(1f, v) * PI.toFloat())
                }
            }
            val k = min(1f, c / 0.2f) * (if (c > SHOOT_ATK - 0.35f) max(0f, (SHOOT_ATK - c) / 0.35f) else 1f)
            sx = -18f * rec
            sy = fy * (1f - k)
            rot = frot * (1f - k) - 1.6f * rec
            sca = 1f + 0.06f * inflate - 0.025f * rec
            wave = 1f + 0.3f * k
            open = op
        }
    }

    private fun events() {
        if (!inAttack) return
        if (!shooter) {
            if (prevAtk < HIT_T && atk >= HIT_T) {
                val hx = onHit(1)
                val y = groundY - hover
                fx.puff(x + extraX + 150f * off, y, 8, -1f)
                if (!hx.isNaN()) {
                    fx.ring(hx, y)
                    fx.puff(hx, y, 7, 1f)
                }
            }
        } else {
            val ts = B0 + BD * SPAWN
            if (prevAtk < ts && atk >= ts) {
                for (i in 0 until 3) onShoot(i, mouthWx, mouthWy)
            }
        }
    }

    override fun draw(g: Gfx) {
        val appear = min(1f, clock / 0.35f)
        val cx = bmp.width * 0.6f
        val cy = bmp.height * 0.5f
        val bodyY = groundY - hover

        // 바닥 그림자
        fill.color = Color.argb((34 * appear).toInt(), 13, 34, 48)
        val shw = bmp.width * sc * 0.42f
        g.oval(x + extraX + sx * off * 0.5f - shw, groundY - 4f, x + extraX + sx * off * 0.5f + shw, groundY + 8f, fill)

        g.save()
        g.translate(x + extraX + sx * off, bodyY + sy * off)
        g.rotate(rot + extraLean, 0f, 0f)
        g.scale(sc * sca, sc / sqrt(sca))
        g.translate(-cx, -cy)
        bitmapPaint.alpha = (255 * appear).toInt()
        val iw = bmp.width
        val ih = bmp.height
        for (i in 0 until SLICES) {
            val u = i.toFloat() / SLICES                       // 0 = 꼬리 끝, 1 = 머리
            val lag = Math.pow((1f - u).toDouble(), 1.7).toFloat()
            val o = wave * 26f * lag * sin(ph * 1.9f + u * 3.2f)
            val l = (iw * i / SLICES)
            val r = min(iw, iw * (i + 1) / SLICES + 1)
            src.set(l, 0, r, ih)
            dst.set(l.toFloat(), o, r.toFloat(), ih + o)
            g.bitmap(bmp, src, dst, bitmapPaint)
        }
        if (shooter) {
            drawMouth(g)
            // 입의 맵 좌표 (발사 위치): 변환 순서(이동 -> 회전 -> 확대 -> 그림 중심)를 그대로 따른다.
            val a = (rot + extraLean) * PI.toFloat() / 180f
            val lx = (mouthX + 14f - cx) * sc * sca
            val ly = (mouthY - cy) * sc / sqrt(sca)
            mouthWx = x + extraX + sx * off + lx * cos(a) - ly * sin(a)
            mouthWy = bodyY + sy * off + lx * sin(a) + ly * cos(a)
        }
        g.restore()
        fx.draw(g)
    }

    // 물방울을 쏠 때 벌어지는 입 (그림 위에 그린다.)
    private fun drawMouth(g: Gfx) {
        if (open <= 0.04f) return
        val o = open
        fill.color = Color.rgb(123, 45, 58)
        g.oval(mouthX - 2f - (7f + 11f * o), mouthY - (5f + 14f * o), mouthX - 2f + (7f + 11f * o), mouthY + (5f + 14f * o), fill)
        stroke.color = Color.rgb(26, 26, 26)
        stroke.strokeWidth = 3.2f
        g.oval(mouthX - 2f - (7f + 11f * o), mouthY - (5f + 14f * o), mouthX - 2f + (7f + 11f * o), mouthY + (5f + 14f * o), stroke)
        fill.color = Color.argb((230 * o).toInt(), 235, 140, 150)
        g.oval(mouthX - 2f - (3f + 5f * o), mouthY + 4f * o - (2f + 5f * o), mouthX - 2f + (3f + 5f * o), mouthY + 4f * o + (2f + 5f * o), fill)
    }

    companion object {
        const val MELEE_ATK = 1.4f      // 몸통 박치기 한 번에 걸리는 시간 (초)
        const val SHOOT_ATK = 1.6f      // 물방울 발사 한 번에 걸리는 시간 (초)
        private const val HIT_T = 0.5f  // 박치기가 부딪히는 순간
        private const val B0 = 0.3f     // 볼을 부풀리기 시작하는 시간
        private const val BD = 0.7f
        private const val SPAWN = 0.55f // 입이 열리는 중 물방울이 나가는 비율
        private const val SLICES = 70
        private val TWO_PI = (2.0 * PI).toFloat()

        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
        private fun ease(t: Float) = t * t * (3f - 2f * t)
        private fun outc(t: Float): Float { val s = 1f - t; return 1f - s * s * s }
    }
}
