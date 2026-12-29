package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Something worth knowing about the owner's money, said once and kindly. */
data class Insight(
    /** Stays the same while it is about the same thing, so turning it down sticks. */
    val key: String,
    val title: String,
    val detail: String,
    val mood: Mood,
    /** What could be done about it, when there is something. */
    val tip: String? = null,
    val category: Category? = null,
    /** Who it is about, for things between people. */
    val person: String? = null,
    /** How much it matters, for the order. */
    val weight: Double = 0.0,
) {
    enum class Mood { GOOD, WATCH, FACT }
}

/**
 * Finds what stands out. Everything is compared with the owner's own past, because being compared
 * with others or being told off makes people stop looking.
 */
class Insights(private val book: Book, private val entries: List<Entry>, private val summary: Summary, private val bills: List<Bill>, private val today: LocalDate, private val zone: ZoneId) {
    private val money = book.money
    private val dated = entries.map { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() to it }
    private val spent = dated.filter { it.second.spending > 0 }
    private val first: LocalDate? = dated.filter { it.second.kind != Kind.OPENING && it.second.kind != Kind.OLD_LOAN && it.second.kind != Kind.OLD_DEBT }.minOfOrNull { it.first }
    private val firstOfMonth = today.withDayOfMonth(1)

    /** Days since the first thing was written down. */
    private val days = first?.let { (today.toEpochDay() - it.toEpochDay()).toInt() + 1 } ?: 0

    /** A usual day's spending, from the last 60 days. */
    private val daily: Long = if (days < 7) 0 else during(today.minusDays(minOf(days, 60) - 1L), today).sum() / minOf(days, 60)

    private fun during(from: LocalDate, to: LocalDate) = spent.filter { it.first in from..to }
    private fun List<Pair<LocalDate, Entry>>.sum() = sumOf { it.second.spending }
    private fun f(minor: Long) = money.format(neat(minor))

    /** Nobody needs cents when it's about a month. */
    private fun neat(minor: Long) = if (abs(minor) >= 10 * money.one) (minor + money.one / 2) / money.one * money.one else minor
    private fun kindOf(e: Entry): Category = e.category ?: if (e.kind == Kind.TRANSFER) Category.BILLS else Category.OTHER
    private fun percent(part: Long, whole: Long) = (part * 100.0 / whole).roundToInt()

    /** The most useful first. [no] holds the keys the owner turned down. */
    fun all(no: Set<String> = emptySet()): List<Insight> =
        listOfNotNull(willItLast(), week(), feesPaid(), subscriptions(), savedUp(), weekday(), quietDays(), incomeChange(), biggest(), afterPay(), weekend())
            .plus(kinds()).plus(smallThings()).plus(dearer()).plus(creeping()).plus(waiting())
            .filter { it.key !in no }.sortedByDescending { it.weight }

    /** The first couple of weeks there is nothing to compare with. Says how long that still takes. */
    fun daysUntilReady(): Int = (14 - days).coerceAtLeast(0)

    /** This week up to today against the same days of the weeks before. */
    private fun week(): Insight? {
        val monday = today.minusDays(today.dayOfWeek.value - 1L)
        val before = (1L..4L).map { monday.minusWeeks(it) }.filter { first != null && it >= first }
        if (before.size < 2 || today.dayOfWeek.value < 2) return null
        val now = during(monday, today)
        val usual = before.sumOf { during(it, it.plusDays(today.dayOfWeek.value - 1L)).sum() } / before.size
        val gap = now.sum() - usual
        if (usual == 0L || abs(gap) * 100 < usual * 20 || abs(gap) < daily / 2) return null
        val name = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val most = grown(monday, today, before.map { it to it.plusDays(today.dayOfWeek.value - 1L) })
        return if (gap > 0) Insight(
            "week ${monday.toEpochDay()}", "${f(gap)} more than usual this week", "By $name you've usually spent ${f(usual)}. This week it's ${f(now.sum())}" + (most?.let { ", mostly ${it.label.lowercase()}." } ?: "."),
            Insight.Mood.WATCH, category = most, weight = score(gap) + 1.2,
        ) else Insight(
            "week ${monday.toEpochDay()}", "${f(-gap)} less than usual this week", "By $name you've usually spent ${f(usual)}. This week it's ${f(now.sum())}.", Insight.Mood.GOOD, weight = score(-gap) + 0.8,
        )
    }

