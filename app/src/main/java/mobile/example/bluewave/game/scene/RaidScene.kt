package mobile.example.bluewave.game.scene

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import mobile.example.bluewave.R
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.component.Ui
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.data.PlayerData
import mobile.example.bluewave.game.data.Raid
import mobile.example.bluewave.game.component.CurrencyIcon
import mobile.example.bluewave.game.data.Bosses
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.DailyData
import kotlin.math.min
import kotlin.math.sin

// 레이드 입장 화면. 보스 소개, 체력, 클리어 보상 미리보기를 보여 준다. "도전"은 행동력을 쓰고 보스전을 시작한다.
class RaidScene(private val exit: () -> Unit, private val onChallenge: () -> Unit) : Scene {

    private val back = Ui.backButton(exit)
    private val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val panel = Assets.bitmap(R.drawable.interface_raid_panel)
    private val sidePanel = Assets.bitmap(R.drawable.interface_raid_side_panel)
    private val ribbon = Assets.bitmap(R.drawable.interface_raid_ribbon)
    private val warning = Assets.bitmap(R.drawable.interface_raid_warning)
    private val hpFrame = Assets.bitmap(R.drawable.interface_raid_hp_frame)
    private val button = Assets.bitmap(R.drawable.interface_raid_btn_red)
    private val slots = listOf(
        Assets.bitmap(R.drawable.interface_raid_slot_normal),
        Assets.bitmap(R.drawable.interface_raid_slot_rare),
        Assets.bitmap(R.drawable.interface_raid_slot_gold)
    )

    private val challengeRect = RectF(CENTER_X - 150f, 628f, CENTER_X + 150f, 628f + 300f * 142f / 360f)
    private val challengeArea = PressArea { x, y -> challengeRect.contains(x, y) }

    private val dst = RectF()
    private var time = 0f
    private var toastTime = 0f
    private var toastText = ""
    private val boss = Bosses.dragon
    private val bossImage = Assets.bitmap(boss.move[0])

    private fun showToast(msg: String) {
        toastText = msg
        toastTime = 1.6f
    }

    override fun update(dt: Float) {
        time += dt
        if (toastTime > 0f) toastTime -= dt
    }

    // 그림을 가로 w에 맞춰 비율대로 그린다. (왼쪽 위 기준)
    private fun drawFit(g: Gfx, bmp: Bitmap, l: Float, t: Float, w: Float) {
        dst.set(l, t, l + w, t + w * bmp.height / bmp.width)
        g.bitmap(bmp, null, dst, imgPaint)
    }

    override fun draw(g: Gfx) {
        Ui.dimBackground(g, R.drawable.background_battle_stage_2, 150)
        back.draw(g)

        drawFit(g, ribbon, 800f - RIBBON_W / 2f, 8f, RIBBON_W)
        Ui.text(g, "보스 레이드", 800f, 8f + RIBBON_W * ribbon.height / ribbon.width * 0.36f, 34f, Color.rgb(255, 232, 170))

        drawBoss(g)
        drawStatus(g)
        drawReward(g)

        if (toastTime > 0f) {
            val a = min(1f, toastTime / 0.4f)
            Ui.box(g, 800f - 220f, 740f, 800f + 220f, 790f, 25f, Color.argb((230 * a).toInt(), 4, 24, 44))
            Ui.text(g, toastText, 800f, 765f, 28f, Color.argb((255 * a).toInt(), 255, 255, 255))
        }
    }

    // 왼쪽: 보스 소개 (붉은 숨결이 도는 패널)
    private fun drawBoss(g: Gfx) {
        val w = PANEL_H * panel.width / panel.height
        dst.set(60f, PANEL_TOP, 60f + w, PANEL_TOP + PANEL_H)
        g.bitmap(panel, null, dst, imgPaint)
        val cx = 60f + w / 2f
        Ui.text(g, boss.name, cx, PANEL_TOP + PANEL_H * 0.075f, 30f, Color.rgb(255, 232, 170))
        val pulse = 0.5f + 0.5f * sin(time * 2.4f)
        g.glow(cx, PANEL_TOP + PANEL_H * 0.5f, 260f, Color.argb((60 + 50 * pulse).toInt(), 255, 60, 40))
        val h = BOSS_IMAGE_H
        val iw = h * bossImage.width / bossImage.height
        val bottom = PANEL_TOP + PANEL_H * 0.78f - 4f * sin(time * 2f)
        dst.set(cx - iw / 2f, bottom - h, cx + iw / 2f, bottom)
        g.bitmap(bossImage, null, dst, imgPaint)
    }

