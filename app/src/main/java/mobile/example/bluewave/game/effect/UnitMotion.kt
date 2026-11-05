package mobile.example.bluewave.game.effect

import mobile.example.bluewave.game.core.Gfx

// 전투 유닛 한 명의 동작과 그리기를 맡는 모션. (창기사, 물고기, 워 타이거, 인어가 구현한다.)
// 전투 판단(언제 공격하나, 피해)은 BattleScene이 하고, 모션은 동작/이펙트/그리기만 맡는다.
//   startAttack(gap)을 부르면 공격 동작이 시작되고, 피해를 줄 순간마다 생성할 때 받은 콜백을 부른다.
//   gap은 공격 시작 때 대상까지의 거리(맵 길이)이고, 돌진/도약 거리를 정하는 데 쓴다.
interface UnitMotion {
    var extraX: Float          // 넉백 등으로 더해지는 쏠림(맵 길이)
    var extraLean: Float       // 넉백 등으로 더해지는 기울기(도)
    val shake: Float           // 화면 흔들림 세기
    val flash: Float           // 화면 번쩍임 (0 ~ 0.16)
    val attacking: Boolean     // 공격 동작 중인가 (시작한 공격은 끝까지 진행한다.)

    fun startAttack(gap: Float)
    fun interrupt()            // 밀려나는 등 공격이 끊길 때
    fun update(dt: Float, x: Float, groundY: Float, moving: Boolean, steps: Float)
    fun draw(g: Gfx)
}
