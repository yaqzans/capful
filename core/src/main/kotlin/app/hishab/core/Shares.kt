package app.hishab.core

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Hears that something was shared, however it is said: "went halves with sam", "three ways, me raj and tunde",
 * "sam owes me half", "paid for both of us, priya will send hers", "half was for jess".
 */
internal class Shares(
    /** Whether a word is someone's name, when it stands where a name can stand. */
    private val someone: (String) -> Boolean,
    /** Whether a word could be a name at all, because it isn't something people buy. */
    private val plausible: (String) -> Boolean,
) {
    /** [rest] is the line without the sharing. [owed] is a sum of everyone's part together, when that was said instead of a number of people. */
    data class Found(val rest: String, val people: Int, val names: List<String>, val owed: BigDecimal? = null, /** The owner paid nothing: this is their own part, and [names] paid. */ val mine: BigDecimal? = null)

    fun find(text: String): Found? {
        // "they each owe me 9, its dev and kit", "my flatmate owes me 42, his name is dan"
        var called: String? = null
        val line = text.replace(Regex(" ?; ?"), " , ").replace(Regex(" {2,}"), " ").trim()
            .replace(Regex("\\bthey (?:each |both |all )*owe me $N(?: each)?,? (?:it is|its|it's|that is|thats) ($LIST)$", I)) { "${it.groupValues[2]} owe me ${it.groupValues[1]} each" }
            .replace(Regex(",? ?(?:his|her|their) name is (\\p{L}+)$", I)) { called = it.groupValues[1]; "" }
        val found = found(line) ?: return null
        // "my flatmate Jo" is one person, not two.
        val doubled = found.names.filter { n -> n.lowercase() in RELATIVES && found.names.any { o -> o != n && Regex("\\b${Regex.escape(n)} ${Regex.escape(o)}\\b", I).containsMatchIn(line) } }
        if (doubled.isNotEmpty() && found.owed == null) return found.copy(names = found.names - doubled.toSet(), people = found.people - doubled.size)
        return called?.takeIf { found.names.size == 1 }?.let { found.copy(names = listOf(it)) } ?: found
    }

    private fun found(line: String): Found? {
        if (line.none(Char::isDigit)) return null
        // "ride share to work 5" and "my share was 14" are what the owner paid themself.
        if (Regex("\\bride[- ]?shar|\\bmy (?:own )?(?:part|share|half|bit)\\b", I).containsMatchIn(line)) return theyPaid(line)
        return theyPaid(line) ?: part(line) ?: if (PARTS.any { it.containsMatchIn(line) }) null else evenly(line)
    }

    // ---- someone else paid ----

    private fun theyPaid(line: String): Found? {
        // "i owe half of the 70 sam paid for the tickets" has been halved already.
        Regex("^i owe $N (?:that )?($NAME) (?:paid|covered|put)(?: for)?(?: the| a)?(.*)$", I).find(line)?.let { m -> if (known(m.groupValues[2])) return Found(m.groupValues[3].trim(), 2, listOf(m.groupValues[2]), mine = m.groupValues[1].toBigDecimal()) }
        // "cab was 24, Leo paid it, i owe him half"
        Regex("^(.*?) (?:was |cost |came to )?$N,? (?:and |but )?($NAME) (?:paid|covered|got)(?: for)?(?: it| that)?,? (?:and |so )?i owe (?:him|her|them)(?: (half|\\d+(?:\\.\\d+)?))?$", I).find(line)?.let { m ->
            val (what, sum, who, part) = m.destructured
            if (known(who) || likely(who)) return Found(what, 2, listOf(who), mine = if (part == "half") sum.toBigDecimal().divide(BigDecimal(2)) else part.toBigDecimalOrNull() ?: sum.toBigDecimal())
        }
        val m = Regex("^($NAME) (?:paid(?: for)?|covered|got|bought|sorted|handled|picked up)(?: me| my| us)? ?(.*)$", I).find(line) ?: return null
        val (who, what) = m.destructured
        if (!known(who)) return null
        val mine = Regex(",? ?(?:and |so |but )?(?:my(?: (?:part|share|half|bit|portion)(?: (?:was|is|of it is|of it was|comes to|came to))?)?|i(?: will| am going to| have to| need to| got to)? (?:owe|pay|give|send)(?: (?:him|her|them))?(?: back)?(?: my)?) $N(?: (?:back|later|tomorrow|for it|dollars|bucks|next week))*", I).find(what) ?: return null
        return Found(what.removeRange(mine.range).trim(' ', ','), 2, listOf(who), mine = mine.groupValues[1].toBigDecimal())
    }

    // ---- someone's own part ----

    private fun part(line: String): Found? {
        val numbers = Regex(N).findAll(line).toList()
        // "sam's part was 35", "sam owes me 17 back", "jay and kofi owe me 16 each", "he owes 25"
        for (r in PARTS) {
            val m = r.find(line) ?: continue
            val names = people(m.groups["who"]!!.value, line, m.range) ?: continue
            val sum = m.groups["n"]!!.value.toBigDecimal().let { if (m.value.contains(Regex("\\beach\\b", I))) it * BigDecimal(names.size) else it }
            val rest = line.removeRange(m.range)
            val whole = Regex(N).findAll(rest).maxOfOrNull { it.groupValues[1].toBigDecimal() } ?: continue
            if (numbers.size < 2 || sum > whole) continue
            return Found(clean(rest, names), names.size + 1, names, owed = sum)
        }
        return null
    }

    // ---- everyone the same ----

    private fun evenly(line: String): Found? {
        val cue = CUE.find(line) ?: return null
        // A banana split and a shared taxi are not bills to share.
        if (Regex("^banana split|\\bshared (?:taxi|ride|cab|room|office|house)\\b", I).containsMatchIn(line) && CUE.findAll(line).count() == 1) return null
        val names = linkedSetOf<String>()
        for (r in PLACES) for (m in r.findAll(line)) people(m.groups["who"]!!.value, line, m.range, strict = true)?.let { names += it }
        val count = COUNTS.firstNotNullOfOrNull { it.find(line)?.groupValues?.get(1)?.let { n -> NUMBERS[n.lowercase()] ?: n.toIntOrNull() } }
            ?: Regex("\\b(?:both of us|two of us|for two|for both|paid for me and|half|halves|half half|50/50|50 50|halved?|halving|down the middle)\\b", I).find(line)?.let { 2 }
        val sharing = Regex("split|shar|halves|halv|50|divid|ways|chip|equal|between|middle|owe|both of us|each", I).containsMatchIn(cue.value) || names.isNotEmpty()
        if (!sharing || count == null && names.isEmpty() && !Regex("^(?:.*[, ])?(?:split|shared|splitting|sharing)(?: it)?$", I).containsMatchIn(line)) return null
        val people = maxOf(count ?: 0, names.size + 1).coerceAtLeast(2)
        if (people > 50 || count == 1) return null
        // How many people there were is not a price.
        val rest = clean(if (count == null) line else line.replace(Regex("\\b(?:between|among|with|for|into|in|by|of|split|shared) (?:the |us )?$count\\b(?! ?(?:dollars|bucks))(?: (?:ways?|people|friends|persons|others|guys))?", I), " split "), names.toList())
        if (rest.none(Char::isDigit)) return null
        return Found(rest.replace(Regex(" {2,}"), " ").trim(' ', ','), people, names.toList())
    }

    /** The names in "sam, jess n raj". Null when it isn't only names. */
    private fun people(said: String, line: String, at: IntRange, strict: Boolean = false): List<String>? {
        val all = said.split(Regex(",|&|\\+|\\b(?:and|n)\\b", I)).map { it.trim().replace(Regex("^(?:my |the |a |our )?(?:friend |mate |buddy |colleague |coworker )?(?=\\p{L})|'s$", I), "").trim() }.filter { it.isNotEmpty() && it.lowercase() !in ME }
        if (all.isEmpty()) return if (strict) null else null
        // "jay kofi and lu" needs no comma, and "my flatmate omar" is Omar.
        val each = all.flatMap { n -> n.split(" ").let { w -> if (w.size == 2 && w[0].lowercase() in RELATIVES && known(w[1])) listOf(w[1]) else if (w.size in 2..4 && w.all { x -> known(x) }) w else if (w.size > 1 && strict) w.filter(::known) else listOf(n) } }
        val out = each.mapNotNull { n ->
            if (n.lowercase() in PRONOUNS) named(line.substring(0, at.first)) ?: return null
            else if (known(n)) n
            // Someone short like "bo" or "raj" counts when they are named next to someone, or right after "with".
            else if (strict && likely(n) && (each.any(::known) || Regex("^(?:with|w|between|me|i)\\b", I).containsMatchIn(line.substring(at)))) n
            else if (strict) null else if (likely(n)) n else return null
        }
        if (out.isEmpty()) return null
        return out.distinctBy { it.lowercase() }
    }

    /** Who "he" is: the last person that was mentioned before. */
    private fun named(before: String): String? {
        val words = before.split(" ").map { it.trim(',', '.', '!') }
        return Regex("\\b(?:with|and|me and|me n|for|between|&|n) (?:my )?($NAME)", I).findAll(before).map { it.groupValues[1] }.lastOrNull(::known) ?: words.lastOrNull { it.length > 1 && it.lowercase() !in ME && it.first().isLetter() && known(it) }
            ?: words.firstOrNull { it.isNotEmpty() && someone(it) && it.lowercase() !in ME }?.takeIf { Regex("^$it (?:and|n|&) (?:i|me)\\b", I).containsMatchIn(before.trim()) }
    }

    private fun likely(name: String) = name.length in 2..12 && name.all(Char::isLetter) && name.lowercase().let { it !in NOT_PEOPLE && it !in PRONOUNS && it !in ME && plausible(it) }

    private fun known(name: String) = name.isNotBlank() && name.trim().split(" ").size <= 2 && name.lowercase().trim().let { it !in NOT_PEOPLE && it !in PRONOUNS && (it in RELATIVES || it.split(" ").all { w -> w in RELATIVES || someone(w) }) }

    private fun clean(line: String, names: List<String>): String {
        var s = " $line "
        LEFTOVERS.forEach { s = s.replace(it, " ") }
        for (n in names) s = s.replace(Regex("(?:,|\\b(?:with|and|n|between|for|me and|me n|w/?|my|to|is|was|its)\\b|&| )*\\b${Regex.escape(n)}\\b(?:'s)?(?: (?:and|n|&) (?:me|i|us))?", I), " ")
        s = s.replace(CUE, " ")
        LEFTOVERS.forEach { s = s.replace(it, " ") }
        return s.replace(Regex("(?:[ ,]|\\b(?:and|n|with|between|me|so|but|the|us|we|i|is|are|was|for|a|our|on|that|it|its|of|basically|yeah)\\b)+$", I), " ").replace(Regex("^(?:[ ,]|\\b(?:and|n|me|so|but|we|us|i|on|yeah|had)\\b)+", I), " ").replace(Regex("(?: ?, ?)+"), ", ").replace(Regex(" {2,}"), " ").trim(' ', ',')
    }

    companion object {
        private val I = RegexOption.IGNORE_CASE
        private const val N = "(?<![\\p{L}\\d.])\\$?(\\d+(?:\\.\\d+)?)(?![\\d%])"
        private const val NAME = "(?:my (?:\\p{L}+ )?)?\\p{L}[\\p{L}'-]*"
        private const val LIST = "(?!(?:card|cash|bank|wallet|visa|savings|bkash|account|it|that)\\b)$NAME(?:(?: ?, ?(?:and |n )?| and | n | & | \\+ )$NAME){0,6}"
        private val NUMBERS = "two three four five six seven eight nine ten".split(" ").withIndex().associate { it.value to it.index + 2 }
        private const val COUNT = "(\\d{1,2}|two|three|four|five|six|seven|eight|nine|ten)"
        private val ME = "me i us we you myself mine ourselves".split(" ").toSet()
        private val PRONOUNS = "he she they him her them his hers theirs".split(" ").toSet()
        internal val RELATIVES = ("mom mum dad mother father brother sister cousin uncle aunt auntie aunty wife husband girlfriend boyfriend flatmate roommate housemate neighbour neighbor boss colleague coworker friend mate partner son daughter gf bf bro sis nephew niece grandma grandpa")
            .split(" ").toSet()
        private val NOT_PEOPLE = ("friends everyone everybody all both half equally evenly it that this them the a my card cash bank wallet visa savings tip bill cost price food home work later today tomorrow yesterday friday monday tuesday wednesday thursday saturday sunday " +
            "had has have back went was were is are did do and will gave got going place there here then took bought ate just also at in on of for to from by some any so but or if out off up down as who which what each one two paid pay shared split total rest others people guys lads boys girls kids three four five fish chips rice cheese milk sugar fries ice bread drinks sauce extra").split(" ").toSet()

        /** Someone's own part, said as a sum. */
        private val PARTS = listOf(
            Regex(",? ?(?:and |but |so )?(?<who>his|hers|theirs) (?:was|is|came to|comes to) \\$?(?<n>\\d+(?:\\.\\d+)?)", I),
            Regex(",? ?(?:and |but |so )?(?<who>$LIST)(?:'s)? (?:part|share|half|bit|portion|cut)(?: of it)? (?:was|is|comes to|came to|=) \\$?(?<n>\\d+(?:\\.\\d+)?)(?: (?:dollars|bucks))?", I),
            Regex(",? ?(?:and |but |so )?(?<who>$LIST) (?:each |both |all |still )?(?:owes?|will owe)(?: me)?(?: back)? \\$?(?<n>\\d+(?:\\.\\d+)?)(?: (?:dollars|bucks))?(?: (?:each|back|of it|of that|for it))*", I),
            Regex(",? ?(?:and |but |so )?(?<who>$LIST) (?:is|are|will|has|have) (?:to |going to |be )?(?:give|giving|pay|paying|send|sending)(?: me)?(?: back)? \\$?(?<n>\\d+(?:\\.\\d+)?)(?: (?:dollars|bucks))?(?: (?:each|back|later|of it|for it))*", I),
        )

        internal val CUE = Regex(
            "\\b(?:we (?:are |will |all |both )?|going |went |go |doing |did |are |is |it )*(?:splitting|split|sharing|shared?|halves|halved?|halving|half (?:and )?half|50/50|50 50|fifty fifty|divided?)(?: (?:it|that|this|the (?:bill|cost|price|lot)))?(?: (?:by|into|in))?(?: $COUNT)?(?: ways?)?(?: (?:equally|evenly|down the middle|in half|between us|half half|50/50|50 50))?\\b(?! price)" +
                "|\\b$COUNT[- ]ways?\\b(?: split)?|\\b(?:down the middle|equally|evenly)\\b|\\b(?:for|covered) (?:both|the two|all $COUNT|the $COUNT|all) of us\\b|\\b(?:there were |we were |we are |it was )?$COUNT of us(?: equal(?:ly)?)?\\b" +
                "|\\bowes?(?: me)?(?: for)? (?:a |the )?half(?: of (?:it|that))?\\b|\\b(?:his|her|their) half\\b|\\bhalf (?:of (?:it|that) )?(?:is|was|are|were)(?: for)?\\b|\\bhad half\\b|\\bhalf the \\p{L}+ (?:are|is|was|were) for\\b|\\b(?:everyone|everybody|they all)(?: is| are)? (?:pays?(?: me)? back|chipping in|chips? in|owes? me)\\b|\\bowe me their (?:bits?|parts?|shares?|half|halves)\\b|\\bone for me(?:,| and)? one for\\b|\\bpay (?:me )?(?:back )?(?:his|hers?|theirs)\\b|\\b(?:will |is going to )?(?:give|giving|pay|paying|send|sending|owes?) me (?:back )?(?:the other |his |her |their )?half\\b(?: back)?|\\bpaid for me and\\b|\\bfor both\\b(?! of)",
            I,
        )

        /** Someone who will pay, in a reply: "for two of us, mia will pay hers". */
        internal val LATER = Regex("\\b(?:will|going to|gonna|ll) (?:pay|give|send|transfer)(?: me)?(?: it)?(?: back)?\\b|\\bowes? me\\b|\\bwas for \\p{L}+|\\bpaying me back\\b|\\b(?:his|hers|theirs) was\\b", I)

        /** Where the names can stand. */
        private val PLACES = listOf(
            Regex("\\b(?:with|w/?|between|for) (?:me,? (?:(?:and|n) )?)?(?<who>$LIST)", I),
            Regex("(?<who>(?:\\p{L}+,? ){1,4}(?:and|n) \\p{L}+) (?:owes?|will pay|are paying)\\b", I),
            Regex("\\b(?<who>(?:my )?\\p{L}+) (?:owes?|will (?:pay|give|send)|is going to (?:pay|give|send)|had half|still owes)\\b", I),
            Regex("\\b(?:me|i|us)\\b,? ?(?:and |n |& ?|\\+ ?|, ?)?(?<who>(?:\\p{L}+,? ){1,4}(?:and|n) \\p{L}+|$LIST)", I),
            Regex("(?<who>$LIST) (?:and|n|&) (?:i|me)\\b", I),
            Regex("\\b(?:is|was|are|were|half) (?:for|to) (?<who>$LIST)", I),
            Regex("\\b\\d+ friends?,? (?<who>(?:\\p{L}+,? ){1,5}(?:and|n) \\p{L}+)", I),
            Regex("\\bone for (?<who>$NAME)(?= )", I),
            Regex("(?:^|, ?|\\band |\\bn )(?<who>$LIST) (?:will|owes?|is going to|are going to|never|had half|has to|have to|pays?|is paying|can pay|did ?n.t|has ?n.t|still)\\b", I),
            Regex("\\b(?:roommate|flatmate|friend|mate|person|name|others?|it) (?:is|are) (?<who>$LIST)", I),
            Regex("\\b(?:we are|we were|it was) (?:\\d+|$COUNT),? (?<who>$LIST)", I),
        )
        private val COUNTS = listOf(
            Regex("\\b$COUNT[- ]ways?\\b", I), Regex("\\b$COUNT of us\\b", I), Regex("\\bwe (?:were|are) (?:only )?$COUNT\\b(?! ?(?:dollars|bucks))", I), Regex("\\bbetween (?:the )?$COUNT\\b", I), Regex("\\b(?:split|shared|divided)(?: (?:it|by|into|in|among|the bill))* $COUNT\\b(?! ?(?:dollars|bucks))", I), Regex("\\bamong $COUNT\\b", I),
        )
        private val LEFTOVERS = listOf(
            Regex("\\b(?:and |but |so )?(?:he|she|they|everyone|everybody)(?: (?:both|all|each))? (?:will|is going to|are going to|has to|have to|still|never|can|did ?n.t|has ?n.t|have ?n.t|is|are)(?: (?:yet|still|be))?(?: (?:pay|paid|paying|send|give|sort|transfer|return|chipping))?(?: (?:me|it|in))?(?: (?:back|his|hers?|theirs|the rest|their part|his part|her part|for (?:his|hers?|theirs)))*(?: (?:later|soon|tomorrow|friday|next week|yet|tonight))?\\b", I),
            Regex("\\b(?:will|is going to|are going to|has to|have to|never|still)(?: (?:pay|paid|send|give|return))(?: (?:me|it))?(?: (?:back|his|hers?|theirs|mine))*(?: (?:later|soon|tomorrow|friday|next week|yet|tonight))?\\b", I),
            Regex("\\b(?:and |but |so |then )?i (?:have )?(?:paid|covered|fronted|payed|settled)(?: (?:it|all|for it|for all|the lot|for everyone|the whole thing|the bill|upfront|first|all of it))*(?= ?(?:,|$|on |from |with |using ))", I),
            Regex(",? ?\\b(?:he|she|they) (?:pays?|gives?|sends?)(?: it)?(?: me)?(?: it)?(?: back)?(?: (?:his|hers?|theirs))?(?: (?:later|soon|tomorrow|friday|next week))?\\b", I),
            Regex("\\b(?:he|she|they)(?: (?:both|all|each|still))? owes?(?: me)?(?: (?:back|it))?\\b|\\bowes? me(?: (?:back|for it))?\\b|\\bowes?\\b(?= ?(?:,|$))", I),
            Regex("\\b(?:(?:my|our) )?(?:roommate|flatmate|friend|mate|person) (?:is|was)\\b|\\bone for me(?: and)?\\b|\\bone for\\b|\\b(?:the )?rest (?:is |was )?mine\\b|\\bwe (?:were|are) (?:\\d+|$COUNT)(?: people)?\\b", I),
            Regex("\\bcovered the whole\\b|\\bthe whole\\b|\\bhalf the\\b|,? ?half(?= ?(?:,|$))|\\bhalf of the(?= \\p{L}+)|\\bthe boys\\b|\\bwe did\\b", I),
            Regex("\\b(?:it was )?for (?:the |all )?(?:\\d+|$COUNT) of us\\b|\\bwe went to an? (?=\\p{L}+ place)", I),
            Regex("\\b(?:both|all) of us\\b|\\bfor (?:two|both)\\b", I),
        )
    }
}
