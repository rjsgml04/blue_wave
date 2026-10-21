package mobile.example.bluewave.game.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes

// 이미지를 한 번만 읽어 두고 다시 쓰는 캐시.
// 역할: res/drawable의 이미지를 Bitmap으로 읽어 메모리에 보관한다. (같은 이미지를 매번 읽으면 느리기 때문)
// 흐름: MainActivity.onCreate에서 init() -> TitleScene 등이 bitmap(R.drawable.xxx)으로 가져다 씀
object Assets {
    private lateinit var appContext: Context
    private val cache = HashMap<Int, Bitmap>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    // 예: Assets.bitmap(R.drawable.background_title)
    fun bitmap(@DrawableRes id: Int): Bitmap = cache.getOrPut(id) {
        // inScaled = false: 화면 밀도에 맞춰 이미지를 멋대로 늘리거나 줄이지 않는다.
        val options = BitmapFactory.Options().apply { inScaled = false }
        BitmapFactory.decodeResource(appContext.resources, id, options)
    }

    fun clear() {
        cache.clear()
    }
}
