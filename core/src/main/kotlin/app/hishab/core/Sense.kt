package app.hishab.core

import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * What happened with the money, learned from about two thousand sentences written by many different
 * voices (see tools/). Rules are exact but only know the wordings someone thought of: "Sam cleared
 * 40 of what he owes" has no rule. This weighs every word and what the rules said, and decides.
 */
internal class Sense(private val names: Map<String, Int>, private val weights: Array<FloatArray>) {
    /** The likeliest kinds, best first, with how sure each is. */
    fun of(clues: Collection<String>): List<Pair<Char, Double>> {
        val score = DoubleArray(KINDS.length)
        val known = clues.mapNotNull(names::get)
        val each = 1 / sqrt(known.size.coerceAtLeast(1).toDouble())
        for (i in known) for (k in score.indices) score[k] += weights[i][k] * each
        val top = score.max()
        val p = score.map { exp(it - top) }
        return p.mapIndexed { i, v -> KINDS[i] to v / p.sum() }.sortedByDescending { it.second }
    }

    fun write(out: DataOutputStream) {
        val kept = names.filter { (_, i) -> weights[i].any { kotlin.math.abs(it) > 0.02f } }
        out.writeInt(kept.size)
        for ((n, i) in kept.toSortedMap()) { out.writeUTF(n); weights[i].forEach { out.writeByte((it * 12).toInt().coerceIn(-127, 127)) } }
    }

    companion object {
        /** Expense, income, transfer, lend, repaid, borrow, pay back, debt, count. */
        const val KINDS = "EITLRBPDC"

        val learned: Sense? by lazy {
            val file = Sense::class.java.getResourceAsStream("/sense.bin") ?: return@lazy null
            DataInputStream(file.buffered(1 shl 16)).use { d ->
                val names = HashMap<String, Int>()
                val weights = Array(d.readInt()) { i -> names[d.readUTF()] = i; FloatArray(KINDS.length) { d.readByte() / 12f } }
                Sense(names, weights)
            }
        }

        /** Learns from sentences that are already labelled. Only used while building the app. */
        fun train(examples: List<Pair<Set<String>, Char>>, rounds: Int = 40, hold: Double = 2e-4): Sense {
            val count = HashMap<String, Int>()
            for ((clues, _) in examples) for (c in clues) count.merge(c, 1, Int::plus)
            val names = count.filterValues { it >= 2 }.keys.sorted().withIndex().associate { it.value to it.index }
            val w = Array(names.size) { FloatArray(KINDS.length) }
            val seen = Array(names.size) { FloatArray(KINDS.length) { 1e-3f } }
            val rows = examples.map { (c, k) -> c.mapNotNull(names::get).toIntArray() to KINDS.indexOf(k) }
            val r = kotlin.random.Random(5)
            repeat(rounds) {
                for ((x, y) in rows.shuffled(r)) {
                    val each = 1 / sqrt(x.size.coerceAtLeast(1).toDouble())
                    val s = DoubleArray(KINDS.length)
                    for (i in x) for (k in s.indices) s[k] += w[i][k] * each
                    val top = s.max(); val e = s.map { exp(it - top) }; val sum = e.sum()
                    for (k in s.indices) {
                        val miss = e[k] / sum - if (k == y) 1.0 else 0.0
                        for (i in x) {
                            val g = (miss * each + hold * w[i][k]).toFloat()
                            seen[i][k] += g * g
                            w[i][k] -= 0.25f * g / sqrt(seen[i][k])
                        }
                    }
                }
            }
            return Sense(names, w)
        }
    }
}
