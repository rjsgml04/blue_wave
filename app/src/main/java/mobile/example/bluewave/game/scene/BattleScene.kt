package mobile.example.bluewave.game.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import mobile.example.bluewave.R
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.StageInfo
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min

// 전투 화면. 스테이지 정보 팝업에서 "전투 시작"을 누르면 들어온다.
// 역할: 가로로 긴 맵(배경 + 아군 요새 + 적 요새)을 만들고, 손가락으로 끌어서 옆으로 둘러보게 한다.
//       (지금은 맵과 카메라까지 만든 단계다. 캐릭터 출격, 적 등장, 공격, 체력은 이 다음에 만든다.)
// 흐름: StageSelectScene 팝업의 "전투 시작" -> MainActivity.showBattle(info) -> 이 Scene
//       -> 왼쪽 위 일시정지 버튼 -> 팝업의 "스테이지 나가기" -> 소속 스테이지의 StageSelectScene
//
// [화면 UI] 왼쪽 위: 일시정지 버튼 / 오른쪽 위: 조개 재화 / 가운데 아래: 유닛 소환 칸(가로 5 x 세로 2)
//
// [용어]
// - 맵 좌표: 긴 맵 전체에서의 위치. 왼쪽 끝이 x=0, 오른쪽 끝이 x=MAP_WIDTH.
// - 카메라(cameraX): 지금 화면에 보이는 구간의 왼쪽 끝이 맵 좌표로 어디인지. 이 값을 바꾸면 화면이 옆으로 움직인다.
// - 확대(ZOOM): 맵을 1.3배로 키워서 보여 준다. 그만큼 한 번에 보이는 구간이 좁아져서 스크롤이 필요하다.
//
// [긴 배경을 만드는 방법]
// 배경 그림은 한 장뿐이라, 그림을 좌우로 뒤집어 이어 붙여서 길게 만든다.
// 이음새에서는 같은 그림의 같은 자리가 마주 닿아서 끊김 없이 이어진다.
//   구간1: 그림의 0%~80%       (왼쪽 끝 산호와 아군 요새 자리가 여기)
//   구간2: 그림의 80%~20%      (좌우를 뒤집은 가운데 부분)
//   구간3: 그림의 20%~100%     (오른쪽 끝 산호와 적 요새 자리가 여기)
// 뒤집는 구간에는 양쪽 끝 산호가 들어가지 않아서, 맵 한가운데에 산호 더미가 생기지 않는다.
class BattleScene(
    private val info: StageInfo,
    private val onBack: () -> Unit
) : Scene {

    private val background = Assets.bitmap(info.battleBackground)
    private val allyTower = Assets.bitmap(R.drawable.character_ally_tower)   // 아군 요새
    private val enemyCastle = Assets.bitmap(R.drawable.enemy_castle)         // 적 요새

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 0, 0, 0) }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 40f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(5f, 0f, 2f, Color.argb(200, 0, 0, 0))
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // 요새가 그려질 자리(맵 좌표). 발밑(아래쪽)이 모래 바닥에 닿는다.
    private val allyRect = towerRect(allyTower.width, allyTower.height, ALLY_CENTER_X)
    private val enemyRect = towerRect(enemyCastle.width, enemyCastle.height, MAP_WIDTH - ALLY_CENTER_X)

    // ----- UI -----
    private val pauseCx = MARGIN + PAUSE_SIZE / 2f
    private val pauseCy = MARGIN + PAUSE_SIZE / 2f
    private val pauseButton = PressArea { x, y ->
        !paused && hypot(x - pauseCx, y - pauseCy) <= PAUSE_SIZE * 0.6f
    }
    private var paused = false

    // 일시정지 팝업: 가운데 창, 오른쪽 위 X(닫기), 아래 "스테이지 나가기" 버튼
    private val pausePanel = RectF(
        (WORLD_WIDTH - PANEL_W) / 2f, (WORLD_HEIGHT - PANEL_H) / 2f,
        (WORLD_WIDTH + PANEL_W) / 2f, (WORLD_HEIGHT + PANEL_H) / 2f
    )
    private val pauseClose = RectF(pausePanel.right - 80f, pausePanel.top + 16f, pausePanel.right - 16f, pausePanel.top + 80f)
    private val pauseExit = RectF(
        pausePanel.centerX() - 170f, pausePanel.bottom - 120f, pausePanel.centerX() + 170f, pausePanel.bottom - 40f
    )
    private val closeArea = PressArea { x, y -> paused && pauseClose.contains(x, y) }
    private val exitArea = PressArea { x, y -> paused && pauseExit.contains(x, y) }

    // 조개 재화 (유닛 소환에 쓴다). 얻는 규칙은 아직 없어서 0으로 시작한다.
    private var shells = 0
    private val shellRect = RectF(WORLD_WIDTH - MARGIN - SHELL_W, MARGIN, WORLD_WIDTH - MARGIN, MARGIN + SHELL_H)

    // 유닛 소환 칸: 가운데 아래, 가로 5 x 세로 2
    private val summonPanel = RectF().apply {
        val w = SLOT_COLS * SLOT_SIZE + (SLOT_COLS - 1) * SLOT_GAP + SLOT_PAD * 2
        val h = SLOT_ROWS * SLOT_SIZE + (SLOT_ROWS - 1) * SLOT_GAP + SLOT_PAD * 2
        set((WORLD_WIDTH - w) / 2f, WORLD_HEIGHT - 16f - h, (WORLD_WIDTH + w) / 2f, WORLD_HEIGHT - 16f)
    }

    private val uiPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val uiTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(4f, 0f, 2f, Color.argb(200, 0, 0, 0))
    }

    // ----- 카메라 -----
    private var cameraX = 0f              // 시작할 때는 아군 요새가 보이는 맨 왼쪽
    private val cameraY = WORLD_HEIGHT - VIEW_HEIGHT   // 위아래는 고정. 맵 아래쪽(땅)에 맞춘다.
    private val maxCameraX = MAP_WIDTH - VIEW_WIDTH

    private var dragging = false          // 손가락으로 끌고 있는 중인가
    private var lastTouchX = 0f           // 직전 터치 x (월드 좌표)
    private var dragDelta = 0f            // 이번 프레임에 손가락이 움직인 거리
    private var cameraSpeed = 0f          // 손을 뗀 뒤 미끄러지는 속도 (맵 좌표/초)

    private val dst = RectF()
    private val src = Rect()

    // 이미지 비율을 유지하면서 높이를 TOWER_HEIGHT로 맞춘 사각형을 만든다.
    private fun towerRect(bitmapWidth: Int, bitmapHeight: Int, centerX: Float): RectF {
        val w = bitmapWidth * TOWER_HEIGHT / bitmapHeight
        return RectF(centerX - w / 2f, GROUND_Y - TOWER_HEIGHT, centerX + w / 2f, GROUND_Y)
    }

    override fun update(dt: Float) {
        if (paused) return   // 일시정지 중에는 카메라도 멈춘다.
        if (dragging) {
            // 손가락이 오른쪽으로 움직이면 맵은 오른쪽으로 끌려오고, 카메라는 왼쪽으로 간다.
            val moved = -dragDelta / ZOOM
            cameraX += moved
            // 손을 뗄 때 쓸 속도를 계산해 둔다. (급격히 변하지 않게 이전 값과 섞는다)
            if (dt > 0f) cameraSpeed = cameraSpeed * 0.6f + (moved / dt) * 0.4f
            dragDelta = 0f
        } else {
            // 손을 뗀 뒤: 속도대로 미끄러지다가 점점 느려진다.
            cameraX += cameraSpeed * dt
            cameraSpeed *= exp(-5f * dt)
            if (kotlin.math.abs(cameraSpeed) < 5f) cameraSpeed = 0f
        }
        // 맵 밖으로 나가지 못하게 막는다. 끝에 닿으면 속도도 멈춘다.
        val clamped = cameraX.coerceIn(0f, maxCameraX)
        if (clamped != cameraX) cameraSpeed = 0f
        cameraX = clamped
    }

    override fun draw(canvas: Canvas) {
        // 1. 맵 그리기: 확대하고 카메라 위치만큼 옮긴 좌표계에서 그린다.
        canvas.save()
        canvas.scale(ZOOM, ZOOM)
        canvas.translate(-cameraX, -cameraY)

        drawBackground(canvas)
        drawTower(canvas, allyTower, allyRect)
        drawTower(canvas, enemyCastle, enemyRect)
        canvas.restore()

        // 2. 화면에 고정되는 것(제목, UI, 위치 표시줄)은 카메라와 상관없이 그린다.
        canvas.drawText(info.title, WORLD_WIDTH / 2f, 70f, titlePaint)
        drawMiniMap(canvas)
        drawPauseButton(canvas)
        drawShells(canvas)
        drawSummonPanel(canvas)
        if (paused) drawPausePopup(canvas)
    }

    // 왼쪽 위 일시정지 버튼: 어두운 원 안에 흰 막대 두 개
    private fun drawPauseButton(canvas: Canvas) {
        val r = PAUSE_SIZE / 2f * (if (pauseButton.pressed) 0.92f else 1f)
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(150, 0, 30, 60)
        canvas.drawCircle(pauseCx, pauseCy, r, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 4f
        uiPaint.color = Color.WHITE
        canvas.drawCircle(pauseCx, pauseCy, r, uiPaint)
        uiPaint.style = Paint.Style.FILL
        val h = r * 0.42f
        val w = r * 0.14f
        dst.set(pauseCx - r * 0.3f - w, pauseCy - h, pauseCx - r * 0.3f + w, pauseCy + h)
        canvas.drawRoundRect(dst, 5f, 5f, uiPaint)
        dst.set(pauseCx + r * 0.3f - w, pauseCy - h, pauseCx + r * 0.3f + w, pauseCy + h)
        canvas.drawRoundRect(dst, 5f, 5f, uiPaint)
    }

    // 오른쪽 위 재화 표시: 조개 아이콘 + 개수
    private fun drawShells(canvas: Canvas) {
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(150, 0, 30, 60)
        canvas.drawRoundRect(shellRect, SHELL_H / 2f, SHELL_H / 2f, uiPaint)
        drawShellIcon(canvas, shellRect.left + SHELL_H / 2f + 4f, shellRect.centerY() + SHELL_H * 0.12f, SHELL_H * 0.36f)
        uiTextPaint.textSize = 44f
        uiTextPaint.textAlign = Paint.Align.RIGHT
        val fm = uiTextPaint.fontMetrics
        canvas.drawText(shells.toString(), shellRect.right - 28f, shellRect.centerY() - (fm.ascent + fm.descent) / 2f, uiTextPaint)
    }

    // 부채꼴 조개 모양을 코드로 그린다. (cx, cy = 경첩 자리, r = 반지름)
    private fun drawShellIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        dst.set(cx - r, cy - r, cx + r, cy + r)
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.rgb(255, 196, 214)
        canvas.drawArc(dst, 180f, 180f, true, uiPaint)   // 위쪽 반원 부채꼴
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 2.5f
        uiPaint.color = Color.rgb(210, 110, 150)
        canvas.drawArc(dst, 180f, 180f, true, uiPaint)
        for (i in 1..4) {                                // 부채살 줄무늬
            val a = Math.toRadians(180.0 + 36.0 * i)
            canvas.drawLine(cx, cy, cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat(), uiPaint)
        }
    }

    // 가운데 아래 유닛 소환 칸. 칸 안은 아직 비어 있다.
    private fun drawSummonPanel(canvas: Canvas) {
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(130, 0, 25, 50)
        canvas.drawRoundRect(summonPanel, 18f, 18f, uiPaint)
        for (row in 0 until SLOT_ROWS) for (col in 0 until SLOT_COLS) {
            val l = summonPanel.left + SLOT_PAD + col * (SLOT_SIZE + SLOT_GAP)
            val t = summonPanel.top + SLOT_PAD + row * (SLOT_SIZE + SLOT_GAP)
            dst.set(l, t, l + SLOT_SIZE, t + SLOT_SIZE)
            uiPaint.style = Paint.Style.FILL
            uiPaint.color = Color.argb(120, 120, 200, 235)
            canvas.drawRoundRect(dst, 10f, 10f, uiPaint)
            uiPaint.style = Paint.Style.STROKE
            uiPaint.strokeWidth = 3f
            uiPaint.color = Color.argb(200, 220, 245, 255)
            canvas.drawRoundRect(dst, 10f, 10f, uiPaint)
        }
    }

    // 일시정지 팝업: 뒤를 어둡게 하고 가운데 창을 띄운다.
    private fun drawPausePopup(canvas: Canvas) {
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = Color.argb(150, 0, 0, 0)
        canvas.drawRect(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, uiPaint)

        uiPaint.color = Color.rgb(20, 70, 110)
        canvas.drawRoundRect(pausePanel, 28f, 28f, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 5f
        uiPaint.color = Color.rgb(150, 220, 250)
        canvas.drawRoundRect(pausePanel, 28f, 28f, uiPaint)

        uiTextPaint.textAlign = Paint.Align.CENTER
        uiTextPaint.textSize = 54f
        canvas.drawText("일시정지", pausePanel.centerX(), pausePanel.top + 100f, uiTextPaint)

        // X(닫기)
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = if (closeArea.pressed) Color.rgb(160, 60, 60) else Color.rgb(205, 80, 80)
        canvas.drawCircle(pauseClose.centerX(), pauseClose.centerY(), pauseClose.width() / 2f, uiPaint)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 7f
        uiPaint.strokeCap = Paint.Cap.ROUND
        uiPaint.color = Color.WHITE
        val d = pauseClose.width() * 0.2f
        canvas.drawLine(pauseClose.centerX() - d, pauseClose.centerY() - d, pauseClose.centerX() + d, pauseClose.centerY() + d, uiPaint)
        canvas.drawLine(pauseClose.centerX() + d, pauseClose.centerY() - d, pauseClose.centerX() - d, pauseClose.centerY() + d, uiPaint)
        uiPaint.strokeCap = Paint.Cap.BUTT

        // 스테이지 나가기 버튼
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = if (exitArea.pressed) Color.rgb(210, 120, 30) else Color.rgb(245, 150, 40)
        canvas.drawRoundRect(pauseExit, pauseExit.height() / 2f, pauseExit.height() / 2f, uiPaint)
        uiTextPaint.textSize = 40f
        val fm = uiTextPaint.fontMetrics
        canvas.drawText("스테이지 나가기", pauseExit.centerX(), pauseExit.centerY() - (fm.ascent + fm.descent) / 2f, uiTextPaint)
    }

    // 배경 세 구간을 이어 붙여 그린다. 화면 밖 구간은 건너뛴다.
    private fun drawBackground(canvas: Canvas) {
        var x = 0f
        for (seg in SEGMENTS) {
            val w = (seg.srcEnd - seg.srcStart).let { if (it < 0) -it else it } * IMAGE_WIDTH
            if (x + w >= cameraX && x <= cameraX + VIEW_WIDTH) drawSegment(canvas, seg, x, w)
            x += w
        }
    }

    // 그림의 일부(srcStart~srcEnd)를 맵의 x ~ x+w 자리에 그린다. srcStart가 srcEnd보다 크면 좌우를 뒤집는다.
    private fun drawSegment(canvas: Canvas, seg: Segment, x: Float, w: Float) {
        val from = min(seg.srcStart, seg.srcEnd)
        val to = max(seg.srcStart, seg.srcEnd)
        src.set((from * background.width).toInt(), 0, (to * background.width).toInt(), background.height)
        dst.set(x, 0f, x + w, WORLD_HEIGHT)
        if (seg.srcStart > seg.srcEnd) {
            canvas.save()
            canvas.scale(-1f, 1f, x + w / 2f, 0f)   // 구간의 가운데를 기준으로 좌우 뒤집기
            canvas.drawBitmap(background, src, dst, bitmapPaint)
            canvas.restore()
        } else {
            canvas.drawBitmap(background, src, dst, bitmapPaint)
        }
    }

    // 발밑 그림자를 먼저 깔고, 그 위에 요새를 그린다.
    private fun drawTower(canvas: Canvas, bitmap: Bitmap, rect: RectF) {
        dst.set(rect.left - 10f, rect.bottom - 22f, rect.right + 10f, rect.bottom + 14f)
        canvas.drawOval(dst, shadowPaint)
        canvas.drawBitmap(bitmap, null, rect, bitmapPaint)
    }

    // 아래쪽 가운데의 작은 표시줄: 맵 전체에서 지금 어디를 보고 있는지 알려 준다.
    // 파란 점 = 아군 요새, 갈색 점 = 적 요새, 흰 테두리 = 현재 화면
    private fun drawMiniMap(canvas: Canvas) {
        val barW = 360f
        val barH = 14f
        val left = (WORLD_WIDTH - barW) / 2f
        val top = 96f   // 아래쪽은 소환 칸이 차지해서 제목 밑에 둔다
        val scale = barW / MAP_WIDTH

        barPaint.style = Paint.Style.FILL
        barPaint.color = Color.argb(110, 0, 20, 40)
        dst.set(left, top, left + barW, top + barH)
        canvas.drawRoundRect(dst, barH / 2f, barH / 2f, barPaint)

        barPaint.color = Color.rgb(80, 190, 255)
        canvas.drawCircle(left + allyRect.centerX() * scale, top + barH / 2f, 7f, barPaint)
        barPaint.color = Color.rgb(170, 110, 70)
        canvas.drawCircle(left + enemyRect.centerX() * scale, top + barH / 2f, 7f, barPaint)

        barPaint.style = Paint.Style.STROKE
        barPaint.strokeWidth = 3f
        barPaint.color = Color.WHITE
        dst.set(left + cameraX * scale, top - 3f, left + (cameraX + VIEW_WIDTH) * scale, top + barH + 3f)
        canvas.drawRoundRect(dst, 6f, 6f, barPaint)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        if (paused) {
            if (closeArea.onTouch(action, x, y)) paused = false
            if (exitArea.onTouch(action, x, y)) onBack()
            return
        }
        if (pauseButton.onTouch(action, x, y)) {
            paused = true
            dragging = false
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                // 일시정지 버튼, 재화, 소환 칸 위에서 시작한 터치는 화면을 끌지 않는다.
                dragging = !(hypot(x - pauseCx, y - pauseCy) <= PAUSE_SIZE * 0.7f ||
                    summonPanel.contains(x, y) || shellRect.contains(x, y))
                lastTouchX = x
                dragDelta = 0f
                cameraSpeed = 0f
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                dragDelta += x - lastTouchX
                lastTouchX = x
            }
            MotionEvent.ACTION_UP -> dragging = false   // 이때 남은 cameraSpeed로 미끄러진다.
        }
    }

    // 배경 그림의 한 구간. srcStart/srcEnd는 그림 가로를 0~1로 봤을 때의 위치.
    private class Segment(val srcStart: Float, val srcEnd: Float)

    private companion object {
        const val MARGIN = 36f
        const val PAUSE_SIZE = 104f

        const val PANEL_W = 620f         // 일시정지 팝업 크기
        const val PANEL_H = 360f
        const val SHELL_W = 220f         // 재화 표시 크기
        const val SHELL_H = 84f

        const val SLOT_COLS = 5          // 소환 칸: 가로 5 x 세로 2
        const val SLOT_ROWS = 2
        const val SLOT_SIZE = 84f
        const val SLOT_GAP = 8f
        const val SLOT_PAD = 10f

        const val ZOOM = 1.3f                          // 확대 배율
        const val VIEW_WIDTH = WORLD_WIDTH / ZOOM      // 한 번에 보이는 맵 구간 (가로)
        const val VIEW_HEIGHT = WORLD_HEIGHT / ZOOM    // 한 번에 보이는 맵 구간 (세로)

        const val IMAGE_WIDTH = WORLD_WIDTH            // 그림 한 장이 맵에서 차지하는 가로 길이
        val SEGMENTS = listOf(Segment(0f, 0.8f), Segment(0.8f, 0.2f), Segment(0.2f, 1f))
        const val MAP_WIDTH = IMAGE_WIDTH * (0.8f + 0.6f + 0.8f)   // 맵 전체 가로 길이 = 3520

        const val GROUND_Y = 730f        // 요새 발밑 높이 (모래 바닥 위)
        const val TOWER_HEIGHT = 310f    // 요새를 그리는 높이
        const val ALLY_CENTER_X = 200f   // 아군 요새는 맵 왼쪽 끝, 적 요새는 오른쪽 끝(MAP_WIDTH - 200)
    }
}
