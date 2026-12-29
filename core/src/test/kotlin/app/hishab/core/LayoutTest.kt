package app.hishab.core

import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutTest {
    @Test fun savedScreensComeBack() {
        val mine = Layout.move(Layout.usual, Block.DAILY, -1).map { if (it.block == Block.OWED) it.copy(on = false) else it }
        assertEquals(mine, Layout.read(Layout.write(mine)))
        assertEquals(Layout.usual, Layout.read(null))
    }

    @Test fun nothingGetsLost() {
        val old = Layout.read("DAYS,-RING,GONE,DAYS")
        assertEquals(Block.entries.toSet(), old.map { it.block }.toSet())
        assertEquals(Block.entries.size, old.size)
        assertEquals(listOf(Shown(Block.LINE), Shown(Block.BUDGET), Shown(Block.DAYS), Shown(Block.RING, false)), old.take(4))
    }

    @Test fun movingStopsAtTheEnds() {
        assertEquals(Layout.usual, Layout.move(Layout.usual, Block.BUDGET, -1))
        assertEquals(Layout.usual, Layout.move(Layout.usual, Block.LINE, 1))
        assertEquals(Layout.usual, Layout.move(Layout.usual, Block.PEOPLE, 1))
        assertEquals(Block.PLACES, Layout.move(Layout.usual, Block.PLACES, 1)[3].block)
    }
}
