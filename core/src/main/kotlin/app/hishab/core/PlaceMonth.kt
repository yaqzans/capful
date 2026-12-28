package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What happened in one place lately, for the block that stands for it. */
class PlaceMonth(
    /** What was in it at the end of each of the last four weeks' days, oldest first. Today is the last one. */
    val line: List<Long>,
    /** Since the first of the month, with what was moved from and to other places. */
    val cameIn: Long, val wentOut: Long,
    /** The newest things that touched it, newest first. */
    val lately: List<Entry>,
) {
    companion object {
        const val DAYS = 28

        fun of(entries: List<Entry>, accounts: List<Account>, balances: Map<Long, Long>, today: LocalDate, zone: ZoneId): Map<Long, PlaceMonth> {
            val first = today.withDayOfMonth(1)
            val dated = entries.map { Triple(Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate(), it, it.movements) }
            return accounts.associate { a ->
                val mine = dated.filter { (_, _, m) -> (m[a.id] ?: 0L) != 0L }
                val byDay = mine.groupBy({ it.first }, { it.third.getValue(a.id) }).mapValues { it.value.sum() }
                var now = (balances[a.id] ?: 0L) - byDay.filterKeys { it > today }.values.sum()
                val line = ArrayDeque<Long>()
                for (back in 0 until DAYS) { line.addFirst(now); now -= byDay[today.minusDays(back.toLong())] ?: 0L }
                // Setting it up or correcting it is not money that came or went.
                val month = mine.filter { (d, e, _) -> d >= first && d <= today && e.kind != Kind.OPENING && e.kind != Kind.CORRECTION }.map { it.third.getValue(a.id) }
                a.id to PlaceMonth(line.toList(), month.filter { it > 0 }.sum(), -month.filter { it < 0 }.sum(), mine.filter { it.second.kind != Kind.OPENING && it.second.kind != Kind.CORRECTION }.sortedByDescending { it.second.at }.take(4).map { it.second })
            }
        }
    }
}
