package mobile.example.bluewave.game.scene

import mobile.example.bluewave.game.core.Gfx
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import mobile.example.bluewave.R
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.CharacterData
import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.Grade
import mobile.example.bluewave.game.effect.GradeParticles
import mobile.example.bluewave.game.effect.SeaLife
import mobile.example.bluewave.game.component.ImageButton
import mobile.example.bluewave.game.component.PressArea

// 수호자 강화 화면. 등급 탭을 고르면 해당 등급의 수호자가 왼쪽 목록에 카드로 나오고,
// 카드를 누르면 오른쪽 패널에 전신이 나온다. 두 패널 안에는 물고기/기포/등급 파티클 연출이 있다.
// 배경 그림에 탭, 패널, 강화 버튼이 포함되어 있다. (레벨/능력치 표시와 실제 강화는 아직 없고, "강화하기"는 누름 효과만 있음)
class UpgradeScene(private val onBack: () -> Unit) : Scene {

    private val bg = Assets.bitmap(R.drawable.background_upgrade)
    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private var time = 0f

    // 배경 그림(2000x1116 기준) 좌표를 월드 좌표 칸으로 바꾼다.
    private fun box(l: Float, t: Float, r: Float, b: Float) =
        RectF(l / 2000f * WORLD_WIDTH, t / 1116f * WORLD_HEIGHT, r / 2000f * WORLD_WIDTH, b / 1116f * WORLD_HEIGHT)

    // 목록/상세 패널 안쪽 (연출은 이 안에서만 보인다)
    private val listArea = box(118f, 318f, 1266f, 1026f)
    private val detailArea = box(1388f, 222f, 1892f, 880f)
    private val enhanceRect = box(1415f, 890f, 1880f, 1045f)

    // 등급 탭 (기본 / 희귀 / 영웅 / 전설)
    private val tabRects = listOf(
        box(125f, 232f, 385f, 302f),
        box(405f, 232f, 668f, 302f),
        box(688f, 232f, 950f, 302f),
        box(990f, 232f, 1253f, 302f)
    )
    private val tabAreas = tabRects.map { r -> PressArea { x, y -> r.contains(x, y) } }
    private val enhanceArea = PressArea { x, y -> enhanceRect.contains(x, y) }

    // 처음에는 수호자가 있는 첫 등급을 보여 준다.
    private var selected = Grade.entries.indexOfFirst { Characters.owned(it).isNotEmpty() }.coerceAtLeast(0)

    private class Card(val data: CharacterData, val rect: RectF) {
        val area = PressArea { x, y -> rect.contains(x, y) }
    }

    private var cards: List<Card> = emptyList()
    private var chosen: CharacterData? = null  // 선택한 수호자

    private val seaLife = SeaLife(listOf(listArea, detailArea), intArrayOf(4, 2), intArrayOf(10, 6))
    private val particles = GradeParticles(listOf(listArea, detailArea))

