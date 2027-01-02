package app.hishab.core

import java.time.Instant
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId

/**
 * Answers questions about what has been written down: how much, when, how often, the biggest, who owes whom, what is coming,
 * and whether it is more than before. It only ever says what is in the entries.
 */
class Ask(private val book: Book, private val entries: List<Entry>, private val summary: Summary, private val today: LocalDate, private val zone: ZoneId, private val bills: List<Bill> = emptyList(), /** Only when there is one. */ private val budget: Budget? = null, private val goals: List<Goal> = emptyList(), private val plan: Plan? = null) {
    private val words = Words.of(book.money.code)
    private val money = book.money
    private val names by lazy { entries.mapNotNull { it.person }.distinctBy { it.lowercase() } }
    /** Words with a meaning of their own here, which are never taken for a slip of the finger. */
    private val own by lazy { (names + book.accounts.map { it.name } + book.pots.map { it.name } + bills.map { it.name } + entries.map { it.note } + book.kinds.map { it.label }).flatMap { it.lowercase().split(" ") }.toSet() }

    fun answer(text: String): String? {
        if (text.length > 160) return null
        // "How much on cofee last wek": put right first, like everything else that is typed.
        if (!asks(line(text), text)) return null
        val fixed = Typos.fix(text) { w -> w in own || w in KNOWN || w in words.categories || w.removeSuffix("s") in words.categories || Meaning.rank(w) < 16_000 }
        return reply(line(fixed), fixed)
    }

    private fun line(text: String) = SPOKEN.fold(" " + text.lowercase().replace('’', '\'').replace(Regex("[?!,']|\\.(?!\\d)"), "").replace(Regex("\\s+"), " ").trim() + " ") { l, (from, to) -> from.replace(l, to) }

    private fun asks(line: String, text: String): Boolean {
        if (text.trim().endsWith("?")) return true
        if (ASKING.containsMatchIn(line)) return true
        // Anything with a sum in it that is no question on the face of it is something to write down.
        return line.replace(PERIOD, " ").none(Char::isDigit) && LOOSELY.containsMatchIn(line)
    }

    private fun f(minor: Long) = (if (minor < 0) "-" else "") + money.format(kotlin.math.abs(minor))
    private fun day(e: Entry): LocalDate = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
    private fun name(e: Entry) = e.note.ifEmpty { e.person?.let { p -> if (e.kind == Kind.EXPENSE) "gift for $p" else p } ?: e.category?.label ?: "something" }
    private fun said(d: LocalDate): String {
        val ago = (today.toEpochDay() - d.toEpochDay()).toInt()
        return when (ago) {
            0 -> "today"; 1 -> "yesterday"; -1 -> "tomorrow"
            in 2..6 -> "on ${title(d.dayOfWeek.name)}, $ago days ago"
            in -6..-2 -> "on ${title(d.dayOfWeek.name)}, in ${-ago} days"
            else -> "on ${d.dayOfMonth} ${title(d.month.name)}" + (if (d.year != today.year) " ${d.year}" else "") + if (ago < 0) ", in ${-ago} days" else ", $ago days ago"
        }
    }
    private fun title(name: String) = name.lowercase().replaceFirstChar(Char::uppercase)
    private fun list(all: List<String>) = if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " and " + all.last()

    /** What a question is about: a section, or something that was written down, and what to call it. */
    private class About(val what: String, val fits: (Entry) -> Boolean, val found: Boolean = true)

    private fun about(what: String, from: List<Entry>): About {
        (book.kindNamed(what) ?: ALSO[what]?.let(book::now))?.let { kind -> return About(kind.label.lowercase(), { it.category == kind || it.kind == Kind.TRANSFER && kind.base == Category.BILLS }) }
        val key = what.removeSuffix("s")
        fun has(note: String) = " ${Parser.keyOf(note)} ".let { " $what " in it || " $key " in it || " ${key}s " in it || " ${what.removeSuffix("es")} " in it }
        if (from.any { has(it.note) }) return About(what, { has(it.note) })
        // "Food and coffee", "coffee or tea": both.
        val parts = what.split(Regex(" (?:and|or|plus) ")).filter { it.isNotBlank() }
        if (parts.size > 1) parts.map { about(it.trim(), from) }.let { all -> if (all.any { it.found }) return About(list(all.map { it.what }), { e -> all.any { it.fits(e) } }) }
        // "How much on groceries at tesco": the longest part that was ever written down.
        val bits = what.split(" ")
        if (bits.size > 1) for (n in bits.size - 1 downTo 1) for (i in 0..bits.size - n) bits.subList(i, i + n).joinToString(" ").let { part -> if (part.length > 2 && from.any { " $part " in " ${Parser.keyOf(it.note)} " }) return about(part, from) }
        // "Eating out", "getting around": a word for a section, if it is no thing of its own.
        return About(what, { false }, false)
    }

