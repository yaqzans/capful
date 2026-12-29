package app.hishab.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Something to save for. What is put aside for it are moves into savings with its name on them, so taking one back takes it off here too. */
data class Goal(val name: String, val amount: Long, val by: LocalDate? = null, /** Was there already when it was written down. */ val had: Long = 0) {
    fun saved(entries: List<Entry>, savings: Set<Long>): Long = had + entries.filter { it.kind == Kind.TRANSFER && it.note.equals(name, true) }.sumOf { e -> if (e.toAccount in savings && e.account !in savings) e.amount else if (e.account in savings && e.toAccount !in savings) -e.amount else 0 }

    /** What it takes each month to be there in time. Null without a day. */
    fun monthly(left: Long, today: LocalDate): Long? = by?.let { d -> if (left <= 0) 0 else (left + months(today, d) - 1) / months(today, d) }

    companion object {
        fun months(today: LocalDate, by: LocalDate): Long = ((ChronoUnit.DAYS.between(today, by) + 15) / 30).coerceAtLeast(1)

        /** The month it is there, when [monthly] is put aside. Null when that would take ten years. */
        fun ready(left: Long, monthly: Long, today: LocalDate): YearMonth? = if (left <= 0) YearMonth.from(today) else if (monthly <= 0 || left / monthly > 120) null else YearMonth.from(today).plusMonths((left + monthly - 1) / monthly)

        fun write(all: List<Goal>) = all.joinToString("\n") { "${clean(it.name)}\t${it.amount}\t${it.by?.toEpochDay() ?: ""}\t${it.had}" }
        fun read(text: String?): List<Goal> = text.orEmpty().lines().mapNotNull { l ->
            val p = l.split("\t"); val amount = p.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            if (p[0].isBlank() || amount <= 0) null else Goal(p[0], amount, p.getOrNull(2)?.toLongOrNull()?.let(LocalDate::ofEpochDay), p.getOrNull(3)?.toLongOrNull() ?: 0)
        }
        private fun clean(name: String) = name.replace(Regex("[\t\n]"), " ").trim()

        /** [total] over the goals, each by what it needs a month. What nobody needs has no name on it. */
        fun split(total: Long, needs: List<Pair<String, Long>>): List<Pair<String?, Long>> {
            val some = needs.filter { it.second > 0 }
            val all = some.sumOf { it.second }
            if (some.isEmpty() || total <= 0) return if (total > 0) listOf(null to total) else emptyList()
            if (total >= all) return some.map { it.first as String? to it.second } + if (total > all) listOf(null to total - all) else emptyList()
            var left = total
            return some.mapIndexed { i, (name, need) -> (name as String?) to if (i == some.lastIndex) left else (need.toBigDecimal() * total.toBigDecimal() / all.toBigDecimal()).toLong().also { left -= it } }.filter { it.second > 0 }
        }
    }
}

/** Something that is free until a day, and costs money after it when nobody stops it. */
data class Trial(val name: String, val ends: LocalDate, val amount: Long = 0) {
    companion object {
        fun write(all: List<Trial>) = all.joinToString("\n") { "${it.name.replace(Regex("[\t\n]"), " ").trim()}\t${it.ends.toEpochDay()}\t${it.amount}" }
        fun read(text: String?): List<Trial> = text.orEmpty().lines().mapNotNull { l -> val p = l.split("\t"); val day = p.getOrNull(1)?.toLongOrNull(); if (p[0].isBlank() || day == null) null else Trial(p[0], LocalDate.ofEpochDay(day), p.getOrNull(2)?.toLongOrNull() ?: 0) }
    }
}

/** Money that came in and could be put aside before it is spent. */
object Aside {
    private fun day(e: Entry, zone: ZoneId) = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()

    /** The pay of the last three days, as long as nothing went into savings after it. */
    fun payday(entries: List<Entry>, today: LocalDate, zone: ZoneId, income: Long?, savings: Set<Long>, /** From how much on it is worth asking, when nobody knows what comes in. */ least: Long? = null): Entry? {
        val from = income?.let { (it + 1) / 2 } ?: least?.takeIf { it > 0 } ?: return null
        val pay = entries.filter { it.kind == Kind.INCOME && it.account !in savings && day(it, zone).let { d -> d <= today && d > today.minusDays(3) } && it.amount >= from }.maxByOrNull { it.at } ?: return null
        return pay.takeIf { p -> entries.none { it.kind == Kind.TRANSFER && it.toAccount in savings && (it.at > p.at || it.at == p.at && it.id > p.id) } }
    }

