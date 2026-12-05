package mobile.example.bluewave.game.scene

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import mobile.example.bluewave.R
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
import mobile.example.bluewave.game.data.Trash

// 쓰레기 분류 게임.
// 맞히면 점수 + 콤보 보너스, 틀리면 감점과 콤보 끊김. 놓쳐도 콤보가 끊긴다.
// 끝나면 점수와 정확도에 따라 정화 조각을 받고, 맞게 넣은 쓰레기는 재료로 쌓여 문어 상인에게 가져갈 수 있다.
class SortGameScene(private val exit: () -> Unit) : Scene {

    private enum class Phase { READY, COUNT, PLAY, RESULT }

    private class Item(val type: Trash, val img: Int, var x: Float, var baseY: Float, val vx: Float, val size: Float, val phase: Float) {
        var y = baseY
        var grabbed = false
        var spin = 0f
    }

    private class Spark(var x: Float, var y: Float, val vx: Float, val vy: Float, val size: Float, val color: Int) { var age = 0f }
    private class Pop(val text: String, val x: Float, var y: Float, val color: Int) { var age = 0f }

    private val back = Ui.backButton(exit)
    private val speedMul = DailyData.debugFloat("debug_sort_speed", 1f)   // 시험용: 쓰레기가 흐르는 속도 배율
    private val rnd = Random(System.nanoTime())

    private var phase = Phase.READY
    private var paused = false
    private val playing get() = phase == Phase.COUNT || phase == Phase.PLAY
    private val resumeArea = PressArea { _, _ -> paused }
    private var phaseT = 0f
    private var time = 0f
    private var left = GAME_SECONDS
    private var spawnT = 0f
    private var score = 0
    private var combo = 0
    private var maxCombo = 0
    private var correct = 0
    private var wrong = 0
    private var missed = 0
    private val gained = IntArray(Trash.entries.size)
    private var rewardShards = 0
    private var newBest = false

    private val items = ArrayList<Item>()
    private val sparks = ArrayList<Spark>()
    private val pops = ArrayList<Pop>()
    private var held: Item? = null
    private var grabDx = 0f
    private var grabDy = 0f
    private val binPulse = FloatArray(4)    // 맞게 넣었을 때 통이 통통 튄다.
    private val binWrong = FloatArray(4)    // 틀리게 넣었을 때 X 표시와 떨림
    private var missFlash = 0f

    private val binRects = List(4) { i -> RectF(BIN_CX[i] - BIN_W / 2f, BIN_TOP, BIN_CX[i] + BIN_W / 2f, BIN_TOP + BIN_H) }
    private val startRect = RectF(WORLD_WIDTH / 2f - 250f, 640f, WORLD_WIDTH / 2f + 250f, 730f)
    private val startArea = PressArea { x, y -> phase == Phase.READY && DailyData.sortPlaysLeft() > 0 && startRect.contains(x, y) }
    private val againRect = RectF(WORLD_WIDTH / 2f - 400f, 640f, WORLD_WIDTH / 2f - 20f, 730f)
    private val exitRect = RectF(WORLD_WIDTH / 2f + 20f, 640f, WORLD_WIDTH / 2f + 400f, 730f)
    private val againArea = PressArea { x, y -> phase == Phase.RESULT && DailyData.sortPlaysLeft() > 0 && againRect.contains(x, y) }
    private val exitArea = PressArea { x, y -> phase == Phase.RESULT && exitRect.contains(x, y) }

    private fun trashOf(i: Int) = Trash.entries[i]

    // ───────── 진행 ─────────

    private fun startCount() {
        if (!DailyData.useSortPlay()) return
        score = 0; combo = 0; maxCombo = 0; correct = 0; wrong = 0; missed = 0
        gained.fill(0)
        items.clear(); sparks.clear(); pops.clear()
        held = null
        left = GAME_SECONDS
        spawnT = 0.2f
        phase = Phase.COUNT
        phaseT = 0f
    }

    private fun finish() {
        phase = Phase.RESULT
        phaseT = 0f
        held = null
        val total = correct + wrong
        val accuracy = if (total > 0) correct.toFloat() / total else 0f
        var shards = score / 200
        if (accuracy >= 0.9f && correct >= 10) shards += 2   // 정확하게 많이 맞히면 보너스
        if (correct > 0) shards = max(1, shards)
        rewardShards = min(15, shards)
        newBest = score > DailyData.sortBest()
        DailyData.finishSort(score, gained.withIndex().associate { (i, n) -> trashOf(i) to n })
        Reward(shards = rewardShards).give()
    }

