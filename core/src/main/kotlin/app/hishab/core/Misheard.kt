package app.hishab.core

/**
 * Puts right what a phone mishears when money is spoken of. "Bot medicine for 18" was "bought medicine",
 * "rosaries 43" was "groceries 43", and "coffee 450" may well have been "coffee four fifty".
 */
object Misheard {
    /** Slips at the places where a money sentence always has the same few words. */
    private val SLIPS = listOf(
        "^(?:i )?(?:bot|bod|boat|baht|bob|bart|but|brought) (?=(?:a|an|some|the|my|new|two|\\d|\\w+ (?:for|at|from|\\d)))" to "bought ",
        "^(?:i )?(?:page|paige|pate|pade|pays|pay|played|pained|hey) (?=(?:(?:the|my|for|off|back|our) )?(?:\\w+ ){0,3}(?:bill|bills|rent|fee|fees|loan|taxi|driver|internet|phone|for|back|\\d))(?!.*\\b(?:tomorrow|later|next)\\b)" to "paid ",
        "^(?:i )?(?:bordered|boarded|hoarded) (?=.*\\d)" to "ordered ",
        "^(?:i )?(?:land|lint|len|lend|lunt|blend|glenn?) (?=(?:to )?[A-Z]\\w+ \\\$?\\d)" to "lent ",
        "^(?:i )?(?:spend|spence|spends|spun) (?=.*\\d)" to "spent ",
        "^(?:i )?(?:move|moves|moved) (?=\\d)" to "moved ",
        "^(?:i )?(?:with drew|with true|withdraw|we drew) (?=.*\\d)" to "withdrew ",
        "^(?:god|cut|gut|gosh|guard|caught) (?=(?:paid|my|a|\\d|salary))" to "got ",
        "^always (?:paid|page|played|paint)(?= )" to "always pay",
        "\\b(?:jim|jem|gem)(?= (?:member|fee|class|pass|\\d))" to "gym",
        "\\b(?:net flicks|net flix|netflicks)\\b" to "Netflix",
        "\\b(?:be cash|b cash|bee cash|big cash|bikash|vkash|b-cash|because)\\b(?= *$|,| and| to| for)" to "bKash",
        "\\b(?:food panda|foot panda|food pander)\\b" to "foodpanda",
        "\\b(?:visa|pisa|viza) card\\b" to "Visa",
        "\\b(?:rick shaw|rik shaw|rickshore)\\b" to "rickshaw",
        "^(?:bob ?bred|bob ?bread|bought bred|bot bred|bo bred)\\b" to "bought bread",
        "\\b(?:boss|bus|buss) fair\\b" to "bus fare",
        "\\b(?:tax|taxi) fair\\b" to "taxi fare",
        "^renters? (?:do|due|dew)\\b" to "rent is due,",
        "\\btoped up\\b" to "topped up",
        "\\b(?:paved|payed|pate) (?=for|me|back|the|my|\\d)" to "paid ",
        // "Coffee for three dollars in a sandwich for seven" is two things.
        "(\\d|dollars?|bucks|euros?|pounds?) in (?=(?:a |an |the |some |my )?[a-z]+(?: [a-z]+){0,2} (?:for |was )?\\$?\\d)" to "$1 and ",
        "(\\b(?:one|two|three|four|five|six|seven|eight|nine|ten)) in (?=(?:a |an |some )[a-z]+(?: [a-z]+){0,2} for )" to "$1 and ",
        // Numbers that sound like small words, where a sentence can't end.
        "^(\\D+) (?:for|fore|four)$" to "$1 4",
        "^(\\D+) (?:to|too|two)$" to "$1 2",
        "^(\\D+) (?:ate|eight)$" to "$1 8",
        "^(\\D+) (?:tin|ten)$" to "$1 10",
    ).map { (slip, right) -> Regex(slip, RegexOption.IGNORE_CASE) to right }
    private val LENT = SLIPS.first { it.second == "lent " }

    /** What people say when they talk about money, for finding what an odd word was meant to be. */
    private val COMMON = (
        "groceries coffee lunch dinner breakfast brunch snacks medicine pharmacy haircut barber laundry taxi parking petrol fuel train ticket tickets electricity internet insurance subscription membership " +
            "salary allowance bonus refund cashback savings wallet transfer deposit withdrew donated charity birthday present shoes sneakers shirt trousers jacket headphones charger battery notebook " +
            "restaurant burger pizza sandwich noodles chicken biryani chocolate biscuits cookies bakery vegetables fruit water juice soda burrito sushi kebab shampoo toothpaste detergent " +
            "cinema concert netflix spotify dentist doctor hospital vitamins glasses mechanic repair plumber electrician rent mortgage tuition textbook stationery furniture mattress"
        ).split(" ")

