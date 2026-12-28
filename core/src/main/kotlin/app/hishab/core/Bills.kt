package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Things that are paid again and again. */
object Bills {
    /** Every payment that has come due, oldest first, and the bills as they are afterwards. */
    fun settle(bills: List<Bill>, today: LocalDate): Pair<List<Pair<Bill, LocalDate>>, List<Bill>> {
        val due = mutableListOf<Pair<Bill, LocalDate>>()
        val after = bills.map { bill ->
            var b = bill
            while (b.next <= today) {
                due += b to b.next
                b = b.paid()
            }
            b
        }
        return due.sortedBy { it.second } to after
    }

    /** The bill an entry pays, if someone wrote it down themselves around the time it was due. */
    fun paidBy(entry: Entry, bills: List<Bill>, on: LocalDate): Bill? = bills.firstOrNull {
        entry.kind == Kind.EXPENSE && entry.note.isNotBlank() && Parser.keyOf(entry.note) == Parser.keyOf(it.name) &&
            ChronoUnit.DAYS.between(on, it.next) in 0..(if (it.every == Every.WEEK) 2 else 6)
    }

    /** Something paid once a month for a while that is not on the list yet. */
    fun spot(entries: List<Entry>, bills: List<Bill>, turnedDown: Set<String>, today: LocalDate, zone: ZoneId): Bill? {
        fun day(e: Entry) = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
        val known = bills.map { Parser.keyOf(it.name) } + turnedDown
        return entries.filter { it.kind == Kind.EXPENSE && it.paidBack == 0L && it.person == null }
            .groupBy { Parser.keyOf(it.note) }.filterKeys { it.isNotEmpty() && it !in known }
            .mapNotNull { (_, same) ->
                val latest = same.sortedByDescending { it.at }
                if (latest.size < 3) return@mapNotNull null
                val gaps = latest.take(4).zipWithNext { a, b -> ChronoUnit.DAYS.between(day(b), day(a)) }
                val steady = latest.take(3).map { it.amount }.let { a -> a.max() - a.min() <= a.max() / 5 }
                val last = day(latest.first())
                if (!steady || gaps.any { it !in 26..35 } || ChronoUnit.DAYS.between(last, today) > 35) return@mapNotNull null
                val e = latest.first()
                val bill = Bill(e.note.replaceFirstChar { it.uppercase() }, e.amount, e.account, e.category, Every.MONTH, last)
                var next = bill.paid()
                while (next.next <= today) next = next.paid()
                next
            }.maxByOrNull { it.amount }
    }
}
