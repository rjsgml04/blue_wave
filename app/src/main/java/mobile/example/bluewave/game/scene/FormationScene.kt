package mobile.example.bluewave.game.scene

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import mobile.example.bluewave.R
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.component.Ui
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.data.CharacterData
import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.Formation
import mobile.example.bluewave.game.data.Grade
import mobile.example.bluewave.game.data.PlayerData
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// 전투 편성 화면. 위쪽 5칸 = 전투 소환 칸, 아래 목록 = 수호자 카드, 오른쪽 = 선택한 수호자 정보.
// 카드를 눌러 선택하고 "편성/해제" 버튼이나 빈 슬롯으로 배치한다. 바꿀 때마다 저장한다.
class FormationScene(private val exit: () -> Unit) : Scene {

    // 카드 그림 안쪽(초상화)과 아래 이름 띠의 위치 (그림 크기 대비 0~1)
    private class CardStyle(val bmp: Bitmap, val l: Float, val t: Float, val r: Float, val b: Float, val stripT: Float, val stripB: Float)

    private val back = Ui.backButton(exit)
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)

    private val panel = Assets.bitmap(R.drawable.interface_form_panel)
    private val sidePanel = Assets.bitmap(R.drawable.interface_form_side_panel)
    private val ribbon = Assets.bitmap(R.drawable.interface_form_ribbon)
    private val slotEmpty = Assets.bitmap(R.drawable.interface_form_slot_empty)
    private val slotFilled = Assets.bitmap(R.drawable.interface_form_slot_filled)
    private val lock = Assets.bitmap(R.drawable.interface_form_slot_locked)
    private val select = Assets.bitmap(R.drawable.interface_form_select)
    private val cardStyles = mapOf(
        Grade.BASIC to CardStyle(Assets.bitmap(R.drawable.interface_form_card_basic), 0.12f, 0.08f, 0.88f, 0.74f, 0.77f, 0.90f),
        Grade.RARE to CardStyle(Assets.bitmap(R.drawable.interface_form_card_rare), 0.12f, 0.08f, 0.88f, 0.74f, 0.77f, 0.90f),
        Grade.HERO to CardStyle(Assets.bitmap(R.drawable.interface_form_card_hero), 0.12f, 0.08f, 0.88f, 0.74f, 0.77f, 0.90f),
        Grade.LEGEND to CardStyle(Assets.bitmap(R.drawable.interface_form_card_legend), 0.17f, 0.07f, 0.77f, 0.78f, 0.80f, 0.92f)
    )
    private val btnGreen = Assets.bitmap(R.drawable.interface_form_btn_green)
    private val btnOrange = Assets.bitmap(R.drawable.interface_form_btn_orange)
    private val btnGray = Assets.bitmap(R.drawable.interface_form_btn_gray)

    // 보유한 수호자 먼저, 등급 높은 순
    private val cards = Characters.all
        .sortedWith(compareByDescending<CharacterData> { it.unlocked }.thenByDescending { it.grade.ordinal })
    private val formation = PlayerData.formation()
    private var selected: CharacterData = formation.ids.firstNotNullOfOrNull { id -> id?.let { Characters.byId(it) } } ?: cards.first()

    private val panelRect = RectF(40f, 335f, 1240f, 782f)
    private val slotRects = List(Formation.SIZE) { i ->
        val l = SLOT_LEFT + i * (SLOT_SIZE + SLOT_GAP)
        RectF(l, SLOT_TOP, l + SLOT_SIZE, SLOT_TOP + SLOT_SIZE)
    }
    // 카드 목록: 세로로 끌어 넘긴다. (보이는 곳은 viewRect 안)
    private val viewRect = RectF(GRID_LEFT - 10f, VIEW_TOP, GRID_LEFT + GRID_COLS * CARD_W + (GRID_COLS - 1) * CARD_GAP + 10f, VIEW_BOTTOM)
    private val cardRows = (cards.size + GRID_COLS - 1) / GRID_COLS
    private val maxScroll = max(0f, cardRows * (CARD_H + CARD_GAP) - CARD_GAP - (VIEW_BOTTOM - GRID_TOP))
    private var scroll = 0f
    private var dragging = false
    private var dragMoved = false
    private var dragStartY = 0f
    private var lastY = 0f
    private var downCard = -1       // 누르기 시작한 카드 (-1 = 없음)
    private val cardRect = RectF()

    // i번째 카드의 지금 자리 (스크롤 반영)
    private fun cardRect(i: Int): RectF {
        val l = GRID_LEFT + (i % GRID_COLS) * (CARD_W + CARD_GAP)
        val t = GRID_TOP + (i / GRID_COLS) * (CARD_H + CARD_GAP) - scroll
        return cardRect.apply { set(l, t, l + CARD_W, t + CARD_H) }
    }

    private fun cardAt(x: Float, y: Float): Int {
        if (!viewRect.contains(x, y)) return -1
        for (i in cards.indices) if (cardRect(i).contains(x, y)) return i
        return -1
    }
    private val buttonRect = RectF(SIDE_CX - 110f, 650f, SIDE_CX + 110f, 730f)

    private val slotAreas = slotRects.map { r -> PressArea { x, y -> r.contains(x, y) } }
    private val buttonArea = PressArea { x, y -> buttonRect.contains(x, y) }

    private val dst = RectF()
    private val src = Rect()
    private var time = 0f
    private var toast = ""
    private var toastTime = 0f

    private fun equipped(c: CharacterData) = formation.has(c.id)

    private fun save() = PlayerData.setFormation(formation)

    private fun showToast(msg: String) {
        toast = msg
        toastTime = TOAST_SECONDS
    }

    private fun equip(c: CharacterData) {
        if (formation.equip(c.id)) save() else if (!equipped(c)) showToast("슬롯이 가득 찼어요. 해제한 뒤 편성하세요")
    }

    private fun unequip(c: CharacterData) {
        if (formation.unequip(c.id)) save() else showToast("최소 1명은 편성해야 해요")
    }

    override fun update(dt: Float) {
        time += dt
        if (toastTime > 0f) toastTime -= dt
    }

    // ───────── 그리기 ─────────

    override fun draw(g: Gfx) {
        Ui.dimBackground(g, R.drawable.background_battle_stage_2, 120)
        back.draw(g)

        dst.set(RIBBON_CX - RIBBON_W / 2f, 8f, RIBBON_CX + RIBBON_W / 2f, 8f + RIBBON_W * ribbon.height / ribbon.width)
        g.bitmap(ribbon, null, dst, imgPaint)
        Ui.text(g, "수호자 편성", RIBBON_CX, 8f + dst.height() * 0.36f, 34f, Color.rgb(70, 45, 20), shadow = false)

        for (i in 0 until Formation.SIZE) drawSlot(g, i)
        Ui.text(g, "카드를 눌러 고르고, 편성 버튼이나 빈 슬롯으로 배치하세요", 640f, 308f, 20f, Color.rgb(200, 232, 250))

        Ui.nineSlice(g, panel, panelRect.left, panelRect.top, panelRect.right, panelRect.bottom, 130, 70f)
        g.save()
        g.clipRect(viewRect)
        for ((i, c) in cards.withIndex()) {
            val r = cardRect(i)
            if (r.bottom < VIEW_TOP || r.top > VIEW_BOTTOM) continue   // 보이지 않는 줄은 건너뜀
            drawCard(g, c, r, downCard == i && !dragMoved)
        }
        g.restore()
        if (maxScroll > 0f) drawScrollBar(g)

        drawDetail(g)

        if (toastTime > 0f) {
            val a = min(1f, toastTime / 0.4f)
            Ui.box(g, 800f - 230f, 740f, 800f + 230f, 790f, 25f, Color.argb((230 * a).toInt(), 4, 24, 44))
            Ui.text(g, toast, 800f, 765f, 26f, Color.argb((255 * a).toInt(), 255, 255, 255))
        }
    }

    // 목록 오른쪽의 스크롤 막대
    private fun drawScrollBar(g: Gfx) {
        val trackH = VIEW_BOTTOM - VIEW_TOP
        val barH = trackH * trackH / (trackH + maxScroll)
        val top = VIEW_TOP + (trackH - barH) * (scroll / maxScroll)
        val x = viewRect.right + 12f
        Ui.box(g, x - 4f, VIEW_TOP, x + 4f, VIEW_BOTTOM, 4f, Color.argb(70, 0, 20, 40))
        Ui.box(g, x - 4f, top, x + 4f, top + barH, 4f, Color.argb(210, 160, 225, 250))
    }

    // 초상화(정사각형)를 box 모양에 맞춰 가운데를 잘라 그린다.
    private fun drawPortrait(g: Gfx, c: CharacterData, box: RectF) {
        val bmp = Assets.bitmap(c.portrait)
        val boxAspect = box.width() / box.height()
        val bmpAspect = bmp.width.toFloat() / bmp.height
        if (boxAspect > bmpAspect) {
            val h = (bmp.width / boxAspect).toInt()
            src.set(0, (bmp.height - h) / 2, bmp.width, (bmp.height + h) / 2)
        } else {
            val w = (bmp.height * boxAspect).toInt()
            src.set((bmp.width - w) / 2, 0, (bmp.width + w) / 2, bmp.height)
        }
        g.bitmap(bmp, src, box, imgPaint)
    }

    // 선택 표시: 모서리 그림을 두 번(180도 돌려) 겹쳐 네 모서리를 채운다.
    private fun drawSelect(g: Gfx, r: RectF, grow: Float) {
        val pulse = 0.65f + 0.35f * sin(time * 5f)
        imgPaint.alpha = (255 * pulse).toInt()
        dst.set(r.left - grow, r.top - grow, r.right + grow, r.bottom + grow)
        g.bitmap(select, null, dst, imgPaint)
        g.save()
        g.rotate(180f, dst.centerX(), dst.centerY())
        g.bitmap(select, null, dst, imgPaint)
        g.restore()
        imgPaint.alpha = 255
    }

    private fun drawSlot(g: Gfx, i: Int) {
        val r = slotRects[i]
        val c = formation[i]?.let { Characters.byId(it) }
        if (c == null) {
            g.bitmap(slotEmpty, null, r, imgPaint)
        } else {
            dst.set(r.left - 6f, r.top - 6f, r.right + 6f, r.bottom + 6f)
            g.bitmap(slotFilled, null, dst, imgPaint)
            val inset = SLOT_SIZE * 0.2f
            dst.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
            drawPortrait(g, c, dst)
            Ui.box(g, r.right - 36f, r.bottom - 22f, r.right - 6f, r.bottom - 4f, 8f, Color.argb(200, 4, 24, 44))
            Ui.text(g, c.summonCost.toString(), r.right - 21f, r.bottom - 13f, 15f)
        }
        if (slotAreas[i].pressed) {
            shade.color = Color.argb(70, 0, 0, 0)
            g.roundRect(r, 10f, shade)
        }
        if (c != null && c == selected) drawSelect(g, r, 10f)
        Ui.text(g, "${i + 1}", r.left + 12f, r.top + 12f, 16f, Color.argb(220, 255, 255, 255))
    }

    private fun drawCard(g: Gfx, c: CharacterData, cell: RectF, pressed: Boolean) {
        val st = cardStyles.getValue(c.grade)
        // 카드 그림은 등급마다 가로 비율이 달라서(전설은 날개) 칸 높이에 맞춰 가운데에 놓는다.
        val h = cell.height()
        val w = h * st.bmp.width / st.bmp.height
        val card = RectF(cell.centerX() - w / 2f, cell.top, cell.centerX() + w / 2f, cell.bottom)
        g.bitmap(st.bmp, null, card, imgPaint)

        val box = RectF(card.left + st.l * w, card.top + st.t * h, card.left + st.r * w, card.top + st.b * h)
        drawPortrait(g, c, box)
        Ui.text(g, c.name, card.left + (st.l + st.r) / 2f * w, card.top + (st.stripT + st.stripB) / 2f * h, 15f, Color.rgb(20, 40, 60), shadow = false)

        if (!c.unlocked) {
            shade.color = Color.argb(170, 0, 10, 24)
            g.roundRect(box, 6f, shade)
            dst.set(box.centerX() - 26f, box.centerY() - 26f, box.centerX() + 26f, box.centerY() + 26f)
            g.bitmap(lock, null, dst, imgPaint)
        } else if (equipped(c)) {
            Ui.box(g, box.left + 4f, box.top + 4f, box.left + 44f, box.top + 24f, 9f, Color.rgb(60, 180, 70), Color.WHITE, 1.5f)
            Ui.text(g, "출전", box.left + 24f, box.top + 14f, 14f)
        }
        if (pressed) {
            shade.color = Color.argb(70, 0, 0, 0)
            g.roundRect(card, 10f, shade)
        }
        if (c == selected) drawSelect(g, card, 8f)
    }

    // 오른쪽: 선택한 수호자의 전신, 이름, 능력치, 편성 버튼
    private fun drawDetail(g: Gfx) {
        val c = selected
        val sh = sidePanel.height.toFloat()
        val h = SIDE_H
        val w = sidePanel.width * h / sh
        dst.set(SIDE_CX - w / 2f, SIDE_TOP, SIDE_CX + w / 2f, SIDE_TOP + h)
        g.bitmap(sidePanel, null, dst, imgPaint)

        Ui.image(g, c.fullBody, SIDE_CX, 215f, 190f, 170f)
        Ui.text(g, c.name, SIDE_CX, 335f, 28f)
        Ui.text(g, c.grade.label, SIDE_CX, 366f, 20f, c.grade.color)

        val s = c.stats.scaled(PlayerData.characterScale(c.id))
        val rows = listOf(
            R.drawable.interface_form_icon_hp to "체력  ${s.maxHp}",
            R.drawable.interface_form_icon_attack to "공격  ${s.attack}",
            R.drawable.interface_form_icon_range to "사거리  ${s.range.toInt()}",
            R.drawable.interface_form_icon_speed to "속도  ${s.speed.toInt()}",
            R.drawable.interface_form_icon_cost to "소환  ${c.summonCost}",
            R.drawable.interface_form_icon_cooldown to "쿨타임  ${c.summonCooldown.toInt()}초"
        )
        for ((i, row) in rows.withIndex()) {
            val y = 412f + i * 38f
            Ui.image(g, row.first, SIDE_CX - 88f, y, 30f, 30f)
            Ui.text(g, row.second, SIDE_CX - 60f, y, 22f, Color.WHITE, Paint.Align.LEFT)
        }

        val (bmp, label) = when {
            !c.unlocked -> btnGray to "미보유"
            equipped(c) -> btnOrange to "해제"
            else -> btnGreen to "편성"
        }
        val press = if (buttonArea.pressed) 0.94f else 1f
        dst.set(buttonRect.centerX() - buttonRect.width() / 2f * press, buttonRect.centerY() - buttonRect.height() / 2f * press,
            buttonRect.centerX() + buttonRect.width() / 2f * press, buttonRect.centerY() + buttonRect.height() / 2f * press)
        g.bitmap(bmp, null, dst, imgPaint)
        Ui.text(g, label, buttonRect.centerX(), buttonRect.centerY() - 2f, 30f)
    }

    // ───────── 터치 ─────────

    override fun onBack(): Boolean {
        exit()
        return true
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        back.onTouch(action, x, y)
        when (action) {
            MotionEvent.ACTION_DOWN -> if (viewRect.contains(x, y)) {
                dragging = true
                dragMoved = false
                dragStartY = y
                lastY = y
                downCard = cardAt(x, y)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                if (abs(y - dragStartY) > DRAG_SLOP) dragMoved = true
                if (dragMoved) scroll = (scroll - (y - lastY)).coerceIn(0f, maxScroll)
                lastY = y
            }
            MotionEvent.ACTION_UP -> if (dragging) {
                if (!dragMoved && downCard >= 0 && cardAt(x, y) == downCard) selected = cards[downCard]   // 짧게 눌러야 고른다.
                dragging = false
                downCard = -1
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                downCard = -1
            }
        }
        for ((i, area) in slotAreas.withIndex()) {
            if (!area.onTouch(action, x, y)) continue
            val id = formation[i]
            if (id != null) {
                selected = Characters.byId(id) ?: selected          // 채워진 슬롯: 그 수호자를 고른다.
            } else if (selected.unlocked && formation.place(i, selected.id)) {
                save()                                              // 빈 슬롯: 고른 수호자를 넣는다. (다른 칸에 있으면 옮긴다.)
            }
        }
        if (buttonArea.onTouch(action, x, y)) {
            when {
                !selected.unlocked -> {}
                equipped(selected) -> unequip(selected)
                else -> equip(selected)
            }
        }
    }

    private companion object {
        const val RIBBON_CX = 800f
        const val RIBBON_W = 400f
        const val SLOT_SIZE = 112f
        const val SLOT_GAP = 20f
        const val SLOT_TOP = 170f
        const val SLOT_LEFT = 640f - (5 * SLOT_SIZE + 4 * SLOT_GAP) / 2f
        const val GRID_COLS = 8
        const val CARD_W = 108f
        const val CARD_H = 144f
        const val CARD_GAP = 14f
        const val GRID_LEFT = 640f - (GRID_COLS * CARD_W + (GRID_COLS - 1) * CARD_GAP) / 2f
        const val GRID_TOP = 410f
        const val VIEW_TOP = 398f        // 카드 목록이 보이는 세로 범위
        const val VIEW_BOTTOM = 764f
        const val DRAG_SLOP = 14f        // 이만큼 움직이면 누름이 아니라 끌기
        const val SIDE_CX = 1418f
        const val SIDE_TOP = 98f
        const val SIDE_H = 680f
        const val TOAST_SECONDS = 1.6f
    }
}
