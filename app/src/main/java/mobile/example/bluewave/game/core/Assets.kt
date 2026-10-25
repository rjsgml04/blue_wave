package mobile.example.bluewave.game.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes

// drawable 이미지를 Bitmap으로 한 번만 읽어 두고 재사용하는 캐시.
// MainActivity.onCreate에서 init() 후, 각 Scene이 bitmap(R.drawable.xxx)으로 가져다 쓴다.
object Assets {
    private lateinit var appContext: Context
    private val cache = HashMap<Int, Bitmap>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun bitmap(@DrawableRes id: Int): Bitmap = cache.getOrPut(id) {
        // 화면 밀도에 맞춰 크기가 바뀌지 않게 한다.
        val options = BitmapFactory.Options().apply { inScaled = false }
        BitmapFactory.decodeResource(appContext.resources, id, options)
    }

    fun clear() {
        cache.clear()
    }
}
