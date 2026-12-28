package app.hishab.core

/** Turns "coffee twenty five" into "coffee 25". Phones often write small numbers as words when listening. */
internal object Spoken {
    private val units = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen"
        .split(" ").withIndex().associate { it.value to it.index.toLong() }
    private val tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(" ").withIndex().associate { it.value to (it.index + 2) * 10L } + ("fourty" to 40L)
    private val big = mapOf("thousand" to 1_000L, "grand" to 1_000L, "lakh" to 100_000L, "lac" to 100_000L, "million" to 1_000_000L)

    private fun isNumber(word: String?) = word != null && (word in units || word in tens || word in big || word == "hundred")

    /** [cents] is for money with small change, where "five fifty" is 5.50 and not 550. */
    private val POINTING = setOf("that", "this", "first", "last", "second", "third", "another", "other", "the", "new", "each")

    fun digits(line: String, cents: Boolean = true, small: Boolean = false): String {
        val words = line.split(" ").filter { it.isNotEmpty() }.flatMap { w ->
            val parts = w.split("-")
            if (parts.size > 1 && parts.all { isNumber(it.lowercase().trim(',', '.', '!', '?')) }) parts else listOf(w)
        }
        val low = words.map { it.lowercase().trim(',', '.', '!', '?') }
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val next = low.getOrNull(i + 1)
            // "a hundred" and "a dollar", but "a coffee" stays.
            if (low[i] == "a" && (next == "hundred" || next in big)) { i++; continue }
            val onlyCounting = low[i] == "one" && !isNumber(next) && next != "point" && next !in ONES && i < words.lastIndex || low[i] == "one" && low.getOrNull(i - 1) in POINTING
            // "2 thousand" and "3 hundred" are read further on, where the amounts are.
            if (!isNumber(low[i]) || onlyCounting || (low[i] in big || low[i] == "hundred") && out.lastOrNull()?.last()?.isDigit() == true) {
                out += if (low[i] == "hundred" && out.lastOrNull()?.toIntOrNull() != null) { val n = out.removeAt(out.lastIndex).toLong(); (n * 100).toString() } else words[i]
                i++
                continue
            }
            val (value, after) = read(low, i)
            i = after
            var number = value.toString()
            if (low.getOrNull(i) == "point" && low.getOrNull(i + 1).let { it in units || it in tens }) {
                i++
                number += "."
                while (low.getOrNull(i) in units) number += units.getValue(low[i++])
                if (low.getOrNull(i) in tens) number += read(low, i).also { i = it.second }.first
            } else if (low.getOrNull(i) == "and" && low.getOrNull(i + 1) == "a" && low.getOrNull(i + 2) == "half") {
                number += ".5"
                i += 3
            } else if (value in 1..99 && !words[i - 1].endsWith(",") && low.getOrNull(i).let { it in tens || (units[it] ?: 0) >= 10 }) {
                // "five fifty", "nine ninety nine", "one twenty"
                val (rest, end) = read(low, i)
                if (rest in 10..99 && low.getOrNull(end) !in big && low.getOrNull(end) != "hundred") {
                    number = if (cents && (small || value != 1L || rest % 10 != 0L)) "$value.$rest" else (value * 100 + rest).toString()
                    i = end
                }
            }
            // The comma in "coffee five, bus three" still separates the two.
            out += number + if (words[i - 1].endsWith(",")) "," else ""
        }
        return out.joinToString(" ")
    }

    private val ONES = setOf("dollar", "buck", "taka", "euro", "rupee", "pound", "cap", "cent", "peso", "yen")

    private fun read(low: List<String>, from: Int): Pair<Long, Int> {
        var i = from
        var total = 0L
        var part = 0L
        while (i < low.size) {
            val w = low[i]
            // "eighteen hundred three hundred" is two numbers.
            if (part >= 100 && low.getOrNull(i + 1) == "hundred" && w != "and") break
            when {
                w in units -> {
                    val n = units.getValue(w)
                    part = if (part % 100 >= 20 && part % 10 == 0L && n in 1..9 || part % 100 == 0L && (part > 0 || i == from || total > 0)) part + n else break
                }
                w in tens -> part = if (part % 100 == 0L) part + tens.getValue(w) else break
                w == "hundred" -> part = maxOf(part, 1) * 100
                w in big -> { total += maxOf(part, 1) * big.getValue(w); part = 0 }
                w == "and" && i > from && (low[i - 1] == "hundred" || low[i - 1] in big) && isNumber(low.getOrNull(i + 1)) -> Unit
                else -> break
            }
            i++
        }
        return total + part to i
    }
}
