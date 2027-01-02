package app.hishab.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class Summary(
    val accounts: Map<Long, Long>,
    val total: Long,
    /** Money in hand now minus at the start of the month. Setup amounts do not count as a gain. */
    val monthChange: Long,
    val monthIncome: Long,
    val monthSpending: Long,
    val todaySpending: Long,
    /** Biggest first. The null key is spending with no category yet. */
    val monthByCategory: List<Pair<Category?, Long>>,
    /** Net effect of loans given and returned this month, leaving out returned old loans. */
    val monthLoanChange: Long,
    /** Average spent by this day of earlier full months, or null while there are none. */
    val usualByNow: Long?,
    /** Who still owes money, biggest first. */
    val owed: List<Pair<String, Long>>,
    /** Who the owner still has to pay back, biggest first. */
    val owes: List<Pair<String, Long>> = emptyList(),
    /** The total at the end of each of the last 30 days, for the little line. Starts at the first entry. */
    val history: List<Long> = emptyList(),
    /** Spent on each day of this month, up to today. */
    val daily: List<Long> = emptyList(),
    /** What is left in each pot of other people's money. */
    val held: Map<Long, Long> = emptyMap(),
    /** Where that is, as far as it is in the owner's own places: for each pot how much is in which place. */
    val inside: Map<Long, Map<Long, Long>> = emptyMap(),
) {
    /** How much in this place belongs to others. */
    fun theirs(account: Long): Long = inside.values.sumOf { it[account] ?: 0 }
}

object Ledger {
    /**
     * Follows other people's money through the owner's own places, so that it is in the balance of the place but never in what the owner has.
     * What goes out is theirs as long as there is some of it in that place. Beyond that the owner's own money was used for them.
     */
    fun settle(entries: List<Entry>): Pair<List<Entry>, Map<Long, Map<Long, Long>>> {
        if (entries.none { it.through != null }) return entries to emptyMap()
        val inside = mutableMapOf<Long, MutableMap<Long, Long>>(); val held = mutableMapOf<Long, Long>(); val theirs = java.util.IdentityHashMap<Entry, Long>()
        for (e in entries.sortedWith(compareBy({ it.at }, { it.id }))) {
            if (e.heldMoves.isEmpty()) continue
            e.heldMoves.forEach { (pot, n) -> held.merge(pot, n, Long::plus) }
            var change = 0L; val here = inside.getOrPut(e.account) { mutableMapOf() }
            e.through?.let { place -> val n = if (e.kind == Kind.HELD_IN) e.amount else -minOf(e.amount, here[place] ?: 0); here.merge(place, n, Long::plus); change += n }
            // There is never more of it in the places than there is of it.
            for (pot in e.heldMoves.keys) {
                val some = inside[pot] ?: continue; var over = some.values.sum() - maxOf(held[pot] ?: 0, 0)
                while (over > 0) { val (place, n) = some.maxByOrNull { it.value } ?: break; val less = minOf(n, over); if (less <= 0) break; some[place] = n - less; over -= less; change -= less }
            }
            if (change != 0L) theirs[e] = change
        }
        return entries.map { e -> theirs[e]?.let { e.copy(theirs = it) } ?: if (e.theirs != 0L) e.copy(theirs = 0) else e } to inside.mapValues { (_, m) -> m.filterValues { it > 0 } }.filterValues { it.isNotEmpty() }
    }