    private val back = ImageButton(
        Assets.bitmap(R.drawable.interface_button_back), MARGIN + BACK_SIZE / 2f, MARGIN + BACK_SIZE / 2f, BACK_SIZE
    ) { onBack() }

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(4, 24, 44) }
    private val tabGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; alpha = 90 }

    private val cardBack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 25, 45); alpha = 150 }
    private val cardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val cardStrip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 20, 38); alpha = 190 }
    private val cardRect = RectF()
    private val stripRect = RectF()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; alpha = 70 }
    private val nameText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
    }
    private val hintText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 190
        textSize = 30f
        textAlign = Paint.Align.CENTER
    }

    init {
        particles.setGrade(Grade.entries[selected])
        buildCards()
    }

    // 선택한 등급의 수호자를 카드로 배치한다. (왼쪽 위부터 채움)
    private fun buildCards() {
        val owned = Characters.owned(Grade.entries[selected])
        val cols = ((listArea.width() - CARD_PAD * 2 + CARD_GAP) / (CARD_SIZE + CARD_GAP)).toInt().coerceAtLeast(1)
        cards = owned.mapIndexed { i, data ->
            val l = listArea.left + CARD_PAD + (i % cols) * (CARD_SIZE + CARD_GAP)
            val t = listArea.top + CARD_PAD + (i / cols) * (CARD_SIZE + CARD_GAP)
            Card(data, RectF(l, t, l + CARD_SIZE, t + CARD_SIZE))
        }
    }

    override fun update(dt: Float) {
        time += dt
        seaLife.update(dt)
        particles.update(dt)
    }

    override fun draw(g: Gfx) {
        dst.set(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT)
        g.bitmap(bg, null, dst, bgPaint)

        seaLife.draw(g)
        particles.draw(g)

        if (cards.isEmpty()) {
            g.text("이 등급의 수호자가 아직 없어요", listArea.centerX(), listArea.centerY(), hintText, shadow = true)
        }
        for (c in cards) drawCard(g, c)
        drawDetail(g)
        drawTabs(g)

        if (enhanceArea.pressed) g.roundRect(enhanceRect, 40f, pressPaint)
        back.draw(g)
    }

    // 카드: 초상화 + 아래 이름 띠. 선택한 카드는 등급 색 테두리가 빛난다.
    private fun drawCard(g: Gfx, c: Card) {
        val grade = c.data.grade
        val isChosen = c.data === chosen
        val half = CARD_SIZE / 2f * (if (c.area.pressed) 0.95f else 1f)
        cardRect.set(c.rect.centerX() - half, c.rect.centerY() - half, c.rect.centerX() + half, c.rect.centerY() + half)

        g.roundRect(cardRect, CARD_RADIUS, cardBack)

        g.save()
        g.clipRoundRect(cardRect, CARD_RADIUS)   // 초상화를 카드 모서리에 맞춰 자른다.
        g.bitmap(Assets.bitmap(c.data.portrait), null, cardRect, bgPaint)
        stripRect.set(cardRect.left, cardRect.bottom - STRIP_H, cardRect.right, cardRect.bottom)
        g.rect(stripRect, cardStrip)
        nameText.textSize = 24f
        g.text(c.data.name, cardRect.centerX(), cardRect.bottom - 10f, nameText, shadow = true)
        g.restore()

        cardBorder.color = grade.color
        cardBorder.strokeWidth = if (isChosen) 8f else 5f
        cardBorder.alpha = 255
        g.roundRect(cardRect, CARD_RADIUS, cardBorder)
        if (isChosen) {
            val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.4f)
            cardBorder.strokeWidth = 4f
            cardBorder.alpha = (60 + 120 * pulse).toInt()
            g.roundRect(cardRect.left - 6f, cardRect.top - 6f, cardRect.right + 6f, cardRect.bottom + 6f, CARD_RADIUS + 4f, cardBorder)
        }
    }

    // 오른쪽 패널: 선택한 수호자의 전신과 이름 (선택 전에는 안내 문구)
    private fun drawDetail(g: Gfx) {
        val c = chosen
        if (c == null) {
            g.text("수호자를 선택해 주세요", detailArea.centerX(), detailArea.centerY(), hintText, shadow = true)
            return
        }
        val bmp = Assets.bitmap(c.fullBody)
        val availW = detailArea.width() - 40f
        val availH = detailArea.height() - 130f   // 이름 띠 자리
        val scale = min(availW / bmp.width, availH / bmp.height)
        val w = bmp.width * scale
        val h = bmp.height * scale
        val cx = detailArea.centerX()
        val feet = detailArea.bottom - 100f

        cardRect.set(cx - w * 0.32f, feet - 12f, cx + w * 0.32f, feet + 12f)
        g.oval(cardRect, shadowPaint)   // 그림자

        // 숨 쉬듯 발 기준으로 늘었다 줄어든다.
        g.save()
        g.scale(1f, 1f + 0.012f * sin(time * 2.2f), cx, feet)
        dst.set(cx - w / 2f, feet - h, cx + w / 2f, feet)
        g.bitmap(bmp, null, dst, bgPaint)
        g.restore()

        stripRect.set(detailArea.left + 14f, detailArea.bottom - 84f, detailArea.right - 14f, detailArea.bottom - 14f)
        g.roundRect(stripRect, 18f, cardStrip)
        nameText.textSize = 34f
        g.text(c.name, stripRect.centerX(), stripRect.top + 36f, nameText, shadow = true)
        nameText.textSize = 22f
        nameText.color = c.grade.color
        g.text(c.grade.label, stripRect.centerX(), stripRect.top + 62f, nameText, shadow = true)
        nameText.color = Color.WHITE
    }

    // 선택하지 않은 탭은 어둡게, 선택한 탭은 등급 색 테두리를 깜빡인다.
    private fun drawTabs(g: Gfx) {
        for ((i, r) in tabRects.withIndex()) {
            if (i != selected) {
                dimPaint.alpha = 110
                g.roundRect(r, 20f, dimPaint)
            }
        }
        val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.4f)
        tabGlow.color = Grade.entries[selected].color
        tabGlow.alpha = (150 + 100 * pulse).toInt()
        val r = tabRects[selected]
        g.roundRect(r.left - 3f, r.top - 3f, r.right + 3f, r.bottom + 3f, 22f, tabGlow)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        back.onTouch(action, x, y)
        enhanceArea.onTouch(action, x, y)
        for ((i, area) in tabAreas.withIndex()) {
            if (area.onTouch(action, x, y)) selectGrade(i)
        }
        for (c in cards) {
            if (c.area.onTouch(action, x, y)) chosen = c.data
        }
    }

    private fun selectGrade(index: Int) {
        if (index == selected) return
        selected = index
        chosen = null
        buildCards()
        val grade = Grade.entries[index]
        particles.setGrade(grade)
        val tab = tabRects[index]
        particles.burst(tab.centerX(), tab.centerY(), grade)
    }

    private companion object {
        const val MARGIN = 36f
        const val BACK_SIZE = 104f

        const val CARD_SIZE = 150f      // 카드 한 변
        const val CARD_GAP = 22f
        const val CARD_PAD = 28f        // 목록 패널 안쪽 여백
        const val CARD_RADIUS = 18f
        const val STRIP_H = 36f         // 이름 띠 높이
    }
}
