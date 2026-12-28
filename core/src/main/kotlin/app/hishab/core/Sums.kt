package app.hishab.core

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Works out what was really paid when someone tells the sum and not the answer: "3 at 4 each", "80 with 25% off",
 * "50 minus 5 discount", "95 a night for 2 nights", "half of 90". What comes back says only the answer, so the rest
 * of the reading never has to know that there was a sum.
 */
internal object Sums {
    private val I = RegexOption.IGNORE_CASE
    private const val N = "\\$?(\\d+(?:\\.\\d+)?)"
    private const val PCT = "(\\d{1,2}(?:\\.\\d+)?) ?(?:%|percent|per cent|pct)"
    private const val OFF = "(?:off|discount|cheaper|less|reduction|rebate)"
    private const val CUTTER = "(?:discount|coupon|voucher|promo|gift card|cashback|off|rebate|store credit)"
    private const val UNIT = "litres?|liters?|ltr|l|kilos?|kgs?|grams?|lbs?|pounds?|nights?|months?|days?|weeks?|hours?|hrs?|years?|heads?|persons?|people|tickets?|box(?:es)?|packs?|bottles?|items?|rides?|trips?|metres?|meters?|yards?|plates?|cups?|sessions?|class(?:es)?|lessons?|pieces?|pcs?|bags?|trays?|cans?|copies|pages?"
    private val WORD = "(?:[\\p{L}'&-]+ )"

    /** Something in a reply that changes a price already given: "20% off", "minus my voucher", "4 each". */
    val CUE = Regex("%|\\b(?:percent|off|discount|voucher|coupon|minus|less|each|apiece|per|half|double|twice|both ways|each way|there and back|same price|tip|x ?\\d|\\d ?x)\\b|\\b\\d+ of (?:them|those|these)\\b", I)

    private fun BigDecimal.text() = setScale(4, RoundingMode.HALF_UP).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    private fun String.n() = toBigDecimal()
    private val HUNDRED = BigDecimal(100)

    fun work(line: String): String {
        if (line.none(Char::isDigit)) return line
        // Thousands are written in full first, so "1.5k less 45" can be worked out.
        var s = line.replace(Regex("(?<![\\p{L}\\d.])(\\d+(?:\\.\\d+)?)k\\b", I)) { (it.groupValues[1].n() * BigDecimal(1000)).text() }
        s = s.split(" ; ").joinToString(" ; ") { counts(it) }
        s = each(s)
        s = percent(s)
        s = minus(s)
        s = half(s)
        s = answer(s)
        return if (s == line) line else s.replace(Regex(" {2,}"), " ").replace(Regex(" (?=[,;])"), "").trim(' ', ',')
    }

    // ---- how many ----

    /** "half a dozen donuts", "a couple of burgers", "gum x4": a number like any other. */
    private fun counts(s: String): String {
        if (!s.contains(Regex("\\b(?:at|each|apiece|piece|per|for|a pop)\\b|@", I))) return s
        return s.replace(Regex("\\b(?:a )?half (?:a )?dozen\\b", I), "6").replace(Regex("\\b(\\d+) dozens?\\b", I)) { (it.groupValues[1].n() * BigDecimal(12)).text() }.replace(Regex("\\b(?:a |1 )?dozen\\b", I), "12")
            .replace(Regex("\\b(?:a )?couple (?:of )?(?=\\p{L}+ (?:at|\\d))", I), "2 ")
            .replace(Regex("^(${WORD}{1,3})x ?(\\d{1,2})\\b(?= (?:at|@))", I)) { "${it.groupValues[2]} ${it.groupValues[1].trim()}" }
    }

    private val EACH = Regex("\\b(?:(?:at|for|@|was|were|cost|costs) )?$N(?: ?(?:dollars|dollar|bucks|quid|taka|rupees|caps))? ?(?:each way|each|apiece|a ?piece|ea|a pop|per (?:piece|one|\\p{L}+)|(?:a|an|/) ?(?:$UNIT))(?![\\p{L}])(?: one)?", I)
    private val AT = Regex("\\b(\\d{1,3}(?:\\.\\d+)?) (${WORD}{1,4}?)(?:at|@) $N(?= ?(?:$|[,;]|(?:on|with|from|using|in|by|via|for|and|yesterday|today)\\b))", I)
    private val OWING = Regex("\\b(?:owes?|owed|split|shared?|lent|lend|chip|halves|give me|pay me)\\b", I)
    private val SEVERAL = Regex("(?<![\\d.$%/-])(\\d{1,3}(?:\\.\\d+)?)(?= (?!(?:percent|pct|dollars?|bucks?|quid|caps?|cents?|am|pm|off|discount|each|minus|less|plus|x|and|on|with|from|for|at|to|in)\\b)\\p{L})", I)

    /** "2 shirts 45 each" is already understood, and keeps the 2 in its name. */
    private val PLAIN = Regex("^(?:i )?(?:bought |got |had |ordered )?\\d{1,3} (?:\\p{L}+ ){1,3}(?:at |for )?$N(?: (?:dollars?|bucks))? each(?: (?:with|on|from|in|by) .*)?$", I)