    fun summarize(entries: List<Entry>, today: LocalDate, zone: ZoneId): Summary {
        val (settled, inside) = settle(entries)
        val ordered = settled.sortedWith(compareBy({ it.at }, { it.id }))
        val accounts = mutableMapOf<Long, Long>()
        val old = mutableMapOf<String, Long>()
        val new = mutableMapOf<String, Long>()
        val borrowed = mutableMapOf<String, Long>()
        val names = mutableMapOf<String, String>()
        val categories = mutableMapOf<Category?, Long>()
        val held = mutableMapOf<Long, Long>()
        val daily = LongArray(today.dayOfMonth)
        var change = 0L
        var income = 0L
        var spending = 0L
        var todaySpending = 0L
        var loanChange = 0L

        for (e in ordered) {
            e.movements.forEach { (account, minor) -> accounts.merge(account, minor, Long::plus) }

            e.heldMoves.forEach { (pot, minor) -> held.merge(pot, minor, Long::plus) }

            var earned = 0L
            var lent = 0L
            val who = e.person?.lowercase()
            if (who != null) names.putIfAbsent(who, e.person)
            when (e.kind) {
                Kind.OLD_LOAN -> old.merge(who.orEmpty(), e.amount, Long::plus)
                Kind.LEND -> {
                    new.merge(who.orEmpty(), e.amount, Long::plus)
                    lent = -e.amount
                }
                Kind.REPAY -> {
                    // Oldest first. Old loans were never in the total, so getting them back is income,
                    // and so is anything beyond what was owed.
                    val key = who.orEmpty()
                    val fromOld = minOf(e.amount, old[key] ?: 0)
                    val fromNew = minOf(e.amount - fromOld, new[key] ?: 0)
                    old[key] = (old[key] ?: 0) - fromOld
                    new[key] = (new[key] ?: 0) - fromNew
                    earned = e.amount - fromNew
                    lent = fromNew
                }
                Kind.OLD_DEBT -> borrowed.merge(who.orEmpty(), e.amount, Long::plus)
                Kind.BORROW -> {
                    borrowed.merge(who.orEmpty(), e.amount, Long::plus)
                    lent = e.amount
                }
                Kind.PAY_BACK -> {
                    borrowed.merge(who.orEmpty(), -e.amount, Long::plus)
                    lent = -e.amount
                }
                Kind.GIVE_UP -> {
                    val key = who.orEmpty()
                    old[key] = (old[key] ?: 0) - (e.amount - e.fee)
                    new[key] = (new[key] ?: 0) - e.fee
                    lent = e.fee // It was already counted as gone when it was lent.
                }
                Kind.HELD_IN, Kind.HELD_OUT -> lent = e.totalChange
                Kind.INCOME -> earned = e.amount
                // Finding more than expected is money in, or the month wouldn't add up.
                Kind.CORRECTION -> earned = maxOf(0, e.amount)
                Kind.EXPENSE -> earned = maxOf(0, e.paidBack - e.amount)
                else -> Unit
            }

            val day = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
            if (day == today) todaySpending += e.spending
            if (day.year == today.year && day.month == today.month && e.kind != Kind.OPENING) {
                change += e.totalChange
                income += earned
                spending += e.spending
                if (day <= today) daily[day.dayOfMonth - 1] += e.spending
                loanChange += lent
                if (e.spending > 0) categories.merge(categoryOf(e), e.spending, Long::plus)
            }
        }

        val owed = (old.keys + new.keys)
            .map { (names[it] ?: it) to (old[it] ?: 0) + (new[it] ?: 0) }
            .filter { it.second > 0 }.sortedByDescending { it.second }
        return Summary(
            accounts, accounts.values.sum() - inside.values.sumOf { it.values.sum() }, change, income, spending, todaySpending,
            categories.toList().sortedByDescending { it.second }, loanChange, usualByNow(ordered, today, zone), owed,
            borrowed.map { (names[it.key] ?: it.key) to it.value }.filter { it.second > 0 }.sortedByDescending { it.second },
            history(ordered, today, zone), daily.toList(), held, inside,
        )
    }

    private fun history(ordered: List<Entry>, today: LocalDate, zone: ZoneId): List<Long> {
        if (ordered.isEmpty()) return emptyList()
        // A place added later held its money all along, so it must not look like a sudden gain.
        val (opening, rest) = ordered.partition { it.kind == Kind.OPENING }
        val byDay = rest.groupBy({ Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }) { it.totalChange }.mapValues { it.value.sum() }
        val first = maxOf(Instant.ofEpochMilli(ordered.first().at).atZone(zone).toLocalDate(), today.minusDays(29))
        var total = opening.sumOf { it.totalChange } + byDay.filterKeys { it < first }.values.sum()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { it <= today }.map { day -> total += byDay[day] ?: 0; total }.toList()
    }

    private fun usualByNow(ordered: List<Entry>, today: LocalDate, zone: ZoneId): Long? {
        fun day(e: Entry) = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
        val start = day(ordered.firstOrNull() ?: return null)
        val months = (1L..3L).map { today.withDayOfMonth(1).minusMonths(it) }.filter { !it.isBefore(start) }
        if (months.isEmpty()) return null
        return ordered.filter { e -> day(e).let { d -> d.withDayOfMonth(1) in months && d.dayOfMonth <= today.dayOfMonth } }
            .sumOf { it.spending } / months.size
    }

    private fun categoryOf(e: Entry): Category? = when (e.kind) {
        Kind.TRANSFER -> Category.BILLS
        Kind.CORRECTION -> Category.OTHER
        else -> e.category
    }

    /** Stops waiting for someone. What was lent since setup turns into spending of the kind it was lent for. */
    fun giveUp(entries: List<Entry>, person: String): Entry? {
        var old = 0L
        var new = 0L
        val theirs = entries.filter { it.person.equals(person, ignoreCase = true) }.sortedWith(compareBy({ it.at }, { it.id }))
        for (e in theirs) when (e.kind) {
            Kind.OLD_LOAN -> old += e.amount
            Kind.LEND -> new += e.amount
            Kind.REPAY -> { val fromOld = minOf(old, e.amount); old -= fromOld; new = maxOf(0, new - (e.amount - fromOld)) }
            Kind.GIVE_UP -> { old -= e.amount - e.fee; new -= e.fee }
            else -> Unit
        }
        if (old + new <= 0) return null
        val lent = theirs.lastOrNull { it.kind == Kind.LEND }
        return Entry(
            Kind.GIVE_UP, old + new, lent?.account ?: theirs.first().account, fee = new,
            category = lent?.category ?: Category.GIVING, person = theirs.first().person,
        )
    }

