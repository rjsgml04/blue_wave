package mobile.example.bluewave.game.scene

import mobile.example.bluewave.game.core.Gfx
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH

// 화면 연결 확인용 임시 화면. 누르면 onBack()을 부른다. (현재 사용하지 않음)
class PlaceholderScene(private val onBack: () -> Unit) : Scene {

    private val bgPaint = Paint().apply { color = Color.rgb(10, 40, 70) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 56f
        textAlign = Paint.Align.CENTER
    }

    override fun update(dt: Float) {}

    override fun draw(g: Gfx) {
        g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, bgPaint)
        g.text("전투 화면 준비 중", WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f, textPaint)
        g.text("(화면을 누르면 돌아갑니다)", WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f + 80f, textPaint)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        if (action == MotionEvent.ACTION_UP) onBack()
    }
}
