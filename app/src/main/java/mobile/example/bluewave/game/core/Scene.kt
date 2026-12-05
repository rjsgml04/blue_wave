package mobile.example.bluewave.game.core


// 가상 화면(월드) 크기. 기기 해상도와 상관없이 항상 이 좌표로 그린다.
const val WORLD_WIDTH = 1600f
const val WORLD_HEIGHT = 800f

// 화면 하나(시작, 로비, 전투 등)가 구현하는 인터페이스.
// GameView가 매 프레임 onTouch -> update -> draw 순서로 현재 Scene을 호출한다.
interface Scene {
    fun update(dt: Float)
    fun draw(g: Gfx)

    // x, y는 월드 좌표. action은 MotionEvent.ACTION_DOWN / MOVE / UP / CANCEL
    // CANCEL은 터치가 취소된 것이라 클릭이나 놓기 판정을 하지 않는다.
    fun onTouch(action: Int, x: Float, y: Float) {}

    // 두 손가락으로 벌리거나 오므릴 때 프레임마다 호출된다.
    // x, y는 두 손가락의 가운데(월드 좌표). 핀치가 시작되면 하던 한 손가락 터치는 놓은 것으로 처리된다.
    fun onPinch(factor: Float, x: Float, y: Float) {}

    // 뒤로가기. 화면이 처리했으면 true, false면 기본 동작(앱 나가기)
    fun onBack(): Boolean = false

    // 앱이 백그라운드로 가기 직전
    fun onAppPause() {}
}