    private fun spawn() {
        val type = trashOf(rnd.nextInt(4))
        val img = when (type) {   // 쓰레기통에 그려진 아이콘과 같은 그림만 떠다닌다. (통과 모양이 달라 헷갈리지 않게)
            Trash.PLASTIC -> R.drawable.interface_sort_item_plastic
            Trash.METAL -> R.drawable.interface_sort_item_metal
            Trash.GLASS -> R.drawable.interface_sort_item_glass
            Trash.OIL -> R.drawable.interface_sort_item_oil
        }
        val elapsed = GAME_SECONDS - left
        val speed = (150f + elapsed * 3f + rnd.nextFloat() * 50f) * speedMul   // 시간이 갈수록 빨라진다.
        items.add(Item(type, img, WORLD_WIDTH + 90f, 170f + rnd.nextFloat() * 330f, -speed, 118f + rnd.nextFloat() * 22f, rnd.nextFloat() * 6.28f))
    }

    override fun update(dt: Float) {
        if (paused) return
        time += dt
        phaseT += dt
        for (i in 0 until 4) {
            binPulse[i] = max(0f, binPulse[i] - dt * 4f)
            binWrong[i] = max(0f, binWrong[i] - dt * 2f)
        }
        missFlash = max(0f, missFlash - dt * 3f)
        updateFx(dt)

        when (phase) {
            Phase.COUNT -> if (phaseT >= COUNT_SECONDS) { phase = Phase.PLAY; phaseT = 0f }
            Phase.PLAY -> updatePlay(dt)
            else -> {}
        }
    }

    private fun updatePlay(dt: Float) {
        left -= dt
        if (left <= 0f) {
            left = 0f
            finish()
            return
        }
        spawnT -= dt
        if (spawnT <= 0f) {
            spawn()
            spawnT = max(0.65f, 1.2f - (GAME_SECONDS - left) * 0.018f) * (0.8f + rnd.nextFloat() * 0.4f)
        }
        val it = items.iterator()
        while (it.hasNext()) {
            val m = it.next()
            if (m.grabbed) continue
            m.x += m.vx * dt
            m.y = m.baseY + sin(time * 2f + m.phase) * 14f   // 물결에 위아래로 흔들린다.
            m.spin = sin(time * 1.5f + m.phase) * 8f
            if (m.x < -110f) {   // 놓쳤다.
                it.remove()
                missed++
                combo = 0
                missFlash = 1f
            }
        }
    }

    private fun updateFx(dt: Float) {
        val s = sparks.iterator()
        while (s.hasNext()) {
            val p = s.next()
            p.age += dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            if (p.age > 0.7f) s.remove()
        }
        val q = pops.iterator()
        while (q.hasNext()) {
            val p = q.next()
            p.age += dt
            p.y -= 60f * dt
            if (p.age > 0.9f) q.remove()
        }
    }

    // 끌던 쓰레기를 놓은 자리에 통이 있으면 판정한다.
    private fun drop(m: Item) {
        val bin = binRects.indexOfFirst { RectF(it.left - 24f, it.top - 40f, it.right + 24f, it.bottom).contains(m.x, m.y) }
        if (bin < 0) {   // 통이 아니면 다시 떠내려간다.
            m.grabbed = false
            m.baseY = m.y.coerceIn(150f, 520f)
            return
        }
        items.remove(m)
        val cx = binRects[bin].centerX()
        if (m.type.ordinal == bin) {
            combo++
            maxCombo = max(maxCombo, combo)
            val gain = 100 + min(combo - 1, 10) * 10
            score += gain
            correct++
            gained[bin]++
            binPulse[bin] = 1f
            pops.add(Pop("+$gain", cx, binRects[bin].top - 20f, Color.rgb(255, 235, 140)))
            if (combo >= 3) pops.add(Pop("콤보 $combo", cx, binRects[bin].top - 62f, Color.rgb(140, 235, 255)))
            for (i in 0 until 14) {
                val a = rnd.nextFloat() * 2f * PI.toFloat()
                val v = 100f + rnd.nextFloat() * 200f
                sparks.add(Spark(cx, binRects[bin].top + 20f, cos(a) * v, sin(a) * v - 120f, 5f + rnd.nextFloat() * 6f,
                    if (i % 2 == 0) Color.rgb(255, 230, 140) else Color.rgb(140, 235, 255)))
            }
        } else {
            wrong++
            combo = 0
            score = max(0, score - 50)
            binWrong[bin] = 1f
            pops.add(Pop("-50", cx, binRects[bin].top - 20f, Color.rgb(255, 110, 100)))
        }
    }