    // 가운데: 경고, 보스 체력, 도전 버튼
    private fun drawStatus(g: Gfx) {
        drawFit(g, warning, CENTER_X - 215f, 190f, 430f)
        Ui.text(g, "경고! 오염 보스 출현", CENTER_X, 190f + 430f * warning.height / warning.width / 2f, 28f, Color.WHITE)

        Ui.text(g, "보스 체력", CENTER_X - 215f, 372f, 22f, Color.rgb(200, 232, 250), Paint.Align.LEFT)
        val hpL = CENTER_X - 215f
        val hpW = 430f
        val hpH = hpW * hpFrame.height / hpFrame.width
        val hpT = 395f
        drawFit(g, hpFrame, hpL, hpT, hpW)
        // 안쪽 빈 줄을 붉게 채운다. (아직 한 번도 싸우지 않아서 가득)
        fillPaint.color = Color.rgb(200, 30, 40)
        dst.set(hpL + hpW * 0.085f, hpT + hpH * 0.3f, hpL + hpW * 0.875f, hpT + hpH * 0.7f)
        g.roundRect(dst, 6f, fillPaint)
        fillPaint.color = Color.argb(110, 255, 150, 150)
        g.roundRect(dst.left, dst.top, dst.right, dst.top + dst.height() * 0.4f, 6f, fillPaint)

        Ui.text(g, "가라앉은 난파선 깊은 곳에서 오염된 용이 깨어났다!", CENTER_X, 520f, 20f, Color.rgb(200, 232, 250))
        Ui.text(g, "수호자를 편성하고 도전하세요", CENTER_X, 552f, 20f, Color.rgb(200, 232, 250))

        val press = if (challengeArea.pressed) 0.94f else 1f
        imgPaint.alpha = if (DailyData.raidTriesLeft() > 0) 255 else 130   // 횟수를 다 쓰면 흐리게
        val cxb = challengeRect.centerX()
        val cyb = challengeRect.centerY()
        dst.set(cxb - challengeRect.width() / 2f * press, cyb - challengeRect.height() / 2f * press,
            cxb + challengeRect.width() / 2f * press, cyb + challengeRect.height() / 2f * press)
        g.bitmap(button, null, dst, imgPaint)
        imgPaint.alpha = 255
        Ui.text(g, "도전", cxb, cyb - 2f, 38f)
    }

    // 오른쪽: 클리어 보상 미리보기 (보상 내용은 정해지지 않아 물음표)
    private fun drawReward(g: Gfx) {
        val w = PANEL_H * sidePanel.width / sidePanel.height
        val l = 1300f
        dst.set(l, PANEL_TOP, l + w, PANEL_TOP + PANEL_H)
        g.bitmap(sidePanel, null, dst, imgPaint)
        val cx = l + w / 2f
        Ui.text(g, "클리어 보상", cx, PANEL_TOP + 138f, 24f, Color.rgb(255, 232, 170))
        g.glow(cx, PANEL_TOP + 250f, 100f, Color.argb(60, 255, 210, 100))
        Ui.image(g, R.drawable.interface_raid_chest, cx, PANEL_TOP + 250f, 150f)
        val stage = Raid.stage
        val firstDone = PlayerData.raidClears() > 0
        // 보상 칸: 진주 / 산호 / 첫 클리어 보너스 (금색 칸, 받은 뒤에는 흐리게)
        val rewards = listOf(Currency.PEARL to stage.rewardPearl, Currency.CORAL to stage.rewardCoral, Currency.PEARL to stage.firstClearPearl)
        for ((i, bmp) in slots.withIndex()) {
            val sx = cx + (i - 1) * 64f
            val sy = PANEL_TOP + 380f
            dst.set(sx - 28f, sy - 28f, sx + 28f, sy + 28f)
            g.bitmap(bmp, null, dst, imgPaint)
            val (cur, amount) = rewards[i]
            val dim = i == 2 && firstDone
            CurrencyIcon.draw(g, cur, sx, sy - 7f, 12f)
            Ui.text(g, if (dim) "완료" else "$amount", sx, sy + 15f, 15f, if (dim) Color.rgb(140, 160, 175) else Color.WHITE)
        }
        Ui.text(g, "금색 칸 = 첫 클리어 보너스", cx, PANEL_TOP + 430f, 15f, Color.rgb(200, 232, 250))
        Ui.text(g, "오늘 도전 ${DailyData.raidTriesLeft()}/${DailyData.RAID_FREE_TRIES}", cx, PANEL_TOP + 460f, 20f, Color.rgb(255, 232, 170))
        Ui.text(g, "누적 클리어 ${PlayerData.raidClears()}회", cx, PANEL_TOP + 486f, 17f, Color.rgb(200, 232, 250))
    }

    override fun onBack(): Boolean {
        exit()
        return true
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        back.onTouch(action, x, y)
        if (challengeArea.onTouch(action, x, y)) {
            when {
                DailyData.raidTriesLeft() <= 0 -> showToast("오늘 도전 횟수를 모두 썼어요")
                !PlayerData.spendStamina(CHALLENGE_STAMINA) -> showToast("행동력이 부족해요")
                else -> {
                    DailyData.useRaidTry()
                    onChallenge()
                }
            }
        }
    }

    private companion object {
        const val RIBBON_W = 460f
        const val PANEL_TOP = 170f
        const val PANEL_H = 600f
        const val CENTER_X = 1050f
        const val BOSS_IMAGE_H = 330f
        const val CHALLENGE_STAMINA = 1
    }
}
