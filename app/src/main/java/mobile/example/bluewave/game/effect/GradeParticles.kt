package mobile.example.bluewave.game.effect

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import mobile.example.bluewave.game.data.Grade

// 등급별 파티클. 선택한 등급에 따라 모양과 색, 양이 달라진다.
//   기본: 작고 옅은 알갱이가 천천히 올라감
//   희귀: 푸른 물방울이 올라가고, 바닥에서 물결이 퍼짐
//   영웅: 보라색 별빛이 제자리에서 반짝임
//   전설: 금빛 불꽃이 빠르게 올라가고, 별빛과 빛줄기가 더해짐
// areas 안에서만 생기고 그려진다. burst는 영역 밖(탭 등)에서도 터진다.
class GradeParticles(private val areas: List<RectF>) {

    private enum class Kind { DOT, STAR, RING }

    // area가 -1이면 영역 제한 없이 그린다. (burst)
    private class P(var x: Float, var y: Float, val vx: Float, val vy: Float, val life: Float,
                    val size: Float, val kind: Kind, val color: Int, val area: Int) {
        var age = 0f
    }

    private val list = ArrayList<P>()
    private val rnd = Random(5)
    private var grade = Grade.BASIC
    private var spawnAcc = 0f   // 아직 만들지 못한 파티클 수(소수). 1이 넘을 때마다 하나 생성
    private var time = 0f

