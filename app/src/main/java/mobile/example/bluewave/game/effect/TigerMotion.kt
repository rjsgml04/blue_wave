package mobile.example.bluewave.game.effect

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.data.Pose
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// 워 타이거의 모션. 데모(war_tiger_demo.html)의 tigerState 공격 타임라인을 옮겼다. 프레임(그림) 전환 방식이다.
//   달리기(6컷 반복) -> 웅크림(준비) -> 도약 -> 내려치기(피해) -> 착지 -> 회복 -> 대기
// 도약 거리는 공격을 시작할 때 대상까지의 거리(gap)에 맞춘다. 공격이 끝나면 제자리로 돌아온다. (유닛 위치는 BattleScene이 정한다.)
// onHit(1)이 내려치는 순간이고, 맞은 x(맵 좌표)를 돌려준다.
class TigerMotion(
    frames: Map<Pose, List<Int>>,
    private val onHit: (Int) -> Float
) : UnitMotion {
    // 그림 한 장: ax = 발 위치(그림 가로 픽셀), 그림 아래가 바닥이다.
    private class Frame(val bmp: Bitmap, val ax: Float)

    private val run = frames.getValue(Pose.MOVE).mapIndexed { i, id -> Frame(Assets.bitmap(id), RUN_AX[i]) }
    private val idle = Frame(Assets.bitmap(frames.getValue(Pose.IDLE).first()), 275.1f)
    private val windup = Frame(Assets.bitmap(frames.getValue(Pose.WINDUP).first()), 265.8f)
    private val leap = Frame(Assets.bitmap(frames.getValue(Pose.ATTACK)[0]), 242.6f)
    private val strike = Frame(Assets.bitmap(frames.getValue(Pose.ATTACK)[1]), 234f)
    private val land = Frame(Assets.bitmap(frames.getValue(Pose.RECOVER)[0]), 261.4f)
    private val recover = Frame(Assets.bitmap(frames.getValue(Pose.RECOVER)[1]), 258.3f)

    private val sc = SCALE
    private val fx = SeaFx(sc)

    override var extraX = 0f
    override var extraLean = 0f
    override var shake = 0f
    override var flash = 0f
    override val attacking: Boolean get() = inAttack

    private var inAttack = false
    private var atk = 0f
    private var prevAtk = 0f
    private var clock = 0f
    private var travel = 0f        // 이번 공격의 도약 거리 (맵 길이)
    private var runTime = 0f       // 달린 시간 (달리기 그림을 넘기는 데 쓴다)
    private var x = 0f
    private var groundY = 0f

    // 이번 프레임의 모습
    private var cur = idle
    private var cur2: Frame? = null
    private var blend = 0f
    private var px = 0f            // 앞으로 나간 거리 (맵 길이)
    private var py = 0f            // 높이 (맵 길이, 위가 음수)
    private var sy = 1f
    private var glow = 0f

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()

    override fun startAttack(gap: Float) {
        inAttack = true
        atk = 0f
        prevAtk = 0f
        travel = (gap - STOP_BEFORE).coerceIn(0f, MAX_LEAP)
    }

    override fun interrupt() {
        inAttack = false
    }

    override fun update(dt: Float, x: Float, groundY: Float, moving: Boolean, steps: Float) {
        this.x = x
        this.groundY = groundY
        clock += dt
        if (moving && !inAttack) runTime += dt
        if (inAttack) {
            prevAtk = atk
            atk += dt
            if (atk >= REC_END) inAttack = false
        }
        solve(moving)
        events()
        updateShake()
        fx.update(dt)
    }

    // 데모의 tigerState (attack 모드)
    private fun solve(moving: Boolean) {
        px = 0f; py = 0f; sy = 1f; glow = 0f; blend = 0f; cur2 = null
        val L = travel
        if (inAttack) {
            val c = atk
            when {
                c < WINDUP_END -> {
                    val u = c / WINDUP_END
                    cur = windup; sy = 1f - 0.03f * sin(u * PI.toFloat()); glow = ease(u)
                }
                c < LEAP_END -> {
                    val u = (c - WINDUP_END) / (LEAP_END - WINDUP_END)
                    cur = leap; px = L * 0.85f * ease(u); py = -45f * sc * sin(u * PI.toFloat()); glow = 1f
                }
                c < STRIKE_END -> {
                    val u = (c - LEAP_END) / (STRIKE_END - LEAP_END)
                    cur = strike
                    px = lerp(L * 0.85f, L, outc(clamp(u * 2f)))
                    py = -60f * sc * (1f - outc(clamp(u * 1.5f)))
                    glow = 1f - u * 0.6f
                }
                c < LAND_END -> {
                    val u = (c - STRIKE_END) / (LAND_END - STRIKE_END)
                    cur = land; px = L + lerp(0f, 30f * sc, ease(u)); sy = 1f - 0.03f * sin(u * PI.toFloat())
                }
                else -> {
                    val u = (c - LAND_END) / (REC_END - LAND_END)
                    cur = recover; cur2 = idle; blend = ease(clamp((u - 0.4f) / 0.6f))
                    px = lerp(L + 30f * sc, 0f, ease(u))
                }
            }
        } else if (moving) {
            val p = runTime / RUN_STEP   // 데모처럼 0.13초마다 다음 그림
            cur = run[p.toInt() % run.size]
            py = -4f * sc * abs(sin(p * 0.52f)) * 2f
        } else {
            cur = idle
            sy = 1f + 0.012f * sin(clock * 3.2f)
        }
    }

    // 내려치는 순간 피해와 불꽃, 착지할 때 먼지 불꽃
    private fun events() {
        if (!inAttack) return
        if (prevAtk < HIT_T && atk >= HIT_T) {
            val hx = onHit(1)
            if (!hx.isNaN()) {
                fx.spark(hx, groundY - 70f, 26, 700f, Color.rgb(200, 250, 255))
                fx.ring(hx, groundY, 700f)
            }
        }
        val land = STRIKE_END + 0.02f
        if (prevAtk < land && atk >= land) {
            fx.spark(x + extraX + travel + 30f * sc, groundY, 30, 600f, Color.rgb(170, 235, 255))
            fx.ring(x + extraX + travel + 30f * sc, groundY, 800f)
        }
        if (prevAtk < WINDUP_END && atk >= WINDUP_END) fx.ring(x + extraX, groundY, 500f)
    }

    private fun updateShake() {
        shake = 0f
        flash = 0f
        if (inAttack && atk >= HIT_T && atk < HIT_T + 0.25f) shake = 9f * (1f - (atk - HIT_T) / 0.25f)
    }

    override fun draw(g: Gfx) {
        val appear = ease(clamp(clock / 0.35f))
        val bx = x + extraX + px

        // 그림자 (공중에서는 작고 옅다)
        val lift = clamp(-py / (60f * sc))
        fill.color = Color.argb(((90 - 40 * lift) * appear).toInt(), 0, 0, 0)
        val rx = 180f * sc * (1f - 0.2f * lift)
        g.oval(bx - rx, groundY - 12f * sc * 1.4f, bx + rx, groundY + 12f * sc * 1.4f, fill)

        if (glow > 0.02f) {   // 도약 중 몸을 감싸는 푸른 빛
            val r = 150f * sc * (0.8f + 0.4f * glow)
            g.glow(bx, groundY + py - 80f * sc, r, Color.argb((90 * glow * appear).toInt(), 120, 230, 255))
        }

        val c2 = cur2
        if (c2 != null && blend > 0.01f) {
            drawFrame(g, cur, bx, appear * (1f - blend))
            drawFrame(g, c2, bx, appear * blend)
        } else {
            drawFrame(g, cur, bx, appear)
        }
        fx.draw(g)
    }

    private fun drawFrame(g: Gfx, f: Frame, bx: Float, alpha: Float) {
        g.save()
        g.translate(bx, groundY + py)
        g.rotate(extraLean, 0f, 0f)
        g.scale(sc, sc * sy)
        dst.set(-f.ax, -f.bmp.height.toFloat(), f.bmp.width - f.ax, 0f)
        bitmapPaint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        g.bitmap(f.bmp, null, dst, bitmapPaint)
        g.restore()
    }

    companion object {
        const val ATTACK_SECONDS = 2.1f             // 공격 한 번에 걸리는 시간
        private const val SCALE = 0.72f             // 그림 픽셀 -> 맵 길이
        private const val MAX_LEAP = 260f           // 한 번에 도약하는 최대 거리
        private const val STOP_BEFORE = 40f         // 대상 앞에서 이만큼 못 미쳐 내려선다.
        private const val RUN_STEP = 0.13f          // 달리기 그림 한 컷의 시간(초). 데모와 같다.
        private val RUN_AX = floatArrayOf(276.4f, 244.6f, 288.4f, 356f, 262.9f, 280f)

        private const val WINDUP_END = 0.45f
        private const val LEAP_END = 0.7f
        private const val STRIKE_END = 1.05f
        private const val LAND_END = 1.45f
        private const val REC_END = 2.1f
        private const val HIT_T = LEAP_END + 0.06f

        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
        private fun clamp(x: Float) = min(1f, max(0f, x))
        private fun ease(t: Float) = t * t * (3f - 2f * t)
        private fun outc(t: Float): Float { val s = 1f - t; return 1f - s * s * s }
    }
}