    /** The kind that grew most, if one stands out. */
    private fun grown(from: LocalDate, to: LocalDate, before: List<Pair<LocalDate, LocalDate>>): Category? {
        val now = during(from, to).groupBy { kindOf(it.second) }.mapValues { it.value.sum() }
        val then = before.flatMap { (a, b) -> during(a, b) }.groupBy { kindOf(it.second) }.mapValues { it.value.sum() / before.size }
        return now.map { (k, v) -> k to v - (then[k] ?: 0) }.filter { it.second > 0 && it.first.base != Category.OTHER }.maxByOrNull { it.second }?.first
    }

    /** Each kind of spending this month against the same days of the months before. */
    private fun kinds(): List<Insight> {
        if (today.dayOfMonth < 5) return emptyList()
        val before = (1L..3L).map { firstOfMonth.minusMonths(it) }.filter { first != null && it >= first.withDayOfMonth(1) && first.dayOfMonth.let { d -> it > first || d <= 7 } }
        if (before.isEmpty()) return emptyList()
        val now = during(firstOfMonth, today).groupBy { kindOf(it.second) }.mapValues { it.value.sum() }
        val then = before.flatMap { during(it, it.withDayOfMonth(minOf(today.dayOfMonth, it.lengthOfMonth()))) }.groupBy { kindOf(it.second) }.mapValues { it.value.sum() / before.size }
        val since = if (before.size == 1) "last month" else "your last ${before.size} months"
        return (now.keys + then.keys).filter { it.base != Category.OTHER && it.base != Category.GIVING }.mapNotNull { k ->
            val a = now[k] ?: 0; val b = then[k] ?: 0
            val gap = a - b
            if (b == 0L || abs(gap) * 100 < b * 25 || abs(gap) < daily) return@mapNotNull null
            val name = k.label
            if (gap > 0) Insight(
                "up ${k.name} $firstOfMonth", if (percent(gap, b) < 80) "$name is up ${percent(gap, b)}%" else "$name is ${if (a < b * 5 / 2) "double" else "${(a + b / 2) / b} times"} your usual", "${f(a)} so far this month. Going by $since, it's usually ${f(b)} by now.", Insight.Mood.WATCH,
                tip = if (k in FLEXIBLE) "Back at your usual, you'd keep about ${f(gap * 12)} a year." else null, category = k, weight = score(gap) + if (k in FLEXIBLE) 1.0 else 0.4,
            ) else Insight(
                "down ${k.name} $firstOfMonth", "$name is down ${percent(-gap, b)}%", "${f(a)} so far this month. Going by $since, it's usually ${f(b)} by now.", Insight.Mood.GOOD, category = k, weight = score(-gap) + 0.3,
            )
        }
    }

    /** Coffee and snacks: nothing each time, something together. */
    private fun smallThings(): List<Insight> {
        if (days < 14 || daily == 0L) return emptyList()
        val from = today.minusDays(29)
        return during(from, today).filter { (_, e) -> e.kind == Kind.EXPENSE && e.note.isNotBlank() && kindOf(e) in FLEXIBLE }
            .groupBy { Parser.keyOf(it.second.note) }.filter { (key, all) -> key.isNotEmpty() && all.size >= 6 }
            .mapNotNull { (key, all) ->
                val sum = all.sum()
                val each = sum / all.size
                val span = minOf(days, 30)
                val month = sum * 30 / span
                if (each > daily || month * 100 < daily * 30 * 4) return@mapNotNull null
                val name = all.last().second.note.replaceFirstChar { it.uppercase() }
                val fewer = month / 3
                Insight(
                    "small $key ${firstOfMonth}", "$name adds up to ${f(month)} a month", "${all.size} times in the last $span days, about ${money.format(each)} each.", Insight.Mood.FACT,
                    tip = "Skipping one in three would keep ${f(fewer)} a month.", category = all.last().second.category, weight = score(fewer) + 0.5,
                )
            }.sortedByDescending { it.weight }.take(2)
    }

    private fun subscriptions(): Insight? {
        val monthly = bills.filter { it.every != Every.WEEK && it.category != null && Parser.keyOf(it.name).let { k -> Words.isOnline(k) } }
        if (monthly.isEmpty()) return null
        val sum = monthly.sumOf { if (it.every == Every.YEAR) it.amount / 12 else it.amount }
        return Insight(
            "subs ${firstOfMonth.year} ${(firstOfMonth.monthValue + 2) / 3}", if (monthly.size == 1) "${monthly[0].name} is ${f(sum)} a month" else "${monthly.size} subscriptions, ${f(sum)} a month", (if (monthly.size == 1) "" else monthly.sortedByDescending { it.amount }.take(4).joinToString(", ", postfix = ". ") { it.name }) + "That's ${f(sum * 12)} a year.", Insight.Mood.FACT,
            tip = if (monthly.size == 1) "Still using it?" else "Still using all of them?", category = Category.BILLS, weight = score(sum) + 0.2,
        )
    }

