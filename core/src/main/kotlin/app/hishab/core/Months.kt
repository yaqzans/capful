package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** One month, for looking back. */
data class MonthView(
    val month: YearMonth,
    val spent: Long,
    val income: Long,
    /** Biggest first. The null key is spending nobody gave a kind. */
    val kinds: List<Pair<Category?, Long>>,
    /** Spent on each day. Days that haven't come yet are left out. */
    val daily: List<Long>,
    private val perDay: Map<Category?, List<Long>> = emptyMap(),
) {
    /** What each kind came to in the first [days] days, to compare half a month with half a month. */
    fun kindsBy(days: Int): List<Pair<Category?, Long>> = perDay.map { (kind, each) -> kind to each.take(days).sum() }
}

object Months {
    /** The last [count] months with anything in them, oldest first, and always the current one. */
    fun view(entries: List<Entry>, today: LocalDate, zone: ZoneId, count: Int = 12): List<MonthView> {
        val now = YearMonth.from(today)
        val by = entries.filter { it.kind != Kind.OPENING && it.kind != Kind.OLD_LOAN && it.kind != Kind.OLD_DEBT && it.heldChange == 0L }
            .groupBy { YearMonth.from(Instant.ofEpochMilli(it.at).atZone(zone)) }
        val first = by.keys.minOrNull()?.let { maxOf(it, now.minusMonths(count - 1L)) } ?: now
        // Which part of a repayment is income depends on what was lent before it.
        val income = earned(entries, zone)
        return generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= now }.map { m ->
            val all = by[m].orEmpty()
            val days = LongArray(if (m == now) today.dayOfMonth else m.lengthOfMonth())
            val kinds = mutableMapOf<Category?, Long>()
            val perDay = mutableMapOf<Category?, LongArray>()
            for (e in all) {
                if (e.spending == 0L) continue
                val day = Instant.ofEpochMilli(e.at).atZone(zone).dayOfMonth - 1
                if (day in days.indices) { days[day] += e.spending; perDay.getOrPut(kindOf(e)) { LongArray(days.size) }[day] += e.spending }
                kinds.merge(kindOf(e), e.spending, Long::plus)
            }
            MonthView(m, all.sumOf { it.spending }, income[m] ?: 0, kinds.toList().sortedByDescending { it.second }, days.toList(), perDay.mapValues { it.value.toList() })
        }.toList()
    }

    /** The kind something is counted under: fees are bills, and money that went missing is "other". */
    fun kindOf(e: Entry): Category? = when (e.kind) {
        Kind.TRANSFER -> Category.BILLS
        Kind.CORRECTION -> Category.OTHER
        else -> e.category
    }

    private fun earned(entries: List<Entry>, zone: ZoneId): Map<YearMonth, Long> {
        val months = mutableMapOf<YearMonth, Long>()
        val old = mutableMapOf<String, Long>()
        val new = mutableMapOf<String, Long>()
        for (e in entries.sortedWith(compareBy({ it.at }, { it.id }))) {
            val who = e.person?.lowercase().orEmpty()
            val sum = when (e.kind) {
                Kind.OLD_LOAN -> { old.merge(who, e.amount, Long::plus); 0 }
                Kind.LEND -> { new.merge(who, e.amount, Long::plus); 0 }
                Kind.REPAY -> {
                    val fromOld = minOf(e.amount, old[who] ?: 0)
                    val fromNew = minOf(e.amount - fromOld, new[who] ?: 0)
                    old[who] = (old[who] ?: 0) - fromOld
                    new[who] = (new[who] ?: 0) - fromNew
                    e.amount - fromNew
                }
                Kind.GIVE_UP -> { old[who] = (old[who] ?: 0) - (e.amount - e.fee); new[who] = (new[who] ?: 0) - e.fee; 0 }
                Kind.INCOME -> e.amount
                Kind.CORRECTION -> maxOf(0, e.amount)
                Kind.EXPENSE -> maxOf(0, e.paidBack - e.amount)
                else -> 0
            }
            if (sum > 0) months.merge(YearMonth.from(Instant.ofEpochMilli(e.at).atZone(zone)), sum, Long::plus)
        }
        return months
    }
}
