package mobile.example.bluewave.game.effect

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.data.Pose

// 창기사 한 명의 모션. 데모(spear_knight_demo.html)의 knightState / 이펙트를 그대로 옮겼다.
//
//   달리기(돌진) -> 강하게 찌르기 -> 기모으기 -> 강하게 찌르기 -> 회수 -> 대기
//
// - 시간은 데모 시간(초)이고, 데모 기본 재생 배속(0.8)을 곱해 흘린다. (실제 시간 = 데모 시간 / 0.8)
// - 모션 수치(위치/기울기/신축)는 데모 화면 픽셀 기준이라 k(데모 픽셀 -> 맵 길이)를 곱해 쓴다.
// - 걷는 그림 한 장(f4)을 상체 / 뒤 다리 / 앞 다리로 잘라 다리를 번갈아 흔든다.
// 전투 판단(언제 공격하나, 피해)은 BattleScene이 하고, 이 클래스는 동작과 그리기만 맡는다.
//   startAttack()을 부르면 공격 동작이 시작되고, 찌르는 순간마다 onHit(1 또는 2)을 부른다.
//   onHit은 타격 지점의 x(맵 좌표)를 돌려준다. (NaN이면 타격 이펙트를 내지 않는다.)
class SpearKnightMotion(
    frames: Map<Pose, List<Int>>,
    private val spawnX: Float,
    unitHeight: Float,
    private val fx: KnightFx,
    private val onHit: (Int) -> Float
) : UnitMotion {
    // 그림 한 장의 정보 (w, h, ax = 데모 그림 기준, 가로 ax가 발 위치, tip = 창끝)
    private class Frame(val bmp: Bitmap, val w: Float, val h: Float, val ax: Float, val tipX: Float, val tipY: Float)

    private val f4 = Frame(Assets.bitmap(frames.getValue(Pose.MOVE).first()), 337f, 390f, 181.8159f, 337.2f, 245.4f)      // 걷기
    private val f6 = Frame(Assets.bitmap(frames.getValue(Pose.WINDUP).first()), 435f, 364f, 294.3106f, 0f, 35.4f)         // 기모으기 (창끝이 왼쪽)
    private val f7 = Frame(Assets.bitmap(frames.getValue(Pose.ATTACK).first()), 513f, 366f, 193.7336f, 513f, 145.8f)       // 찌르기
    private val f8 = Frame(Assets.bitmap(frames.getValue(Pose.RECOVER).first()), 339f, 371f, 149.3094f, 338.4f, 25.8f)    // 회수

    private val k = scaleFor(unitHeight)   // 데모 화면 픽셀 -> 맵 길이
    private val rnd = Random(3)

    private enum class Mode { RUN, ATTACK, IDLE }

    private var mode = Mode.RUN
    private var x = spawnX            // 유닛 위치 (맵)
    private var groundY = 0f          // 발 높이 (맵)
    private var steps = 0f            // 걸음 진행도 (1 = 한 걸음)
    private var clock = 0f            // 소환된 뒤 시간 (데모 시간)
    private var runT = 0f             // 달리기를 시작한 뒤 시간
    private var atk = 0f              // 찌르기를 시작한 뒤 시간
    private var prevAtk = 0f
    private var idleT = IDLE_STEADY   // 대기 연출 시간 (0 = 회수 끝)
    private var prevIdle = IDLE_STEADY
    private var startX = 0f           // 찌르기 시작 때의 몸 쏠림/기울기 (달리기에서 이어진다)
    private var startRot = 0f
    private var decayX = 0f           // 달리기에서 멈출 때 쏠림이 서서히 풀리게 하는 값
    private var decayRot = 0f
    private var gatherAcc = 0f
    private var bubbleAcc = 0f

    // 바깥(BattleScene)에서 쓰는 값
    override var extraX = 0f                   // 넉백 등으로 더해지는 쏠림(맵 길이)과 기울기(도)
    override var extraLean = 0f
    override var shake = 0f                    // 화면 흔들림 세기 (데모 픽셀)
    override var flash = 0f                    // 화면 번쩍임 (0 ~ 0.16)
    override val attacking: Boolean get() = mode == Mode.ATTACK

    // 이번 프레임의 모습
    private var cur = f4
    private var cur2: Frame? = null   // 대기로 넘어갈 때 겹쳐 나타나는 그림
    private var blend = 0f
    private var walkP = -1f           // 걸음 진행도 (음수면 다리를 흔들지 않는다)
    private var px = 0f               // 앞뒤 쏠림 (데모 픽셀)
    private var py = 0f               // 위아래 (데모 픽셀)
    private var rot = 0f              // 기울기 (도)
    private var scx = 1f
    private var scy = 1f
    private var glow = 0f             // 창끝 빛
    private var lines = 0f            // 속도선
    private var aura = 0f             // 가슴 오라
    private var fade = 0f             // 소환될 때 서서히 나타남

    private var wx = 0f               // 그림 위 한 점의 맵 좌표 (localToWorld 결과)
    private var wy = 0f

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val src = Rect()
    private val dst = RectF()

    // 공격 동작을 시작한다. (달리던 쏠림/기울기에서 이어진다.)
    override fun startAttack(gap: Float) {
        startX = px
        startRot = rot
        decayX = 0f
        decayRot = 0f
        mode = Mode.ATTACK
        atk = 0f
        prevAtk = 0f
        gatherAcc = 0f
    }

    // 밀려나는 등 공격이 끊길 때
    override fun interrupt() {
        if (mode == Mode.ATTACK) {
            mode = Mode.IDLE
            idleT = IDLE_STEADY
            prevIdle = idleT
        }
    }

    // dt는 실제 시간. moving이면 달리기 모션, 아니면 대기. steps는 유닛이 걸은 거리에 맞춘 걸음 진행도.
    override fun update(dt: Float, x: Float, groundY: Float, moving: Boolean, steps: Float) {
        val d = dt * DEMO_SPEED
        this.x = x
        this.groundY = groundY
        this.steps = steps
        clock += d
        val decay = exp(-DECAY * dt)
        decayX *= decay
        decayRot *= decay

        if (mode == Mode.ATTACK) {
            prevAtk = atk
            atk += d
            if (atk >= REC_END) {   // 회수까지 끝나면 대기로
                mode = Mode.IDLE
                idleT = 0f
                prevIdle = -0.001f
            }
        } else if (moving) {
            if (mode != Mode.RUN) {
                mode = Mode.RUN
                runT = 0f
            }
            runT += d
        } else if (mode == Mode.RUN) {   // 달리다 멈춤: 바로 가만히 선 모습 (쏠림은 서서히 풀린다)
            mode = Mode.IDLE
            idleT = IDLE_STEADY
            prevIdle = idleT
            decayX = px
            decayRot = rot
        } else {
            prevIdle = idleT
            idleT += d
        }

        solve()
        events(d)
        updateShake()
    }

    // 데모의 knightState: 지금 시간에 맞는 그림과 위치/기울기/신축
    private fun solve() {
        px = 0f; py = 0f; rot = 0f; scx = 1f; scy = 1f
        glow = 0f; lines = 0f; aura = 0f; blend = 0f; cur2 = null; walkP = -1f
        when (mode) {
            Mode.RUN -> {
                val u = min(1f, runT / DASH_SECONDS)
                cur = f4
                walkP = steps
                px = lerp(0f, 40f, ease(min(1f, u * 3f)))
                rot = lerp(5f, 8f, ease(u))
                py = -7f * (1f - cos(steps * TWO_PI))
                lines = 0.55f + 0.45f * u
            }
            Mode.ATTACK -> solveAttack()
            Mode.IDLE -> solveIdle()
        }
        fade = ease(clamp(clock / 0.35f))
    }

    private fun solveAttack() {
        val c = atk
        if (c < THR1_END) {                                     // 강하게 찌르기
            cur = f7
            val e = outc(clamp(c / 0.12f))
            val back = ease(clamp((c - 0.2f) / 0.3f))
            px = lerp(startX, 200f, e) - lerp(0f, 140f, back)
            rot = lerp(startRot, -2f, e)
            scx = 1f + 0.08f * e * (1f - back)
            scy = 1f - 0.03f * e * (1f - back)
            lines = 1f - clamp(c / 0.25f)
            glow = lerp(1f, 0.25f, ease(clamp(c / 0.6f)))
        } else if (c < CHARGE_END) {                            // 기모으기
            cur = f6
            val u = (c - THR1_END) / (CHARGE_END - THR1_END)
            px = lerp(60f, -20f, ease(u))
            scy = 1f - 0.045f * sin(min(1f, u * 1.4f) * PI.toFloat() * 0.5f)
            scx = 1f + 0.03f * u
            rot = lerp(0f, -4f, ease(u))
            py = sin(c * 14f) * 1.2f * u
            aura = ease(u)
            glow = ease(u)
        } else if (c < THR2_END) {                              // 강하게 찌르기 (두 번째)
            cur = f7
            val u = c - CHARGE_END
            val e = outc(clamp(u / 0.11f))
            val back = ease(clamp((u - 0.3f) / 0.4f))
            px = lerp(-20f, 270f, e) - lerp(0f, 200f, back)
            rot = lerp(-4f, -3f, e)
            scx = 1f + 0.13f * e * (1f - back)
            scy = 1f - 0.05f * e * (1f - back)
            lines = 1f - clamp(u / 0.3f)
            glow = lerp(1f, 0.2f, ease(clamp(u / 0.8f)))
            aura = 1f - ease(clamp(u / 0.5f))
        } else {                                                // 회수
            cur = f8
            val u = (c - THR2_END) / (REC_END - THR2_END)
            px = lerp(70f, 0f, ease(u))
            scy = 1f + 0.01f * sin(u * TWO_PI)
        }
    }

    private fun solveIdle() {
        val u = idleT
        rot = 0.6f * sin(u * 1.3f)
        if (u < 0.4f) {
            cur = f8
            py = -2f * sin(u * 5f)
            scy = 1f + 0.008f * sin(u * 5f)
        } else if (u < 0.9f) {                                  // 회수 자세에서 걷기 그림으로 겹쳐 넘어간다.
            cur = f8
            cur2 = f4
            blend = ease((u - 0.4f) / 0.5f)
            py = -2f * sin(u * 3f)
        } else {
            cur = f4
            py = -2f * sin(u * 2.2f)
            scy = 1f + 0.007f * sin(u * 2.2f)
            aura = 0.35f + 0.25f * sin(u * 2.6f)
        }
        px += decayX
        rot += decayRot
    }

    // 데모의 events: 타격 불꽃, 창끝으로 모이는 알갱이, 대기 중 기포와 바닥 물결
    private fun events(d: Float) {
        if (mode == Mode.ATTACK) {
            if (prevAtk < THR1_HIT && atk >= THR1_HIT) hit(1)
            if (prevAtk < THR2_HIT && atk >= THR2_HIT) hit(2)
            if (atk > THR1_END && atk < CHARGE_END - 0.1f) {
                gatherAcc += d * 22f
                while (gatherAcc >= 1f) {
                    gatherAcc -= 1f
                    localToWorld(cur, cur.tipX, cur.tipY)
                    fx.gather(wx, wy, 1)
                }
            }
            if (atk > CHARGE_END && atk < CHARGE_END + 0.25f && rnd.nextFloat() < 0.25f) {
                localToWorld(cur, cur.tipX, cur.tipY)
                fx.trail(wx - 60f * k, wy + (rnd.nextFloat() * 60f - 30f) * k)
            }
        } else if (mode == Mode.IDLE) {
            bubbleAcc += d * 9f
            while (bubbleAcc >= 1f) {
                bubbleAcc -= 1f
                fx.bubble(x + (rnd.nextFloat() * 320f - 150f) * k, groundY - rnd.nextFloat() * 260f * k)
            }
            for (t in RIPPLE_TIMES) {
                if (prevIdle < t && idleT >= t) {
                    fx.ripple(x + 8f * k, groundY + 6f * k, 30f, 260f, 1.1f)
                    fx.ripple(x + 8f * k, groundY + 6f * k, 10f, 200f, 0.9f)
                }
            }
        }
    }

    private fun hit(index: Int) {
        val cx = onHit(index)
        if (cx.isNaN()) return
        val y = groundY - 90f * k
        if (index == 1) {
            fx.spark(cx, y, 18, 520f)
            fx.ring(cx - 10f * k, y, 900f)
        } else {
            fx.spark(cx, y, 44, 900f)
            fx.ring(cx - 10f * k, y, 1700f)
            fx.ring(cx - 10f * k, y, 1100f)
        }
    }

    private fun updateShake() {
        shake = 0f
        flash = 0f
        if (mode != Mode.ATTACK) return
        if (atk >= THR2_HIT && atk < THR2_HIT + 0.3f) {
            val u = (atk - THR2_HIT) / 0.3f
            shake = 18f * (1f - u)
            flash = 0.16f * (1f - u) * (1f - u)
        } else if (atk >= THR1_HIT && atk < THR1_HIT + 0.2f) {
            shake = 8f * (1f - (atk - THR1_HIT) / 0.2f)
        }
    }

    // 그림 위의 한 점(그림 픽셀)을 맵 좌표로 바꾼다. 결과는 wx, wy.
    private fun localToWorld(f: Frame, lx: Float, ly: Float) {
        val a = (rot + extraLean) * PI.toFloat() / 180f
        val lxs = (lx - f.ax) * DS * scx
        val lys = (ly - f.h) * DS * scy
        wx = x + extraX + (px + lxs * cos(a) - lys * sin(a)) * k
        wy = groundY + (py + lxs * sin(a) + lys * cos(a)) * k
    }

    // ───────── 그리기 ─────────
    // 순서: 소환 빛기둥 -> 속도선 -> 몸 -> 창끝 빛 -> 대기 연출 (입자는 KnightFx가 따로 그린다.)

    override fun draw(g: Gfx) {
        drawSummon(g)
        drawLines(g)
        drawKnight(g)
        drawGlow(g)
        drawIdleFx(g)
    }

    private fun drawSummon(g: Gfx) {
        if (clock >= SUMMON_SECONDS) return
        val u = clock / SUMMON_SECONDS
        val a = 1f - u
        val half = (90f * (1f - 0.4f * u) + 20f) * k
        val top = groundY - 420f * k
        val h = 420f * k
        for (i in 0 until COLUMN_BANDS) {   // 아래로 갈수록 진한 빛기둥
            val t0 = i.toFloat() / COLUMN_BANDS
            val t1 = (i + 1).toFloat() / COLUMN_BANDS
            fill.color = Color.argb(alpha(0.5f * a * (t0 + t1) / 2f), 160, 245, 255)
            g.rect(spawnX - half, top + t0 * h, spawnX + half, top + t1 * h, fill)
        }
        stroke.color = Color.argb(alpha(0.8f * a), 190, 250, 255)
        stroke.strokeWidth = width(8f * a + 1f)
        val rx = (60f + 190f * u) * k
        val ry = (12f + 34f * u) * k
        g.oval(spawnX - rx, groundY + 6f * k - ry, spawnX + rx, groundY + 6f * k + ry, stroke)
    }

    private fun drawLines(g: Gfx) {
        if (lines <= 0.02f) return
        stroke.color = Color.argb(alpha(0.55f * lines), 190, 240, 255)
        for (i in 0 until 9) {
            val y = groundY - (60f + (i * 53) % 300) * k
            val len = (120f + (i * 61) % 160) * k
            val sx = x + extraX + (px - 110f - (i * 37) % 70) * k
            stroke.strokeWidth = width(3f + (i % 3) * 2f)
            g.line(sx, y, sx - len * lines, y, stroke)
        }
    }

    private fun drawKnight(g: Gfx) {
        // 그림자 (공중으로 뜰수록 작고 옅다)
        val lift = max(0f, -py) / 40f
        val cx = x + extraX + (px * 0.9f + 8f) * k
        val rx = 150f * (1f - 0.1f * lift) * (if (scx > 1.05f) 1.15f else 1f) * k
        fill.color = Color.argb(alpha((0.5f - 0.15f * lift) * fade), 0, 0, 0)
        g.oval(cx - rx, groundY + 4f * k - 20f * k, cx + rx, groundY + 4f * k + 20f * k, fill)

        g.save()
        g.translate(x + extraX + px * k, groundY + py * k)
        g.rotate(rot + extraLean, 0f, 0f)
        g.scale(k * DS * scx, k * DS * scy)
        if (aura > 0.01f) g.glow(0f, -170f, 190f, Color.argb(alpha(0.35f * aura), 120, 240, 255))   // 가슴 오라

        val f2 = cur2
        if (f2 != null && blend > 0.01f) {
            drawWhole(g, cur, 1f)
            drawWhole(g, f2, blend)
        } else if (cur === f4 && walkP >= 0f) {
            drawRunning(g)
        } else {
            drawWhole(g, cur, 1f)
        }
        g.restore()
    }

    private fun drawWhole(g: Gfx, f: Frame, a: Float) {
        bitmapPaint.alpha = alpha(fade * a)
        dst.set(-f.ax, -f.h, f.w - f.ax, 0f)
        g.bitmap(f.bmp, null, dst, bitmapPaint)
    }

    // 달리기: 걷기 그림을 상체 / 뒤 다리 / 앞 다리로 잘라 다리를 번갈아 흔든다. (모두 데모 그림 픽셀 좌표)
    private fun drawRunning(g: Gfx) {
        val f = f4
        val w = f.w
        val h = f.h
        val cut = (h * LEG_CUT).roundToInt().toFloat()   // 상체와 다리를 가르는 높이
        val rl = (w * REAR_L).roundToInt().toFloat()
        val rr = (w * REAR_R).roundToInt().toFloat()
        val fl = (w * FRONT_L).roundToInt().toFloat()
        bitmapPaint.alpha = alpha(fade)

        val q = walkP / 2f
        drawLeg(g, f, rl, rr, cut, REAR_PIVOT_X * w, REAR_PIVOT_Y * h, q)
        drawLeg(g, f, fl, w, cut, FRONT_PIVOT_X * w, FRONT_PIVOT_Y * h, q + 0.5f)

        // 상체: 위쪽 전체 + 다리 자리를 뺀 아래쪽 양옆 (다리 조각이 겹쳐 이음새를 덮는다)
        piece(g, f, 0f, 0f, w, cut, -f.ax, -f.h)
        piece(g, f, 0f, cut, rl, h, -f.ax, -f.h)
        piece(g, f, rr, cut, fl, h, -f.ax, -f.h)
    }

    // 다리 한 쪽을 무릎(pivot)을 축으로 흔든다. phase: 0~1 한 걸음 주기
    private fun drawLeg(g: Gfx, f: Frame, l: Float, r: Float, cut: Float, pivX: Float, pivY: Float, phase: Float) {
        val q = phase - kotlin.math.floor(phase)
        val ang: Float       // 라디안 (양수 = 뒤로)
        val lift: Float
        val shrink: Float
        if (q < RUN_STANCE) {   // 디딤: 바닥을 밀며 뒤로
            ang = RUN_SWING * (1f - 2f * q / RUN_STANCE) * 0.9f
            lift = 0f
            shrink = 1f
        } else {                // 내딛기: 뒤로 차올렸다가 무릎을 접어 앞으로
            val u = (q - RUN_STANCE) / (1f - RUN_STANCE)
            val e = 0.5f - 0.5f * cos(PI.toFloat() * u)
            val sn = sin(PI.toFloat() * u)
            ang = -RUN_SWING + 2f * RUN_SWING * e - 0.38f * sn * (1f - u)
            lift = sn * 24f
            shrink = 1f - 0.26f * sn
        }
        g.save()
        g.translate(-f.ax + pivX, -f.h + pivY - lift)
        g.rotate(-ang * 180f / PI.toFloat(), 0f, 0f)
        g.scale(1f, shrink)
        piece(g, f, l, cut - LEG_OVERLAP, r, f.h, -pivX, -pivY)
        g.restore()
    }

    // 그림의 (l, t)~(r, b) 부분(데모 그림 픽셀)을 (ox, oy)만큼 옮겨 그린다.
    private fun piece(g: Gfx, f: Frame, l: Float, t: Float, r: Float, b: Float, ox: Float, oy: Float) {
        val kx = f.bmp.width / f.w
        val ky = f.bmp.height / f.h
        src.set((l * kx).toInt(), (t * ky).toInt(), (r * kx).toInt(), (b * ky).toInt())
        dst.set(l + ox, t + oy, r + ox, b + oy)
        g.bitmap(f.bmp, src, dst, bitmapPaint)
    }

    // 창끝에서 퍼지는 푸른 빛
    private fun drawGlow(g: Gfx) {
        if (glow <= 0.01f) return
        localToWorld(cur, cur.tipX, cur.tipY)
        val r = (34f + 70f * glow) * k
        g.glow(wx, wy, r, Color.argb(alpha(0.38f * glow), 80, 220, 255))
        g.glow(wx, wy, r * 0.45f, Color.argb(alpha(0.55f * glow), 230, 255, 255))
    }

    // 대기: 눈빛이 맥동하고 창끝이 가끔 반짝인다.
    private fun drawIdleFx(g: Gfx) {
        if (mode != Mode.IDLE || idleT < 0.8f) return
        val f = f4
        val u = idleT
        val pulse = 0.5f + 0.5f * sin(u * 3.1f)
        localToWorld(f, f.w * 0.60f, f.h * 0.315f)   // 눈
        val r = (26f + 16f * pulse) * k
        g.glow(wx, wy, r, Color.argb(alpha(0.3f), 80, 220, 255))
        g.glow(wx, wy, r * 0.55f, Color.argb(alpha(0.55f * pulse + 0.15f), 200, 255, 255))

        val ph = (u * 0.7f) % 1f   // 약 1.4초마다 창끝 반짝임
        val tw = max(0f, 1f - abs(ph - 0.5f) * 7f)
        if (tw > 0f) {
            localToWorld(f, f.w * 0.11f, f.h * 0.015f)
            val len = 34f * tw * k
            stroke.color = Color.argb(alpha(tw), 220, 255, 255)
            stroke.strokeWidth = width(3f)
            g.line(wx - len, wy, wx + len, wy, stroke)
            g.line(wx, wy - len, wx, wy + len, stroke)
            stroke.strokeWidth = width(2f)
            g.line(wx - len * 0.6f, wy - len * 0.6f, wx + len * 0.6f, wy + len * 0.6f, stroke)
            g.line(wx - len * 0.6f, wy + len * 0.6f, wx + len * 0.6f, wy - len * 0.6f, stroke)
            g.glow(wx, wy, 22f * tw * k, Color.argb(alpha(0.8f * tw), 255, 255, 255))
        }
    }

    private fun alpha(f: Float) = (f * 255f).toInt().coerceIn(0, 255)
    private fun width(demoWidth: Float) = max(1.2f, demoWidth * k * 1.5f)   // 데모 선 굵기 -> 맵 길이 (너무 가늘어지지 않게)

    companion object {
        const val DEMO_SPEED = 0.8f      // 데모 기본 재생 배속
        private const val DS = 1.12f     // 데모에서 그림을 그리는 배율
        private const val DEMO_IMAGE_HEIGHT = 390f   // 걷기 그림(f4) 높이 (데모 그림 픽셀)

        // 걷기 그림이 unitHeight(맵 길이)가 되도록 할 때, 데모 화면 픽셀 1이 맵 길이로 얼마인지
        fun scaleFor(unitHeight: Float) = unitHeight / (DEMO_IMAGE_HEIGHT * DS)

        // 타임라인 (데모 시간). 찌르기 시작 = 0
        private const val THR1_HIT = 0.09f
        private const val THR1_END = 0.5f
        private const val CHARGE_END = 1.45f   // 두 번째 찌르기 시작
        private const val THR2_HIT = 1.55f
        private const val THR2_END = 2.25f
        private const val REC_END = 2.95f

        // 한 번 공격에 걸리는 실제 시간(초). 이것을 공격 간격으로 쓴다.
        const val ATTACK_SECONDS = REC_END / DEMO_SPEED

        private const val DASH_SECONDS = 1.6f   // 달리기 연출이 최고조에 이르는 시간
        private const val SUMMON_SECONDS = 0.6f
        private const val COLUMN_BANDS = 8
        private const val IDLE_STEADY = 0.9f    // 이 시간이 지나면 가만히 선 모습
        private const val DECAY = 10f
        private val RIPPLE_TIMES = floatArrayOf(0.15f, 1.15f, 2.15f)

        // 달리기 다리 (데모 값)
        private const val RUN_SWING = 0.4f
        private const val RUN_STANCE = 0.38f
        private const val LEG_CUT = 0.822f
        private const val LEG_OVERLAP = 4f
        private const val REAR_L = 0.329f
        private const val REAR_R = 0.458f
        private const val FRONT_L = 0.6f
        private const val REAR_PIVOT_X = 0.382f
        private const val REAR_PIVOT_Y = 0.822f
        private const val FRONT_PIVOT_X = 0.684f
        private const val FRONT_PIVOT_Y = 0.829f

        private val TWO_PI = (2.0 * PI).toFloat()

        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
        private fun clamp(x: Float) = min(1f, max(0f, x))
        private fun ease(t: Float) = t * t * (3f - 2f * t)
        private fun outc(t: Float): Float { val s = 1f - t; return 1f - s * s * s }
    }
}
