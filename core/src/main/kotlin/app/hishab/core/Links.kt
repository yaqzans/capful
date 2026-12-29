package app.hishab.core

import java.io.DataInputStream

/**
 * What things are and what they are for, out of a dictionary (WordNet 3.0, made by `tools/words/links/export.py`): cheddar is a
 * cheese, a kiln is for pottery. The map of meanings only knows what stands near what, and milk stands near cheese as well.
 */
internal object Links {
    private class Book(val at: Map<String, Int>, val names: List<String>, val from: IntArray, val data: ByteArray)

    private val book: Book? by lazy {
        val file = Links::class.java.getResourceAsStream("/links.bin") ?: return@lazy null
        DataInputStream(file.buffered(1 shl 16)).use { d ->
            val names = ByteArray(d.readInt()).also(d::readFully).decodeToString().split("\n")
            val data = d.readBytes()
            val from = IntArray(names.size); var p = 0
            for (i in names.indices) { from[i] = p; p += 1 + 3 * (data[p].toInt() and 0xFF) }
            Book(HashMap<String, Int>(names.size * 2).also { m -> names.forEachIndexed { i, w -> m[w] = i } }, names, from, data)
        }
    }

    private fun id(b: Book, w: String): Int? = b.at[w] ?: b.at[w.removeSuffix("s")] ?: b.at[w.removeSuffix("es")] ?: if (w.endsWith("ies")) b.at[w.dropLast(3) + "y"] else null

    private inline fun Book.each(i: Int, use: (Int, Int) -> Unit) {
        var p = from[i]; val n = data[p++].toInt() and 0xFF
        repeat(n) { use(((data[p].toInt() and 0xFF) shl 8) or (data[p + 1].toInt() and 0xFF), data[p + 2].toInt() and 0xFF); p += 3 }
    }

    fun knows(word: String) = book?.let { id(it, word) } != null

    /** How surely [thing] belongs to [name], from 0 to 1. Above 0.7 it is one of them, below that the definition says so. */
    fun of(thing: String, name: String): Double {
        val b = book ?: return 0.0
        val t = id(b, thing); val n = id(b, name)
        if (t == null || n == null) return 0.0
        if (t == n) return 1.0
        var best = 0
        b.each(t) { i, v -> if (i == n) best = maxOf(best, v) }
        b.each(n) { i, v -> if (i == t) best = maxOf(best, minOf(v * 8 / 10, 56)) }
        return best / 100.0
    }

    /** Two of the same sort, like a guitar and a violin: near each other in every way, and still no part of one another. */
    fun siblings(a: String, c: String): Boolean {
        val b = book ?: return false
        val x = id(b, a) ?: return false; val y = id(b, c) ?: return false
        val mine = HashSet<Int>(); b.each(x) { i, v -> if (v >= 80) mine += i }
        var same = false; b.each(y) { i, v -> if (v >= 80 && i in mine) same = true }
        return same
    }
}
