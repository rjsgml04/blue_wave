package mobile.example.bluewave.game.component

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.StageInfo

// 스테이지 정보 팝업. 스테이지 블록을 누르면 선택 화면 위에 겹쳐 뜨는 창이다.
// 역할: 팝업 틀 그림을 그리고, 그 위에 제목 / 출현하는 적 / 안내 문구 / "전투 시작" 글씨를 올린다.
//       팝업 그림에는 글씨가 없으므로 글씨는 모두 코드로 그린다.
// 흐름: StageSelectScene이 블록 터치 -> StagePopup 생성 -> 매 프레임 update/draw/onTouch 호출을 넘겨 준다.
//       "전투 시작"을 누르면 onStart(), X를 누르면 onClose()가 불린다.
// (이 클래스는 Scene이 아니다. 선택 화면이 가지고 있는 부품이라서 화면 전환 효과 없이 바로 뜬다.)
class StagePopup(
    private val info: StageInfo,
    private val onStart: () -> Unit,
    private val onClose: () -> Unit
) {
    private val frame = Assets.bitmap(R.drawable.interface_stage_popup)
    private val enemyBitmaps = info.enemies.map { Assets.bitmap(it.image) }

    // 팝업 그림이 월드 안에서 차지하는 자리 (가운데 배치)
    private val left = (WORLD_WIDTH - POPUP_W) / 2f
    private val top = (WORLD_HEIGHT - POPUP_H) / 2f + 8f
    private val frameDst = RectF(left, top, left + POPUP_W, top + POPUP_H)

    // 그림 안의 칸 위치. 값은 그림 전체 크기 대비 비율(0~1)이고, slot()이 월드 좌표로 바꿔 준다.
    private val titleRect = slot(0.2346f, 0.0791f, 0.7597f, 0.1917f)   // 위쪽 제목 띠
    private val mainRect = slot(0.0955f, 0.3269f, 0.8987f, 0.6242f)    // 가운데 큰 칸 (적 전신)
    private val barRect = slot(0.0906f, 0.6614f, 0.9037f, 0.7290f)     // 아래 안내 띠
    private val buttonRect = slot(0.3224f, 0.8022f, 0.6741f, 0.9351f)  // 주황 버튼
    private val closeRect = slot(0.9023f, 0.0814f, 0.9936f, 0.2255f)   // 오른쪽 위 X 버튼

    private val startArea = PressArea { x, y -> buttonRect.contains(x, y) }
    private val closeArea = PressArea { x, y ->
        hypot(x - closeRect.centerX(), y - closeRect.centerY()) <= closeRect.width() * 0.6f
    }

    private var time = 0f        // 흐른 시간. 적이 숨 쉬듯 움직이는 연출에 쓴다.
    private var openT = 0f       // 0 -> 1. 팝업이 커지며 나타나는 진행도

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dimPaint = Paint().apply { color = Color.BLACK }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 0, 0, 0) }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 0, 0, 0) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val dst = RectF()

    private fun slot(l: Float, t: Float, r: Float, b: Float) =
        RectF(left + l * POPUP_W, top + t * POPUP_H, left + r * POPUP_W, top + b * POPUP_H)

    fun update(dt: Float) {
        time += dt
        openT = min(1f, openT + dt / OPEN_SECONDS)
    }

    fun draw(canvas: Canvas) {
        // 1. 뒤 화면을 어둡게 (팝업이 나타나는 동안 점점 어두워짐)
        dimPaint.alpha = (150 * openT).toInt()
        canvas.drawRect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, dimPaint)

        // 2. 팝업 전체를 가운데 기준으로 0.85배 -> 1배로 키우며 그림
        val scale = 0.85f + 0.15f * easeOut(openT)
        canvas.save()
        canvas.scale(scale, scale, WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f)

        canvas.drawBitmap(frame, null, frameDst, bitmapPaint)

        // 제목: "스테이지 1-1 : 첫 출동"
        drawFitted(canvas, info.title, titleRect, 46f, Color.WHITE)

        drawEnemies(canvas)

        // 안내 문구 (아래 띠)
        drawFitted(canvas, info.hint, barRect, 34f, Color.rgb(20, 60, 80))

        // 주황 버튼: 누르는 동안 살짝 어두워짐
        if (startArea.pressed) {
            dst.set(buttonRect)
            canvas.drawRoundRect(dst, dst.height() / 2f, dst.height() / 2f, pressPaint)
        }
        drawFitted(canvas, "전투 시작", buttonRect, 52f, Color.WHITE, shadow = true)

        if (closeArea.pressed) {
            canvas.drawCircle(closeRect.centerX(), closeRect.centerY(), closeRect.width() / 2f, pressPaint)
        }
        canvas.restore()
    }

    // 가운데 큰 칸에 적 전신 이미지를 칸 수만큼 나눠서 나란히 그린다.
    private fun drawEnemies(canvas: Canvas) {
        val count = enemyBitmaps.size
        if (count == 0) return
        val cellW = mainRect.width() / count
        val nameH = 56f                                   // 아래쪽 이름 글씨 자리
        val figureTop = mainRect.top + 18f
        val figureBottom = mainRect.bottom - nameH - 6f   // 적의 발 위치
        val figureH = figureBottom - figureTop

        for (i in 0 until count) {
            val bmp = enemyBitmaps[i]
            val cx = mainRect.left + cellW * (i + 0.5f)

            // 칸 안에 비율을 유지한 채로 들어가는 가장 큰 크기
            val s = min(cellW * 0.8f / bmp.width, figureH / bmp.height)
            val w = bmp.width * s
            val h = bmp.height * s * (1f + 0.02f * sin(time * 2.2f + i))  // 숨 쉬듯 세로로 살짝 늘었다 줄었다

            // 발밑 그림자
            dst.set(cx - w * 0.38f, figureBottom - 10f, cx + w * 0.38f, figureBottom + 10f)
            canvas.drawOval(dst, shadowPaint)

            dst.set(cx - w / 2f, figureBottom - h, cx + w / 2f, figureBottom)
            canvas.drawBitmap(bmp, null, dst, bitmapPaint)

            // 이름
            dst.set(cx - cellW / 2f, mainRect.bottom - nameH, cx + cellW / 2f, mainRect.bottom - 4f)
            drawFitted(canvas, info.enemies[i].name, dst, 36f, Color.WHITE, shadow = true)
        }
    }

    // 글씨를 칸(box) 가운데에 그린다. 칸보다 길면 글씨 크기를 줄여서 넣는다.
    private fun drawFitted(canvas: Canvas, text: String, box: RectF, maxSize: Float, color: Int, shadow: Boolean = false) {
        textPaint.color = color
        textPaint.textSize = maxSize
        while (textPaint.measureText(text) > box.width() * 0.9f && textPaint.textSize > 12f) {
            textPaint.textSize -= 2f
        }
        if (shadow) textPaint.setShadowLayer(4f, 0f, 2f, Color.argb(200, 0, 0, 0)) else textPaint.clearShadowLayer()
        // drawText의 y는 글씨 기준선이므로, 칸의 세로 가운데에 오도록 보정한다.
        val fm = textPaint.fontMetrics
        canvas.drawText(text, box.centerX(), box.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t)

    // 팝업이 열리는 동안(0.2초)은 터치를 받지 않는다.
    fun onTouch(action: Int, x: Float, y: Float) {
        if (openT < 1f) return
        if (startArea.onTouch(action, x, y)) onStart()
        if (closeArea.onTouch(action, x, y)) onClose()
    }

    private companion object {
        const val POPUP_W = 1100f
        const val POPUP_H = POPUP_W * 836f / 1320f   // 그림 비율 유지
        const val OPEN_SECONDS = 0.2f
    }
}
