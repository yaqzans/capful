package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/**
 * The total on each day: four weeks back as it was, two weeks ahead as it will be if nothing special happens.
 * What is ahead is a guess from the bills, the usual payday and what an ordinary day costs, so it never claims more.
 */
class Ahead(private val book: Book, private val entries: List<Entry>, private val summary: Summary, private val bills: List<Bill>, val today: LocalDate, private val zone: ZoneId,
    /** When they said they get paid. It counts more than what the app has seen. */ private val said: Payday? = null, /** What comes in each month, when they said that. */ private val income: Long? = null) {
    /** Something that is going to happen. Below zero is money leaving. */
    data class Coming(val name: String, val amount: Long)
    data class Day(val date: LocalDate, val total: Long, val spent: Long, val coming: List<Coming> = emptyList())

    private val dated = entries.map { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() to it }
    private val began: LocalDate = dated.minOfOrNull { it.first } ?: today

    /** The biggest income of each month, when it comes around the same day every time. */
    private val seenPay: Pair<LocalDate, Long>? = run {
        val big = dated.filter { it.second.kind == Kind.INCOME && it.first >= today.minusDays(100) }.groupBy { it.first.withDayOfMonth(1) }.mapNotNull { (_, all) -> all.maxByOrNull { it.second.amount } }
        if (big.size < 2 || big.minOf { it.second.amount } * 2 < big.maxOf { it.second.amount }) return@run null
        val day = big.map { it.first.dayOfMonth }.sorted()[big.size / 2]
        if (big.any { abs(it.first.dayOfMonth - day) > 5 }) return@run null
        val first = today.withDayOfMonth(1)
        // Paid a little early this month already means the next one is a month away.
        val month = if (today.dayOfMonth < day && big.none { it.first.withDayOfMonth(1) == first }) first else first.plusMonths(1)
        month.withDayOfMonth(minOf(day, month.lengthOfMonth())) to big.map { it.second.amount }.sorted()[big.size / 2]
    }
    private val pay: Pair<LocalDate, Long>? = if (said == null) seenPay else said.next(today)?.let { it to (seenPay?.second ?: income?.let { all -> if (said is Payday.Weekly) all * 12 / 52 else all } ?: 0) }
    val payday: LocalDate? = pay?.first

    /** What an ordinary day costs, without bills and without the odd big thing. Zero until there is a week to go by. */
    val everyday: Long = run {
        val from = maxOf(began, today.minusDays(27))
        val days = today.toEpochDay() - from.toEpochDay() + 1
        val small = dated.filter { (d, e) -> d >= from && e.kind == Kind.EXPENSE && e.category?.base != Category.BILLS && e.spending > 0 }.map { it.second.spending }
        if (days < 7 || small.isEmpty()) return@run 0L
        val usual = small.sorted()[small.size / 2]
        small.filter { it <= usual * 6 }.sum() / days
    }

    /** What was in a place when it was added had been there all along, also on the days before. */
    private fun Entry.moved() = if (kind == Kind.OPENING) 0L else totalChange

    /** What is coming from tomorrow up to [until]. */
    internal fun coming(until: LocalDate): List<Pair<LocalDate, Coming>> = buildList {
        bills.forEach { b -> generateSequence(b) { it.copy(next = it.following) }.dropWhile { it.next <= today }.takeWhile { it.next <= until }.forEach { add(it.next to Coming(it.name, -it.amount)) } }
        // Every week again, for somebody who is paid by the week.
        pay?.let { (day, amount) -> if (amount > 0) (if (said is Payday.Weekly) generateSequence(day) { it.plusDays(7) } else sequenceOf(day)).takeWhile { it <= until }.filter { it > today }.forEach { add(it to Coming("Payday", amount)) } }
    }

    /** Four weeks further back each time: 1 ends the day before [days] begins. Empty when that is before the first day. */
    fun before(steps: Int): List<Day> {
        val last = today.minusDays(BACK + 1 + (steps - 1) * 28L)
        if (steps < 1 || last <= began) return emptyList()
        val byDay = dated.groupBy({ it.first }, { it.second })
        var total = summary.total - byDay.filterKeys { it > last }.values.sumOf { all -> all.sumOf { it.moved() } }
        return generateSequence(last) { it.minusDays(1) }.takeWhile { it >= began && it > last.minusDays(28) }.map { d ->
            Day(d, total, byDay[d].orEmpty().sumOf { it.spending }).also { total -= byDay[d].orEmpty().sumOf { e -> e.moved() } }
        }.toList().reversed()
    }

    private val moved by lazy { dated.filter { it.first >= today.minusDays(120) }.groupBy({ it.first }, { it.second.moved() }).mapValues { it.value.sum() } }

    /** What there was at the end of a day that is gone. Null before anything was written down. */
    fun then(day: LocalDate): Long? = if (day < began || day > today || day < today.minusDays(119)) null else summary.total - moved.filterKeys { it > day }.values.sum()

    val days: List<Day> by lazy {
        val from = maxOf(began, today.minusDays(BACK))
        val change = dated.groupBy({ it.first }, { it.second.totalChange }).mapValues { it.value.sum() }
        val spent = dated.groupBy({ it.first }, { it.second.spending }).mapValues { it.value.sum() }
        val past = ArrayDeque<Day>()
        var total = summary.total
        var day = today
        while (day >= from) {
            past.addFirst(Day(day, total, spent[day] ?: 0))
            total -= change[day] ?: 0
            day = day.minusDays(1)
        }
        val next = coming(today.plusDays(FORWARD)).groupBy({ it.first }, { it.second })
        total = summary.total
        past + (1..FORWARD).map { n ->
            val d = today.plusDays(n)
            val some = next[d].orEmpty()
            total += some.sumOf { it.amount } - everyday
            Day(d, total, some.filter { it.amount < 0 }.sumOf { -it.amount }, some)
        }
    }

    /** A day that cost this much stands out. Zero until an ordinary day is known. */
    val dear: Long = if (everyday > 0) everyday * 3 else 0

    /** How many ordinary days fit in this one, bills left out. */
    fun times(day: Day): Int = if (everyday <= 0) 0 else (dated.filter { it.first == day.date && it.second.category?.base != Category.BILLS }.sumOf { it.second.spending } / everyday).toInt()

    /** The first day ahead with nothing left, at this pace. */
    val empty: LocalDate? = if (summary.total <= 0) null else days.firstOrNull { it.date > today && it.total < 0 }?.date

    /** Until when the money has to last: the next payday. Without one that is known, a whole month from today: sharing it over the last days of this one would leave nothing for the next. */
    val until: LocalDate = payday ?: today.plusDays(MONTH)

    /** Bills before then, and what is left for each day after them. Savings stay out of it, and it is never below zero. */
    val due: Long = coming(until.minusDays(1)).filter { it.second.amount < 0 }.sumOf { -it.second.amount }

    /** What bills will take out of each place before the money comes in again. */
    val dueFrom: Map<Long, Long> = bills.groupBy { it.account }.mapValues { (_, some) -> some.sumOf { b -> generateSequence(b) { it.copy(next = it.following) }.dropWhile { it.next <= today }.takeWhile { it.next < (payday ?: today.withDayOfMonth(1).plusMonths(1)) }.sumOf { it.amount } } }.filterValues { it > 0 }

    /** What is in the places that everyday things are paid from. */
    val spendable: Long = book.accounts.filter { it.type.spendable }.sumOf { (summary.accounts[it.id] ?: 0) - summary.theirs(it.id) }
    val nights: Long = (until.toEpochDay() - today.toEpochDay()).coerceAtLeast(1)
    /** They said that it varies, so nothing is counted on. */
    val varies: Boolean = said == Payday.Never

    /** What comes in each month, and what of it is left for each day after the bills. Null when nobody knows what comes in. */
    val comes: Long? = (income ?: if (varies) null else pay?.second?.takeIf { it > 0 }?.let { if (said is Payday.Weekly) it * 52 / 12 else it })?.takeIf { it > 0 }
    val within: Long? = comes?.let { (it - bills.sumOf { b -> b.perMonth }) / 30 }?.takeIf { it > 0 }
    /**
     * What there is, shared over the days it has to last. But never more than what comes in allows: with payday next week everything
     * could be spent before it, and then the month after that would begin with nothing.
     */
    val aDay: Long = run {
        val free = spendable - due
        // Not knowing how much comes on payday, it has to last a month all the same.
        val byCash = if (comes == null) free / maxOf(nights, MONTH) else free / nights
        minOf(byCash, within ?: byCash).coerceAtLeast(0).let { if (it >= 10 * book.money.one) it / book.money.one * book.money.one else it }
    }

    /** What the daily amount goes by: what comes in each month, the days until payday, or simply a month. */
    enum class By { INCOME, PAYDAY, MONTH }
    val by: By = if (within != null && within * nights < spendable - due) By.INCOME else if (payday != null && (comes != null || nights >= MONTH)) By.PAYDAY else By.MONTH

    /** How many of the first seven days have gone by. After those it is known what an ordinary day costs. */
    val learned: Int = (today.toEpochDay() - began.toEpochDay() + 1).coerceIn(0, 7).toInt()

    /** What is left on the day before the money comes in again, or at the end of the month. With only a few days to go it is the end of the next one. Null while an ordinary day isn't known. */
    val lowest: Day? = if (everyday <= 0) null else {
        val end = today.withDayOfMonth(today.lengthOfMonth())
        val at = payday?.minusDays(1) ?: if (end.toEpochDay() - today.toEpochDay() >= 5) end else end.plusDays(1).let { it.withDayOfMonth(it.lengthOfMonth()) }
        Day(at, summary.total + coming(at).filter { it.second.amount < 0 }.sumOf { it.second.amount } - everyday * (at.toEpochDay() - today.toEpochDay()), 0)
    }

    companion object {
        const val BACK = 27L
        const val FORWARD = 13L
        const val MONTH = 30L
    }
}

