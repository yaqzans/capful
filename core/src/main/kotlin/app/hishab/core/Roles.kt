package app.hishab.core

import java.io.DataInputStream
import kotlin.math.exp
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * What each number in a sentence means: a price, a count, the price of one, a loan, a time. Learned from about eight thousand
 * sentences (tools/words/roles). Rules are exact, but only for wordings somebody thought of. This has seen many more, and is
 * asked for a second opinion: it never writes anything down by itself.
 *
 * E spent, I came in, T moved, L lent, R came back, B borrowed, P paid back, D owed, C is there. N times, e or i the price of
 * one, + on top, - off, X no money that moved.
 */
internal class Roles(private val kinds: String, private val names: Map<String, Int>, private val loud: Float, private val soft: Float, private val clues: ByteArray, private val points: ByteArray, private val base: FloatArray) {
    /** [from] until [to] is where it stands in the text. */
    class Number(val from: Int, val to: Int, val value: Double, val role: Char, val sure: Double)

    private class Word(val text: String, val from: Int, val to: Int)
    private class Sum(val first: Int, val last: Int, val value: Double)

    fun of(text: String): List<Number> {
        // A few letters get longer when they are made small, and then nothing is where it seems to be.
        if (text.lowercase().length != text.length) return emptyList()
        val t = TOKEN.findAll(text.lowercase().replace('’', '\'')).map { Word(it.value, it.range.first, it.range.last + 1) }.toList()
        val n = numbers(t.map { it.text })
        // The network has read more and looks at the whole sentence. The older table of clues stays for when it is missing.
        Net.learned?.let { net -> return byNet(net, t, n).first }
        return n.mapIndexed { i, x ->
            val (role, sure) = decide(t.map { it.text }, n, i)
            Number(t[x.first].from, t[x.last].to, x.value, role, sure)
        }
    }

    /** The numbers, and for every word in the text how likely it belongs to what was bought. */
    private fun byNet(net: Net, t: List<Word>, n: List<Sum>): Pair<List<Number>, List<Triple<Int, Int, Double>>> {
        // The same words are asked about a few times over, by the rules, by the story and by the check of both.
        val key = t.joinToString(" ") { "${it.text}@${it.from}" }
        synchronized(read) { read[key] }?.let { return it }
        return look(net, t, n).also { synchronized(read) { read[key] = it } }
    }