    private fun each(line: String): String {
        if (PLAIN.matches(line.trim())) return line
        var s = line
        repeat(4) {
            val m = EACH.findAll(s).firstOrNull { m ->
                val from = bounds(s, m.range.first).first
                !OWING.containsMatchIn(s.substring(from)) } ?: return@repeat
            val price = m.groupValues[1].n()
            if (m.value.contains("each way", true)) { s = s.replaceRange(m.range, (price * BigDecimal(2)).text()); return@repeat }
            val (from, to) = bounds(s, m.range.first)
            // The number of things comes before the price: "3 kids, 3 bags at 14 each" is about the bags.
            val before = SEVERAL.findAll(s.substring(from, m.range.first)).lastOrNull()?.let { from + it.range.first..from + it.range.last to it.groupValues[1] }
            val tail = s.substring(m.range.last + 1, to)
            val after = Regex("^,? (?:for|to|x|times|and (?:i )?(?:got|bought|had|took)) (?:the |all )?(\\d{1,3})(?: (?:$UNIT|of (?:them|those|these|us)))?\\b(?! ?(?:dollars|bucks))", I).find(tail)
            val (many, gone) = when {
                before != null -> before.second to before.first
                after != null -> after.groupValues[1] to IntRange(m.range.last + 1 + after.range.first, m.range.last + after.range.last + 1).let { r -> if (after.value.trimStart(',', ' ').startsWith("to")) m.range.last + 1 + after.groups[1]!!.range.first..m.range.last + 1 + after.groups[1]!!.range.last else r }
                Regex("\\bboth\\b", I).containsMatchIn(s.substring(from, to)) -> "2" to null
                else -> return s
            }
            val sum = (price * many.n()).text()
            s = if (gone == null) s.replaceRange(m.range, sum)
            else if (gone.first < m.range.first) s.replaceRange(m.range, sum).removeRange(gone)
            else s.removeRange(gone).replaceRange(m.range, sum)
            s = s.replace(Regex(" {2,}"), " ")
        }
        return s.replace(AT) { m -> if (m.groupValues[1].n() <= BigDecimal(200)) "${m.groupValues[2]}${(m.groupValues[1].n() * m.groupValues[3].n()).text()}" else m.value }
    }

    /** Where the thing being talked about starts and ends: not across another price. */
    private fun bounds(s: String, at: Int): Pair<Int, Int> {
        val from = Regex("[;]| (?:and|n|then) (?=(?:\\p{L}+ ){0,4}\\d)", I).findAll(s.substring(0, at)).lastOrNull()?.range?.last?.plus(1) ?: 0
        val to = s.indexOf(';', at).let { if (it < 0) s.length else it }
        return from to to
    }

    // ---- less, or more ----

    private fun percent(line: String): String {
        var s = line
        // "10% tip on a 40 dollar meal", "20 percent tip added to 60"
        s = s.replace(Regex("\\b$PCT (?:tip|tax|vat|gst|service(?: charge)?)(?: added)? (?:on|to) (?:a |the |my )?$N", I)) { more(it.groupValues[2], it.groupValues[1]) }
        s = s.replace(Regex("\\b$N((?: ${WORD}{0,4}?)?)(?:, )?(?:plus|and|with|added|add|\\+)?(?: a| an)? ?$PCT (?:tip|tax|vat|gst|service(?: charge)?)\\b", I)) { more(it.groupValues[1], it.groupValues[3]) + it.groupValues[2] }
        s = s.replace(Regex("\\b(?:got |had |with )?(?:a )?$PCT $OFF (?:on |of |from )?(?:a |an |the |my |some )?((?:${WORD}{0,3}?)?)$N", I)) { "${it.groupValues[2]}${less(it.groupValues[3], it.groupValues[1])}" }
        val after = Regex("\\b$N((?:,? ${WORD}{0,5}?)?)(?:,? ?(?:but|and|so|then|minus|less|with|at|,))*(?: ?(?:it|there|they|he|she|i|had|was|were|got|gave|give|me|took|knocked|a|an|sale|of|off|did))* ?$PCT(?: ?$OFF)?", I)
        if (Regex("$PCT ?$OFF|off $PCT|discount of $PCT|minus $PCT|less $PCT", I).containsMatchIn(s)) s = s.replace(after) { less(it.groupValues[1], it.groupValues[3]) + it.groupValues[2].trimEnd(',') }
        return s.replace(Regex("\\b$PCT of (?:the |a |my )?$N", I)) { (it.groupValues[2].n() * it.groupValues[1].n() / HUNDRED).text() }
    }

    private fun more(whole: String, percent: String) = (whole.n() * (HUNDRED + percent.n())).divide(HUNDRED).text()
    private fun less(whole: String, percent: String) = (whole.n() * (HUNDRED - percent.n())).divide(HUNDRED).text()

