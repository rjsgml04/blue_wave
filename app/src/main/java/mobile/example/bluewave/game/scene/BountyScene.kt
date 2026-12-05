package mobile.example.bluewave.game.scene

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import mobile.example.bluewave.R
import mobile.example.bluewave.game.component.CurrencyHud
import mobile.example.bluewave.game.component.CurrencyIcon
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.component.Ui
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.Bounty
import mobile.example.bluewave.game.data.BountyKind
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.DailyData

// 오늘의 수배서. 매일 자정에 갱신되는 3장(하/중/상). 조건을 채우고 "받기"를 누르면 정화 조각을 받고,
// 3장을 모두 받으면 보너스 줄이 열린다.
class BountyScene(private val exit: () -> Unit) : Scene {

    private val back = Ui.backButton(exit)
    private val hud = CurrencyHud(listOf(Currency.BOTTLE, Currency.SHARD), WORLD_WIDTH - 36f - CurrencyHud.widthFor(2), 36f)
    private val card = Assets.bitmap(R.drawable.interface_bounty_card)
    private val cardPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val src = android.graphics.Rect()
    private val dst = RectF()

    private val cardRects = List(3) { i -> RectF(CARD_LEFT, CARD_TOP + i * (CARD_H + CARD_GAP), CARD_LEFT + CARD_W, CARD_TOP + i * (CARD_H + CARD_GAP) + CARD_H) }
    private val claimRects = cardRects.map { RectF(it.right - 250f, it.top + 90f, it.right - 70f, it.top + 142f) }
    private val claimAreas = claimRects.mapIndexed { i, r -> PressArea { x, y -> DailyData.bounties()[i].claimable && r.contains(x, y) } }
    private val bonusRect = RectF(CARD_LEFT, CARD_TOP + 3 * (CARD_H + CARD_GAP) + 2f, CARD_LEFT + CARD_W, CARD_TOP + 3 * (CARD_H + CARD_GAP) + 76f)
    private val bonusArea = PressArea { x, y -> DailyData.bountyBonusReady() && bonusRect.contains(x, y) }
    private var time = 0f
    private var stampT = FloatArray(3) { -1f }   // 방금 받은 카드에 도장이 찍히는 연출 시간

    override fun update(dt: Float) {
        time += dt
        for (i in 0 until 3) if (stampT[i] >= 0f && stampT[i] < 1f) stampT[i] += dt
    }

    // 카드 한 장을 왼쪽 조각 / 늘어나는 가운데 / 오른쪽 조각으로 나눠 그린다.
    private fun drawCard(g: Gfx, r: RectF) {
        val s = r.height() / card.height
        val leftW = LEFT_PX * s
        val rightW = RIGHT_PX * s
        src.set(0, 0, LEFT_PX, card.height)
        dst.set(r.left, r.top, r.left + leftW, r.bottom)
        g.bitmap(card, src, dst, cardPaint)
        src.set(LEFT_PX, 0, card.width - RIGHT_PX, card.height)
        dst.set(r.left + leftW, r.top, r.right - rightW, r.bottom)
        g.bitmap(card, src, dst, cardPaint)
        src.set(card.width - RIGHT_PX, 0, card.width, card.height)
        dst.set(r.right - rightW, r.top, r.right, r.bottom)
        g.bitmap(card, src, dst, cardPaint)
    }

    override fun draw(g: Gfx) {
        Ui.dimBackground(g, R.drawable.background_battle_stage_1, 150)
        back.draw(g)
        hud.draw(g)
        Ui.text(g, "오늘의 수배서", WORLD_WIDTH / 2f, 56f, 54f, Color.rgb(255, 225, 130))
        Ui.text(g, "매일 자정에 새 수배서가 걸려요", WORLD_WIDTH / 2f, 108f, 26f, Color.rgb(200, 232, 250))

        val list = DailyData.bounties()
        for (b in list) drawBounty(g, b)
        drawBonus(g, list)
    }

