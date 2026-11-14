package mobile.example.bluewave.game.component

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH

// 일지, 수배서, 분류 게임, 문어 상인 화면이 함께 쓰는 그리기 도구.
object Ui {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val r = RectF()

    // (x, y)가 글씨의 가운데 높이가 되게 쓴다.
    fun text(g: Gfx, s: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE,
             align: Paint.Align = Paint.Align.CENTER, shadow: Boolean = true) {
        textPaint.textSize = size
        textPaint.color = color
        textPaint.textAlign = align
        val fm = textPaint.fontMetrics
        g.text(s, x, y - (fm.ascent + fm.descent) / 2f, textPaint, shadow)
    }

    // 상자(w x h) 안에 비율을 지켜 가운데로 그린다.
    fun image(g: Gfx, @DrawableRes id: Int, cx: Float, cy: Float, w: Float, h: Float = 0f, alpha: Int = 255) {
        val bmp = Assets.bitmap(id)
        val s = when {
            w > 0f && h > 0f -> minOf(w / bmp.width, h / bmp.height)
            w > 0f -> w / bmp.width
            else -> h / bmp.height
        }
        r.set(cx - bmp.width * s / 2f, cy - bmp.height * s / 2f, cx + bmp.width * s / 2f, cy + bmp.height * s / 2f)
        imgPaint.alpha = alpha
        g.bitmap(bmp, null, r, imgPaint)
        imgPaint.alpha = 255
    }

    fun box(g: Gfx, l: Float, t: Float, rr: Float, b: Float, radius: Float, color: Int, border: Int = 0, borderWidth: Float = 3f) {
        r.set(l, t, rr, b)
        fill.color = color
        g.roundRect(r, radius, fill)
        if (border != 0) {
            line.color = border
            line.strokeWidth = borderWidth
            g.roundRect(r, radius, line)
        }
    }

    fun circle(g: Gfx, cx: Float, cy: Float, radius: Float, color: Int) {
        fill.color = color
        g.circle(cx, cy, radius, fill)
    }

    fun line(g: Gfx, x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int) {
        line.color = color
        line.strokeWidth = width
        line.strokeCap = Paint.Cap.ROUND
        g.line(x1, y1, x2, y2, line)
    }

    private val srcR = Rect()

    // 9분할로 늘려 그린다. 네 모서리는 늘리지 않고 (원본 border px -> 화면 b), 변과 가운데만 늘린다.
    fun nineSlice(g: Gfx, bmp: Bitmap, l: Float, t: Float, rr: Float, b: Float, border: Int, edge: Float) {
        val w = bmp.width
        val h = bmp.height
        val xs = intArrayOf(0, border, w - border, w)
        val ys = intArrayOf(0, border, h - border, h)
        val dx = floatArrayOf(l, l + edge, rr - edge, rr)
        val dy = floatArrayOf(t, t + edge, b - edge, b)
        for (row in 0 until 3) for (col in 0 until 3) {
            srcR.set(xs[col], ys[row], xs[col + 1], ys[row + 1])
            r.set(dx[col], dy[row], dx[col + 1], dy[row + 1])
            g.bitmap(bmp, srcR, r, imgPaint)
        }
    }

    // 배경 그림 + 어둡게 덮기
    fun dimBackground(g: Gfx, @DrawableRes bg: Int, dim: Int) {
        r.set(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT)
        g.bitmap(Assets.bitmap(bg), null, r, imgPaint)
        fill.color = Color.argb(dim, 0, 14, 30)
        g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, fill)
    }

    // 알림 점 (받을 게 있을 때 단추 모서리에 붙인다.)
    fun alertDot(g: Gfx, cx: Float, cy: Float) {
        circle(g, cx, cy, 13f, Color.WHITE)
        circle(g, cx, cy, 10f, Color.rgb(235, 60, 60))
    }

    // 뒤로가기 단추 (모든 화면 왼쪽 위에 같은 모양)
    fun backButton(onBack: () -> Unit) = ImageButton(
        Assets.bitmap(R.drawable.interface_button_back), 36f + 104f / 2f, 36f + 104f / 2f, 104f, onBack
    )
}
