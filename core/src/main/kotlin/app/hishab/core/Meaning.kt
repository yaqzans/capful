package app.hishab.core

import java.io.DataInputStream
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Works out what an unknown word is for by looking up the known words closest to it in meaning.
 * "Novel" was never listed, but it sits next to "book". Each word is a point in a small map made
 * from how words are used in ordinary writing (see tools/). The owner's own corrections are points
 * in the same map, so teaching it one thing also teaches it the things like it.
 */
internal object Meaning {
    private const val NEIGHBOURS = 8
    /** How much of the vote one kind needs. At 0.6 it answers for 85 in 100 new words and is right 93 times in 100. */
    private const val SURE = 0.6
    /** One correction by the owner counts for this many ordinary words. */
    private const val OWN = 3.0

    private class Atlas(val places: Map<String, Int>, val labels: ByteArray, val size: Int, val points: ByteArray, val lengths: FloatArray, val known: IntArray, val weight: Map<Byte, Double>)

    private val atlas: Atlas? by lazy {
        val file = Meaning::class.java.getResourceAsStream("/meanings.bin") ?: return@lazy null
        DataInputStream(file.buffered(1 shl 16)).use { d ->
            val count = d.readInt(); val size = d.readInt()
            val names = ByteArray(d.readInt()).also(d::readFully).decodeToString().split("\n")
            val labels = ByteArray(count).also(d::readFully)
            val points = ByteArray(count * size).also(d::readFully)
            val places = HashMap<String, Int>(count * 2)
            names.forEachIndexed { i, w -> places[w] = i }
            val lengths = FloatArray(count) { i -> var s = 0; for (j in i * size until (i + 1) * size) s += points[j] * points[j]; sqrt(s.toFloat()) }
            val known = (0 until count).filter { labels[it] != '?'.code.toByte() }.toIntArray()
            // Kinds with few examples get a louder voice each, or shopping would win everything.
            Atlas(places, labels, size, points, lengths, known, known.groupBy { labels[it] }.mapValues { 1 / sqrt(it.value.size.toDouble()) })
        }
    }

    private val codes = mapOf('F' to Category.FOOD, 'T' to Category.TRANSPORT, 'S' to Category.SHOPPING, 'B' to Category.BILLS, 'H' to Category.HEALTH, 'U' to Category.FUN, 'G' to Category.GIVING).mapKeys { it.key.code.toByte() }

    fun knows(word: String) = atlas?.places?.containsKey(word) == true

    /** How common a word is in ordinary writing: 0 is the commonest. */
    fun rank(word: String): Int = atlas?.places?.get(word) ?: Int.MAX_VALUE

    /** Where a word lies on the map, as a direction of length one. */
    fun point(word: String): FloatArray? {
        val a = atlas ?: return null; val at = a.places[word] ?: return null
        val long = a.lengths[at].takeIf { it > 0 } ?: return null
        return FloatArray(a.size) { a.points[at * a.size + it] / long }
    }

    fun warmUp() { atlas; Roles.learned; Net.learned; Wants.warmUp() }

    /** What the word is probably for and how sure that is, or null when it isn't clear. */
    fun of(word: String, own: Map<String, Category>, enough: Double = SURE): Pair<Category, Double>? {
        // A sentence is read a few times over, and looking around the whole map is the slow part of it.
        val key = Triple(word, own.hashCode(), enough)
        synchronized(asked) { if (asked.containsKey(key)) return asked[key] }
        return look(word, own, enough).also { synchronized(asked) { asked[key] = it } }
    }

    private val asked = object : LinkedHashMap<Triple<String, Int, Double>, Pair<Category, Double>?>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<String, Int, Double>, Pair<Category, Double>?>?) = size > 2_000
    }

    private fun look(word: String, own: Map<String, Category>, enough: Double): Pair<Category, Double>? {
        val a = atlas ?: return null
        val at = a.places[word] ?: a.places[word.removeSuffix("s")] ?: return null
        val mine = own.entries.mapNotNull { (w, c) -> a.places[w]?.let { it to c } }
        // Labels that aren't money, like "tired", are neighbours too and can win.
        val near = ArrayList<Pair<Double, Any>>(a.known.size)
        for (k in a.known) near += a.closeness(at, k) to a.labels[k]
        val votes = HashMap<Any, Double>()
        near.sortByDescending { it.first }
        for ((close, label) in near.take(NEIGHBOURS)) if (close > 0) votes.merge(codes[label as Byte] ?: "none", close.pow(6) * a.weight.getValue(label), Double::plus)
        val usual = a.weight.values.average()
        val far = near[NEIGHBOURS - 1].first
        for ((i, c) in mine) a.closeness(at, i).let { if (it > far && it > 0.4) votes.merge(c, it.pow(6) * usual * OWN, Double::plus) }
        val (best, score) = votes.maxByOrNull { it.value } ?: return null
        val sure = score / votes.values.sum()
        return if (best is Category && sure >= enough) best to sure else null
    }

    /** How close a word is to the closest of [others], from 0 to 1. The word itself is 1. */
    fun nearest(word: String, others: Collection<String>): Double {
        val a = atlas ?: return 0.0
        val at = a.places[word] ?: a.places[word.removeSuffix("s")] ?: (if (word.endsWith("ies")) a.places[word.dropLast(3) + "y"] else null) ?: return 0.0
        return others.maxOfOrNull { o -> a.places[o]?.let { a.closeness(at, it) } ?: 0.0 } ?: 0.0
    }

    private val crowds = java.util.concurrent.ConcurrentHashMap<Int, Double>()
    private fun crowd(a: Atlas, i: Int): Double = crowds.getOrPut(i) { val top = DoubleArray(11) { -1.0 }; for (k in a.lengths.indices) { val c = a.closeness(i, k); if (c > top[0]) { top[0] = c; top.sort() } }; top.take(10).average() }

    /** How close two words are for words like these: some have many near neighbours and some hardly any, so being near means less for the first. */
    fun relation(word: String, other: String): Double {
        val a = atlas ?: return -2.0
        fun at(w: String) = a.places[w] ?: a.places[w.removeSuffix("s")] ?: if (w.endsWith("ies")) a.places[w.dropLast(3) + "y"] else null
        val x = at(word) ?: return -2.0; val y = at(other) ?: return -2.0
        return 2 * a.closeness(x, y) - crowd(a, x) - crowd(a, y)
    }

    /** Words for things done with money. Others are recognised by which of these they are nearest to. */
    private val DOINGS = (
        "paid gave returned repaid lent borrowed owe spent bought received sent moved withdrew deposited earned sold loaned refunded reimbursed transferred settled cleared collected " +
            "donated treated covered ordered charged saved kept remaining balance salary bonus prize gift debt loan rent fee invoice waiting promised forgot later soon"
        ).split(" ")
    private val likes = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The money word this one is closest to in meaning, if it is close. */
    fun like(word: String): String? = likes.getOrPut(word) {
        val a = atlas ?: return@getOrPut ""
        if (word in DOINGS) return@getOrPut word
        val at = a.places[word] ?: return@getOrPut ""
        DOINGS.mapNotNull { d -> a.places[d]?.let { d to a.closeness(at, it) } }.maxBy { it.second }.takeIf { it.second > 0.5 }?.first ?: ""
    }.ifEmpty { null }

    private fun Atlas.closeness(a: Int, b: Int): Double {
        var s = 0
        val x = a * size; val y = b * size
        for (j in 0 until size) s += points[x + j] * points[y + j]
        return s / (lengths[a] * lengths[b]).toDouble()
    }
}
