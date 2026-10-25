# BlueWave 작업 규칙

- **사용자가 "커밋해"라고 명시하기 전에는 절대 커밋/푸시하지 않는다.** (구현 중이거나 작업이 끝났어도 마찬가지. 커밋하라고 하면 기능별로 묶어 간단명료한 메시지로 작성한다.)
- 사용자가 말한 것만 구현한다. 요청하지 않은 기능은 추가하지 않는다.
- 터미널 빌드는 `JAVA_HOME`을 `C:\Program Files\Android\Android Studio\jbr`로 지정한다.
- **모든 그리기는 OpenGL ES 3.0으로 구현한다.** `game/core/Gfx.kt`(배치 2D 렌더러)와 `GameView`(GLSurfaceView + Renderer)를 통해서만 그린다. Scene은 `draw(g: Gfx)`에서 `g.bitmap/rect/circle/roundRect/text/...`만 호출하고, `android.graphics.Canvas`로 화면에 직접 그리지 않는다. (`Paint`는 색/알파/선 굵기를 담는 값으로만 쓴다.)
- 화면 확인은 에뮬레이터(`adb`, `$LOCALAPPDATA/Android/Sdk/platform-tools`)에 `:app:installDebug` 후 스크린샷으로 한다.
