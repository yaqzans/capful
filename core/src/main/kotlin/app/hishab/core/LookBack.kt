package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** One month that is over, in the few things worth knowing about it. */
data class LookBack(
    val month: YearMonth,
    val income: Long,
    val spent: Long,
    /** Spent in the month before, or null when nothing was written down then. */
    val before: Long?,
    /** Biggest first, at most three. The null key is spending with no kind. */
    val kinds: List<Pair<Category?, Long>>,
    /** The kind that grew the most against the month before, with how much. */
    val grew: Pair<Category, Long>?,
    /** The one that shrank the most. */
    val shrank: Pair<Category, Long>?,
    /** The single most expensive thing that was no bill, when it stands out. */
    val biggest: Entry?,
    /** What was bought most often, how many times, and for how much together. At most three. */
    val often: List<Triple<String, Int, Long>>,
    /** The kinds that moved the most: what they cost the month before, and in this one. */
    val changes: List<Triple<Category, Long, Long>>,
    /** Spent on each day. */
    val daily: List<Long>,
    /** Days on which nothing was spent. */
    val quiet: Int,
    val days: Int,
) {
    val kept: Long get() = income - spent

    companion object {
        fun of(entries: List<Entry>, month: YearMonth, zone: ZoneId): LookBack? {
            fun day(e: Entry): LocalDate = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
            fun kind(e: Entry) = e.category ?: if (e.kind == Kind.TRANSFER) Category.BILLS else null
            val dated = entries.map { day(it) to it }
            val here = dated.filter { YearMonth.from(it.first) == month }
            val out = here.filter { it.second.spending > 0 }
            val spent = here.sumOf { it.second.spending }
            val income = here.filter { it.second.kind == Kind.INCOME }.sumOf { it.second.amount }
            if (spent <= 0 && income <= 0) return null
            val earlier = dated.filter { YearMonth.from(it.first) == month.minusMonths(1) && it.second.spending > 0 }
            // A month that was only written down for its last days says nothing about a whole one.
            val whole = earlier.isNotEmpty() && dated.minOf { it.first } <= month.minusMonths(1).atDay(5)
            fun sums(of: List<Pair<LocalDate, Entry>>) = of.groupBy { kind(it.second) }.mapValues { (_, l) -> l.sumOf { it.second.spending } }
            val now = sums(out); val then = sums(earlier)
            val moves = if (!whole) emptyList() else (now.keys + then.keys).filterNotNull().map { it to (now[it] ?: 0) - (then[it] ?: 0) }.filter { kotlin.math.abs(it.second) * 10 >= spent }
            val days = month.lengthOfMonth()
            val start = dated.minOf { it.first }
            return LookBack(
                month, income, spent, if (whole) earlier.sumOf { it.second.spending } else null,
                now.entries.sortedByDescending { it.value }.take(3).map { it.key to it.value },
                moves.filter { it.second > 0 }.maxByOrNull { it.second }, moves.filter { it.second < 0 }.minByOrNull { it.second }?.let { it.first to -it.second },
                out.map { it.second }.filter { it.kind == Kind.EXPENSE && it.category?.base != Category.BILLS && it.note.isNotBlank() }.maxByOrNull { it.spending }?.takeIf { it.spending * 10 >= spent && out.size > 3 },
                out.filter { it.second.kind == Kind.EXPENSE && it.second.note.isNotBlank() }.groupBy { it.second.note.lowercase() }.values.filter { it.size >= 2 }.sortedByDescending { it.size }.take(3).map { l -> Triple(l.last().second.note, l.size, l.sumOf { it.second.spending }) },
                moves.sortedByDescending { kotlin.math.abs(it.second) }.take(3).map { (k, _) -> Triple(k, then[k] ?: 0, now[k] ?: 0) },
                (1..days).map { d -> out.filter { it.first.dayOfMonth == d }.sumOf { it.second.spending } },
                if (start > month.atDay(1)) 0 else (1..days).count { d -> out.none { it.first.dayOfMonth == d } }, days,
            )
        }
    }
}