    /** "Netflix went from 12 to 15." */
    private fun dearer(): List<Insight> = spent.filter { (d, e) -> e.kind == Kind.EXPENSE && kindOf(e).base == Category.BILLS && e.note.isNotBlank() && d >= today.minusDays(100) }
        .groupBy { Parser.keyOf(it.second.note) }.values.mapNotNull { all ->
            val sorted = all.sortedBy { it.first }
            if (sorted.size < 2) return@mapNotNull null
            val (then, now) = sorted.takeLast(2)
            val gap = now.second.amount - then.second.amount
            if (now.first < today.minusDays(20) || gap <= 0 || gap * 100 < then.second.amount * 5 || then.first > now.first.minusDays(20)) return@mapNotNull null
            Insight(
                "dearer ${Parser.keyOf(now.second.note)} ${now.second.amount}", "${now.second.note.replaceFirstChar { it.uppercase() }} costs ${money.format(gap)} more", "It was ${money.format(then.second.amount)}, now ${money.format(now.second.amount)}.", Insight.Mood.WATCH,
                category = Category.BILLS, weight = score(gap) + 0.6,
            )
        }

    private fun feesPaid(): Insight? {
        val fees = during(today.minusDays(29), today).mapNotNull { (_, e) -> if (e.fee > 0 && e.kind == Kind.TRANSFER) e.fee else if (e.kind == Kind.EXPENSE && FEE.containsMatchIn(e.note)) e.amount else null }
        val sum = fees.sum()
        if (fees.size < 2 || sum < daily / 4 || sum == 0L) return null
        return Insight(
            "fees $firstOfMonth", "${f(sum)} went on fees", "${fees.size} fees in the last 30 days.", Insight.Mood.WATCH, tip = "Taking out more at once, less often, usually costs less.", category = Category.BILLS, weight = score(sum) + 0.5,
        )
    }

    /** The day money usually comes in, from the biggest income of the last months. */
    private fun payday(): LocalDate? {
        val big = dated.filter { it.second.kind == Kind.INCOME && it.first >= today.minusDays(100) }.groupBy { it.first.withDayOfMonth(1) }.mapNotNull { (_, all) -> all.maxByOrNull { it.second.amount } }
        if (big.size < 2 || big.minOf { it.second.amount } * 2 < big.maxOf { it.second.amount }) return null
        val day = big.map { it.first.dayOfMonth }.sorted()[big.size / 2]
        if (big.any { abs(it.first.dayOfMonth - day) > 5 }) return null
        val next = if (today.dayOfMonth < day) firstOfMonth else firstOfMonth.plusMonths(1)
        return next.withDayOfMonth(minOf(day, next.lengthOfMonth()))
    }

    private fun willItLast(): Insight? {
        if (days < 14 || daily <= 0) return null
        val until = payday() ?: firstOfMonth.plusMonths(1)
        val left = (until.toEpochDay() - today.toEpochDay()).toInt()
        if (left < 2) return null
        val due = bills.filter { it.next > today && it.next < until && it.every != Every.WEEK }.sumOf { it.amount }
        val total = summary.total
        val lately = during(today.minusDays(13), today).filter { kindOf(it.second).base != Category.BILLS }.sum() / 14
        val target = if (payday() != null) "payday" else "the end of the month"
        if (total <= 0) return null
        val spare = total - due
        val perDay = spare / left
        return when {
            spare <= 0 -> Insight("last $until", "Bills need ${f(due)} before $target", "You have ${f(total)}. ${bills.filter { it.next > today && it.next < until }.sortedByDescending { it.amount }.take(3).joinToString(", ") { it.name }} are still coming.", Insight.Mood.WATCH, weight = 6.0)
            lately > 0 && spare / lately < left -> Insight(
                "last $until", "It lasts about ${spare / lately} more days", "At the pace of the last two weeks, ${f(lately)} a day. $target is in $left days.".replaceFirstChar { it.uppercase() }.replace(". payday", ". Payday").replace(". the end", ". The end"), Insight.Mood.WATCH,
                tip = "About ${f(perDay)} a day gets you there.", weight = 5.0,
            )
            total < lately * left * 3 -> Insight(
                "last $until", "About ${f(perDay)} a day until $target", "That's what is left after ${if (due > 0) "bills of ${f(due)}" else "everything"}, spread over $left days. Lately it's ${f(lately)} a day.", Insight.Mood.GOOD, weight = 0.9,
            )
            else -> null
        }
    }

