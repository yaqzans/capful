package app.hishab.core

import java.time.Instant
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId

/** Answers "how much on food this month?" from what has been written down. */
class Ask(private val book: Book, private val entries: List<Entry>, private val summary: Summary, private val today: LocalDate, private val zone: ZoneId, private val bills: List<Bill> = emptyList()) {
    private val words = Words.of(book.money.code)

    fun answer(text: String): String? {
        val line = " " + text.lowercase().replace(Regex("[?!.,']"), "").trim() + " "
        val asking = text.trim().endsWith("?") || ASKING.containsMatchIn(line)
        if (!asking) return null
        val money = book.money
        val person = entries.mapNotNull { it.person }.distinctBy { it.lowercase() }.filter { " ${it.lowercase()} " in line }.maxByOrNull { it.length }
        val place = book.accounts.filter { " ${it.name.lowercase()} " in line }.maxByOrNull { it.name.length }
        val pot = book.pots.filter { " ${it.name.lowercase()} " in line }.maxByOrNull { it.name.length }
        val has = { list: String -> list.split(" ").any { " $it " in line } }

        if (AFFORD.containsMatchIn(line)) return afford(Regex("\\d[\\d.,]*").find(text)?.value?.trimEnd('.', ',')?.let(money::parse))
        if (pot != null) return "${money.format(summary.held[pot.id] ?: 0)} left in ${pot.name}"
        if (has("owe owes owed")) {
            if (person != null) {
                val owes = summary.owed.find { it.first.equals(person, ignoreCase = true) }?.second ?: 0
                return if (owes > 0) "$person owes you ${money.format(owes)}" else "$person doesn't owe you anything"
            }
            if (summary.owed.isEmpty()) return "Nobody owes you anything"
            return "${money.format(summary.owed.sumOf { it.second })} in all: " + summary.owed.joinToString(", ") { "${it.first} ${money.format(it.second)}" }
        }
        if (has("have left") && !has("spend spent")) {
            return if (place != null) "${money.format(summary.accounts[place.id] ?: 0)} in ${place.name}" else "You have ${money.format(summary.total)}"
        }

        val (period, from, to) = period(line)
        val inside = entries.filter { e -> Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate().let { it in from..to } }
        if (has("earn earned income got receive received make made")) {
            // Loans coming back are not income, except old ones, and the monthly total already knows which is which.
            val sum = inside.filter { it.kind == Kind.INCOME }.sumOf { it.amount }
            return "${money.format(sum)} came in $period"
        }
        if (person != null) {
            val given = inside.filter { it.person.equals(person, ignoreCase = true) && (it.kind == Kind.LEND || it.kind == Kind.EXPENSE || it.kind == Kind.HELD_OUT) }
            return "You gave $person ${money.format(given.sumOf { it.amount })} $period" + times(given.size)
        }

        val subject = line.replace(PERIOD, " ").split(" ").filter { it.isNotEmpty() && it !in SMALL }
        val spent = inside.filter { it.spending > 0 }
        if (subject.isEmpty()) return "You spent ${money.format(spent.sumOf { it.spending })} $period" + times(spent.size)
        val what = subject.joinToString(" ")
        book.kindNamed(what)?.let { category ->
            val some = spent.filter { it.category == category || it.kind == Kind.TRANSFER && category?.base == Category.BILLS }
            return "${money.format(some.sumOf { it.spending })} on ${category.label.lowercase()} $period" + times(some.size)
        }
        val noted = spent.filter { e -> " ${Parser.keyOf(e.note)} ".let { note -> " $what " in note || " ${what.removeSuffix("s")} " in note } }
        if (noted.isEmpty() && place != null) {
            val some = spent.filter { it.account == place.id }
            return "${money.format(some.sumOf { it.spending })} from ${place.name} $period" + times(some.size)
        }
        if (noted.isEmpty()) {
            // "how much on drinks": never written down as such, but it is a word for a kind of spending.
            (words.categories[what] ?: words.categories[what.removeSuffix("s")])?.let { return "Nothing called $what $period" }
            return "I can't find anything called $what $period"
        }
        return "${money.format(noted.sumOf { it.spending })} on $what $period" + times(noted.size)
    }

