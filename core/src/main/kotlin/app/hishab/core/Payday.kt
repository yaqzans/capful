package app.hishab.core

import java.time.DayOfWeek
import java.time.LocalDate

/** When the owner gets paid, as they said it. What the app sees by itself takes two months, and until then it wouldn't know how long the money has to last. */
sealed interface Payday {
    /** 31 is the last day, whatever the month. */
    data class Monthly(val day: Int) : Payday
    data class Weekly(val day: DayOfWeek) : Payday
    /** No day that can be counted on. */
    data object Never : Payday

    /** The next one after [today]. */
    fun next(today: LocalDate): LocalDate? = when (this) {
        is Monthly -> generateSequence(today.withDayOfMonth(1)) { it.plusMonths(1) }.map { it.withDayOfMonth(minOf(day, it.lengthOfMonth())) }.first { it > today }
        is Weekly -> generateSequence(today.plusDays(1)) { it.plusDays(1) }.first { it.dayOfWeek == day }
        Never -> null
    }

    /** "every month on the 25th" */
    val label: String get() = when (this) {
        is Monthly -> if (day >= 31) "every month on the last day" else "every month on the $day${when { day in 11..13 -> "th"; day % 10 == 1 -> "st"; day % 10 == 2 -> "nd"; day % 10 == 3 -> "rd"; else -> "th" }}"
        is Weekly -> "every ${day.name.lowercase().replaceFirstChar(Char::uppercase)}"
        Never -> "it varies"
    }

    fun write(): String = when (this) { is Monthly -> "m$day"; is Weekly -> "w${day.value}"; Never -> "no" }

    companion object {
        fun read(text: String?): Payday? = when {
            text == "no" -> Never
            text?.startsWith("m") == true -> text.drop(1).toIntOrNull()?.takeIf { it in 1..31 }?.let(::Monthly)
            text?.startsWith("w") == true -> text.drop(1).toIntOrNull()?.takeIf { it in 1..7 }?.let { Weekly(DayOfWeek.of(it)) }
            else -> null
        }

        private const val WHO = "(?:i (?:usually |always |normally )?(?:get|am|'m) paid|i'm (?:usually |always )?paid|(?:my |the )?(?:payday|pay day|pay|salary|paycheck|paycheque|wage|wages) (?:is|comes|arrives|lands|falls|comes in)(?: in)?(?: usually| always)?|(?:set |change )(?:my )?payday(?: to)?)"
        private val I = RegexOption.IGNORE_CASE
        private val ON = Regex("$WHO (?:every month |monthly |always )?(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)?(?: (?:day )?(?:of (?:the|each|every) month|every month|each month|monthly))?", I)
        private val LAST = Regex("$WHO (?:every month |always )?(?:on |at )?(?:the )?(?:last day|end)(?: of (?:the|each|every) month)?", I)
        private val WEEK = Regex("$WHO (?:every week )?(?:on )?(?:every |each |weekly on )?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)s?(?: every week| each week)?", I)
        private val VARIES = Regex("$WHO (?:at )?(?:irregular(?:ly)?|different (?:days|times)|whenever)|(?:my )?(?:payday|pay|salary|income) (?:varies|changes|is irregular|is different every month)|i (?:don't|do not) (?:have|get) (?:a )?(?:regular |fixed )?(?:payday|salary|pay|regular pay)", I)

        /** "I get paid on the 25th", "payday is every Friday", "my income varies". Not "got paid 900", that is money. */
        fun said(text: String): Payday? {
            val t = text.trim().trimEnd('.', '!').replace('’', '\'')
            VARIES.matchEntire(t)?.let { return Never }; LAST.matchEntire(t)?.let { return Monthly(31) }
            WEEK.matchEntire(t)?.let { return Weekly(DayOfWeek.valueOf(it.groupValues[1].uppercase())) }
            return ON.matchEntire(t)?.takeIf { m -> Regex("\\d(?:st|nd|rd|th)|\\bon\\b|\\bthe \\d", I).containsMatchIn(m.value) }?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..31 }?.let(::Monthly)
        }
    }
}
