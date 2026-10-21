package mobile.example.bluewave.game.core

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.util.concurrent.ConcurrentLinkedQueue

// 게임 엔진 역할의 화면(View). MainActivity가 만들어서 화면 전체에 붙인다.
// 역할:
//   1) 게임 루프: 별도 스레드에서 "터치 전달 -> update -> draw"를 계속 반복한다.
//   2) 화면 크기 맞추기: 기기 해상도와 상관없이 Scene이 1600x800 월드 좌표로만 그리게 해준다.
//   3) 터치 전달: 화면 좌표를 월드 좌표로 바꿔 현재 Scene에 넘긴다.
// 흐름: Surface 생성(surfaceCreated) -> resume() -> loop() 반복 -> Surface 소멸(surfaceDestroyed) -> pause()
// 이 클래스는 "무엇을 그릴지"는 모른다. 그건 현재 scene(TitleScene 등)이 정한다.
class GameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    // 터치는 UI 스레드에서 들어오므로 큐에 담아 두고 게임 스레드에서 처리한다.
    private class TouchEvent(val action: Int, val x: Float, val y: Float)

    private val touches = ConcurrentLinkedQueue<TouchEvent>()   // UI입력을 안전하게 처리하기 위해 Concurrent사용

    @Volatile
    var scene: Scene? = null    // 화면 객체

    // 장면 전환 효과: 어두워짐 -> 장면 교체 -> 밝아짐 (게임 스레드에서만 호출)
    private var pendingScene: (() -> Scene)? = null
    private var fade = 0f       // 0 = 투명, 1 = 화면을 완전히 덮음
    private var fadeDir = 0     // 1 = 어두워지는 중, -1 = 밝아지는 중, 0 = 전환 없음

    @Volatile
    private var running = false // 게임진행 실행 스위치
    private var thread: Thread? = null  // 게임진행 처리 스레드

    // 월드(1600x800)를 화면에 맞추는 배율과 위치. 가로세로비를 유지하고 가운데에 놓는다.
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    private val fadePaint = Paint().apply { color = Color.rgb(4, 24, 44) }  // 전환 때 덮는 색

    init {
        holder.addCallback(this)
    }

    private companion object {
        const val FADE_SECONDS = 0.35f   // 어두워지는 시간, 밝아지는 시간 각각
        const val FRAME_MILLIS = 16L      // 한 프레임 최소 시간 (약 60fps)
    }

    // 효과를 주며 장면을 바꾼다. factory는 화면이 가려진 뒤 실행돼서 이미지 로딩이 보이지 않는다.
    fun changeScene(factory: () -> Scene) {
        if (scene == null) {
            scene = factory()
        } else if (fadeDir == 0) {
            pendingScene = factory
            fadeDir = 1
        }
    }

    private fun updateTransition(dt: Float) {
        if (fadeDir == 0) return
        fade += fadeDir * dt / FADE_SECONDS
        if (fadeDir == 1 && fade >= 1f) {
            fade = 1f
            pendingScene?.let { scene = it() }
            pendingScene = null
            fadeDir = -1
        } else if (fadeDir == -1 && fade <= 0f) {
            fade = 0f
            fadeDir = 0
        }
    }

    // MainActivity의 onResume / onPause에서 호출한다.
    fun resume() {  // 백그라운드 상태에서 앱이 다시 켜짐
        if (running || !holder.surface.isValid) return
        running = true
        thread = Thread(::loop, "GameLoop").also { it.start() }
    }

    fun pause() { // 백그라운드 진입
        running = false
        thread?.join()
        thread = null
    }
// 앱이 처음켜지거나 게임루프 실행 시 실행
    override fun surfaceCreated(holder: SurfaceHolder) {
        resume()
    }
// 화면비율 계산
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        scale = minOf(width / WORLD_WIDTH, height / WORLD_HEIGHT)
        offsetX = (width - WORLD_WIDTH * scale) / 2f
        offsetY = (height - WORLD_HEIGHT * scale) / 2f
    }
// 게임루프 대기 시 호출
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        pause()
    }
// ui 화면 좌표를 변환시켜 게임화면에 적용준비
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val wx = (event.x - offsetX) / scale
                val wy = (event.y - offsetY) / scale
                touches.add(TouchEvent(event.actionMasked, wx, wy))
            }
        }
        return true
    }
// 입력 처리, 갱신, 화면그리기 반복
    private fun loop() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            // 첫 프레임이나 멈췄다 돌아왔을 때 dt가 튀지 않도록 0 ~ 0.05초로 제한한다.
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now

            val s = scene
            while (true) {
                val t = touches.poll() ?: break
                // 전환 중에는 터치 무시 (버튼 중복 클릭 방지)
                if (fadeDir == 0) s?.onTouch(t.action, t.x, t.y)
            }
            s?.update(dt)
            updateTransition(dt)

            val canvas: Canvas? = try {
                holder.lockCanvas()
            } catch (e: IllegalStateException) {
                null
            }
            if (canvas != null) {
                try {
                    canvas.drawColor(Color.BLACK)
                    canvas.save()
                    canvas.translate(offsetX, offsetY)
                    canvas.scale(scale, scale)
                    canvas.clipRect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT)
                    // 어두워질수록 가운데로 빨려 들어가듯 확대
                    val zoom = 1f + 0.12f * fade
                    canvas.scale(zoom, zoom, WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f)
                    scene?.draw(canvas)
                    canvas.restore()
                    if (fade > 0f) {
                        fadePaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
                        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fadePaint)
                    }
                } finally {
                    holder.unlockCanvasAndPost(canvas)
                }
            }

            // 한 프레임을 최소 16ms(약 60fps)로 맞춘다.
            // 쉬지 않고 계속 돌면 CPU를 독점해서 배경음악이 끊기거나 깨질 수 있다.
            val spentMillis = (System.nanoTime() - now) / 1_000_000
            if (spentMillis < FRAME_MILLIS) {
                try {
                    Thread.sleep(FRAME_MILLIS - spentMillis)
                } catch (e: InterruptedException) {
                    // 멈추는 중이면 아래에서 running이 false라 반복이 끝난다.
                }
            }
        }
    }
}