    private fun savedUp(): Insight? {
        val savings = book.accounts.filter { it.type == AccountType.SAVINGS }.map { it.id }.toSet()
        if (savings.isEmpty()) return null
        fun put(from: LocalDate, to: LocalDate) = dated.filter { it.first in from..to && it.second.kind != Kind.OPENING && it.second.kind != Kind.CORRECTION }.sumOf { (_, e) -> e.movements.filterKeys { it in savings }.values.sum() }
        val now = put(firstOfMonth, today)
        if (now < daily || now <= 0) return null
        val before = put(firstOfMonth.minusMonths(1), firstOfMonth.minusDays(1))
        return Insight(
            "saved $firstOfMonth", "${f(now)} put away this month", if (before > 0) "Last month it was ${f(before)}." else "At this pace that's ${f(now * 12)} in a year.", Insight.Mood.GOOD, weight = score(now) + 0.4,
        )
    }

    private fun weekday(): Insight? {
        if (days < 35) return null
        val from = today.minusDays(minOf(days - 1, 55).toLong())
        val by = during(from, today).filter { kindOf(it.second).base != Category.BILLS }.groupBy { it.first.dayOfWeek }.mapValues { it.value.sum() }
        val weeks = minOf(days, 56) / 7
        val (day, sum) = by.maxByOrNull { it.value } ?: return null
        val others = (by.values.sum() - sum) / 6
        if (weeks == 0 || others == 0L || sum < others * 2) return null
        val counted = during(from, today).filter { it.first.dayOfWeek == day }.map { it.first }.distinct().size
        if (counted < 4) return null
        return Insight(
            "weekday ${day.name}", "${day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}s cost the most", "About ${f(sum / weeks)} each time. Other days are around ${f(others / weeks)}.", Insight.Mood.FACT, weight = 0.6,
        )
    }

    /** Everyday spending, without bills. */
    private fun everyday(from: LocalDate, to: LocalDate) = during(from, to).filter { kindOf(it.second).base != Category.BILLS }.sum()

    /** Right after the money comes in it often goes faster. */
    private fun afterPay(): Insight? {
        if (days < 60) return null
        val pays = dated.filter { it.second.kind == Kind.INCOME && it.first in today.minusDays(100)..today.minusDays(14) }.groupBy { it.first.withDayOfMonth(1) }.mapNotNull { (_, all) -> all.maxByOrNull { it.second.amount }?.first }
        if (pays.size < 2) return null
        val five = pays.sumOf { everyday(it, it.plusDays(4)) } / (pays.size * 5)
        val rest = pays.sumOf { everyday(it.plusDays(5), it.plusDays(14)) } / (pays.size * 10)
        if (rest <= 0 || five * 10 < rest * 14) return null
        return Insight(
            "afterpay ${firstOfMonth.year} ${(firstOfMonth.monthValue + 2) / 3}", "It goes faster right after payday", "About ${f(five)} a day in the first five days, ${f(rest)} a day after that.", Insight.Mood.FACT,
            tip = "Putting something aside on payday itself is the easiest moment.", weight = score((five - rest) * 5) + 0.6,
        )
    }

    private fun weekend(): Insight? {
        if (days < 35 || weekday() != null) return null
        val from = today.minusDays(27)
        fun free(d: LocalDate) = d.dayOfWeek.value >= 6
        val all = during(from, today).filter { kindOf(it.second).base != Category.BILLS }
        val off = all.filter { free(it.first) }.sum() / 8; val on = all.filter { !free(it.first) }.sum() / 20
        if (on <= 0 || off * 10 < on * 16) return null
        return Insight("weekend $firstOfMonth", "Weekends cost ${if (off >= on * 5 / 2) "far " else ""}more than weekdays", "About ${f(off)} a day, against ${f(on)} from Monday to Friday.", Insight.Mood.FACT, weight = 0.7)
    }

