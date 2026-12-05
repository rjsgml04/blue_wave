package mobile.example.bluewave.game.scene

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import mobile.example.bluewave.R
import mobile.example.bluewave.game.component.CurrencyHud
import mobile.example.bluewave.game.component.CurrencyIcon
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.component.Ui
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.DailyData
import mobile.example.bluewave.game.data.Merchant
import mobile.example.bluewave.game.data.Reward
import mobile.example.bluewave.game.data.Trade
import mobile.example.bluewave.game.data.Trash

// 떠돌이 문어 상인. 하루 두 번 정해진 시간에 나타난다.
// 분류 게임에서 모은 재료를 정화 조각 등과 바꾼다.
// 상인이 없을 때 들어오면 와 있는 시간을 알려 준다.
class OctopusShopScene(private val exit: () -> Unit) : Scene {

    private val back = Ui.backButton(exit)
    private val hud = CurrencyHud(listOf(Currency.BOTTLE, Currency.SHARD), WORLD_WIDTH - 36f - CurrencyHud.widthFor(2), 36f)
    // 지금 보고 있는 상인. 항상 열림이면 지금 와 있는 상인(없으면 떠돌이)부터 보여 주고 위의 단추로 바꾼다.
    private var merchant: Merchant? = DailyData.merchantNow() ?: Merchant.NORMAL.takeIf { DailyData.isOpen(it) }
    private var trades: List<Trade> = tradesOf(merchant)

    // 상인 선택 단추 (품목 목록 위)
    private val selectable = Merchant.entries.all { DailyData.isOpen(it) }
    private val tabRects = Merchant.entries.indices.map { i ->
        val w = (ROW_W - TAB_GAP) / 2f
        RectF(ROW_LEFT + i * (w + TAB_GAP), TAB_TOP, ROW_LEFT + i * (w + TAB_GAP) + w, TAB_TOP + TAB_H)
    }
    private val tabAreas = tabRects.map { r -> PressArea { x, y -> selectable && r.contains(x, y) } }

    private val rowRects = List(4) { i -> RectF(ROW_LEFT, ROW_TOP + i * (ROW_H + ROW_GAP), ROW_LEFT + ROW_W, ROW_TOP + i * (ROW_H + ROW_GAP) + ROW_H) }
    private val buttonRects = rowRects.map { RectF(it.right - 175f, it.centerY() - 44f, it.right - 20f, it.centerY() + 12f) }
    private val buttonAreas = buttonRects.mapIndexed { i, r -> PressArea { x, y -> trades.getOrNull(i)?.let { DailyData.canExchange(it) } == true && r.contains(x, y) } }

    private var time = 0f
    private var joyT = -1f                // 교환한 직후 문어가 기뻐하는 시간
    private var line = if (merchant == null) "" else "어서 와~ 쓰레기 재료 가져왔니?"
    private var toastT = 0f

    private fun tradesOf(m: Merchant?): List<Trade> = DailyData.TRADES.filter { it.merchant == m }

    private fun select(m: Merchant) {
        if (m == merchant) return
        merchant = m
        trades = tradesOf(m)
        line = if (m == Merchant.PIRATE) "크크, 좋은 물건이 많다고!" else "어서 와~ 쓰레기 재료 가져왔니?"
        joyT = -1f
        toastT = 0f
    }

    override fun update(dt: Float) {
        time += dt
        if (joyT >= 0f) {
            joyT += dt
            if (joyT > 0.6f) joyT = -1f
        }
        if (toastT > 0f) toastT -= dt
    }

    private fun materialIcon(t: Trash) = when (t) {
        Trash.PLASTIC -> R.drawable.interface_trash_plastic_bottle
        Trash.METAL -> R.drawable.interface_trash_metal_can
        Trash.GLASS -> R.drawable.interface_trash_glass_bottle
        Trash.OIL -> R.drawable.interface_trash_oil_barrel
    }