    // ───────── 그리기 ─────────

    override fun draw(g: Gfx) {
        Ui.dimBackground(g, R.drawable.background_battle_stage_1, 120)
        drawBubbles(g)

        if (phase == Phase.PLAY || phase == Phase.COUNT || phase == Phase.RESULT) {
            for (m in items) drawItem(g, m)
            for (i in 0 until 4) drawBin(g, i)
            drawHud(g)
        }
        for (s in sparks) {
            val a = (1f - s.age / 0.7f).coerceIn(0f, 1f)
            g.glow(s.x, s.y, s.size * 2.4f, Color.argb((230 * a).toInt(), Color.red(s.color), Color.green(s.color), Color.blue(s.color)))
        }
        for (p in pops) {
            val a = (1f - p.age / 0.9f).coerceIn(0f, 1f)
            Ui.text(g, p.text, p.x, p.y, 40f, Color.argb((255 * a).toInt(), Color.red(p.color), Color.green(p.color), Color.blue(p.color)))
        }
        if (missFlash > 0f) Ui.box(g, 0f, 120f, 18f, 560f, 9f, Color.argb((200 * missFlash).toInt(), 255, 70, 60))

        when (phase) {
            Phase.READY -> drawReady(g)
            Phase.COUNT -> drawCount(g)
            Phase.RESULT -> drawResult(g)
            else -> {}
        }
        if (!playing) back.draw(g)
        if (paused) drawPaused(g)
    }

    private fun drawPaused(g: Gfx) {
        Ui.box(g, 0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, 0f, Color.argb(180, 0, 10, 24))
        Ui.text(g, "일시정지", WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f - 40f, 70f, Color.rgb(255, 225, 130))
        Ui.text(g, "화면을 터치하면 계속해요", WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f + 50f, 34f)
    }

    // 끌던 쓰레기를 판정 없이 놓는다.
    private fun release() {
        held?.let {
            it.grabbed = false
            it.baseY = it.y.coerceIn(150f, 520f)
        }
        held = null
    }

    private fun pauseGame() {
        if (!playing) return
        release()
        paused = true
    }

    override fun onAppPause() = pauseGame()

    override fun onBack(): Boolean {
        when {
            paused -> paused = false
            playing -> pauseGame()
            else -> exit()
        }
        return true
    }

