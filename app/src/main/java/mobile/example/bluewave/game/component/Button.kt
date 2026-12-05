package mobile.example.bluewave.game.component

import mobile.example.bluewave.game.core.Gfx
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import kotlin.math.abs

// 터치 영역 하나. 영역 안에서 누르고 영역 안에서 떼면 클릭이다.
class PressArea(private val contains: (Float, Float) -> Boolean) {
    var pressed = false
        private set

    // 클릭이 완성된 순간에만 true를 돌려준다.
    fun onTouch(action: Int, x: Float, y: Float): Boolean {
        when (action) {
            MotionEvent.ACTION_DOWN -> pressed = contains(x, y)
            MotionEvent.ACTION_MOVE -> if (pressed && !contains(x, y)) pressed = false
            MotionEvent.ACTION_CANCEL -> pressed = false
            MotionEvent.ACTION_UP -> {
                val clicked = pressed && contains(x, y)
                pressed = false
                return clicked
            }
        }
        return false
    }
}

// 이미지 버튼. visible이 false면 그리지도 터치를 받지도 않는다.
class ImageButton(
    private val bitmap: Bitmap,
    private val cx: Float,
    private val cy: Float,
    private val size: Float,
    private val onClick: () -> Unit
) {
    var visible = true

    // 누르기 쉽게 보이는 크기보다 넓게 인정
    private val area = PressArea { x, y ->
        visible && abs(x - cx) <= size * 0.6f && abs(y - cy) <= size * 0.6f
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val src = Rect(0, 0, bitmap.width, bitmap.height)
    private val dst = RectF()

    fun draw(g: Gfx) {
        if (!visible) return
        val half = size / 2f * (if (area.pressed) 0.92f else 1f)  // 누르는 동안 작아진다.
        dst.set(cx - half, cy - half, cx + half, cy + half)
        g.bitmap(bitmap, src, dst, paint)
    }

    fun onTouch(action: Int, x: Float, y: Float) {
        if (area.onTouch(action, x, y)) onClick()
    }
}
