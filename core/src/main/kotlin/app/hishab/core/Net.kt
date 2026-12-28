package app.hishab.core

import java.io.DataInputStream
import kotlin.math.exp
import kotlin.math.tanh

/**
 * A small network that reads a sentence from both ends and says two things: what every number in it means (see [Roles]), and
 * which words are the thing that was bought. It was taught with tools/words/roles/net.py, weighs a few hundred kilobytes, and
 * runs on the phone in a few thousandths of a second. Nothing is sent anywhere.
 */
internal class Net(private val words: Map<String, Int>, private val kinds: String, private val seen: Grid, private val first: Layer, private val a: Pair<Gate, Gate>, private val b: Pair<Gate, Gate>, private val role: Layer, private val thing: Layer) {
    /** Rows of small numbers, each row with its own size of step. */
    class Grid(val rows: Int, val cols: Int, private val cells: ByteArray, private val step: FloatArray) {
        fun row(r: Int, into: FloatArray, at: Int) { for (c in 0 until cols) into[at + c] = cells[r * cols + c] * step[r] }
        /** The sum over a row times [x]. */
        fun dot(r: Int, x: FloatArray): Float { var s = 0f; var i = r * cols; for (c in 0 until cols) s += cells[i++] * x[c]; return s * step[r] }
    }
    class Layer(val grid: Grid, val base: FloatArray) { fun of(x: FloatArray) = FloatArray(grid.rows) { grid.dot(it, x) + base[it] } }

    /** One direction of reading: remembers what came before, and decides at every word what to keep. */
    class Gate(private val from: Layer, private val kept: Layer) {
        val size = from.grid.rows / 3
        fun read(x: List<FloatArray>, back: Boolean): Array<FloatArray> {
            val out = Array(x.size) { FloatArray(0) }; var h = FloatArray(size)
            for (i in if (back) x.indices.reversed() else x.indices) {
                val p = from.of(x[i]); val q = kept.of(h); val n = FloatArray(size)
                for (k in 0 until size) {
                    val reset = sigmoid(p[k] + q[k]); val keep = sigmoid(p[size + k] + q[size + k])
                    n[k] = (1 - keep) * tanh(p[2 * size + k] + reset * q[2 * size + k]) + keep * h[k]
                }
                h = n; out[i] = n
            }
            return out
        }
    }

    /** One step of reading: a word, or a number of one or several words. */
    class Step(val word: String?, val value: Double = 0.0, val spelled: Boolean = false)
    /** For every step what it means and how sure that is (numbers only), and how likely it belongs to the thing. */
    class Seen(val role: Char, val sure: Double, val thing: Double)

    fun read(steps: List<Step>): List<Seen> {
        if (steps.isEmpty()) return emptyList()
        val sums = steps.filter { it.word == null }.map { it.value }; val most = sums.maxOrNull() ?: 0.0; val least = sums.minOrNull() ?: 0.0
        val x = steps.map { s ->
            val v = FloatArray(seen.cols + MAP + LOOKS); seen.row(if (s.word == null) 1 else words[s.word] ?: 0, v, 0)
            if (s.word != null) Meaning.point(s.word)?.let { p -> for (i in 0 until MAP) v[seen.cols + i] = p[i] }
            else {
                val n = s.value; val at = seen.cols + MAP
                listOf(true, n == Math.floor(n), n <= 3, n > 3 && n <= 12, n > 12 && n <= 60, n > 60 && n <= 300, n > 300, s.spelled, n == most, n == least, sums.size == 1).forEachIndexed { i, on -> v[at + i] = if (on) 1f else 0f }
                v[at + 11] = minOf(sums.size, 8) / 8f
            }
            first.of(v).also { for (i in it.indices) it[i] = tanh(it[i]) }
        }
        val y = both(a, x); val z = both(b, y)
        return steps.indices.map { i ->
            val q = y[i] + z[i]
            val t = sigmoid(thing.of(q)[0]).toDouble()
            if (steps[i].word != null) Seen(' ', 0.0, t) else {
                val s = role.of(q); val top = s.max(); val e = s.map { exp((it - top).toDouble()) }; val at = s.indices.maxBy { s[it] }
                Seen(kinds[at], e[at] / e.sum(), t)
            }
        }
    }

    private fun both(g: Pair<Gate, Gate>, x: List<FloatArray>): List<FloatArray> { val l = g.first.read(x, false); val r = g.second.read(x, true); return x.indices.map { l[it] + r[it] } }

    companion object {
        private const val MAP = 48
        private const val LOOKS = 12
        private fun sigmoid(x: Float) = 1f / (1f + exp(-x))

        val learned: Net? by lazy {
            val file = Net::class.java.getResourceAsStream("/net.bin") ?: return@lazy null
            DataInputStream(file.buffered(1 shl 16)).use { d ->
                val kinds = ByteArray(d.readInt()).also(d::readFully).decodeToString()
                // The first two rows are for words it has never seen, and for numbers.
                val words = ByteArray(d.readInt()).also(d::readFully).decodeToString().split("\n").withIndex().associate { it.value to it.index + 2 }
                fun grid(): Grid { val r = d.readInt(); val c = d.readInt(); val step = FloatArray(r) { d.readFloat() }; return Grid(r, c, ByteArray(r * c).also(d::readFully), step) }
                fun layer(): Layer = grid().let { g -> Layer(g, FloatArray(g.rows) { d.readFloat() }) }
                fun gates() = Gate(layer(), layer()) to Gate(layer(), layer())
                Net(words, kinds, grid(), layer(), gates(), gates(), layer(), layer())
            }
        }
    }
}