    private fun minus(line: String): String {
        var s = line
        fun cut(a: String, b: String): String? = (a.n() - b.n()).takeIf { it.signum() > 0 }?.text()
        // "haggled from 25 down to 18"
        s = s.replace(Regex("\\b(?:haggled |bargained |knocked |got )?((?:${WORD}{0,4}?)?)(?:down )?from $N (?:down )?to $N\\b", I)) { if (Regex("haggl|bargain|down|knock", I).containsMatchIn(it.value)) "${it.groupValues[1]}${it.groupValues[3]}" else it.value }
        // "saved 10 on the headphones, paid 49"
        if (Regex("\\d.*\\d").containsMatchIn(s)) s = s.replace(Regex("^(?:i )?saved $N (?=(?:on|off) .*\\d)", I), "")
        // "50 minus 5 discount", "120 less my student discount of 12", "310 minus 31 fee"
        s = s.replace(Regex("\\b$N((?: ${WORD}{0,4}?)?) ?,? ?(?:but )?(?:minus|less|after|with|used|using|took) (?:a |an |the |my |their )?((?:${WORD}{0,3}?)?)(?:of |for )?$N(?: (?:dollars?|bucks))?(?! ?(?:%|percent|each))((?: (?:$CUTTER|fee|fees|charge|charges|commission|platform fee|tax|delivery))?(?: $CUTTER)?)\\b", I)) { m ->
            val (a, what, how, b, tail) = m.destructured
            val sure = Regex("\\b(?:minus|less)\\b", I).containsMatchIn(m.value) || Regex(CUTTER, I).containsMatchIn("$how $tail")
            if (!sure) m.value else cut(a, b)?.let { it + what } ?: m.value
        }
        // "used a 3 coupon on a 27 grocery run", "5 off a 30 pizza"
        s = s.replace(Regex("\\b(?:used |had |got |with )?(?:a |an |my )?$N(?: (?:dollars?|bucks))? $CUTTER (?:on |off |for |of )?(?:a |an |the |my )?((?:${WORD}{0,3}?)?)$N", I)) { m -> cut(m.groupValues[3], m.groupValues[1])?.let { "${m.groupValues[2]}$it" } ?: m.value }
        // "140, they took 20 off", "90, gave me 15 off at the till"
        s = s.replace(Regex("\\b$N((?:,? ${WORD}{0,3}?)?),? ?(?:but |and )?(?:they |he |she |i |the shop |the guy )?(?:took|knocked|gave|got|had|cut|with)(?: me| us)? (?:a )?(?:off )?$N(?: (?:dollars?|bucks))?(?: $CUTTER| for (?:a |the )?$CUTTER)?", I)) { m -> if (!Regex("\\b$CUTTER\\b", I).containsMatchIn(m.value.substringAfter(m.groupValues[1]))) m.value else cut(m.groupValues[1], m.groupValues[3])?.let { it + m.groupValues[2].trimEnd(',') } ?: m.value }
        return s
    }

    private fun half(line: String): String {
        var s = line
        fun halved(n: String) = (n.n() / BigDecimal(2)).text()
        s = s.replace(Regex("\\bhalf[- ]price(?:,? (?:it|they|normally|usually|was|is|were))* $N", I)) { halved(it.groupValues[1]) }
        s = s.replace(Regex("\\b$N((?: ${WORD}{0,3}?)?),? ?(?:but |and )?(?:it was |got it |at |for )?half[- ]price\\b", I)) { halved(it.groupValues[1]) + it.groupValues[2] }
        // "half of my 600 cash", "half of 90 came back", but "sent half of it" is about something said before.
        s = s.replace(Regex("\\bhalf (?:of )?(?:the |my |a |that |his |her )?$N\\b(?! (?:hour|day|year|kilo|dozen))", I)) { halved(it.groupValues[1]) }
        s = s.replace(Regex("\\b$N twice\\b", I)) { (it.groupValues[1].n() * BigDecimal(2)).text() }
        return s.replace(Regex("\\b$N((?: ${WORD}{0,2}?)?),? ?(?:and |but )?(?:there and back|both ways|return)(?:,? so (?:double|double it|times 2))\\b", I)) { (it.groupValues[1].n() * BigDecimal(2)).text() + it.groupValues[2] }
    }

    /** "4.50 both ways so 9", "340 each so 680": the last one is the answer. */
    private fun answer(line: String): String {
        val m = Regex("^(.*\\d.*?),? (?:so|which makes|which is|makes|=|that makes|totalling|totaling|call it)(?: (?:i|we|it|all|that))*(?: (?:paid|was|is|came to|comes to|come to|cost|spent|makes))? $N(?: (?:dollars|bucks))?((?: altogether| in total| total| in all)?)(?=$|[,; ])", I).find(line) ?: return line
        val said = m.groupValues[1]
        val numbers = Regex(N).findAll(said).map { it.groupValues[1].n() }.toList()
        if (numbers.isEmpty() || numbers.size > 3 || m.groupValues[2].n() < numbers.max() && !line.contains("call it", true)) return line
        val left = said.replace(Regex("(?:\\bat )?\\$?\\d+(?:\\.\\d+)?(?: (?:dollars|bucks))?(?: (?:each way|each|apiece|both ways|a ?piece))?", I), " ")
        return "$left ${m.groupValues[2]}${line.substring(m.range.last + 1)}"
    }
}