    private val addMode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = addMode }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = addMode
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val starPath = Path()
    private val rayPath = Path()

    fun setGrade(g: Grade) {
        grade = g
    }

    // 초당 생성 수
    private fun rate() = when (grade) {
        Grade.BASIC -> 7f
        Grade.RARE -> 10f
        Grade.HERO -> 12f
        Grade.LEGEND -> 22f
    }

    fun update(dt: Float) {
        time += dt
        spawnAcc += rate() * dt
        while (spawnAcc >= 1f) {
            spawnAcc -= 1f
            if (list.size < MAX_PARTICLES) spawn()
        }
        val iter = list.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.age += dt
            if (p.age >= p.life) {
                iter.remove()
                continue
            }
            p.x += p.vx * dt
            p.y += p.vy * dt
        }
    }

    // 영역은 넓이에 비례해 골라서 생성
    private fun spawn() {
        var pick = rnd.nextFloat() * areas.sumOf { (it.width() * it.height()).toDouble() }.toFloat()
        var idx = 0
        for ((i, a) in areas.withIndex()) {
            pick -= a.width() * a.height()
            if (pick <= 0f) { idx = i; break }
            idx = i
        }
        val a = areas[idx]
        val x = a.left + rnd.nextFloat() * a.width()
        val color = grade.color
        when (grade) {
            Grade.BASIC -> list.add(
                P(x, a.bottom - rnd.nextFloat() * a.height() * 0.3f, (rnd.nextFloat() - 0.5f) * 10f,
                    -(20f + rnd.nextFloat() * 15f), 4f + rnd.nextFloat() * 2f, 2f + rnd.nextFloat() * 2f,
                    Kind.DOT, color, idx)
            )
            Grade.RARE -> if (rnd.nextFloat() < 0.7f) {
                list.add(
                    P(x, a.bottom - rnd.nextFloat() * a.height() * 0.3f, (rnd.nextFloat() - 0.5f) * 12f,
                        -(30f + rnd.nextFloat() * 20f), 3f + rnd.nextFloat() * 2f, 3f + rnd.nextFloat() * 2f,
                        Kind.DOT, color, idx)
                )
            } else {
                list.add(  // 아래쪽에서 퍼지는 물결
                    P(x, a.top + a.height() * (0.6f + 0.35f * rnd.nextFloat()), 0f, 0f, 1.6f,
                        28f + rnd.nextFloat() * 18f, Kind.RING, color, idx)
                )
            }
            Grade.HERO -> list.add(
                P(x, a.top + rnd.nextFloat() * a.height(), (rnd.nextFloat() - 0.5f) * 12f,
                    -(5f + rnd.nextFloat() * 7f), 1.4f + rnd.nextFloat(), 7f + rnd.nextFloat() * 7f,
                    Kind.STAR, color, idx)
            )
            Grade.LEGEND -> if (rnd.nextFloat() < 0.6f) {
                list.add(
                    P(x, a.bottom - rnd.nextFloat() * a.height() * 0.3f, (rnd.nextFloat() - 0.5f) * 20f,
                        -(50f + rnd.nextFloat() * 40f), 2.5f + rnd.nextFloat() * 1.5f, 3f + rnd.nextFloat() * 2f,
                        Kind.DOT, color, idx)
                )
            } else {
                list.add(
                    P(x, a.top + rnd.nextFloat() * a.height(), (rnd.nextFloat() - 0.5f) * 14f,
                        -(8f + rnd.nextFloat() * 10f), 1f + rnd.nextFloat(), 8f + rnd.nextFloat() * 8f,
                        Kind.STAR, color, idx)
                )
            }
        }
    }

    // 한 점에서 사방으로 터뜨린다. (등급 탭을 눌렀을 때)
    fun burst(x: Float, y: Float, g: Grade) {
        val star = g == Grade.HERO || g == Grade.LEGEND
        repeat(BURST_COUNT) {
            val angle = rnd.nextFloat() * 2f * PI.toFloat()
            val speed = 70f + rnd.nextFloat() * 130f
            list.add(
                P(x, y, cos(angle) * speed, sin(angle) * speed, 0.7f + rnd.nextFloat() * 0.4f,
                    if (star) 7f + rnd.nextFloat() * 6f else 3f + rnd.nextFloat() * 3f,
                    if (star) Kind.STAR else Kind.DOT, g.color, -1)
            )
        }
    }

    fun draw(canvas: Canvas) {
        for ((i, a) in areas.withIndex()) {
            canvas.save()
            canvas.clipRect(a)
            if (grade == Grade.LEGEND) drawRays(canvas, a)
            for (p in list) if (p.area == i) drawParticle(canvas, p)
            canvas.restore()
        }
        for (p in list) if (p.area == -1) drawParticle(canvas, p)
    }

    private fun drawParticle(canvas: Canvas, p: P) {
        val t = p.age / p.life
        val env = sin(t * PI.toFloat())   // 나타났다 사라지는 정도 (0 -> 1 -> 0)
        when (p.kind) {
            Kind.DOT -> {
                paint.color = p.color
                paint.alpha = (200 * env).toInt()
                canvas.drawCircle(p.x, p.y, p.size * (0.7f + 0.3f * env), paint)
            }
            Kind.STAR -> {
                val r = p.size * (0.4f + 0.6f * env)
                paint.color = p.color
                paint.alpha = (230 * env).toInt()
                starPath.reset()
                for (k in 0 until 8) {   // 바깥 꼭짓점과 안쪽 꼭짓점이 번갈아 있는 네 갈래 별
                    val ang = k * (PI.toFloat() / 4f)
                    val rr = if (k % 2 == 0) r else r * 0.28f
                    val px = p.x + cos(ang) * rr
                    val py = p.y + sin(ang) * rr
                    if (k == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
                }
                starPath.close()
                canvas.drawPath(starPath, paint)
                paint.alpha = (70 * env).toInt()
                canvas.drawCircle(p.x, p.y, r * 0.9f, paint)   // 은은한 번짐
            }
            Kind.RING -> {
                ringPaint.color = p.color
                ringPaint.alpha = (170 * (1f - t)).toInt()
                canvas.drawCircle(p.x, p.y, p.size * t, ringPaint)
            }
        }
    }

    // 전설: 위에서 내려오는 금빛 빛줄기 세 개
    private fun drawRays(canvas: Canvas, a: RectF) {
        for (i in 0 until 3) {
            val cx = a.left + a.width() * (0.2f + 0.3f * i) + sin(time * 0.4f + i * 2f) * 25f
            val alpha = 0.05f + 0.04f * (0.5f + 0.5f * sin(time * 0.8f + i * 1.7f))
            paint.color = Grade.LEGEND.color
            paint.alpha = (alpha * 255).toInt()
            rayPath.reset()
            rayPath.moveTo(cx - 14f, a.top)
            rayPath.lineTo(cx + 14f, a.top)
            rayPath.lineTo(cx + 70f, a.bottom)
            rayPath.lineTo(cx - 70f, a.bottom)
            rayPath.close()
            canvas.drawPath(rayPath, paint)
        }
    }

    private companion object {
        const val MAX_PARTICLES = 220
        const val BURST_COUNT = 18
    }
}