    override fun draw(g: Gfx) {
        Ui.dimBackground(g, R.drawable.background_battle_stage_1, if (merchant == Merchant.PIRATE) 150 else 110)
        back.draw(g)
        hud.draw(g)
        drawMaterials(g)

        val pirate = merchant == Merchant.PIRATE
        val stall = if (pirate) R.drawable.interface_octopus_pirate_stall else R.drawable.interface_octopus_merchant_stall
        val body = if (pirate) R.drawable.character_octopus_pirate else R.drawable.character_octopus_merchant

        // 가판대와 문어 (문어는 가판대 뒤에서 둥실둥실)
        if (merchant != null) {
            val joy = if (joyT >= 0f) sin(joyT / 0.6f * 3.1416f) else 0f
            val bob = sin(time * 2f) * 8f - joy * 26f
            g.glow(360f, 330f, 260f, if (pirate) Color.argb(70, 255, 120, 60) else Color.argb(70, 90, 190, 255))
            Ui.image(g, body, 360f, 330f + bob, 0f, 340f * (1f + 0.05f * joy))
        }
        Ui.image(g, stall, 380f, 600f, 700f, 330f, if (merchant == null) 150 else 255)

        val current = merchant
        if (current == null) drawClosed(g) else drawOpen(g, current)
        if (toastT > 0f) {
            val a = min(1f, toastT / 0.4f)
            Ui.box(g, WORLD_WIDTH / 2f - 190f, 740f, WORLD_WIDTH / 2f + 190f, 790f, 25f, Color.argb((220 * a).toInt(), 4, 24, 44))
            Ui.text(g, "재료가 모자라요", WORLD_WIDTH / 2f, 765f, 30f, Color.argb((255 * a).toInt(), 255, 255, 255))
        }
    }

    // 모은 재료 (위쪽 가운데)
    private fun drawMaterials(g: Gfx) {
        val l = 190f
        Ui.box(g, l, 36f, l + 780f, 100f, 32f, Color.argb(150, 0, 30, 60), Color.argb(170, 190, 235, 255), 2.5f)
        for ((i, t) in Trash.entries.withIndex()) {
            val cx = l + 60f + i * 190f
            Ui.image(g, materialIcon(t), cx, 68f, 44f, 44f)
            Ui.text(g, "${t.label} ${DailyData.material(t)}", cx + 28f, 68f, 26f, Color.WHITE, Paint.Align.LEFT)
        }
    }

    private fun drawClosed(g: Gfx) {
        Ui.box(g, 800f, 150f, 1540f, 640f, 36f, Color.argb(225, 6, 28, 52), Color.argb(200, 120, 170, 200), 4f)
        Ui.text(g, "떠돌이 문어는 지금 없어요", 1170f, 230f, 44f, Color.rgb(255, 225, 130))
        Ui.text(g, "하루 두 번, 정해진 시간에 나타나요", 1170f, 296f, 30f, Color.rgb(200, 232, 250))
        for ((i, m) in Merchant.entries.withIndex()) {
            val y = 390f + i * 120f
            Ui.image(g, if (m == Merchant.PIRATE) R.drawable.interface_octopus_pirate_portrait else R.drawable.interface_octopus_merchant_portrait, 900f, y, 96f, 96f)
            Ui.text(g, m.label, 970f, y - 20f, 36f, Color.WHITE, Paint.Align.LEFT)
            Ui.text(g, m.window, 970f, y + 24f, 32f, Color.rgb(255, 225, 130), Paint.Align.LEFT)
        }
        Ui.text(g, "(분류 게임에서 재료를 미리 모아 두세요)", 1170f, 580f, 26f, Color.rgb(170, 205, 225))
    }

    private fun drawOpen(g: Gfx, m: Merchant) {
        // 말풍선
        Ui.box(g, 36f, 150f, 372f, 232f, 30f, Color.argb(230, 250, 244, 225), Color.rgb(78, 48, 22), 3f)
        Ui.text(g, line, 204f, 191f, 22f, Color.rgb(78, 48, 22), Paint.Align.CENTER, false)

        Ui.box(g, ROW_LEFT - 20f, 120f, ROW_LEFT + ROW_W + 20f, 760f, 36f, Color.argb(215, 6, 28, 52), if (m == Merchant.PIRATE) Color.rgb(255, 150, 90) else Color.rgb(255, 215, 110), 4f)
        if (selectable) drawTabs(g, m)
        else Ui.text(g, "${m.label} 상점  (${m.window})", ROW_LEFT + ROW_W / 2f, 150f, 36f, Color.rgb(255, 225, 130))

        for ((i, t) in trades.withIndex()) drawRow(g, i, t)
    }

    private fun drawTabs(g: Gfx, selected: Merchant) {
        for ((i, m) in Merchant.entries.withIndex()) {
            val r = tabRects[i]
            val on = m == selected
            Ui.box(g, r.left, r.top, r.right, r.bottom, TAB_H / 2f, if (on) Color.rgb(30, 150, 195) else Color.rgb(40, 62, 92), if (on) Color.rgb(255, 225, 130) else Color.argb(140, 200, 230, 250), if (on) 4f else 2f)
            if (tabAreas[i].pressed) Ui.box(g, r.left, r.top, r.right, r.bottom, TAB_H / 2f, Color.argb(90, 0, 0, 0))
            Ui.text(g, m.label, r.centerX(), r.centerY(), 32f, if (on) Color.WHITE else Color.rgb(180, 205, 225))
        }
    }

