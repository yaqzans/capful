package app.hishab.core

import java.io.DataInputStream
import java.text.Normalizer
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * What kind of sentence it is: something to write down, a question about the days to come, an order, a thing to remember. Two people never
 * say it the same way, so this goes by meaning: every word (or piece of one) is a point, the sentence is the middle of them, and a small
 * table says what lies there. A few thousand sums and nothing more, so it is instant on any phone. Made by tools/words/intents/export.py.
 */
internal object Wants {
    /** [sure] is between 0 and 1. */
    data class Want(val kind: String, val sure: Double)
    const val ENTRY = "entry"

    private class Table(val places: HashMap<String, Int>, val size: Int, val points: ByteArray, val kinds: List<String>, val weight: FloatArray, val bias: FloatArray)

    private val table: Table? by lazy {
        val file = Wants::class.java.getResourceAsStream("/wants.bin") ?: return@lazy null
        DataInputStream(file.buffered(1 shl 16)).use { d ->
            val count = d.readInt(); val size = d.readInt(); val names = ByteArray(d.readInt()); val labels = ByteArray(d.readInt()); d.readFully(names); d.readFully(labels)
            val places = HashMap<String, Int>(count * 2); names.decodeToString().split("\n").forEachIndexed { i, w -> places[w] = i }
            val points = ByteArray(count * size).also(d::readFully); val kinds = labels.decodeToString().split("\n")
            Table(places, size, points, kinds, FloatArray(kinds.size * size) { d.readFloat() }, FloatArray(kinds.size) { d.readFloat() })
        }
    }

    fun warmUp() { table }

    private val NUMBER = Regex("\\d[\\d.,]*")
    private val PIECE = Regex("[\\p{L}\\p{N}_]+|[^\\p{L}\\p{N}_\\s]")
    private val MARKS = Regex("\\p{Mn}+")

    /** Every word in the largest pieces that are known. What isn't known at all says nothing. */
    private fun pieces(t: Table, text: String): List<Int> = buildList {
        for (m in PIECE.findAll(MARKS.replace(Normalizer.normalize(NUMBER.replace(text.lowercase().replace('’', '\''), "100"), Normalizer.Form.NFD), ""))) {
            val w = m.value; var at = 0; val some = ArrayList<Int>()
            while (at < w.length) {
                var end = w.length; var found = -1
                while (end > at) { found = t.places[(if (at > 0) "##" else "") + w.substring(at, end)] ?: -1; if (found >= 0) break; end-- }
                if (found < 0) { some.clear(); break }
                some += found; at = end
            }
            addAll(some)
        }
    }

    /** Where a sentence lies, as a direction of length one. Null when not a word of it is known. */
    fun point(text: String): FloatArray? {
        val t = table ?: return null; val all = pieces(t, text.take(300)).ifEmpty { return null }
        val sum = IntArray(t.size)
        for (i in all) { val from = i * t.size; for (j in 0 until t.size) sum[j] += t.points[from + j].toInt() }
        var long = 0.0; for (x in sum) long += x.toDouble() * x
        val l = sqrt(long).toFloat().takeIf { it > 0 } ?: return null
        return FloatArray(t.size) { sum[it] / l }
    }

    fun close(a: FloatArray, b: FloatArray): Double { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s.toDouble() }

    fun of(text: String): Want? {
        val t = table ?: return null; val p = point(text) ?: return null
        val score = DoubleArray(t.kinds.size) { k -> var s = t.bias[k]; val from = k * t.size; for (j in 0 until t.size) s += p[j] * t.weight[from + j]; s.toDouble() }
        val top = score.max(); val all = score.sumOf { exp(it - top) }; val best = score.indices.maxBy { score[it] }
        return Want(t.kinds[best], 1 / all)
    }
}
