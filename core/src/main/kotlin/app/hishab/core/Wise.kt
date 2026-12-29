package app.hishab.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Something the owner asked to remember. */
data class Memo(val text: String, val day: LocalDate) {
    companion object {
        fun read(text: String?): List<Memo> = text.orEmpty().lines().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 && it[1].isNotBlank() }?.let { p -> p[0].toLongOrNull()?.let { Memo(p[1], LocalDate.ofEpochDay(it)) } } }
        fun write(all: List<Memo>) = all.takeLast(200).joinToString("\n") { "${it.day.toEpochDay()}\t${it.text.replace(Regex("\\s+"), " ")}" }
    }
}

/**
 * Advice about the days to come, orders, and things to remember. [Wants] says what kind of sentence it is, and the answer is worked out
 * here from what is written down, never made up. When it isn't sure what somebody means it says nothing, and the rest of the app goes on.
 */
class Wise(
    private val book: Book, private val entries: List<Entry>, private val summary: Summary, private val today: LocalDate, private val zone: ZoneId, private val bills: List<Bill>,
    private val ahead: Ahead, private val budget: Budget, private val goals: List<Goal> = emptyList(), private val memos: List<Memo> = emptyList(), private val plan: Plan? = null,
) {
    sealed interface Act {
        data class Say(val line: String) : Act
        /** To write down, with a word about it. */
        data class Save(val entries: List<Entry>, val line: String?) : Act
        /** What is really in a place. */
        data class Count(val account: Long, val amount: Long, val line: String) : Act
        /** Something that has to be known first. Each answer is a sentence of its own. */
        data class Ask(val question: String, val answers: List<Pair<String, String>>) : Act
        data class Remember(val memo: Memo) : Act
        data class Forget(val memos: List<Memo>) : Act
    }

    private val money = book.money
    private fun f(minor: Long) = (if (minor < 0) "-" else "") + kotlin.math.abs(minor).let { money.format(if (it >= 10 * money.one) (it + money.one / 2) / money.one * money.one else it) }
    private fun day(e: Entry): LocalDate = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
    private fun title(s: String) = s.lowercase().replaceFirstChar(Char::uppercase)
    private fun said(d: LocalDate): String = when (val n = d.toEpochDay() - today.toEpochDay()) {
        0L -> "today"; 1L -> "tomorrow"; in 2..6 -> "on ${title(d.dayOfWeek.name)}"; else -> "on ${d.dayOfMonth} ${title(d.month.name)}" + if (d.year != today.year && n > 200) " ${d.year}" else ""
    }
    private fun days(n: Long) = if (n == 1L) "1 day" else "$n days"
    private fun list(all: List<String>) = if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + " and " + all.last()

    /** Until payday, or for a month when nobody knows when that is. */
    private val span = if (ahead.payday != null) "until payday" else "for the next ${ahead.nights} days"
    private fun due(until: LocalDate) = bills.sumOf { b -> generateSequence(b) { it.copy(next = it.following) }.dropWhile { it.next <= today }.takeWhile { it.next <= until }.sumOf { it.amount } }
    private val first = entries.minOfOrNull(::day) ?: today
    /** What a day costs without bills. In the first week it is what there is to go by. */
    private val usual: Long = ahead.everyday.takeIf { it > 0 } ?: 0

    // ---- finding things in a sentence

    private class Sum(val amount: Long, val at: IntRange)

    /** The sums in it, without the numbers of days and dates. */
    private fun sums(line: String): List<Sum> = AMOUNT.findAll(line).mapNotNull { m -> money.parse(m.groupValues[1].trimEnd('.', ','))?.takeIf { it > 0 }?.let { Sum(it, m.range) } }.toList()

    /** The day it is about: "by friday", "at the end of the week", "on the 30th", "in two weeks". */
    private fun until(line: String): LocalDate? {
        val sunday = today.plusDays((7 - today.dayOfWeek.value).toLong())
        if (Regex("\\b(?:payday|pay day|salary|get paid|paycheck)\\b").containsMatchIn(line)) return ahead.payday?.minusDays(1)
        if (Regex("\\bend of (?:the |this )?week|this week(?:end)?\\b|\\bthe week(?:end)?\\b|\\bweek ends?\\b").containsMatchIn(line)) return sunday
        if (Regex("\\bend of (?:the )?next week|\\bnext weekend\\b").containsMatchIn(line)) return sunday.plusWeeks(1)
        if (Regex("\\bend of (?:the )?next month\\b").containsMatchIn(line)) return today.plusMonths(1).let { it.withDayOfMonth(it.lengthOfMonth()) }
        if (Regex("\\b(?:end of (?:the |this )?month|month ?'?s? end|month ends?|month is over|this month)\\b").containsMatchIn(line)) return today.withDayOfMonth(today.lengthOfMonth())
        if (Regex("\\bend of (?:the |this )?year|year end\\b").containsMatchIn(line)) return LocalDate.of(today.year, 12, 31)
        for (m in WHEN.findAll(line)) Later.read(m.value.trim(), today)?.let { return if (Regex("\\b(?:by|until|till) \\p{L}+$").containsMatchIn(line.substring(0, m.range.last + 1)) && it.dayOfMonth == 1 && m.value.trim().lowercase() in MONTHS) it.minusDays(1).let { d -> if (d < today) it else d } else it }
        return null
    }

    private class Topic(val name: String, val fits: (Entry) -> Boolean, val bill: Bill?)

    /** What it is about: a bill, a section or a thing that was written down before. */
    private fun topic(line: String): Topic? {
        fun has(w: String) = w.length > 2 && Regex("\\b${Regex.escape(w.lowercase())}(?:s|es)?\\b").containsMatchIn(line)
        val bill = bills.filter { has(it.name) }.maxByOrNull { it.name.length }
        if (bill != null) return Topic(bill.name, { Parser.keyOf(it.note) == Parser.keyOf(bill.name) }, bill)
        val keys = entries.filter { it.spending > 0 && it.note.isNotBlank() }.map { Parser.keyOf(it.note) }.distinct().filter { k -> has(k) || k.endsWith("s") && has(k.dropLast(1)) }.maxByOrNull { it.length }
        if (keys != null) return Topic(keys, { e -> Parser.keyOf(e.note).let { it == keys || " $keys " in " $it " } }, null)
        val kind = book.kinds.firstOrNull { it != Category.OTHER && has(it.label) } ?: KINDS.entries.firstOrNull { it.key.containsMatchIn(line) }?.value?.let(book::now)
        return kind?.let { k -> Topic(k.label.lowercase(), { it.category == k }, null) }
    }

    private fun place(line: String): Account? = book.accounts.filter { Regex("\\b${Regex.escape(it.name.lowercase())}\\b").containsMatchIn(line) }.maxByOrNull { it.name.length }
        ?: CALLED.entries.firstOrNull { it.key.containsMatchIn(line) }?.value?.let { type -> book.accounts.filter { it.type == type }.singleOrNull() }
    private fun has(a: Account) = summary.accounts[a.id] ?: 0

    // ---- what is heard

    fun hear(text: String): Act? {
        if (text.isBlank() || text.length > 200) return null
        // "Can you add 15 for a taxi" is only polite.
        val polite = Regex("^(?:can|could|would|will) you (?:please )?(?:add|write|put|note|log|record|save|enter)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text.trim()); if (polite) return null
        val line = text.lowercase().replace('’', '\'').trim().trimEnd('?', '!', '.', ' ')
        memory(text.trim(), line)?.let { return it }
        order(line)?.let { return it }
        val asked = text.trim().endsWith("?") || ASKS.containsMatchIn(line)
        special(line, asked)?.let { return Act.Say(it) }
        val want = Wants.of(text) ?: return null
        val kind = if (AFFORD.containsMatchIn(line) && want.kind in setOf(Wants.ENTRY, "past", "have", "people_q")) "afford" else want.kind
        if (kind == Wants.ENTRY || want.sure < (if (asked) 0.42 else 0.72) || !asked && sums(line).isNotEmpty() && want.sure < 0.9) return null
        // Meaning alone is a guess. The words have to be there too, and what is over is answered from what was written down.
        val over = PAST.containsMatchIn(line)
        if (over && kind !in setOf("day", "share", "people_q", "lost") || MUST[kind]?.containsMatchIn(line.replace(EACH, " ")) == false) return null
        return when (kind) {
            "afford" -> afford(line); "target" -> target(line) ?: afford(line); "after" -> after(line); "pace" -> pace(line); "last" -> last(); "future" -> future(line)
            "payday_q" -> payday(); "bills_q" -> coming(line); "subs" -> fixed(line); "saved" -> saved(line); "cut" -> cut(line) ?: advice(); "advice" -> advice(); "state" -> state()
            "reach" -> reach(line); "worth" -> worth(line); "day" -> dear(line); "share" -> share(line); "people_q" -> people(line); "lost" -> lost(line)
            else -> null
        }?.let { if (it is String) Act.Say(it) else it as Act }
    }

    /** A question that nothing could answer, and that must not be written down as if it had happened. */
    fun onlyAsks(text: String): Boolean = Regex("(?:, |^i (?:want|need|have|would|'d).*)\\b(?:how much|how many|how long|what do i|can i|should i|is that)\\b|^(?:is it|is \\d|if i|what if|what happens|how long|how many|how much|would|should i|could i|may i|can i|can we|will (?:i|my|it)|am i|do i|does it|when (?:can|will|do) i|suppose|say i)\\b").containsMatchIn(text.lowercase().trim()) && Wants.of(text)?.let { it.kind != Wants.ENTRY && it.sure > 0.35 } == true && !Regex("\\b(?:write|note|add) ").containsMatchIn(text.lowercase())

    /** Said in one way only, so there is nothing to weigh. */
    private fun special(line: String, asked: Boolean): String? {
        // "How much can I spend today and still have 100 left?" The number is what is to stay, not what is spent.
        if (plan != null && MAY.containsMatchIn(line)) STILL.find(line)?.let { m -> sums(m.value).maxByOrNull { it.amount }?.let { return still(it.amount, plan) } }
        if (chosen != null && ABOUT.containsMatchIn(line) && sums(line).isEmpty()) return state()
        if (plan != null && ENDS.containsMatchIn(line) && !MAY.containsMatchIn(line) && sums(line).isEmpty()) return ends(plan)
        if (asked) Regex("\\b(?:more|less)\\b.*?\\bon (.+?) than (?:on |for )?(?!last\\b|this\\b|before\\b|usual|normal|i did)(.+)").find(line)?.let { m ->
            val (a, b) = topic(m.groupValues[1]) to topic(m.groupValues[2]); if (a == null || b == null) return@let
            val from = today.withDayOfMonth(1); fun sum(t: Topic) = entries.filter { it.spending > 0 && day(it) >= from && t.fits(it) }.sumOf { it.spending }
            val (x, y) = sum(a) to sum(b); return "${f(kotlin.math.abs(x - y))} ${if (x >= y) "more" else "less"} on ${a.name.lowercase()} this month: ${f(x)}, and ${f(y)} on ${b.name.lowercase()}."
        }
        if (Regex("\\b(?:getting|got|become|becoming|gone) (?:more |less )?(?:expensive|cheaper|up|pricier|dearer)\\b").containsMatchIn(line)) topic(line)?.let { t ->
            val all = entries.filter { it.spending > 0 && t.fits(it) }.sortedBy { it.at }; if (all.size < 4) return "Too few to tell: ${if (all.isEmpty()) "there is no ${t.name.lowercase()} yet" else "only ${all.size} so far"}."
            val half = all.size / 2; val (a, b) = all.take(half).map { it.spending }.average() to all.drop(half).map { it.spending }.average(); val p = ((b - a) * 100 / a).toLong()
            fun c(x: Double) = money.format(x.toLong())
            return if (p in -4..4) "No, about the same: ${c(b)} each time." else "${if (p > 0) "Yes" else "No, cheaper"}: about ${c(b)} each time now, and ${c(a)} before. That's ${kotlin.math.abs(p)}% ${if (p > 0) "more" else "less"}."
        }
        if (Regex("\\b(?:should|may|can) i (?:spend|use) (?:on|for)\\b|\\bgood (?:budget|limit) for\\b").containsMatchIn(line) && sums(line).isEmpty()) topic(line)?.let { t ->
            val kind = book.kinds.find { it.label.equals(t.name, true) } ?: return@let; val p = budget.part(kind) ?: return@let
            return if (p.usual <= 0) null else "You usually spend ${f(p.usual)} a month on ${t.name}. ${f(p.plan)} is a good limit, and ${f(p.spent)} is spent this month." + if (budget.keep == null) " Say “limit ${t.name} to ${money.plain(p.plan)}” and I watch it." else ""
        }
        if (Regex("\\b(?:everyone|everybody|people)\\b.*\\bpa(?:y|id)\\b.*\\bback\\b").containsMatchIn(line) && !Regex("\\bif\\b|\\bwould\\b").containsMatchIn(line)) return people(line.replace("pay ", "paid "))
        Regex("(?:i'm|i am|we're|we are) (?:saving|saving up|putting money aside) for (?:a |an |my |our |the )?([\\p{L} ]{3,30})").matchEntire(line)?.let { m -> return "Nice. How much do you need? Say “save 1000 for ${m.groupValues[1].trim()} by June” and I keep track of it." }
        Regex("(?:my |the )?([\\p{L} ]{3,20}?)(?: bill)? is due (?:on |every month on )?(?:the )?(\\d{1,2}(?:st|nd|rd|th)?)(?: of (?:the|every|each) month)?").matchEntire(line)?.let { m ->
            val name = m.groupValues[1].trim(); val b = bills.find { it.name.equals(name, true) }
            return if (b != null && b.day == m.groupValues[2].filter(Char::isDigit).toInt()) "Yes, ${b.name} is on the list for that day." else "Say “${name} is ${b?.let { money.plain(it.amount) } ?: "600"} a month on the ${m.groupValues[2]}” and it writes itself down."
        }
        return null
    }

    // ---- the days to come

    private fun left(a: Long, until: LocalDate): String { val n = (until.toEpochDay() - today.toEpochDay()).coerceAtLeast(1); return "${f(a)} for ${days(n)}, about ${f((a / n).coerceAtLeast(0))} a day" }
    private val free = ahead.spendable - ahead.due
    private val after = if (ahead.due > 0) " after your bills" else ""

    private fun afford(line: String): String? {
        val price = sums(line).maxByOrNull { it.amount }?.amount ?: return if (Regex("\\b(?:rent|bills?)\\b").containsMatchIn(line)) coming(line) else null
        val rest = free - price; val a = rest / maxOf(ahead.nights, 7)
        if (rest < 0) return if (ahead.spendable - price >= 0) "Better not. You have it, but ${f(ahead.due)} of bills are coming, and then you'd be ${f(-rest)} short." else "No, that's ${f(price - ahead.spendable)} more than you have without your savings."
        chosen?.takeIf { it.monthLeft < price }?.let { p -> val over = minOf(price - p.monthLeft, price); return "You have it, but it's ${f(over)} more than your plan for this month." + if (p.saveNow > 0) " You'd save ${f((p.saveNow - over).coerceAtLeast(0))} instead of ${f(p.saveNow)}." else "" }
        val then = "That leaves ${f(rest)}$after"
        val pay = ahead.payday?.let { ", and payday is ${said(it)}" }.orEmpty()
        // A big thing is measured against what stays over in a month.
        val big = keeps?.takeIf { it > 0 && price > it }?.let { " It's about ${"%.1f".format(Locale.US, price.toDouble() / it).removeSuffix(".0")} months of what you keep." }.orEmpty()
        return if (usual == 0L) "Yes. $then$pay.$big" else if (a >= usual * 3 / 2) "Yes. $then$pay.$big"
        else if (a >= usual) "Yes, but not much more. $then, about ${f(a)} a day, and you usually spend ${f(usual)}.$big" else "You can, but it gets tight. $then, about ${f(a)} a day $span, and you usually spend ${f(usual)}."
    }

    /** "Spend 200 and still have 1,000 on Sunday": what is there then, living as usual, with the bills paid. */
    private fun target(line: String): String? {
        val all = sums(line).ifEmpty { return null }; val by = until(line) ?: ahead.until.minusDays(1)
        val keep = all.maxByOrNull { s -> KEEPS.count { r -> r.findAll(line).any { m -> m.range.first <= s.at.first && s.at.last <= m.range.last } } * 10 + (if (all.size > 1) 0 else 1) }!!
        val price = all.filter { it !== keep }.maxByOrNull { it.amount }?.amount ?: 0
        val n = (by.toEpochDay() - today.toEpochDay()).coerceAtLeast(0); val then = ahead.spendable - due(by) - usual * n; val gap = then - price - keep.amount
        val living = if (usual > 0) "living as usual" else "if you buy nothing else"
        val say = said(by)
        if (price > 0) return if (gap >= 0) "Yes. ${title(living)} you'd have about ${f(then - price)} $say, and you want ${f(keep.amount)}." else if (then - keep.amount > 0) "Not all of it. $say".let { "Not all of it: ${f(then - keep.amount)} is the most, or you'd have less than ${f(keep.amount)} $say." }
            else "No. Even without it you'd have about ${f(then)} $say, $living, and you want ${f(keep.amount)}."
        val room = ahead.spendable - due(by) - keep.amount
        return if (room <= 0) "That won't work out: ${f(ahead.spendable - due(by))} is all there is until then$after." else "At most ${f(room)} until then." + if (usual > 0) (if (room / maxOf(n, 1) >= usual) " You usually spend about ${f(usual * n)} in that time, so that works." else " You usually spend about ${f(usual * n)} in that time, so take it easy.") else ""
    }

    private fun after(line: String): String? {
        val bill = bills.filter { Regex("\\b${Regex.escape(it.name.lowercase())}\\b").containsMatchIn(line) }.maxByOrNull { it.name.length }
        val price = sums(line).maxByOrNull { it.amount }?.amount ?: bill?.amount ?: return null
        val rest = ahead.spendable - price; val saved = summary.total - ahead.spendable
        if (rest < 0) return "You'd be ${f(-rest)} short without touching your savings."
        val dueThen = ahead.due - if (bill != null && sums(line).isEmpty()) minOf(bill.amount, ahead.due) else 0
        return "You'd have ${f(rest)} left" + (if (saved > 0) ", and ${f(saved)} in savings" else "") + "." + if (rest - dueThen > 0) " ${if (dueThen > 0) "${f(rest - dueThen)} of it is free after the ${if (dueThen < ahead.due) "other " else ""}bills" else "All of it is free"}" + (ahead.payday?.let { ", and payday is ${said(it)}." } ?: ".") else " But ${f(dueThen)} of bills are still coming."
    }

    /** Only when something was chosen. */
    private val chosen = plan?.takeIf { it.choice != null }

    private fun still(keep: Long, now: Plan): String {
        val p = now.having(Plan.Choice(save = keep)); val s = if (p.spentToday > 0) " You spent ${f(p.spentToday)} today already." else ""
        if (p.short > 0) return "That doesn't work: after your bills there is ${f(p.rest)}, so ${f(keep)} can't stay over."
        if (p.day <= 0) return "Nothing more this month if ${f(keep)} has to stay over."
        return if (p.left > 0) "${f(p.left)} today, and about ${f(p.day)} on the other days. Then ${f(keep)} stays over this month.$s" else "Nothing more today. ${f(p.day)} a day works if ${f(keep)} is to stay over.$s"
    }

    /** Going on like this, on the last day of the month. */
    private fun ends(p: Plan): String {
        val end = p.atEnd ?: return "I need a week of what you spend to say that. ${if (ahead.learned > 0) "${ahead.learned} of 7 days are there." else "It starts with the first thing you write down."}"
        val why = listOfNotNull((p.ordinary ?: 0).takeIf { it > 0 }?.let { "${f(it)} for ordinary days" }, p.billsToCome.takeIf { it > 0 }?.let { "${f(it)} for bills" }).joinToString(" and "); val pay = if (p.pay > 0) ", and ${f(p.pay)} of pay comes in" else ""
        return (if (end >= 0) "About ${f(end)} on ${said(p.end).removePrefix("on ")}, going on like this" + (if (p.putAway in 1..end) ", ${f(p.putAway)} of it in savings." else ".") else "Going on like this it runs out before the month is over.") + " You have ${f(summary.total)} now" + (if (why.isEmpty()) "" else ", $why go out") + "$pay." +
            (if (p.choice != null && p.comes != null) " ${p.verdict}." else "")
    }

    private fun pace(line: String): String {
        chosen?.takeIf { sums(line).isEmpty() && !Regex("week|month").containsMatchIn(line) }?.let { p ->
            val done = if (p.spentToday > 0) " You spent ${f(p.spentToday)} of ${f(p.day)} already." else ""
            return if (p.left > 0) "${f(p.left)} today" + (if (p.save > 0) ", and you still save ${f(p.save)} a month." else ".") + done else if (p.day > 0) "Today's ${f(p.day)} is used up" + (if (p.left < 0) ", and ${f(-p.left)} more. The next days get a little less." else ".") else "Nothing is left to spend this month if you want to stay with your plan."
        }
        val most = chosen?.day ?: ahead.aDay
        val said = sums(line).maxByOrNull { it.amount }?.amount
        val basis = if (ahead.by == Ahead.By.INCOME) "with what comes in, after your bills" else "$span$after"
        if (said != null) return if (most <= 0) "Right now nothing is left to spend$after." else if (said <= most) "That's fine. Up to ${f(most)} a day works $basis" + (if (said < most) ", so ${f((most - said) * 30)} a month stays over." else ".")
            else "That's too much: ${f(most)} a day is what works $basis. " + (keeps?.let { "At ${f(said)} a day you'd use up ${f((said - most) * 30)} a month of what you have." } ?: "At ${f(said)} it's gone in ${days((free / said).coerceAtLeast(0))}.")
        if (most <= 0) return "Nothing is left to spend$after $span."
        if (Regex("week").containsMatchIn(line)) { val n = 8L - today.dayOfWeek.value; return "About ${f(most * n)} until Sunday. That's ${f(most)} a day" + (if (usual > 0) ", and you usually spend ${f(usual)}." else ".") }
        return "About ${f(most)} a day $basis." + if (usual > 0) " You usually spend ${f(usual)}." else ""
    }

    private fun last(): String {
        if (summary.total <= 0) return "There is nothing left right now."
        if (usual == 0L) return "I need a week of what you spend to say that. So far there is ${f(ahead.spendable)}, and ${f(ahead.due)} of bills are coming."
        var rest = ahead.spendable; var d = today
        while (rest >= 0 && d < today.plusYears(3)) { d = d.plusDays(1); rest -= usual + bills.sumOf { b -> generateSequence(b) { it.copy(next = it.following) }.dropWhile { it.next < d }.first().let { if (it.next == d) it.amount else 0 } } }
        val pay = ahead.payday
        if (rest >= 0) return "Years, the way you spend now."
        return if (pay != null && d >= pay) "Yes, it lasts. By payday ${said(pay)} you'd have about ${f(ahead.spendable - due(pay.minusDays(1)) - usual * (pay.toEpochDay() - today.toEpochDay() - 1))} left. Without that pay it would be gone ${said(d)}."
        else "At about ${f(usual)} a day and your bills, until ${said(d).removePrefix("on ")}, ${days(d.toEpochDay() - today.toEpochDay())} from now." + if (pay != null) " Payday is only ${said(pay)}, so go slower." else ""
    }

    private fun future(line: String): String {
        val at = until(line) ?: today.withDayOfMonth(today.lengthOfMonth()); val n = at.toEpochDay() - today.toEpochDay()
        if (n <= 0) return "You have ${f(summary.total)} today."
        val pay = ahead.payday?.takeIf { it <= at }; val comes = if (pay != null) ahead.days.flatMap { it.coming }.find { it.name == "Payday" }?.amount ?: 0 else 0
        val then = summary.total - due(at) - usual * n + comes
        val why = listOfNotNull(due(at).takeIf { it > 0 }?.let { "${f(it)} of bills" }, if (usual > 0) "about ${f(usual)} a day" else null)
        return "About ${f(then)} ${said(at)}" + (if (why.isNotEmpty()) ", after ${list(why)}" else "") + (if (comes > 0) ", and with your pay of ${f(comes)}" else if (pay != null) ", before your pay" else "") + "." + if (usual == 0L) " I'm still learning what you usually spend, so it will be less." else ""
    }

    private fun payday(): String = ahead.payday?.let { d -> title(said(d).removePrefix("on ")) + ", in ${days(d.toEpochDay() - today.toEpochDay())}. Until then you can spend about ${f(ahead.aDay)} a day." } ?: "I don't know yet. Say “I get paid on the 25th”, or “every Friday”."

    private fun coming(line: String): String {
        if (bills.isEmpty()) return "There are no bills on the list yet. Say “rent is 600 a month on the 1st”."
        val one = bills.filter { Regex("\\b${Regex.escape(it.name.lowercase())}\\b").containsMatchIn(line) }.maxByOrNull { it.name.length }
        val enough = Regex("\\b(?:enough|cover|can i pay|afford)\\b").containsMatchIn(line)
        if (one != null) {
            val before = bills.filter { it.next <= one.next }.sumOf { it.amount }; val n = (one.next.toEpochDay() - today.toEpochDay()).coerceAtLeast(0); val then = ahead.spendable - before - usual * n
            return if (!enough) "${one.name}, ${f(one.amount)}, is due ${said(one.next)}" + (if (n > 1) ", in ${days(n)}." else ".") else if (then >= 0) "Yes. ${one.name} is ${f(one.amount)} ${said(one.next)}, and after it you'd have about ${f(then)}." else "Not quite: ${one.name} is ${f(one.amount)} ${said(one.next)}, and living as usual you'd be ${f(-then)} short."
        }
        val until = until(line) ?: today.plusDays(30); val some = bills.filter { it.next <= until }.sortedBy { it.next }
        if (some.isEmpty()) return "Nothing until ${said(until).removePrefix("on ")}. The next one is ${bills.minBy { it.next }.let { "${it.name}, ${f(it.amount)}, ${said(it.next)}" }}."
        val sum = some.sumOf { it.amount }
        return list(some.take(4).map { "${it.name} ${f(it.amount)} ${said(it.next)}" }) + (if (some.size > 1) ". ${f(sum)} in all" else "") + "." + if (ahead.spendable >= sum) (if (enough) " Yes, you have enough: ${f(ahead.spendable - sum)} is left after them." else "") else " You're ${f(sum - ahead.spendable)} short for that."
    }

    private fun fixed(line: String): String {
        if (bills.isEmpty()) return "There are no monthly bills on the list yet. Say “Netflix is 15 a month”."
        val top = bills.maxBy { it.perMonth }
        if (Regex("\\b(?:most expensive|biggest|highest|costs? (?:the )?most|largest)\\b").containsMatchIn(line)) return "${top.name}, ${f(top.perMonth)} a month." + bills.filter { it != top }.maxByOrNull { it.perMonth }?.let { " Then ${it.name}, ${f(it.perMonth)}." }.orEmpty()
        val some = bills.filter { Regex("\\b${Regex.escape(it.name.lowercase())}\\b").containsMatchIn(line) }.takeIf { it.isNotEmpty() && !Regex("so on|others?|all|every").containsMatchIn(line) } ?: bills
        val sum = some.sumOf { it.perMonth }
        return "${f(sum)} a month, ${f(sum * 12)} a year: ${list(some.sortedByDescending { it.perMonth }.take(4).map { it.name + " " + f(it.perMonth) } + if (some.size > 4) listOf("${some.size - 4} more") else emptyList())}."
    }

    // ---- how it goes

    /** What came in and went out over whole weeks or months gone by, up to three months. */
    private fun rate(): Triple<Long, Long, Long>? {
        val from = maxOf(first, today.minusDays(89)); val n = today.toEpochDay() - from.toEpochDay() + 1; if (n < 7) return null
        val some = entries.filter { day(it) >= from }
        return Triple(some.filter { it.kind == Kind.INCOME }.sumOf { it.amount }, some.sumOf { it.spending }, n)
    }
    private val keeps: Long? by lazy { val income = budget.income; if (income != null && budget.ready) budget.keptNow else rate()?.takeIf { it.first > 0 && it.third >= 28 }?.let { (a, b, n) -> (a - b) * 30 / n } }

    private fun saved(line: String): String {
        val (came, went, n) = rate() ?: return "I need a week of what comes in and goes out to say that. Then ask me again."
        if (came == 0L) return "Nothing came in yet, so I can only say what goes out: about ${f(went * 7 / n)} a week."
        val month = keeps ?: ((came - went) * 30 / n); val week = month * 7 / 30
        val both = if (Regex("week").containsMatchIn(line)) "${f(kotlin.math.abs(week))} a week, ${f(kotlin.math.abs(month))} a month" else "${f(kotlin.math.abs(month))} a month, ${f(kotlin.math.abs(week))} a week"
        val put = entries.filter { day(it) >= today.minusDays(29) && it.kind == Kind.TRANSFER }.sumOf { e -> book.accounts.filter { it.type == AccountType.SAVINGS }.sumOf { e.movements[it.id] ?: 0 } }
        return if (month > 0) "You keep about $both." + (if (put > 0) " ${f(put)} of the last 30 days went into savings." else " None of it went into savings yet. Say “move ${f(neat(week)).filter { it.isDigit() || it == '.' }} to savings” after a good week.") else "Nothing right now: about $both more goes out than comes in. Ask me “where can I cut back?”."
    }
    private fun neat(m: Long): Long { val s = money.one * (if (m >= 1000 * money.one) 100 else if (m >= 100 * money.one) 10 else 5); return (m / s * s).coerceAtLeast(money.one) }

    private fun monthly(some: List<Entry>): Long { val from = maxOf(first, today.minusDays(59)); val n = (today.toEpochDay() - from.toEpochDay() + 1).coerceAtLeast(14); return some.filter { day(it) >= from }.sumOf { it.spending } * 30 / n }

    private fun cut(line: String): String? {
        val t = topic(line) ?: return null; val m = t.bill?.perMonth ?: monthly(entries.filter { it.spending > 0 && t.fits(it) })
        if (m <= 0) return null
        val half = Regex("\\b(?:half|halve|less|fewer)\\b").containsMatchIn(line); val sum = if (half) m / 2 else m
        val goal = goals.firstOrNull()?.let { g -> val need = g.amount - g.saved(entries, book.accounts.filter { it.type == AccountType.SAVINGS }.map { it.id }.toSet()); if (need > 0 && sum > 0) " That pays for ${g.name} in ${(need + sum - 1) / sum} months." else null }.orEmpty()
        return "${title(t.name)}${if (half) ", half of it," else ""} comes to about ${f(sum)} a month. Without it that's ${f(sum * 12)} more in a year.$goal"
    }

    private fun advice(): String {
        val month = entries.filter { it.kind == Kind.EXPENSE && day(it) >= today.minusDays(29) && it.spending > 0 }
        if (month.size < 5) return "Write down what you spend for a week or two. Then I can see where it goes and what could be less."
        val tips = mutableListOf<String>()
        plan?.over?.let { (o, room) -> tips += "${o.kind.label} is ${f(-o.left)} over its limit" + if (room != null) ". ${room.kind.label} has ${f(room.left)} to spare" else "" }
        if (budget.keep != null && budget.ready) budget.advice.firstOrNull()?.let { tips += "${it.title}. ${it.what}" }
        // Small things that come again and again are what nobody notices.
        month.filter { it.note.isNotBlank() && (it.category?.base ?: Category.OTHER) !in NEEDED && !Budget.flex(it.category ?: Category.OTHER).equals(0L) }.groupBy { Parser.keyOf(it.note) }.filter { it.key.isNotEmpty() && it.value.size >= 4 && it.key !in STAPLES }
            .maxByOrNull { (_, all) -> all.sumOf { it.spending } }?.let { (_, all) -> val sum = all.sumOf { it.spending }; tips += "${title(all.last().note)}: ${all.size} times in a month, ${f(sum)}. Half as often leaves you ${f(sum / 2)} a month, ${f(sum * 6)} a year" }
        month.filter { it.category != null && Budget.flex(it.category) >= 30 }.groupBy { it.category!! }.mapValues { it.value.sumOf { e -> e.spending } }.maxByOrNull { it.value }?.takeIf { it.value * 12 > month.sumOf { e -> e.spending } }?.let { (k, sum) -> tips += "${k.label} is the biggest that can wait: ${f(sum)} in 30 days" }
        bills.filter { b -> EXTRAS.containsMatchIn(b.name) || b.category?.base == Category.FUN }.takeIf { it.isNotEmpty() }?.let { some -> tips += "${list(some.map { it.name })} ${if (some.size == 1) "is" else "are"} ${f(some.sumOf { it.perMonth } * 12)} a year. Still using ${if (some.size == 1) "it" else "them all"}?" }
        if (budget.keep == null) tips += "Say “save 100 a month” or “spend at most 500 this month” and I watch it for you"
        return tips.take(2).joinToString(" ") { if (it.last() in ".?!") it else "$it." }
    }

    private fun state(): String {
        val money = if (usual == 0L) "" else if (ahead.aDay >= usual) " You can spend ${f(ahead.aDay)} a day, and you usually spend ${f(usual)}." else " It's tight: ${f(ahead.aDay)} a day is what works, and you usually spend ${f(usual)}."
        chosen?.let { p -> return "${p.verdict}." + if (p.left > 0) " ${f(p.left)} is left for today, and ${f(maxOf(p.monthLeft, 0))} this month." else if (p.next > 0) " Nothing is left for today. From tomorrow it's ${f(p.next)} a day." else " Nothing is left this month." }
        val start = today.withDayOfMonth(1); val now = entries.filter { day(it) in start..today }.sumOf { it.spending }; val then = entries.filter { day(it) in start.minusMonths(1)..minOf(today.minusMonths(1), start.minusDays(1)) }.sumOf { it.spending }
        val k = keeps
        val than = if (first <= start.minusMonths(1) && then > 0) (now - then).let { g -> if (kotlin.math.abs(g) * 20 < then) "About the same as last month so far." else if (g < 0) "Good: ${f(-g)} less than by this time last month." else "${f(g)} more than by this time last month." } else if (now > 0) "${f(now)} spent this month so far." else "Nothing spent this month yet."
        return than + (if (k == null) "" else if (k > 0) " You keep about ${f(k)} a month." else " More goes out than comes in, about ${f(-k)} a month.") + money
    }

    private fun reach(line: String): String? {
        val goal = goals.filter { Regex("\\b${Regex.escape(it.name.lowercase())}\\b").containsMatchIn(line) }.maxByOrNull { it.name.length }
        val want = sums(line).maxByOrNull { it.amount }?.amount ?: goal?.amount ?: return null
        val by = until(line)?.takeIf { it > today.plusDays(6) }; val k = budget.keep ?: keeps
        if (by != null) {
            val n = by.toEpochDay() - today.toEpochDay(); val week = (want * 7 + n - 1) / n; val month = want * 30 / n
            val each = if (Regex("\\b(?:a|per|each|every) day|daily\\b").containsMatchIn(line)) "${f((want + n - 1) / n)} a day" else if (Regex("week").containsMatchIn(line)) "${f(week)} a week" else "${f(month)} a month, or ${f(week)} a week"
            return "$each to have ${f(want)} ${said(by).replace("on 1 ", "by 1 ")}." + if (k == null) "" else if (k >= month) " You keep about ${f(k)} a month now, so that works." else if (k > 0) " Now you keep about ${f(k)} a month, so ${f(month - k)} more is needed." else " Right now more goes out than comes in, so something has to be cut first."
        }
        if (k == null || k <= 0) return if (k == null) "I don't know yet what you keep each month. At ${f(neat(want / 10))} a month it takes ten months." else "Not at this pace: more goes out than comes in. At ${f(neat(want / 10))} a month it would take ten months."
        val n = (want + k - 1) / k; val m = today.plusMonths(n)
        return "You keep about ${f(k)} a month, so ${if (n <= 1) "within a month" else "in about $n months, by ${title(m.month.name)}" + if (m.year != today.year && n > 11) " ${m.year}" else ""}." + (summary.total - ahead.spendable).takeIf { it > 0 }?.let { if (it >= want) " You already have ${f(it)} in savings, so it's there now." else " With the ${f(it)} in savings it goes faster." }.orEmpty()
    }

    // ---- looking back

    private fun worth(line: String): String {
        val owed = summary.owed.sumOf { it.second }; val owes = summary.owes.sumOf { it.second }; val saved = book.accounts.filter { it.type == AccountType.SAVINGS }.sumOf(::has)
        if (Regex("\\b(?:without|not counting|apart from|except|besides|minus)\\b.*\\bsavings?\\b").containsMatchIn(line)) return "${f(summary.total - saved)} without your savings of ${f(saved)}."
        if (owed == 0L && owes == 0L) return "${f(summary.total)}. Nobody owes you anything and you owe nobody."
        if (owes == 0L || Regex("\\b(?:everyone|everybody|people|they) (?:paid|pays|gave|gives)\\b").containsMatchIn(line)) return "${f(summary.total + owed)}: ${f(summary.total)} now, and ${f(owed)} that others owe you."
        return "${f(summary.total + owed - owes)}: ${f(summary.total)} you have" + (if (owed > 0) ", plus ${f(owed)} others owe you" else "") + ", less ${f(owes)} you owe."
    }

    private fun dear(line: String): String? {
        val some = entries.filter { it.spending > 0 && it.category?.base != Category.BILLS }.ifEmpty { return null }
        val byDay = some.groupBy(::day).mapValues { it.value.sumOf { e -> e.spending } }
        val month = today.withDayOfMonth(1)
        if (Regex("\\b(?:nothing|without spending|no spend|didn't spend|not spend)\\b").containsMatchIn(line)) { val n = (maxOf(month, first).toEpochDay()..today.toEpochDay()).count { LocalDate.ofEpochDay(it) !in byDay }; return "${if (n == 0) "None" else days(n.toLong())} this month." }
        val from = maxOf(first, today.minusDays(55)); val span = (from.toEpochDay()..today.toEpochDay()).map(LocalDate::ofEpochDay)
        fun mean(which: (DayOfWeek) -> Boolean) = span.filter { which(it.dayOfWeek) }.let { d -> if (d.isEmpty()) 0 else d.sumOf { byDay[it] ?: 0 } / d.size }
        if (Regex("weekend").containsMatchIn(line)) { val (a, b) = mean { it >= DayOfWeek.SATURDAY } to mean { it < DayOfWeek.SATURDAY }; return "${if (a > b) "Yes" else "No"}: about ${f(a)} a day at weekends and ${f(b)} on other days." }
        val named = DayOfWeek.entries.find { it.name.lowercase() in line }
        if (named != null) { val (a, b) = mean { it == named } to mean { it != named }; return "About ${f(a)} on a ${title(named.name)}, and ${f(b)} on other days." }
        val one = Regex("\\bday (?:was|this|last)|\\b(?:worst|costly|expensive) day\\b").containsMatchIn(line)
        if (one || span.size < 14) { val within = if ("last month" in line) byDay.filterKeys { it in month.minusMonths(1)..month.minusDays(1) } else byDay.filterKeys { it >= month }.ifEmpty { byDay }; val low = Regex("cheap|least|lowest").containsMatchIn(line)
            return (if (low) within.minByOrNull { it.value } else within.maxByOrNull { it.value })?.let { (d, sum) -> "${d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${d.dayOfMonth} ${title(d.month.name)}, ${f(sum)}: ${list(some.filter { day(it) == d }.sortedByDescending { it.spending }.take(3).map { it.note.ifBlank { it.category?.label ?: "something" }.lowercase() })}." } }
        val all = DayOfWeek.entries.map { d -> d to mean { it == d } }; val (top, low) = all.maxBy { it.second } to all.minBy { it.second }
        return "${title(top.first.name)}s, about ${f(top.second)} each. ${title(low.first.name)}s cost the least, about ${f(low.second)}."
    }

    private fun share(line: String): String? {
        val start = if ("last month" in line) today.withDayOfMonth(1).minusMonths(1) else today.withDayOfMonth(1); val end = if ("last month" in line) today.withDayOfMonth(1).minusDays(1) else today
        val some = entries.filter { it.spending > 0 && day(it) in start..end }; val sum = some.sumOf { it.spending }; if (sum == 0L) return null
        val pay = Regex("\\b(?:salary|income|pay|earn|wages?)\\b").containsMatchIn(line); val income = budget.income ?: entries.filter { it.kind == Kind.INCOME }.maxByOrNull { it.at }?.amount
        val t = topic(line); val whole = if (pay) income ?: return null else sum
        fun pct(x: Long) = "${(x * 100 + whole / 2) / whole}%"
        val of = if (pay) "of the ${f(whole)} that comes in" else "of what you spent this month"
        if (t != null) { val x = t.bill?.perMonth?.takeIf { pay } ?: some.filter(t.fits).sumOf { it.spending }; return "${pct(x)} $of: ${f(x)} on ${t.name.lowercase()}." }
        if (pay) return "${pct(sum)} $of: ${f(sum)} so far this month."
        return list(some.groupBy { it.category }.map { (k, all) -> (k?.label?.lowercase() ?: "other things") to all.sumOf { it.spending } }.sortedByDescending { it.second }.take(3).map { "${it.first} ${pct(it.second)}" }).replaceFirstChar(Char::uppercase) + " $of."
    }

    private fun people(line: String): String? {
        val open = summary.owed.filter { it.first != Parser.FRIENDS }
        fun since(who: String) = Habits.since(entries.filter { it.person.equals(who, true) })?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        return when {
            Regex("\\b(?:longest|oldest)\\b").containsMatchIn(line) -> open.mapNotNull { p -> since(p.first)?.let { p to it } }.minByOrNull { it.second }?.let { (p, d) -> "${p.first}: ${f(p.second)}, for ${days(today.toEpochDay() - d.toEpochDay())}." } ?: "Nobody owes you anything."
            Regex("\\b(?:everyone|everybody|people|all).*\\bpaid? (?:me )?back|has everybody paid").containsMatchIn(line) -> entries.filter { it.kind == Kind.REPAY }.sumOf { it.amount }.let { "${f(it)} came back so far" + (if (open.isEmpty()) ", and nothing is open." else ". Still open: ${list(open.map { p -> "${p.first} ${f(p.second)}" })}.") }
            Regex("\\bmost\\b").containsMatchIn(line) -> entries.filter { it.kind == Kind.LEND || it.kind == Kind.OLD_LOAN }.groupBy { it.person.orEmpty() }.mapValues { it.value.sumOf { e -> e.amount } }.filterKeys { it.isNotEmpty() }.maxByOrNull { it.value }?.let { (who, sum) -> "$who: ${f(sum)} in all" + (open.find { it.first.equals(who, true) }?.let { ", ${f(it.second)} still open." } ?: ", all of it paid back.") }
            else -> null
        }
    }

    // ---- orders

    private fun lost(line: String): Act {
        val cash = book.accounts.firstOrNull { it.type == AccountType.CASH } ?: return Act.Say("I'm sorry. Which place was it in? Say “lost 40 from Bank”.")
        val sum = sums(line).maxByOrNull { it.amount }?.amount; val there = has(cash)
        val cards = if (Regex("wallet|purse|bag").containsMatchIn(line)) " If your cards were in it, call your bank first." else ""
        if (sum != null) return Act.Save(listOf(Entry(Kind.EXPENSE, sum, cash.id, category = Category.OTHER, note = if (STOLEN.containsMatchIn(line)) "stolen" else "lost", picked = true)), "I'm sorry.$cards")
        if (there <= 0) return Act.Say("I'm sorry. There was nothing in ${cash.name} here, so nothing changes.$cards")
        if (Regex("\\b(?:all|everything|every)\\b|cash (?:is |was |got )?(?:gone|stolen|lost)|lost my (?:cash|money)").containsMatchIn(line)) return Act.Save(listOf(Entry(Kind.EXPENSE, there, cash.id, category = Category.OTHER, note = if (STOLEN.containsMatchIn(line)) "stolen" else "lost", picked = true)), "I'm sorry. ${cash.name} is at zero now. Found it again? Touch Undo.$cards")
        return Act.Ask("I'm sorry. How much was in it? ${cash.name} says ${money.format(there)}. If it was less, say “lost ${money.plain(maxOf(money.one, there / 2 / money.one * money.one))} cash”.$cards", listOf("All of it" to "lost all my cash", "Nothing" to "never mind"))
    }

    private fun order(line: String): Act? {
        LOST.matchEntire(line)?.let { return lost(line) }
        val a = place(line) ?: return null
        val sum = sums(line).singleOrNull()?.amount
        val words = line.split(Regex("[^\\p{L}\\d.,]+")).filter { it.isNotEmpty() }
        // Only the order and the place: with anything else in it, it is about something that was bought.
        fun only(extra: String) = words.all { w -> w.any(Char::isDigit) || w in ORDER || w in extra.split(" ") || w in a.name.lowercase().split(" ") || book.accounts.any { w in it.name.lowercase().split(" ") } || CALLED.keys.any { it.containsMatchIn(w) } }
        val two = book.accounts.filter { Regex("\\b${Regex.escape(it.name.lowercase())}\\b").containsMatchIn(line) || CALLED.entries.any { (r, t) -> t == it.type && r.containsMatchIn(line) && book.accounts.count { x -> x.type == t } == 1 } }.distinct()
        if (sum == null) {
            if (line.any(Char::isDigit)) return null
            if (two.size == 2 && Regex("\\b(?:all|everything|whole|entire)\\b").containsMatchIn(line) && Regex("\\b(?:move|transfer|send|put|bring|shift|withdraw|should go|goes)\\b").containsMatchIn(line)) {
                fun at(x: Account) = Regex("\\b${Regex.escape(x.name.lowercase())}\\b").find(line)?.range?.first ?: CALLED.entries.firstNotNullOfOrNull { (r, t) -> if (t == x.type) r.find(line)?.range?.first else null } ?: 0
                fun into(x: Account) = Regex("\\b(?:to|into|in|onto)\\b(?: (?:my|the))*\\s*$").containsMatchIn(line.substring(0, at(x)))
                val (from, to) = two.sortedBy(::at).let { (x, y) -> if (into(x) && !into(y)) y to x else x to y }
                return if (has(from) <= 0) Act.Say("There is nothing in ${from.name}.") else Act.Save(listOf(Entry(Kind.TRANSFER, has(from), from.id, toAccount = to.id, picked = true)), "All of ${from.name} is in ${to.name} now.")
            }
            if (two.size == 1 && only("") && (Regex("\\b(?:empty|clear|zero|finished|out of)\\b").containsMatchIn(line) || Regex("\\b(?:no|nothing|not any|don't have any|used up|spent)\\b").containsMatchIn(line) && Regex("\\b(?:left|more|in|have|there|all|everything)\\b").containsMatchIn(line)) && !ASKS.containsMatchIn(line))
                return Act.Count(a.id, 0, "${a.name} is at zero now")
            return null
        }
        if (two.size != 1 || !only("")) return null
        val less = LESS.containsMatchIn(line); val more = MORE.containsMatchIn(line)
        if (less == more) return null
        // Into savings it comes from somewhere: that is moving, and the engine does that already.
        if (less && a.type == AccountType.SAVINGS && Regex("\\b(?:take|out|pull)\\b").containsMatchIn(line)) return null
        if (more && a.type == AccountType.SAVINGS && !Regex("\\bextra|there's|increase|raise\\b").containsMatchIn(line)) return null
        return if (more) Act.Save(listOf(Entry(Kind.INCOME, sum, a.id, picked = true)), "Counted as money that came in. From another place of yours? Say “move ${money.plain(sum)} from … to ${a.name}”.")
        else Act.Save(listOf(Entry(Kind.EXPENSE, sum, a.id, picked = true)), "Counted as spent. If you know what it was, touch it. If it only went to another place, say “move”.")
    }

    // ---- things to remember

    private fun memory(text: String, line: String): Act? {
        if (Regex("^(?:clear|delete|forget|remove) (?:all|every(?:thing)?)(?: (?:my|the|of))*(?: ?(?:notes?|you remember|memory))?$").matches(line)) return if (memos.isEmpty()) Act.Say("There is nothing I remember.") else Act.Forget(memos)
        if (Regex("^(?:what do you (?:remember|know)(?: about me)?|(?:show |list |open )?(?:me )?(?:all )?my notes|what did i (?:ask|tell) you to remember|what (?:have|did) i (?:tell|told) you)$").matches(line)) return Act.Say(if (memos.isEmpty()) "Nothing yet. Say “remember that my locker is 33”." else memos.takeLast(5).reversed().joinToString("\n") { it.text } + if (memos.size > 5) "\nand ${memos.size - 5} more" else "")
        NOTE.matchEntire(text)?.let { m ->
            val rest = m.groupValues.drop(1).first { it.isNotEmpty() }.trim(' ', ',', ':', '.')
            // "Write down lunch 12" is lunch.
            val words = rest.split(" ")
            val named = Regex("(?i)\\b(?:code|pin|number|locker|password|size|account|room|gate|door|flat|birthday|charges?|costs?)\\b").containsMatchIn(rest)
            if (words.size <= 3 && words.last().any(Char::isDigit) && !named && !Regex("(?i)^(?:please )?(?:remember|bear|keep)").containsMatchIn(text) && Wants.of(rest)?.kind == Wants.ENTRY) return null
            if (Regex("(?i)^(?:to |me )").containsMatchIn(rest) && Regex("\\bremind\\b").containsMatchIn(line)) return null
            if (Regex("(?i)^(?:please |hey |ok |okay )*(?:note|write|save)").containsMatchIn(text) && Regex("(?i)\\bi (?:just )?(?:lent|paid|spent|bought|borrowed)\\b").containsMatchIn(rest)) return null
            // "Please note that I paid 45 for medicine" is money, and "the door code is 4471" is not.
            if (sums(rest.lowercase()).isNotEmpty() && !Regex("(?i)^(?:please |hey |ok |okay )*(?:remember|keep|bear)").containsMatchIn(text) && !named
                && Regex("(?i)\\p{Sc}|\\b(?:paid|spent|bought|got|gave|lent|have|for|owes?|dollars?|euros?|taka|tk)\\b").containsMatchIn(rest)) return null
            return if (rest.length < 3) null else Act.Remember(Memo(rest.replaceFirstChar(Char::uppercase), today))
        }
        Regex("(?:what|anything|something) (?:did|have) i (?:say|said|tell you|told you|write|written|note|noted)(?: down)? about (?:the |my )?(.+)|(?:do you know|anything you know|what do you know) about (?:the |my )?(.+)").matchEntire(line)?.let { m ->
            val about = m.groupValues.drop(1).first { it.isNotEmpty() }; return find(about, 0.3)?.let { Act.Say(it.text + if (it.day == today) "" else ". You told me ${said2(it.day)}.") } ?: if (memos.isEmpty()) null else Act.Say("There is no note about $about.")
        }
        if (memos.isEmpty()) return null
        FORGET.matchEntire(line)?.let { m -> val about = m.groupValues.drop(1).first { it.isNotEmpty() }; return find(about, 0.45)?.let { Act.Forget(listOf(it)) } ?: if (Regex("\\bnotes?\\b|\\bremember").containsMatchIn(line)) Act.Say("There is no note about that.") else null }
        val want by lazy { Wants.of(text) }
        if (line.none(Char::isDigit) && (ASKS.containsMatchIn(line) || text.trim().endsWith("?") || line.startsWith("tell me"))) {
            if (Regex("^(?:how (?:much|many|often|long)|did|have|am|can|could|should|will|do) (?!you\\b)").containsMatchIn(line)) return null
            val best = find(line, if (want?.kind == "recall") 0.4 else 0.75) ?: return null
            return Act.Say(best.text + if (best.day == today) "" else ". You told me ${said2(best.day)}.")
        }
        return null
    }
    private fun said2(d: LocalDate) = (today.toEpochDay() - d.toEpochDay()).let { if (it == 1L) "yesterday" else if (it < 14) "$it days ago" else "on ${d.dayOfMonth} ${title(d.month.name)}" + if (d.year != today.year) " ${d.year}" else "" }

    /** The memo that fits best: by the words in it, and by what it means. */
    private fun find(about: String, least: Double): Memo? {
        fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\d]+")).filter { it.length > 2 && it !in EMPTY }.map { it.removeSuffix("s") }.toSet()
        val asked = words(about); val p = Wants.point(asked.joinToString(" ").ifEmpty { about })
        return memos.map { m -> val had = words(m.text); val same = if (asked.isEmpty()) 0.0 else asked.count { it in had }.toDouble() / asked.size; m to (same * 0.7 + (if (p == null) 0.0 else Wants.point(had.joinToString(" "))?.let { Wants.close(p, it) } ?: 0.0) * 0.5) }
            .filter { it.second >= least }.maxWithOrNull(compareBy({ it.second }, { it.first.day }))?.first
    }

    private companion object {
        private val ABOUT = Regex("^(?:how|what)(?:'s| is| are| about)?\\b.*\\bmy (?:budget|plan)\\b(?! for)")
        private val MAY = Regex("\\b(?:can|could|may|should|do) i (?:still |only )?(?:get to )?spend\\b")
        private val ENDS = Regex("(?=.*\\b(?:how much|what)\\b)(?=.*\\b(?:have|left|remain|remaining|stay|over)\\b).*\\b(?:end of (?:the |this )?month|month'?s? end|month is over|last day of the month)\\b")
        private val STILL = Regex("\\b(?:still|and|but|to) (?:be able to )?(?:have|keep|save|put aside|be left with|end up with) (?:at least |about )?\\p{Sc}?\\d[\\d.,]*k?.*")
        const val N = "(?:\\p{Sc} ?)?"
        /** A number that is no day, no year and no count of days. */
        val AMOUNT = Regex("(?<![\\p{L}\\d.,])$N(\\d[\\d,]*(?:\\.\\d+)?)(?!\\d|(?:st|nd|rd|th)\\b| ?(?:days?|weeks?|months?|years?|times|january|february|march|april|may|june|july|august|september|october|november|december|%)\\b|[:/]\\d)")
        const val M = "january|february|march|april|may|june|july|august|september|october|november|december"
        val MONTHS = M.split("|").toSet()
        val WHEN = Regex("\\b(?:tomorrow|(?:in|next|within|for) (?:a|an|one|two|three|four|five|six|\\d{1,3}) (?:days?|weeks?|months?|years?)|next (?:week|month|year)|(?:next |this )?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)|\\d{1,2}(?:st|nd|rd|th)(?: of)? (?:$M)|(?:the )?\\d{1,2}(?:st|nd|rd|th)|(?:${M.replace("may|", "")}|(?<=(?:in|by|until|till|before) )may)(?: \\d{1,2}(?:st|nd|rd|th)?)?|new year|christmas|summer)\\b")
        val ASKS = Regex("^(?:is|are|am|do|does|did|can|could|should|shall|may|will|would|how|what|when|where|which|who|whose|why|if|suppose|say i|tell me|give me|show me|help|any|anything|got any|thinking about|ok to|okay to|i want .*how|to have .*how)\\b|\\b(?:how much|how many|how long|can i|should i|is that ok|okay\\?|possible)\\b|, (?:can|is|how|what|good idea)\\b")
        val AFFORD = Regex("\\b(?:can|could|should|may) (?:i|we) (?:afford|buy|get|spend)|\\bafford\\b|\\bis it (?:okay|ok|fine|wise|smart|alright) (?:to|if)\\b")
        val KEEPS = listOf(
            Regex("\\b(?:have|keep|want|need|leaves?|be at|end (?:up )?(?:the \\w+ )?with|below|under|still be|if i must keep|as long as i have)\\b(?: to| still| have| be| about| at least| up)*\\s+$N\\d[\\d,.]*"),
            Regex("\\bwill $N\\d[\\d,.]* still\\b"), Regex("$N\\d[\\d,.]*\\s+(?:still |should )*(?:be )?(?:left|to remain|remains?|remaining|stays?|over|to be left|by|on|at the end|when the|until|till|there|in hand)\\b"),
        )
        val KINDS = mapOf(
            Regex("\\b(?:eating out|eat out|eat|restaurants?|food|cook|meals?|snacks?|takeaway)\\b") to Category.FOOD, Regex("\\b(?:taxis?|transport|transportation|rides?|bus|commut\\w+)\\b") to Category.TRANSPORT, Regex("\\b(?:shopping|clothes)\\b") to Category.SHOPPING,
            Regex("\\b(?:fun|cinema|going out|entertainment)\\b") to Category.FUN, Regex("\\bbills?\\b") to Category.BILLS, Regex("\\bhealth\\b") to Category.HEALTH, Regex("\\bgifts?\\b") to Category.GIVING,
        )
        val CALLED = mapOf(Regex("\\b(?:cash|wallet|purse|pocket)\\b") to AccountType.CASH, Regex("\\bbank(?: account)?\\b") to AccountType.BANK, Regex("\\bsavings?\\b") to AccountType.SAVINGS)
        val PAST = Regex("\\b(?:did|was|were|i spent|i paid|i bought|yesterday|ago|have i (?:given|spent|paid|bought|had|got)|last (?:week|month|year|night|time|weekend|\\d+)|so far|this year)\\b|\\b(?:spend|spent|spending) today\\b(?<!can i spend today)(?<!may i spend today)(?<!to spend today)")
        val EACH = Regex("\\b(?:a|per|each|every) day\\b|\\bdaily\\b|\\btoday\\b")
        /** What has to be in a sentence of each kind. */
        val MUST = mapOf(
            "day" to Regex("\\bdays?\\b|week ?days?|week ?ends?|(?:mon|tues|wednes|thurs|fri|satur|sun)days?\\b"), "last" to Regex("\\b(?:lasts?|run out|broke|enough|holds?|survive|until when|gone|get through|make it|used up|go on|live on|how long|how soon|last me)\\b"),
            "worth" to Regex("\\b(?:worth|own|owns?|debts?|owe|owed|everyone|everybody|without|apart|not counting|besides|except|really|wealthy|rich|together|settled|paid me back|minus)\\b"),
            "cut" to Regex("\\b(?:if|without|stop|quit|skip|skipping|cancel|cancelling|costs? me|instead|a year|per year|less|gain|give up)\\b"), "payday_q" to Regex("\\b(?:paid|payday|pay day|salary|pay|paycheck|money coming|wages?)\\b"),
            "state" to Regex("\\b(?:doing|do well|month|money|finances?|track|worr\\w+|spending|trouble|healthy|summary|green|budget|bad is it|does it look|going)\\b"), "pace" to Regex("\\b(?:spend|use|limit|cost|allowed|safe|under)\\b|\\d"),
            "advice" to Regex("\\b(?:sav\\w+|cut|spend\\w*|buy\\w*|advice|advise|tips?|wast\\w+|less|money|budget|better|change|skip|stop|unnecessary|leak\\w*|improve)\\b"),
            "share" to Regex("%|\\b(?:percent|percentage|share|part|fraction|half|how much of|proportion|portion)\\b"), "saved" to Regex("\\b(?:sav\\w+|keep|keeping|left over|over|stays?|put (?:aside|away))\\b"),
            "reach" to Regex("\\b(?:when|how long|how many|how much|how fast|until|by|what do i have to)\\b"), "future" to Regex("\\b(?:will|would|by|what's left|what is left|how rich|next|end|then|have left|guess)\\b"),
        )
        val NEEDED = setOf(Category.BILLS, Category.HEALTH, Category.GIVING)
        val STAPLES = setOf("groceries", "grocery", "rent", "medicine", "supermarket", "milk", "bread", "rice", "vegetables", "eggs", "market")
        val EXTRAS = Regex("(?i)netflix|spotify|prime|disney|hbo|hulu|youtube|gym|music|game|xbox|playstation|icloud|storage|club|magazine")
        val STOLEN = Regex("\\b(?:stole|stolen|robbed|thief|pickpocket\\w*|snatched|mugged|took my)\\b")
        val LOST = Regex("(?:oh no,? |damn,? |shit,? )?(?:(?:i |i've |i have |we )?(?:just )?(?:lost|dropped|can't find|misplaced) (?:all )?(?:of )?my (?:wallet|purse|cash|bag|handbag|money|pocket ?book)\\b.*|(?:my |the )(?:wallet|purse|bag|handbag|cash|money) (?:is |was |got |has been |fell )(?:gone|lost|stolen|missing|out).*|(?:some(?:one|body)|a thief|they|he|she|thieves) (?:stole|took|robbed|snatched) (?:me|my (?:wallet|purse|bag|handbag|cash|money))\\b.*|i (?:was|got|have been) (?:robbed|mugged|pickpocketed).*|(?:i )?lost everything(?: in my (?:wallet|purse|bag))?|(?:i )?lost $N\\d[\\d.,]* (?:of )?(?:my )?cash)")
        val ORDER = ("add put give increase raise bump more extra plus remove take away subtract deduct minus reduce lower decrease drop cut knock less off out of from to in into on onto my the a an by with up down is are was there there's has have should be at zero now please of it all everything empty clear finished " +
            "nothing no not left any s used use spent set i i'm am money another account balance again me some cash's bank's don't got anymore").split(" ").toSet()
        val LESS = Regex("\\b(?:remove|take|subtract|deduct|minus|reduce|lower|decrease|drop|cut|knock|less|off)\\b")
        val MORE = Regex("\\b(?:add|increase|raise|bump|more|extra|plus|give)\\b")
        val NOTE = Regex("(?i)(?:please |hey |ok |okay )*(?:remember|keep (?:this |it )?in mind|bear in mind|don'?t forget|do not forget|note(?: down)?|make a note|keep a note|take a note|save this|write (?:this |it )?down|memo)(?: this)?(?: that)?[,:]?\\s+(?:that )?(.+?)|(.+?),? (?:(?:please )?(?:remember|don'?t forget|note)(?: (?:that|this|it))|don'?t forget|keep (?:that|it) in mind)[.!]?")
        val FORGET = Regex("(?:please |you can |you may |now )*(?:forget|delete|remove|drop|stop remembering|(?:you )?don't (?:need|have) to remember)(?: about)?(?: what i (?:said|told you) about| (?:the|my|that|this|your)? ?(?:notes?|thing|memo) (?:about|on|with|of))? (?:the |my |that )?(.+?)(?: any ?more| now)?")
        val EMPTY = "what the and for you did tell about where when who which how was were are that this with know said say remember note does have has any anything thing again code_ again please much many can could would should will did your mine our".split(" ").toSet()
    }
}
