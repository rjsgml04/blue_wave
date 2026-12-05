package mobile.example.bluewave.game.data

// 전투 승패 판정. 적 목표(적 성 또는 보스)와 아군 성이 같은 순간에 무너지면 승리다.
enum class BattleOutcome {
    ONGOING, WIN, LOSE;

    companion object {
        fun judge(allyHp: Int, enemyHp: Int): BattleOutcome = when {
            enemyHp <= 0 -> WIN
            allyHp <= 0 -> LOSE
            else -> ONGOING
        }
    }
}