    private fun reply(line: String, text: String): String {
        val person = names.filter { " ${it.lowercase()} " in line }.maxByOrNull { it.length }
        val place = book.accounts.filter { a -> " ${a.name.lowercase()} " in line || CALLED[a.type]?.containsMatchIn(line) == true && book.accounts.count { it.type == a.type } == 1 }.maxByOrNull { a -> if (" ${a.name.lowercase()} " in line) 100 + a.name.length else 0 }
        val pot = book.pots.filter { " ${it.name.lowercase()} " in line }.maxByOrNull { it.name.length }
        val has = { list: String -> list.split(" ").any { " $it " in line } }

        // ---- what is saved for something
        goals.filter { " ${it.name.lowercase()} " in line }.maxByOrNull { it.name.length }?.takeIf { Regex(" (?:save|saved|saving|left|far|when|goal|have) ").containsMatchIn(line) }?.let { g ->
            val saved = g.saved(entries, shelves); val left = g.amount - saved
            if (left <= 0) return "${g.name} is there: ${f(saved)} saved"
            val each = g.monthly(left, today) ?: budget?.keep ?: 0
            val ready = Goal.ready(left, each, today)?.let { m -> " At ${f(each)} a month it's there in ${title(m.month.name)}" + (if (m.year != today.year) " ${m.year}" else "") }
            return "${f(saved)} of ${f(g.amount)} saved for ${g.name}, ${f(left)} to go." + ready.orEmpty()
        }

        // ---- the budget
        // A limit somebody set is known from the first day.
        plan?.limits?.find { " ${it.kind.label.lowercase()} " in line }?.takeIf { Regex(" (?:left|budget|limit|can i (?:still )?spend|should i spend) ").containsMatchIn(line) && AFFORD_SUM.find(line) == null }?.let { l ->
            return if (l.left >= 0) "${f(l.left)} left for ${l.kind.label.lowercase()} this month, of ${f(l.most)}" else "${l.kind.label} is ${f(-l.left)} over this month's ${f(l.most)}"
        }
        if (Regex(" (?:budget|plan) ").containsMatchIn(line)) plan?.takeIf { it.choice != null }?.let { p -> return "${p.verdict}. ${f(maxOf(p.monthLeft, 0))} left this month, ${f(p.day)} a day" }
        if (budget != null && budget.ready) {
            val kind = book.kinds.find { " ${it.label.lowercase()} " in line }
            val part = kind?.let(budget::part)
            if (part != null && part.plan > 0 && Regex(" (?:left|budget|can i (?:still )?spend|should i spend) ").containsMatchIn(line) && AFFORD_SUM.find(line) == null)
                return (if (part.left >= 0) "${f(part.left)} left for ${part.kind.label.lowercase()} this month, of ${f(part.plan)}" else "${part.kind.label} is ${f(-part.left)} over this month's ${f(part.plan)}")
            if (" budget " in line) return "${budget.verdict}. ${f(maxOf(budget.left, 0))} left this month, ${f(budget.aDay)} a day"
        }
        if (AFFORD.containsMatchIn(line)) return afford(Regex("\\d[\\d.,]*").find(text)?.value?.trimEnd('.', ',')?.let(money::parse))
        if (pot != null) return "${f(summary.held[pot.id] ?: 0)} left in ${pot.name}"

        // ---- who owes whom
        if (has("owe owes owed owing debt debts")) {
            fun side(all: List<Pair<String, Long>>) = all.sumOf { it.second }.let { sum -> if (all.size == 1) "" else "${f(sum)} in all: " } + all.joinToString(", ") { "${it.first} ${f(it.second)}" }
            val mine = Regex(" i (?:still |already )?owe | do i (?:still )?owe| i owed | my debts? | (?:am )?i in debt ").containsMatchIn(line)
            if (person != null) {
                val owes = summary.owed.find { it.first.equals(person, true) }?.second ?: 0; val owe = summary.owes.find { it.first.equals(person, true) }?.second ?: 0
                return if (owe > 0 && (mine || owes == 0L)) "You owe $person ${f(owe)}" else if (owes > 0) "$person owes you ${f(owes)}" else if (mine) "You don't owe $person anything" else "$person doesn't owe you anything"
            }
            if (mine) return if (summary.owes.isEmpty()) "You don't owe anybody anything" else if (summary.owes.size == 1) "You owe ${side(summary.owes)}" else "You owe ${side(summary.owes)}"
            if (summary.owed.isEmpty()) return "Nobody owes you anything"
            summary.owed.singleOrNull()?.let { return "${it.first} owes you ${f(it.second)}" }
            return "${f(summary.owed.sumOf { it.second })} in all: " + summary.owed.joinToString(", ") { "${it.first} ${f(it.second)}" }
        }

        // ---- what is coming
        val bill = bills.filter { b -> " ${b.name.lowercase()} " in line || Parser.keyOf(b.name).let { it.isNotEmpty() && " $it " in line } }.maxByOrNull { it.name.length }
        if (DUE.containsMatchIn(line)) {
            if (bill != null) return "${bill.name}, ${f(bill.amount)}, is due ${said(bill.next)}"
            if (bills.isEmpty()) return "There are no monthly bills on the list yet"
            if (!has("rent internet electricity phone gym insurance") || bills.isEmpty()) return "Next: " + list(bills.sortedBy { it.next }.take(3).map { "${it.name} ${f(it.amount)} ${said(it.next).substringBefore(", ")}" })
        }

        val (period, from, to) = period(line)
        fun within(a: LocalDate, b: LocalDate) = entries.filter { day(it) in a..b }
        val inside = within(from, to)
        val named = PERIOD.containsMatchIn(line)
        val subject = line.replace(PERIOD, " ").split(" ").filter { it.isNotEmpty() && it !in SMALL && it !in ASKED && !it.equals(person, true) }.dropWhile { it == "and" }.dropLastWhile { it == "and" }.joinToString(" ")
        val spent = inside.filter { it.spending > 0 }
        val everSpent by lazy { entries.filter { it.spending > 0 } }

        // ---- what is there, now or on a day gone by
        if (HAD.containsMatchIn(line) && named && to < today) {
            val then = summary.total - entries.filter { day(it) > to }.sumOf { it.totalChange }
            return if (place != null) "You had ${f((summary.accounts[place.id] ?: 0) - entries.filter { day(it) > to }.sumOf { it.movements[place.id] ?: 0 })} in ${place.name} ${end(to)}" else "You had ${f(then)} ${end(to)}"
        }
        if ((has("left balance") || Regex(" (?:do|did) i have | have i got | i have ").containsMatchIn(line) && !has("times many often") || HOLDS.containsMatchIn(line) && !Regex(" total (?:for|on|of) ").containsMatchIn(line)) && !has("spend spent buy bought pay paid saved")) {
            if (place != null) return "${f(summary.accounts[place.id] ?: 0)} in ${place.name}"
            if (!has("where")) return "You have ${f(summary.total)}"
        }
        if (Regex(" where is (?:all )?(?:my |the )?money | where do i (?:keep|have) ").containsMatchIn(line))
            return list(book.accounts.map { it to (summary.accounts[it.id] ?: 0) }.filter { it.second != 0L }.sortedByDescending { it.second }.map { (a, sum) -> "${f(sum)} in ${a.name}" }).ifEmpty { "There is nothing anywhere yet" }

        // ---- between people
        if (person != null && Regex(" (?:pay|pays|paid|paying) .*back| repaid| repay| returned? | give .*back| gave .*back").containsMatchIn(line)) {
            val mine = Regex(" i (?:already |ever )?(?:pay|paid|repay|repaid|give|gave|return)").containsMatchIn(line)
            val all = entries.filter { it.person.equals(person, true) && it.kind == (if (mine) Kind.PAY_BACK else Kind.REPAY) && (!named || day(it) in from..to) }
            val open = (if (mine) summary.owes else summary.owed).find { it.first.equals(person, true) }?.second ?: 0
            val rest = if (open > 0) (if (mine) ". You still owe ${f(open)}" else ". ${f(open)} is still open") else ""
            return if (all.isEmpty()) (if (mine) "You haven't paid $person back anything" else "$person hasn't paid anything back") + rest
            else (if (mine) "You paid $person back " else "$person paid back ") + f(all.sumOf { it.amount }) + ", the last time ${said(day(all.maxBy { it.at }))}" + rest
        }

        // ---- when
        if (WHEN.containsMatchIn(line)) {
            val income = has("paid salary earn wages payday") && Regex(" i (?:last )?(?:get|got|was|been)(?: last)? paid | salary | payday | my wages ").containsMatchIn(line)
            val all = if (income) entries.filter { it.kind == Kind.INCOME } else if (person != null && subject.isEmpty()) entries.filter { it.person.equals(person, true) } else if (subject.isEmpty()) everSpent else about(subject, entries).let { a -> entries.filter { (it.spending > 0 || it.kind == Kind.INCOME || it.kind == Kind.LEND) && a.fits(it) } }
            val last = all.maxByOrNull { it.at } ?: return "There is nothing about ${subject.ifEmpty { "that" }} yet"
            return "${name(last).replaceFirstChar(Char::uppercase)}, ${f(if (last.spending > 0) last.spending else last.amount)}, ${said(day(last))}"
        }

        // ---- more or less than before
        if (COMPARE.containsMatchIn(line)) return compare(line, subject)

        // ---- did I?
        if (Regex("^ (?:did|have|has|was|is) ").containsMatchIn(line) && subject.isNotEmpty() && !has("much many")) {
            val a = about(subject, entries)
            val yes = inside.filter { (it.spending > 0 || it.kind == Kind.INCOME) && a.fits(it) }.maxByOrNull { it.at }
            if (yes != null) return "Yes, ${f(if (yes.spending > 0) yes.spending else yes.amount)} ${said(day(yes))}"
            val before = entries.filter { (it.spending > 0 || it.kind == Kind.INCOME) && a.fits(it) }.maxByOrNull { it.at }
            return if (before == null) "No, there is nothing about ${a.what} yet" else "Not $period. The last time was ${said(day(before))}"
        }

        // ---- what came in, and what was put aside
        if (has("save saved saving") && place?.type != AccountType.SAVINGS || SAVED.containsMatchIn(line)) {
            val shelves = book.accounts.filter { it.type == AccountType.SAVINGS }.map { it.id }.toSet()
            val put = inside.sumOf { e -> if (e.kind == Kind.TRANSFER) shelves.sumOf { e.movements[it] ?: 0 } else 0 }
            val came = inside.filter { it.kind == Kind.INCOME }.sumOf { it.amount }; val went = spent.sumOf { it.spending }
            return (if (put > 0) "You put ${f(put)} into savings $period. " else "") + "${f(came)} came in and ${f(went)} went out" + (if (put > 0) "" else " $period") + (if (came > went) ", so ${f(came - went)} was kept" else "")
        }
        if (has("earn earned income got receive received make made") && !has("spend spent") || Regex(" (?:came|come) in ").containsMatchIn(line)) {
            // Loans coming back are not income, except old ones, and the monthly total already knows which is which.
            val all = inside.filter { it.kind == Kind.INCOME }
            val some = if (subject.isEmpty()) all else about(subject, all).let { a -> all.filter(a.fits) }.ifEmpty { all }
            return "${f(some.sumOf { it.amount })} came in $period"
        }
        if (person != null) {
            if (has("lend lent loan loaned")) return inside.filter { it.person.equals(person, true) && it.kind == Kind.LEND }.let { all -> "You lent $person ${f(all.sumOf { it.amount })} $period" + times(all.size) }
            val given = inside.filter { it.person.equals(person, ignoreCase = true) && (it.kind == Kind.LEND || it.kind == Kind.EXPENSE || it.kind == Kind.HELD_OUT) }
            return "You gave $person ${f(given.sumOf { it.amount })} $period" + times(given.size)
        }

        // ---- the biggest, the usual, the list
        val a = if (subject.isEmpty()) null else about(subject, everSpent)
        val some = if (a == null) spent else spent.filter(a.fits)
        if (MOSTLY.containsMatchIn(line) && (to.toEpochDay() - maxOf(from, today.minusYears(9)).toEpochDay() > 2 || !LISTING.containsMatchIn(line))) {
            val by = spent.groupBy { it.category ?: if (it.kind == Kind.TRANSFER) book.now(Category.BILLS) else null }.map { (k, all) -> (k?.label?.lowercase() ?: "things with no section") to all.sumOf { it.spending } }.sortedByDescending { it.second }
            return if (by.isEmpty()) "Nothing was spent $period" else "Mostly " + list(by.take(3).map { "${it.first} ${f(it.second)}" }) + " $period"
        }
        val most = has("biggest largest highest priciest") || " most expensive " in line; val least = has("cheapest smallest lowest") || " least expensive " in line
        if (most || least) {
            // One without anything about it is no answer to "what was it".
            val top = if (most) some.maxByOrNull { it.spending } else some.minWithOrNull(compareBy({ it.spending }, { -it.at }))
            return if (top == null) "Nothing was spent${a?.let { " on ${it.what}" } ?: ""} $period" else "${name(top).replaceFirstChar(Char::uppercase)}, ${f(top.spending)}, ${said(day(top))}"
        }
        if (USUAL.containsMatchIn(line)) {
            if (a != null) {
                val all = everSpent.filter(a.fits)
                if (all.isEmpty()) return "I can't find anything called ${a.what}"
                val each = all.map { it.spending }.average().toLong()
                val span = (today.toEpochDay() - all.minOf { day(it) }.toEpochDay() + 1).coerceAtLeast(1)
                if (has("month monthly") && span >= 28) return "About ${f(neat(all.sumOf { it.spending } * 30 / span))} a month on ${a.what}"
                if (has("week weekly") && span >= 14) return "About ${f(neat(all.sumOf { it.spending } * 7 / span))} a week on ${a.what}"
                return "About ${f(neat(each))} each time for ${a.what}" + times(all.size)
            }
            val start = maxOf(if (named) from else today.minusDays(29), entries.minOfOrNull { day(it) } ?: today)
            val span = (minOf(to, today).toEpochDay() - start.toEpochDay() + 1).coerceAtLeast(1)
            val sum = within(start, minOf(to, today)).sumOf { it.spending }
            return if (has("month monthly")) "About ${f(neat(sum * 30 / span))} a month" else if (has("week weekly")) "About ${f(neat(sum * 7 / span))} a week" else "About ${f(neat(sum / span))} a day" + if (named) " $period" else ", over the last $span days"
        }
        if (LISTING.containsMatchIn(line) && !has("much many")) {
            if (some.isEmpty()) return "Nothing was written down${a?.let { " about ${it.what}" } ?: ""} $period"
            val shown = some.sortedByDescending { it.spending }.take(4)
            return list(shown.map { "${name(it)} ${f(it.spending)}" } + if (some.size > 4) listOf("${some.size - 4} more") else emptyList()).replaceFirstChar(Char::uppercase) + ". ${f(some.sumOf { it.spending })} in all $period"
        }

        // ---- how much, how often
        if (a == null) return if (place != null && !named) "${f(summary.accounts[place.id] ?: 0)} in ${place.name}" else if (place != null) spent.filter { it.account == place.id }.let { all -> "${f(all.sumOf { it.spending })} from ${place.name} $period" + times(all.size) } else "You spent ${f(spent.sumOf { it.spending })} $period" + times(spent.size)
        if (!a.found && place != null) return spent.filter { it.account == place.id }.let { all -> "${f(all.sumOf { it.spending })} from ${place.name} $period" + times(all.size) }
        if (!a.found) {
            if (bill != null) return "${bill.name} is ${f(bill.amount)}, due ${said(bill.next)}"
            // "how much on drinks": never written down as such, but it is a word for a kind of spending.
            (words.categories[a.what] ?: words.categories[a.what.removeSuffix("s")])?.let { return "Nothing called ${a.what} $period" }
            return "I can't find anything called ${a.what} $period"
        }
        if (Regex(" how (?:many|often) ").containsMatchIn(line)) return if (some.isEmpty()) "Not once $period" else (when (some.size) { 1 -> "Once"; 2 -> "Twice"; else -> "${some.size} times" }) + " $period, ${f(some.sumOf { it.spending })} in all"
        return "${f(some.sumOf { it.spending })} on ${a.what} $period" + times(some.size)
    }

