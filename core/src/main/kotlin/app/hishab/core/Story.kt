package app.hishab.core

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * A story read by the network instead of by rules: it says what each number means and which words were bought. Each payment
 * is then said again in a few plain words ("cab 13 with bank") and read like any other message, so that places, sections and
 * habits work the same. When one of them doesn't come out as the network meant it, the whole reading is dropped.
 */
internal class Story(private val parser: Parser, private val book: Book, private val today: LocalDate) {
    private class Pay(val role: Char, val amount: Double, val from: Int, val to: Int, val sure: Double)

    /** What was read, with [counts] for "there's 52 in my wallet". [sure] is how sure the network was of the number it was least sure of. */
    class Read(val items: List<Telling.Item>, val counts: List<Pair<Long, Long>>, val sure: Double)

    fun read(text: String): Read? {
        val roles = Roles.learned ?: return null
        val numbers = roles.of(text)
        val pays = pays(numbers) ?: return null.also { why = "numbers don't fit" }
        if (pays.size < 2 || pays.minOf { it.sure } < SURE) return null.also { why = "unsure ${pays.map { "${it.amount}${it.role}${it.sure}" }}" }
        val cuts = CUT.findAll(text).map { it.range.first to it.range.last + 1 }.toList()
        val runs = runs(text, roles.things(text))
        // Every thing goes to the sum that is nearest to it, and a comma or an "and" in between counts as a long way.
        fun way(p: Pay, r: IntRange): Int {
            val (a, b) = if (r.first >= p.to) p.to to r.first else r.last + 1 to p.from
            if (a > b) return 0
            return text.substring(a, b).count { it == ' ' } + 5 * cuts.count { it.first >= a && it.second <= b } + 4 * pays.count { it !== p && it.from >= a && it.to <= b }
        }
        val thing = HashMap<Pay, IntRange>()
        for ((p, r) in pays.filter { it.role in "EI" }.flatMap { p -> runs.map { p to it } }.sortedBy { (p, r) -> way(p, r) }) if (p !in thing && r !in thing.values && way(p, r) < 14) thing[p] = r
        val out = mutableListOf<Telling.Item>(); val counts = mutableListOf<Pair<Long, Long>>(); var day = 0; val at = mutableListOf<Int>()
        for (p in pays) {
            val a = cuts.lastOrNull { it.second <= p.from }?.second ?: 0; val b = cuts.firstOrNull { it.first >= p.to }?.first ?: text.length
            val clause = text.substring(a, b)
            // The day that was named last counts until another one is named.
            (parser.dayOf(clause, today) ?: parser.dayOf(text.substring(pays.filter { it.to <= p.from }.maxOfOrNull { it.to } ?: 0, b), today))?.let { day = it }
            val minor = (p.amount * book.money.one).roundToLong(); val sum = book.money.toTyped(minor)
            // Every way to say it, the plainest first. The first one that is read as the network meant it is taken.
            val ways = mutableListOf<String>()
            val what = thing[p]?.let { text.substring(it.first, it.last + 1) }
            val place = (if (what != null) parser.placeIn(clause.replace(what, " ")) else parser.placeIn(clause)) ?: parser.placeIn(near(text, p, pays))
            if (p.role == 'E' && what != null) ways += "$what $sum" + (place?.let { " with ${book.name(it)}" } ?: "")
            ways += clause
            // Who it was may stand further to the left: "Sam, who was there as well, owes me 10 of it".
            if (p.role in "LRBPD") for (c in cuts.filter { it.second < a }.takeLast(3).reversed().map { it.second } + 0) if (pays.none { it !== p && it.from in c until a }) ways += text.substring(c, b)
            if (p.role == 'I') { ways += "got $sum" + (place?.let { " in ${book.name(it)}" } ?: ""); ways += "earned $sum" }
            if (p.role == 'C') {
                val seen = ways.firstNotNullOfOrNull { w -> (runCatching { parser.parse(w, today) }.getOrNull() as? ParseResult.Count)?.places?.singleOrNull()?.takeIf { it.second == minor } } ?: return null.also { why = "not counted: $clause" }
                counts += seen; continue
            }
            var found: Telling.Item? = null
            for (w in ways) {
                val r = runCatching { parser.parse(w, today) }.getOrNull() as? ParseResult.Ok ?: continue
                val e = r.entries.singleOrNull() ?: continue
                // Whether it came back or just came in depends on who owes something, and that the network can't know.
                if (e.amount == minor && (role(e.kind) == p.role || p.role in "IR" && role(e.kind) in "IR") && (e.kind != Kind.EXPENSE || e.note.split(" ").size <= 4)) { found = Telling.Item(e, if (r.daysAgo > 0) r.daysAgo else day); break }
            }
            // "1100 into the bank": where it came in.
            if (found != null && place != null && p.role in "IR" && !found!!.entry.picked) found = found!!.copy(entry = found!!.entry.copy(account = place, picked = true))
            // "From the same account", "on it too"
            if (found != null && place == null && SAME.containsMatchIn(clause + " " + near(text, p, pays))) out.lastOrNull()?.entry?.let { l -> found = found!!.copy(entry = found!!.entry.copy(account = l.account, picked = true)) }
            at += p.to
            out += found ?: return null.also { why = "${p.role} $sum not read: ${ways.joinToString(" / ")}" }
        }
        // "Rent 900 and wifi 80 from the bank": what is only joined by an "and" shares the place.
        for (i in out.indices.reversed().drop(1)) {
            val (e, next) = out[i].entry to out[i + 1].entry
            if (e.kind != Kind.EXPENSE || next.kind != Kind.EXPENSE || e.picked || !next.picked || out[i].daysAgo != out[i + 1].daysAgo) continue
            val between = text.substring(at[i], pays.first { it.to == at[i + 1] }.from)
            if (JOINED.matches(between)) out[i] = out[i].copy(entry = e.copy(account = next.account, picked = true))
        }
        // "Both on the visa", "all of it with my card": about the ones before it, or about all when it comes last or first.
        for (m in ALL.findAll(text)) {
            val place = parser.placeIn(m.groupValues[2]) ?: continue
            val before = out.indices.filter { at[it] <= m.range.first && out[it].entry.kind == Kind.EXPENSE }
            val some = if (m.groupValues[1].startsWith("both", true)) before.takeLast(2) else if (before.isEmpty()) out.indices.filter { out[it].entry.kind == Kind.EXPENSE } else before
            for (i in some) if (!out[i].entry.picked) out[i] = out[i].copy(entry = out[i].entry.copy(account = place, picked = true))
        }
        return Read(out, counts, pays.minOf { it.sure })
    }

