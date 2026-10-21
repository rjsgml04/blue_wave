package mobile.example.bluewave.game.data

import android.graphics.Color

// 수호자 등급. label은 화면(탭)에 보이는 이름, color는 등급을 나타내는 대표 색.
enum class Grade(val label: String, val color: Int) {
    BASIC("기본", Color.rgb(190, 225, 235)),
    RARE("희귀", Color.rgb(90, 160, 255)),
    HERO("영웅", Color.rgb(200, 110, 255)),
    LEGEND("전설", Color.rgb(255, 205, 70))
}