    /** Says what would be left to live on, and leaves the deciding to them. Savings are not for spending. */
    private fun afford(price: Long?): String {
        val money = book.money
        val end = today.withDayOfMonth(today.lengthOfMonth())
        val due = bills.sumOf { b -> generateSequence(b) { it.copy(next = it.following) }.takeWhile { it.next <= end }.sumOf { it.amount } }
        val free = book.accounts.filter { it.type.spendable }.sumOf { summary.accounts[it.id] ?: 0 } - due
        val days = end.dayOfMonth - today.dayOfMonth + 1
        val after = if (due > 0) " after your bills" else ""
        fun rest(left: Long) = "${money.format(left)} left$after for ${if (days == 1) "today" else "$days days"}" + if (days > 1) ", about ${money.format(left / days / money.one * money.one)} a day" else ""
        if (price == null) return if (free > 0) "You have ${rest(free)}" else "Nothing is left$after this month"
        val left = free - price
        return if (left >= 0) "Yes, with ${rest(left)}" else "Not without your savings: it's ${money.format(-left)} more than you have$after"
    }

    private fun times(count: Int) = when (count) { 0 -> ""; 1 -> ", once"; 2 -> ", twice"; else -> ", $count times" }

    private fun period(line: String) = period(line, today)

    companion object {
        private val ASKING = Regex("^ (how much|how many|how often|what did|what do|who owes|whats|what is|when did) |^ ?(can|could|should) i (afford|spend|buy)|how much can i spend|afford")
        private val AFFORD = Regex(" (can|could|should) i (afford|spend|buy)|how much can i spend|afford")
        private val PERIOD = Regex(
            " (in )?(the )?((last|past) \\d{1,3} days|today|yesterday|this week|last week|this month|last month|this year|last year|ever|all time|in total|so far|" +
                "january|february|march|april|may|june|july|august|september|october|november|december)(?= )",
        )
        private val SMALL = ("how much many often what whats is did do does i my me the a an on for in at to of from with have has was were it money total " +
            "spend spent spending pay paid buy bought cost all and times cap caps give gave given go went").split(" ").toSet()

        /** "coffee last week" for a search: what is left to look for, and between which days. No days when it names none. */
        fun search(text: String, today: LocalDate): Pair<String, ClosedRange<LocalDate>?> {
            var line = " " + text.lowercase().trim() + " "
            for (m in Month.entries) line = line.replace(Regex(" ${m.name.lowercase().take(3)} (?=$|.)")) { if (m == Month.MAY) it.value else " ${m.name.lowercase()} " }
            DayOfWeek.entries.find { " ${it.name.lowercase()} " in line }?.let { d ->
                val day = generateSequence(today) { it.minusDays(1) }.first { it.dayOfWeek == d }
                return line.replace(Regex(" (?:on |last )?${d.name.lowercase()} "), " ").trim() to day..day
            }
            val found = PERIOD.find(line) ?: return text.trim() to null
            // "May" alone is a person or a maybe, unless nothing else is typed.
            if (found.value.trim() == "may") return text.trim() to null
            val (_, from, to) = period(line, today)
            return line.replace(PERIOD, " ").replace(Regex(" (?:in|on|for|from|during) (?=$)"), " ").trim() to from..to
        }

        private fun period(line: String, today: LocalDate): Triple<String, LocalDate, LocalDate> {
            val monday = today.minusDays(today.dayOfWeek.value - 1L)
            val month = today.withDayOfMonth(1)
            Regex(" (?:last|past) (\\d{1,3}) days ").find(line)?.let {
                val days = it.groupValues[1].toLong().coerceAtLeast(1)
                return Triple("in the last $days days", today.minusDays(days - 1), today)
            }
            Month.entries.find { " ${it.name.lowercase()} " in line && (it != Month.MAY || " in may " in line) }?.let {
                val start = today.withDayOfMonth(1).withMonth(it.value).let { d -> if (d > today) d.minusYears(1) else d }
                return Triple("in ${it.name.lowercase().replaceFirstChar(Char::uppercase)}", start, start.plusMonths(1).minusDays(1))
            }
            return when {
                " today " in line -> Triple("today", today, today)
                " yesterday " in line -> Triple("yesterday", today.minusDays(1), today.minusDays(1))
                " this week " in line -> Triple("this week", monday, today)
                " last week " in line -> Triple("last week", monday.minusWeeks(1), monday.minusDays(1))
                " last month " in line -> Triple("last month", month.minusMonths(1), month.minusDays(1))
                " this year " in line -> Triple("this year", today.withDayOfYear(1), today)
                " last year " in line -> Triple("last year", today.withDayOfYear(1).minusYears(1), today.withDayOfYear(1).minusDays(1))
                " ever " in line || " all time " in line || " in total " in line || " so far " in line -> Triple("so far", LocalDate.MIN, today)
                else -> Triple("this month", month, today)
            }
        }
    }
}
