package mobile.example.bluewave.game.scene

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import mobile.example.bluewave.R
import mobile.example.bluewave.game.component.CurrencyHud
import mobile.example.bluewave.game.component.CurrencyIcon
import mobile.example.bluewave.game.component.PressArea
import mobile.example.bluewave.game.component.Ui
import mobile.example.bluewave.game.core.Gfx
import mobile.example.bluewave.game.core.Scene
import mobile.example.bluewave.game.core.WORLD_HEIGHT
import mobile.example.bluewave.game.core.WORLD_WIDTH
import mobile.example.bluewave.game.data.Currency
import mobile.example.bluewave.game.data.DailyData
import mobile.example.bluewave.game.data.Reward

// 바다 일지(출석). 7일 주기로 조개가 일곱 개 있고, 매일 하나를 열어 정화 조각을 받는다.
// 하루 결석해도 주기를 초기화하지 않고 이어서 진행한다.
class JournalScene(private val exit: () -> Unit) : Scene {

    private val back = Ui.backButton(exit)
    private val hud = CurrencyHud(listOf(Currency.BOTTLE, Currency.SHARD), WORLD_WIDTH - 36f - CurrencyHud.widthFor(2), 36f)

    private val cellRects = List(7) { i -> RectF(CELL_LEFT + i * (CELL_W + CELL_GAP), CELL_TOP, CELL_LEFT + i * (CELL_W + CELL_GAP) + CELL_W, CELL_TOP + CELL_H) }
    private val buttonRect = RectF(WORLD_WIDTH / 2f - 300f, 632f, WORLD_WIDTH / 2f + 300f, 724f)
    private val openArea = PressArea { x, y -> !DailyData.journalClaimedToday() && (buttonRect.contains(x, y) || cellRects[DailyData.journalDay()].contains(x, y)) }

    private var time = 0f
    private var openT = -1f              // 조개를 여는 연출 시간 (-1 = 안 열고 있다.)
    private var pending: Reward? = null  // 연출이 끝나면 보여 줄 보상
    private var popT = -1f               // 보상 문구가 떠오르는 시간
    private var popReward: Reward? = null
    private var popDay = 0

    private class Spark(var x: Float, var y: Float, val vx: Float, val vy: Float, val size: Float, val color: Int) { var age = 0f }
    private val sparks = ArrayList<Spark>()
    private val rnd = Random(5)

    // 이번 주기에서 연 조개 수 (오늘 연 것 포함). 7일차를 오늘 열었으면 7
    private fun doneCount(): Int = if (DailyData.journalClaimedToday() && DailyData.journalDay() == 0) 7 else DailyData.journalDay()

    override fun update(dt: Float) {
        time += dt
        if (openT >= 0f) {
            val before = openT
            openT += dt
            if (before < OPEN_BURST && openT >= OPEN_BURST) {   // 조개가 열리는 순간: 보상을 주고 빛이 터진다.
                val reward = DailyData.claimJournal()
                pending = reward
                popReward = reward
                popDay = (DailyData.journalDay() + 6) % 7
                popT = 0f
                burst(cellRects[popDay].centerX(), cellRects[popDay].top + 130f)
            }
            if (openT >= OPEN_END) openT = -1f
        }
        if (popT >= 0f) {
            popT += dt
            if (popT > POP_SECONDS) popT = -1f
        }
        val it = sparks.iterator()
        while (it.hasNext()) {
            val s = it.next()
            s.age += dt
            s.x += s.vx * dt
            s.y += s.vy * dt
            if (s.age > 0.9f) it.remove()
        }
    }

    private fun burst(cx: Float, cy: Float) {
        for (i in 0 until 26) {
            val a = rnd.nextFloat() * 2f * PI.toFloat()
            val v = 120f + rnd.nextFloat() * 260f
            sparks.add(Spark(cx, cy, cos(a) * v, sin(a) * v - 80f, 5f + rnd.nextFloat() * 8f,
                if (i % 3 == 0) Color.rgb(255, 230, 140) else Color.rgb(140, 235, 255)))
        }
    }

    override fun draw(g: Gfx) {
        Ui.dimBackground(g, R.drawable.background_battle_stage_1, 150)
        back.draw(g)
        hud.draw(g)
        Ui.text(g, "바다 일지", WORLD_WIDTH / 2f, 80f, 64f, Color.rgb(255, 225, 130))
        Ui.text(g, "매일 조개를 하나씩 열어 보세요. 하루 빠져도 이어서 진행돼요", WORLD_WIDTH / 2f, 140f, 30f, Color.rgb(200, 232, 250))

        val done = doneCount()
        val claimedToday = DailyData.journalClaimedToday()
        for (i in 0 until 7) drawCell(g, i, done, claimedToday)

        // 단추
        val canOpen = !claimedToday && openT < 0f
        val pressed = openArea.pressed
        Ui.box(g, buttonRect.left, buttonRect.top, buttonRect.right, buttonRect.bottom, 46f,
            if (canOpen) Color.rgb(30, 150, 195) else Color.rgb(60, 78, 100), Color.argb(220, 255, 255, 255), 3f)
        if (pressed && canOpen) Ui.box(g, buttonRect.left, buttonRect.top, buttonRect.right, buttonRect.bottom, 46f, Color.argb(90, 0, 0, 0))
        Ui.text(g, if (claimedToday) "오늘은 열었어요. 내일 다시 오세요" else "오늘의 조개 열기", buttonRect.centerX(), buttonRect.centerY(), 34f)

        for (s in sparks) {
            val a = (1f - s.age / 0.9f).coerceIn(0f, 1f)
            g.glow(s.x, s.y, s.size * 2.2f, Color.argb((220 * a).toInt(), Color.red(s.color), Color.green(s.color), Color.blue(s.color)))
        }
        drawPop(g)
    }