    /** Nobody needs cents when it's about a month. */
    private fun neat(minor: Long) = if (minor >= 10 * money.one) (minor + money.one / 2) / money.one * money.one else minor
    private fun end(d: LocalDate) = said(d).substringBefore(", ").let { if (it.startsWith("on") || it == "yesterday") "$it, at the end of the day" else it }

    /** This month against the same days of the one before, or this week, whatever is named. */
    private fun compare(line: String, subject: String): String {
        val week = " week " in line; val year = " year " in line
        val start = if (week) today.minusDays(today.dayOfWeek.value - 1L) else if (year) today.withDayOfYear(1) else today.withDayOfMonth(1)
        val before = if (week) start.minusWeeks(1) else if (year) start.minusYears(1) else start.minusMonths(1)
        val until = minOf(if (week) today.minusWeeks(1) else if (year) today.minusYears(1) else today.minusMonths(1), start.minusDays(1))
        val a = if (subject.isEmpty()) null else about(subject, entries.filter { it.spending > 0 })
        fun sum(x: LocalDate, y: LocalDate) = entries.filter { it.spending > 0 && day(it) in x..y && (a == null || a.fits(it)) }.sumOf { it.spending }
        val now = sum(start, today); val then = sum(before, until)
        val unit = if (week) "week" else if (year) "year" else "month"
        val on = a?.let { " on ${it.what}" } ?: ""
        if (entries.none { day(it) <= until }) return "There is nothing from last $unit to compare with yet. It's ${f(now)}$on so far"
        val gap = now - then
        return (if (gap == 0L) "Exactly the same" else "${f(kotlin.math.abs(gap))} ${if (gap > 0) "more" else "less"}") + "$on than by this time last $unit: ${f(now)} now, ${f(then)} then"
    }