    /**
     * The same sentence with likely slips put right, or null when nothing looks wrong. [own] are the owner's
     * own words: their places and earlier notes, which are never touched and are the likeliest. [people] are those they have money things with.
     */
    fun mend(line: String, own: Collection<String> = emptyList(), people: Collection<String> = emptyList()): String? {
        var now = names(line.trim(), people)
        for (rule in SLIPS) {
            val (slip, right) = rule
            // Only a name can be lent to, and names start with a big letter.
            if (rule === LENT && !Regex("^(?:[Ii] )?\\w+ (?:to )?[A-Z]").containsMatchIn(now)) continue
            now = slip.replace(now, right)
        }
        val mine = own.flatMap { it.lowercase().split(" ") }.filter { it.length > 3 }.toSet()
        val known = (mine + COMMON).filter { it.all(Char::isLetter) }.map { it to sound(it) }
        now = Regex("[A-Za-z]{5,}").replace(now) { m ->
            val word = m.value.lowercase()
            // Only odd words. "Page" and "land" are common enough to be meant.
            if (word in mine || word in COMMON || Meaning.rank(word) < RARE) return@replace m.value
            val heard = sound(word)
            known.map { (w, s) -> w to slips(heard, s) }.filter { (w, d) -> d <= (if (minOf(heard.length, sound(w).length) >= 4) 1 else 0) && kotlin.math.abs(w.length - word.length) <= 3 }
                .minByOrNull { it.second }?.first?.let { w -> own.firstOrNull { it.equals(w, ignoreCase = true) } ?: w } ?: m.value
        }
        return now.takeIf { it != line.trim() }
    }

    /** "Sun gave back 15" is Sam, and "Iolio 12" is "I owe Leo 12", for someone who knows a Sam and a Leo. */
    private fun names(line: String, people: Collection<String>): String {
        if (people.isEmpty()) return line
        fun near(a: String, b: String) = sound(a).replace('m', 'n').replace('d', 't') == sound(b).replace('m', 'n').replace('d', 't')
        Regex("^(?:i|eye) ?(?:o|ow|oh|all) ?([a-z]{2,}) (?=\\$?\\d)", RegexOption.IGNORE_CASE).find(line)?.let { m -> people.firstOrNull { near(it, m.groupValues[1]) }?.let { return "I owe $it " + line.substring(m.range.last + 1) } }
        val m = Regex("^([a-z]+) (?=(?:gave|paid|returned|owes|sent|lent|borrowed|took|still|has|had)\\b)", RegexOption.IGNORE_CASE).find(line) ?: return line
        val word = m.groupValues[1].lowercase()
        if (word in SUBJECTS || word in Words.FAMILY || people.any { it.equals(word, ignoreCase = true) }) return line
        val who = people.singleOrNull { near(it, word) } ?: return line
        return who + line.substring(word.length)
    }

    private val SUBJECTS = "i he she they we you someone somebody boss friend friends it who my just".split(" ").toSet()

    private const val RARE = 9_000

    /** How a word sounds, roughly: its consonants, with the ones that are easily mixed up made the same. */
    internal fun sound(word: String): String {
        var w = word.lowercase().filter { it in 'a'..'z' }
        for ((a, b) in SPELLINGS) w = w.replace(a, b)
        w = w.replace(Regex("c(?=[eiy])"), "s").replace(Regex("g(?=[eiy])"), "j").replace('c', 'k').replace('q', 'k').replace('z', 's').replace('v', 'f')
        val first = if (w.firstOrNull() in VOWELS) "a" else ""
        return first + w.filter { it !in VOWELS && it != 'h' && it != 'w' && it != 'y' }.replace(Regex("(.)\\1+"), "$1")
    }

    private val SPELLINGS = listOf("tion" to "xn", "ssion" to "xn", "dge" to "j", "tch" to "x", "ch" to "x", "sh" to "x", "ght" to "t", "gh" to "", "ph" to "f", "ck" to "k", "x" to "x", "kn" to "n", "wr" to "r")
    private val VOWELS = setOf('a', 'e', 'i', 'o', 'u')

    /** How many letters have to change to get from one to the other. */
    private fun slips(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1).also { it[0] = i + 1 }
            for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
            row = next
        }
        return row[b.length]
    }

    // ---- "four fifty" ----

    /** What the price may have been when "four fifty" was written as 450: a hundredth of it. Null when it can't have been. */
    fun cents(line: String, e: Entry, book: Book): Long? {
        val one = book.money.one
        if (one % 100 != 0L || e.kind != Kind.EXPENSE || e.paidBack != 0L || e.amount % one != 0L) return null
        val whole = e.amount / one
        // "One hundred" can't have been "one oh oh", and nobody says "twelve hundred thirty four" for a price in cents.
        if (whole !in 101..9_999 || whole % 100 == 0L || !Regex("(?<![\\d.,])$whole(?![\\d.,])").containsMatchIn(line)) return null
        return e.amount / 100
    }

    /** Whether the smaller one is meant, going by what it [usually] costs. Null when that doesn't settle it. */
    fun smaller(big: Long, usually: Long): Boolean? {
        val toBig = kotlin.math.abs(kotlin.math.ln(big.toDouble() / usually))
        val toSmall = kotlin.math.abs(kotlin.math.ln(big / 100.0 / usually))
        return when { toSmall < 1.4 && toSmall < toBig -> true; toBig < 1.4 && toBig < toSmall -> false; else -> null }
    }
}
