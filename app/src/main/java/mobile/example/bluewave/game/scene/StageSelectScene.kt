package mobile.example.bluewave.game.scene

import mobile.example.bluewave.game.core.Gfx
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import mobile.example.bluewave.game.data.PlayerData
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
import mobile.example.bluewave.game.component.StaminaHud

// 스테이지 선택 화면. 배경 3장(얕은 바다 / 조금 깊은 바다 / 심해)을 prev/next로 넘겨 본다.
// 스테이지 블록을 누르면 StagePopup이 뜨고, "전투 시작"에서 onStartBattle(info)를 부른다. (1-1, 1-2 선택 가능. 선행 스테이지를 클리어하지 않았으면 잠금 알림이 뜬다.)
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

    // 1-2 블록 터치 영역
    private val block12 = PressArea { x, y ->
        val dx = (x - BLOCK12_X) / BLOCK12_RX
        val dy = (y - BLOCK12_Y) / BLOCK12_RY
        dx * dx + dy * dy <= 1f
    }

    // 1-3 블록 터치 영역
    private val block13 = PressArea { x, y ->
        val dx = (x - BLOCK13_X) / BLOCK13_RX
        val dy = (y - BLOCK13_Y) / BLOCK13_RY
        dx * dx + dy * dy <= 1f
    }

    // 2-1 블록 터치 영역 (둘째 페이지)
    private val block21 = PressArea { x, y ->
        val dx = (x - BLOCK21_X) / BLOCK21_RX
        val dy = (y - BLOCK21_Y) / BLOCK21_RY
        dx * dx + dy * dy <= 1f
    }

    // 행동력 표시: 오른쪽 위
    private val staminaHud = StaminaHud(WORLD_WIDTH - MARGIN - StaminaHud.WIDTH, MARGIN)

    // 열려 있는 팝업 (없으면 null)
    private var popup: StagePopup? = null

    // 잠긴 스테이지를 눌렀을 때 위에 잠깐 뜨는 알림
    private var noticeTime = 0f           // 남은 시간 (0 = 안 보임)
    private var noticeStage = ""          // 먼저 클리어해야 하는 스테이지 id
    private val noticeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(225, 18, 40, 70) }
    private val noticeLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 214, 120)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val lockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 214, 120) }
    private val lockHolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(18, 40, 70) }
    private val lockShacklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 214, 120)
        style = Paint.Style.STROKE
        strokeWidth = 9f
    }
    private val noticeTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 214, 120)
        textSize = 40f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.LEFT
    }
    private val noticeBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 32f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.LEFT
    }

    init {
        updateNavVisibility()
    }

    private fun openPopup(info: StageInfo) {
        popup = StagePopup(
            info,
            onStart = {
                // 전투를 시작하려면 행동력이 든다. 모자라면 팝업에 안내만 띄운다.
                if (PlayerData.spendStamina(info.staminaCost)) onStartBattle(info) else popup?.showShortage()
            },
            onClose = { popup = null }
        )
    }

    // 선행 스테이지를 클리어하지 않았으면 팝업 대신 알림을 띄운다.
    private fun tryOpen(info: StageInfo) {
        val need = info.requires
        if (need != null && !PlayerData.isCleared(need)) {
            noticeStage = need
            noticeTime = NOTICE_SECONDS
        } else {
            openPopup(info)
        }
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
        staminaHud.update(dt)
        popup?.update(dt)
        if (noticeTime > 0f) noticeTime = max(0f, noticeTime - dt)
    }

    // 잠금 알림: 자물쇠 + 두 줄 문구. 뜰 때 좌우로 살짝 떨리고, 끝에서 서서히 사라진다.
    private fun drawNotice(g: Gfx) {
        if (noticeTime <= 0f) return
        val t = NOTICE_SECONDS - noticeTime
        val alpha = min(1f, t / 0.12f) * min(1f, noticeTime / 0.4f)
        val shake = sin(t * 55f) * 12f * max(0f, 1f - t / 0.35f)
        val w = 820f
        val h = 128f
        val l = (WORLD_WIDTH - w) / 2f + shake
        val top = 70f
        dst.set(l, top, l + w, top + h)
        noticeBgPaint.alpha = (225 * alpha).toInt()
        noticeLinePaint.alpha = (255 * alpha).toInt()
        g.roundRect(dst, 28f, noticeBgPaint)
        g.roundRect(dst, 28f, noticeLinePaint)

        // 자물쇠
        val lx = l + 74f
        val ly = top + h / 2f
        lockPaint.alpha = (255 * alpha).toInt()
        lockHolePaint.alpha = (255 * alpha).toInt()
        lockShacklePaint.alpha = (255 * alpha).toInt()
        dst.set(lx - 22f, ly - 38f, lx + 22f, ly + 6f)
        g.arc(dst, 180f, 180f, lockShacklePaint)
        g.roundRect(lx - 32f, ly - 8f, lx + 32f, ly + 38f, 9f, lockPaint)
        g.circle(lx, ly + 11f, 6f, lockHolePaint)
        g.rect(lx - 2.5f, ly + 12f, lx + 2.5f, ly + 26f, lockHolePaint)

        noticeTitlePaint.alpha = (255 * alpha).toInt()
        noticeBodyPaint.alpha = (255 * alpha).toInt()
        g.text("아직 잠겨 있는 바다예요", l + 140f, top + 52f, noticeTitlePaint)
        g.text("스테이지 $noticeStage 클리어 후에 입장할 수 있어요!", l + 140f, top + 98f, noticeBodyPaint)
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

        if (block21.pressed && pos == 1f) {
            g.oval(
                BLOCK21_X - BLOCK21_RX, BLOCK21_Y - BLOCK21_RY,
                BLOCK21_X + BLOCK21_RX, BLOCK21_Y + BLOCK21_RY, glowPaint
            )
        }

        staminaHud.draw(g)
        drawNotice(g)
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

        // 페이지가 멈춘 첫 페이지에서만 블록을 누를 수 있다. 아직 클리어하지 않은 스테이지는 알림만 뜬다.
        if (page == 0 && pos == 0f) {
            if (block11.onTouch(action, x, y)) tryOpen(Stages.stage1_1)
            if (block12.onTouch(action, x, y)) tryOpen(Stages.stage1_2)
            if (block13.onTouch(action, x, y)) tryOpen(Stages.stage1_3)
        } else if (page == 1 && pos == 1f) {
            if (block21.onTouch(action, x, y)) tryOpen(Stages.stage2_1)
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

        // 1-2 블록
        const val BLOCK12_X = 655f
        const val BLOCK12_Y = 558f
        const val BLOCK12_RX = 150f
        const val BLOCK12_RY = 88f

        // 1-3 블록 (배경 그림의 1-3 발판 자리)
        const val BLOCK13_X = 971f
        const val BLOCK13_Y = 345f
        const val BLOCK13_RX = 150f
        const val BLOCK13_RY = 88f

        // 2-1 블록 (둘째 페이지, 배경 그림의 2-1 발판 자리)
        const val BLOCK21_X = 992f
        const val BLOCK21_Y = 226f
        const val BLOCK21_RX = 125f
        const val BLOCK21_RY = 62f

        const val NOTICE_SECONDS = 2.4f
    }
}
