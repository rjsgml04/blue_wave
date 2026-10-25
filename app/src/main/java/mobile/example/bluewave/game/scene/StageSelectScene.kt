package mobile.example.bluewave.game.scene

import mobile.example.bluewave.game.core.Gfx
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.min
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.StageInfo
import mobile.example.bluewave.game.data.Stages
import mobile.example.bluewave.game.component.ImageButton
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.component.StagePopup

// 스테이지 선택 화면. 배경 3장(얕은 바다 / 조금 깊은 바다 / 심해)을 prev/next로 넘겨 본다.
// 스테이지 블록을 누르면 StagePopup이 뜨고, "전투 시작"에서 onStartBattle(info)를 부른다. (현재 1-1만 선택 가능)
class StageSelectScene(
    private val onBack: () -> Unit,
    private val onStartBattle: (StageInfo) -> Unit,
    startPage: Int = 0   // 처음 보여 줄 페이지 (전투에서 나올 때 해당 페이지로 복귀)
) : Scene {

    private val pages = listOf(R.drawable.background_stage_1, R.drawable.background_stage_2, R.drawable.background_stage_3)
        .map { Assets.bitmap(it) }

    // page: 목표 페이지, pos: 지금 보이는 위치 (page를 따라 미끄러진다)
    private var page = startPage
    private var pos = startPage.toFloat()

    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 255, 255, 255) }

    // back: 왼쪽 위, prev: 왼쪽 아래, next: 오른쪽 아래
    private val back = ImageButton(Assets.bitmap(R.drawable.interface_button_back), MARGIN + BACK_SIZE / 2f, MARGIN + BACK_SIZE / 2f, BACK_SIZE) {
        onBack()
    }
    private val prev = ImageButton(Assets.bitmap(R.drawable.interface_button_prev), MARGIN + NAV_SIZE / 2f, WORLD_HEIGHT - MARGIN - NAV_SIZE / 2f, NAV_SIZE) {
        movePage(-1)
    }
    private val next = ImageButton(Assets.bitmap(R.drawable.interface_button_next), WORLD_WIDTH - MARGIN - NAV_SIZE / 2f, WORLD_HEIGHT - MARGIN - NAV_SIZE / 2f, NAV_SIZE) {
        movePage(1)
    }

    // 1-1 블록 터치 영역 (타원 안쪽)
    private val block11 = PressArea { x, y ->
        val dx = (x - BLOCK11_X) / BLOCK11_RX
        val dy = (y - BLOCK11_Y) / BLOCK11_RY
        dx * dx + dy * dy <= 1f
    }

    // 열려 있는 팝업 (없으면 null)
    private var popup: StagePopup? = null

    init {
        updateNavVisibility()
    }

    private fun openPopup(info: StageInfo) {
        popup = StagePopup(
            info,
            onStart = { onStartBattle(info) },
            onClose = { popup = null }
        )
    }

    private fun movePage(delta: Int) {
        page = (page + delta).coerceIn(0, pages.lastIndex)
        updateNavVisibility()
    }

    // 첫 페이지는 prev, 마지막 페이지는 next를 숨김
    private fun updateNavVisibility() {
        prev.visible = page > 0
        next.visible = page < pages.lastIndex
    }

    override fun update(dt: Float) {
        pos += (page - pos) * min(1f, dt * 10f)
        if (abs(page - pos) < 0.001f) pos = page.toFloat()
        popup?.update(dt)
    }

    override fun draw(g: Gfx) {
        for (i in pages.indices) {
            val offset = (i - pos) * WORLD_WIDTH
            if (abs(offset) >= WORLD_WIDTH) continue  // 화면 밖 페이지는 건너뜀
            // 16:9 이미지를 2:1 월드에 맞춰 가로로 살짝 늘려 그린다.
            dst.set(offset, 0f, offset + WORLD_WIDTH, WORLD_HEIGHT)
            g.bitmap(pages[i], null, dst, bgPaint)
        }
        back.draw(g)
        prev.draw(g)
        next.draw(g)

        // 1-1 블록을 누르는 동안 하얗게 빛낸다. (첫 페이지)
        if (block11.pressed && pos == 0f) {
            g.oval(
                BLOCK11_X - BLOCK11_RX, BLOCK11_Y - BLOCK11_RY,
                BLOCK11_X + BLOCK11_RX, BLOCK11_Y + BLOCK11_RY, glowPaint
            )
        }

        popup?.draw(g)  // 맨 위에
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        // 팝업이 열려 있으면 팝업만 터치를 받는다.
        popup?.let {
            it.onTouch(action, x, y)
            return
        }
        back.onTouch(action, x, y)
        prev.onTouch(action, x, y)
        next.onTouch(action, x, y)

        // 페이지가 멈춘 첫 페이지에서만 1-1 블록을 누를 수 있다.
        if (page == 0 && pos == 0f && block11.onTouch(action, x, y)) {
            openPopup(Stages.stage1_1)
        }
    }

    private companion object {
        const val MARGIN = 36f      // 화면 가장자리 간격
        const val BACK_SIZE = 104f
        const val NAV_SIZE = 120f

        // 1-1 블록의 중심과 반지름 (월드 좌표)
        const val BLOCK11_X = 450f
        const val BLOCK11_Y = 294f
        const val BLOCK11_RX = 150f
        const val BLOCK11_RY = 88f
    }
}