    /** Says what would be left to live on, and leaves the deciding to them. Savings are not for spending. */
    private fun afford(price: Long?): String {
        val end = today.withDayOfMonth(today.lengthOfMonth())
        val due = bills.sumOf { b -> generateSequence(b) { it.copy(next = it.following) }.takeWhile { it.next <= end }.sumOf { it.amount } }
        val free = book.accounts.filter { it.type.spendable }.sumOf { (summary.accounts[it.id] ?: 0) - summary.theirs(it.id) } - due
        val days = end.dayOfMonth - today.dayOfMonth + 1
        val after = if (due > 0) " after your bills" else ""
        fun rest(left: Long) = "${money.format(left)} left$after for ${if (days == 1) "today" else "$days days"}" + if (days > 1) ", about ${money.format(left / days / money.one * money.one)} a day" else ""
        if (price == null) return if (free > 0) "You have ${rest(free)}" else "Nothing is left$after this month"
        val left = free - price
        // With a budget the question is not only whether it is there, but whether it fits.
        val chosen = plan?.takeIf { it.choice != null }
        if (left >= 0 && (chosen != null || budget != null && budget.ready)) {
            val after = (chosen?.monthLeft ?: budget!!.left) - price; val keep = chosen?.saveNow ?: budget?.keep ?: 0
            if (after >= 0) return "Yes, it fits. ${money.format(after)} is left in your budget after that" + if (days > 1) ", about ${money.format(after / days / money.one * money.one)} a day" else ""
            val over = minOf(-after, price)
            return "You have it, but it's ${money.format(over)} more than your budget" + if (keep > 0) ". You'd keep ${money.format((keep - over).coerceAtLeast(0))} this month instead of ${money.format(keep)}" + goals.firstOrNull { it.saved(entries, shelves) < it.amount }?.let { g -> ", and ${g.name} takes about ${(over * 30 / keep).coerceAtLeast(1).let { n -> if (n == 1L) "a day" else if (n < 14) "$n days" else "${(n + 3) / 7} weeks" }} longer" }.orEmpty() else ""
        }
        return if (left >= 0) "Yes, with ${rest(left)}" else "Not without your savings: it's ${money.format(-left)} more than you have$after"
    }

