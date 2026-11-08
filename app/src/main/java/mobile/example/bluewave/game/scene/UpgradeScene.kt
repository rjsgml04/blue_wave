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
import mobile.example.bluewave.game.data.BaseUpgrade
import mobile.example.bluewave.game.data.CastleAttack
import mobile.example.bluewave.game.data.CharacterData
import mobile.example.bluewave.game.data.Characters
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.Grade
import mobile.example.bluewave.game.data.PlayerData
import mobile.example.bluewave.game.effect.GradeParticles
import mobile.example.bluewave.game.effect.SeaLife
import mobile.example.bluewave.game.component.CurrencyHud
import mobile.example.bluewave.game.component.CurrencyIcon
import mobile.example.bluewave.game.component.ImageButton
import mobile.example.bluewave.game.component.PressArea

// 강화 화면. 목록 맨 위의 "수호자" / "성" / "성 공격" 탭으로 대상을 고른다.
//  - 수호자 탭: 등급 탭(기본/희귀/영웅/전설)에 맞는 수호자가 카드로 나온다.
//  - 성 탭: 기지 강화 항목(BaseUpgrade: 조개 생산 속도 / 조개 총량 / 성 체력 ...)이 카드로 나온다.
//  - 성 공격 탭: 성 공격 종류(CastleAttack: 파도/번개 ...)가 카드로 나온다. 카드를 누르면 바로 장착된다.
// 카드를 누르면 오른쪽 패널에 내용이 나오고, "강화하기"를 누르면 산호를 쓰고 레벨이 오른다. (등급 탭, 패널, 버튼은 배경 그림)
// 수호자 레벨은 소환되는 유닛의 체력/공격에, 기지 레벨은 다음 전투에 반영된다.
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
    private var chosen: CharacterData? = null  // 선택한 수호자 (chosenBase와 둘 중 하나만 선택된다)
    private var chosenBase: BaseUpgrade? = null  // 선택한 기지 강화 항목

    // "수호자" / "성" / "성 공격" 탭: 목록 맨 위. 지금 보고 있는 탭은 mode (TAB_GUARDIAN / TAB_CASTLE / TAB_ATTACK).
    private var mode = TAB_GUARDIAN
    private val modeRects = List(3) { i ->
        val l = listArea.left + CARD_PAD + i * (MODE_W + MODE_GAP)
        RectF(l, listArea.top + 12f, l + MODE_W, listArea.top + 12f + MODE_H)
    }
    private val modeLabels = listOf("수호자", "성", "성 공격")
    private val modeAreas = modeRects.map { r -> PressArea { x, y -> r.contains(x, y) } }

    // 성 탭의 기지 강화 카드: 탭 아래에 가로 BASE_COLS개씩 채운다. (항목이 늘면 아래 줄로 내려간다)
    private val baseRects = List(BaseUpgrade.entries.size) { i ->
        val w = (listArea.width() - CARD_PAD * 2 - BASE_GAP * (BASE_COLS - 1)) / BASE_COLS
        val l = listArea.left + CARD_PAD + (i % BASE_COLS) * (w + BASE_GAP)
        val t = listArea.top + CARD_PAD + TAB_ROW_H + (i / BASE_COLS) * (BASE_H + BASE_GAP)
        RectF(l, t, l + w, t + BASE_H)
    }
    private val baseAreas = baseRects.map { r -> PressArea { x, y -> r.contains(x, y) } }

    // 성 공격 탭의 종류 카드: 가로 BASE_COLS개씩 채운다. (종류가 늘면 아래 줄로 내려간다)
    private var attackType = PlayerData.castleAttackType()
    private val attackRects = List(CastleAttack.entries.size) { i ->
        val w = (listArea.width() - CARD_PAD * 2 - BASE_GAP * (BASE_COLS - 1)) / BASE_COLS
        val l = listArea.left + CARD_PAD + (i % BASE_COLS) * (w + BASE_GAP)
        val t = listArea.top + CARD_PAD + TAB_ROW_H + (i / BASE_COLS) * (BASE_H + BASE_GAP)
        RectF(l, t, l + w, t + BASE_H)
    }
    private val attackAreas = attackRects.map { r -> PressArea { x, y -> r.contains(x, y) } }
    private var chosenAttack: CastleAttack? = null  // 오른쪽 패널에 보여 줄 공격 종류

    private val seaLife = SeaLife(listOf(listArea, detailArea), intArrayOf(4, 2), intArrayOf(10, 6))
    private val particles = GradeParticles(listOf(listArea, detailArea))

    private val back = ImageButton(
        Assets.bitmap(R.drawable.interface_button_back), MARGIN + BACK_SIZE / 2f, MARGIN + BACK_SIZE / 2f, BACK_SIZE
    ) { onBack() }

    private val hud = CurrencyHud(listOf(Currency.CORAL), WORLD_WIDTH - MARGIN - CurrencyHud.widthFor(1), MARGIN)
    private var toastText = ""
    private var toastTime = 0f
    private val toastRect = RectF(listArea.centerX() - 220f, 330f, listArea.centerX() + 220f, 394f)
    private val toastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 36f
        textAlign = Paint.Align.CENTER
    }

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(4, 24, 44) }
    private val tabGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; alpha = 90 }
    private val uiFill = Paint(Paint.ANTI_ALIAS_FLAG)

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
            val t = listArea.top + CARD_PAD + TAB_ROW_H + (i / cols) * (CARD_SIZE + CARD_GAP)
            Card(data, RectF(l, t, l + CARD_SIZE, t + CARD_SIZE))
        }
    }

    override fun update(dt: Float) {
        time += dt
        if (toastTime > 0f) toastTime -= dt
        seaLife.update(dt)
        particles.update(dt)
    }

    override fun draw(g: Gfx) {
        dst.set(0f, 0f, WORLD_WIDTH, WORLD_HEIGHT)
        g.bitmap(bg, null, dst, bgPaint)

        seaLife.draw(g)
        particles.draw(g)

        drawModeTabs(g)
        if (mode == TAB_CASTLE) {
            drawBaseButtons(g)
        } else if (mode == TAB_ATTACK) {
            drawAttackChoice(g)
        } else {
            if (cards.isEmpty()) {
                g.text("이 등급의 수호자가 아직 없어요", listArea.centerX(), listArea.centerY(), hintText, shadow = true)
            }
            for (c in cards) drawCard(g, c)
        }
        drawDetail(g)
        drawTabs(g)

        if (enhanceArea.pressed) g.roundRect(enhanceRect, 40f, pressPaint)
        hud.draw(g)
        back.draw(g)
        drawToast(g)
    }

    private fun drawToast(g: Gfx) {
        if (toastTime <= 0f) return
        val a = min(1f, toastTime / 0.4f)   // 마지막 0.4초 동안 사라진다.
        dimPaint.alpha = (190 * a).toInt()
        toastPaint.alpha = (255 * a).toInt()
        g.roundRect(toastRect, 32f, dimPaint)
        val fm = toastPaint.fontMetrics
        g.text(toastText, toastRect.centerX(), toastRect.centerY() - (fm.ascent + fm.descent) / 2f, toastPaint)
    }

    private fun showToast(text: String) {
        toastText = text
        toastTime = TOAST_SECONDS
    }

    // "강화하기": 선택한 수호자/기지 항목에 산호를 쓰고 레벨을 올린다.
    private fun enhance() {
        val c = chosen
        val b = chosenBase
        when {
            c != null -> enhanceCharacter(c)
            b != null -> enhanceBase(b)
            else -> showToast("강화할 항목을 선택해 주세요")
        }
    }

    private fun enhanceCharacter(c: CharacterData) {
        when {
            PlayerData.levelOf(c.id) >= PlayerData.MAX_LEVEL -> showToast("최대 레벨입니다")
            PlayerData.amount(Currency.CORAL) < PlayerData.upgradeCost(PlayerData.levelOf(c.id)) -> showToast("산호가 부족합니다")
            else -> {
                PlayerData.upgrade(c.id)
                particles.burst(detailArea.centerX(), detailArea.centerY(), c.grade)
                showToast("${c.name} Lv.${PlayerData.levelOf(c.id)} 강화 완료!")
            }
        }
    }

    private fun enhanceBase(b: BaseUpgrade) {
        when {
            PlayerData.levelOf(b) >= PlayerData.MAX_LEVEL -> showToast("최대 레벨입니다")
            PlayerData.amount(Currency.CORAL) < PlayerData.upgradeCost(PlayerData.levelOf(b)) -> showToast("산호가 부족합니다")
            else -> {
                PlayerData.upgrade(b)
                particles.burst(detailArea.centerX(), detailArea.centerY(), Grade.RARE)
                showToast("${b.label} Lv.${PlayerData.levelOf(b)} 강화 완료!")
            }
        }
    }

    // "수호자" / "성" 탭. 선택한 탭은 밝고 테두리가 진하다.
    private fun drawModeTabs(g: Gfx) {
        for ((i, r) in modeRects.withIndex()) {
            val on = i == mode
            uiFill.color = if (on) Color.rgb(30, 110, 140) else Color.rgb(0, 25, 45)
            uiFill.alpha = if (on) 230 else 150
            g.roundRect(r, MODE_H / 2f, uiFill)
            if (modeAreas[i].pressed) g.roundRect(r, MODE_H / 2f, pressPaint)
            cardBorder.color = Color.rgb(120, 220, 255)
            cardBorder.strokeWidth = if (on) 4f else 2f
            cardBorder.alpha = if (on) 255 else 120
            g.roundRect(r, MODE_H / 2f, cardBorder)
            nameText.textSize = 26f
            nameText.color = if (on) Color.WHITE else Color.rgb(170, 200, 215)
            val fm = nameText.fontMetrics
            g.text(modeLabels[i], r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, nameText, shadow = true)
            nameText.color = Color.WHITE
        }
    }

    // 성 탭의 기지 강화 카드: 이름과 레벨. 선택한 카드는 테두리가 깜빡인다.
    private fun drawBaseButtons(g: Gfx) {
        for ((i, u) in BaseUpgrade.entries.withIndex()) {
            val r = baseRects[i]
            g.roundRect(r, CARD_RADIUS, cardBack)
            nameText.textSize = 28f
            g.text(u.label, r.centerX(), r.top + 48f, nameText, shadow = true)
            nameText.textSize = 26f
            nameText.color = Color.rgb(150, 225, 255)
            g.text("Lv.${PlayerData.levelOf(u)}", r.centerX(), r.top + 88f, nameText, shadow = true)
            nameText.color = Color.WHITE
            if (baseAreas[i].pressed) g.roundRect(r, CARD_RADIUS, pressPaint)

            val isChosen = u == chosenBase
            cardBorder.color = Color.rgb(120, 220, 255)
            cardBorder.strokeWidth = if (isChosen) 7f else 3f
            cardBorder.alpha = if (isChosen) 255 else 150
            g.roundRect(r, CARD_RADIUS, cardBorder)
            if (isChosen) {
                val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.4f)
                cardBorder.strokeWidth = 4f
                cardBorder.alpha = (60 + 120 * pulse).toInt()
                g.roundRect(r.left - 6f, r.top - 6f, r.right + 6f, r.bottom + 6f, CARD_RADIUS + 4f, cardBorder)
            }
        }
    }

    // 성 공격 종류 카드: 이름과 "장착 중" 표시. 선택한 카드는 테두리가 깜빡인다.
    private fun drawAttackChoice(g: Gfx) {
        for ((i, a) in CastleAttack.entries.withIndex()) {
            val r = attackRects[i]
            g.roundRect(r, CARD_RADIUS, cardBack)
            nameText.textSize = 28f
            g.text(a.label, r.centerX(), r.top + 48f, nameText, shadow = true)
            if (a == attackType) {
                nameText.textSize = 24f
                nameText.color = Color.rgb(150, 240, 170)
                g.text("장착 중", r.centerX(), r.top + 88f, nameText, shadow = true)
                nameText.color = Color.WHITE
            }
            if (attackAreas[i].pressed) g.roundRect(r, CARD_RADIUS, pressPaint)

            val isChosen = a == chosenAttack
            cardBorder.color = if (a == attackType) Color.rgb(150, 240, 170) else Color.rgb(120, 220, 255)
            cardBorder.strokeWidth = if (isChosen) 7f else 3f
            cardBorder.alpha = if (isChosen) 255 else 150
            g.roundRect(r, CARD_RADIUS, cardBorder)
            if (isChosen) {
                val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.4f)
                cardBorder.strokeWidth = 4f
                cardBorder.alpha = (60 + 120 * pulse).toInt()
                g.roundRect(r.left - 6f, r.top - 6f, r.right + 6f, r.bottom + 6f, CARD_RADIUS + 4f, cardBorder)
            }
        }
    }

    // 성 공격 종류 패널: 이름, 설명, 장착 상태 (선택 전에는 안내 문구)
    private fun drawAttackDetail(g: Gfx, a: CastleAttack) {
        val cx = detailArea.centerX()
        nameText.textSize = 44f
        g.text(a.label, cx, detailArea.top + 170f, nameText, shadow = true)
        nameText.textSize = 26f
        nameText.color = Color.rgb(190, 215, 230)
        g.text(a.desc, cx, detailArea.top + 240f, nameText, shadow = true)
        nameText.color = Color.WHITE
        stripRect.set(detailArea.left + 14f, detailArea.bottom - 124f, detailArea.right - 14f, detailArea.bottom - 14f)
        g.roundRect(stripRect, 18f, cardStrip)
        val equipped = a == attackType
        nameText.textSize = 34f
        nameText.color = if (equipped) Color.rgb(150, 240, 170) else Color.WHITE
        g.text(if (equipped) "장착 중" else "눌러서 장착", stripRect.centerX(), stripRect.centerY() + 12f, nameText, shadow = true)
        nameText.color = Color.WHITE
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
        val b = chosenBase
        if (mode == TAB_ATTACK) {
            val a = chosenAttack
            if (a == null) g.text("성 공격을 선택해 주세요", detailArea.centerX(), detailArea.centerY(), hintText, shadow = true)
            else drawAttackDetail(g, a)
            return
        }
        if (b != null) {
            drawBaseDetail(g, b)
            return
        }
        if (c == null) {
            g.text("강화할 항목을 선택해 주세요", detailArea.centerX(), detailArea.centerY(), hintText, shadow = true)
            return
        }
        val bmp = Assets.bitmap(c.fullBody)
        val availW = detailArea.width() - 40f
        val availH = detailArea.height() - 170f   // 이름 띠 자리
        val scale = min(availW / bmp.width, availH / bmp.height)
        val w = bmp.width * scale
        val h = bmp.height * scale
        val cx = detailArea.centerX()
        val feet = detailArea.bottom - 140f

        cardRect.set(cx - w * 0.32f, feet - 12f, cx + w * 0.32f, feet + 12f)
        g.oval(cardRect, shadowPaint)   // 그림자

        // 숨 쉬듯 발 기준으로 늘었다 줄어든다.
        g.save()
        g.scale(1f, 1f + 0.012f * sin(time * 2.2f), cx, feet)
        dst.set(cx - w / 2f, feet - h, cx + w / 2f, feet)
        g.bitmap(bmp, null, dst, bgPaint)
        g.restore()

        stripRect.set(detailArea.left + 14f, detailArea.bottom - 124f, detailArea.right - 14f, detailArea.bottom - 14f)
        g.roundRect(stripRect, 18f, cardStrip)
        val level = PlayerData.levelOf(c.id)
        nameText.textSize = 34f
        g.text(c.name, stripRect.centerX(), stripRect.top + 36f, nameText, shadow = true)
        nameText.textSize = 22f
        nameText.color = c.grade.color
        g.text("${c.grade.label}  Lv.$level", stripRect.centerX(), stripRect.top + 64f, nameText, shadow = true)
        nameText.color = Color.WHITE

        drawCostLine(g, level)
    }

    // 기지 강화 항목 패널: 지금 효과와 강화 후 효과, 아래 띠에 이름/레벨/비용
    private fun drawBaseDetail(g: Gfx, u: BaseUpgrade) {
        val level = PlayerData.levelOf(u)
        val cx = detailArea.centerX()
        nameText.textSize = 24f
        nameText.color = Color.rgb(190, 215, 230)
        g.text("현재", cx, detailArea.top + 110f, nameText, shadow = true)
        nameText.textSize = 44f
        nameText.color = Color.WHITE
        g.text(u.describe(level), cx, detailArea.top + 170f, nameText, shadow = true)
        if (level < PlayerData.MAX_LEVEL) {
            nameText.textSize = 24f
            nameText.color = Color.rgb(190, 215, 230)
            g.text("강화 후", cx, detailArea.top + 250f, nameText, shadow = true)
            nameText.textSize = 44f
            nameText.color = Color.rgb(150, 240, 170)
            g.text(u.describe(level + 1), cx, detailArea.top + 310f, nameText, shadow = true)
        }
        nameText.color = Color.WHITE

        stripRect.set(detailArea.left + 14f, detailArea.bottom - 124f, detailArea.right - 14f, detailArea.bottom - 14f)
        g.roundRect(stripRect, 18f, cardStrip)
        nameText.textSize = 34f
        g.text(u.label, stripRect.centerX(), stripRect.top + 36f, nameText, shadow = true)
        nameText.textSize = 22f
        nameText.color = Color.rgb(150, 225, 255)
        g.text("Lv.$level", stripRect.centerX(), stripRect.top + 64f, nameText, shadow = true)
        nameText.color = Color.WHITE
        drawCostLine(g, level)
    }

    // 다음 레벨까지 드는 산호 (산호가 모자라면 붉게). 아래 띠(stripRect) 안에 그린다.
    private fun drawCostLine(g: Gfx, level: Int) {
        if (level >= PlayerData.MAX_LEVEL) {
            nameText.textSize = 24f
            g.text("최대 레벨", stripRect.centerX(), stripRect.top + 98f, nameText, shadow = true)
        } else {
            val cost = PlayerData.upgradeCost(level)
            CurrencyIcon.draw(g, Currency.CORAL, stripRect.centerX() - 34f, stripRect.top + 90f, 14f)
            nameText.textSize = 26f
            nameText.color = if (PlayerData.amount(Currency.CORAL) >= cost) Color.WHITE else Color.rgb(255, 120, 110)
            nameText.textAlign = Paint.Align.LEFT
            g.text(cost.toString(), stripRect.centerX() - 10f, stripRect.top + 99f, nameText, shadow = true)
            nameText.textAlign = Paint.Align.CENTER
            nameText.color = Color.WHITE
        }
    }

    // 선택하지 않은 탭은 어둡게, 선택한 탭은 등급 색 테두리를 깜빡인다.
    private fun drawTabs(g: Gfx) {
        for ((i, r) in tabRects.withIndex()) {
            if (i != selected || mode != TAB_GUARDIAN) {
                dimPaint.alpha = 110
                g.roundRect(r, 20f, dimPaint)
            }
        }
        if (mode != TAB_GUARDIAN) return   // 수호자 탭이 아니면 등급 탭이 선택되어 있지 않다.
        val pulse = 0.5f + 0.5f * sin(time * 2f * PI.toFloat() / 1.4f)
        tabGlow.color = Grade.entries[selected].color
        tabGlow.alpha = (150 + 100 * pulse).toInt()
        val r = tabRects[selected]
        g.roundRect(r.left - 3f, r.top - 3f, r.right + 3f, r.bottom + 3f, 22f, tabGlow)
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        hud.onTouch(action, x, y)
        back.onTouch(action, x, y)
        if (enhanceArea.onTouch(action, x, y)) enhance()
        if (mode == TAB_GUARDIAN) {   // 수호자 탭이 아니면 등급 탭이 눌리지 않는다.
            for ((i, area) in tabAreas.withIndex()) {
                if (area.onTouch(action, x, y)) selectGrade(i)
            }
        }
        for ((i, area) in modeAreas.withIndex()) {
            if (area.onTouch(action, x, y)) setMode(i)
        }
        if (mode == TAB_ATTACK) {
            for ((i, area) in attackAreas.withIndex()) {
                if (area.onTouch(action, x, y)) {
                    chosenAttack = CastleAttack.entries[i]
                    attackType = CastleAttack.entries[i]
                    PlayerData.setCastleAttackType(attackType)
                    showToast("${attackType.label} 장착")
                }
            }
        } else if (mode == TAB_CASTLE) {
            for ((i, area) in baseAreas.withIndex()) {
                if (area.onTouch(action, x, y)) {
                    chosenBase = BaseUpgrade.entries[i]
                    chosen = null
                }
            }
        } else {
            for (c in cards) {
                if (c.area.onTouch(action, x, y)) {
                    chosen = c.data
                    chosenBase = null
                }
            }
        }
    }

    // 수호자 / 성 / 성 공격 탭을 바꾼다. 선택은 비운다.
    private fun setMode(m: Int) {
        if (mode == m) return
        mode = m
        chosen = null
        chosenBase = null
        chosenAttack = null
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
        const val TOAST_SECONDS = 1.4f

        const val CARD_SIZE = 150f      // 카드 한 변
        const val CARD_GAP = 22f
        const val CARD_PAD = 28f        // 목록 패널 안쪽 여백
        const val CARD_RADIUS = 18f
        const val STRIP_H = 36f         // 이름 띠 높이
        const val TAB_ROW_H = 76f       // 목록 맨 위 "수호자/성" 탭이 차지하는 높이
        const val TAB_GUARDIAN = 0
        const val TAB_CASTLE = 1
        const val TAB_ATTACK = 2
        const val MODE_W = 150f
        const val MODE_H = 52f
        const val MODE_GAP = 12f
        const val BASE_H = 120f         // 기지 강화 카드 높이
        const val BASE_GAP = 14f
        const val BASE_COLS = 3
    }
}
