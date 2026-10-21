package mobile.example.bluewave.game.core

import android.graphics.Canvas

// 월드(게임 안의 가상 화면) 크기. 실제 화면 크기와 상관없이 항상 이 좌표로 그린다.
const val WORLD_WIDTH = 1600f
const val WORLD_HEIGHT = 800f

// 장면 하나(시작 화면, 전투 화면 등)가 구현하는 인터페이스.
// 역할: GameView가 "지금 어떤 화면인지" 몰라도 되도록, 모든 화면이 지켜야 할 규칙(update/draw/onTouch)을 정한다.
// 흐름: GameView.loop()가 매 프레임 onTouch -> update -> draw 순서로 현재 Scene을 호출한다.
//       화면을 바꾸려면 gameView.scene에 다른 Scene을 넣으면 된다. (구현체: TitleScene, PlaceholderScene)
// 모든 메서드는 게임 스레드에서 호출되므로 서로 다른 스레드를 신경 쓰지 않아도 된다.
interface Scene {
    fun update(dt: Float)
    fun draw(canvas: Canvas)

    // x, y는 월드 좌표. action은 MotionEvent.ACTION_DOWN / MOVE / UP.
    fun onTouch(action: Int, x: Float, y: Float) {}
}