    /** What was kept in a month that is over, and has not gone into savings yet. */
    fun leftover(entries: List<Entry>, month: MonthView, zone: ZoneId, savings: Set<Long>): Long {
        val put = entries.filter { it.kind == Kind.TRANSFER && YearMonth.from(day(it, zone)) >= month.month }.sumOf { e -> savings.sumOf { e.movements[it] ?: 0 } }
        return (month.income - month.spent - put).coerceAtLeast(0)
    }
}

/** What people say about what is still to come: a goal, putting something aside for it, and a trial that ends. */
sealed interface Wish {
    data class Save(val goal: Goal) : Wish
    data class Put(val goal: Goal, val amount: Long) : Wish
    data class Free(val trial: Trial) : Wish

    companion object {
        private const val N = "\\p{Sc}?(\\d[\\d.,]*k?)(?: ?(?:dollars?|bucks?|euros?|pounds?|quid|taka|tk|rupees?|caps?))?"
        private const val AT = "(?:,? (?:by|before|until|till|in time for) (.+)|,? (in (?:\\d+|a|an|one|two|three|four|five|six) (?:days?|weeks?|months?|years?)))?"
        private const val I = "(?:i(?:'m| am| want to| wanna| need to| would like to|'d like to| have to)? )?(?:start )?"
        private val FOR = Regex("$I(?:save|saving)(?: up)? $N (?:for|towards) (.+?)$AT", RegexOption.IGNORE_CASE)
        private val UP = Regex("$I(?:save|saving)(?: up)? (?:for|towards) (.+?),? (?:it costs |that costs |which costs |costs |costing |for |at |worth )?$N$AT", RegexOption.IGNORE_CASE)
        private val PUT = Regex("(?:i )?(?:put|set|move|moved|add|added|save|saved|keep|kept) (?:aside |away )?$N(?: aside| away)? (?:for|to|towards|into|in) (.+)", RegexOption.IGNORE_CASE)
        private const val END = "(?:ends?|is over|runs out|expires?|finishes|stops|until|till|for the next|for)(?: on)?"
        private val TRIAL = Regex("(?:i )?(?:started |got |have )?(?:a |the |my )?(.+?) (?:free )?trial (?:that )?$END (.+?)(?:,? (?:then|after that|and then|after)(?: it'?s| it costs)? $N(?: .*)?)?", RegexOption.IGNORE_CASE)
        private val TRIAL_OF = Regex("(?:i )?(?:started |got |have )?(?:a |the |my )?(?:free )?trial (?:of|for|with) (.+?) (?:that )?$END (.+?)(?:,? (?:then|after that|and then|after)(?: it'?s| it costs)? $N(?: .*)?)?", RegexOption.IGNORE_CASE)

        private fun name(said: String) = said.trim().replace(Regex("^(?:a|an|the|my|our|some) ", RegexOption.IGNORE_CASE), "").trim().take(24).replaceFirstChar { it.uppercase() }

        fun read(text: String, money: Money, today: LocalDate, goals: List<Goal>): Wish? {
            val line = text.trim().trimEnd('.', '!').replace('’', '\'').replace(Regex("\\s+"), " ")
            fun sum(s: String) = (if (s.endsWith("k", true)) s.dropLast(1).toBigDecimalOrNull()?.let { money.parse((it * 1000.toBigDecimal()).stripTrailingZeros().toPlainString()) } else money.parse(s.trimEnd('.', ',')))?.takeIf { it > 0 }
            (TRIAL_OF.matchEntire(line) ?: TRIAL.matchEntire(line))?.let { m -> Later.read(m.groupValues[2], today)?.let { d -> return Free(Trial(name(m.groupValues[1]), d, sum(m.groupValues[3]) ?: 0)) } }
            PUT.matchEntire(line)?.let { m -> val what = name(m.groupValues[2]); val amount = sum(m.groupValues[1]); goals.find { it.name.equals(what, true) || it.name.lowercase().endsWith(" " + what.lowercase()) }?.let { g -> if (amount != null) return Put(g, amount) } }
            FOR.matchEntire(line)?.let { m -> make(m.groupValues[2], sum(m.groupValues[1]), m.groupValues[3].ifEmpty { m.groupValues[4] }, today)?.let { return it } }
            UP.matchEntire(line)?.let { m -> make(m.groupValues[1], sum(m.groupValues[2]), m.groupValues[3].ifEmpty { m.groupValues[4] }, today)?.let { return it } }
            return null
        }

        private fun make(what: String, amount: Long?, at: String, today: LocalDate): Wish? {
            val by = if (at.isBlank()) null else Later.read(at, today) ?: return null
            val name = name(what)
            // "Save 20 for later" and "save 300 for each month" are no things to save for.
            if (amount == null || name.length < 2 || name.any(Char::isDigit) || name.lowercase() in setOf("later", "me", "it", "that", "this", "now", "today", "tomorrow", "bank", "savings", "cash") || Regex("^(?:each|every|per) ", RegexOption.IGNORE_CASE).containsMatchIn(name)) return null
            return Save(Goal(name, amount, by))
        }
    }
}

