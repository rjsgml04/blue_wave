package mobile.example.bluewave.game.component

import mobile.example.bluewave.game.core.Gfx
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
import mobile.example.bluewave.game.data.PlayerData
import mobile.example.bluewave.game.data.StageInfo

// 스테이지 정보 팝업. 틀 그림 위에 제목, 출현 적, 안내 문구, "전투 시작" 글씨를 코드로 올린다.
// Scene이 아니라 StageSelectScene이 가진 부품이다. (update/draw/onTouch를 넘겨 받는다.)
// "전투 시작"은 onStart(), X는 onClose()를 부른다.
class StagePopup(
    private val info: StageInfo,
    private val onStart: () -> Unit,
    private val onClose: () -> Unit
) {
    private val frame = Assets.bitmap(R.drawable.interface_stage_popup)
    private val staminaIcon = Assets.bitmap(R.drawable.interface_icon_stamina)
    private val enemyBitmaps = info.enemies.map { Assets.bitmap(it.image) }

    // 팝업이 놓이는 자리 (가운데)
    private val left = (WORLD_WIDTH - POPUP_W) / 2f
    private val top = (WORLD_HEIGHT - POPUP_H) / 2f + 8f
    private val frameDst = RectF(left, top, left + POPUP_W, top + POPUP_H)

    // 그림 안의 칸 위치 (그림 크기 대비 비율 -> slot()이 월드 좌표로 변환)
    private val titleRect = slot(0.2346f, 0.0791f, 0.7597f, 0.1917f)   // 제목 띠
    private val mainRect = slot(0.0955f, 0.3269f, 0.8987f, 0.6242f)    // 적 전신 칸
    private val barRect = slot(0.0906f, 0.6614f, 0.9037f, 0.7290f)     // 안내 띠
    private val buttonRect = slot(0.3224f, 0.8022f, 0.6741f, 0.9351f)  // 전투 시작 버튼
    private val closeRect = slot(0.9023f, 0.0814f, 0.9936f, 0.2255f)   // X 버튼

    private val startArea = PressArea { x, y -> buttonRect.contains(x, y) }
    private val closeArea = PressArea { x, y ->
        hypot(x - closeRect.centerX(), y - closeRect.centerY()) <= closeRect.width() * 0.6f
    }

    private var time = 0f        // 적이 숨 쉬는 연출용
    private var openT = 0f       // 열리는 진행도 (0 -> 1)
    private var shortageT = 0f   // 행동력이 모자란다는 안내가 남은 시간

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
        if (shortageT > 0f) shortageT = maxOf(0f, shortageT - dt)
    }

    // 행동력이 모자라서 시작하지 못했다. 잠깐 안내 띠를 붉은 문구로 바꾼다.
    fun showShortage() {
        shortageT = SHORTAGE_SECONDS
    }

    fun draw(g: Gfx) {
        // 뒤 화면을 어둡게
        dimPaint.alpha = (150 * openT).toInt()
        g.rect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, dimPaint)

        // 팝업을 0.85배 -> 1배로 키우며 그린다.
        val scale = 0.85f + 0.15f * easeOut(openT)
        g.save()
        g.scale(scale, scale, WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f)

        g.bitmap(frame, null, frameDst, bitmapPaint)

        drawFitted(g, info.title, titleRect, 46f, Color.WHITE)

        drawEnemies(g)

        if (shortageT > 0f) {
            val sec = Math.ceil(PlayerData.staminaSecondsLeft().toDouble()).toInt()
            drawFitted(g, "행동력이 모자라요! ${sec}초 뒤에 한 칸 차요", barRect, 34f, Color.rgb(200, 40, 40))
        } else {
            drawFitted(g, info.hint, barRect, 34f, Color.rgb(20, 60, 80))
        }

        // 누르는 동안 버튼을 어둡게
        if (startArea.pressed) {
            dst.set(buttonRect)
            g.roundRect(dst, dst.height() / 2f, pressPaint)
        }
        // 버튼: 글씨는 왼쪽으로 조금 밀고, 오른쪽에 드는 행동력(등불 + 숫자)을 보여 준다. 모자라면 붉게.
        dst.set(buttonRect.left, buttonRect.top, buttonRect.right - 112f, buttonRect.bottom)
        drawFitted(g, "전투 시작", dst, 50f, Color.WHITE, shadow = true)
        val ih = buttonRect.height() * 0.72f
        val iw = ih * staminaIcon.width / staminaIcon.height
        val ix = buttonRect.right - 92f
        dst.set(ix - iw / 2f, buttonRect.centerY() - ih / 2f, ix + iw / 2f, buttonRect.centerY() + ih / 2f)
        g.bitmap(staminaIcon, null, dst, bitmapPaint)
        val enough = PlayerData.stamina() >= info.staminaCost
        dst.set(ix + iw / 2f, buttonRect.top, buttonRect.right - 14f, buttonRect.bottom)
        drawFitted(g, "-${info.staminaCost}", dst, 40f, if (enough) Color.WHITE else Color.rgb(140, 20, 20), shadow = enough)

        if (closeArea.pressed) {
            g.circle(closeRect.centerX(), closeRect.centerY(), closeRect.width() / 2f, pressPaint)
        }
        g.restore()
    }

    // 적 전신을 가운데 칸에 나란히 그린다.
    private fun drawEnemies(g: Gfx) {
        val count = enemyBitmaps.size
        if (count == 0) return
        val cellW = mainRect.width() / count
        val nameH = 56f                                   // 이름 글씨 자리
        val figureTop = mainRect.top + 18f
        val figureBottom = mainRect.bottom - nameH - 6f   // 발 위치
        val figureH = figureBottom - figureTop

        for (i in 0 until count) {
            val bmp = enemyBitmaps[i]
            val cx = mainRect.left + cellW * (i + 0.5f)

            // 칸 안에 비율을 유지하고 들어가는 최대 크기
            val s = min(cellW * 0.8f / bmp.width, figureH / bmp.height)
            val w = bmp.width * s
            val h = bmp.height * s * (1f + 0.02f * sin(time * 2.2f + i))  // 숨 쉬듯 세로로 늘었다 줄었다

            // 그림자
            dst.set(cx - w * 0.38f, figureBottom - 10f, cx + w * 0.38f, figureBottom + 10f)
            g.oval(dst, shadowPaint)

            dst.set(cx - w / 2f, figureBottom - h, cx + w / 2f, figureBottom)
            g.bitmap(bmp, null, dst, bitmapPaint)

            dst.set(cx - cellW / 2f, mainRect.bottom - nameH, cx + cellW / 2f, mainRect.bottom - 4f)
            drawFitted(g, info.enemies[i].name, dst, 36f, Color.WHITE, shadow = true)
        }
    }

    // 글씨를 칸 가운데에 그린다. 칸보다 길면 크기를 줄인다.
    private fun drawFitted(g: Gfx, text: String, box: RectF, maxSize: Float, color: Int, shadow: Boolean = false) {
        textPaint.color = color
        textPaint.textSize = maxSize
        while (textPaint.measureText(text) > box.width() * 0.9f && textPaint.textSize > 12f) {
            textPaint.textSize -= 2f
        }
        // y는 글씨 기준선이라 세로 가운데가 되도록 보정
        val fm = textPaint.fontMetrics
        g.text(text, box.centerX(), box.centerY() - (fm.ascent + fm.descent) / 2f, textPaint, shadow)
    }

    private fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t)

    // 열리는 동안(0.2초)은 터치를 받지 않는다.
    fun onTouch(action: Int, x: Float, y: Float) {
        if (openT < 1f) return
        if (startArea.onTouch(action, x, y)) onStart()
        if (closeArea.onTouch(action, x, y)) onClose()
    }

    private companion object {
        const val POPUP_W = 1100f
        const val POPUP_H = POPUP_W * 836f / 1320f   // 그림 비율 유지
        const val OPEN_SECONDS = 0.2f
        const val SHORTAGE_SECONDS = 2.2f
    }
}