    private val read = object : LinkedHashMap<String, Pair<List<Number>, List<Triple<Int, Int, Double>>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<List<Number>, List<Triple<Int, Int, Double>>>>?) = size > 200
    }

    private fun look(net: Net, t: List<Word>, n: List<Sum>): Pair<List<Number>, List<Triple<Int, Int, Double>>> {
        val steps = mutableListOf<Net.Step>(); val at = mutableListOf<IntRange>(); var i = 0
        while (i < t.size) {
            val x = n.find { it.first == i }
            if (x == null) { steps += Net.Step(t[i].text); at += i..i; i++ } else { steps += Net.Step(null, x.value, t[i].text[0].isLetter()); at += x.first..x.last; i = x.last + 1 }
        }
        val seen = net.read(steps)
        val numbers = steps.indices.filter { steps[it].word == null }.map { k ->
            // "On Dec 24", "the 3rd of May": a date is no money, whatever stands around it.
            val date = steps[k].value in 1.0..31.0 && steps[k].value % 1 == 0.0 && (steps.getOrNull(k - 1)?.word in MONTHS || steps.getOrNull(k + 1)?.word.let { it in MONTHS || it == "of" && steps.getOrNull(k + 2)?.word in MONTHS || it in TH })
            Number(t[at[k].first].from, t[at[k].last].to, steps[k].value, if (date) 'X' else seen[k].role, if (date) 1.0 else seen[k].sure)
        }
        return numbers to steps.indices.filter { steps[it].word != null }.map { k -> Triple(t[at[k].first].from, t[at[k].last].to, seen[k].thing) }
    }

    /** The words that are what was bought, as places in the text with how likely that is. */
    fun things(text: String): List<Triple<Int, Int, Double>> {
        val net = Net.learned ?: return emptyList(); if (text.lowercase().length != text.length) return emptyList()
        val t = TOKEN.findAll(text.lowercase().replace('’', '\'')).map { Word(it.value, it.range.first, it.range.last + 1) }.toList()
        return byNet(net, t, numbers(t.map { it.text })).second
    }

    private fun decide(t: List<String>, n: List<Sum>, i: Int): Pair<Char, Double> {
        val (a, b) = n[i].first to n[i].last; val v = n[i].value
        val sum = n.flatMap { it.first..it.last }.toSet()
        val s = DoubleArray(kinds.length) { base[it].toDouble() }
        val seen = HashSet<String>()
        fun clue(name: String, much: Double = 1.0) { if (seen.add(name)) names[name]?.let { at -> for (k in s.indices) s[k] += clues[at * s.size + k] * loud * much } }
        fun w(j: Int) = if (j < 0) "<s>" else if (j >= t.size) "</s>" else if (j in sum) "#" else t[j]
        for (k in 1..4) { clue("-$k:${w(a - k)}"); clue("+$k:${w(b + k)}") }
        clue("-21:${w(a - 2)} ${w(a - 1)}"); clue("+12:${w(b + 1)} ${w(b + 2)}"); clue("x:${w(a - 1)}_${w(b + 1)}"); clue("-321:${w(a - 3)} ${w(a - 2)} ${w(a - 1)}")
        for (j in maxOf(0, a - 9) until a) clue("L:" + w(j))
        for (j in b + 1 until minOf(t.size, b + 10)) clue("R:" + w(j))
        if (n.size < 3) for (j in t.indices) if (j !in sum) clue("S:" + t[j], 0.5)
        clue("i:${minOf(i, 4)}"); clue(if (i == n.lastIndex) "last" else "more"); clue("of:${minOf(n.size, 5)}")
        clue(if (v == Math.floor(v)) "whole" else "cents"); clue("size:${if (v <= 3) 0 else if (v <= 12) 1 else if (v <= 60) 2 else if (v <= 300) 3 else 4}")
        clue(if (t[a][0].isLetter()) "spelled" else "digits")
        val others = n.filterIndexed { j, _ -> j != i }.map { it.value }
        if (others.isNotEmpty()) clue(if (v > others.max()) "biggest" else if (v < others.min()) "smallest" else "middle")
        // What the words around it are about, as points on the map of meanings.
        var lo = a; while (lo > 0 && !(t[lo - 1] in STOPS || t[lo - 1] in JOINS && (lo until a).any { it in sum })) lo--
        var hi = b + 1; while (hi < t.size && !(t[hi] in STOPS || t[hi] in JOINS && (b + 1 until hi).any { it in sum })) hi++
        val parts = listOf(a - 3 to a, lo to a, b + 1 to b + 4, b + 1 to hi, if (n.size < 3) 0 to t.size else lo to hi)
        val wide = points.size / s.size / parts.size
        parts.forEachIndexed { p, (from, to) ->
            val some = (maxOf(0, from) until minOf(t.size, to)).filter { it !in sum && t[it].length > 2 }.mapNotNull { Meaning.point(t[it]) }
            if (some.isNotEmpty()) for (d in 0 until wide) {
                val x = some.sumOf { it[d].toDouble() } / some.size * 1.5 * soft
                for (k in s.indices) s[k] += points[(p * wide + d) * s.size + k] * x
            }
        }
        val top = s.max(); val e = s.map { exp(it - top) }; val at = s.indices.maxBy { s[it] }
        return kinds[at] to e[at] / e.sum()
    }

    companion object {
        private val TOKEN = Regex("\\d+(?:,\\d{2,3})*(?:\\.\\d+)?|\\.\\d+|[a-z']+|[^\\sa-z\\d]")
        private val MONTHS = "jan january feb february mar march apr april may jun june jul july aug august sep sept september oct october nov november dec december".split(" ").toSet()
        private val TH = setOf("st", "nd", "rd", "th")
        private val STOPS = setOf(",", ".", ";", ":", "!", "?", "/", "-")
        private val JOINS = setOf("then", "and")
        private val ONES = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(" ").withIndex().associate { it.value to it.index }
        private val TENS = "twenty thirty forty fifty sixty seventy eighty ninety".split(" ").withIndex().associate { it.value to 10 * (it.index + 2) }

        val learned: Roles? by lazy {
            val file = Roles::class.java.getResourceAsStream("/roles.bin") ?: return@lazy null
            DataInputStream(file.buffered(1 shl 16)).use { d ->
                val k = d.readInt(); val c = d.readInt(); val p = d.readInt(); val l = d.readInt()
                val kinds = ByteArray(k).also(d::readFully).decodeToString()
                val names = ByteArray(l).also(d::readFully).decodeToString().split("\n").withIndex().associate { it.value to it.index }
                val loud = d.readFloat(); val soft = d.readFloat()
                Roles(kinds, names, loud, soft, ByteArray(c * k).also(d::readFully), ByteArray(p * k).also(d::readFully), FloatArray(k) { d.readFloat() })
            }
        }

        private fun numbers(t: List<String>): List<Sum> {
            val out = mutableListOf<Sum>(); var i = 0
            while (i < t.size) {
                val w = t[i]
                if (w[0].isDigit() || w.length > 1 && w[0] == '.') { w.replace(",", "").trimEnd('.').toDoubleOrNull()?.let { out += Sum(i, i, it) }; i++; continue }
                if (w in ONES || w in TENS || w == "hundred" || w in setOf("a", "couple") && t.getOrNull(i + 1) == "hundred") {
                    var j = i; var all = 0.0; var now = 0.0
                    while (j < t.size) {
                        val x = t[j]
                        if (x in ONES) now += ONES.getValue(x)
                        // "Twelve fifty" is 12.50.
                        else if (x in TENS) now += if (now > 0 && now < 20 && all == 0.0) TENS.getValue(x) / 100.0 else TENS.getValue(x).toDouble()
                        else if (x == "hundred") now = maxOf(now, 1.0) * 100
                        else if (x == "thousand") { all += maxOf(now, 1.0) * 1000; now = 0.0 }
                        else if (x == "a" && j == i) Unit
                        else if (x == "and" && now >= 100 && t.getOrNull(j + 1).let { it in ONES || it in TENS }) Unit
                        else break
                        j++
                    }
                    if (all + now > 0) out += Sum(i, j - 1, all + now)
                    i = maxOf(j, i + 1); continue
                }
                i++
            }
            return out
        }
    }
}
