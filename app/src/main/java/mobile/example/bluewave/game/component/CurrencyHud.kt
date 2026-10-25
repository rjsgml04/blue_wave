package mobile.example.bluewave.game.component

import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.PlayerData

// 재화 아이콘. 그림 없이 코드로 그린다. (cx, cy = 가운데, r = 반지름)
object CurrencyIcon {
    private val addMode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun draw(g: Gfx, c: Currency, cx: Float, cy: Float, r: Float) {
        when (c) {
            Currency.PEARL -> drawPearl(g, cx, cy, r)
            Currency.CORAL -> drawCoral(g, cx, cy, r)
        }
    }

    // 진주: 은은한 빛 + 흰 구슬 + 하이라이트
    private fun drawPearl(g: Gfx, cx: Float, cy: Float, r: Float) {
        g.glow(cx, cy, r * 1.6f, Color.argb(90, 150, 230, 255))
        fill.xfermode = null
        fill.color = Color.rgb(226, 238, 252)
        g.circle(cx, cy, r, fill)
        fill.color = Color.rgb(250, 252, 255)
        g.circle(cx - r * 0.12f, cy - r * 0.12f, r * 0.78f, fill)
        fill.color = Color.WHITE
        g.circle(cx - r * 0.35f, cy - r * 0.38f, r * 0.2f, fill)
    }

    // 산호: 줄기 하나에서 가지가 뻗는 모양
    private fun drawCoral(g: Gfx, cx: Float, cy: Float, r: Float) {
        line.color = Color.rgb(255, 118, 108)
        line.strokeWidth = r * 0.34f
        val bottom = cy + r * 0.9f
        g.line(cx, bottom, cx, cy - r * 0.2f, line)                              // 줄기
        g.line(cx, cy + r * 0.35f, cx - r * 0.75f, cy - r * 0.55f, line)         // 왼쪽 가지
        g.line(cx, cy + r * 0.05f, cx + r * 0.75f, cy - r * 0.8f, line)          // 오른쪽 가지
        g.line(cx, cy - r * 0.2f, cx - r * 0.1f, cy - r * 0.95f, line)           // 위 가지
        line.color = Color.rgb(255, 186, 170)
        line.strokeWidth = r * 0.12f
        g.line(cx - r * 0.1f, bottom - r * 0.1f, cx - r * 0.1f, cy - r * 0.1f, line)   // 하이라이트
    }
}

// 화면 모서리에 놓는 재화 표시줄. 재화마다 둥근 칸 하나(아이콘 + 보유량)를 왼쪽부터 늘어놓는다.
class CurrencyHud(
    private val currencies: List<Currency>,
    private val left: Float,
    private val top: Float
) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 30, 60) }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.argb(170, 190, 235, 255)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 38f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.DEFAULT_BOLD
    }
    private val rect = RectF()

    fun draw(g: Gfx) {
        for ((i, c) in currencies.withIndex()) {
            val l = left + i * (PILL_W + GAP)
            rect.set(l, top, l + PILL_W, top + PILL_H)
            g.roundRect(rect, PILL_H / 2f, bgPaint)
            g.roundRect(rect, PILL_H / 2f, borderPaint)
            CurrencyIcon.draw(g, c, l + PILL_H / 2f, rect.centerY(), PILL_H * 0.3f)
            val fm = textPaint.fontMetrics
            g.text(PlayerData.amount(c).toString(), rect.right - 24f, rect.centerY() - (fm.ascent + fm.descent) / 2f, textPaint, shadow = true)
        }
    }

    companion object {
        const val PILL_W = 220f
        const val PILL_H = 64f
        const val GAP = 14f

        fun widthFor(count: Int) = count * PILL_W + (count - 1) * GAP
    }
}
