package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What someone usually does, so they can be reminded of it or skip typing it. */
object Habits {
    data class Missed(val entry: Entry, val daysAgo: Int)

    private const val HOUR = 60L * 60 * 1000

    private fun repeats(entries: List<Entry>) =
        entries.filter { it.kind == Kind.EXPENSE && it.paidBack == 0L && it.person == null && it.note.isNotBlank() }

    private fun again(latest: Entry) = Entry(Kind.EXPENSE, latest.amount, latest.account, category = latest.category, note = latest.note)

    /**
     * Small things that are nearly always bought on a day like this, but were not
     * written down. In the morning it asks about yesterday.
     */
    fun missed(entries: List<Entry>, now: Long, zone: ZoneId, turnedDown: Set<String> = emptySet(), limit: Int = 3): List<Missed> {
        val moment = Instant.ofEpochMilli(now).atZone(zone)
        val daysAgo = if (moment.hour < 11) 1 else 0
        val day = moment.toLocalDate().minusDays(daysAgo.toLong())
        fun on(e: Entry) = Instant.ofEpochMilli(e.at).atZone(zone)
        val first = entries.minOfOrNull { on(it).toLocalDate() } ?: return emptyList()
        // A day with nothing at all may have been a day without the app, so it says nothing about habits.
        val used = entries.filter { it.kind != Kind.OPENING && it.kind != Kind.OLD_LOAN && it.kind != Kind.OLD_DEBT }.map { on(it).toLocalDate() }
            .filter { it < day && ChronoUnit.DAYS.between(it, day) <= 28 && it >= first }.toSet()
        val alike = used.filter { it.dayOfWeek == day.dayOfWeek }
        return repeats(entries).groupBy { Parser.keyOf(it.note) }.mapNotNull { (key, same) ->
            if ("$key@$day" in turnedDown) return@mapNotNull null
            val days = same.map { on(it).toLocalDate() }.toSet()
            if (day in days || (daysAgo == 1 && moment.toLocalDate() in days)) return@mapNotNull null
            val daily = used.size >= 5 && days.count { it in used } * 10 >= used.size * 7
            val weekly = alike.size >= 3 && days.count { it in alike } == alike.size
            if (!daily && !weekly) return@mapNotNull null
            val usually = same.map { on(it).hour }.sorted().let { it[it.size / 2] }
            if (daysAgo == 0 && moment.hour < usually + 2) return@mapNotNull null
            Missed(usual(same), daysAgo) to days.size
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    /** The last time this was bought, at the price it most often has lately. */
    /**
     * One small thing worth knowing about what was just written down: "3rd coffee this week, 13.50 so far", or that
     * nothing is open between two people any more. Null most of the time, because always saying something is noise.
     */
    fun aside(new: Entry, all: List<Entry>, owed: List<Pair<String, Long>>, owes: List<Pair<String, Long>>, money: Money, monday: Long): String? {
        val who = new.person
        if (who != null && (new.kind == Kind.REPAY || new.kind == Kind.PAY_BACK) && (owed + owes).none { it.first.equals(who, ignoreCase = true) }) return "You and $who are all square"
        if (new.kind != Kind.EXPENSE || new.note.isBlank() || new.category?.base == Category.BILLS) return null
        val key = Parser.keyOf(new.note)
        val same = repeats(all).filter { it.at >= monday && Parser.keyOf(it.note) == key }
        if (same.size < 3) return null
        val n = same.size.let { "$it" + if (it % 100 in 11..13) "th" else when (it % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" } }
        return "$n ${new.note.lowercase()} this week, ${money.format(same.sumOf { it.amount })} so far"
    }

    /** In how many days somebody usually pays back, once it was all settled at least twice. [all] is about one person. */
    fun paysBackIn(all: List<Entry>): Int? {
        var left = 0L; var from = 0L; val took = mutableListOf<Int>()
        for (e in all.sortedBy { it.at }) {
            val change = when (e.kind) { Kind.LEND -> e.amount; Kind.REPAY, Kind.GIVE_UP -> -e.amount; else -> 0L }
            if (change == 0L) continue
            if (left <= 0L && change > 0) from = e.at
            val before = left; left += change
            if (before > 0 && left <= 0L && e.kind == Kind.REPAY) took += ((e.at - from) / (24L * 60 * 60 * 1000)).toInt()
        }
        return if (took.size < 2) null else took.sorted()[took.size / 2].coerceAtLeast(1)
    }

    /** Since when there has been something between the owner and one person, without a day in between that all was settled. */
    fun since(all: List<Entry>): Long? {
        var left = 0L; var from: Long? = null
        for (e in all.sortedBy { it.at }) {
            val change = when (e.kind) {
                Kind.LEND, Kind.OLD_LOAN, Kind.PAY_BACK -> e.amount
                Kind.REPAY, Kind.BORROW, Kind.OLD_DEBT, Kind.GIVE_UP -> -e.amount
                else -> 0L
            }
            if (change == 0L) continue
            if (left == 0L) from = e.at
            left += change
        }
        return from.takeIf { left != 0L }
    }

    /** What is left of a limit someone set for one kind of spending this month. */
    fun limit(kind: Category, limit: Long, spent: Long, money: Money): String {
        val left = limit - spent
        return if (left >= 0) "${money.format(left)} left of your ${money.format(limit)} for ${kind.label.lowercase()}" else "${money.format(-left)} over your ${money.format(limit)} for ${kind.label.lowercase()}"
    }

    /** How often this was bought and what it usually costs, for the page of one entry. Null the first time. */
    fun about(e: Entry, all: List<Entry>, money: Money): String? {
        if (e.kind != Kind.EXPENSE || e.note.isBlank()) return null
        val key = Parser.keyOf(e.note)
        val same = repeats(all).filter { Parser.keyOf(it.note) == key }
        if (same.size < 2) return null
        val usual = usual(same).amount
        val now = when { same.size < 4 || usual <= 0 -> ""; e.amount * 10 >= usual * 13 -> ". This one was more"; e.amount * 10 <= usual * 7 -> ". This one was less"; else -> "" }
        return "Bought ${same.size} times, usually ${money.format(usual)}$now"
    }

    private fun usual(same: List<Entry>): Entry {
        val recent = same.sortedByDescending { it.at }.take(5)
        val amount = recent.groupingBy { it.amount }.eachCount().let { counts -> recent.maxBy { counts.getValue(it.amount) }.amount }
        return again(recent.first()).copy(amount = amount)
    }

    /** So that "coffee" alone means the usual coffee. Needs to have happened twice. */
    fun prices(entries: List<Entry>): Map<String, Entry> =
        repeats(entries).groupBy { Parser.keyOf(it.note) }.filterValues { it.size >= 2 }.mapValues { usual(it.value) }

    /** Earlier things that start with what is being typed. */
    fun startingWith(typed: String, entries: List<Entry>, limit: Int = 5): List<Entry> {
        val start = Parser.keyOf(typed)
        if (start.length < 2 || typed.any { it.isDigit() }) return emptyList()
        return repeats(entries).filter { e -> Parser.keyOf(e.note).let { it.startsWith(start) || " $start" in it } }
            .groupBy { Parser.keyOf(it.note) }.values
            .sortedWith(compareByDescending<List<Entry>> { it.size }.thenByDescending { all -> all.maxOf { it.at } })
            .take(limit).map(::usual)
    }

    /** How many days the money lasts when spending goes on like in the last weeks. Null when there is too little to go on. */
    fun daysLeft(entries: List<Entry>, total: Long, today: LocalDate, zone: ZoneId): Int? {
        fun day(e: Entry) = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
        val first = entries.minOfOrNull(::day) ?: return null
        val days = minOf(30, ChronoUnit.DAYS.between(first, today) + 1)
        if (days < 7 || total <= 0) return null
        val spent = entries.filter { day(it) > today.minusDays(days) }.sumOf { it.spending }
        return if (spent <= 0) null else (total * days / spent).coerceAtMost(10_000).toInt()
    }

    /** Days since a place was last counted or opened, if it changed since. */
    fun daysSinceCount(entries: List<Entry>, account: Long, now: Long): Int? {
        val counted = entries.filter { it.account == account && (it.kind == Kind.OPENING || it.kind == Kind.CORRECTION) }.maxOfOrNull { it.at } ?: return null
        if (entries.none { account in it.movements && it.at > counted && it.kind != Kind.OPENING }) return null
        return ((now - counted) / (24 * HOUR)).toInt()
    }
}
