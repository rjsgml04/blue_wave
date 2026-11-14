package mobile.example.bluewave

import mobile.example.bluewave.game.data.Formation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormationTest {

    @Test
    fun 칸은_항상_5개() {
        assertEquals(5, Formation(emptyList()).ids.size)
        assertEquals(5, Formation(List(9) { "c$it" }).ids.size)
    }

    @Test
    fun 편성은_첫_빈_칸에_들어간다() {
        val f = Formation(listOf("a", null, "c"))
        assertTrue(f.equip("d"))
        assertEquals(listOf("a", "d", "c", null, null), f.ids)
    }

    @Test
    fun 이미_편성했거나_칸이_가득하면_실패() {
        val f = Formation(listOf("a", "b", "c", "d"))
        assertFalse(f.equip("a"))
        assertTrue(f.equip("e"))
        assertFalse(f.equip("f"))
        assertEquals(5, f.count)
    }

    @Test
    fun 빈_칸에_넣으면_다른_칸에_있던_것은_옮겨진다() {
        val f = Formation(listOf("a", "b", null, null, null))
        assertTrue(f.place(3, "a"))
        assertEquals(listOf(null, "b", null, "a", null), f.ids)
    }

    @Test
    fun 채워진_칸에는_넣을_수_없다() {
        val f = Formation(listOf("a", "b"))
        assertFalse(f.place(0, "c"))
        assertEquals("a", f[0])
    }

    @Test
    fun 해제하면_칸이_비고_마지막_1명은_해제할_수_없다() {
        val f = Formation(listOf("a", "b"))
        assertTrue(f.unequip("a"))
        assertNull(f[0])
        assertFalse(f.unequip("b"))
        assertFalse(f.unequip("zzz"))
        assertEquals(1, f.count)
    }

    @Test
    fun ids는_복사본이다() {
        val f = Formation(listOf("a"))
        val snapshot = f.ids
        f.equip("b")
        assertEquals(listOf("a", null, null, null, null), snapshot)
    }
}
