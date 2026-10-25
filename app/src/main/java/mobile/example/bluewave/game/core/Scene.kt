package mobile.example.bluewave.game.core


// 가상 화면(월드) 크기. 기기 해상도와 상관없이 항상 이 좌표로 그린다.
const val WORLD_WIDTH = 1600f
const val WORLD_HEIGHT = 800f

// 화면 하나(시작, 로비, 전투 등)가 구현하는 인터페이스.
// GameView가 매 프레임 onTouch -> update -> draw 순서로 현재 Scene을 호출한다. (모두 GL 스레드)
interface Scene {
    fun update(dt: Float)
    fun draw(g: Gfx)

    // x, y는 월드 좌표. action은 MotionEvent.ACTION_DOWN / MOVE / UP
    fun onTouch(action: Int, x: Float, y: Float) {}
}