    /** The same coffee, a little dearer than two months ago. */
    private fun creeping(): List<Insight> = if (days < 60) emptyList() else during(today.minusDays(90), today).filter { (_, e) -> e.kind == Kind.EXPENSE && e.note.isNotBlank() && kindOf(e).base != Category.BILLS && e.paidBack == 0L }
        .groupBy { Parser.keyOf(it.second.note) }.filterKeys { it.isNotEmpty() }.mapNotNull { (key, all) ->
            fun middle(some: List<Pair<LocalDate, Entry>>) = some.map { it.second.amount }.sorted().let { it[it.size / 2] }
            val now = all.filter { it.first > today.minusDays(28) }; val then = all.filter { it.first <= today.minusDays(56) }
            if (now.size < 4 || then.size < 4) return@mapNotNull null
            val a = middle(now); val b = middle(then)
            if (a * 100 < b * 115 || a > b * 2) return@mapNotNull null
            val month = (a - b) * now.size * 30 / 28
            Insight("creeping $key $a", "${now.last().second.note.replaceFirstChar { it.uppercase() }} costs more than it did", "Usually ${money.format(a)} now. Two months ago it was ${money.format(b)}. That makes ${f(month)} a month.", Insight.Mood.WATCH, category = now.last().second.category, weight = score(month) + 0.5)
        }.sortedByDescending { it.weight }.take(1)

    private fun quietDays(): Insight? {
        if (days < 40 || today.dayOfMonth < 10) return null
        fun quiet(from: LocalDate, to: LocalDate) = (0..(to.toEpochDay() - from.toEpochDay())).count { d -> val day = from.plusDays(d); spent.none { it.first == day } }
        val now = quiet(firstOfMonth, today)
        val last = firstOfMonth.minusMonths(1)
        if (first == null || last < first) return null
        val then = quiet(last, last.withDayOfMonth(minOf(today.dayOfMonth, last.lengthOfMonth())))
        if (now < 3 || now <= then) return null
        return Insight("quiet $firstOfMonth", "$now days without spending", "By now last month there were $then.", Insight.Mood.GOOD, weight = 0.5)
    }

    private fun incomeChange(): Insight? {
        fun income(m: LocalDate) = dated.filter { it.second.kind == Kind.INCOME && it.first.withDayOfMonth(1) == m }.sumOf { it.second.amount }
        val now = income(firstOfMonth); val then = income(firstOfMonth.minusMonths(1))
        if (now == 0L || then == 0L || first == null || first > firstOfMonth.minusMonths(1).plusDays(6) || now <= then || (now - then) * 100 < then * 10) return null
        return Insight("income $firstOfMonth", "${f(now - then)} more came in", "${f(now)} so far this month. All of last month it was ${f(then)}.", Insight.Mood.GOOD, weight = score(now - then).coerceAtMost(1.5))
    }

    private fun biggest(): Insight? {
        if (today.dayOfMonth < 8 || days < 20) return null
        val (day, e) = during(firstOfMonth, today).filter { it.second.kind == Kind.EXPENSE && kindOf(it.second).base != Category.BILLS && it.second.note.isNotBlank() }.maxByOrNull { it.second.spending } ?: return null
        if (e.spending < daily * 3) return null
        return Insight("biggest ${e.id}", "${e.note.replaceFirstChar { it.uppercase() }} was the biggest thing this month", "${f(e.spending)} on ${day.dayOfMonth} ${day.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}.", Insight.Mood.FACT, category = e.category, weight = 0.4)
    }

    /** Someone who has owed for more than a month. */
    private fun waiting(): List<Insight> = summary.owed.filter { it.first != Parser.FRIENDS }.mapNotNull { (who, amount) ->
        val theirs = dated.filter { it.second.person.equals(who, ignoreCase = true) && (it.second.kind == Kind.LEND || it.second.kind == Kind.OLD_LOAN || it.second.kind == Kind.REPAY) }
        val last = theirs.maxOfOrNull { it.first } ?: return@mapNotNull null
        val weeks = (today.toEpochDay() - last.toEpochDay()).toInt() / 7
        if (weeks < 4) return@mapNotNull null
        Insight("owes ${who.lowercase()} ${firstOfMonth}", "$who still has ${f(amount)} of yours", "Nothing has moved for $weeks weeks.", Insight.Mood.FACT, person = who, weight = score(amount).coerceAtMost(2.0) + 0.3)
    }.take(2)

    /** One is a usual day's spending. */
    private fun score(minor: Long): Double = if (daily <= 0) 0.0 else (minor.toDouble() / daily).coerceAtMost(4.0) * 0.8

    private companion object {
        /** Kinds someone can choose to spend less on. */
        val FLEXIBLE = setOf(Category.FOOD, Category.FUN, Category.SHOPPING, Category.TRANSPORT)
        val FEE = Regex("\\b(?:fees?|charge|charges)\\b", RegexOption.IGNORE_CASE)
    }
}
