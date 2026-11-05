package mobile.example.bluewave.game.effect

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// 심해의 인어 모션. 데모(mermaid_dragon_demo.html)를 바탕으로 더 자연스럽게 다듬었다. (시간은 초)
//   물에 뜬 채 몸을 흔든다 -> 몸을 젖히며 주먹에 기를 모은다 -> 구슬을 던진다 -> 바닥에서 소용돌이가 솟는다
//   -> 소용돌이에서 용이 솟구친다 -> 날개를 펴고 날아가 대상에 내리꽂힌다 (HIT에서 피해) -> 물보라가 흩어진다
// 용은 항상 인어 앞에서 나타나 앞으로 날아간다. (대상이 가까워도 인어 뒤에서 나가지 않는다.)
// 데모 화면 픽셀은 kk(데모 -> 맵 길이)를 곱해 맵 길이로 바꾼다. onHit(1)이 용이 부딪히는 순간이다.
class MermaidMotion(
    bodyId: Int,
    dragonIds: List<Int>,
    unitHeight: Float,                  // 인어를 맵에서 얼마 높이로 그릴지
    spawnX: Float,                      // 소환된 자리 (첫 프레임에 바로 공격해도 위치를 알도록)
    private val onHit: (Int) -> Float
) : UnitMotion {
    private val body: Bitmap = Assets.bitmap(bodyId)
    private val dragon: List<Bitmap> = dragonIds.map { Assets.bitmap(it) }
    private val iw = body.width.toFloat()
    private val ih = body.height.toFloat()
    private val s = unitHeight / ih                 // 그림 픽셀 -> 맵 길이
    private val kk = s / DEMO_S                     // 데모 픽셀 -> 맵 길이
    private val fx = SeaFx(kk)

    // 용이 나타나는 자리까지의 최소 / 최대 거리 (인어 앞), 용이 날아가는 최소 거리
    private val frontMin = iw * s * 0.5f + 24f
    private val frontMax = SUMMON_DX * kk * 1.6f
    private val minFlight = 140f

    override var extraX = 0f
    override var extraLean = 0f
    override var shake = 0f
    override var flash = 0f
    override val attacking: Boolean get() = inAttack

    private var inAttack = false
    private var atk = 0f
    private var prevAtk = 0f
    private var clock = 0f
    private var x = spawnX
    private var groundY = 0f
    private var gapAtStart = 300f
    private var startX = 0f
    private var hitDone = false
    private var gatherAcc = 0f

    // 이번 프레임의 몸 모습 (데모 픽셀)
    private val st = FloatArray(7)   // x, y, rot, wave, glow, flash, sc

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val src = Rect()
    private val dst = RectF()

    private var fistX = 0f
    private var fistY = 0f
    private var frontX = 0f
    private var frontY = 0f

    override fun startAttack(gap: Float) {
        inAttack = true
        atk = 0f
        prevAtk = 0f
        hitDone = false
        gatherAcc = 0f
        gapAtStart = max(60f, gap)
        startX = x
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
            if (atk >= ATK) inAttack = false
        }
        solve()
        events(dt)
        updateShake()
        fx.update(dt)
    }

    // 둥실 뜬 기본 자세에서 키프레임으로 보간한 몸 움직임
    private fun solve() {
        val ph = TWO_PI * 0.4f * clock
        val fy = -16f * sin(ph)
        val frot = 1.4f * sin(ph - 0.7f)
        st[0] = 0f; st[1] = fy; st[2] = frot; st[3] = 1f; st[4] = 0f; st[5] = 0f; st[6] = 1f
        if (!inAttack) return
        val t = min(atk, ATK)
        for (i in 1 until KEYS.size) {
            if (t <= KEYS[i].t) {
                val a = KEYS[i - 1].v
                val b = KEYS[i].v
                val u = ease((t - KEYS[i - 1].t) / (KEYS[i].t - KEYS[i - 1].t))
                for (j in 0 until 7) {
                    val av = a?.get(j) ?: baseState(j, fy, frot)
                    val bv = b?.get(j) ?: baseState(j, fy, frot)
                    st[j] = av + (bv - av) * u
                }
                return
            }
        }
    }

    private fun baseState(j: Int, fy: Float, frot: Float) = when (j) {
        0 -> 0f; 1 -> fy; 2 -> frot; 3 -> 1f; 4 -> 0f; 5 -> 0f; else -> 1f
    }

    private fun events(dt: Float) {
        if (!inAttack) return
        // 기를 모으는 동안 주먹으로 빨려드는 입자
        if (atk in GATHER_START..GATHER_END) {
            gatherAcc += dt * 40f
            while (gatherAcc >= 1f) {
                gatherAcc -= 1f
                fx.gather(fistX, fistY, 1, 150f, 20f, Color.rgb(170, 240, 255))
            }
        }
        // 소용돌이가 솟는 자리의 물보라
        if (prevAtk < T_F1 && atk >= T_F1) {
            fx.spark(summonX(), groundY, 26, 900f, Color.rgb(170, 240, 255))
            fx.ring(summonX(), groundY + 8f * kk, 900f)
        }
        // 용이 솟구치는 순간
        if (prevAtk < T_RISE && atk >= T_RISE) {
            fx.spark(summonX(), groundY, 40, 1300f, Color.rgb(200, 250, 255))
            fx.ring(summonX(), groundY + 8f * kk, 1500f)
            fx.ring(summonX(), groundY + 8f * kk, 900f)
        }
        // 용 그림이 바뀌는 순간마다 물보라를 터뜨려 전환을 가린다.
        for (i in FRAME_T.indices) {
            val ft = FRAME_T[i]
            if (prevAtk < ft && atk >= ft) {
                val p = dragonPose(ft + 0.01f)
                fx.spark(p[0], p[1], if (i == 0) 30 else 18, 900f, Color.rgb(190, 245, 255))
                fx.puff(p[0], p[1], 5, -1f)
                if (i == 0 || i == 3) fx.ring(p[0], p[1] + 40f * kk, 1200f)
            }
        }
        // 날아가는 동안 물방울 꼬리
        if (atk in T_RISE..HIT) {
            val p = dragonPose(atk)
            fx.puff(p[0] - 30f * kk, p[1], 1, -1f)
        }
        if (!hitDone && prevAtk < HIT && atk >= HIT) {
            hitDone = true
            onHit(1)
            val tx = targetX()
            val y = groundY - 60f * kk
            fx.spark(tx, groundY, 70, 1600f, Color.rgb(150, 230, 255))
            fx.ring(tx, groundY + 8f * kk, 2400f)
            fx.ring(tx, groundY + 8f * kk, 1500f)
            fx.ring(tx, groundY + 8f * kk, 800f)
            fx.puff(tx, y, 12, 1f)
        }
    }

    private fun updateShake() {
        shake = 0f
        flash = 0f
        if (!inAttack) return
        if (atk >= T_RISE && atk < T_RISE + 0.2f) shake = 6f * (1f - (atk - T_RISE) / 0.2f)
        if (atk >= HIT && atk < HIT + 0.3f) {
            val u = (atk - HIT) / 0.3f
            shake = max(shake, 16f * (1f - u))
            flash = 0.14f * (1f - u) * (1f - u)
        }
    }

    // 용이 나타나는 자리: 항상 인어 앞쪽 (대상이 가까우면 바로 앞, 멀면 대상까지의 절반)
    private fun summonX() = startX + (gapAtStart * 0.5f).coerceIn(frontMin, frontMax)

    // 용이 내리꽂는 자리: 대상. 단, 나타난 자리에서 최소 minFlight는 날아간다.
    private fun targetX() = max(startX + gapAtStart, summonX() + minFlight)

    // ───────── 그리기 ─────────

    override fun draw(g: Gfx) {
        val appear = ease(min(1f, clock / 0.35f))
        val a = if (inAttack) atk else -1f
        drawRing(g, a)
        drawBody(g, appear)
        drawCharge(g, a)
        drawSpeedLines(g, a)
        drawOrb(g, a)
        drawDragon(g, a)
        fx.draw(g)
    }

    // 몸: 세로 90조각으로 잘라 아래(꼬리)쪽일수록 크게 물결친다. 그림은 왼쪽을 보므로 뒤집어 오른쪽을 보게 한다.
    private fun drawBody(g: Gfx, appear: Float) {
        val left = x + extraX - iw * s / 2f
        val top = groundY - ih * s - FLOAT * kk
        val hipX = iw * s * 0.5f
        val hipY = ih * s * 0.5f
        val sc = st[6]
        g.save()
        g.translate(left + st[0] * K * kk, top + st[1] * K * kk)
        g.translate(hipX, hipY)
        g.rotate(st[2] + extraLean, 0f, 0f)
        g.scale(sc, 1f / sqrt(sc))
        g.translate(-hipX, -hipY)
        g.translate(iw * s, 0f)
        g.scale(-1f, 1f)
        bitmapPaint.alpha = (255 * appear).toInt()
        val ph = TWO_PI * 0.6f * clock
        val sh = ih / SLICES
        for (i in 0 until SLICES) {
            val yy = i * sh
            val nrm = yy / ih
            val amp = 1.5f + 24f * st[3] * max(0f, (nrm - 0.5f) / 0.5f).pow(1.6f)
            val off = amp * sin(ph - nrm * 5f)
            val t0 = yy.toInt()
            val t1 = min(ih.toInt(), (yy + sh + 1.2f).toInt())
            src.set(0, t0, iw.toInt(), t1)
            dst.set(off * s, t0 * s, off * s + iw * s, t1 * s)
            g.bitmap(body, src, dst, bitmapPaint)
        }
        g.restore()

        // 주먹과 앞쪽 점의 맵 좌표 (몸과 같은 변환을 따른다.)
        point(FIST_X, FIST_Y, left, top, hipX, hipY)
        fistX = pwx; fistY = pwy
        point(FRONT_X, FRONT_Y, left, top, hipX, hipY)
        frontX = pwx; frontY = pwy
    }

    private var pwx = 0f
    private var pwy = 0f
    private fun point(px: Float, py: Float, left: Float, top: Float, hipX: Float, hipY: Float) {
        val a = (st[2] + extraLean) * PI.toFloat() / 180f
        val lx = (iw - px) * s - hipX
        val ly = py * s - hipY
        val rx = lx * cos(a) - ly * sin(a)
        val ry = lx * sin(a) + ly * cos(a)
        pwx = left + st[0] * K * kk + hipX + rx
        pwy = top + st[1] * K * kk + hipY + ry
    }

    // 주먹에 모이는 빛과 내지르는 순간의 번쩍임
    private fun drawCharge(g: Gfx, a: Float) {
        if (a < 0f) return
        if (st[4] > 0.01f) {
            val r = (30f + 70f * st[4]) * K * kk
            g.glow(fistX, fistY, r, Color.argb((150 * st[4]).toInt(), 70, 200, 255))
            g.glow(fistX, fistY, r * 0.4f, Color.argb((220 * st[4]).toInt(), 230, 255, 255))
        }
        if (st[5] > 0.01f) {
            val r = (60f + 160f * st[5]) * K * kk
            g.glow(frontX, frontY, r, Color.argb((170 * st[5]).toInt(), 120, 225, 255))
            g.glow(frontX, frontY, r * 0.4f, Color.argb((240 * st[5]).toInt(), 255, 255, 255))
        }
    }

    // 구슬을 던지는 순간의 속도선
    private fun drawSpeedLines(g: Gfx, a: Float) {
        if (a < 0.98f || a > 1.28f) return
        val k = 1f - abs2(a - 1.12f) / 0.16f
        if (k <= 0f) return
        stroke.color = Color.argb((190 * k).toInt(), 235, 252, 255)
        for (i in 0 until 12) {
            val yy = groundY - ih * s * (0.15f + 0.75f * ((i * 0.37f) % 1f))
            val xx = x + extraX + iw * s * (0.15f + ((i * 0.53f) % 1f) * 0.5f) - 200f * (a - 0.55f) * 5f * kk
            val len = (140f + (i * 71) % 120) * kk * 1.4f
            stroke.strokeWidth = max(1.5f, (3f + (i % 3) * 2f) * kk * 1.5f)
            g.line(xx, yy, xx - len, yy + (if (i % 2 == 0) 3f else -3f), stroke)
        }
    }

    private fun abs2(v: Float) = if (v < 0f) -v else v

    // 주먹에서 소용돌이 자리로 날아가는 구슬 (꼬리가 길게 끌린다.)
    private val orb = FloatArray(2)
    private fun orbPos(u: Float): FloatArray {
        val ex = summonX()
        val ey = groundY - 20f * kk
        val cx = (fistX + ex) / 2f + 80f * kk
        val cy = min(fistY, ey) - 330f * kk
        val q = 1f - u
        orb[0] = q * q * fistX + 2f * q * u * cx + u * u * ex
        orb[1] = q * q * fistY + 2f * q * u * cy + u * u * ey
        return orb
    }

    private fun drawOrb(g: Gfx, a: Float) {
        if (a !in ORB_START..ORB_END) return
        val prog = clamp((a - ORB_START) / (ORB_END - ORB_START))
        val u = easeI(prog) * 0.9f + 0.1f * prog
        for (i in 9 downTo 0) {
            val p = orbPos(clamp(u - 0.028f * i))
            val r = (36f - i * 3.2f) * kk * 1.4f
            g.glow(p[0], p[1], r * 2f, Color.argb(((0.6f - i * 0.055f) * 255).toInt().coerceIn(0, 255), 80, 205, 255))
            g.glow(p[0], p[1], r, Color.argb(((0.95f - i * 0.09f) * 255).toInt().coerceIn(0, 255), 235, 255, 255))
        }
    }

    // 소용돌이 자리 바닥의 푸른 고리
    private fun drawRing(g: Gfx, a: Float) {
        if (a < 0.95f || a > HIT) return
        val k = easeO((a - 0.95f) / 0.5f)
        val al = k * (1f - clamp((a - (HIT - 0.4f)) / 0.4f))
        if (al <= 0.01f) return
        val cx = summonX()
        val cy = groundY + 6f * kk
        for (j in 0 until 3) {
            val r = (300f - j * 75f) * k * kk
            stroke.color = if (j == 0) Color.argb((190 * al).toInt(), 90, 210, 255) else Color.argb((190 * al).toInt(), 200, 248, 255)
            stroke.strokeWidth = max(1.5f, (14f - j * 3f) * kk)
            g.oval(cx - r, cy - r * 0.17f, cx + r, cy + r * 0.17f, stroke)
        }
    }

    // ───────── 용 ─────────
    // 소용돌이가 커진다 -> 용이 솟구친다 (1~3컷) -> 날개를 펴고 날아간다 (4~6컷) -> 내리꽂혀 물보라가 터진다 (8컷)

    private fun drawDragon(g: Gfx, a: Float) {
        if (a < T_F1 - 0.05f) return
        val by0 = groundY + 16f * kk
        val sx0 = summonX()
        if (a >= T_F1 && a < HIT) {
            // 소용돌이: 점점 커지다가 용이 솟구치면 서서히 가라앉는다.
            val grow = clamp((a - T_F1) / (T_RISE - T_F1))
            val h = fh(0) * lerp(0.3f, 1f, min(1.04f, outBack(grow)))
            val al = clamp((a - T_F1) / 0.15f) * (1f - clamp((a - T_RISE) / 0.22f))
            swirl(g, dragon[0], sx0, by0, h, al, 1f + grow * 1.2f)
        }
        if (a >= T_RISE && a < HIT) {
            // 용: 잔상 8장 (뒤로 갈수록 옅다)
            val m = 8
            for (i in m - 1 downTo 0) {
                val t = a - TRAIL_SPAN * i / m
                if (t < T_RISE) continue
                val w = if (i == 0) 1f else 0.26f * (1f - i.toFloat() / m)
                drawDragonAt(g, t, w)
            }
            // 날아가는 동안 지나온 자리에 물보라(8컷)가 작게 남는다.
            if (a >= T_FLY - 0.05f) {
                val splash = dragon[7]
                for (i in 1..5) {
                    val t = a - 0.026f * i
                    if (t < T_RISE) continue
                    val p = dragonPose(t)
                    val al = 0.5f * (1f - i / 6f)
                    val h = splash.height * SC8 * kk * (0.3f - 0.03f * i)
                    val bw = splash.width.toFloat() / splash.height * h
                    dst.set(p[0] - bw / 2f, p[1] - h / 2f, p[0] + bw / 2f, p[1] + h / 2f)
                    bitmapPaint.alpha = (255 * al).toInt()
                    g.bitmap(splash, null, dst, bitmapPaint)
                }
                // 속도선
                val p = dragonPose(a)
                stroke.color = Color.argb(150, 235, 252, 255)
                for (i in 0 until 9) {
                    val yy = p[1] + ((i * 37) % 90 - 45) * kk * 1.6f
                    val len = (160f + (i * 53) % 140) * kk * 1.4f
                    stroke.strokeWidth = max(1.5f, (3f + (i % 3) * 2f) * kk * 1.5f)
                    g.line(p[0] - 40f * kk - (i % 3) * 20f * kk, yy, p[0] - 40f * kk - len, yy, stroke)
                }
            }
                } else if (a >= HIT) {
            val kb = a - HIT
            val sc = lerp(0.4f, 1f, outBack(kb / 0.25f))
            val al = 1f - clamp((kb - 0.7f) / 0.6f)
            if (al > 0.01f) {
                val bmp = dragon[7]
                val h = bmp.height * SC8 * kk * sc
                val bw = bmp.width.toFloat() / bmp.height * h
                val tx = targetX() - 20f * kk
                dst.set(tx - bw / 2f, groundY + 16f * kk - h * 0.9f, tx + bw / 2f, groundY + 16f * kk + h * 0.1f)
                bitmapPaint.alpha = (255 * al).toInt()
                g.bitmap(bmp, null, dst, bitmapPaint)
            }
        }
    }

    // 시간 t의 용 한 장(과 다음 컷과의 크로스페이드)을 그린다.
    private fun drawDragonAt(g: Gfx, t: Float, weight: Float) {
        val p = dragonPose(t)
        var idx = 0
        for (i in FRAME_T.indices) if (t >= FRAME_T[i]) idx = i
        val nxt = idx + 1
        val frame = idx + 1                        // dragon[1..6]
        var blend = 0f
        if (nxt < FRAME_T.size) blend = clamp((t - (FRAME_T[nxt] - FADE)) / FADE)
        centered(g, dragon[frame], p[0], p[1], fh(frame), weight * (1f - blend * 0.85f), p[3], p[2])
        if (blend > 0f) centered(g, dragon[frame + 1], p[0], p[1], fh(frame + 1), weight * blend, p[3], p[2])
    }

    // 용의 위치(x, y: 그림 가운데), 기울기(라디안), 크기. 솟구칠 때는 제자리에서 올라가고, 날 때는 곡선을 그린다.
    private val pose = FloatArray(4)
    private fun dragonPose(t: Float): FloatArray {
        val sx0 = summonX()
        val baseY = groundY + 16f * kk
        val riseFrom = baseY - fh(1) * 0.5f
        val riseTo = baseY - fh(3) * 0.5f - 130f * kk
        if (t < T_FLY) {
            val u = ease(clamp((t - T_RISE) / (T_FLY - T_RISE)))
            pose[0] = sx0 + sin(u * PI.toFloat()) * 8f * kk
            pose[1] = lerp(riseFrom, riseTo, u)
            pose[2] = -0.22f * u
            pose[3] = lerp(0.72f, 1.1f, u)
            return pose
        }
        val u = clamp((t - T_FLY) / (HIT - T_FLY))
        val p = u.pow(1.3f)
        val p0x = sx0
        val p0y = riseTo
        val p2x = targetX()
        val p2y = groundY - 100f * kk
        val p1x = p0x + (p2x - p0x) * 0.4f
        val p1y = min(p0y, p2y) - 150f * kk
        val q = 1f - p
        pose[0] = q * q * p0x + 2f * q * p * p1x + p * p * p2x
        pose[1] = q * q * p0y + 2f * q * p * p1y + p * p * p2y
        val dx = 2f * q * (p1x - p0x) + 2f * p * (p2x - p1x)
        val dy = 2f * q * (p1y - p0y) + 2f * p * (p2y - p1y)
        pose[2] = lerp(-0.22f, atan2(dy, dx) * 0.85f, clamp(u * 3f))
        pose[3] = 1.1f + 0.14f * sin(PI.toFloat() * u)
        return pose
    }

    // 소용돌이 그림: 위로 갈수록 크게 일렁인다.
    private fun swirl(g: Gfx, bmp: Bitmap, cx: Float, by: Float, h: Float, al: Float, amp: Float) {
        if (al <= 0.01f) return
        val w = bmp.width * h / bmp.height
        val n = 48
        val sh = bmp.height.toFloat() / n
        val dh = h / n
        bitmapPaint.alpha = (255 * min(1f, al)).toInt()
        for (i in 0 until n) {
            val u = i.toFloat() / n
            val off = amp * sin(clock * 11f - u * 7f) * (0.25f + 0.75f * (1f - u)) * w * 0.03f
            src.set(0, (i * sh).toInt(), bmp.width, min(bmp.height, ((i + 1) * sh + 1.5f).toInt()))
            dst.set(cx - w / 2f + off, by - h + i * dh, cx + w / 2f + off, by - h + (i + 1) * dh + 1.5f)
            g.bitmap(bmp, src, dst, bitmapPaint)
        }
    }

    // 그림의 가운데를 (cx, cy)에 두고 sc배로 그린다.
    private fun centered(g: Gfx, bmp: Bitmap, cx: Float, cy: Float, h: Float, al: Float, sc: Float, rot: Float) {
        if (al <= 0.01f) return
        val w = bmp.width * h / bmp.height
        g.save()
        g.translate(cx, cy)
        g.rotate(rot * 180f / PI.toFloat(), 0f, 0f)
        g.scale(sc, sc)
        dst.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
        bitmapPaint.alpha = (255 * min(1f, al)).toInt()
        g.bitmap(bmp, null, dst, bitmapPaint)
        g.restore()
    }

    private fun fh(k: Int) = dragon[k].height * SC * kk

    private class Key(val t: Float, val v: FloatArray?)

    companion object {
        const val ATTACK_SECONDS = 3.1f             // 공격 한 번에 걸리는 시간
        private const val ATK = 3.1f
        private const val HIT = 1.95f               // 용이 부딪히는 순간
        private const val DEMO_S = 0.95f            // 데모에서 인어를 그린 배율
        private const val K = DEMO_S / 0.62f        // 데모의 몸 움직임 배율
        private const val FLOAT = 80f               // 바닥에서 떠 있는 높이 (데모 픽셀)
        private const val SLICES = 90
        private const val SC = 2.25f                // 데모에서 용 그림을 그린 배율
        private const val SC8 = 2.2f
        private const val SUMMON_DX = 880f          // 인어에서 소용돌이까지 최대 거리 (데모 픽셀)
        private const val FIST_X = 445f             // 그림 속 주먹 / 앞쪽 점 (그림 픽셀)
        private const val FIST_Y = 95f
        private const val FRONT_X = 110f
        private const val FRONT_Y = 170f

        private const val GATHER_START = 0.35f
        private const val GATHER_END = 0.95f
        private const val ORB_START = 1.04f
        private const val ORB_END = 1.34f
        private const val T_F1 = 1.30f              // 소용돌이가 솟기 시작
        private const val T_RISE = 1.55f            // 용이 솟구치기 시작
        private const val T_FLY = 1.74f             // 날개를 펴고 날아가기 시작
        private const val TRAIL_SPAN = 0.07f         // 잔상이 이어지는 시간
        private const val FADE = 0.05f              // 용 그림 사이를 잇는 시간
        // 용 그림 1~6컷이 시작하는 시간 (솟구침 1~3, 비행 4~6)
        private val FRAME_T = floatArrayOf(1.55f, 1.61f, 1.68f, 1.74f, 1.80f, 1.87f)

        // 몸 움직임 키프레임: x, y, rot, wave, glow, flash, sc (null = 둥실 뜬 기본 자세)
        private val KEYS = listOf(
            Key(0.00f, null),
            Key(0.35f, floatArrayOf(-25f, -12f, -8f, 1.8f, 0.5f, 0f, 1.0f)),
            Key(0.95f, floatArrayOf(-55f, -30f, -15f, 2.4f, 1f, 0f, 0.955f)),
            Key(1.08f, floatArrayOf(68f, 10f, 10f, 1.2f, 0.25f, 1f, 1.07f)),
            Key(1.45f, floatArrayOf(52f, 5f, 6f, 1.5f, 0f, 0.1f, 0.99f)),
            Key(1.95f, floatArrayOf(46f, 3f, 4f, 1.3f, 0f, 0f, 1.0f)),
            Key(3.10f, null)
        )

        private val TWO_PI = (2.0 * PI).toFloat()
        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
        private fun clamp(x: Float) = min(1f, max(0f, x))
        private fun ease(t: Float): Float { val c = clamp(t); return c * c * (3f - 2f * c) }
        private fun easeO(t: Float): Float { val c = 1f - clamp(t); return 1f - c * c * c }
        private fun easeI(t: Float): Float { val c = clamp(t); return c * c }
        private fun outBack(t: Float): Float {
            val c = clamp(t)
            val k = 1.7f
            return 1f + (k + 1f) * (c - 1f).pow(3) + k * (c - 1f).pow(2)
        }
    }
}