    private fun drawRow(g: Gfx, i: Int, t: Trade) {
        val r = rowRects[i]
        val can = DailyData.canExchange(t)
        val left = t.limit - DailyData.exchangedToday(t)
        Ui.box(g, r.left, r.top, r.right, r.bottom, 24f, Color.argb(180, 14, 52, 88), Color.argb(120, 160, 205, 235), 2f)

        // 내는 재료 (모자란 것은 붉게)
        var x = r.left + 42f
        for ((k, need) in t.cost) {
            val have = DailyData.material(k)
            Ui.image(g, materialIcon(k), x, r.centerY(), 50f, 50f)
            Ui.text(g, "$have/$need", x + 28f, r.centerY(), 24f, if (have >= need) Color.WHITE else Color.rgb(255, 130, 120), Paint.Align.LEFT)
            x += 110f
        }
        val arrowX = r.left + 42f + 4 * 110f + 4f
        Ui.text(g, "→", arrowX, r.centerY(), 44f, Color.rgb(255, 225, 130))

        // 받는 것
        drawReward(g, t.reward, arrowX + 24f, r.centerY())

        Ui.text(g, "오늘 $left/${t.limit}", r.right - 97f, r.centerY() + 40f, 22f, if (left > 0) Color.rgb(200, 232, 250) else Color.rgb(255, 130, 120), Paint.Align.CENTER)

        val b = buttonRects[i]
        Ui.box(g, b.left, b.top, b.right, b.bottom, 34f, if (can) Color.rgb(30, 150, 195) else Color.rgb(60, 78, 100), Color.argb(200, 255, 255, 255), 3f)
        if (buttonAreas[i].pressed) Ui.box(g, b.left, b.top, b.right, b.bottom, 34f, Color.argb(90, 0, 0, 0))
        Ui.text(g, if (left <= 0) "매진" else "교환", b.centerX(), b.centerY(), 32f)
    }

    private fun drawReward(g: Gfx, r: Reward, x0: Float, cy: Float) {
        var x = x0
        if (r.shards > 0) { CurrencyIcon.draw(g, Currency.SHARD, x + 20f, cy, 24f); Ui.text(g, "x${r.shards}", x + 52f, cy, 32f, Color.WHITE, Paint.Align.LEFT); x += 120f }
        if (r.pearl > 0) { CurrencyIcon.draw(g, Currency.PEARL, x + 20f, cy, 24f); Ui.text(g, "x${r.pearl}", x + 52f, cy, 32f, Color.WHITE, Paint.Align.LEFT); x += 120f }
        if (r.bottle > 0) { CurrencyIcon.draw(g, Currency.BOTTLE, x + 20f, cy, 24f); Ui.text(g, "x${r.bottle}", x + 52f, cy, 32f, Color.WHITE, Paint.Align.LEFT) }
    }

    override fun onBack(): Boolean {
        exit()
        return true
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        hud.onTouch(action, x, y)
        back.onTouch(action, x, y)
        for ((i, area) in tabAreas.withIndex()) {
            if (area.onTouch(action, x, y)) select(Merchant.entries[i])
        }
        // 누를 수 없는 단추를 뗀 것인지는 교환하기 전에 판단한다. (교환 직후에 부족 안내가 겹치지 않게)
        val blocked = if (action == android.view.MotionEvent.ACTION_UP) {
            trades.indices.firstOrNull { buttonRects[it].contains(x, y) && !DailyData.canExchange(trades[it]) }?.let { trades[it] }
        } else null
        for ((i, t) in trades.withIndex()) {
            if (buttonAreas[i].onTouch(action, x, y) && DailyData.exchange(t)) {
                joyT = 0f
                line = listOf("고마워~ 또 가져와!", "좋은 거래였어!", "깨끗한 재료네~").random()
            }
        }
        // 매진이 아닌데 누를 수 없으면 이유를 알려 준다.
        if (blocked != null && DailyData.exchangedToday(blocked) < blocked.limit) {
            if (!DailyData.isOpen(blocked.merchant)) line = "오늘 장사 시간은 끝났어~" else toastT = 1.4f
        }
    }

    private companion object {
        const val ROW_LEFT = 690f
        const val ROW_W = 860f
        const val ROW_TOP = 200f
        const val ROW_H = 118f
        const val ROW_GAP = 14f
        const val TAB_TOP = 130f
        const val TAB_H = 56f
        const val TAB_GAP = 20f
    }
}