    private fun drawBubbles(g: Gfx) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 255, 255, 255) }
        for (i in 0 until 14) {
            val x = (i * 131f + 40f) % WORLD_WIDTH
            val y = WORLD_HEIGHT - ((time * (20f + i * 4f) + i * 97f) % (WORLD_HEIGHT + 40f)) + 20f
            g.circle(x + sin(time + i) * 8f, y, 4f + (i % 4) * 2f, p)
        }
    }

    private fun drawItem(g: Gfx, m: Item) {
        g.save()
        g.rotate(m.spin + (if (m.grabbed) 6f else 0f), m.x, m.y)
        val k = if (m.grabbed) 1.15f else 1f
        Ui.image(g, m.img, m.x, m.y, m.size * k, m.size * k)
        g.restore()
    }

    private fun drawBin(g: Gfx, i: Int) {
        val r = binRects[i]
        val hover = held?.let { r.contains(it.x, it.y) || RectF(r.left - 24f, r.top - 40f, r.right + 24f, r.bottom).contains(it.x, it.y) } == true
        val k = 1f + 0.12f * sin(binPulse[i] * PI.toFloat()) + (if (hover) 0.06f else 0f)
        val shake = sin(binWrong[i] * 30f) * 8f * binWrong[i]
        if (hover) g.glow(r.centerX(), r.centerY(), 150f, Color.argb(90, 140, 235, 255))
        val id = when (i) {
            0 -> R.drawable.interface_sort_bin_plastic
            1 -> R.drawable.interface_sort_bin_metal
            2 -> R.drawable.interface_sort_bin_glass
            else -> R.drawable.interface_sort_bin_oil
        }
        Ui.image(g, id, r.centerX() + shake, r.centerY(), BIN_W * k, BIN_H * k)
        if (binWrong[i] > 0f) {   // 틀린 통에 X
            val a = (255 * binWrong[i]).toInt()
            val cx = r.centerX()
            val cy = r.centerY()
            Ui.line(g, cx - 40f, cy - 40f, cx + 40f, cy + 40f, 16f, Color.argb(a, 255, 60, 50))
            Ui.line(g, cx + 40f, cy - 40f, cx - 40f, cy + 40f, 16f, Color.argb(a, 255, 60, 50))
        }
        Ui.text(g, trashOf(i).label, r.centerX(), r.top - 14f, 28f, Color.WHITE)
    }

    private fun drawHud(g: Gfx) {
        Ui.box(g, 36f, 30f, 360f, 110f, 40f, Color.argb(160, 0, 30, 60), Color.argb(170, 190, 235, 255), 2.5f)
        Ui.text(g, "점수", 74f, 70f, 28f, Color.rgb(200, 232, 250), Paint.Align.LEFT)
        Ui.text(g, score.toString(), 360f - 28f, 70f, 46f, Color.WHITE, Paint.Align.RIGHT)

        // 남은 시간: 거품 고리 안에 숫자
        Ui.image(g, R.drawable.interface_sort_ring, WORLD_WIDTH / 2f, 80f, 128f)
        val secs = Math.ceil(left.toDouble()).toInt()
        Ui.text(g, secs.toString(), WORLD_WIDTH / 2f, 80f, 50f, if (left <= 5f && phase == Phase.PLAY) Color.rgb(255, 110, 100) else Color.WHITE)

        if (combo >= 2) {
            Ui.text(g, "콤보 $combo", WORLD_WIDTH - 60f, 70f, 46f + min(combo, 10) * 1.5f, Color.rgb(255, 225, 130), Paint.Align.RIGHT)
        }
    }

    private fun drawReady(g: Gfx) {
        Ui.box(g, 300f, 120f, 1300f, 600f, 40f, Color.argb(225, 6, 28, 52), Color.rgb(255, 215, 110), 5f)
        Ui.text(g, "쓰레기 분류", WORLD_WIDTH / 2f, 190f, 62f, Color.rgb(255, 225, 130))
        Ui.text(g, "떠내려오는 쓰레기를 끌어서 알맞은 통에 넣으세요", WORLD_WIDTH / 2f, 262f, 36f)
        Ui.text(g, "제한 시간 ${GAME_SECONDS.toInt()}초 · 연속으로 맞히면 콤보 보너스 · 틀리면 감점", WORLD_WIDTH / 2f, 312f, 28f, Color.rgb(200, 232, 250))
        for (i in 0 until 4) {
            val cx = 520f + i * 187f
            Ui.image(g, listOf(R.drawable.interface_sort_bin_plastic, R.drawable.interface_sort_bin_metal, R.drawable.interface_sort_bin_glass, R.drawable.interface_sort_bin_oil)[i], cx, 410f, 100f, 110f)
            Ui.text(g, trashOf(i).label, cx, 488f, 28f)
        }
        val left = DailyData.sortPlaysLeft()
        Ui.text(g, "오늘 남은 횟수  $left / ${DailyData.SORT_FREE_PLAYS}", WORLD_WIDTH / 2f - 190f, 548f, 32f, if (left > 0) Color.WHITE else Color.rgb(255, 120, 110))
        Ui.text(g, "최고 점수  ${DailyData.sortBest()}", WORLD_WIDTH / 2f + 230f, 548f, 32f, Color.rgb(255, 225, 130))

        val can = left > 0
        Ui.box(g, startRect.left, startRect.top, startRect.right, startRect.bottom, 45f, if (can) Color.rgb(30, 150, 195) else Color.rgb(60, 78, 100), Color.argb(220, 255, 255, 255), 3f)
        if (startArea.pressed) Ui.box(g, startRect.left, startRect.top, startRect.right, startRect.bottom, 45f, Color.argb(90, 0, 0, 0))
        Ui.text(g, if (can) "시작" else "오늘 횟수를 모두 썼어요", startRect.centerX(), startRect.centerY(), 40f)
    }

    private fun drawCount(g: Gfx) {
        val n = 3 - (phaseT / (COUNT_SECONDS / 3f)).toInt().coerceIn(0, 2)
        val frac = (phaseT / (COUNT_SECONDS / 3f)) % 1f
        Ui.text(g, n.toString(), WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f - 40f, 190f * (1.25f - 0.25f * frac), Color.argb((255 * (1f - frac * 0.6f)).toInt(), 255, 235, 150))
    }

    private fun drawResult(g: Gfx) {
        val open = min(1f, phaseT / 0.3f)
        Ui.box(g, 0f, 0f, WORLD_WIDTH, WORLD_HEIGHT, 0f, Color.argb((150 * open).toInt(), 0, 10, 24))
        Ui.box(g, 380f, 70f, 1220f, 620f, 40f, Color.argb(240, 6, 28, 52), Color.rgb(255, 215, 110), 5f)
        Ui.text(g, "분류 완료!", WORLD_WIDTH / 2f, 140f, 62f, Color.rgb(255, 225, 130))
        Ui.text(g, "$score 점", WORLD_WIDTH / 2f, 232f, 84f)
        if (newBest) Ui.text(g, "오늘 최고 기록!", WORLD_WIDTH / 2f + 290f, 232f, 32f, Color.rgb(255, 120, 110))
        val total = correct + wrong
        val acc = if (total > 0) (correct * 100f / total).toInt() else 0
        Ui.text(g, "정확도 $acc%   ·   최고 콤보 $maxCombo   ·   놓친 쓰레기 $missed", WORLD_WIDTH / 2f, 310f, 32f, Color.rgb(200, 232, 250))

        // 얻은 것: 정화 조각 + 재료
        CurrencyIcon.draw(g, Currency.SHARD, WORLD_WIDTH / 2f - 110f, 392f, 30f)
        Ui.text(g, "정화 조각 +$rewardShards", WORLD_WIDTH / 2f - 66f, 392f, 40f, Color.WHITE, Paint.Align.LEFT)
        Ui.text(g, "모은 재료 (문어 상인에게 가져가요)", WORLD_WIDTH / 2f, 462f, 28f, Color.rgb(200, 232, 250))
        for (i in 0 until 4) {
            val cx = 520f + i * 187f
            Ui.text(g, "${trashOf(i).label} +${gained[i]}", cx, 520f, 30f)
            Ui.text(g, "보유 ${DailyData.material(trashOf(i))}", cx, 560f, 24f, Color.rgb(170, 205, 225))
        }

        val again = DailyData.sortPlaysLeft() > 0
        Ui.box(g, againRect.left, againRect.top, againRect.right, againRect.bottom, 45f, if (again) Color.rgb(30, 150, 195) else Color.rgb(60, 78, 100), Color.argb(220, 255, 255, 255), 3f)
        if (againArea.pressed) Ui.box(g, againRect.left, againRect.top, againRect.right, againRect.bottom, 45f, Color.argb(90, 0, 0, 0))
        Ui.text(g, if (again) "다시 하기 (${DailyData.sortPlaysLeft()}회)" else "횟수를 모두 썼어요", againRect.centerX(), againRect.centerY(), 36f)
        Ui.box(g, exitRect.left, exitRect.top, exitRect.right, exitRect.bottom, 45f, Color.rgb(60, 82, 118), Color.argb(220, 255, 255, 255), 3f)
        if (exitArea.pressed) Ui.box(g, exitRect.left, exitRect.top, exitRect.right, exitRect.bottom, 45f, Color.argb(90, 0, 0, 0))
        Ui.text(g, "나가기", exitRect.centerX(), exitRect.centerY(), 36f)
    }

    // ───────── 터치 ─────────

    override fun onTouch(action: Int, x: Float, y: Float) {
        if (paused) {
            if (resumeArea.onTouch(action, x, y)) paused = false
            return
        }
        if (!playing) back.onTouch(action, x, y)
        if (startArea.onTouch(action, x, y)) startCount()
        if (againArea.onTouch(action, x, y)) startCount()
        if (exitArea.onTouch(action, x, y)) exit()
        if (phase != Phase.PLAY) return

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                // 위에 그려진(나중에 만든) 것부터 잡는다.
                val m = items.lastOrNull { hypot(x - it.x, y - it.y) <= it.size * 0.7f }
                if (m != null) {
                    m.grabbed = true
                    held = m
                    grabDx = m.x - x
                    grabDy = m.y - y
                }
            }
            MotionEvent.ACTION_MOVE -> held?.let {
                it.x = (x + grabDx).coerceIn(30f, WORLD_WIDTH - 30f)
                it.y = (y + grabDy).coerceIn(100f, WORLD_HEIGHT - 20f)
            }
            MotionEvent.ACTION_UP -> held?.let {
                held = null
                drop(it)
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
    }

    private companion object {
        const val GAME_SECONDS = 30f
        const val COUNT_SECONDS = 2.4f
        const val BIN_W = 176f
        const val BIN_H = 204f
        const val BIN_TOP = 596f
        val BIN_CX = floatArrayOf(280f, 626f, 972f, 1318f)
    }
}
