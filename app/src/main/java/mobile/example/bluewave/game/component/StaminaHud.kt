package mobile.example.bluewave.game.component

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.data.PlayerData
import kotlin.math.PI
import kotlin.math.sin

// 화면 위에 놓는 행동력 표시. 등불 아이콘 + "현재 / 최대" + 다음 한 칸이 차는 게이지와 남은 시간.
// 가득 차 있으면 게이지가 가득 차고 등불이 은은하게 일렁인다. 모자라면 숫자가 붉다. (칸 하나의 크기는 CurrencyHud와 같은 높이)
class StaminaHud(
    private val left: Float,
    private val top: Float
) {
    private val icon = Assets.bitmap(R.drawable.interface_icon_stamina)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 0, 30, 60) }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.argb(170, 255, 214, 140)
    }
    private val barBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(130, 0, 0, 0) }
    private val barFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = 36f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val maxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 236, 200)
        textAlign = Paint.Align.LEFT
        textSize = 24f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 17f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val rect = RectF()
    private val bar = RectF()
    private var time = 0f

    val width get() = WIDTH

    fun update(dt: Float) {
        time += dt
    }

    fun draw(g: Gfx) {
        val stamina = PlayerData.stamina()
        val full = stamina >= PlayerData.STAMINA_MAX
        rect.set(left, top, left + WIDTH, top + HEIGHT)
        g.roundRect(rect, HEIGHT / 2f, bgPaint)
        g.roundRect(rect, HEIGHT / 2f, borderPaint)

        // 등불: 칸 왼쪽 밖으로 살짝 튀어나온다. 가득 차 있으면 불빛이 숨 쉬듯 일렁인다.
        val ih = HEIGHT * 1.16f
        val iw = ih * icon.width / icon.height
        val cx = left + HEIGHT * 0.5f
        val cy = rect.centerY() - 2f
        val pulse = if (full) 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.6f) else 0.35f
        g.glow(cx, cy + 4f, HEIGHT * (0.78f + 0.1f * pulse), Color.argb((70 + 60 * pulse).toInt(), 255, 170, 60))
        rect.set(cx - iw / 2f, cy - ih / 2f, cx + iw / 2f, cy + ih / 2f)
        g.bitmap(icon, null, rect, bitmapPaint)

        // 숫자: "7" 크게 + "/ 10" 작게
        val textRight = left + WIDTH - 22f
        val maxText = "/ ${PlayerData.STAMINA_MAX}"
        val maxW = maxPaint.measureText(maxText)
        val fm = valuePaint.fontMetrics
        valuePaint.color = if (stamina == 0) Color.rgb(255, 120, 110) else Color.WHITE
        val baseY = top + HEIGHT * 0.38f - (fm.ascent + fm.descent) / 2f
        g.text(stamina.toString(), textRight - maxW - 8f, baseY, valuePaint, shadow = true)
        g.text(maxText, textRight - maxW, baseY, maxPaint, shadow = true)

        // 아래 줄: 다음 한 칸이 차는 게이지. 안쪽에 남은 시간이 뜬다. (가득 차면 가득 찬 게이지만)
        val barL = left + HEIGHT * 0.95f
        val barR = left + WIDTH - 22f
        val barT = top + HEIGHT - 28f
        bar.set(barL, barT, barR, barT + BAR_H)
        g.roundRect(bar, BAR_H / 2f, barBg)
        val remain = PlayerData.staminaSecondsLeft()
        val ratio = if (full) 1f else 1f - remain / PlayerData.STAMINA_SECONDS
        if (ratio > 0f) {
            barFill.color = if (full) Color.rgb(255, 196, 90) else Color.rgb(255, 150, 50)
            bar.set(barL, barT, barL + (barR - barL) * ratio, barT + BAR_H)
            g.roundRect(bar, BAR_H / 2f, barFill)
        }
        if (!full) {
            val sec = kotlin.math.ceil(remain).toInt().coerceAtLeast(0)
            val tfm = timePaint.fontMetrics
            g.text("0:%02d".format(sec), (barL + barR) / 2f, barT + BAR_H / 2f - (tfm.ascent + tfm.descent) / 2f, timePaint, shadow = true)
        }
    }

    companion object {
        const val WIDTH = 236f
        const val HEIGHT = 74f
        private const val BAR_H = 18f
    }
}