    private fun drawCell(g: Gfx, i: Int, done: Int, claimedToday: Boolean) {
        val r = cellRects[i]
        val claimed = i < done
        val current = i == done && !claimedToday
        val grand = i == 6
        val border = when {
            current -> Color.rgb(255, 215, 110)
            claimed -> Color.argb(150, 120, 190, 220)
            else -> Color.argb(110, 120, 170, 200)
        }
        Ui.box(g, r.left, r.top, r.right, r.bottom, 26f, if (current) Color.argb(235, 12, 52, 84) else Color.argb(200, 6, 28, 52), border, if (current) 5f else 3f)
        Ui.text(g, "${i + 1}일차", r.centerX(), r.top + 36f, 30f, if (current) Color.rgb(255, 225, 130) else Color.WHITE)

        // 조개 그림: 연 조개 / 오늘 열 조개(반쯤 열려 빛난다.) / 아직 닫힌 조개
        val cy = r.top + 140f
        var scale = 1f
        if (current) {
            val opening = openT >= 0f && openT < OPEN_BURST
            if (opening) {   // 열기 전 몸을 떤다.
                scale = 1f + 0.05f * sin(time * 50f)
            } else {
                scale = 1f + 0.04f * sin(time * 3f)
                g.glow(r.centerX(), cy, 100f + 10f * sin(time * 3f), Color.argb(80, 120, 235, 255))
            }
        }
        val id = when {
            claimed -> if (grand) R.drawable.interface_journal_clam_grand else R.drawable.interface_journal_clam_open
            current -> if (grand) R.drawable.interface_journal_clam_grand else R.drawable.interface_journal_clam_half
            else -> R.drawable.interface_journal_clam_closed
        }
        val w = if (grand) 176f else 156f
        Ui.image(g, id, r.centerX(), cy, w * scale, w * 0.95f * scale, if (claimed && !grand) 150 else 255)
        if (claimed) Ui.image(g, R.drawable.interface_journal_check, r.right - 44f, r.top + 232f, 56f)

        // 보상 문구
        val reward = DailyData.JOURNAL[i]
        val ry = r.bottom - 66f
        if (reward.pearl > 0) {
            CurrencyIcon.draw(g, Currency.PEARL, r.centerX() - 62f, ry - 14f, 17f)
            Ui.text(g, "x${reward.pearl}", r.centerX() - 24f, ry - 14f, 28f, Color.WHITE, Paint.Align.LEFT)
            CurrencyIcon.draw(g, Currency.SHARD, r.centerX() - 62f, ry + 26f, 17f)
            Ui.text(g, "x${reward.shards}", r.centerX() - 24f, ry + 26f, 28f, Color.WHITE, Paint.Align.LEFT)
        } else {
            CurrencyIcon.draw(g, Currency.SHARD, r.centerX() - 40f, ry + 6f, 20f)
            Ui.text(g, "x${reward.shards}", r.centerX() - 8f, ry + 6f, 32f, Color.WHITE, Paint.Align.LEFT)
        }
    }

    // 조개에서 보상이 떠오른다.
    private fun drawPop(g: Gfx) {
        val reward = popReward ?: return
        if (popT < 0f) return
        val a = (1f - popT / POP_SECONDS).coerceIn(0f, 1f)
        val k = min(1f, popT / 0.25f)
        val cx = cellRects[popDay].centerX()
        val cy = cellRects[popDay].top + 110f - 90f * min(1f, popT / 0.8f)
        val w = 300f
        Ui.box(g, cx - w / 2f - 0f, cy - 44f, cx + w / 2f, cy + 44f, 44f, Color.argb((230 * a).toInt(), 8, 34, 62), Color.argb((255 * a).toInt(), 255, 215, 110), 4f)
        var x = cx - 90f * k
        if (reward.shards > 0) {
            CurrencyIcon.draw(g, Currency.SHARD, x, cy, 22f)
            Ui.text(g, "+${reward.shards}", x + 30f, cy, 38f, Color.argb((255 * a).toInt(), 255, 255, 255), Paint.Align.LEFT)
            x += 150f
        }
        if (reward.pearl > 0) {
            CurrencyIcon.draw(g, Currency.PEARL, x - 20f, cy, 22f)
            Ui.text(g, "+${reward.pearl}", x + 10f, cy, 38f, Color.argb((255 * a).toInt(), 255, 255, 255), Paint.Align.LEFT)
        }
    }

    override fun onBack(): Boolean {
        exit()
        return true
    }

    override fun onTouch(action: Int, x: Float, y: Float) {
        hud.onTouch(action, x, y)
        back.onTouch(action, x, y)
        if (openArea.onTouch(action, x, y) && openT < 0f) openT = 0f
    }

    private companion object {
        const val CELL_W = 190f
        const val CELL_GAP = 12f
        const val CELL_LEFT = (WORLD_WIDTH - (7 * CELL_W + 6 * CELL_GAP)) / 2f
        const val CELL_TOP = 210f
        const val CELL_H = 350f
        const val OPEN_BURST = 0.7f   // 몸을 떨다가 열리는 순간
        const val OPEN_END = 0.9f
        const val POP_SECONDS = 1.8f
    }
}