    private val shelves: Set<Long> = book.accounts.filter { it.type == AccountType.SAVINGS }.map { it.id }.toSet()

    private fun times(count: Int) = when (count) { 0 -> ""; 1 -> ", once"; 2 -> ", twice"; else -> ", $count times" }

    private fun period(line: String) = period(line, today)

    companion object {
        /** Said in other words, or shorter. */
        private val SPOKEN = listOf(
            Regex(" (?:hey|hi|ok|okay|so|and|um|please|pls|capful|tell me|can you tell me|could you tell me|do you know|i wonder|remind me|let me know) (?=.*(?:how|what|who|when|where|did|am i|which|show))") to " ",
            Regex(" hows ") to " how is ", Regex(" (?:whats|what is|wats) ") to " what is ", Regex(" whos ") to " who is ", Regex(" (?:whens|when is) ") to " when is ", Regex(" (?:wheres|where is) ") to " where is ",
            Regex(" (?:havent|didnt) ") to " did ", Regex(" ive ") to " i have ", Regex(" im ") to " i am ", Regex(" how mch | how muc | hw much | hm much ") to " how much ", Regex(" (?:atm|right now|now|at the moment|currently|altogether|exactly|again|actually|roughly|approximately|lately|recently) ") to " ",
            Regex(" (?:til|till|until) now ") to " so far ", Regex(" past (?=week|month|year)") to " last ", Regex(" previous ") to " last ", Regex(" the other day ") to " last 7 days ",
        )
        private val ASKING = Regex("^ (how much|how many|how often|what did|what do|who owes|what is|when did) |^ ?(can|could|should) i (afford|spend|buy)|how much can i spend|afford")
        /** These begin a question too, unless a sum comes with them. */
        private val LOOSELY = Regex("^ (?:how|who|when|where|which|what|did i|did \\p{L}+ (?:pay|give|return)|have i|am i|do i|does|has \\p{L}+ paid|show me|list|is my|are my|total|my balance|balance) ")
        private val AFFORD_SUM = Regex("\\d")
        private val AFFORD = Regex(" (can|could|should) i (afford|spend|buy)|how much can i spend|how much should i spend|afford|safe to spend")
        private val DUE = Regex(" due | (?:next|upcoming|coming) (?:bills?|payments?) | bills? .*(?:coming|left|next|this month|this week) | what (?:bills?|do i (?:still )?have to pay)| when (?:do|must|should) i (?:have to )?pay | when is (?:the |my )?\\p{L}+(?: bill)? $")
        private val WHEN = Regex("^ when | last time | how long (?:ago|since) | when did | when was ")
        private val HAD = Regex(" (?:did i have|i had|was in|was there|was my balance|had i|have i had) ")
        private val HOLDS = Regex(" how much (?:money |cash )?(?:is|do i have|i have|have i got|is there) (?:\\p{L}+ )?(?:in|on|at|left)| how much (?:cash|money) (?:is there |do i |have i |i )| am i (?:rich|broke|poor)| total | how is (?:my )?(?:money|cash|bank)| what is (?:in |on )?(?:my |the )?(?:cash|bank|wallet|savings|account|balance|purse|pocket)")
        private val COMPARE = Regex(" (?:more|less|higher|lower) .*than | compared? | versus | vs | am i (?:spending|using|paying) (?:more|less|too much)| spending (?:more|less|too much) | more or less ")
        private val SAVED = Regex(" (?:did|have) i (?:save|put aside|put away|keep|kept|saved) ")
        private val MOSTLY = Regex(" where (?:did|does|has|is) .*(?:money|it|cash|salary|pay|all) .*?(?:go|gone|going|went) | what (?:do|did|am|have) i (?:mostly |mainly |usually )?spend(?:ing)? (?:the |my )?(?:most|money|it)| (?:spend|spent|spending) (?:the )?most | most (?:of )?(?:my )?(?:money|spending) | top (?:sections?|categories|spending) | break ?down | summary | how did i do | how am i doing ")
        private val USUAL = Regex(" usual| normal| average | on average | typical| (?:a|per|each|every) (?:day|week|month) | daily | weekly | monthly ")
        private val LISTING = Regex(" what (?:did|have|all did|things did) i | show | list | what was | what were | which things | what else ")
        /** What else a section is called. */
        private val ALSO = mapOf(
            "transport" to Category.TRANSPORT, "transportation" to Category.TRANSPORT, "getting around" to Category.TRANSPORT, "travelling" to Category.TRANSPORT, "commuting" to Category.TRANSPORT, "eating" to Category.FOOD, "eating out" to Category.FOOD, "meals" to Category.FOOD,
            "eat" to Category.FOOD, "going out" to Category.FUN, "entertainment" to Category.FUN, "medical" to Category.HEALTH, "gifts" to Category.GIVING, "charity" to Category.GIVING, "utilities" to Category.BILLS, "subscriptions" to Category.BILLS, "shops" to Category.SHOPPING,
        )
        /** What the owner may call a place, when there is only one of its kind. */
        private val CALLED = mapOf(
            AccountType.CASH to Regex(" (?:cash|wallet|pocket|purse) "), AccountType.BANK to Regex(" (?:bank|account|debit card|bank account) "), AccountType.SAVINGS to Regex(" (?:savings|saving account|saved up) "), AccountType.CREDIT to Regex(" credit card | visa | mastercard "),
        )
        private const val MONTHS = "january|february|march|april|may|june|july|august|september|october|november|december"
        private val DATE = Regex(" (?:(\\d{1,2})(?:st|nd|rd|th)? (?:of )?($MONTHS)|($MONTHS) (\\d{1,2})(?:st|nd|rd|th)?) ")
        private const val DAYS = "monday|tuesday|wednesday|thursday|friday|saturday|sunday"
        private val PERIOD = Regex(
            " (?:in |on |for |during |over |since |from )?(?:the )?(?:(?:$MONTHS) \\d{1,2}(?:st|nd|rd|th)?|\\d{1,2}(?:st|nd|rd|th)? (?:of )?(?:$MONTHS)|(?:last|past) (?:\\d{1,3}|two|three|four|six) (?:days|weeks|months)|today|tonight|this morning|yesterday|last night|this weekend|last weekend|this week|last week|this month|last month|this year|last year|ever|all time|in total|so far|" +
                "\\d{1,2} days ago|(?:last |this )?(?:$DAYS)|(?:$MONTHS)(?: 20\\d\\d)?)(?= )",
        )
        private val KNOWN = "how much many often what when who whom whose which where why did does have has had spend spent spending pay paid buy bought owe owes owed usually average biggest largest cheapest smallest week month year today yesterday last this left afford save saved earn earned total balance more less than".split(" ").toSet()
        private val SMALL = ("how much many often what whats is did do does i my me the a an on for in at of to from with have has was were it money total " +
            "spend spent spending pay paid buy bought cost all times cap caps give gave given go went").split(" ").toSet()
        /** More words that only make the question. */
        private val ASKED = ("when who whom which where show list am are be been being so far still already ever just really even any anything some something thing things stuff purchase purchases expense expenses payment payments entry entries time last first ago long since that " +
            "biggest largest highest priciest cheapest smallest lowest most least expensive usual usually normal normally average averages typical typically per each every day days week weeks month months monthly weekly daily year than more less compared compare versus vs about " +
            "lately get got make made earn earned receive received income save saved put aside away keep kept lend lent loan loaned back bills? due next upcoming coming left you your there out using too same or not no there tell see want know can could should would will price prices").split(" ").toSet()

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
            Regex(" (?:last|past) (\\d{1,3}|two|three|four|six) (days|weeks|months) ").find(line)?.let {
                val n = (it.groupValues[1].toLongOrNull() ?: mapOf("two" to 2L, "three" to 3L, "four" to 4L, "six" to 6L).getValue(it.groupValues[1])).coerceAtLeast(1)
                val unit = it.groupValues[2]
                return Triple("in the last $n $unit", when (unit) { "days" -> today.minusDays(n - 1); "weeks" -> today.minusWeeks(n).plusDays(1); else -> today.minusMonths(n).plusDays(1) }, today)
            }
            Regex(" (\\d{1,2}) days ago ").find(line)?.let { val d = today.minusDays(it.groupValues[1].toLong()); return Triple("${it.groupValues[1]} days ago", d, d) }
            DayOfWeek.entries.find { " ${it.name.lowercase()} " in line }?.let { d ->
                val name = d.name.lowercase().replaceFirstChar(Char::uppercase)
                val on = generateSequence(today) { it.minusDays(1) }.first { it.dayOfWeek == d }
                return if (" since " in line) Triple("since $name", on, today) else Triple("on $name", on, on)
            }
            DATE.find(line)?.let { m ->
                val (d, a, b, e) = m.destructured
                val which = Month.valueOf((a + b).uppercase())
                val on = runCatching { LocalDate.of(today.year, which, (d + e).toInt()) }.getOrNull()?.let { if (it > today) it.minusYears(1) else it } ?: return@let
                val name = "${on.dayOfMonth} ${which.name.lowercase().replaceFirstChar(Char::uppercase)}"
                return if (" since " in line) Triple("since $name", on, today) else Triple("on $name", on, on)
            }
            Month.entries.find { " ${it.name.lowercase()} " in line && (it != Month.MAY || " in may " in line) }?.let {
                val year = Regex(" ${it.name.lowercase()} (20\\d\\d) ").find(line)?.groupValues?.get(1)?.toInt()
                val start = today.withDayOfMonth(1).withMonth(it.value).let { d -> if (year != null) d.withYear(year) else if (d > today) d.minusYears(1) else d }
                val name = it.name.lowercase().replaceFirstChar(Char::uppercase) + (year?.let { y -> " $y" } ?: "")
                return if (" since " in line) Triple("since $name", start, today) else Triple("in $name", start, start.plusMonths(1).minusDays(1))
            }
            return when {
                " today " in line || " tonight " in line || " this morning " in line -> Triple("today", today, today)
                " last night " in line -> Triple("yesterday", today.minusDays(1), today.minusDays(1))
                " this weekend " in line -> Triple("this weekend", monday.plusDays(5), monday.plusDays(6))
                " last weekend " in line || " the weekend " in line -> monday.minusDays(2).let { sat -> Triple("last weekend", sat, sat.plusDays(1)) }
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
