package mobile.example.bluewave

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import mobile.example.bluewave.game.core.Assets
import mobile.example.bluewave.game.core.GameView
import mobile.example.bluewave.game.data.DailyData
import mobile.example.bluewave.game.data.PlayerData
import mobile.example.bluewave.game.data.StageInfo
import mobile.example.bluewave.game.scene.BattleScene
import mobile.example.bluewave.game.data.Raid
import mobile.example.bluewave.game.scene.BountyScene
import mobile.example.bluewave.game.scene.FormationScene
import mobile.example.bluewave.game.scene.GachaScene
import mobile.example.bluewave.game.scene.JournalScene
import mobile.example.bluewave.game.scene.OctopusShopScene
import mobile.example.bluewave.game.scene.RaidScene
import mobile.example.bluewave.game.scene.SortGameScene
import mobile.example.bluewave.game.scene.LobbyScene
import mobile.example.bluewave.game.scene.StageSelectScene
import mobile.example.bluewave.game.scene.TitleScene
import mobile.example.bluewave.game.scene.UpgradeScene

// 앱의 시작점. GameView를 화면에 붙이고 어떤 Scene을 보여줄지 정한다.
// 화면 흐름: Title -> Lobby ->
// onResume / onPause에서 게임 루프와 배경음악을 켜고 끈다.
class MainActivity : ComponentActivity() {

    private lateinit var gameView: GameView

    // 시작 화면 배경음악. 로비로 넘어가면 서서히 줄여서 끈다.
    private var backgroundMusic: MediaPlayer? = null
    private var fadingMusic: MediaPlayer? = null   // 줄이는 중인 음악 (앱을 나가면 바로 해제한다.)
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Assets.init(this)
        PlayerData.init(this)
        DailyData.init(this)

        gameView = GameView(this)
        setContentView(gameView)
        showTitle()
        handleBack()

        enterFullScreen()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // 뒤로가기는 현재 장면이 먼저 처리하고, 처리하지 않으면(시작/로비) 기본 동작을 한다.
    private fun handleBack() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val callback = this
                gameView.back {
                    runOnUiThread {
                        callback.isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        callback.isEnabled = true
                    }
                }
            }
        })
    }

    // 화면 이동은 changeScene으로 한다. (전환 효과 포함)
    private fun showTitle() {
        startBackgroundMusic()
        gameView.changeScene { TitleScene(onStart = { showLobby() }) }
    }

    private fun showLobby() {
        stopBackgroundMusic()
        gameView.changeScene {
            LobbyScene(
                onExplore = { showStageSelect() }, onUpgrade = { showUpgrade() }, onGacha = { showGacha() },
                onJournal = { gameView.changeScene { JournalScene(exit = { showLobby() }) } },
                onBounty = { gameView.changeScene { BountyScene(exit = { showLobby() }) } },
                onSort = { gameView.changeScene { SortGameScene(exit = { showLobby() }) } },
                onShop = { gameView.changeScene { OctopusShopScene(exit = { showLobby() }) } },
                onFormation = { gameView.changeScene { FormationScene(exit = { showLobby() }) } },
                onRaid = { showRaid() }
            )
        }
    }

    private fun showRaid() {
        gameView.changeScene { RaidScene(exit = { showLobby() }, onChallenge = { showRaidBattle() }) }
    }

    private fun showRaidBattle() {
        gameView.changeScene { BattleScene(Raid.stage, exit = { showRaid() }) }
    }

    private fun showGacha() {
        gameView.changeScene { GachaScene(exit = { showLobby() }) }
    }

    private fun showUpgrade() {
        gameView.changeScene { UpgradeScene(exit = { showLobby() }) }
    }

    private fun showStageSelect(page: Int = 0) {
        gameView.changeScene {
            StageSelectScene(exit = { showLobby() }, onStartBattle = { info -> showBattle(info) }, startPage = page)
        }
    }

    // 전투 화면에서 나가면 해당 월드의 스테이지 선택으로 돌아간다.
    private fun showBattle(info: StageInfo) {
        gameView.changeScene { BattleScene(info, exit = { showStageSelect(info.id.substringBefore('-').toInt() - 1) }) }
    }

    private fun startBackgroundMusic() {
        if (backgroundMusic != null) return
        backgroundMusic = MediaPlayer.create(this, R.raw.background_music_title)?.apply {
            // 게임 소리로 분류
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            isLooping = true
            setVolume(MUSIC_VOLUME, MUSIC_VOLUME)
            start()
        }
    }

    // 볼륨을 0.5초 동안 줄인 뒤 해제한다.
    // 장면(GL 스레드)에서도 불리므로 UI 스레드로 옮겨 처리한다.
    private fun stopBackgroundMusic() = runOnUiThread {
        val player = backgroundMusic ?: return@runOnUiThread
        backgroundMusic = null
        fadingMusic = player
        val steps = 10
        for (i in 1..steps) {
            handler.postDelayed({
                if (i < steps) {
                    val v = MUSIC_VOLUME * (1f - i / steps.toFloat())
                    runCatching { player.setVolume(v, v) }
                } else {
                    releaseFadingMusic()
                }
            }, i * 50L)
        }
    }

    private fun releaseFadingMusic() {
        handler.removeCallbacksAndMessages(null)
        fadingMusic?.let {
            runCatching { it.stop() }
            it.release()
        }
        fadingMusic = null
    }

    private fun enterFullScreen() {
        // 상태바/내비게이션 바를 숨기고 전체 화면 사용 (카메라 구멍 영역까지 포함)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterFullScreen()
    }

    override fun onResume() {
        super.onResume()
        gameView.resume()
        backgroundMusic?.start()
    }

    override fun onPause() {
        releaseFadingMusic()
        backgroundMusic?.pause()
        gameView.pause()
        super.onPause()
    }

    override fun onDestroy() {
        releaseFadingMusic()
        backgroundMusic?.release()
        backgroundMusic = null
        super.onDestroy()
    }

    companion object {
        private const val MUSIC_VOLUME = 0.4f
    }
}
