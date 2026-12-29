package app.hishab.core

/** A part of the home screen people can show, hide and move. */
enum class Block(val label: String) {
    /** Belongs to the total, so it always sits right under it. */
    LINE("The month you can drag"),
    BUDGET("Your budget"),
    PLACES("Where it is"),
    DAYS("Latest"),
    RING("Spent this month"),
    BILLS("Coming up"),
    OWED("Owed"),
    HELD("Held for others"),
    DAILY("Each day"),
    PEOPLE("People you pay"),
}

data class Shown(val block: Block, val on: Boolean = true)

/** What is on the home screen, from top to bottom. */
object Layout {
    /** Little on purpose. The money and the insights have their own sections, one touch away. */
    val usual = Block.entries.map { Shown(it, it == Block.LINE || it == Block.BUDGET || it == Block.DAYS) }

    fun write(layout: List<Shown>) = layout.joinToString(",") { (if (it.on) "" else "-") + it.block.name }

    /** Parts added in a newer version of the app go at the end, so a saved screen never loses anything. */
    fun read(text: String?): List<Shown> {
        if (text == null) return usual
        val saved = text.split(",").mapNotNull { word ->
            Block.entries.find { it.name == word.removePrefix("-") }?.let { Shown(it, !word.startsWith("-")) }
        }.distinctBy { it.block }
        // The budget is there to be found, so it comes in at the top.
        val new = usual.filter { u -> saved.none { it.block == u.block } }
        val all = new.filter { it.block == Block.BUDGET } + saved + new.filter { it.block != Block.BUDGET }
        return all.sortedBy { it.block != Block.LINE }
    }

    /** Moves a part one step up (-1) or down (1). The line stays first. */
    fun move(layout: List<Shown>, block: Block, by: Int): List<Shown> {
        val from = layout.indexOfFirst { it.block == block }
        val to = from + by
        if (from < 1 || to !in 1..layout.lastIndex) return layout
        return layout.toMutableList().apply { add(to, removeAt(from)) }
    }
}