/** Places as blocks: the more is in one, the bigger it is, and none gets too small to touch. */
object Blocks {
    data class Box(val x: Float, val y: Float, val width: Float, val height: Float)

    /** Narrower than this and a name doesn't fit. */
    private const val NARROW = 142f

    /** Fills [width] by [height] with one box for each amount, in the order given. */
    fun lay(amounts: List<Long>, width: Float, height: Float, gap: Float): List<Box> {
        if (amounts.isEmpty()) return emptyList()
        val most = amounts.max().coerceAtLeast(1).toDouble()
        // A bank with a thousand times as much as the pocket should still leave the pocket readable.
        // With many of them there is no room for big differences.
        val floor = if (amounts.size <= 5) 0.22 else 1.2
        val weight = amounts.map { Math.pow(it.coerceAtLeast(0) / most, 0.6) + floor }
        val boxes = arrayOfNulls<Box>(amounts.size)
        fun split(some: List<Int>, room: Box) {
            if (some.size == 1) { boxes[some[0]] = room; return }
            val all = some.sumOf { weight[it] }
            val cut = (1 until some.size).minBy { n -> abs(some.take(n).sumOf { weight[it] } - all / 2) }
            val (one, two) = some.take(cut) to some.drop(cut)
            val share = (one.sumOf { weight[it] } / all).toFloat().coerceIn(0.3f, 0.7f)
            val least = minOf(NARROW, width * 0.38f)
            if (room.width >= room.height * 1.05f && room.width >= 2 * least + gap) {
                val w = ((room.width - gap) * share).coerceIn(least, room.width - gap - least)
                split(one, room.copy(width = w)); split(two, Box(room.x + w + gap, room.y, room.width - gap - w, room.height))
            } else {
                val h = (room.height - gap) * share
                split(one, room.copy(height = h)); split(two, Box(room.x, room.y + h + gap, room.width, room.height - gap - h))
            }
        }
        split(amounts.indices.sortedByDescending { weight[it] }, Box(0f, 0f, width, height))
        return boxes.map { it!! }
    }
}