    /** What stands around a sum, up to the sums before and after it. */
    private fun near(text: String, p: Pay, all: List<Pay>): String {
        val end = all.filter { it.from >= p.to }.minOfOrNull { it.from } ?: text.length
        return text.substring(p.to, end).split(Regex("[.;]| and | then ")).first()
    }

    private fun role(k: Kind) = when (k) { Kind.EXPENSE -> 'E'; Kind.INCOME -> 'I'; Kind.TRANSFER -> 'T'; Kind.LEND -> 'L'; Kind.REPAY -> 'R'; Kind.BORROW -> 'B'; Kind.PAY_BACK -> 'P'; Kind.OLD_DEBT -> 'D'; else -> '?' }

    /** Counts times prices, tips on top and discounts off, or null when they don't belong to anything. */
    private fun pays(all: List<Roles.Number>): List<Pay>? {
        val out = mutableListOf<Pay>(); var times: Roles.Number? = null; var one: Roles.Number? = null
        fun both(n: Roles.Number, e: Roles.Number) { out += Pay(e.role.uppercaseChar(), n.value * e.value, minOf(n.from, e.from), maxOf(n.to, e.to), minOf(n.sure, e.sure)); times = null; one = null }
        for (x in all) when (x.role) {
            'X' -> if (x.sure < SURE && x.value != 1.0) return null
            'N' -> one?.let { both(x, it) } ?: run { times = x }
            'e', 'i' -> times?.let { both(it, x) } ?: run { one = x }
            '+' -> { val p = out.lastOrNull() ?: return null; out[out.lastIndex] = Pay(p.role, p.amount + x.value, p.from, p.to, minOf(p.sure, x.sure)) }
            '-' -> { val p = out.lastOrNull() ?: return null; out[out.lastIndex] = Pay(p.role, p.amount - x.value, p.from, p.to, minOf(p.sure, x.sure)) }
            else -> out += Pay(x.role, x.value, x.from, x.to, x.sure)
        }
        return if (times != null || one != null || out.any { it.amount <= 0 }) null else out
    }

    /** Words next to each other that belong to one thing. */
    private fun runs(text: String, words: List<Triple<Int, Int, Double>>): List<IntRange> {
        val out = mutableListOf<IntRange>()
        for ((a, b, p) in words) {
            if (!text[a].isLetter()) continue
            val last = out.lastOrNull()
            // A word next to a sure one may be a little less sure: the "bill" of the phone bill.
            val beside = last != null && text.substring(last.last + 1, a).isBlank()
            if (p < if (beside) 0.25 else 0.5) continue
            if (last != null && text.substring(last.last + 1, a).isBlank()) out[out.lastIndex] = last.first..b - 1 else out += a..b - 1
        }
        return out.filter { r -> text.substring(r.first, r.last + 1).length > 1 }
    }

    companion object {
        /** Why the last story was given up, for looking into it. */
        internal var why = ""
        private const val SURE = 0.6
        private val JOINED = Regex(",? and (?:(?:the|a|an|some|my|for|on) )*(?:(?!(?:i|we|got|bought|paid|took|spent|had|then|went|gave|lent|sent|put|grabbed|picked|ordered)\\b)\\p{L}+ ?){1,4}(?:for |was |cost |at )?\\p{Sc}?", RegexOption.IGNORE_CASE)
        private val SAME = Regex("\\b(?:the )?same (?:account|card|place|wallet|one)\\b|\\b(?:on|with|from) it (?:too|as well|also)\\b", RegexOption.IGNORE_CASE)
        private val ALL = Regex("\\b(both|all(?: of (?:it|that|them))?|everything)(?: (?:was|were|paid|went|is|are))* (?:on|with|from|by|in|via|using) ((?:my |the )?(?:\\p{L}+ )?\\p{L}+)", RegexOption.IGNORE_CASE)
        private val CUT = Regex("[,;.!?](?!\\d)\\s*(?:(?:and|but|then|so) )*|\\s+(?:and then|and|then|but|so|because|after|before|while|which)\\s+", RegexOption.IGNORE_CASE)
    }
}
