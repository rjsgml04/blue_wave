package mobile.example.bluewave.game.component

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// 전투 결과 화면의 기여도 그래프. 지표 3개를 탭으로 바꿔 보고, 가로 막대를 값 순으로 보여 준다.
//   딜량: 적(요새 포함)에게 준 피해 / 정화량: 처치한 적 수 / 보호량: 대신 맞은 피해
// 막대 길이는 1등 대비 비율이고, 숫자는 막대 끝에 붙는다. 맨 위에는 선택한 지표의 MVP 한 줄을 보여 준다.
// 졌을 때는 아래에 원인 힌트 한 줄을 더 보여 준다.

enum class GraphMetric(val label: String) {
    DAMAGE("딜량"), PURIFY("정화량"), GUARD("보호량")
}

// 수호자 한 종류의 이번 판 기록 (같은 수호자를 여러 번 소환했으면 합친 값)
class ContributionEntry(
    val name: String,
    @param:DrawableRes val portrait: Int,
    val damage: Int,
    val purify: Int,
    val guard: Int
) {
    fun value(m: GraphMetric) = when (m) {
        GraphMetric.DAMAGE -> damage
        GraphMetric.PURIFY -> purify
        GraphMetric.GUARD -> guard
    }
}

class ContributionGraph(
    private val entries: List<ContributionEntry>,
    private val hint: String?,        // 졌을 때만 있다.
    area: RectF                       // 카드가 들어갈 수 있는 영역. 높이는 막대 수에 맞춰 줄이고 세로 가운데에 둔다.
) {
    private val rect = RectF()
    private val tabOff = listOf(R.drawable.interface_graph_tab_damage, R.drawable.interface_graph_tab_purify, R.drawable.interface_graph_tab_guard)
        .map { Assets.bitmap(it) }
    private val tabOn = listOf(R.drawable.interface_graph_tab_damage_on, R.drawable.interface_graph_tab_purify_on, R.drawable.interface_graph_tab_guard_on)
        .map { Assets.bitmap(it) }
    private val barFrame = Assets.bitmap(R.drawable.interface_graph_bar)
    private val mvpBadge = Assets.bitmap(R.drawable.interface_graph_mvp)

    private var selected = 0
    private var anim = 0f          // 막대가 자라는 연출 (0 -> 1)
    private var time = 0f

    // 선택한 지표로 정렬한 순서 (값이 큰 순, 같으면 이름 순)
    private var order: List<ContributionEntry> = emptyList()

    private val tabRects = List(3) { RectF() }
    private val tabAreas = List(3) { i -> PressArea { x, y -> tabRects[i].contains(x, y) } }

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val dst = RectF()
    private val src = Rect()
    private val inner = RectF()

    init {
        select(0)
        // 필요한 높이: 탭 + MVP 줄 + 막대 n개 + (힌트) + 여백. 영역보다 크면 영역에 맞추고 막대를 줄인다.
        val tabH = TAB_W * tabOff[0].height / tabOff[0].width
        val rows = max(1, entries.size)
        val need = 16f + tabH + 12f + MVP_H + 14f + rows * MAX_ROW_H * 0.94f + (if (hint != null) HINT_H + 30f else 22f)
        val h = min(area.height(), need)
        rect.set(area.left, area.centerY() - h / 2f, area.right, area.centerY() + h / 2f)
        layoutTabs()
    }

    private fun select(i: Int) {
        selected = i
        val m = GraphMetric.entries[i]
        order = entries.sortedWith(compareByDescending<ContributionEntry> { it.value(m) }.thenBy { it.name })
        anim = 0f
    }

    // 탭 세 개를 위쪽에 가운데 정렬로 늘어놓는다.
    private fun layoutTabs() {
        val w = TAB_W
        val gap = 14f
        val total = w * 3 + gap * 2
        val left = rect.centerX() - total / 2f
        for (i in 0 until 3) {
            val h = w * tabOff[i].height / tabOff[i].width
            val l = left + i * (w + gap)
            tabRects[i].set(l, rect.top + 16f, l + w, rect.top + 16f + h)
        }
    }

    fun update(dt: Float) {
        time += dt
        anim = min(1f, anim + dt / GROW_SECONDS)
    }

    fun onTouch(action: Int, x: Float, y: Float) {
        for (i in 0 until 3) {
            if (tabAreas[i].onTouch(action, x, y) && i != selected) select(i)
        }
    }

    fun draw(g: Gfx) {
        // 바탕 카드
        panelPaint.style = Paint.Style.FILL
        panelPaint.color = Color.argb(225, 10, 38, 70)
        g.roundRect(rect, 28f, panelPaint)
        panelPaint.style = Paint.Style.STROKE
        panelPaint.strokeWidth = 4f
        panelPaint.color = Color.argb(220, 140, 215, 245)
        g.roundRect(rect, 28f, panelPaint)

        drawTabs(g)
        val tabsBottom = tabRects.maxOf { it.bottom }
        val stripTop = tabsBottom + 12f
        drawMvp(g, stripTop)
        drawBars(g, stripTop + MVP_H + 14f)
        if (hint != null) drawHint(g)
    }

    private fun drawTabs(g: Gfx) {
        for (i in 0 until 3) {
            val on = i == selected
            val bmp = if (on) tabOn[i] else tabOff[i]
            val r = tabRects[i]
            // 선택한 탭은 그림이 더 커서(빛 번짐 포함) 가운데를 맞춰 조금 크게 그린다.
            val scale = (if (on) 1.12f else 1f) * r.width() / tabOff[i].width
            val w = bmp.width * scale
            val h = bmp.height * scale
            dst.set(r.centerX() - w / 2f, r.centerY() - h / 2f, r.centerX() + w / 2f, r.centerY() + h / 2f)
            bitmapPaint.alpha = if (tabAreas[i].pressed) 190 else 255
            g.bitmap(bmp, null, dst, bitmapPaint)
            bitmapPaint.alpha = 255
            // 탭 이름
            text.textAlign = Paint.Align.CENTER
            text.textSize = 24f
            text.color = if (on) Color.WHITE else Color.argb(220, 205, 228, 242)
            val fm = text.fontMetrics
            g.text(GraphMetric.entries[i].label, r.left + r.width() * 0.71f, r.centerY() - (fm.ascent + fm.descent) / 2f, text, shadow = true)
        }
    }

    // "이번 판 딜량 MVP: ○○" 한 줄 + 왕관 배지
    private fun drawMvp(g: Gfx, top: Float) {
        val m = GraphMetric.entries[selected]
        val strip = RectF(rect.left + PAD, top, rect.right - PAD, top + MVP_H)
        fill.style = Paint.Style.FILL
        fill.color = Color.argb(150, 0, 20, 45)
        g.roundRect(strip, MVP_H / 2f, fill)
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = 2.5f
        fill.color = Color.argb(200, 255, 215, 110)
        g.roundRect(strip, MVP_H / 2f, fill)
        fill.style = Paint.Style.FILL

        val best = order.firstOrNull()
        val hasMvp = best != null && best.value(m) > 0
        val bh = MVP_H + 18f
        val bw = bh * mvpBadge.width / mvpBadge.height
        val bob = if (hasMvp) sin(time * 3f) * 2f else 0f
        dst.set(strip.left + 8f, strip.centerY() - bh / 2f + bob, strip.left + 8f + bw, strip.centerY() + bh / 2f + bob)
        bitmapPaint.alpha = if (hasMvp) 255 else 110
        g.bitmap(mvpBadge, null, dst, bitmapPaint)
        bitmapPaint.alpha = 255

        text.textAlign = Paint.Align.LEFT
        text.textSize = 32f
        val label = if (hasMvp) "이번 판 ${m.label} MVP  ${best!!.name}" else "이번 판 ${m.label} 기록이 없어요"
        text.color = if (hasMvp) Color.rgb(255, 228, 140) else Color.argb(200, 210, 225, 235)
        val fm = text.fontMetrics
        g.text(label, strip.left + 8f + bw + 14f, strip.centerY() - (fm.ascent + fm.descent) / 2f, text, shadow = true)
    }

    // 막대 목록: [이름] [초상화 칸 + 막대]. 막대 틀 그림은 양 끝은 고정하고 가운데만 늘린다.
    private fun drawBars(g: Gfx, top: Float) {
        val bottom = rect.bottom - (if (hint != null) HINT_H + 30f else 22f)
        if (order.isEmpty()) {
            text.textAlign = Paint.Align.CENTER
            text.textSize = 34f
            text.color = Color.argb(210, 210, 225, 235)
            g.text("소환한 수호자가 없어요", rect.centerX(), (top + bottom) / 2f, text, shadow = true)
            return
        }
        val m = GraphMetric.entries[selected]
        val n = order.size
        val step = min(MAX_ROW_H * 0.94f, (bottom - top) / n)
        val rowH = step / 0.94f
        val s = rowH / barFrame.height
        val maxV = order.first().value(m)

        val nameL = rect.left + PAD
        val barL = nameL + NAME_W
        val barR = rect.right - PAD

        for ((i, e) in order.withIndex()) {
            val rowT = top + i * step
            val v = e.value(m)

            // 이름 (왼쪽 칸에 들어가게 줄인다.)
            text.textAlign = Paint.Align.LEFT
            text.textSize = 26f
            while (text.measureText(e.name) > NAME_W - 8f && text.textSize > 14f) text.textSize -= 1f
            text.color = if (i == 0 && v > 0) Color.rgb(255, 228, 140) else Color.WHITE
            val fm = text.fontMetrics
            g.text(e.name, nameL, rowT + rowH / 2f - (fm.ascent + fm.descent) / 2f, text, shadow = true)

            // 막대 틀: 왼쪽 끝(초상화 칸 포함) / 가운데(늘임) / 오른쪽 끝
            val capL = LEFT_CAP * s
            val capR = RIGHT_CAP * s
            drawSlice(g, 0, 0, LEFT_CAP, barFrame.height, barL, rowT, barL + capL, rowT + rowH)
            drawSlice(g, LEFT_CAP, 0, barFrame.width - RIGHT_CAP, barFrame.height, barL + capL, rowT, barR - capR, rowT + rowH)
            drawSlice(g, barFrame.width - RIGHT_CAP, 0, barFrame.width, barFrame.height, barR - capR, rowT, barR, rowT + rowH)

            // 안쪽(물색) 영역과 초상화 칸
            val innerL = barL + INNER_L * s
            val innerR = barR - (barFrame.width - INNER_R) * s
            val innerT = rowT + INNER_T * s
            val innerB = rowT + INNER_B * s
            val slotL = barL + SLOT_L * s
            val slotR = barL + SLOT_R * s

            // 초상화
            val p = Assets.bitmap(e.portrait)
            val side = min(slotR - slotL, innerB - innerT) - 2f
            val cx = (slotL + slotR) / 2f
            val cy = (innerT + innerB) / 2f
            dst.set(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
            g.bitmap(p, null, dst, bitmapPaint)

            // 막대 (1등 대비 비율, 1등은 금색). 순서대로 살짝 늦게 자란다.
            val grow = easeOut(((anim * (1f + 0.04f * n) - 0.04f * i) / 1f).coerceIn(0f, 1f))
            val full = innerR - innerL
            val w = if (v > 0 && maxV > 0) max(10f, full * (v.toFloat() / maxV) * grow) else 0f
            inner.set(innerL, innerT + 1.5f, innerL + w, innerB - 1.5f)
            if (w > 0f) {
                fill.style = Paint.Style.FILL
                fill.color = if (i == 0) Color.rgb(255, 196, 70) else Color.rgb(70, 195, 235)
                g.roundRect(inner, (inner.height()) / 2f, fill)
                fill.color = if (i == 0) Color.argb(120, 255, 245, 190) else Color.argb(110, 230, 252, 255)
                g.roundRect(inner.left + 3f, inner.top + 2f, inner.right - 3f, inner.top + inner.height() * 0.45f, inner.height() * 0.2f, fill)
            }

            // 숫자: 막대 끝에 붙인다. 자리가 모자라면 막대 안쪽 끝에 맞춘다.
            val label = "%,d".format(v)
            text.textAlign = Paint.Align.LEFT
            text.textSize = min(30f, (innerB - innerT) * 0.78f)
            text.color = Color.WHITE
            val tw = text.measureText(label)
            val tfm = text.fontMetrics
            val ty = (innerT + innerB) / 2f - (tfm.ascent + tfm.descent) / 2f
            val endX = innerL + w
            if (endX + 10f + tw <= innerR) {
                g.text(label, endX + 10f, ty, text, shadow = true)
            } else {
                text.textAlign = Paint.Align.RIGHT
                text.color = if (i == 0) Color.rgb(60, 40, 0) else Color.rgb(6, 40, 70)
                g.text(label, endX - 12f, ty, text)
            }
        }
    }

    // 막대 틀 그림의 (l, t, r, b) 부분을 (dl, dt, dr, db) 자리에 그린다.
    private fun drawSlice(g: Gfx, l: Int, t: Int, r: Int, b: Int, dl: Float, dt: Float, dr: Float, db: Float) {
        src.set(l, t, r, b)
        dst.set(dl, dt, dr, db)
        g.bitmap(barFrame, src, dst, bitmapPaint)
    }

    // 졌을 때 원인 힌트 한 줄
    private fun drawHint(g: Gfx) {
        val strip = RectF(rect.left + PAD, rect.bottom - HINT_H - 18f, rect.right - PAD, rect.bottom - 18f)
        fill.style = Paint.Style.FILL
        fill.color = Color.argb(170, 60, 24, 10)
        g.roundRect(strip, HINT_H / 2f, fill)
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = 2.5f
        fill.color = Color.argb(220, 255, 170, 90)
        g.roundRect(strip, HINT_H / 2f, fill)
        fill.style = Paint.Style.FILL
        text.textAlign = Paint.Align.CENTER
        text.textSize = 28f
        val msg = "힌트  $hint"
        while (text.measureText(msg) > strip.width() - 30f && text.textSize > 14f) text.textSize -= 1f
        text.color = Color.rgb(255, 214, 150)
        val fm = text.fontMetrics
        g.text(msg, strip.centerX(), strip.centerY() - (fm.ascent + fm.descent) / 2f, text, shadow = true)
    }

    private fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t)

    private companion object {
        const val PAD = 30f
        const val TAB_W = 236f
        const val MVP_H = 54f
        const val HINT_H = 54f
        const val MAX_ROW_H = 70f
        const val NAME_W = 170f
        const val GROW_SECONDS = 0.6f

        // 막대 틀 그림(755x235) 안의 위치 (그림 픽셀)
        const val LEFT_CAP = 196        // 왼쪽 끝 (초상화 칸까지)
        const val RIGHT_CAP = 65        // 오른쪽 끝
        const val SLOT_L = 67f          // 초상화 칸
        const val SLOT_R = 181f
        const val INNER_L = 200f        // 막대가 차는 물색 영역
        const val INNER_R = 683f
        const val INNER_T = 59f
        const val INNER_B = 189f
    }
}