    /** Money handed to someone, as a loan or as a gift. */
    private fun given(e: Entry) = e.person != null && (e.kind == Kind.LEND || e.kind == Kind.EXPENSE)

    /** People to offer as buttons: the ones given money most often lately, then anyone else who owes some. */
    fun people(entries: List<Entry>, now: Long, limit: Int = 8): List<String> {
        val since = now - 90L * 24 * 60 * 60 * 1000
        return entries.filter { given(it) || it.kind == Kind.OLD_LOAN || it.kind == Kind.REPAY }.filter { it.person != null && it.person != Parser.FRIENDS }
            .groupBy { it.person!!.lowercase() }.values
            .sortedWith(compareByDescending<List<Entry>> { all -> all.count { given(it) && it.at >= since } }.thenByDescending { all -> all.maxOf { it.at } })
            .take(limit).map { all -> all.first().person!! }
    }

    /** Amounts this person usually gets, most common first. */
    fun usualAmounts(entries: List<Entry>, person: String, limit: Int = 3): List<Long> =
        entries.filter { given(it) && it.person.equals(person, ignoreCase = true) }
            .groupBy { it.amount }.values
            .sortedWith(compareByDescending<List<Entry>> { it.size }.thenByDescending { all -> all.maxOf { it.at } })
            .take(limit).map { it.first().amount }

    /** People who were last given money to keep. "maya 20" means that again, and not a loan. */
    fun giftsTo(entries: List<Entry>): Set<String> =
        entries.filter(::given).groupBy { it.person!!.lowercase() }
            .filterValues { all -> all.maxWith(compareBy({ it.at }, { it.id })).kind == Kind.EXPENSE }.keys

    /** Records the difference after counting a place. Returns null when nothing was off. */
    fun correction(account: Long, expected: Long, counted: Long): Entry? {
        val gap = counted - expected
        if (gap == 0L) return null
        val note = if (gap < 0) "Forgotten bits" else "Found extra"
        return Entry(Kind.CORRECTION, gap, account, note = note)
    }

    /**
     * One-tap buttons: expenses repeated with the same words, amount and account.
     * Ones usually bought around this time of day come first.
     */
    fun suggestions(entries: List<Entry>, now: Long, zone: ZoneId, limit: Int = 6): List<Entry> {
        val since = now - 60L * 24 * 60 * 60 * 1000
        fun hour(at: Long) = Instant.ofEpochMilli(at).atZone(zone).hour
        fun nearNow(at: Long) = Math.floorMod(hour(at) - hour(now) + 2, 24) <= 4
        return entries
            .filter { it.kind == Kind.EXPENSE && it.at >= since && it.paidBack == 0L && it.note.isNotBlank() }
            .groupBy { Triple(Parser.keyOf(it.note), it.amount, it.account) }.values
            .filter { it.size >= 2 }
            .sortedWith(compareByDescending<List<Entry>> { same -> same.size + 2 * same.count { nearNow(it.at) } }.thenByDescending { g -> g.maxOf { it.at } })
            .take(limit)
            .map { same ->
                val latest = same.maxBy { it.at }
                Entry(Kind.EXPENSE, latest.amount, latest.account, category = latest.category, note = latest.note)
            }
    }
}

/** What the app understood, in one line. */
fun Entry.describe(book: Book): String {
    val money = book.money.format(kotlin.math.abs(amount))
    val from = book.name(account)
    return when (kind) {
        Kind.OPENING -> "Started with $money in $from"
        Kind.OLD_LOAN -> "$person already owed $money"
        Kind.OLD_DEBT -> "You already owed $person $money"
        Kind.EXPENSE -> {
            val what = note.ifEmpty { if (person != null) "Give $person" else category?.label.orEmpty() }.replaceFirstChar { it.uppercase() }
            if (paidBack > 0) "$what: paid $money, got ${book.money.format(paidBack)} back. You spent ${book.money.format(spending)}"
            else listOf(what, money, "from $from").filter { it.isNotEmpty() }.joinToString(" ")
        }
        Kind.INCOME -> "$money into $from"
        Kind.TRANSFER -> "$money from $from to ${book.name(toAccount)}" + if (fee > 0) ", ${book.money.format(fee)} fee" else ""
        Kind.LEND -> if (person == Parser.FRIENDS) "Friends owe you $money" else "Lend $person $money"
        Kind.REPAY -> "$person paid back $money"
        Kind.CORRECTION -> note
        Kind.BORROW -> "Borrow $money from $person"
        Kind.PAY_BACK -> "Pay $person back $money"
        Kind.GIVE_UP -> "$person won't pay back $money"
        Kind.HELD_MOVE -> "$money from $from to ${book.name(toAccount)}"
        Kind.HELD_IN -> if (toAccount != null) "$money from ${book.name(toAccount)} to $from" else "$money for $from" + (through?.let { ", into ${book.name(it)}" } ?: ", held for others")
        Kind.HELD_OUT -> if (toAccount != null) "$money from $from to ${book.name(toAccount)}" else "Pay ${person ?: "out"} $money of $from" + (through?.let { ", from ${book.name(it)}" } ?: "")
    }
}