    private fun drawBounty(g: Gfx, b: Bounty) {
        val r = cardRects[b.slot]
        drawCard(g, r)
        val s = r.height() / card.height

        // 구멍 자리 그림 (카드 그림에서 구멍은 x 154..346, y 188..383)
        val hx = r.left + 250f * s
        val hy = r.top + 285f * s
        val icon = when (b.kind) {
            BountyKind.KILL -> R.drawable.interface_trash_oil_puddle
            BountyKind.CLEAR -> R.drawable.interface_journal_check
            BountyKind.SORT -> R.drawable.interface_trash_plastic_bottle
        }
        Ui.image(g, icon, hx, hy, 150f * s, 150f * s)

        val textLeft = r.left + 450f * s
        val ink = Color.rgb(78, 48, 22)
        Ui.text(g, b.title, textLeft, r.top + 66f, 38f, ink, Paint.Align.LEFT, false)

        // 진행 막대
        val barL = textLeft
        val barR = barL + 420f
        val barT = r.top + 94f
        Ui.box(g, barL, barT, barR, barT + 22f, 11f, Color.argb(120, 60, 36, 16), Color.argb(200, 78, 48, 22), 2f)
        val ratio = (b.progress.toFloat() / b.target).coerceIn(0f, 1f)
        if (ratio > 0f) Ui.box(g, barL, barT, barL + (barR - barL) * ratio, barT + 22f, 11f, if (b.done) Color.rgb(60, 170, 90) else Color.rgb(40, 150, 195))
        Ui.text(g, "${minOf(b.progress, b.target)} / ${b.target}", barR + 16f, barT + 11f, 28f, ink, Paint.Align.LEFT, false)

        // 보상
        CurrencyIcon.draw(g, Currency.SHARD, textLeft + 20f, r.top + 132f, 17f)
        Ui.text(g, "정화 조각 x${b.reward}", textLeft + 48f, r.top + 132f, 26f, ink, Paint.Align.LEFT, false)

        // 난이도 리본 (오른쪽 위 리본 자리)
        val ribbon = when (b.slot) {
            0 -> R.drawable.interface_bounty_ribbon_easy
            1 -> R.drawable.interface_bounty_ribbon_normal
            else -> R.drawable.interface_bounty_ribbon_hard
        }
        Ui.image(g, ribbon, r.right - 74f, r.top + 54f, 84f, 84f)
        Ui.text(g, b.grade, r.right - 78f, r.top + 46f, 30f, Color.WHITE)

        // 받기 단추 / 완료 도장
        val cr = claimRects[b.slot]
        if (b.claimed) {
            val k = if (stampT[b.slot] in 0f..0.25f) 1.8f - 0.8f * (stampT[b.slot] / 0.25f) else 1f   // 쾅 찍힌다.
            g.save()
            g.rotate(-12f, cr.centerX(), cr.centerY())
            Ui.image(g, R.drawable.interface_bounty_stamp, cr.centerX() - 20f, cr.centerY() + 6f, 110f * k, 110f * k, if (stampT[b.slot] in 0f..0.25f) (255 * (stampT[b.slot] / 0.25f)).toInt().coerceIn(40, 255) else 255)
            g.restore()
        } else if (b.claimable) {
            val glow = 0.5f + 0.5f * kotlin.math.sin(time * 5f)
            Ui.box(g, cr.left, cr.top, cr.right, cr.bottom, 26f, Color.rgb(30, 150, 195), Color.argb((140 + 100 * glow).toInt(), 255, 225, 120), 4f)
            if (claimAreas[b.slot].pressed) Ui.box(g, cr.left, cr.top, cr.right, cr.bottom, 26f, Color.argb(90, 0, 0, 0))
            Ui.text(g, "받기", cr.centerX(), cr.centerY(), 32f)
        } else {
            Ui.box(g, cr.left, cr.top, cr.right, cr.bottom, 26f, Color.argb(120, 70, 50, 30), Color.argb(150, 78, 48, 22), 3f)
            Ui.text(g, "진행 중", cr.centerX(), cr.centerY(), 30f, Color.argb(220, 255, 240, 210), Paint.Align.CENTER, false)
        }
    }

    private fun drawBonus(g: Gfx, list: List<Bounty>) {
        val ready = DailyData.bountyBonusReady()
        val got = DailyData.bountyBonusClaimed()
        val doneCount = list.count { it.claimed }
        Ui.box(g, bonusRect.left, bonusRect.top, bonusRect.right, bonusRect.bottom, 40f,
            if (ready) Color.rgb(30, 150, 195) else Color.argb(200, 6, 28, 52),
            if (ready) Color.rgb(255, 225, 120) else Color.argb(150, 120, 170, 200), 3f)
        if (bonusArea.pressed) Ui.box(g, bonusRect.left, bonusRect.top, bonusRect.right, bonusRect.bottom, 40f, Color.argb(90, 0, 0, 0))
        val label = when {
            got -> "3장 모두 완료! 보너스를 받았어요"
            ready -> "3장 모두 완료! 보너스 받기  +${DailyData.BOUNTY_BONUS}"
            else -> "3장을 모두 받으면 보너스 +${DailyData.BOUNTY_BONUS}  ($doneCount / 3)"
        }
        Ui.text(g, label, bonusRect.centerX(), bonusRect.centerY(), 34f)
        if (!got) CurrencyIcon.draw(g, Currency.SHARD, bonusRect.right - 70f, bonusRect.centerY(), 22f)
    }

    override fun onBack(): Boolean {
        exit()
        return true
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        hud.onTouch(action, x, y)
        back.onTouch(action, x, y)
        for (i in 0 until 3) {
            if (claimAreas[i].onTouch(action, x, y) && DailyData.claimBounty(i)) stampT[i] = 0f
        }
        if (bonusArea.onTouch(action, x, y)) DailyData.claimBountyBonus()
    }

    private companion object {
        const val CARD_W = 1300f
        const val CARD_H = 180f
        const val CARD_GAP = 8f
        const val CARD_LEFT = (WORLD_WIDTH - CARD_W) / 2f
        const val CARD_TOP = 134f
        const val LEFT_PX = 420    // 카드 그림에서 왼쪽 조각(못, 구멍) 너비
        const val RIGHT_PX = 260   // 오른쪽 조각(리본 자리) 너비
    }
}
