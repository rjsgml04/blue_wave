package mobile.example.bluewave.game.component

import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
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
            Currency.BOTTLE -> image(g, R.drawable.interface_currency_bottle, cx, cy, r)
            Currency.SHARD -> image(g, R.drawable.interface_currency_shard, cx, cy, r)
        }
    }

    // 그림 재화: 가장 긴 변이 지름(2r)이 되게 가운데에 그린다.
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val imgRect = RectF()

    fun image(g: Gfx, @androidx.annotation.DrawableRes id: Int, cx: Float, cy: Float, r: Float) {
        val bmp = Assets.bitmap(id)
        val s = r * 2f / maxOf(bmp.width, bmp.height)
        imgRect.set(cx - bmp.width * s / 2f, cy - bmp.height * s / 2f, cx + bmp.width * s / 2f, cy + bmp.height * s / 2f)
        g.bitmap(bmp, null, imgRect, imgPaint)
    }

    // 진주: 조개 속 진주 그림
    private fun drawPearl(g: Gfx, cx: Float, cy: Float, r: Float) = image(g, R.drawable.interface_currency_pearl, cx, cy, r * 1.15f)

    // (예전 코드 그림) 은은한 빛 + 흰 구슬 + 하이라이트
    @Suppress("unused")
    private fun drawPearlPlain(g: Gfx, cx: Float, cy: Float, r: Float) {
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
    private val tipBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tipText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 30f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val tri = FloatArray(6)
    private var tipIndex = -1     // 말풍선을 보여 줄 재화 (없으면 -1)
    private var tipUntil = 0L

    // 재화 칸을 누르면 이름 말풍선을 잠깐 보여 준다.
    fun onTouch(action: Int, x: Float, y: Float) {
        if (action != android.view.MotionEvent.ACTION_DOWN) return
        for (i in currencies.indices) {
            val l = left + i * (PILL_W + GAP)
            if (x >= l && x <= l + PILL_W && y >= top && y <= top + PILL_H) {
                tipIndex = i
                tipUntil = System.currentTimeMillis() + TIP_MS
                return
            }
        }
    }

    private fun drawTip(g: Gfx) {
        val left = tipUntil - System.currentTimeMillis()
        if (tipIndex < 0 || left <= 0L) return
        val c = currencies[tipIndex]
        val a = minOf(1f, left / 300f)   // 마지막 0.3초 동안 사라진다.
        val w = maxOf(150f, tipText.measureText(c.label) + 48f)
        val cx = this.left + tipIndex * (PILL_W + GAP) + PILL_W / 2f
        val y0 = top + PILL_H + 14f
        tipBg.color = Color.argb((235 * a).toInt(), 250, 244, 225)
        rect.set(cx - w / 2f, y0, cx + w / 2f, y0 + 52f)
        g.roundRect(rect, 20f, tipBg)
        tri[0] = cx - 10f; tri[1] = y0 + 1f
        tri[2] = cx + 10f; tri[3] = y0 + 1f
        tri[4] = cx; tri[5] = y0 - 12f
        g.polygon(tri, 3, tipBg)
        tipText.color = Color.argb((255 * a).toInt(), 60, 36, 16)
        val fm = tipText.fontMetrics
        g.text(c.label, cx, rect.centerY() - (fm.ascent + fm.descent) / 2f, tipText)
    }

    fun draw(g: Gfx) {
        drawPills(g)
        drawTip(g)
    }

    private fun drawPills(g: Gfx) {
        for ((i, c) in currencies.withIndex()) {
            val l = left + i * (PILL_W + GAP)
            rect.set(l, top, l + PILL_W, top + PILL_H)
            g.roundRect(rect, PILL_H / 2f, bgPaint)
            g.roundRect(rect, PILL_H / 2f, borderPaint)
            CurrencyIcon.draw(g, c, l + PILL_H / 2f, rect.centerY(), PILL_H * 0.3f)
            val fm = textPaint.fontMetrics
            g.text(if (c == Currency.SHARD) "${PlayerData.amount(c)}/${PlayerData.SHARDS_PER_BOTTLE}" else PlayerData.amount(c).toString(), rect.right - 24f, rect.centerY() - (fm.ascent + fm.descent) / 2f, textPaint, shadow = true)
        }
    }

    companion object {
        const val PILL_W = 220f
        const val PILL_H = 64f
        const val GAP = 14f
        const val TIP_MS = 1800L

        fun widthFor(count: Int) = count * PILL_W + (count - 1) * GAP
    }
}
