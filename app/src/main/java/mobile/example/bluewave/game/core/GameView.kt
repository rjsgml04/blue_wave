package mobile.example.bluewave.game.core

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.MotionEvent
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10

// 게임 엔진 역할의 GLSurfaceView (OpenGL ES 3.0). 무엇을 그릴지는 현재 scene이 정한다.
//  - 게임 루프: onDrawFrame이 매 프레임 "터치 전달 -> update -> draw"를 실행한다.
//  - 화면 맞춤: 기기 해상도와 상관없이 Scene이 1600x800 월드 좌표로만 그리게 한다.
//  - 터치: 화면 좌표를 월드 좌표로 바꿔 현재 Scene에 넘긴다.
//  - 장면 전환: 어두워짐 -> 장면 교체 -> 밝아짐
class GameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    // 터치는 UI 스레드에서 들어오므로 큐에 담았다가 GL 스레드에서 처리한다.
    private class TouchEvent(val action: Int, val x: Float, val y: Float)

    private val touches = ConcurrentLinkedQueue<TouchEvent>()

    private val gfx = Gfx()

    @Volatile
    var scene: Scene? = null   // 현재 화면

    // 장면 전환 상태 (GL 스레드에서만 접근)
    private var pendingScene: (() -> Scene)? = null
    private var fade = 0f       // 0 = 투명, 1 = 화면을 완전히 덮음
    private var fadeDir = 0     // 1 = 어두워지는 중, -1 = 밝아지는 중, 0 = 전환 없음

    // 월드를 화면에 맞추는 배율과 위치 (가로세로비 유지, 가운데 배치). 터치 변환에서도 읽어서 @Volatile
    @Volatile private var scale = 1f
    @Volatile private var offsetX = 0f
    @Volatile private var offsetY = 0f

    private val fadePaint = Paint().apply { color = Color.rgb(4, 24, 44) }  // 전환 때 화면을 덮는 색
    private var lastNanos = 0L

    init {
        setEGLContextClientVersion(3)          // OpenGL ES 3.0
        setEGLConfigChooser(ConfigChooser())   // MSAA + 스텐실
        setRenderer(Render())
        renderMode = RENDERMODE_CONTINUOUSLY   // 매 프레임 그린다
    }

    private companion object {
        const val FADE_SECONDS = 0.35f   // 어두워지는 시간, 밝아지는 시간 각각
    }

    // 전환 효과와 함께 장면을 바꾼다. factory는 화면이 가려진 뒤 실행돼서 이미지 로딩이 보이지 않는다.
    fun changeScene(factory: () -> Scene) {
        if (scene == null) {
            // 첫 화면은 GL 스레드가 만들도록 예약한다. (이미지 로딩이 UI 스레드를 막지 않게)
            pendingScene = factory
            fade = 1f
            fadeDir = 1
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
    fun resume() = onResume()

    fun pause() = onPause()

    // 화면 좌표를 월드 좌표로 바꿔 큐에 담는다.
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

    // GL 스레드에서 호출되는 렌더러
    private inner class Render : GLSurfaceView.Renderer {

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            gfx.onSurfaceCreated()
            lastNanos = System.nanoTime()
        }

        // 월드를 화면에 맞추는 배율/위치 계산
        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            scale = minOf(width / WORLD_WIDTH, height / WORLD_HEIGHT)
            offsetX = (width - WORLD_WIDTH * scale) / 2f
            offsetY = (height - WORLD_HEIGHT * scale) / 2f
            gfx.onSurfaceChanged(width, height, scale, offsetX, offsetY)
        }

        // 한 프레임: 터치 -> 갱신 -> 그리기
        override fun onDrawFrame(gl: GL10?) {
            val now = System.nanoTime()
            // 멈췄다 돌아와도 dt가 튀지 않게 0 ~ 0.05초로 제한
            val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now

            val s = scene
            while (true) {
                val t = touches.poll() ?: break
                // 전환 중에는 터치를 무시한다. (버튼 중복 클릭 방지)
                if (fadeDir == 0) s?.onTouch(t.action, t.x, t.y)
            }
            s?.update(dt)
            updateTransition(dt)

            gfx.begin()
            gfx.save()
            // 어두워질수록 가운데로 살짝 확대
            val zoom = 1f + 0.12f * fade
            gfx.scale(zoom, zoom, WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f)
            scene?.draw(gfx)
            gfx.restore()
            if (fade > 0f) {
                fadePaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
                gfx.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, fadePaint)
            }
            gfx.end()
        }
    }

    // EGL 설정 선택: 색/스텐실 8비트, MSAA 4배 (안 되는 기기는 MSAA 없이)
    private class ConfigChooser : GLSurfaceView.EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            return choose(egl, display, samples = 4) ?: choose(egl, display, samples = 0)
                ?: error("사용할 수 있는 EGL 설정이 없습니다.")
        }

        private fun choose(egl: EGL10, display: EGLDisplay, samples: Int): EGLConfig? {
            val attribs = ArrayList<Int>().apply {
                addAll(listOf(
                    EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                    EGL10.EGL_DEPTH_SIZE, 0, EGL10.EGL_STENCIL_SIZE, 8,
                    EGL10.EGL_RENDERABLE_TYPE, 4   // EGL_OPENGL_ES2_BIT (ES 3.0 컨텍스트도 이 값으로 만든다)
                ))
                if (samples > 0) addAll(listOf(EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, samples))
                add(EGL10.EGL_NONE)
            }.toIntArray()
            val num = IntArray(1)
            val configs = arrayOfNulls<EGLConfig>(1)
            if (!egl.eglChooseConfig(display, attribs, configs, 1, num) || num[0] == 0) return null
            return configs[0]
        }
    }
}
