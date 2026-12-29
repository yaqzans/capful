package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The one choice of a budget, from whichever side it is easier: how much goes into savings each month, or how much may be spent. The other
 * one follows. Everything that says how much can be spent asks this, so nothing in the app can disagree with it.
 *
 * What comes in, less bills, less savings, is theirs to spend. It is shared over the days that are left, so a cheap day makes the
 * next ones roomier and a dear one makes them tighter.
 */
class Plan(
    private val book: Book, private val entries: List<Entry>, private val summary: Summary, private val bills: List<Bill>, private val ahead: Ahead, private val budget: Budget,
    val choice: Choice?, private val said: (Category) -> Long?, private val today: LocalDate, private val zone: ZoneId,
) {
    /** Either one, or both: then they are held against what there is. */
    data class Choice(/** Added to the savings every month, whatever is in them already. */ val save: Long? = null, /** At most this much each month, bills not counted. */ val spend: Long? = null) {
        val both: Boolean get() = save != null && spend != null
    }

    /** The same life with another choice: what a slider shows before it is kept, and what "and still save 100" would mean. */
    fun having(other: Choice?) = Plan(book, entries, summary, bills, ahead, budget, other, said, today, zone)

    /** One section with a limit. */
    data class Limit(val kind: Category, val most: Long, val spent: Long) { val left: Long get() = most - spent }

    private val dated = entries.map { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() to it }
    private val shelves = book.accounts.filter { it.type == AccountType.SAVINGS }.map { it.id }.toSet()
    private fun Entry.bill() = Months.kindOf(this)?.base == Category.BILLS

    // ---- the month
    private val first = today.withDayOfMonth(1)
    val end: LocalDate = today.withDayOfMonth(today.lengthOfMonth())
    /** Somebody who began on the 20th has no first twenty days to make up for. */
    private val start = maxOf(first, dated.minOfOrNull { it.first } ?: today)
    private val whole = today.lengthOfMonth().toLong()
    /** How many days of this month count. */
    val part: Long = end.toEpochDay() - start.toEpochDay() + 1
    /** Today counts: there is still something to spend. */
    val daysLeft: Long = end.toEpochDay() - today.toEpochDay() + 1
    private fun share(month: Long) = month * part / whole
    /** True in the month somebody starts, when it isn't a whole one. */
    val began: Boolean = part < whole

    // ---- what went on
    private val month = dated.filter { it.first in start..today }
    val spent: Long = month.sumOf { if (it.second.bill()) 0 else it.second.spending }
    val spentToday: Long = month.sumOf { if (it.first != today || it.second.bill()) 0 else it.second.spending }
    /** Went into savings this month, less what came out of them. */
    val saved: Long = month.filter { it.second.kind != Kind.OPENING && it.second.kind != Kind.CORRECTION }.sumOf { (_, e) -> shelves.sumOf { e.movements[it] ?: 0 } }

    // ---- what it is made of
    /** What comes in each month, or null when nobody knows: then it goes by what is there. */
    val comes: Long? = ahead.comes ?: budget.income?.takeIf { !ahead.varies && dated.any { it.first <= today.minusDays(28) } }
    /** Bills each month: those on the list, or what they usually come to. */
    val fixed: Long = maxOf(bills.sumOf { it.perMonth }, budget.part(Category.BILLS)?.usual ?: 0)
    private fun due(until: LocalDate) = bills.sumOf { b -> generateSequence(b) { it.copy(next = it.following) }.dropWhile { it.next <= today }.takeWhile { it.next <= until }.sumOf { it.amount } }
    /** The most that can be saved, or spent, in a month. */
    val rest: Long = (if (comes != null) comes - fixed
        // What there was this morning, with what went into savings this month: that was not spent.
        else ahead.spendable + spentToday + maxOf(saved, 0) - due(today.plusDays(Ahead.MONTH - 1))).coerceAtLeast(0)
    /** Bills of the next thirty days: what has to stay when nobody knows what comes in. */
    val toCarry: Long = due(today.plusDays(Ahead.MONTH - 1))
    val save: Long = choice?.save?.let { minOf(it, rest) } ?: choice?.spend?.let { (rest - it).coerceAtLeast(0) } ?: 0
    /** Theirs to spend in a whole month. */
    val yours: Long = minOf(choice?.spend ?: Long.MAX_VALUE, rest - save)
    /** More was chosen than there is. */
    val short: Long = ((choice?.save ?: 0) + (choice?.spend ?: 0) - rest).coerceAtLeast(0)
    /** Neither spent nor saved: only when both were chosen and there is more than that. */
    val extra: Long = if (choice?.both == true) (rest - save - yours).coerceAtLeast(0) else 0
    /** The same for every day of a month: what was chosen, over its days. Only the choice moves it, so on a slider more always means more. */
    val even: Long = neat(yours / whole)
    /** Another way to share out the same: more for one takes what is left over first, and then from the other one. What isn't given out stays where it is. */
    fun split(savings: Boolean, to: Long): Choice {
        val now = to.coerceIn(0, rest); val other = minOf(if (savings) yours else save, rest - now)
        return if (savings) Choice(now, other) else Choice(other, now)
    }

    // ---- how it goes
    /** What should be saved this month: what they said, also when they began on the 29th. */
    val saveNow: Long = save
    val toSave: Long = (saveNow - saved).coerceAtLeast(0)

    /** Still to spend in what is left of the month. */
    val monthLeft: Long = run {
        val byMonth = share(yours) - spent
        // Pay that varies: what is there now already has everything taken off that was spent. It has to last thirty days from today.
        if (comes != null) byMonth else ((rest - save) * daysLeft / Ahead.MONTH - spentToday).let { if (choice?.spend != null) minOf(it, byMonth) else it }
    }
    /** There is less in the places they pay from than the plan would allow. */
    var cashTight = false; private set
    /** What today is good for, as it was this morning. */
    val day: Long = run {
        val dawn = monthLeft + spentToday
        val byPlan = dawn / daysLeft
        // Also at the end of a cheap month a day is a day: what stays over goes into savings, not all into the last one.
        val byDay = if (yours > 0) minOf(byPlan, yours * 2 / whole) else 0
        // And it can't be more than there is, with the bills and the savings still to go. Until payday, or for a month when it's unknown what comes then.
        val days = if (comes == null) maxOf(ahead.nights, Ahead.MONTH) else ahead.nights
        // In the month they began only its part is held back: the pay that the rest comes from isn't there yet.
        val held = if (choice?.save == null) 0 else if (began && comes != null) minOf(toSave, maxOf(share(save) - saved, 0)) else toSave
        val byCash = (ahead.spendable + spentToday - ahead.due - held) / days
        cashTight = byCash < byDay && byCash < yours / whole
        neat(minOf(byDay, byCash).coerceAtLeast(0))
    }
    /** Still to spend today. Below zero it is over. */
    val left: Long = day - spentToday
    /** What each day from tomorrow has when nothing more is spent today. */
    val next: Long = if (daysLeft > 1) neat(minOf(monthLeft / (daysLeft - 1), yours * 2 / whole).coerceAtLeast(0)) else 0
    /** What stays over of this month when every day keeps to [day]. */
    val spare: Long = (monthLeft + spentToday - day * daysLeft).coerceAtLeast(0)

    // ---- how it ends
    /** What an ordinary day costs, once there is a week to go by. */
    val usual: Long? = ahead.everyday.takeIf { it > 0 }
    /** Still to come this month, going on like this: the rest of today, and the days after it. */
    val toCome: Long? = usual?.let { u -> (u - spentToday).coerceAtLeast(0) + u * (daysLeft - 1) }
    /** The same without today, the way the graph counts it. */
    val ordinary: Long? = usual?.let { it * (daysLeft - 1) }
    /** Pay that is still to come this month, when it is known how much. */
    val pay: Long = ahead.coming(end).filter { it.second.name == "Payday" }.sumOf { it.second.amount }
    val billsToCome: Long = due(end)
    /** What there will be on the last day of the month. */
    val atEnd: Long? = ordinary?.let { summary.total - billsToCome - it + pay }
    /** How much of that will be in savings, when what is still missing this month goes there too. */
    val putAway: Long = shelves.sumOf { summary.accounts[it] ?: 0 } + (if (choice == null) 0 else toSave)
    /** What is kept of what comes in this month, going on like this. */
    val keeps: Long? = if (comes == null || toCome == null || began) null else share(comes - fixed) - spent - toCome

    // ---- sections
    val limits: List<Limit> = book.kinds.filter { it.base != Category.BILLS }.mapNotNull { k -> said(k)?.let { most -> Limit(k, most, month.sumOf { (_, e) -> if ((Months.kindOf(e) ?: Category.OTHER) == k) e.spending else 0 }) } }
    val given: Long = this.limits.sumOf { it.most }
    /** What the sections without a limit share. Below zero more was given out than there is. */
    val free: Long = yours - given
    val freeSpent: Long = spent - this.limits.sumOf { it.spent }

    /** A section that is over, and another one that has room for it. */
    val over: Pair<Limit, Limit?>? = this.limits.filter { it.left < 0 }.maxByOrNull { -it.left }?.let { o -> o to this.limits.filter { it != o && it.left * 2 >= -o.left * 3 }.maxByOrNull { it.left } }

    /** A dearer day than the plan allows is said once there is one. */
    val tight: Boolean = choice != null && (comes != null && keeps != null && keeps < saveNow * 19 / 20 || choice.spend != null && monthLeft < 0)

    /** How it stands in one sentence. */
    val verdict: String get() {
        val f = { x: Long -> book.money.format(neat(x)) }
        return when {
            choice == null -> if (comes != null) "${f(even)} a day is all there is after your bills, so it saves nothing" else "Nothing chosen yet"
            short > 0 && choice.both -> "Both together are ${f(short)} more than there is after your bills"
            short > 0 && choice.save != null -> "${f(choice.save)} is more than there is after your bills. The most is ${f(rest)}"
            short > 0 -> "That's ${f(short)} more than there is after your bills"
            choice.spend != null && monthLeft < 0 -> "${f(-monthLeft)} more than the ${f(share(yours))} you wanted to spend"
            keeps == null -> if (left >= 0) "${f(left)} left for today" else "${f(-left)} more than today had"
            keeps >= saveNow -> if (saveNow > 0) "Going well: like this you save ${f(keeps)}" else "Going well"
            keeps > 0 -> "Like this you save ${f(keeps)} of ${f(saveNow)}"
            else -> "Like this nothing is saved this month"
        }
    }

    private fun neat(minor: Long): Long { val one = book.money.one; return if (minor >= 10 * one) minor / one * one else minor }
}