/** Days that are still to come, the way people say them. */
object Later {
    private val MONTHS = Month.entries.associateBy { it.name.lowercase().take(3) }
    private val DAYS = DayOfWeek.entries.associateBy { it.name.lowercase().take(3) }
    private val COUNT = mapOf("a" to 1L, "an" to 1L, "one" to 1L, "two" to 2L, "three" to 3L, "four" to 4L, "five" to 5L, "six" to 6L)

    fun read(said: String, today: LocalDate): LocalDate? {
        val s = said.lowercase().trim().removePrefix("on ").removePrefix("the ").trim().trimEnd('.', '!')
        when (s) {
            "today", "tonight" -> return today
            "tomorrow" -> return today.plusDays(1)
            "next week" -> return today.plusWeeks(1)
            "next month" -> return today.plusMonths(1).withDayOfMonth(1)
            "next year", "new year", "new years", "new year's" -> return LocalDate.of(today.year + 1, 1, 1)
            "end of the month", "end of month", "month end" -> return today.withDayOfMonth(today.lengthOfMonth())
            "end of the year", "end of year", "year end" -> return LocalDate.of(today.year, 12, 31)
            "christmas", "xmas" -> return LocalDate.of(today.year, 12, 25).let { if (it <= today) it.plusYears(1) else it }
            "summer" -> return LocalDate.of(today.year, 6, 1).let { if (it <= today) it.plusYears(1) else it }
        }
        Regex("(?:in |for |next )?(\\d+|a|an|one|two|three|four|five|six) (day|week|month|year)s?(?: from now)?").matchEntire(s)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: COUNT[m.groupValues[1]] ?: return null
            if (n !in 1..600) return null
            return when (m.groupValues[2]) { "day" -> today.plusDays(n); "week" -> today.plusWeeks(n); "month" -> today.plusMonths(n); else -> today.plusYears(minOf(n, 30)) }
        }
        Regex("(?:this |next )?([a-z]{3,9})").matchEntire(s)?.let { m ->
            val word = m.groupValues[1]
            DAYS[word.take(3)]?.takeIf { it.name.lowercase().startsWith(word) || word in setOf("tues", "thur", "thurs") }?.let { d -> return today.plusDays(((d.value - today.dayOfWeek.value + 6) % 7 + 1).toLong()) }
            month(word)?.let { return LocalDate.of(today.year, it, 1).let { d -> if (d <= today) d.plusYears(1) else d } }
        }
        Regex("([a-z]{3,9}),? (\\d{4})").matchEntire(s)?.let { m -> month(m.groupValues[1])?.let { mo -> return LocalDate.of(m.groupValues[2].toInt(), mo, 1).takeIf { it > today && it.year < today.year + 40 } } }
        val dated = Regex("(\\d{1,2})(?:st|nd|rd|th)?(?: of)? ([a-z]{3,9})(?:,? (\\d{4}))?").matchEntire(s)?.let { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
            ?: Regex("([a-z]{3,9}) (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?").matchEntire(s)?.let { Triple(it.groupValues[2], it.groupValues[1], it.groupValues[3]) }
        dated?.let { (d, w, y) ->
            val mo = month(w) ?: return null
            val day = runCatching { LocalDate.of(y.toIntOrNull() ?: today.year, mo, d.toInt()) }.getOrNull() ?: return null
            return if (y.isEmpty() && day < today) day.plusYears(1) else day.takeIf { it >= today }
        }
        Regex("(\\d{1,2})(?:st|nd|rd|th)").matchEntire(s)?.let { m ->
            val n = m.groupValues[1].toInt(); if (n !in 1..31) return null
            return generateSequence(today.withDayOfMonth(1)) { it.plusMonths(1) }.take(4).firstNotNullOfOrNull { f -> if (n <= f.lengthOfMonth()) f.withDayOfMonth(n).takeIf { it >= today } else null }
        }
        return null
    }

    private fun month(word: String): Month? = MONTHS[word.take(3)]?.takeIf { it.name.lowercase().startsWith(word) || word == "sept" }
}
