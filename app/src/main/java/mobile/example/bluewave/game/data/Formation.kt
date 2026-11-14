package mobile.example.bluewave.game.data

// 전투 편성 칸. 같은 수호자는 한 칸에만 들어가고, 최소 1명은 남아 있어야 한다.
class Formation(initial: List<String?>) {
    private val slots: MutableList<String?> = MutableList(SIZE) { initial.getOrNull(it) }

    val ids: List<String?> get() = slots.toList()
    val count: Int get() = slots.count { it != null }

    operator fun get(index: Int): String? = slots[index]

    fun has(id: String) = slots.contains(id)

    // 첫 빈 칸에 넣는다. 이미 있거나 칸이 없으면 false
    fun equip(id: String): Boolean {
        if (has(id)) return false
        val i = slots.indexOf(null)
        if (i < 0) return false
        slots[i] = id
        return true
    }

    // 빈 칸 index에 넣는다. 이미 다른 칸에 있으면 옮긴다. 빈 칸이 아니거나 이미 그 칸이면 false
    fun place(index: Int, id: String): Boolean {
        if (slots[index] != null) return false
        val old = slots.indexOf(id)
        if (old >= 0) slots[old] = null
        slots[index] = id
        return true
    }

    // 마지막 1명은 뺄 수 없다.
    fun unequip(id: String): Boolean {
        val i = slots.indexOf(id)
        if (i < 0 || count <= 1) return false
        slots[i] = null
        return true
    }

    companion object {
        const val SIZE = 5
    }
}
