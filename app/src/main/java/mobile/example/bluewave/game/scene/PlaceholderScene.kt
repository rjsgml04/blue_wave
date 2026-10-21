package mobile.example.bluewave.game.scene

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH

// 전투 화면을 만들기 전까지 쓰는 임시 화면. 화면을 누르면 시작 화면으로 돌아간다.
// 역할: 시작 화면에서 넘어가는 흐름이 잘 연결되는지 확인하는 용도. 전투 화면(BattleScene)이 생기면 교체한다.
// 흐름: TitleScene의 버튼 터치 -> MainActivity.showBattle() -> 이 Scene 표시 -> 터치하면 onBack() -> showTitle()
class PlaceholderScene(private val onBack: () -> Unit) : Scene {

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 56f
        textAlign = Paint.Align.CENTER
    }

    override fun update(dt: Float) {}

    override fun draw(canvas: Canvas) {
        canvas.drawColor(Color.rgb(10, 40, 70))
        canvas.drawText("전투 화면 준비 중", WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f, textPaint)
        canvas.drawText("(화면을 누르면 돌아갑니다)", WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f + 80f, textPaint)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        if (action == MotionEvent.ACTION_UP) onBack()
    }
}
