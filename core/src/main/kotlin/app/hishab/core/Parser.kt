package app.hishab.core

import kotlin.math.roundToLong
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

sealed interface ParseResult {
    /**
     * [daysAgo] is 1 for "yesterday", and so on. [every] is set for "netflix 15 monthly".
     * [why] says how the account was chosen when nobody named one.
     */
    data class Ok(
        val entries: List<Entry>, val daysAgo: Int = 0, val every: Every? = null, val why: String? = null,
        /** Set when it isn't known where this money went. The entries hold a guess until it is answered. */
        val where: Where? = null,
        /** Minutes after midnight, for "at 14:30". */
        val time: Int? = null,
        /** A wallet or card that was named but isn't one of their places: "bKash". It can be added. */
        val missing: NewPlace? = null,
    ) : ParseResult

    data class NewPlace(val name: String, val type: AccountType)

    /** Everything is clear except the price. */
    data class Missing(val note: String, val account: Long, val category: Category?, val daysAgo: Int = 0) : ParseResult

    /** "I have 500 in cash": what accounts really hold. */
    /** It can mean two different things, likeliest first. */
    data class Which(val entries: List<Entry>, val daysAgo: Int) : ParseResult
    /** Something that still has to be paid. */
    data class Due(val entry: Entry) : ParseResult
    data class Count(val places: List<Pair<Long, Long>>) : ParseResult

    /** "lent 50": only the person is missing. Putting [joiner] and a name after the line completes it. */
    data class Who(val question: String, val joiner: String) : ParseResult
    data class Unclear(val message: String) : ParseResult
}

/** What to ask: where is this [amount]? [entries] are the ones it is about. */
data class Where(val amount: Long, val entries: List<Entry>, /** How the same income was put away last time, by share. */ val before: List<Pair<Long, Long>> = emptyList())

/**
 * Turns what people type or say into entries: "paypal 45.50 medicine", or "um I spent
 * like five dollars on coffee using bcash".
 *
 * A line is tidied, cut into the separate things it mentions, and each of those is matched
 * against ways of saying that money was moved, lent, owed, received or spent. For matching,
 * amounts become #, accounts @ and known people %, so one pattern covers every name.
 *
 * [people] are names that got or owe money before. The ones in [gifts], in lowercase,
 * last got money to keep. [learned] is keyed by lowercase
 * word or phrase and always beats the built-in words.
 */
class Parser(
    private val book: Book,
    people: Collection<String> = emptyList(),
    private val learned: Map<String, Learned> = emptyMap(),
    private val gifts: Set<String> = emptySet(),
    /** People the owner has to pay back, in lowercase. */
    private val creditors: Set<String> = emptySet(),
    /** What things usually cost, by note, for when only "coffee" is typed. */
    private val prices: Map<String, Entry> = emptyMap(),
    /** People who have to pay the owner back, in lowercase. Null when that isn't known. */
    private val debtors: Set<String>? = null,
    private val payer: Payer = Payer(book, rules = learned.mapNotNull { (key, l) -> l.account?.let { key to it } }.toMap()),
) {
    private val money = book.money
    private val words = Words.of(money.code)
    private val known = people.toList()
    private val people = people.filter { it.isNotBlank() }.associateBy { it.lowercase() } + learned.keys.filter { it.startsWith(ALIAS) && '|' in it }.associate { it.drop(1).substringBefore('|') to it.substringAfter('|') }
    private val pots: Map<String, Long> = book.pots.associate { it.name.lowercase() to it.id }
    private val places = Places(book, words, pots.keys)
    private val longNames = (this.people.keys + pots.keys).map { it.split(" ") }.sortedByDescending { it.size }
    internal var sense: Sense? = Sense.learned

    /** How much sense parts of a story made, so that the next letter typed doesn't ask it all again. */
    internal val senses = java.util.concurrent.ConcurrentHashMap<String, Double>()
    private val credit = book.accounts.filter { it.type == AccountType.CREDIT }.map { it.id }.toSet()
    private val cents = money.digits == 2 && Currencies.example(money.code) == "5"
    private val anyMoney = words.currency + if (money.code == Currencies.CAPS) set("dollar dollars buck bucks euro euros taka tk rupee rupees pound pounds") else setOf("buck")

    private val number: Regex = run {
        val unit = anyMoney.sortedByDescending { it.length }.joinToString("|", transform = Regex::escape)
        Regex("([+-]?)(?:$unit)?(\\d[\\d.,]*|[.,]\\d+)(k|$unit)?")
    }
    private val unitWords = anyMoney.sortedByDescending { it.length }.joinToString("|", transform = Regex::escape)
    private val dollarsAndCents = Regex("(\\d+) ?(?:$unitWords)(?: and)? (\\d{1,2}) ?(?:$SUBUNITS)\\b", I)
    private val dollarsThenCents = Regex("(\\d+) (?:$unitWords) (\\d\\d)(?= *$|,| (?:for|on|at|with|from|using|by|in|and|then)\\b)", I)
    private val onlyCents = Regex("(?<![\\d.])(\\d{1,3}) ?(?:$SUBUNITS)\\b", I)
    private val oneOf = Regex("\\ban? (?=(?:$unitWords)\\b)", I)

    private class Token(
        val text: String, val amount: Long? = null, val plus: Boolean = false, val account: Long? = null, val pot: Long? = null,
        val person: String? = null, val marked: Boolean = false, val decimal: Boolean = false,
    ) {
        val word = text.lowercase()
        val mark = when { amount != null -> "#"; account != null -> "@"; person != null -> "%"; pot != null -> "&"; else -> word }
    }

    private fun String.startsCapital() = firstOrNull()?.isUpperCase() == true

    /** The tokens as one string, so patterns can be matched against it and lead back to the tokens. */
    private class Line(val tokens: List<Token>) {
        private val starts = IntArray(tokens.size)
        val text: String = buildString {
            append(' ')
            tokens.forEachIndexed { i, t -> starts[i] = length; append(t.mark.replace(' ', '_')).append(' ') }
        }

        fun has(r: Regex) = r.containsMatchIn(text)

        /** The tokens inside a group of the first match, or the first group that matched. */
        fun slot(r: Regex, group: Int = 0): List<Token>? = r.find(text)?.groups?.let { if (group == 0) it.drop(1).firstNotNullOfOrNull { g -> g } else it[group] }?.let { g -> tokens.filterIndexed { i, _ -> starts[i] in g.range } }

        fun within(range: IntRange): List<Token> = tokens.filterIndexed { i, _ -> starts[i] in range }

        /** Without everything a pattern matches. */
        fun minus(r: Regex): Line {
            val gone = r.findAll(text).map { it.range }.toList()
            return if (gone.isEmpty()) this else Line(tokens.filterIndexed { i, _ -> gone.none { starts[i] in it } })
        }
    }

    private open class Unreadable(message: String) : Exception(message)
    private class WhoIsIt(message: String, val joiner: String) : Unreadable(message)

    /** Reasons for the accounts chosen while reading one line. */
    private var why: String? = null
    private var where: Where? = null

    /** Whether the last line had a sum to work out or something that was shared. */
    internal var worked = false
        private set
    private val shares = Shares(someone = { w -> w in people || w in FIRST_NAMES || w in ALSO_NAMES || w !in EDGES && w.length > 1 && certain(w) == null && places.find(listOf(w), 0) == null && !Meaning.knows(w) || w.replaceFirstChar(Char::uppercase) in people },
        plausible = { w -> builtIn(w) == null && places.find(listOf(w), 0) == null && w !in EDGES && w !in words.filler })

    fun parse(text: String, today: DayOfWeek): ParseResult =
        parse(text, LocalDate.of(2024, 1, 1).plusDays(today.value - 1L))

    /** Whether a word means something already, so that no slip is looked for in it. */
    private fun knows(w: String): Boolean = w in people || learned.containsKey(w) || w in words.categories || w.removeSuffix("s") in words.categories || Words.shop(w) != null || Words.world(w) != null ||
        book.accounts.any { a -> a.name.lowercase().split(" ").any { it == w } } || Meaning.rank(w) < 16_000 || Meaning.rank(w.removeSuffix("s")) < 16_000 || w in Typos.REAL || w in FIRST_NAMES || w in ALSO_NAMES || w in EDGES

    /** The same with its slips of the finger put right. */
    internal fun mended(said: String): String = Typos.fix(said, ::knows)

    /**
     * What a piece of text means, remembered: while somebody types, and when a story is read in more than one way, the same
     * pieces come by many times. A parser lives as long as nothing is written down, so nothing can get old in here.
     */
    @Synchronized
    fun parse(said: String, today: LocalDate = LocalDate.of(2024, 1, 1)): ParseResult {
        val key = Triple(said, today, asks)
        remembered[key]?.let { why = it.why; where = it.where; worked = it.worked; return it.result }
        return parsed(said, today).also { remembered[key] = Known(it, why, where, worked) }
    }

    private class Known(val result: ParseResult, val why: String?, val where: Where?, val worked: Boolean)
    private val remembered = object : LinkedHashMap<Triple<String, LocalDate, Boolean>, Known>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<String, LocalDate, Boolean>, Known>?) = size > 400
    }

    private fun parsed(said: String, today: LocalDate): ParseResult = when (val r = parsedOnly(said, today)) {
        // "Lent Nina 500 for meds" and "Sam owes me 20 for the pizza": what it was for is worth keeping.
        is ParseResult.Ok -> r.entries.singleOrNull()?.takeIf { it.note.isBlank() && (it.kind == Kind.LEND || it.kind == Kind.BORROW || it.kind == Kind.OLD_DEBT) }
            ?.let { e -> (Repaid.reason(said) ?: Repaid.reason(Repaid.tidy(said, everyone(), ::isPlace)))?.takeIf { w -> everyone().none { it.equals(w, true) } && !w.equals(e.person, true) }?.lowercase()?.let { why -> r.copy(entries = listOf(e.copy(note = why)) + if (THEIRS.containsMatchIn(said)) emptyList() else borrowedFor(e, why)) } } ?: r
        else -> r
    }

    /**
     * "Took 500 from John for car repair": the car had it, and John is still owed. So it counts as spent on the car now, the total stays
     * what it was, and goes down on the day John is paid back. When it isn't clear what it is for, it is only borrowed.
     */
    private fun borrowedFor(e: Entry, why: String): List<Entry> =
        if (e.kind != Kind.BORROW || Regex("emergenc|business|invest|saving").containsMatchIn(why)) emptyList() else guess(why)?.takeIf { it != Category.OTHER }?.let { listOf(Entry(Kind.EXPENSE, e.amount, e.account, category = it, note = why, picked = e.picked)) }.orEmpty()

    private fun parsedOnly(said: String, today: LocalDate): ParseResult {
        val text = Typos.fix(Repaid.tidy(said, everyone(), ::isPlace), ::knows)
        // "Lunch 9 with bKash", and there is no bKash yet: that is a place, not part of the lunch.
        val missing = NEW_PLACE.find(text)?.takeIf { onlyPlace(it.groupValues[1]) == null }
        if (missing != null) (parse(text.removeRange(missing.range).trim(), today) as? ParseResult.Ok)?.let { return it.copy(missing = PLACE_NAMES.getValue(missing.groupValues[1].lowercase().replace("-", ""))) }
        val whole = read(text, today).let { first -> repaid(text, today, first) ?: secondOpinion(text, today, first) }
        val read = withoutChatter(text, today, whole) ?: whole
        // A section that was renamed or thrown out is that for every rule, however it got there.
        if (read !is ParseResult.Ok || book.sections.isEmpty() && book.without.isEmpty()) return read
        return read.copy(entries = read.entries.map { if (it.category == null || it.category.own) it else it.copy(category = book.now(it.category)) })
    }

    /** "Woke up late so I took a cab for 13" with only the cab in it, when that says the same with less, or says something at last. */
    private fun withoutChatter(text: String, today: LocalDate, whole: ParseResult): ParseResult? {
        val ok = whole as? ParseResult.Ok
        // A name of a few words is a name. Longer, it is half a story.
        if (ok != null && ok.entries.none { e -> e.note.split(" ").size > 3 } || whole is ParseResult.Which || whole is ParseResult.Unclear && text.length < 60 || text.length > 400 || CORRECTED.containsMatchIn(text)) return null
        val less = Chatter.without(text, book.accounts.map { it.name.lowercase() }) ?: return null
        val (oldWhy, oldWhere, oldWorked) = Triple(why, where, worked)
        val r = runCatching { read(less, today).let { first -> repaid(less, today, first) ?: secondOpinion(less, today, first) } }.getOrNull() as? ParseResult.Ok
        fun words(all: List<Entry>) = all.sumOf { it.note.split(" ").count(String::isNotEmpty) }
        val better = r != null && r.entries.none { it.kind == Kind.EXPENSE && (it.note.isBlank() || it.category == null) } && (ok == null || r.entries.map { it.amount }.sorted() == ok.entries.map { it.amount }.sorted() && words(r.entries) < words(ok.entries))
        if (!better) { why = oldWhy; where = oldWhere; worked = oldWorked; return null }
        // When it was may have been in what was left out.
        return if (ok != null && r!!.daysAgo == 0) r.copy(daysAgo = ok.daysAgo) else if (ok == null) r!!.copy(daysAgo = r.daysAgo.takeIf { it > 0 } ?: dayOf(text, today) ?: 0) else r
    }

    /** "Office supplies 40, work will reimburse me" is no spending: work owes it. */
    private fun repaid(text: String, today: LocalDate, first: ParseResult): ParseResult? {
        val found = Repaid.find(text)?.takeIf { f -> figures(f.rest).any(Char::isDigit) } ?: return null
        // The usual reading has it already: "kebab for me 8, for Sam 8, he'll pay me".
        // "400 for me and 400 for Rafi, he'll pay me": the first one is mine.
        if (Regex(" for me\\b(?=.* for )").containsMatchIn(found.rest)) return null
        // Without what it was for it is only half read.
        val had = (first as? ParseResult.Ok)?.entries.orEmpty()
        val lent = had.firstOrNull { it.kind == Kind.LEND }?.takeIf { had.size > 1 || it.note.isNotBlank() }?.person
        if (lent != null && (lent.equals(found.who, true) || found.who == null && everyone().any { it.equals(lent, true) } || found.they && ' ' !in lent && lent.lowercase() !in Repaid.NO_NAMES)) return null
        val (oldWhy, oldWhere, oldWorked) = Triple(why, where, worked)
        val who = found.who ?: had.singleOrNull()?.takeIf { found.they && it.kind == Kind.LEND }?.person?.takeIf { "'" !in it } ?: if (found.they) Repaid.named(found.rest, everyone()) else null
        val r = runCatching { read(if (who != null) Repaid.without(found.rest, who) else found.rest, today) }.getOrNull() as? ParseResult.Ok ?: return null
        if (r.entries.isEmpty() || r.entries.any { it.kind != Kind.EXPENSE && it.kind != Kind.LEND || it.paidBack > 0 }) { why = oldWhy; where = oldWhere; worked = oldWorked; return null }
        // Nobody was named. Who it is matters, or it can never be paid back.
        if (who == null) return if (found.they) null else ParseResult.Who("Who pays you back?", "by")
        // Written the way it already is in the list: "ammu" is Nina.
        val name = Repaid.known(who, everyone()) ?: who
        return r.copy(entries = r.entries.flatMap { it.backFrom(name, found.half) })
    }

    /** Off only to measure what it is worth. */
    internal var asks = System.getProperty("roles") != "off"

    /**
     * The rules have read it. If what was learned from thousands of sentences is sure that the numbers mean something else, the
     * sentence is read once more the way it sees it, and that only counts when the rules then come to the same sums.
     */
    private fun secondOpinion(said: String, today: LocalDate, first: ParseResult): ParseResult {
        // Shares and parts are worked out by the rules, and what isn't about money that moved stays that way.
        // A phone number is no price, and it learned from numbers with a point before the cents.
        // "€5 coffee" in an app that counts dollars has to stay unclear.
        if (first is ParseResult.Unclear && (Regex("\\p{Sc}").findAll(said).any { it.value !in book.money.symbol } || OTHER_MONEY.containsMatchIn(said))) return first
        if (!asks || said.length > 300 || WORKED_OUT.containsMatchIn(said) || book.money.decimal != '.' || Regex("\\d{9,}").containsMatchIn(said)) return first
        // "Fuel 30 + chips 2" are two things that somebody wrote down as two.
        if ((first as? ParseResult.Ok)?.entries?.size == 2 && Regex("\\d \\+ (?=\\p{L}+ \\d)").containsMatchIn(said)) return first
        // "Twelve ninety nine" and "1.2k" are read by the same eyes as everywhere else.
        val text = runCatching { figures(said) }.getOrNull() ?: return first
        if ( text.none { it.isLetter() } || first is ParseResult.Which || first is ParseResult.Due || first is ParseResult.Who) return first
        val numbers = Roles.learned?.of(text)?.takeIf { it.isNotEmpty() } ?: return first
        // The 5 of a "ps5" is no number, and words that are still words here ("a new one") are left to the rules.
        if (numbers.any { text[it.from].isLetter() || it.from > 0 && text[it.from - 1].isLetter() || it.to < text.length && text[it.to].isLetter() }) return first
        // "One" is mostly no number at all, so it may be unsure about that.
        val sure = numbers.filterNot { it.role == 'X' && it.value == 1.0 }.minOfOrNull { it.sure } ?: return first
        // Sums the rules worked out themselves are rarely wrong.
        if (sure < if (worked) (if ((first as? ParseResult.Ok)?.entries?.size == 1) 0.96 else 0.92) else 0.8) return first
        val want = moneyIn(numbers) ?: return first
        val had = moneyIn(first)
        val sums = numbers.map { (it.value * book.money.one).roundToLong() }
        // "120 dinner, Sam owes me 30": 90 and 30 make the 120 that was said, so that was worked out well.
        if (had != null && had.size > 1 && had.any { it.first == 'L' } && had.sumOf { it.second } in sums) return first
        // "Coffee, lunch 7": the coffee got its usual price, which nobody said and nobody has to.
        if ((first as? ParseResult.Ok)?.entries?.any { it.amount !in sums && it.amount in usualPrices(it.note) } == true) return first
        // "Cash in bkash 10" is moving money, however much it sounds like counting it.
        if (had?.any { it.first == 'T' } == true && want.any { it.first == 'C' }) return first
        if (want.isEmpty() || had == want) return first
        val old = Triple(why, where, worked)
        val day = (first as? ParseResult.Ok)?.daysAgo ?: 0
        fun again(what: String) = runCatching { read(what, today) }.getOrNull()
        fun right(r: ParseResult?) = r != null && moneyIn(r) == want
        // The numbers put right, everything else as it was said.
        again(asSeen(text, numbers)).let { r -> if (right(r)) return if (r is ParseResult.Ok) r.copy(daysAgo = maxOf(day, r.daysAgo), time = (first as? ParseResult.Ok)?.time ?: r.time) else r!! }
        // "Twenty... no, thirty": the right one is there already, next to one that is too many.
        if (first is ParseResult.Ok && had != null && want.size < had.size) {
            val left = want.toMutableList()
            val kept = first.entries.filter { e -> moneyIn(first.copy(entries = listOf(e)))?.singleOrNull()?.let(left::remove) == true }
            // What is dropped has to be a number that was said. "Coffee, lunch 7" has a coffee at its usual price.
            if (left.isEmpty() && first.entries.filter { it !in kept }.all { it.amount in sums }) return first.copy(entries = kept)
        }
        // "Salary 1800 came in, moved 400 to savings" is two things, each clear by itself.
        val money = numbers.filter { it.role in "EITLRBPD" }
        if (money.size in 2..6 && money.size == want.size) {
            val cuts = money.zipWithNext().map { (a, b) -> EXTRA.findAll(text.substring(a.to, b.from)).lastOrNull()?.let { a.to + it.range.first to a.to + it.range.last + 1 } }
            if (cuts.none { it == null }) {
                val parts = (listOf(0) + cuts.map { it!!.second }).zip(cuts.map { it!!.first } + text.length).map { (a, b) -> again(asSeen(text.substring(a, b), Roles.learned!!.of(text.substring(a, b)).let { own -> own.mapNotNull { o -> numbers.find { it.from == o.from + a }?.let { Roles.Number(o.from, o.to, o.value, it.role, it.sure) } } })) as? ParseResult.Ok }
                if (parts.none { it == null }) first.let { f -> ParseResult.Ok(parts.flatMap { it!!.entries }, maxOf(day, parts.maxOf { it!!.daysAgo }), null, null, null, (f as? ParseResult.Ok)?.time) }.let { if (right(it)) return it }
            }
        }
        // "Just counted the wallet: 17"
        if (sure >= 0.9 && want.size == 1 && want[0].first == 'C') runCatching { tokenize(readable(tidy(text))).mapNotNull { it.account }.distinct().singleOrNull() }.getOrNull()?.let { return ParseResult.Count(listOf(it to want[0].second)) }
        // "Fish, onions, rice... 26 altogether", "jeans were 50 but with the discount I paid 35": one sum for all of it.
        if (sure >= 0.9 && want.size == 1 && want[0].first in "EI" && !UNSAID.containsMatchIn(text) && (had == null || had.all { it.first in "EI" })) {
            val x = money.singleOrNull()
            if (x != null) {
                val words = (text.substring(0, x.from) + " " + text.substring(x.to)).let { t -> Regex("\\d+(?:[.,]\\d+)*").replace(t, " ") }.replace(Regex("[^\\p{L}' ]+"), " ").replace(MEANWHILE, " ").replace(Regex(" {2,}"), " ").trim()
                again((if (want[0].first == 'E') "spent " else "got ") + book.money.toTyped(want[0].second) + (if (want[0].first == 'E') " on " else " from ") + words).let { r -> if (right(r)) return (r as ParseResult.Ok).copy(daysAgo = maxOf(day, r.daysAgo)) }
            }
        }
        why = old.first; where = old.second; worked = old.third
        // The sums are right, only the way they went is not.
        if (first is ParseResult.Ok && sure >= 0.95 && !UNSAID.containsMatchIn(text) && had?.map { it.second } == want.map { it.second }) {
            val other = first.entries.sortedBy { it.amount }.zip(want).map { (e, w) ->
                if (e.kind == Kind.EXPENSE && w.first == 'I' && e.category?.base != Category.BILLS && !HE_PAID.containsMatchIn(text)) e.copy(kind = Kind.INCOME, category = null) else if (e.kind == Kind.INCOME && w.first == 'E') e.copy(kind = Kind.EXPENSE, category = categoryFor(e.note)) else e
            }
            val turned = first.copy(entries = first.entries.map { e -> other.first { it.amount == e.amount } })
            if (moneyIn(turned) == want) return turned
        }
        return first
    }

    /** Which way each sum went, by size. Null when the numbers don't fit together. */
    private fun moneyIn(numbers: List<Roles.Number>): List<Pair<Char, Long>>? {
        fun minor(v: Double) = (v * book.money.one).roundToLong()
        val out = mutableListOf<Pair<Char, Long>>(); var times: Double? = null; var one: Pair<Char, Double>? = null; var top = 0L
        for (x in numbers) when (x.role) {
            'X' -> Unit
            'N' -> if (one != null) { out += one!!.first to minor(one!!.second * x.value); one = null } else if (times == null) times = x.value else return null
            'e', 'i' -> { val k = x.role.uppercaseChar(); val n = times; if (n != null) { out += k to minor(n * x.value); times = null } else if (one == null) one = k to x.value else return null }
            '+', '-' -> { val m = minor(x.value) * if (x.role == '+') 1 else -1; if (out.isEmpty()) top += m else out[out.lastIndex] = out.last().let { it.first to it.second + m } }
            else -> { out += x.role to minor(x.value) + top; top = 0 }
        }
        return if (times != null || one != null || top != 0L || out.any { it.second <= 0 }) null else out.sortedBy { it.second }
    }

    private fun moneyIn(r: ParseResult): List<Pair<Char, Long>>? = when (r) {
        is ParseResult.Ok -> r.entries.map { e ->
            when (e.kind) {
                Kind.EXPENSE -> 'E'; Kind.INCOME -> 'I'; Kind.TRANSFER -> 'T'; Kind.LEND, Kind.OLD_LOAN -> 'L'; Kind.REPAY -> 'R'
                Kind.BORROW -> 'B'; Kind.PAY_BACK -> 'P'; Kind.OLD_DEBT -> 'D'; else -> '?'
            } to e.amount
        }.let { all ->
            // Spent with somebody else's money is owed.
            if (all.size == 2 && all[0].first == 'B' && all[1].first == 'E' && all[0].second == all[1].second) listOf('D' to all[0].second) else all.sortedBy { it.second }
        }
        is ParseResult.Count -> r.places.map { 'C' to it.second }.sortedBy { it.second }
        else -> null
    }

    /** The sentence with its sums worked out, and without the numbers that are no money. */
    private fun asSeen(text: String, numbers: List<Roles.Number>): String {
        val new = HashMap<Roles.Number, Double?>(); val gone = mutableListOf<IntRange>()
        for (x in numbers) if (x.role == 'X' || x.role == 'N') new[x] = null
        numbers.forEachIndexed { i, x ->
            if (x.role == 'e' || x.role == 'i') (numbers.take(i).lastOrNull { it.role == 'N' } ?: numbers.drop(i).firstOrNull { it.role == 'N' })?.let { new[x] = it.value * x.value }
            if (x.role == '+' || x.role == '-') {
                val to = numbers.take(i).lastOrNull { it.role !in "X+-N" } ?: numbers.drop(i).firstOrNull { it.role !in "X+-N" } ?: return@forEachIndexed
                new[to] = (new[to] ?: to.value) + if (x.role == '+') x.value else -x.value
                // What was said about the extra goes with it: "and we left 5 for the waiter".
                if (numbers.indexOf(to) < i) {
                    val from = EXTRA.findAll(text.substring(to.to, x.from)).lastOrNull()?.let { to.to + it.range.first } ?: x.from
                    val end = Regex("[,.;]| and (?=.*\\d)", RegexOption.IGNORE_CASE).find(text, x.to)?.range?.first ?: text.length
                    gone += from until end
                } else new[x] = null
            }
        }
        val out = StringBuilder(); var at = 0
        for (x in numbers) {
            if (x.from < at) continue
            gone.firstOrNull { it.first >= at && it.first <= x.from && x.from in it }?.let { out.append(text, at, it.first); at = it.last + 1 }
            if (x.from < at) continue
            out.append(text, at, x.from); at = x.to
            if (x in new) new[x]?.let { out.append(book.money.toTyped((it * book.money.one).roundToLong())) }
        }
        return out.append(text, at, text.length).toString().replace(Regex("\\s+([,.])"), "$1").replace(Regex(" {2,}"), " ").trim(' ', ',')
    }

    private fun read(given: String, today: LocalDate): ParseResult = try {
        val text = comesBack(given)
        why = null
        where = null
        worked = false
        Idioms.nothing(text.trim())?.let { throw Unreadable(it) }
        val (timeless, time) = takeTime(tidy(text))
        val (dayless, daysAgo) = takeDay(timeless, today)
        val (untold, told) = takeKind(dayless)
        val repeat = REPEAT.find(untold)
        val line = if (repeat == null) untold else untold.removeRange(repeat.range)
        cardBill(line)?.let { ParseResult.Ok(listOf(it), daysAgo, null, null, null, time) } ?: notYet(line, daysAgo) ?: count(line)?.takeIf { repeat == null } ?: priceless(line, daysAgo) ?: run {
            val read = shares.find(line)?.let(::sharedOut) ?: portioned(line) ?: takeSplit(line)?.let { (rest, split) -> share(rest, split) } ?: parseLine(line)
            val asked = if (read.size == 1 && read[0].kind == Kind.EXPENSE && read[0].category == null) request(text) else null
            val entries = if (asked != null) read.map { it.copy(category = asked) } else if (told == null) read else read.map { if (it.kind == Kind.EXPENSE) it.copy(category = told) else it }
            val every = repeat?.value?.lowercase()?.let { r -> if ("week" in r) Every.WEEK else if ("year" in r || "annual" in r) Every.YEAR else Every.MONTH }
            if (every != null && (entries.size != 1 || entries[0].kind != Kind.EXPENSE || entries[0].note.isEmpty())) {
                // "monthly salary 3000" is still a salary.
                if (entries.size == 1 && entries[0].kind == Kind.EXPENSE) throw Unreadable("What do you pay every ${every.label}?")
                return ParseResult.Ok(entries, daysAgo, null, why, where ?: unknownPlace(entries, line), time)
            }
            ParseResult.Ok(entries, daysAgo, every, why, where ?: unknownPlace(entries, line), time)
        }
    } catch (e: Either) {
        ParseResult.Which(e.entries, takeDay(takeTime(tidy(given)).first, today).second)
    } catch (e: CountIt) {
        ParseResult.Count(listOf(e.account to e.amount))
    } catch (e: WhoIsIt) {
        ParseResult.Who(e.message!!, e.joiner)
    } catch (e: Unreadable) {
        ParseResult.Unclear(e.message!!)
    }

    /** "paid the card 210", "cleared the whole visa bill 418": money from the bank to the credit card, and not spending. */
    private fun cardBill(line: String): Entry? {
        val card = credit.firstOrNull() ?: return null
        val m = PAID_CARD.find(line) ?: return null
        if (Regex("\\bbalance (?:is|was|shows)\\b", I).containsMatchIn(line)) return null
        if (!Regex("\\b(?:paid|pay|paying|payed|cleared|settled|put|bill|balance|statement|payment)\\b", I).containsMatchIn(m.value)) return null
        val named = credit.firstOrNull { book.name(it).equals(m.groupValues[1], ignoreCase = true) }
        if (named == null && !m.groupValues[1].contains("card", ignoreCase = true)) return null
        val tokens = tokenize(readable(line.removeRange(m.range)))
        val amount = tokens.singleOrNull { it.amount != null }?.amount ?: return null
        val from = tokens.firstNotNullOfOrNull { t -> t.account?.takeIf { it !in credit } }
        if (noteOf(Line(tokens).minus(ANSWER_WORDS)).split(" ").any { it.isNotEmpty() && it.lowercase() !in CARD_TALK }) return null
        return Entry(Kind.TRANSFER, amount, from ?: book.first(AccountType.BANK)?.id ?: book.usual, toAccount = named ?: card, picked = from != null)
    }

    /** "rent is due 400" and "sam still hasn't paid me the 50": nothing has happened yet. */
    private fun notYet(line: String, daysAgo: Int): ParseResult? {
        val low = " ${line.lowercase()} "
        val tokens = tokenize(readable(line))
        val amount = tokens.singleOrNull { it.amount != null } ?: return null
        val person = tokens.firstNotNullOfOrNull { it.person }
        if (HASNT_PAID.containsMatchIn(low)) {
            val who = person ?: someone(tokens) ?: return null
            if (who.lowercase() in debtors.orEmpty()) return ParseResult.Unclear("$who still owes you. Tell me when it's paid back.")
            return ParseResult.Ok(listOf(Entry(Kind.OLD_LOAN, amount.amount!!, book.usual, person = who)), daysAgo)
        }
        if (person == null && DUE.containsMatchIn(low)) {
            val rest = tokenize(readable(low.replace(DUE, " ").trim()))
            val note = noteOf(Line(rest))
            if (note.isNotEmpty()) return ParseResult.Due(Entry(Kind.EXPENSE, amount.amount!!, accountFor(rest, note, categoryFor(note), amount.amount).first, category = categoryFor(note), note = note))
        }
        return null
    }

    /** Income that could be anywhere. Money put into someone's hand is in cash, so that isn't asked. */
    private fun unknownPlace(entries: List<Entry>, line: String): Where? {
        val e = entries.singleOrNull()?.takeIf { it.kind == Kind.INCOME || it.kind == Kind.BORROW } ?: return null
        if (e.picked || book.accounts.count { it.type != AccountType.CREDIT } < 2 || HANDED.containsMatchIn(line)) return null
        if (e.kind == Kind.BORROW && !line.contains("loan", ignoreCase = true)) return null
        if (payer.incomeKnown(e.note)) return null
        return Where(e.amount, entries, payer.sharesBefore(e.note, e.amount))
    }

    // ---- "salary 3000, 1000 in cash and the rest in the bank" ----

    /** Part of a sum and the account it belongs to. Without an amount or share it is whatever is left. */
    private class Portion(val account: Long, val minor: Long? = null, val share: BigDecimal? = null)

    /** "336 ammu pays back 300", "336, 300 from ammu later": the same as "ammu will give 300". */
    private fun comesBack(said: String): String {
        val who = people.keys.filter { it.isNotBlank() }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }.ifEmpty { return said }
        return said.replace(Regex("(?<=\\d)[ ,]+(?:and |but )?($who) (?:pays?|gives?)(?: me)? back (\\d[\\d.,]*)$", I), ", $1 will give $2")
            .replace(Regex("(?<=\\d)[ ,]+(?:and |but )?(\\d[\\d.,]*) (?:comes? |is )?(?:back )?from ($who)(?: later| back)$", I), ", $2 will give $1")
    }

    private fun portioned(text: String): List<Entry>? {
        val parts = parts(readable(text))
        if (parts.sumOf { p -> p.tokens.count { it.account != null } } == 0) return null
        val even = evenly(parts)
        val found = mutableListOf<Portion>()
        val rest = mutableListOf<Part>()
        if (even != null) {
            found += even.second
            rest += even.first
        } else {
            for ((i, p) in parts.withIndex()) {
                val (some, left) = takePortions(p.tokens)
                // "got 80 cash" after a dinner is friends paying back, not part of the bill.
                if (some.isNotEmpty() && i > 0 && left.any { isReturn(it) }) return null
                found += some
                if (left.isNotEmpty()) rest += Part(left, p.and)
            }
        }
        if (found.isEmpty() || rest.count { noteOf(Line(it.tokens)).isNotEmpty() } > 1) return null
        val stated = rest.flatMap { it.tokens }.filter { it.amount != null }
        if (stated.size > 1) return null
        val total = stated.singleOrNull()?.amount ?: found.sumOf { it.minor ?: return null }
        if (found.size == 1 && (stated.isEmpty() || found[0].minor == null && found[0].share == null)) return null
        val sorted = sort(total, found) ?: return null
        val said = rest.flatMapIndexed { i, p -> if (i > 0 && p.and) listOf(Token("and")) + p.tokens else p.tokens }
        val verb = said.takeWhile { it.word in STARTING }.size
        val tokens = if (stated.isEmpty()) said.take(verb) + Token(money.plain(total), total) + said.drop(verb) else said
        val base = runCatching { parsePart(tokens) }.getOrNull()?.singleOrNull() ?: return null
        if (base.kind == Kind.TRANSFER && base.toAccount == book.cash && base.fee == 0L && sorted.sumOf { it.second } == total && sorted.none { it.first == base.account })
            return sorted.map { (account, minor) -> base.copy(amount = minor, toAccount = account) }
        if (base.kind == Kind.TRANSFER || base.kind == Kind.OLD_DEBT || base.paidBack != 0L) return null
        // "paid 45 and 32 with my card" are two payments, unless something says the 32 is a piece of the 45.
        if (base.kind == Kind.EXPENSE && stated.isNotEmpty() && found.all { it.minor != null } && found.sumOf { it.minor!! } < total && parts.drop(1).any { it.and }) return null
        val cameIn = base.kind == Kind.INCOME || base.kind == Kind.REPAY || base.kind == Kind.BORROW
        if (!cameIn && parts.any { Line(it.tokens).has(TO_ONLY) }) return null
        return spread(base, total, sorted)
    }

    /** One entry for each account. What wasn't mentioned stays with the best guess, and is asked about. */
    private fun spread(base: Entry, total: Long, sorted: List<Pair<Long, Long>>): List<Entry> {
        why = null
        val some = sorted.map { (account, minor) -> base.copy(amount = minor, account = account, picked = true) }
        val left = total - sorted.sumOf { it.second }
        if (left <= 0) return some
        val taken = sorted.map { it.first }
        val guess = (listOf(book.usual, book.cash) + book.accounts.filter { it.type != AccountType.CREDIT }.map { it.id }).firstOrNull { it !in taken } ?: return some.dropLast(1) + some.last().let { it.copy(amount = it.amount + left) }
        val other = base.copy(amount = left, account = guess, picked = false)
        if (book.accounts.count { it.id !in taken && it.type != AccountType.CREDIT } > 1) where = Where(left, listOf(other))
        return some + other
    }

    /** Amounts per account, or null when they come to more than there is. */
    private fun sort(total: Long, found: List<Portion>): List<Pair<Long, Long>>? {
        val fixed = found.map { p -> p.account to (p.minor ?: p.share?.multiply(total.toBigDecimal())?.setScale(0, RoundingMode.HALF_UP)?.toLong()) }
        val used = fixed.sumOf { it.second ?: 0 }
        val open = fixed.count { it.second == null }
        if (used > total || open > 1 || open == 1 && used == total || fixed.any { it.second == 0L }) return null
        // Halves of an odd amount can leave a cent over.
        val exact = fixed.map { (account, minor) -> account to (minor ?: (total - used)) }
        val rounding = total - exact.sumOf { it.second }
        val whole = found.all { it.share != null } && found.sumOf { it.share!! }.toDouble() > 0.98
        val even = if (whole && rounding != 0L) exact.dropLast(1) + exact.last().let { it.first to it.second + rounding } else exact
        return even.groupBy { it.first }.map { (account, all) -> account to all.sumOf { it.second } }
    }

    /** Takes "1000 in cash" and "rest in the bank" out of some words. */
    private fun takePortions(tokens: List<Token>): Pair<List<Portion>, List<Token>> {
        val l = Line(tokens)
        if (tokens.count { it.account != null } == 0) return emptyList<Portion>() to tokens
        val pattern = if (l.has(PLACES_FIRST)) PORTION_AFTER else PORTION
        val found = pattern.findAll(l.text).mapNotNull { m ->
            val g = m.groups[1]!!
            val some = l.within(m.range)
            val account = some.firstNotNullOfOrNull { it.account } ?: return@mapNotNull null
            val amount = some.firstOrNull { it.amount != null }?.amount
            when {
                amount != null -> Portion(account, amount)
                "half" in g.value -> Portion(account, share = BigDecimal("0.5"))
                "twothirds" in g.value -> Portion(account, share = BigDecimal("0.6666666667"))
                "threequarters" in g.value -> Portion(account, share = BigDecimal("0.75"))
                "quarter" in g.value -> Portion(account, share = BigDecimal("0.25"))
                "third" in g.value -> Portion(account, share = BigDecimal("0.3333333333"))
                "%" in g.value -> Portion(account, share = g.value.filter { it.isDigit() }.toBigDecimal().movePointLeft(2))
                else -> Portion(account)
            }
        }.toList()
        return if (found.isEmpty()) emptyList<Portion>() to tokens else found to l.minus(pattern).tokens
    }

    /** "half half in cash and bank", "split between cash and bkash". */
    private fun evenly(parts: List<Part>): Pair<List<Part>, List<Portion>>? {
        val l = Line(parts.flatMapIndexed { i, p -> if (i > 0) listOf(Token("and")) + p.tokens else p.tokens })
        val some = l.slot(EVENLY) ?: return null
        val places = some.mapNotNull { it.account }.distinct()
        if (places.size < 2) return null
        val share = BigDecimal.ONE.divide(places.size.toBigDecimal(), 10, RoundingMode.HALF_UP)
        return listOf(Part(l.minus(EVENLY).tokens, false)) to places.map { Portion(it, share = share) }
    }

    /** What a reply to "Where did it go?" can mean. */
    sealed interface Sorted {
        data class Done(val entries: List<Entry>, val where: Where? = null) : Sorted

        /** "cash and bank", without saying how much is where. */
        data class HowMuch(val first: Long, val second: Long) : Sorted
    }

    /** Puts [entry] in the accounts a reply names, or returns null when the reply is about something else. */
    @Synchronized
    fun sort(entry: Entry, reply: String): Sorted? = try {
        where = null
        val parts = parts(readable(tidy(reply)))
        val tokens = parts.flatMap { it.tokens }
        val places = tokens.mapNotNull { it.account }.distinct()
        val even = evenly(parts)
        val taken = parts.map { takePortions(it.tokens) }
        val found = even?.second ?: taken.flatMap { it.first }
        val left = even?.first?.flatMap { it.tokens } ?: taken.flatMap { it.second }
        fun quiet(some: List<Token>) = some.none { it.amount != null } && Line(some).minus(ANSWER_WORDS).let { noteOf(it).isEmpty() }
        when {
            places.isEmpty() || !quiet(left.filter { it.account == null }) -> null
            found.isNotEmpty() && left.none { it.account != null } ->
                sort(entry.amount, found)?.let { Sorted.Done(spread(entry, entry.amount, it), where) }
            tokens.any { it.amount != null } -> null
            places.size == 1 -> Sorted.Done(listOf(entry.copy(account = places[0], picked = true)))
            places.size == 2 -> Sorted.HowMuch(places[0], places[1])
            else -> null
        }
    } catch (_: Unreadable) {
        null
    }

    /** "2 in cash and 3 with bkash", if that is exactly this entry again. */
    fun sameSorted(entry: Entry, line: String): List<Entry>? =
        (sort(entry, line) as? Sorted.Done)?.takeIf { it.where == null && it.entries.size > 1 }?.entries

    /** The price in an answer like "my share was 14", unless the answer is about something else. */
    fun priceIn(reply: String): Pair<Long, Long?>? = amountIn(reply) ?: try {
        val l = Line(parts(readable(tidy(reply))).flatMap { it.tokens })
        val amount = l.tokens.singleOrNull { it.amount != null }?.amount
        val left = noteOf(l.minus(ANSWER_WORDS))
        if (amount == null || amount <= 0 || left.split(" ").any { categoryFor(it) != null } || left.split(" ").size > 6 || left.split(" ").size < 3 && Regex("\\b(?:share|part|half|total|all|bill|price|it)\\b", I) !in left) null
        else amount to l.tokens.firstNotNullOfOrNull { it.account }
    } catch (_: Unreadable) {
        null
    }

    /**
     * "32 and i tipped him 3", "27 plus 5 delivery": what one thing cost in all, when nothing else is said.
     * The second one is false for "i tipped 1 on it", which is only the extra.
     */
    fun withExtra(reply: String): Pair<Long, Boolean>? = try {
        val l = Line(parts(readable(tidy(reply))).flatMap { it.tokens })
        val sums = l.tokens.mapNotNull { it.amount }
        val left = l.tokens.filter { it.amount == null && it.account == null && it.word !in words.extras && it.word !in EXTRA_KINDS && it.word !in EXTRA_WORDS && it.word !in TIPPING && it.word !in EDGES && it.word !in SOMEONE }
        if (sums.isEmpty() || sums.size > 3 || sums.any { it <= 0 } || l.tokens.none { it.word in words.extras || it.word in TIPPING } || noteOf(Line(left).minus(ANSWER_WORDS)).isNotEmpty()) null
        else {
            // The extra comes after the price: a price in front makes it a whole answer.
            val first = l.tokens.indexOfFirst { it.amount != null }
            sums.sum() to (sums.size > 1 && l.tokens.take(first).none { it.word in words.extras || it.word in TIPPING })
        }
    } catch (_: Unreadable) {
        null
    }

    /** Any one account that is named, whatever else is said. */
    fun placeIn(reply: String): Long? = try { tokenize(readable(tidy(reply))).mapNotNull { it.account }.distinct().singleOrNull() } catch (_: Unreadable) { null }

    /** The account in "they sent it on bcash" or just "bank", when nothing else at all is said. */
    fun placeAlone(reply: String): Long? = try {
        val l = Line(parts(readable(tidy(reply))).flatMap { it.tokens })
        val place = l.tokens.mapNotNull { it.account }.distinct().singleOrNull()
        if (place == null || l.tokens.any { it.amount != null } || noteOf(l.minus(SENT_ON).minus(ANSWER_WORDS)).isNotEmpty()) null else place
    } catch (_: Unreadable) {
        null
    }

    /** The one account in a short answer such as "back on my card". */
    fun onlyPlace(reply: String): Long? = try {
        val tokens = tokenize(readable(tidy(reply)))
        val place = tokens.mapNotNull { it.account }.distinct().singleOrNull()
        val left = noteOf(Line(tokens))
        if (place == null || tokens.any { it.amount != null } || left.split(" ").size > 4 || left.isNotEmpty() && categoryFor(left) != null) null else place
    } catch (_: Unreadable) {
        null
    }

    /** The one amount in a reply such as "it was five fifty", if it says nothing else but maybe an account. */
    @Synchronized
    fun amountIn(reply: String): Pair<Long, Long?>? = try {
        val l = Line(parts(readable(tidy(reply))).flatMap { it.tokens })
        val amount = l.tokens.singleOrNull { it.amount != null }?.amount
        if (amount == null || amount <= 0 || noteOf(l.minus(ANSWER_WORDS)).isNotEmpty()) null else amount to l.tokens.firstNotNullOfOrNull { it.account }
    } catch (_: Unreadable) {
        null
    }

    /** How long ago "yesterday" or "on friday" was, when that is all there is. */
    fun dayIn(reply: String, today: LocalDate): Int? = try {
        val line = tidy(reply)
        val (rest, ago) = takeDay(line, today)
        ago.takeIf { rest != line && noteOf(Line(tokenize(rest)).minus(ANSWER_WORDS)).isEmpty() }
    } catch (_: Unreadable) {
        null
    }

    /** The line with "nine" as "9". */
    fun figures(text: String): String = runCatching { Spoken.digits(text, cents && !LARGE.containsMatchIn(text), SMALL.containsMatchIn(text)) }.getOrDefault(text)

    /** The day a line names, whatever else it says: 0 for "this morning", 1 for "yesterday", null when it names none. */
    fun dayOf(text: String, today: LocalDate): Int? = runCatching { takeDay(tidy(text), today).second }.getOrNull()?.takeIf { it > 0 } ?: 0.takeIf { TODAYS.containsMatchIn(text) }
        // "Monday consultation 80, both on the visa"
        ?: STARTS_WITH_DAY.find(text)?.let { m -> val d = DayOfWeek.entries.first { it.name.startsWith(m.groupValues[1].uppercase()) }; ((today.dayOfWeek.value - d.value + 7) % 7) }

    /** What is left of a reply once the small words are gone: "it was tea" is "tea". */
    fun words(reply: String): String = try {
        noteOf(Line(tokenize(tidy(reply))).minus(ANSWER_WORDS))
    } catch (_: Unreadable) {
        ""
    }

    // ---- Tidying ----

    /** Leaves out what carries no meaning, and writes numbers and short forms one way. */
    /** "burger 8 tip 1", "it was 34 and the delivery was 3", "took 35 and i gave him 5 extra as a tip": one thing, with everything on top. */
    private fun withTip(line: String): String {
        if (!TIP_WORD.containsMatchIn(line)) return line
        val numbers = SUM_IN.findAll(line).toList()
        for ((a, b) in numbers.zipWithNext()) {
            fun small(s: String) = s.lowercase().split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }
            val mid = small(line.substring(a.range.last + 1, b.range.first))
            val tail = TIP_AFTER.find(line, b.range.last + 1)?.takeIf { it.range.first == b.range.last + 1 }
            val before = mid.any(TIP_WORD::matches)
            if (!before && tail == null || !mid.all { it in ON_TOP || it in SOMEONE || TIP_WORD.matches(it) || MONEY_WORD.matches(it) }) continue
            // "5 in tips" came in, and "lunch 12, tip jar 3" is something else.
            val (price, extra) = listOf(a, b).map { it.groupValues[1].replace(",", "").toBigDecimalOrNull() ?: return line }
            if (extra > price) continue
            val end = if (before) b.range.last + 1 else tail!!.range.last + 1
            return line.substring(0, a.range.first) + a.value.replace(a.groupValues[1], (price + extra).toPlainString()) + line.substring(end)
        }
        return line
    }

    /** "8 beers at 2.50", "3 days at 11 per day", "5 each for 3 of them": how many times how much. */
    private fun timesPrice(line: String): String {
        fun product(a: String, b: String) = (a.toBigDecimal() * b.toBigDecimal()).stripTrailingZeros().toPlainString()
        val each = { m: MatchResult -> "${m.groupValues[2]}${product(m.groupValues[1], m.groupValues[3])}" }
        return line.replace(MANY_AT, each).replace(MANY_AT_PLAIN, each).replace(TIMES) { m -> product(m.groupValues[1], m.groupValues[2]) }
    }

    private fun tidy(text: String): String {
        // Some places group thousands with a space that never breaks a line, and put one after the symbol.
        var s = Money.latinDigits(text).replace(Regex("(?<=\\d)[\u00A0\u202F](?=\\d{3})"), "").replace(Regex("[\u00A0\u202F\t]"), " ")
            .replace(PICTURES_BETWEEN, " ; ").replace(PICTURES, " ").replace(DASH, ", ").replace(SENTENCE, " ; ").replace('\u2019', '\'').replace('\u2018', '\'').replace(Regex("\\s*\n\\s*"), " ; ").replace(Regex(" {2,}"), " ").trim()
        s = Idioms.repaired(s, people.values) { w -> w in people || w in FIRST_NAMES || Meaning.knows(w) && Meaning.rank(w) < 60_000 || w in EDGES || w in words.filler || certain(w) != null || Words.shop(w) != null || places.find(listOf(w), 0) != null || w in anyMoney }
        // "Can you help me log this?" says nothing about the money.
        if (';' in s) s = s.split(" ; ").let { all -> all.filterNot { REQUEST.containsMatchIn(it) && it.none(Char::isDigit) }.ifEmpty { all } }.joinToString(" ; ")
        s = s.replace(SOME_EACH) { m -> (m.groupValues[1].toBigDecimal() * m.groupValues[2].toBigDecimal()).stripTrailingZeros().toPlainString() }
        SHORT.forEach { (from, to) -> s = s.replace(from, to) }
        SHARES.forEach { (from, to) -> s = s.replace(from, to) }
        // "all but 200 to the bank, the 200 is cash" is "200 cash, the rest to the bank".
        s = s.replace(ALL_BUT) { m -> val (some, place, _, other) = m.destructured; "$some in ${other.ifBlank { if (Regex("cash|wallet|pocket", I).containsMatchIn(place)) "bank" else "cash" }.trim()}, the rest in ${place.trim()}" }
        // "100 each in cash and bkash, rest bank"
        s = s.replace(EACH_IN) { m -> m.groupValues[2].split(Regex(" ?, ?(?:and )?| and ", I)).filter { it.isNotBlank() }.takeIf { all -> all.all { p -> placeWord(p) } }?.joinToString(", ") { "${m.groupValues[1]} in ${it.trim()}" } ?: m.value }
        var before: String
        do { before = s; s = s.replace(NOISE_FIRST, "").trimStart(' ', ',', '.') } while (s != before && s.isNotEmpty())
        s = withoutAdd(s)
        do { before = s; s = s.replace(NOISE_LAST, "") } while (s != before && s.isNotEmpty())
        if (s.none { it.isDigit() }) s = s.replace(NO_PRICE, "").ifEmpty { s }
        s = s.replace(NOISE, " ").replace(LIKE, " ").replace(Regex(" {2,}"), " ").trim()
        // "um" alone says nothing, but a line shouldn't vanish while it is being typed.
        s = Spoken.digits(s, cents && !LARGE.containsMatchIn(s), SMALL.containsMatchIn(s))
        s = Idioms.plain(s)
        // Money sent somewhere without saying from where comes out of the bank, not out of a pocket.
        if (book.first(AccountType.BANK) != null) s = s.replace(SENT_AWAY, "$1 from the bank")
        val sum = Sums.work(s)
        if (sum != s) { worked = true; s = sum }
        s = timesPrice(withTip(s))
        s = s.replace(SPOTTED, "lent ")
        // "Sam gave back 15 of the 20" is 15, and "lunch was 8 but I gave 10" is 10.
        s = s.replace(PART_OF, "$1").replace(GAVE_MORE, " $1")
        s = s.replace(oneOf, "1 ")
        s = s.replace(HALF) { "${it.groupValues[1]}.5" }
        s = s.replace(dollarsAndCents) { "${it.groupValues[1]}.${it.groupValues[2].padStart(2, '0')}" }
        s = s.replace(dollarsThenCents) { "${it.groupValues[1]}.${it.groupValues[2]}" }
        if (money.digits == 2) s = s.replace(onlyCents) { BigDecimal(it.groupValues[1]).movePointLeft(2).toPlainString() }
        return s
    }

    private fun placeWord(text: String) = places.find(text.trim().lowercase().removePrefix("the ").removePrefix("my ").split(" "), 0) != null

    /** "add lunch 12" is a way of saying "lunch 12", but "add 50 to bkash" moves money. */
    private fun withoutAdd(line: String): String {
        if (!line.startsWith("add ", ignoreCase = true) || line.startsWith("add money", ignoreCase = true)) return line
        val low = line.lowercase().split(" ").map { it.trim(',', '.') }
        val to = low.lastIndexOf("to")
        val from = if (to < 0) null else places.find(low, to + if (low.getOrNull(to + 1) == "my") 2 else 1)
        return if (to >= 0 && from != null) line else line.substring(4).replace(Regex("^(?:an? |the |my )?(?:new )?(?:expense|transaction|entry|spending|payment)? ?(?:of |for )?", I), "")
    }

    /** "Can you log the books I bought? I paid 120" says what it was in the part that is otherwise skipped. */
    private fun request(text: String): Category? {
        val asked = text.replace(PICTURES, " ").split(Regex("[.!?;] ")).filter { REQUEST.containsMatchIn(it) && it.none(Char::isDigit) }
        return asked.firstNotNullOfOrNull { categoryFor(it.replace(REQUEST, " ").replace(Regex("\\b(?:track|log|expenses?|record|details?|find|amount)\\b", I), " ")) }
    }

    /** "at 14:30" or "around 3 pm": when it happened, and never the price. */
    private fun takeTime(line: String): Pair<String, Int?> {
        val m = CLOCK.find(line) ?: return line to null
        val hour = m.groupValues[1].ifEmpty { m.groupValues[4] }.toInt()
        val half = (m.groupValues[3] + m.groupValues[6]).lowercase().replace(".", "")
        val time = ((if (half == "pm" && hour < 12) hour + 12 else if (half == "am" && hour == 12) 0 else hour) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)).takeIf { it < 24 * 60 }
        return line.replace(CLOCK, " ").replace(Regex(" {2,}"), " ").trim() to time
    }

    /** "under entertainment" or "category food" settles what kind of spending it is. */
    private fun takeKind(line: String): Pair<String, Category?> {
        val m = KIND.find(line) ?: return line to null
        val word = m.groupValues.drop(1).first { it.isNotEmpty() }.lowercase()
        val kind = book.kindNamed(word) ?: book.now(KINDS[word]) ?: return line to null
        return line.removeRange(m.range).trim() to kind
    }

    /** Finds "yesterday", "on friday" or "3 days ago" and removes it from the line. */
    private fun takeDay(line: String, today: LocalDate): Pair<String, Int> {
        fun without(m: MatchResult) = line.replaceRange(m.range, " ").replace(Regex(" {2,}"), " ").trim()
        // Before "50 day before" could be read as fifty days.
        BEFORE_YESTERDAY.find(line)?.let { return without(it) to 2 }
        AGO.find(line)?.let { m ->
            val n = m.groupValues[1].lowercase().let { if (it == "a" || it == "an" || it == "one" || it == "last") 1 else if (it == "couple" || it == "a couple of") 2 else it.toIntOrNull() ?: 1 }
            val unit = m.groupValues[2].lowercase()
            return without(m) to (if (unit.startsWith("week")) n * 7 else n).coerceAtMost(3650)
        }
        // "Christmas day dinner 60", within the last two weeks. A Christmas dinner in July is only a name.
        HOLIDAY.find(line)?.let { m -> val (month, day) = HOLIDAYS.getValue(m.groupValues[1].lowercase().replace("'", "")); latest(today, month, day)?.let { d -> ChronoUnit.DAYS.between(d, today).toInt().takeIf { it in 0..14 }?.let { return without(m) to it } } }
        YESTERDAY.find(line)?.let { return without(it) to 1 }
        TODAY.find(line)?.let { m -> without(m).let { rest -> if (rest.isNotEmpty()) return rest to 0 } }
        DAY.find(line)?.takeIf { m ->
            val before = line.take(m.range.first).trimEnd().substringAfterLast(' ').lowercase().trim(',')
            val after = line.drop(m.range.last + 1).trimStart().substringBefore(' ').lowercase().trim(',', '.')
            val led = m.value.contains(' ')
            // "till friday" is when it comes back, and a "sunday market" is a place.
            before !in setOf("till", "until", "til", "by", "before", "next", "every", "each", "come", "for") && (led || after.isEmpty() || after[0].let { !it.isLetter() } || after in AFTER_DAY || before.isEmpty() && certain(after) != null)
        }?.let { m ->
            val ago = (today.dayOfWeek.value - DayOfWeek.valueOf(m.groupValues[1].uppercase()).value).mod(7).let { if (it == 0) 7 else it }
            return without(m) to ago
        }
        ISO_DATE.find(line)?.let { m ->
            val day = runCatching { LocalDate.parse(m.groupValues[1]) }.getOrNull()?.takeIf { it <= today } ?: return without(m) to 0
            return without(m) to ChronoUnit.DAYS.between(day, today).toInt().coerceAtMost(3650)
        }
        WRITTEN_DATE.find(line)?.let { m ->
            val (a, b, c) = m.groupValues.drop(1).let { if (it[0].isEmpty()) listOf(it[3], it[4], "") else it.take(3) }
            val year = c.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
            // 3/4 is March or April depending on where someone lives, so the one that was last is meant.
            val day = listOf(b to a, a to b).mapNotNull { (month, day) ->
                runCatching { LocalDate.of(year ?: today.year, month.toInt(), day.toInt()) }.getOrNull()?.let { if (it > today && year == null) it.minusYears(1) else it }
            }.filter { it <= today }.maxOrNull()
            return without(m) to (day?.let { ChronoUnit.DAYS.between(it, today).toInt().coerceAtMost(3650) } ?: 0)
        }
        (DATE.find(line) ?: DATE_BACKWARDS.find(line))?.let { m ->
            val (a, b, inYear) = m.destructured
            val day = a.toIntOrNull() ?: b.toIntOrNull() ?: return line to 0
            val name = if (a.toIntOrNull() == null) a else b
            val month = MONTHS.indexOfFirst { name.lowercase().startsWith(it) } + 1
            if (inYear.isNotEmpty()) runCatching { LocalDate.of(inYear.toInt(), month, day) }.getOrNull()?.takeIf { it <= today }?.let { return without(m) to ChronoUnit.DAYS.between(it, today).toInt().coerceAtMost(3650) }
            latest(today, month, day)?.let { return without(m) to ChronoUnit.DAYS.between(it, today).toInt() }
        }
        ON_THE.find(line)?.let { m ->
            latest(today, 0, m.groupValues[1].toInt())?.let { return without(m) to ChronoUnit.DAYS.between(it, today).toInt() }
        }
        return line to 0
    }

    /** The last time it was this day of the month, or of this [month] when that isn't 0. */
    private fun latest(today: LocalDate, month: Int, day: Int): LocalDate? =
        generateSequence(today) { it.minusDays(1) }.take(366).firstOrNull { it.dayOfMonth == day && (month == 0 || it.monthValue == month) }

    // ---- "I have 500 in cash", "bkash balance is 1200" ----

    private fun count(line: String): ParseResult.Count? {
        val cut = parts(readable(line))
        // "wallet 8 bkash 21"
        val flat = cut.flatMap { it.tokens }.let { all -> if (all.size >= 4 && all.count { it.account != null } == all.size / 2 - 1) all.map { if (it.word == "wallet" || it.word == "pocket") Token(it.text, account = book.cash) else it } else all }
        if (flat.size >= 4 && PAIRS.matches(Line(flat).text)) flat.chunked(2).map { (p, n) -> p.account!! to n.amount!! }.let { all -> if (all.distinctBy { it.first }.size == all.size) return ParseResult.Count(all) }
        // "checked bkash, there is 12"
        val parts = if (cut.size == 2 && !cut[0].priced && cut[0].tokens.any { it.word == "checked" || it.word == "counted" }) listOf(Part(cut.flatMap { it.tokens }, false)) else cut
        val lines = parts.map { Line(it.tokens) }
        val places = lines.mapIndexed { i, l ->
            if (l.tokens.count { it.amount != null } != 1 || l.tokens.count { it.account != null } != 1 && !l.has(ON_ME)) return null
            // "cash 85" alone says how much there is, but "3 bus, cash 85" doesn't start like that.
            if (COUNTS.none { l.has(it) } && !(i > 0 && l.has(ALSO_COUNTS))) return null
            val amount = l.tokens.first { it.amount != null }
            if (amount.plus) return null
            (l.tokens.firstNotNullOfOrNull { it.account } ?: book.cash) to amount.amount!!
        }
        return ParseResult.Count(places).takeIf { places.isNotEmpty() && places.distinctBy { it.first }.size == places.size }
    }

    // ---- "120 dinner split 3", "120 dinner split with sam and ali", "120 dinner, friends owe 80" ----

    /** Either how many people share it, their names, or a fixed amount that is still to come. */
    private class Split(val people: Int = 0, val names: List<String> = emptyList(), val owed: String? = null)

    private fun takeSplit(text: String): Pair<String, Split>? {
        // "split a 60 dollar taxi with sam" is the same as "a 60 dollar taxi split with sam".
        // "lunch 120 with sam, we split it" says it the other way around.
        val line = (SPLIT_FIRST.find(text)?.let { m -> "${m.groupValues[1]} split ${m.groupValues[2]}" }
            ?: SPLIT_LAST.find(text)?.takeIf { m -> m.groupValues[2].split(NAMES).all { n -> n.isNotBlank() && n.trim().split(" ").size <= 2 && (n.trim().lowercase() in people || n.trim().lowercase().split(" ").all { builtIn(it) == null }) } }?.let { m -> "${m.groupValues[1]}${m.groupValues[3]} split with ${m.groupValues[2]}" }
            ?: text).replace(SPLIT_IT, "$1")
        OWED.find(line)?.let { m ->
            val names = m.groupValues[1].split(NAMES).map { it.trim() }.filter { it.isNotEmpty() }
            if (line.removeRange(m.range).any { it.isDigit() }) return line.removeRange(m.range) to Split(names = names, owed = m.groupValues[2])
        }
        val m = SPLIT.find(line) ?: return null
        val count = m.groupValues[2].toIntOrNull()
        var rest = m.groupValues[3]
        // A banana split and a shared taxi are not bills to share.
        val sharing = m.groupValues[1].isNotEmpty() || count != null || rest.isBlank()
        if (!sharing || line.removeRange(m.range).none { it.isDigit() }) return null
        if (count != null) {
            rest = rest.replace(Regex("^\\s*(ways|way|people|friends|others|persons|of us)\\b", I), "")
            return line.removeRange(m.range) + " " + rest to Split(people = if (m.groupValues[1].lowercase() == "with") count + 1 else count)
        }
        // A place named after the friends says where the money came from: "split with sam paypal".
        val pieces = rest.split(" ").filter { it.isNotEmpty() }
        val low = pieces.map { it.lowercase().trim(',', '.') }
        val at = pieces.indices.firstOrNull { it > 0 && places.find(low, it) != null }
        val from = at?.let { i -> if (low[i - 1] in setOf("from", "with", "using", "by", "via")) i - 1 else i }
        val place = from?.let { pieces.drop(it).joinToString(" ") }.orEmpty()
        val names = (from?.let { pieces.take(it) } ?: pieces).joinToString(" ").split(NAMES).map { it.trim().trim('.', '!').removePrefix("my ") }
            .filter { it.isNotEmpty() && it.lowercase() !in setOf("friends", "a friend", "friend", "me", "everyone", "us") }
        return line.removeRange(m.range) + " " + place to Split(people = if (names.isEmpty()) 2 else names.size + 1, names = names)
    }

    /** What [Shares] heard, as entries. Null when what is left isn't one thing that was paid for. */
    private fun sharedOut(found: Shares.Found): List<Entry>? {
        val friends = found.names.map { n -> people[n.lowercase()] ?: n.removePrefix("my ").replaceFirstChar { it.uppercase() } }
        if (found.mine != null) {
            val minor = money.parse(found.mine.toPlainString()) ?: return null
            val note = noteOf(Line(tokenize(readable(found.rest))))
            worked = true
            val spent = categoryFor(note)
            return listOf(Entry(Kind.BORROW, minor, book.cash, person = friends[0]), Entry(Kind.EXPENSE, minor, book.cash, category = spent, note = note)).takeIf { note.isNotEmpty() } ?: listOf(Entry(Kind.OLD_DEBT, minor, book.cash, person = friends[0]))
        }
        val paid = runCatching { parseLine(found.rest) }.getOrNull()?.singleOrNull()?.takeIf { it.kind == Kind.EXPENSE && it.paidBack == 0L } ?: return null
        val owed = found.owed?.let { money.parse(it.toPlainString()) } ?: (paid.amount / found.people * (found.people - 1))
        if (owed <= 0 || owed > paid.amount) return null
        worked = true
        // Four shared it and two are named: the others are friends.
        val unnamed = if (found.owed == null && friends.isNotEmpty()) found.people - 1 - friends.size else 0
        if (unnamed <= 0) return shared(paid, owed, friends.ifEmpty { listOf(FRIENDS) })
        val each = paid.amount / found.people
        return shared(paid.copy(amount = paid.amount - each * unnamed), each * friends.size, friends) + shared(paid.copy(amount = each * unnamed), each * unnamed, listOf(FRIENDS))
    }

    private fun share(rest: String, split: Split): List<Entry> {
        val paid = parseLine(rest).singleOrNull()?.takeIf { it.kind == Kind.EXPENSE && it.paidBack == 0L } ?: throw Unreadable("I can only split one thing at a time.")
        val whole = paid.amount
        val friends = split.names.map { n -> people[n.lowercase()] ?: n.replaceFirstChar { it.uppercase() } }.ifEmpty { listOf(FRIENDS) }
        val owed = when {
            split.owed != null -> money.parse(split.owed.trim()) ?: throw Unreadable("How much do they owe?")
            split.people in 2..50 -> whole / split.people * (split.people - 1)
            else -> throw Unreadable("How many people share it?")
        }
        if (owed <= 0 || owed > whole) throw Unreadable("They can't owe more than you paid.")
        return shared(paid, owed, friends)
    }

    // ---- Cutting a line into the things it mentions ----

    /** Takes out currency signs, and stops at money the book isn't kept in. */
    private fun readable(text: String): String {
        val line = text.replace(money.symbol.takeIf { s -> s.none { it.isLetter() } } ?: "/-", " ").replace("/-", " ")
            .let { if (money.symbol == "R$") it.replace("R$", " ", ignoreCase = true) else it }
        val sign = line.firstOrNull { Character.getType(it) == Character.CURRENCY_SYMBOL.toInt() }
        if (sign != null) {
            if (money.code == Currencies.CAPS) return line.filter { Character.getType(it) != Character.CURRENCY_SYMBOL.toInt() }
            throw Unreadable("You're counting in ${Currencies.name(money.code, java.util.Locale.ENGLISH)}, so I can't add $sign.")
        }
        FOREIGN.findAll(line).map { it.groupValues[1].lowercase() }.firstOrNull { it in words.foreign }?.let {
            throw Unreadable("You're counting in ${Currencies.name(money.code, java.util.Locale.ENGLISH)}. How much is that in your money?")
        }
        return line
    }

    private class Part(val tokens: List<Token>, val and: Boolean) {
        val priced = tokens.any { it.amount != null }
    }

    private fun parts(line: String): List<Part> {
        // A comma inside a number belongs to it. Any other comma separates two things.
        val out = mutableListOf<Part>()
        var from = 0
        var and = false
        // "chatgpt plus 20" is one thing, "coffee 5 plus tea 2" is two.
        val cuts = CUT.findAll(line).filter { c -> "plus" !in c.value.lowercase() || line.take(c.range.first).any { it.isDigit() } }
        for (cut in cuts.toList() + listOf(null)) {
            val tokens = tokenize(line.substring(from, cut?.range?.first ?: line.length))
            if (tokens.isNotEmpty()) out += Part(tokens, and)
            and = cut?.value?.trim()?.lowercase() in setOf("and", "&")
            from = (cut?.range?.last ?: 0) + 1
        }
        return out
    }

    /** "coffee" or "bought claude": what it was is clear, but not the price. */
    private fun priceless(line: String, daysAgo: Int): ParseResult? {
        val parts = parts(readable(line))
        val tokens = parts.flatMap { it.tokens }
        // "grabbed 3 sandwiches" says how many, not how much.
        val many = ONLY_COUNTS.matchEntire(line.trim())?.groupValues?.get(2)?.lowercase()?.takeIf { it !in words.currency && it !in words.units && it !in NOT_THINGS }
        if (many != null && tokens.none { it.marked }) {
            val note = noteOf(Line(tokens.filter { it.amount == null }))
            if (note.isNotEmpty()) return categoryFor(note).let { ParseResult.Missing(note, accountFor(tokens, note, it, 0).first, it, daysAgo) }
        }
        if (tokens.any { it.amount != null }) return null
        if (tokens.none { t -> t.text.any { it.isLetter() } } || HELLO.containsMatchIn(line)) throw Unreadable("Try something like “coffee ${Currencies.example(money.code)}”.")
        val priced = parts.map { Part(priced(it.tokens), it.and) }
        if (priced.all { it.priced }) return null
        val note = noteOf(Line(tokens))
        // "got paid" and "paid the card" name no thing, but the sum is all that is missing.
        if (note.isEmpty() && tokens.size < 2) throw Unreadable("How much was it?")
        val category = categoryFor(note)
        // "you're useless" and "donated blood and got a free juice" are said, not bought.
        if (note.split(" ").size > 3 && !BUYING.containsMatchIn(line) || category == null && SAYING.containsMatchIn(line)) throw Unreadable("I don't see what to write down there. Try something like “coffee ${Currencies.example(money.code)}”.")
        return ParseResult.Missing(note, accountFor(tokens, note, category, 0).first, category, daysAgo)
    }

    /** "delivery 2" or "a 1 fee" adds to what came before. "parking fees 20" is its own thing. */
    private fun onlyExtra(tokens: List<Token>) = tokens.any { it.word in words.extras } && tokens.any { it.amount != null } &&
        tokens.all { it.amount != null || it.word in words.extras || it.word in EDGES || it.word in EXTRA_KINDS || it.account != null }

    private fun parseLine(text: String): List<Entry> {
        val line = readable(text)
        var parts = parts(line).filter { it.tokens.isNotEmpty() }
        // "ate out, 19" gives its own price, so last time's isn't needed.
        val said = parts.any { p -> p.priced && noteOf(Line(p.tokens)).isEmpty() }
        if (!said && (parts.size > 1 || parts.none { it.priced })) parts = parts.map { Part(priced(it.tokens), it.and) }
        if (parts.none { it.priced }) throw Unreadable("How much was it?")
        // "2 shirts and 3 pants for 50": the first number only counts.
        val end = parts.last().tokens
        if (parts.size > 1 && end.count { it.amount != null } == 2 && end.indices.any { end[it].amount != null && likePrice(end, it) >= 2 })
            parts = parts.mapIndexed { i, p -> if (i < parts.lastIndex && p.tokens.count { it.amount != null } == 1 && justCounts(p.tokens)) Part(p.tokens.map { if (it.amount != null) Token(it.text) else it }, p.and) else p }
        // "Paid both with my card" is about everything before it.
        val everywhere = parts.filterIndexed { i, p -> !p.priced && (i > 0 || p.tokens.any { it.word == "expenses" }) && p.tokens.any { it.account != null } && noteOf(Line(p.tokens)).split(" ").all { it.lowercase() in GENERAL } }
        val all = everywhere.firstOrNull()?.takeIf { parts.count { it.priced } > 1 }?.tokens?.firstNotNullOf { it.account }
        if (all != null) parts = parts.filter { it !in everywhere }.map { p -> if (p.priced && p.tokens.none { it.account != null }) Part(p.tokens + listOf(Token("with"), Token(book.name(all), account = all)), p.and) else p }
        // "3 expenses: 150 dollars for shirts, 230 dollars for shoes": the 3 only counts.
        if (parts.size > 1 && parts.drop(1).any { p -> p.tokens.any { it.marked } } && parts.first().tokens.let { t -> t.none { it.marked } && t.count { it.amount != null } == 1 && justCounts(t) })
            parts = listOf(parts.first().let { p -> Part(p.tokens.map { if (it.amount != null) Token(it.text) else it }, p.and) }) + parts.drop(1)
        // "I took 2 rides, one cost 45 and the second was 62": each of those is a ride.
        val heading = parts.first().takeIf { p -> parts.size > 2 && parts.drop(1).none { !it.priced && noteOf(Line(it.tokens)).isNotEmpty() } && parts.drop(1).count { it.tokens.isNotEmpty() && it.priced } >= 2 && (!p.priced || p.tokens.count { it.amount != null } == 1 && justCounts(p.tokens)) }
        if (heading != null && parts.drop(1).filter { it.priced }.all { p -> Line(p.tokens).minus(PLACE).minus(PRICE).tokens.all { it.word in ONE_OF_THEM || it.word in EDGES || it.word in setOf("paid", "charged", "both") } }) {
            val what = noteOf(Line(heading.tokens.filter { it.amount == null }))
            parts = parts.drop(1).filter { it.priced }.map { p -> Part(p.tokens.filter { it.word !in ONE_OF_THEM } + what.split(" ").map { Token(it) }, false) }
        }
        // "I bought 3 books, the total was 45": the 3 only counts.
        val totalled = parts.drop(1).any { p -> p.priced && noteOf(Line(p.tokens)).isEmpty() && p.tokens.any { it.marked || it.word in TOTALS } }
        if (totalled) parts = parts.map { p -> if (p.tokens.count { it.amount != null } == 1 && justCounts(p.tokens) && p.tokens.none { it.marked }) Part(p.tokens.map { if (it.amount != null) Token(it.text) else it }, p.and) else p }
        parts = join(parts)
        if (parts.isEmpty()) throw Unreadable("How much was it?")
        val whole = parts.flatMapIndexed { i, p -> if (i > 0 && p.and) listOf(Token("and")) + p.tokens else p.tokens }
        alone = parts.size == 1
        if (parts.size == 1) return parsePart(whole)

        val continues = parts.drop(1).any { p -> comesBack(p.tokens) || onlyExtra(p.tokens) } && !comesBack(parts.first().tokens)
        if (continues) {
            // "5 coffee, got 50 from mom" cannot be a group payment: more came back than was paid.
            val joined = runCatching { parsePart(whole.filter { it.word != "and" }) }.getOrNull()
            if (joined != null && joined.none { it.paidBack > it.amount } && joined.size < parts.size) return joined
        }
        // "coffee 5 and lunch 12 with bkash" means both.
        val places = parts.map { p -> p.tokens.firstNotNullOfOrNull { it.account } }
        val shared = when {
            places.count { it != null } != 1 -> null
            places.last() != null && Line(parts.last().tokens).has(ENDS_WITH_PLACE) -> places.last()
            places.first() != null && Line(parts.first().tokens).has(STARTS_WITH_PLACE) -> places.first()
            else -> null
        }
        val entries = parts.map { p ->
            val named = shared != null && p.tokens.none { it.account != null }
            parsePart(if (named) p.tokens + listOf(Token("with"), Token(book.name(shared), account = shared)) else p.tokens)
        }
        // "books 15, 8 and 12, the total was 35" is said twice.
        val last = entries.last().singleOrNull()
        if (last != null && parts.last().tokens.any { it.word in SUM } && last.amount == entries.dropLast(1).flatten().sumOf { it.amount }) return entries.dropLast(1).flatten()
        return together(entries, parts)
    }

    /** Things said in one breath explain each other: "the same card", "the second one", "electricity 120 and water 45". */
    private fun together(all: List<List<Entry>>, parts: List<Part>): List<Entry> {
        val out = mutableListOf<Entry>()
        val bills = all.flatten().any { it.category?.base == Category.BILLS && UTILITY.containsMatchIn(it.note) }
        for ((i, some) in all.withIndex()) for (e in some) {
            val before = out.lastOrNull()?.takeIf { it.kind == e.kind }
            var now = e
            if (before != null && SAME_PLACE.containsMatchIn(Line(parts[i].tokens).text)) now = now.copy(account = before.account, picked = before.picked, note = now.note.replace(SAME_PLACE_NOTE, "").trim())
            if (now.kind == Kind.EXPENSE && now.category == null && before?.category != null && now.note.lowercase().split(" ").all { it in AGAIN || it in EDGES }) now = now.copy(category = before.category, note = before.note)
            if (now.kind == Kind.EXPENSE && bills && now.category?.base != Category.BILLS && PIPED.containsMatchIn(now.note)) now = now.copy(category = Category.BILLS)
            // "64 for everyone, Omar owes me 16 of it": the 16 is a piece of the 64.
            if (now.kind == Kind.LEND && before == null && out.lastOrNull()?.let { it.kind == Kind.EXPENSE && it.amount > now.amount } == true && PIECE.containsMatchIn(Line(parts[i].tokens).text))
                out[out.lastIndex] = out.last().let { it.copy(amount = it.amount - now.amount) }
            // "withdrew 100 and the atm took 3": the fee leaves the same place. "topped up bkash and bought airtime from it".
            val move = out.lastOrNull()?.takeIf { it.kind == Kind.TRANSFER }
            if (move != null && now.kind == Kind.EXPENSE && !now.picked) {
                if (FEE_WORD.containsMatchIn(Line(parts[i].tokens).text)) now = now.copy(account = move.account, category = Category.BILLS)
                else if (Regex(" from (?:it|there|that) ").containsMatchIn(Line(parts[i].tokens).text)) now = now.copy(account = move.toAccount!!, note = now.note.replace(Regex(" ?from (?:it|there|that)$"), ""), picked = true)
            }
            // "earned 27, 18 and 31"
            if (now.kind == Kind.EXPENSE && now.note.isEmpty() && out.lastOrNull()?.kind == Kind.INCOME && !Line(parts[i].tokens).has(ANY_DOING)) now = now.copy(kind = Kind.INCOME, category = null)
            // "sold 2 chairs 50 and the table for 60": the table was sold as well.
            if (now.kind == Kind.EXPENSE && out.lastOrNull()?.kind == Kind.INCOME && parts[0].tokens.any { it.word == "sold" } && !Line(parts[i].tokens).has(ANY_DOING)) now = now.copy(kind = Kind.INCOME, category = null)
            out += now
        }
        return out
    }

    /** Puts "milk, eggs" back together with "and bread for 14": something without a price belongs to its neighbour. */
    private fun join(parts: List<Part>): List<Part> {
        val out = mutableListOf<Part>()
        var waiting = emptyList<Token>()
        // "5 for coffee and cake": the cake belongs to what came before. "coffee 5, cake and tea 4": to what comes after.
        fun priceFirst(p: Part) = p.tokens.indexOfLast { it.amount != null } < p.tokens.indexOfLast { it.amount == null && it.account == null && it.word !in EDGES }
        parts.forEachIndexed { i, p ->
            val and = if (p.and) listOf(Token("and")) else emptyList()
            when {
                p.priced -> { out += Part(if (waiting.isEmpty()) p.tokens else waiting + and + p.tokens, p.and); waiting = emptyList() }
                out.isNotEmpty() && (priceFirst(out.last()) || i == parts.lastIndex || parts.drop(i).none { it.priced }) -> out[out.lastIndex] = Part(out.last().tokens + and + p.tokens, out.last().and)
                else -> waiting = if (waiting.isEmpty()) p.tokens else waiting + and + p.tokens
            }
        }
        return out
    }

    /** Adds the usual price to something named without one. */
    private fun priced(part: List<Token>): List<Token> {
        if (part.any { it.amount != null || isReturn(it) || it.word in words.extras }) return part
        val usual = prices[keyOf(noteOf(Line(part)))] ?: return part
        val place = if (part.any { it.account != null }) emptyList() else listOf(Token("with"), Token(book.name(usual.account), account = usual.account))
        return part + place + Token(money.plain(usual.amount), usual.amount)
    }

    private fun tokenize(part: String): List<Token> {
        val out = mutableListOf<Token>()
        var plus = false
        val pieces = part.trim().split(Regex("\\s+")).map { p -> p.trim(',', '!', '?', ':', '"', '(', ')', '=', ';', '\'').trimEnd('.', ',').let { if (it.length > 1 && it[0] == '.' && it[1].isDigit()) it else it.trimStart('.') } }.filter { it.isNotEmpty() }
        val low = pieces.map { it.lowercase() }
        var i = 0
        while (i < pieces.size) {
            val piece = pieces[i]
            val word = low[i]
            val next = low.getOrNull(i + 1)
            val long = longNames.firstOrNull { name -> name.indices.all { low.getOrNull(i + it)?.let { w -> if (it == name.lastIndex) w.removeSuffix("'s") else w } == name[it] } }
            if (long != null) {
                val name = long.joinToString(" ")
                out += Token(pieces.subList(i, i + long.size).joinToString(" "), pot = pots[name], person = if (pots[name] == null) people[name] else null)
                i += long.size
                continue
            }
            if ((word == "cash" || word == "cashed") && next == "out") { out += Token("cashout"); i += 2; continue }
            if (word == "cash" && next == "in" && (i == 0 || out.last().amount != null) && low.getOrNull(i + 2) != "hand") { out += Token("cashin"); i += 2; continue }
            BRANDS[if (next == null) word else "$word $next"]?.takeIf { next != null }?.let { out += Token(it); i += 2; continue }
            val place = places.find(low, i)
            if (place != null) {
                out += Token(pieces.subList(i, i + place.second).joinToString(" "), account = place.first)
                i += place.second
                continue
            }
            i++
            if (piece == "+") { plus = true; continue }
            val previous = out.lastOrNull()
            val multiplier = words.multipliers[word]
            if (word in anyMoney && (previous?.amount != null || pieces.getOrNull(i)?.first()?.isDigit() == true)) {
                if (previous?.amount != null) out[out.lastIndex] = Token(previous.text, previous.amount, previous.plus, marked = true)
                continue
            }
            if (multiplier != null && previous?.amount != null) {
                out[out.lastIndex] = Token(previous.text, checked(previous.amount.toBigDecimal() * multiplier.toBigDecimal()), previous.plus)
                continue
            }
            val match = number.matchEntire(word)
            val digits = match?.groupValues?.get(2).orEmpty()
            val phoneNumber = digits.length >= 10 && digits.startsWith("0")
            val value = if (phoneNumber) null else money.number(digits)
            if (match == null || value == null) {
                out += Token(piece)
            } else {
                val scale = if (match.groupValues[3] == "k") 1_000L else 1L
                val minor = checked(value.multiply(BigDecimal(scale)).movePointRight(money.scale))
                val signed = word != digits && match.groupValues[3] != "k"
                out += Token(digits, minor, plus || match.groupValues[1] == "+", marked = signed, decimal = value.stripTrailingZeros().scale() > 0)
                plus = false
            }
        }
        return out
    }

    private fun checked(minor: BigDecimal): Long =
        money.toMinor(minor.movePointLeft(money.scale)) ?: throw Unreadable("That's too much money for me!")

    /** "got 80", "80 back" or "sam gave 80" after something was paid for. "got a smoothie" isn't one. */
    private fun comesBack(tokens: List<Token>) = Line(tokens).has(COMING_BACK)

    private fun isReturn(t: Token) = t.amount == null && (t.word in words.back || t.word in words.received || t.word in words.gave)

    // ---- Ways of saying things that the owner corrected ----

    /** What kind of thing a sentence of this shape is, because the owner said so before. */
    private val shapes: Map<String, Char> = learned.keys.filter { it.startsWith(SHAPE) && it.length > 3 }.associate { it.drop(2) to it[1] }
    private var seen: MutableList<String>? = null

    /** "oga dashed me 50" becomes "oga dashed me #": sums, places, people and things can be any others next time. */
    private fun shapeOf(tokens: List<Token>): String? {
        val words = tokens.mapIndexed { i, t -> when {
            t.amount != null -> "#"
            t.account != null -> "@"
            // "Flexed Kofi 40": of two strange words, the one that is written like a name is the name.
            isSomeone(tokens, i) && !(t.person == null && t.word !in FIRST_NAMES && t.word !in SOMEONE && !t.text.startsCapital() && i < tokens.lastIndex && isSomeone(tokens, i + 1)) -> "%"
            certain(t.word) != null || Words.world(t.word) != null -> "~"
            else -> t.word
        } }.fold(emptyList<String>()) { all, w -> if (w == "~" && all.lastOrNull() == "~") all else all + w }
        // "Coffee 5" says nothing about how somebody talks.
        return words.takeIf { it.count { w -> w == "#" } == 1 && it.any { w -> w.length > 2 && w !in EDGES } }?.joinToString(" ")
    }

    /** The key to remember when [text] turned out to be something of another [kind]. Null when there is nothing to learn from it. */
    fun shapeToLearn(text: String, kind: Kind): String? {
        val letter = LETTERS.entries.find { it.value == kind }?.key ?: return null
        val found = mutableListOf<String>()
        seen = found
        runCatching { parse(text) }
        seen = null
        return found.distinct().singleOrNull()?.let { "$SHAPE$letter$it" }
    }

    /** Every key a shape may have been remembered under, so that a new correction replaces the old one. */
    fun shapeKeys(key: String): List<String> = LETTERS.keys.map { "$SHAPE$it${key.drop(2)}" }

    // ---- One thing ----

    private fun parsePart(all: List<Token>): List<Entry> {
        val tokens = onlyThePrice(times(all))
        if (seen != null || shapes.isNotEmpty()) shapeOf(tokens)?.let { shape ->
            seen?.add(shape)
            shapes[shape]?.let { kind -> runCatching { build(kind, Line(tokens)) }.getOrNull()?.takeIf { it.amount > 0 && it.kind == LETTERS[kind] }?.let { return listOf(it) } }
        }
        val alone = alone.also { alone = false }
        val ruled = runCatching { byRule(tokens) }
        val problem = ruled.exceptionOrNull()
        if (problem != null && problem !is WhoIsIt) throw problem
        // The rules know exact wordings. What was learned from thousands of sentences covers the rest.
        val rule = ruleOf(onlyThePrice(tokens), ruled) ?: return ruled.getOrThrow()
        val best = sense?.of(clues(onlyThePrice(tokens), rule))?.first()
        if (alone && rule != '?' && best != null && best.second < SURE_ENOUGH && best.first != rule) unsure(tokens, rule)
        val kind = best?.takeIf { it.second >= SURE_ENOUGH }?.first ?: return ruled.getOrThrow().map { kindOf(it, tokens) }
        // A thing with a price and no verb at all was bought: "thank you cards 7", "apartment deposit 1000".
        if (rule == 'E' && kind != 'E' && Line(tokens).let { !it.has(ANY_DOING) && it.tokens.any { t -> certain(t.word) != null || t.word == "deposit" } }) return ruled.getOrThrow()
        // "A jerrycan 5" and "got a spare key cut 3.50": something with a price was bought, however strange its name.
        if (rule == 'E' && kind == 'I' && Line(tokens).has(PLAIN_THING) && tokens.none { it.word.removeSuffix("s") in INCOMING }) return ruled.getOrThrow().map { kindOf(it, tokens) }
        // "Tuk tuk to the old town 3" names something that is paid for, and says nothing about money coming in.
        if (rule == 'E' && kind == 'I' && tokens.none { it.word.removeSuffix("s") in INCOMING || it.word in words.received || it.word in GETTING } && categoryFor(tokens.filter { it.amount == null && it.account == null }.joinToString(" ") { it.word }) != null) return ruled.getOrThrow().map { kindOf(it, tokens) }
        // "cashback 5 on visa": it starts by saying what it is.
        if (rule == 'I' && tokens.firstOrNull { it.amount == null }?.word.let { it in words.income && it != "refunded" }) return ruled.getOrThrow()
        if (kind == rule || rule == '?') return ruled.getOrThrow().map { kindOf(it, tokens) }
        return build(kind, Line(onlyThePrice(tokens)))?.takeIf { it.amount > 0 }?.let(::listOf) ?: ruled.getOrThrow()
    }

    /** What the rules make of a part with one amount, as a letter, or null when it's not for the learned part to judge. */
    private fun ruleOf(tokens: List<Token>, ruled: Result<List<Entry>>): Char? {
        if (tokens.count { it.amount != null } != 1 || tokens.any { it.pot != null }) return null
        val e = ruled.getOrNull() ?: return 'W'
        val only = e.singleOrNull() ?: return null
        if (only.paidBack != 0L || only.fee != 0L) return null
        return when (only.kind) {
            Kind.EXPENSE -> 'E'; Kind.INCOME -> 'I'; Kind.TRANSFER -> 'T'; Kind.LEND -> 'L'; Kind.REPAY -> 'R'; Kind.BORROW -> 'B'; Kind.PAY_BACK -> 'P'; Kind.OLD_DEBT -> 'D'; else -> null
        }
    }

    /** Everything about a sentence that says what kind of thing happened, with names and sums taken out. */
    private fun clues(tokens: List<Token>, rule: Char): Set<String> {
        val raw = tokens.map { t -> when { t.amount != null -> if (t.plus) "+#" else "#"; t.account != null -> placeMark(t); else -> t.word } }
        val seq = tokens.mapIndexed { i, t -> when {
            t.amount != null || t.account != null -> raw[i]
            isSomeone(tokens, i) -> "P"
            t.word in setOf("he", "she", "they") -> "they"
            t.word in setOf("him", "her", "them") -> "them"
            t.word in setOf("we", "i") -> "i"
            t.word in setOf("us", "me") -> "me"
            certain(t.word) != null || t.word !in FIRST_NAMES && Words.world(t.word) != null -> "thing"
            else -> t.word
        } }.let { listOf("^") + it + "$" }
        val out = LinkedHashSet<String>()
        out += "rule $rule"
        raw.forEach { out += "w $it"; out += "rule $rule $it" }
        // "Reimbursed" was never in a rule, but it means about the same as "repaid".
        val like = tokens.mapIndexedNotNull { i, t -> if (seq[i + 1] == t.word && t.word !in EDGES) Meaning.like(t.word)?.let { i to it } else null }
        val sum = tokens.indexOfFirst { it.amount != null }
        for ((i, l) in like) { out += "like $l"; out += if (i < sum) "like $l before" else "like $l after" }
        for (n in 2..4) seq.windowed(n).forEach { out += it.joinToString(" ") }
        for (i in seq.indices) for (j in i + 2..minOf(i + 5, seq.lastIndex)) out += "${seq[i]} .. ${seq[j]}"
        val at = seq.indexOfFirst { it.endsWith("#") }
        seq.forEachIndexed { i, w -> out += (if (i < at) "before " else "after ") + w }
        out += "start ${seq.getOrNull(1)}"
        out += "has thing ${"thing" in seq} P ${"P" in seq} @ ${seq.any { it.startsWith("@") }}"
        return out
    }

    private fun placeMark(t: Token) = when { t.account == book.cash -> "@cash"; t.account == book.first(AccountType.SAVINGS)?.id -> "@savings"; t.account in credit -> "@credit"; else -> "@" }

    /** A known person, a word for someone, or a word that isn't in the dictionary and stands where a name would. */
    private fun isSomeone(tokens: List<Token>, i: Int): Boolean {
        val t = tokens[i]
        // Neither is a dish, unless people are called that too.
        val written = t.word.removeSuffix("'s") in ALSO_NAMES && t.text.startsCapital() && (Words.world(t.word) == null && Words.shop(t.word) == null || i > 0 && tokens[i - 1].word !in setOf("at", "from", "in", "on", "the", "a", "some"))
        if (t.person == null && t.word !in FIRST_NAMES && !written && tokens.getOrNull(i - 1)?.word !in BEFORE_NAMES && Words.world(t.word) != null) return false
        // A misspelled "internet" is no person.
        if (t.person == null && t.text.firstOrNull()?.isUpperCase() != true && words.nearly(t.word) != null && t.word !in FIRST_NAMES) return false
        if (t.person != null || t.word in SOMEONE || t.word.removeSuffix("'s") in SOMEONE) return true
        if (t.amount == null && t.account == null && (t.word.removeSuffix("'s").let { it in FIRST_NAMES } || written)) return true
        // A capital in the middle of a sentence is a name, unless it's a shop or a thing.
        if (i > 0 && t.text.startsCapital() && t.text.any { it.isLowerCase() } && t.amount == null && t.account == null && certain(t.word) == null && t.word !in EDGES && t.word !in words.currency &&
            (tokens.getOrNull(i - 1)?.word in BEFORE_NAMES || Words.shop(t.word) == null) && t.word !in DAYS && t.word !in words.filler) return true
        if (t.amount != null || t.account != null || t.word in EDGES || t.word.any { !it.isLetter() && it != '\'' } || certain(t.word) != null || Words.shop(t.word) != null) return false
        val clean = t.word.removeSuffix("'s")
        return clean.length > 2 && '\'' !in clean && !Meaning.knows(clean) && !Meaning.knows(clean.removeSuffix("s")) && tokens.getOrNull(i - 1)?.word.let { it == null || it in BEFORE_NAMES || it in SOMEONE } 
    }

    /** Who a sentence is about, wherever the name stands. */
    private fun someone(tokens: List<Token>): String? {
        tokens.firstNotNullOfOrNull { it.person }?.let { return it }
        val at = tokens.indices.filter { isSomeone(tokens, it) }
        // "my colleague Tunde" is Tunde, and "my cousin" is Cousin.
        val named = at.filter { tokens[it].word.removeSuffix("'s") !in SOMEONE }
        // "bummed 7 off Jack" has two words it doesn't know, and only one of them looks like a name.
        fun likely(i: Int): Int {
            val t = tokens[i]; val clean = t.word.removeSuffix("'s")
            return (if (clean in FIRST_NAMES || clean in ALSO_NAMES) 4 else 0) + (if (t.text.startsCapital()) if (i > 0) 3 else 1 else 0) + (if (tokens.getOrNull(i - 1)?.word in BEFORE_NAMES) 2 else 0) - (if (clean.endsWith("ed") || clean.endsWith("ing")) 2 else 0)
        }
        if (named.isEmpty() && at.all { tokens[it].word in VAGUE }) return null
        val i = named.maxByOrNull { likely(it) * 100 - it }?.takeIf { named.size == 1 || at.size == named.size || likely(it) >= 3 } ?: at.firstOrNull() ?: return null
        val more = if (named.isEmpty()) emptyList() else (i + 1 until tokens.size).takeWhile { it in named }.take(1)
        return (listOf(i) + more).joinToString(" ") { tokens[it].text.removeSuffix("'s").removeSuffix("\u2019s").replaceFirstChar(Char::uppercase) }
    }

    /** Two readings that are about as likely: better to ask than to guess, if both make sense. */
    private fun unsure(tokens: List<Token>, rule: Char) {
        if (rule == 'E' && tokens.any { it.word == "fee" || it.word == "fees" }) return
        val (a, b) = sense!!.of(clues(tokens, rule)).take(2)
        // "thank you cards 7" is about cards, whatever the other words are.
        if (rule == 'I' && tokens.any { it.word in words.income }) return
        if (rule == 'E' && someone(tokens) == null && categoryFor(noteOf(Line(tokens))) != null) return
        if (a.second + b.second < 0.7 || b.second < 0.2 || a.first == 'C' || b.first == 'C') return
        val l = Line(tokens)
        val both = listOf(a, b).map { (kind, _) -> runCatching { build(kind, l) }.getOrNull() ?: return }
        if (both[0].kind != both[1].kind) throw Either(both)
    }

    private class Either(val entries: List<Entry>) : Exception()
    private var alone = false

    /** "sent my grandson 25" is for someone, so it's giving when nothing says what it bought. */
    private fun kindOf(e: Entry, tokens: List<Token>): Entry =
        if (e.kind == Kind.EXPENSE && e.category == null && Line(tokens).has(GAVE_SOMEONE) && someone(tokens) != null) (if (e.note.lowercase() in Words.FAMILY) e.copy(category = Category.GIVING, person = e.note.replaceFirstChar { it.uppercase() }, note = "") else e.copy(category = Category.GIVING)) else e

    private class CountIt(val account: Long, val amount: Long) : Exception()

    /** Makes the entry the learned part says it is. Null when a piece it needs is missing. */
    private fun build(kind: Char, l: Line): Entry? {
        val t = l.tokens.first { it.amount != null }
        val amount = t.amount!!
        val places = l.tokens.mapNotNull { it.account }.distinct()
        val place = places.firstOrNull()
        val account = place ?: book.usual
        fun loan(k: Kind, question: String, joiner: String) = Entry(k, amount, account, person = someone(l.tokens) ?: throw WhoIsIt(question, joiner), picked = place != null)
        return when (kind) {
            'E' -> expenses(l.tokens).singleOrNull()
            'I' -> {
                val note = noteOf(l.minus(PLACE).minus(INCOME_WORDS).minus(PRICE))
                Entry(Kind.INCOME, amount, place ?: payer.incomeAccount(note) ?: book.usual, note = note, picked = place != null)
            }
            'L' -> loan(Kind.LEND, "Who did you lend it to?", "to")
            'R' -> loan(Kind.REPAY, "Who paid you back?", "from")
            'B' -> loan(Kind.BORROW, "Who did you borrow it from?", "from")
            'P' -> loan(Kind.PAY_BACK, "Who did you pay back?", "to")
            'D' -> loan(Kind.OLD_DEBT, "Who do you owe it to?", "to").copy(account = book.usual, picked = false)
            // Money with someone's name on it went to them, not to another account.
            'T' -> if (places.size < 2 && someone(l.tokens) != null) null else moved(l, amount, places)
            'C' -> throw CountIt(place ?: if (AT_HAND.containsMatchIn(l.text)) book.cash ?: return null else return null, amount)
            else -> null
        }
    }

    private fun moved(l: Line, amount: Long, places: List<Long>): Entry? {
        val cash = book.cash
        val bank = book.first(AccountType.BANK)?.id ?: book.first(AccountType.WALLET)?.id
        val target = l.slot(INTO_PLACE)?.firstNotNullOfOrNull { it.account }
        val source = l.slot(OUT_OF_PLACE)?.firstNotNullOfOrNull { it.account }
        val savings = book.first(AccountType.SAVINGS)?.id
        val to = target ?: places.singleOrNull()?.takeIf { it == savings && source == null } ?: places.firstOrNull { it != source && source != null } ?: if (source == null && places.isEmpty() || source != null && source != cash) cash else bank
        val from = source ?: places.firstOrNull { it != to } ?: if (to != bank) bank else cash
        if (from == null || to == null || from == to) return null
        return Entry(Kind.TRANSFER, amount, from, toAccount = to)
    }

    /** Leaves one number when the others only say how many, or are added up by the last: "sold 3 candles 45", "3 each way, so 6 altogether". */
    private fun onlyThePrice(tokens: List<Token>): List<Token> {
        val numbers = tokens.indices.filter { tokens[it].amount != null }
        if (numbers.size < 2) return tokens
        fun keep(i: Int) = tokens.mapIndexedNotNull { j, t -> if (t.amount == null || j == i) t else null }
        numbers.lastOrNull { i -> tokens.getOrNull(i + 1)?.word in SUM || tokens.getOrNull(i - 1)?.word in SUM }?.let { i -> if (tokens[i].amount!! >= numbers.maxOf { tokens[it].amount!! }) return keep(i) }
        val first = numbers[0]
        if (numbers.size == 2 && tokens.getOrNull(first - 1)?.word in setOf("sold", "bought", "got", "sell") && justCounts(tokens) && tokens[first + 1].word.endsWith("s") && tokens[first + 1].word !in words.currency)
            return tokens.mapIndexed { j, t -> if (j == first) Token(t.text) else t }
        return tokens
    }

    /** For teaching: the clues of a sentence with one sum in it. */
    internal fun cluesOf(text: String): Pair<Set<String>, String?>? {
        val tokens = times(tokenize(readable(takeDay(takeTime(tidy(text)).first, LocalDate.of(2024, 1, 1)).first.replace(",", " "))))
        val rule = ruleOf(tokens, runCatching { byRule(tokens) }) ?: return null
        return clues(tokens, rule) to someone(tokens)
    }

    private fun byRule(all: List<Token>): List<Entry> {
        val tokens = onlyThePrice(all)
        val entries = held(tokens)?.let(::listOf) ?: run {
            val l = Line(tokens)
            val single = tokens.count { it.amount != null } == 1
            (if (single) onCredit(l) ?: owing(l)?.let(::listOf) else null)
                ?: transfer(l)?.let(::listOf)
                ?: groupPayment(tokens)?.let(::listOf)
                ?: (if (single) loan(l)?.let(::listOf) ?: income(l)?.let(::listOf) else null)
                ?: expenses(tokens)
        }
        if (entries.any { it.amount <= 0 }) throw Unreadable("The amount can't be zero.")
        return entries
    }

    /** "3 shirts 15 each" and "3 x 15" cost 45. */
    private fun times(tokens: List<Token>): List<Token> {
        val numbers = tokens.indices.filter { tokens[it].amount != null }
        if (numbers.size != 2) return tokens
        val (a, b) = numbers
        val each = tokens.indexOfFirst { it.word == "each" || it.word == "apiece" }
        // "3 x 15" and "4 beers x 5".
        val cross = b - 1
        val x = cross > a && tokens[cross].word in setOf("x", "*", "×")
        if (each < b && !x) return tokens
        val (how, price) = if (x && tokens[a].marked) b to a else a to b
        val count = tokens[how].text.replace(",", "").toBigDecimalOrNull() ?: return tokens
        if (count > BigDecimal(1000)) return tokens
        val total = checked(count * tokens[price].amount!!.toBigDecimal())
        return tokens.mapIndexedNotNull { i, t ->
            when (i) {
                price -> Token(money.plain(total), total, marked = true)
                how -> if (x && b == a + 2) null else Token(t.text)
                each -> null
                else -> if (x && i == cross) null else t
            }
        }
    }

    // ---- "prize money sam 500", "got 5000 for prize money" ----

    /** "move 200 from company a to company b", "company a to my bank 200", "put 50 from cash into the trip": from where, to where. */
    private fun betweenPots(tokens: List<Token>): Pair<Long, Long>? {
        val ends = tokens.indices.filter { tokens[it].pot != null || tokens[it].account != null }
        if (ends.size != 2) return null
        fun place(i: Int) = tokens[i].pot ?: tokens[i].account!!
        fun before(i: Int) = tokens.take(i).lastOrNull { it.word !in setOf("my", "the", "our", "own") }?.word
        val moved = tokens.any { it.word in MOVED }
        val to = ends.singleOrNull { before(it) in setOf("to", "into", "onto") } ?: ends.singleOrNull { moved && before(it) == "in" } ?: return null
        val from = ends.single { it != to }
        if (!moved && before(from) != "from" && tokens.take(from).any { it.amount == null }) return null
        return (place(from) to place(to)).takeIf { it.first != it.second }
    }

    private fun held(tokens: List<Token>): Entry? {
        val pot = tokens.firstNotNullOfOrNull { it.pot } ?: return null
        val amount = tokens.singleOrNull { it.amount != null } ?: throw Unreadable("Add one amount at a time for ${book.name(pot)}.")
        betweenPots(tokens)?.let { (from, to) -> return book.move(amount.amount!!, from, to) }
        val cameIn = amount.plus || tokens.any { it.word in words.received || it.word in words.income || it.word in setOf("sent", "deposited") && it != tokens.first() }
        // "From bKash" is where it went through: that balance changes too.
        val through = tokens.firstNotNullOfOrNull { it.account }
        if (cameIn) return Entry(Kind.HELD_IN, amount.amount!!, pot, paidBackAccount = through, picked = through != null)
        val name = tokens.firstNotNullOfOrNull { it.person }
            ?: noteOf(Line(tokens.filter { it.pot == null && it.amount == null && it.account == null && !isReturn(it) && it.word !in words.lend })).replaceFirstChar { it.uppercase() }
        return Entry(Kind.HELD_OUT, amount.amount!!, pot, person = name.ifEmpty { null }, paidBackAccount = through, picked = through != null)
    }

    // ---- "bought rice for 50 on credit from karim", "leo paid for my lunch 12" ----

    private fun onCredit(l: Line): List<Entry>? {
        val amount = l.tokens.first { it.amount != null }.amount!!
        val (who, rest) = when {
            l.has(TREATED) -> name(l.slot(TREATED)) to Line(l.slot(TREATED, 2).orEmpty())
            l.has(ON_CREDIT) && !l.has(THEY_TAKE) && !isSomeone(l.tokens, 0) && l.tokens[0].word !in TITLES -> {
                val from = l.minus(ON_CREDIT)
                name(from.slot(FROM_WHO)) to from.minus(FROM_WHO)
            }
            else -> return null
        }
        val note = noteOf(rest)
        val at = book.usual
        return listOf(
            Entry(Kind.BORROW, amount, at, person = who ?: "Someone"),
            Entry(Kind.EXPENSE, amount, at, category = categoryFor(note), note = note),
        )
    }

    // ---- "borrowed 50 from sam", "i owe leo 50", "paid sam back 20" ----

    private fun owing(l: Line): Entry? {
        val amount = l.tokens.first { it.amount != null }.amount!!
        val known = l.tokens.firstNotNullOfOrNull { it.person }
        val place = l.tokens.firstNotNullOfOrNull { it.account }
        val owedTo = known?.lowercase() in creditors
        fun who(vararg patterns: Regex) = known ?: patterns.firstNotNullOfOrNull { name(l.slot(it)) }

        if (!l.has(THEY_START) && (l.has(PAYING_BACK) || owedTo && l.has(PAYING) && !l.has(MUST_PAY) || l.has(CLEARED))) {
            val person = who(PAID_BACK_TO, TO_WHO) ?: creditors.singleOrNull()?.let { people[it] ?: it.replaceFirstChar(Char::uppercase) }
                ?: throw WhoIsIt("Who did you pay back?", "to")
            val kind = if (debtors != null && person.lowercase() in debtors && !owedTo && !l.has(I_OWED)) Kind.LEND else Kind.PAY_BACK
            return Entry(kind, amount, place ?: book.usual, person = person, picked = place != null)
        }
        if (!l.has(I_BORROW) && (l.has(I_OWE) || owedTo && l.has(MUST_PAY))) {
            val person = who(I_OWE_WHO, TO_WHO, OWE_AFTER) ?: throw WhoIsIt("Who do you owe it to?", "to")
            return Entry(Kind.OLD_DEBT, amount, book.usual, person = person)
        }
        if (l.has(I_BORROW)) {
            // "took a loan from the bank": here the bank is who, and not where.
            val bank = l.slot(FROM_WHO)?.takeIf { some -> some.any { it.account != null } }
            val person = known ?: bank?.let { some -> some.first { it.account != null }.text.replaceFirstChar(Char::uppercase) }
                ?: name(l.slot(LENT_ME)) ?: name(l.slot(FROM_WHO)) ?: name(l.slot(BORROW_AFTER)) ?: throw WhoIsIt("Who did you borrow it from?", "from")
            return Entry(Kind.BORROW, amount, if (bank == null) place ?: book.usual else book.usual, person = person, picked = place != null && bank == null)
        }
        return null
    }

    // ---- "atm 100", "bank to paypal 50 fee 1", "put 200 in savings" ----

    private fun transfer(l: Line): Entry? {
        val tokens = l.tokens
        val feeAt = tokens.indices.firstOrNull { tokens[it].word in words.extras && tokens.getOrNull(it + 1)?.amount != null }
        val single = Line(if (feeAt == null) tokens else tokens.filterIndexed { i, _ -> i != feeAt && i != feeAt + 1 })
        val amount = single.tokens.singleOrNull { it.amount != null }?.amount ?: return null
        val fee = feeAt?.let { tokens[it + 1].amount } ?: 0
        if (single.has(THEY_SEND)) return null

        val placed = single.tokens.mapNotNull { it.account }.distinct()
        val cash = book.cash
        val bank = book.first(AccountType.BANK)?.id
        val wallet = book.first(AccountType.WALLET)?.id
        val source = single.slot(FROM_PLACE)?.firstNotNullOfOrNull { it.account }
        val target = single.slot(TO_PLACE)?.firstNotNullOfOrNull { it.account }
        val named = placed.firstOrNull { it != cash }
        val cashOut = single.tokens.any { it.word == "cashout" }
        val card = placed.firstOrNull { it in credit }
        fun nothingElse(vararg gone: Regex) = noteOf(gone.fold(single) { rest, r -> rest.minus(r) }).isEmpty()

        val (from, to) = when {
            cashOut || single.tokens.any { it.word in words.withdraw } -> (named ?: if (cashOut) wallet ?: bank else bank) to cash
            source != null && source != cash && target == null && single.has(TOOK_OUT) && nothingElse(TOOK_OUT) -> source to cash
            single.tokens.any { it.word == "cashin" } -> cash to (named ?: wallet)
            single.has(ADD_MONEY) -> (source ?: bank) to (named ?: wallet)
            card != null && source != card && single.has(PAYING_CARD) && !single.has(WITH_PLACE_CARD) && nothingElse(CARD_WORDS) -> (placed.firstOrNull { it != card } ?: bank ?: cash) to card
            single.has(FILL_PLACE) && nothingElse(MOVING) -> single.slot(FILL_PLACE)!!.firstNotNullOf { it.account }.let { filled -> (placed.firstOrNull { it != filled } ?: bank?.takeIf { it != filled } ?: cash) to filled }
            single.has(PLACE_TO_PLACE) -> placed.first() to placed.last()
            target != null && placed.size >= 2 && single.has(MOVING) -> (source?.takeIf { it != target } ?: placed.first { it != target }) to target
            target != null && target != cash && single.has(MOVING) && nothingElse(MOVING, HALF_MOVING) -> {
                val filling = single.has(FILLING) && book.accounts.find { it.id == target }?.type == AccountType.WALLET
                (if (filling || target == book.first(AccountType.SAVINGS)?.id) bank?.takeIf { it != target } ?: cash else cash.takeIf { it != target }) to target
            }
            target != null && target != cash && single.tokens.first().amount != null && nothingElse(MOVING) && single.has(TO_ONLY) -> cash to target
            single.has(MOVING) && placed.size >= 2 -> placed[0] to placed[1]
            single.has(DEPOSITING) -> cash to (named ?: bank)
            single.has(SAVED) && placed.none { it != book.first(AccountType.SAVINGS)?.id } && nothingElse(SAVED) -> (book.first(AccountType.BANK)?.id ?: book.usual) to book.first(AccountType.SAVINGS)?.id
            else -> return null
        }
        if (from == null || to == null || from == to) return null
        return Entry(Kind.TRANSFER, amount, from, toAccount = to, fee = fee)
    }

    // ---- "1200 dinner bkash, got 800 cash" ----

    private fun groupPayment(tokens: List<Token>): Entry? {
        val numbers = tokens.indices.filter { tokens[it].amount != null }
        if (numbers.size != 2 || tokens.any { it.word in words.lend }) return null
        val (first, second) = numbers
        if (!comesBack(tokens.drop(first + 1))) return null
        val marker = tokens.indices.firstOrNull { it > first && isReturn(tokens[it]) } ?: return null
        val boundary = minOf(marker, second)
        val paying = tokens.take(boundary)
        if (tokens.subList(first, second).any { it.word in TRAVEL } && tokens[marker].word == "back") return null
        val note = noteOf(Line(paying))
        val category = categoryFor(note)
        val (account, picked) = accountFor(paying, note, category, tokens[first].amount!!)
        return Entry(
            Kind.EXPENSE, tokens[first].amount!!, account,
            paidBack = tokens[second].amount!!,
            paidBackAccount = tokens.drop(boundary).firstNotNullOfOrNull { it.account } ?: book.usual,
            category = category, note = note, picked = picked,
        )
    }

    // ---- "lent rafi 500", "rafi +200" ----

    private fun loan(l: Line): Entry? {
        val amount = l.tokens.first { it.amount != null }
        val known = l.tokens.firstNotNullOfOrNull { it.person }
        val place = l.tokens.firstNotNullOfOrNull { it.account }
        val account = place ?: book.usual
        fun entry(kind: Kind, who: String) = Entry(kind, amount.amount!!, account, person = who, picked = place != null)
        val back = amount.plus || l.has(BACK)
        val owesMe = known != null && (debtors == null || known.lowercase() in debtors)

        // They pay back.
        if (l.has(THEY_SEND) || l.has(GOT_FROM) || known != null && amount.plus) {
            val who = known ?: name(l.slot(THEY_SEND)) ?: name(l.slot(GOT_FROM)) ?: name(l.slot(FROM_WHO))
            if (who != null && !l.has(THEY_TAKE) && (owesMe || back && !l.has(REFUND)) && !l.has(LEND)) return entry(Kind.REPAY, who)
            if (!l.has(LEND) && !l.has(THEY_TAKE)) return null
        }
        if (l.has(LEND) || l.has(THEY_TAKE) || l.has(GAVE_FOR_NOW)) {
            val who = known ?: listOf(THEY_TAKE, LET_WHO, LENT_WHO, TO_WHO).firstNotNullOfOrNull { name(l.slot(it)) } ?: throw WhoIsIt(if (back) "Who paid you back?" else "Who did you lend it to?", if (back) "from" else "to")
            return entry(if (back && !l.has(GAVE_FOR_NOW) && !l.has(THEY_TAKE)) Kind.REPAY else Kind.LEND, who)
        }
        l.slot(GOT_FROM_ME)?.let { who -> return entry(Kind.EXPENSE, name(who) ?: "Someone").copy(category = Category.GIVING) }
        if (known == null) return null
        val given = l.has(I_GAVE_THEM)
        val onlyName = l.tokens.all { it.person != null || it.amount != null || it.account != null }
        if (back && (given || onlyName)) return entry(Kind.REPAY, known)
        if (!given && !onlyName) return if (back && l.has(THEIR_MONEY)) entry(Kind.REPAY, known) else null
        val toKeep = known.lowercase().let { it in gifts || it in Words.FAMILY && debtors?.contains(it) != true }
        if (toKeep) return entry(Kind.EXPENSE, known).copy(category = Category.GIVING)
        return entry(Kind.LEND, known)
    }

    // ---- "+25000 salary", "got 500 from mom" ----

    private fun income(l: Line): Entry? {
        val amount = l.tokens.first { it.amount != null }
        val sender = if (l.has(I_PAY)) null else l.slot(THEY_SEND)
        val isIncome = amount.plus || sender != null || l.has(GOT_MONEY) || l.has(BACK) && !l.has(TRAVEL_BACK) ||
            l.tokens.any { it.word in words.income } && !l.has(I_PAY) && !l.has(FOR_NAME)
        if (!isIncome) return null
        val note = when {
            sender != null -> noteOf(Line(sender)).ifEmpty { name(sender).orEmpty() }
            else -> noteOf(l.minus(PLACE).minus(INCOME_WORDS).minus(PRICE))
        }
        val place = l.tokens.firstNotNullOfOrNull { it.account }
        return Entry(Kind.INCOME, amount.amount!!, place ?: payer.incomeAccount(note) ?: book.usual, note = note, picked = place != null)
    }

    // ---- "30", "30 rickshaw", "30 rickshaw 20 water", "450 shirt tax 22.50" ----

    private fun expenses(tokens: List<Token>): List<Entry> {
        val numbers = tokens.indices.filter { tokens[it].amount != null }
        if (numbers.size > 1) {
            val extra = numbers.drop(1).filter { tokens.getOrNull(it - 1)?.word in words.extras || tokens.getOrNull(it + 1)?.word in words.extras }
            if (extra.size == numbers.size - 1) {
                val total = numbers.sumOf { tokens[it].amount!! }
                return listOf(expense(tokens.filterIndexed { i, t -> i == numbers[0] || i !in numbers && (i == 0 || t.word !in words.extras) }, total))
            }
            separateItems(tokens, numbers)?.let { items -> return items.map { expense(it, it.first { t -> t.amount != null }.amount!!) } }
        }
        // "2 coffee 300": the price is what is written like one, or else the biggest number. The others belong to the note.
        val price = numbers.maxWith(compareBy({ likePrice(tokens, it) }, { tokens[it].amount!! }))
        val rest = tokens.mapIndexed { i, t -> if (i != price && t.amount != null) Token(t.text) else t }
        return listOf(expense(rest, tokens[price].amount!!))
    }

    private fun justCounts(tokens: List<Token>): Boolean {
        val i = tokens.indexOfFirst { it.amount != null }
        val after = tokens.getOrNull(i + 1)
        return !tokens[i].marked && !tokens[i].decimal && after != null && after.account == null && after.word !in PREPOSITIONS && after.word !in EDGES
    }

    private fun likePrice(tokens: List<Token>, i: Int): Int {
        val before = tokens.getOrNull(i - 1)?.word
        val after = tokens.getOrNull(i + 1)
        val counts = after?.word in words.units || before in setOf("no", "number", "size", "room", "iphone", "windows", "level", "version")
        val ends = after == null || after.account != null || after.word in PREPOSITIONS
        return (if (tokens[i].marked) 4 else 0) + (if (tokens[i].decimal) 1 else 0) - (if (counts) 3 else 0) +
            (if (ends && before in setOf("for", "at", "cost", "costs", "was", "were", "paid", "spent", "me", "total")) 2 else 0)
    }

    private fun separateItems(all: List<Token>, counted: List<Int>): List<List<Token>>? {
        if (counted.any { all.getOrNull(it + 1)?.word in words.units || it > 1 && all[it - 1].word == "and" }) return null // "coffee 2 cups 9"
        // A single place after the last thing is for all of them.
        val place = all.singleOrNull { it.account != null }
        val tokens = if (place != null) Line(all).minus(PLACE).tokens else all
        val numbers = tokens.indices.filter { tokens[it].amount != null }
        if (numbers.isEmpty()) return null
        val last = tokens.indexOfLast { it.account == null }
        val items = when {
            numbers.first() == 0 && numbers.last() != last ->
                numbers.mapIndexed { i, start -> tokens.subList(start, numbers.getOrElse(i + 1) { tokens.size }) }
            numbers.first() != 0 && numbers.last() == last ->
                numbers.mapIndexed { i, end ->
                    val stop = if (i == numbers.lastIndex) tokens.lastIndex else end + if (tokens[end + 1].account != null) 1 else 0
                    val start = if (i == 0) 0 else numbers[i - 1] + if (tokens[numbers[i - 1] + 1].account != null) 2 else 1
                    if (start > stop) return null
                    tokens.subList(start, stop + 1)
                }
            else -> return null
        }
        return items.takeIf { list -> list.all { noteOf(Line(it)).isNotEmpty() && it.any { t -> t.amount != null } } }
            ?.map { if (place == null) it else it + listOf(Token("with"), place) }
    }

    private fun expense(tokens: List<Token>, amount: Long): Entry {
        val note = noteOf(Line(tokens))
        // Topping up a phone is not buying one.
        val category = if (Line(tokens).has(TOPPING_UP)) Category.BILLS else categoryFor(note)
        val (account, picked) = accountFor(tokens, note, category, amount)
        // "Gave my brother 40": a brother is someone, also when the app never heard of him.
        if (category?.base == Category.GIVING && note.lowercase() in Words.FAMILY) return Entry(Kind.EXPENSE, amount, account, category = category, person = note.replaceFirstChar { it.uppercase() }, picked = picked)
        return Entry(Kind.EXPENSE, amount, account, category = category, note = note, picked = picked)
    }

    // ---- shared ----

    /** What is left of a sentence once the account, the price and the small words are gone. */
    private fun noteOf(line: Line): String {
        var l = line.slot(WITH_ON, 1)?.let { Line(it) } ?: line
        l = l.minus(PLACE).minus(PRICE)
        val tokens = l.tokens.filter { it.amount == null && it.account == null && it.word !in words.filler }
        fun small(t: Token) = t.person == null && (t.word in EDGES || t.word in words.currency)
        val start = Line(tokens).let { LEAD.find(it.text)?.value?.trim()?.split(" ")?.count { w -> w.isNotEmpty() } ?: 0 }
        return tokens.drop(start).dropWhile(::small).dropLastWhile(::small).joinToString(" ") { it.text }
    }

    /** Who is meant by a few words: "my brother" is Brother. */
    private fun name(some: List<Token>?): String? {
        some?.firstNotNullOfOrNull { it.person }?.let { return it }
        val left = some?.filter { it.amount == null && it.account == null }?.dropWhile { it.word in NOT_NAMES }?.takeWhile { it.word !in NOT_NAMES && it.word !in PREPOSITIONS }.orEmpty()
        if (left.isNotEmpty() && left.all { it.word in VAGUE }) return null
        // "my colleague Tunde" is just Tunde.
        val short = if (left.size == 2 && left[0].word in SOMEONE && left[1].word !in SOMEONE) left.drop(1) else left
        return short.joinToString(" ") { it.text }.ifEmpty { null }?.replaceFirstChar { it.uppercase() }
    }

    /** The account, and whether it was named rather than guessed. */
    private fun accountFor(tokens: List<Token>, note: String, category: Category?, amount: Long): Pair<Long, Boolean> {
        tokens.firstNotNullOfOrNull { it.account }?.let { return it to true }
        val pick = payer.pick(note, category, amount)
        if (why == null) why = pick.why
        return pick.account to false
    }

    private val sections = Sections(book)

    private fun categoryFor(note: String): Category? {
        if (book.sections.isEmpty() && book.without.isEmpty()) return usualKind(note)
        val key = keyOf(note).let { k -> k.replace(MEASURE, "").ifEmpty { k } }
        if (key.isEmpty()) return null
        // What the owner put right before, then their own sections, then what everybody means.
        learned[key]?.category?.let { return it }
        key.split(" ").firstNotNullOfOrNull { learned[it]?.category }?.let { return it }
        habit(key)?.let { return it }
        val together = { two: String -> two in words.categories || Words.world(two) != null || Words.shop(two) != null }
        sections.of(key, together)?.let { return it }
        sections.near(key, together) { w ->
            when ((certain(w) ?: Words.world(w))?.base) { null -> Sections.CLOSE; Category.FOOD, Category.TRANSPORT -> Sections.VERY_CLOSE; else -> Sections.CLOSER }
        }?.let { return it }
        return book.now(usualKind(note)?.takeIf { !sections.refused(key, it) })
    }

    private fun usualKind(note: String): Category? {
        // A plate of rice is rice, and a pair of socks is socks.
        val key = keyOf(note).let { k -> k.replace(MEASURE, "").ifEmpty { k } }
        if (key.isEmpty()) return null
        val all = key.split(" ")
        fun <T> any(find: (String) -> T?): T? = find(key) ?: all.firstNotNullOfOrNull(find)
        any { learned[it]?.category }?.let { return it }
        PHRASES.entries.firstOrNull { (phrase, _) -> phrase == key || ' ' in phrase && " $phrase" in " $key" }?.let { return it.value }
        words.categories[key]?.let { return it }
        if (AT_THE_DOCTOR.containsMatchIn(key)) return Category.HEALTH
        if (TICKETS_AT.containsMatchIn(key)) return Category.FUN
        // What something is comes last in English: a school bag is a bag, and medicine from the pharmacy is medicine.
        val parts = key.split(Regex(" (?=(?:from|at|for|with|to|on|in|of|and|by|after|before|outside|near|behind|opposite|beside)\\b)")).map { p -> p.split(" ") }
        val head = parts.first()
        head.firstNotNullOfOrNull { w -> words.categories[w]?.takeIf { w in STRONG } }?.let { return it }
        for (part in parts) {
            // A name of several words that is a thing of its own: a prairie oyster is a drink, whatever an oyster card is.
            Words.shop(part.filter { it !in EDGES }.joinToString(" "))?.takeIf { part.size > 1 || part !== head }?.let { return it }
            part.filter { it !in EDGES }.takeIf { it.size > 1 }?.let { Words.world(it.joinToString(" ")) }?.let { return it }
            part.asReversed().filter { it !in WEAK }.firstNotNullOfOrNull(::certain)?.let { return it }
            // "Empanadas from the van" are empanadas.
            if (part === head && parts.size > 1) part.lastOrNull { it !in EDGES }?.takeIf { it !in WEAK }?.let { Words.world(it) }?.let { return it }
        }
        for (size in minOf(4, all.size) downTo 1) all.windowed(size).firstNotNullOfOrNull { Words.shop(it.joinToString(" ")) }?.let { return it }
        // Things from everywhere, the longest name first. A very common word alone means too many things to go by.
        for (size in minOf(4, all.size) downTo 1) all.windowed(size).asReversed().firstNotNullOfOrNull { w ->
            w.joinToString(" ").takeIf { size > 1 || it !in EDGES && it !in WEAK }?.let { Words.world(it) }
        }?.let { return it }
        parts.firstNotNullOfOrNull { part -> Words.world(part.filter { it !in EDGES }.joinToString(" "), places = true) }?.let { return it }
        // "Amoxicilin" and "cetrizine": one letter off from something it knows.
        all.firstNotNullOfOrNull { w -> if (w.length < 7 || Meaning.knows(w)) null else Words.worldNearly(w) }?.let { return it }
        head.asReversed().filter { it in WEAK }.firstNotNullOfOrNull(::certain)?.let { return it }
        all.firstNotNullOfOrNull { w -> if (Meaning.knows(w)) null else words.nearly(w)?.let(words.categories::get) }?.let { return it }
        // Nothing here is on any list, so go by the meaning of the words. The last word of a part says most.
        fun byMeaning(enough: Double) = parts.firstNotNullOfOrNull { part ->
            part.filter { it !in EDGES && it !in WEAK && it.length > 2 }.asReversed().mapIndexedNotNull { i, w -> (meaning(w) ?: if (enough < 0.6 && Meaning.rank(w) > 300) Meaning.of(w, own, enough) else null)?.let { (c, sure) -> c to sure - i * 0.15 } }.maxByOrNull { it.second }?.first
        }
        // A likely kind can be put right with one touch, and is better than none.
        return byMeaning(0.6) ?: byMeaning(0.5)
    }

    private val own: Map<String, Category> = learned.mapNotNull { (key, l) -> l.category?.takeIf { ' ' !in key }?.let { key to it } }.toMap() + sections.words.filterKeys { it !in learned }
    private val meanings = HashMap<String, Pair<Category, Double>?>()
    private fun meaning(word: String) = meanings.getOrPut(word) { Meaning.of(word, own) }

    private fun certain(word: String): Category? =
        words.categories[word] ?: words.categories[word.removeSuffix("s")] ?: words.categories[word.removeSuffix("es")] ?: Words.trained(word)

    private fun builtIn(word: String) = certain(word) ?: Words.shop(word) ?: words.nearly(word)?.let(words.categories::get)

    /** Known people, to offer as answers. */
    /** All the people that are known. */
    internal fun everyone(): List<String> = people.values.filter { it != FRIENDS }

    internal fun isPlace(w: String): Boolean = onlyPlace(w) != null

    /** Somebody, and not a shop, a bill or a place of the owner's. */
    internal fun isName(w: String): Boolean = everyone().any { it.equals(w, true) } || Repaid.role(w) || onlyPlace(w) == null && (w.lowercase() in FIRST_NAMES || (w.first().isUpperCase() || w.lowercase() in ALSO_NAMES && !w.equals("bill", true)) && guess(w) == null)

    fun names(): List<String> = people.values.filter { it != FRIENDS }.take(5)

    /**
     * What somebody does with things of one sort they do with the rest of it: after lipstick, mascara and eyeliner went to "Me time",
     * concealer goes there too. Three of them, and hardly any that went elsewhere.
     */
    private val habits: Map<Ready, Category> by lazy {
        val put = learned.mapNotNull { (w, l) -> l.category?.takeIf { !w.startsWith(SHAPE) }?.let { w to it } }
        put.flatMap { (w, c) -> Ready.having(w).map { it to c } }.groupBy({ it.first }, { it.second }).mapNotNull { (r, all) ->
            val (most, n) = all.groupingBy { it }.eachCount().maxBy { it.value }
            if (n >= 3 && n * 4 >= all.size * 3) r to most else null
        }.toMap()
    }
    private fun habit(key: String): Category? = if (habits.isEmpty()) null else (listOf(key) + key.split(" ").reversed()).firstNotNullOfOrNull { w ->
        // The more exact sort says more: a lipstick is makeup before it is something from a drugstore.
        Ready.having(w).filter { it in habits }.minByOrNull { it.words.size }?.takeIf { r -> Ready.having(w).none { it !in habits && it.words.size < r.words.size } }?.let(habits::get)
    }?.let { c -> if (c.own) c.takeIf { it in book.kinds } else book.now(c) }

    /** What a merchant or note is for, as far as the app knows. */
    fun guess(note: String): Category? = categoryFor(note)

    /** Whether a coffee costs less than a hundred of this money, so that "450" for one may have been "four fifty". */
    internal val smallMoney: Boolean = money.code in CHEAP && prices.values.filter { it.category?.base == Category.FOOD }.map { it.amount }.sorted().let { it.isEmpty() || it[it.size / 2] < 100 * money.one }

    /** What this usually costs, when it was bought before. */
    fun usualPrice(note: String): Long? = prices[keyOf(note)]?.amount

    /** What this usually costs first, then what things of its kind cost, to offer as answers. */
    fun usualPrices(note: String): List<Long> {
        val kind = categoryFor(note)
        return (listOfNotNull(prices[keyOf(note)]) + if (kind == null) emptyList() else prices.values.filter { it.category == kind }.sortedByDescending { it.at }).map { it.amount }.filter { it > 0 }.distinct().take(3)
    }

    /** The account that usually pays for this, for when someone only touched a kind. */
    fun payFor(note: String, category: Category?, amount: Long): Long = payer.pick(note, category, amount).account

    /**
     * What to remember when the user corrects an entry with this note: the whole
     * phrase, plus the one word the app did not know, if there is just one.
     */
    fun keysToLearn(note: String, to: Category? = null): List<String> {
        val key = keyOf(note)
        if (key.isEmpty()) return emptyList()
        val all = key.split(" ").filter { it.length > 2 && it !in EDGES }
        val unknown = all.filter { builtIn(it) == null }
        // "Vet visit" and "vet pills" were both moved to the same section: from now on it is about "vet".
        val again = if (to == null) emptyList() else all.filter { w ->
            val others = learned.filter { (k, l) -> k != key && l.category != null && w in k.split(" ") && !k.startsWith(SHAPE) }.values
            others.isNotEmpty() && others.all { it.category == to }
        }
        return (listOf(key) + listOfNotNull(unknown.singleOrNull()) + again).distinct()
    }

    /** The key to remember that "Sammy" is Sam. */
    fun nameToLearn(wrong: String, right: String): String? = if (wrong.isBlank() || right.isBlank() || wrong.equals(right, true) || wrong == FRIENDS || people[wrong.lowercase()]?.equals(wrong, true) == true && learned.none { it.key.startsWith("$ALIAS${wrong.lowercase()}|") } && named(wrong) > 1) null else "$ALIAS${wrong.lowercase()}|$right"

    private fun named(who: String) = known.count { it.equals(who, true) }

    companion object {
        /** What was borrowed for somebody else's things is not known to be spent. */
        private val THEIRS = Regex(" for (?:his|her|their) ", RegexOption.IGNORE_CASE)
        private val MOVED = "move moved moving transfer transferred transferring shift shifted send sent put took take pull pulled".split(" ").toSet()
        private val CHEAP = "CAPS USD CAD AUD NZD EUR GBP CHF SGD BND MYR AED SAR QAR PLN BRL CNY PEN BYN BGN RON GEL AZN BAM FJD BBD BSD BZD".split(" ").toSet()

        /** Reads the word lists ahead of time. Takes a moment, so not on the main thread. */
        fun warmUp() = Words.warmUp()

        /** "bKash", "City Bank", "add money": a place for money, and no shop or friend. */
        fun isMoneyPlace(words: String): Boolean = placeNamed(words) != null || Regex("\\b(?:bank|wallet|card|visa|mastercard|add(?:ed)? money|own account|transfer|a/?c|account)\\b", RegexOption.IGNORE_CASE).containsMatchIn(words)
        internal fun placeNamed(name: String): ParseResult.NewPlace? = PLACE_NAMES.entries.firstOrNull { (k, _) -> k in name.lowercase() }?.value
        internal val PLACE_NAMES: Map<String, ParseResult.NewPlace> =
            ("bKash,Nagad,PhonePe,GPay,Google Pay,Paytm,Easypaisa,JazzCash,eSewa,Khalti,GCash,GoPay,GrabPay,PayLah,TrueMoney,ZaloPay,Alipay,WeChat Pay,KakaoPay,Naver Pay,PayPay,Suica,MPesa,Airtel Money,MTN MoMo,OPay,PalmPay,SnapScan,Vodafone Cash," +
                "PicPay,Mercado Pago,Nequi,Daviplata,Yape,PayPal,Venmo,Cash App,CashApp,Revolut,MobilePay,Vipps,Twint,Zelle,Payoneer,Monzo").split(",").associate { it.lowercase() to ParseResult.NewPlace(it, AccountType.WALLET) } +
                "Visa,Mastercard,Amex".split(",").associate { it.lowercase() to ParseResult.NewPlace(it, AccountType.CREDIT) }
        private val NEW_PLACE = Regex(",? ?\\b(?:paid |i paid |and paid )?(?:with|by|from|on|using|via|through) (?:my |the )?(${PLACE_NAMES.keys.joinToString("|") { it.replace("mpesa", "m-?pesa") }})\\b(?= *(?:[,.!]|$|today|yesterday|this morning|last night|for|and))", RegexOption.IGNORE_CASE)

        /** Marks what was learned about a way of saying things, between the words that were learned. */
        const val SHAPE = "\u2248"

        /** Marks another name for somebody. */
        const val ALIAS = "\u2261"
        private val LETTERS = mapOf('E' to Kind.EXPENSE, 'I' to Kind.INCOME, 'T' to Kind.TRANSFER, 'L' to Kind.LEND, 'R' to Kind.REPAY, 'B' to Kind.BORROW, 'P' to Kind.PAY_BACK)

        /** Who owes when nobody was named. */
        const val FRIENDS = "Friends"

        private val I = RegexOption.IGNORE_CASE
        private fun set(words: String) = words.split(" ").toSet()

        // ---- Tidying ----

        private const val SUBUNITS = "cents|cent|paisa|poisha|paise|pence"
        private val SHORT = listOf(
            "\\bi've\\b" to "i have", "\\b(we|they|you)'ve\\b" to "$1 have", "\\bi'm\\b" to "i am", "\\b(there|it|that|he|she|what|who)'s\\b" to "$1 is",
            "\\b(i|he|she|they|we|it)'ll\\b" to "$1 will", "\\b(i|he|she|they|we)'d\\b" to "$1 had", "\\bgonna\\b" to "going to", "\\bgotta\\b" to "have to",
            "\\bb/c\\b" to "because", "\\bb/w\\b" to "between", "\\bw/ ?" to "with ", "\\bpls\\b|\\bplz\\b" to "please", "^(?:the )?till (?:has|had|have)\\b(?: got)?" to "cash has", "\\bone of (?=my|the|these|those|them|our)" to "", "(?<!for )\\b(two|three|four|five|six|\\d{1,2}) of (?!(?:my|the) (?:cash|money|savings|salary|bank|pay))(?=(?!\\w+ \\$?\\d)(?:my|the|these|those|them|our))" to "some of ",
            "\\batm (?:gave|give) (?:me|us)\\b" to "withdrew", "\\byday\\b" to "yesterday", "\\bnite\\b" to "night", "\\b(?:today|2day)'?s\\b" to "today", "\\byesterday'?s\\b" to "yesterday",
            "\\bvisa (?=on arrival|application|appointment)" to "travel-visa ", "^(?:today )?pay (?=\\p{Sc}?\\d+\\.?\\d*$)" to "wages ",
            "\\b(?:a |some |this |the )?(?:guy|man|girl|lady|friend|person|woman|dude|bloke) (?:named|called) (?=\\p{L})" to "", "\\bsome (?:guy|man|girl|lady|dude|bloke) (?=\\p{L}+ (?:\\p{Sc}?\\d|(?:who|that)\\b))" to "",
            "\\bboth (?=(?:my )?(?:cash|card|bank|credit)\\b)" to "both with ", "(?<=\\p{L})'s out\\b" to " out", "^lol " to "", "\\bbday\\b" to "birthday", "\\b(\\d+) ?d ago\\b" to "$1 days ago", "\\bspotfy\\b" to "spotify", "\\bd\u00f6ner\\b" to "doner", "\\bbrkfst\\b|\\bbfast\\b" to "breakfast",
            "\\bpayed\\b" to "paid", "\\ba ?piece\\b" to "each", "\\b(?:(?:the|my|shop) till|(?:the )?cash (?:register|drawer))\\b(?! (?:has|had|have)\\b)" to "cash", "\\b(?:(?:the )?(?:todays|today's|yesterdays) )?(?:shop |store |day's )?takings\\b" to "shop income", "\\bfood bank\\b" to "charity", "\\bstudent loan(?: money| payment)? (?=arrived|came|landed|is in|just)" to "student-loan income ",
            "\\bgot (?:a |an )?(\\p{Sc}?\\d[\\d.]*)(?: dollar)? fare\\b" to "earned $1 fare", "\\b(?:i )?(?:had to |have to )?refund(?:ed)? (?=(?:a|an|the|my|him|her|them)\\b)" to "paid compensation to ", "^counted (?:the |my )?cash\\b\\D*(?=\\d)" to "cash has ",
            "\\bpaid (?:off )?(?:my |the )?(visa|credit card|mastercard|amex)(?: card)? bill\\b" to "moved to $1", "\\b(?:a |my |the )?(?:customer|client|neighbou?r|colleague|friend) (?:named|called) (?=\\p{L})" to "",
            " n (?=\\S)" to " and ", " nd (?=\\S)" to " and ", "\\b(need|have|got|want|going) 2 (?=\\p{L})" to "$1 to ", "(?<=\\d )ea\\b" to "each", "\\b(\\d{1,2})x (?=\\p{L})" to "$1 ",
            "\\b(?:the )?(?:coin|change|money) (?:jar|box|tin)\\b|\\bpiggy ?bank\\b" to "cash", "\\b(fiverr|upwork|patreon|payoneer|ko-fi)\\b(?! (?:fee|membership|subscription|for\\b))" to "$1 payout",
            "\\binvoice (?:was |got )?(?:settled|paid)\\b" to "invoice income", "\\bgig (?=tickets?\\b)" to "concert ", "^(?:i )?donated (?=\\p{Sc}?\\d[\\d.]*(?: \\p{L}+)?$)" to "donation ", "\\b(?!(?:i|he|she|they|we|you|it|that)\\b)(\\p{L}+) covered me(?: for)?(?= \\p{Sc}?\\d)" to "i owe $1",
            "\\b(returned|gave back|paid back) (mom|mum|dad|gran)s\\b" to "paid back $2", "\\bw (?=\\S)" to "with ", "\\bfrm\\b" to "from", "\\bthru\\b" to "through", "\\byest(?:erd?ay)?\\b|\\bystrday\\b" to "yesterday",
            "\\btheres\\b" to "there is", "\\b(did|do|have|was)nt\\b" to "$1n't", "\\brn\\b" to "now", "\\bits\\b" to "it is", "\\btmrw\\b" to "tomorrow",
            "\\b(?:a )?fiver\\b" to "5 ", "\\b(?:a )?tenner\\b" to "10 ", "\\ba (?:couple|pair)(?: of)? (?=(?:bucks|dollars|quid|pounds|euros|taka|rupees|caps)\\b)" to "2 ",
            "\\bcomputer shop\\b" to "compshop", "\\btake[- ]home(?: pay)?\\b|\\bpay ?che(?:ck|que)\\b" to "paycheck", "\\b(?:cash machine|cash ?point|money machine)\\b" to "atm", "\\bgot to\\b(?= (?:give|pay))" to "have to",
        ).map { (from, to) -> Regex(from, I) to to }
        private val NOISE_FIRST = Regex(
            "^(?:(?:u+m+|u+h+|e+r+|a+h+|oh|okay|ok|so|hey|hi|well|yeah|yes|yep|alright|all right|right|now|basically|actually|please|then|and|hishab|listen|look|hmm+)\\b[ ,.]*" +
                "|(?:can|could|would|will) you (?:please )?(?=\\w)|i (?:need|want|would like|have) (?:you )?to (?:add|log|note|record|write|put|enter)\\b(?: down)?(?: that)? ?|how about you (?:add|put|log) |honestly |guess what |let me (?:add|log|note|record)\\b(?: down)? ?|i think " +
                "|(?:note|write|put|jot) down ?(?:that )?|(?:log|record|enter|note) (?=\\S)" +
                "|(?:an? |the |my )?(?:new )?(?:expense|transaction|entry|spending|payment) (?:of|for|:)? ?)", I,
        )
        private val NOISE = Regex("(?:^|(?<= ))(?:u+m+|u+h+|e+r+|hmm+|please|you know|i mean|basically|actually|i guess|thanks|thank you(?! cards?| notes?| gifts?)|kind of|sort of|totally|literally)[,.]*(?= |$)", I)

        private val PICTURES_BETWEEN = Regex("(?<=\\w) *[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}]+ *(?=\\p{Lu})")
        private val DASH = Regex(" ?[\u2014\u2013] ?(?!\\d)| - (?=\\p{L})")
        private val PICTURES = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}]")
        private val SENTENCE = Regex("(?<=[^ ]{2})[.!?]+\\s+(?=[\\p{L}\\d$])")
        private val REQUEST = Regex("\\b(?:can|could|would|will) (?:you|u)\\b|\\bplease\\b|\\bhelp me\\b|^(?:thanks|thank you|sorry|cheers)\\b|\\b(?:log|track|record|note|categori[sz]e|add) (?:this|these|it|that|them)\\b|^i need (?:the|to)\\b|^total\\b", I)
        private val CLOCK = Regex("(?:\\b(?:at|around|about|exactly|by|@) )*(?:\\b(\\d{1,2}):(\\d{2})(?: ?([ap]\\.?m\\.?)\\b)?|\\b(\\d{1,2})( ?)([ap]\\.?m\\.?)\\b)", I)
        private val ISO_DATE = Regex("\\b(?:on )?(20\\d\\d-\\d\\d-\\d\\d)\\b", I)
        private val WRITTEN_DATE = Regex("\\b(?:on )?(\\d{1,2})[/.-](\\d{1,2})[/.-]((?:20)?\\d{2})\\b|\\bon (\\d{1,2})/(\\d{1,2})\\b", I)
        private val KINDS = mapOf(
            "groceries" to Category.FOOD, "restaurants" to Category.FOOD, "dining" to Category.FOOD, "transport" to Category.TRANSPORT, "transportation" to Category.TRANSPORT, "travel" to Category.TRANSPORT,
            "entertainment" to Category.FUN, "utilities" to Category.BILLS, "subscriptions" to Category.BILLS, "subscription" to Category.BILLS, "pharmacy" to Category.HEALTH, "medical" to Category.HEALTH, "gifts" to Category.GIVING,
            "charity" to Category.GIVING, "electronics" to Category.SHOPPING, "clothing" to Category.SHOPPING, "clothes" to Category.SHOPPING, "education" to Category.BILLS,
        )
        private val KIND = Regex(
            "(?:[, ]|^)(?:(?:and )?(?:categori[sz]ed?|filed?|listed|put|tagged|marked?|log(?:ged)?)(?: it| this| that| them| these)? )?(?:under|as|in the|category:?)(?: my| the)? (${(Category.entries.map { it.label.lowercase() } + KINDS.keys).distinct().sortedByDescending { it.length }.joinToString("|")})(?: category| expenses?| section)?(?= *$| *[,;])", I,
        )

        /** Said at the end, and never about the money. */
        private val NOISE_LAST = Regex("[ ,]+(?:lol|lmao|haha+|yeah|yay|woohoo|ugh|rip|again|finally|bro|man|dude|and change|or so|or something|i think|i guess|smh|omg|right|okay|ok|now)$", I)
        private val NO_PRICE = Regex("[ ,]+(?:but |and )?(?:i )?(?:totally )?(?:have )?(?:no idea|do(?:n't| not) (?:remember|know)|forgot|not sure|didn't (?:check|see|ask)).*$", I)
        private val SPOTTED = Regex("\\bspotted (?=(?:me|us|\\p{L}+)(?: \\p{L}+)? ?\\p{Sc}?\\d)", I)
        /** Things that cost hundreds, so "eight fifty" is 850. */
/** "At the video... sorry, at the library" takes something back, and that is no small talk. */
private val CORRECTED = Regex("\\b(?:sorry|wait|i mean|no,|scratch that|correction)\\b|\\bno,", RegexOption.IGNORE_CASE)
private val OTHER_MONEY = Regex("\\d ?(?:taka|tk|rupees?|euros?|pounds?|yen|pesos?|naira|rand|dirhams?|riyals?|yuan|won|baht|ringgit|lira|cedis?|shillings?)\\b", RegexOption.IGNORE_CASE)
private val WORKED_OUT = Regex("\\b(?:half|third|quarter|double|twice|percent|on credit|should i|can i|could i|how much|minus|less|cents?|pence|paisa|thousand|couple|hundred)\\b|%|\\b(?:dollars?|bucks?|euros?|pounds?) (?:and )?(?:\\d|ten|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)", RegexOption.IGNORE_CASE)

        /** "Rent paid 850" went out. "Paid me" and "got paid" came in. */
        private val HE_PAID = Regex("(?<!got |get |gets |was |been )\\bpaid\\b(?! me\\b| us\\b)", RegexOption.IGNORE_CASE)

        /** A tip can be given or earned, and moving money is neither spent nor earned. */
        private val UNSAID = Regex("\\b(?:tips?|transferred|transfer|moved|sent|send|sending)\\b", RegexOption.IGNORE_CASE)

        /** Words that only lead from one price to the other. */
        private val MEANWHILE = Regex("\\b(?:was|were|had|but|instead|altogether|in total|all in all|total|marked|gonna|going to|i|it|got it|paid|for|with the discount|discount|down to|ended up|costing|cost|asked|asking|settled|on|at)\\b", RegexOption.IGNORE_CASE)
        private val EXTRA = Regex(",| and | plus | \\+ |\\. | then | with ", RegexOption.IGNORE_CASE)
        private val LARGE = Regex("\\b(?:rent|salary|wages|paycheck|bonus|mortgage|laptop|computer|iphone|flight|flights|tuition|semester|furniture|sofa|fridge|loan|deposit)\\b", I)
        private val SMALL = Regex("\\b(?:bus|fare|coffee|tea|water|snacks?|soda|coke|bread|milk|gum|candy|chips|crisps|eggs?|bananas?|parking|toll|stamps?|newspaper|juice|cookie|donut|bun|photocop\\w+|print\\w*)\\b", I)

        /** "like 5 dollars" and "about 5 dollars". */
        private val LIKE = Regex("(?<= |^)(?:like|around|about|roughly|approximately|maybe|almost|nearly|exactly|just|only)(?= (?:a |an |\\p{Sc})?(?:\\d|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thir|fif|twen|for?ty|six|seven|eigh|nine|hundred|dollar|thousand))", I)
        private val HALF = Regex("\\b(\\d+) and a half\\b", I)

        // ---- Days ----

        private const val PART_OF_DAY = "(?: (?:morning|afternoon|evening|night|noon))?"
        private val HOLIDAY = Regex("\\b(?:on )?(christmas eve|christmas day|christmas|xmas|boxing day|new year'?s eve|new year'?s day|valentine'?s day)\\b(?! (?:tree|card|cards|present|presents|gift|gifts|lights|party|shopping|decorations?|jumper|market|dinner for|cake|pudding|bonus))", I)
        private val HOLIDAYS = mapOf("christmas eve" to (12 to 24), "christmas day" to (12 to 25), "christmas" to (12 to 25), "xmas" to (12 to 25), "boxing day" to (12 to 26), "new years eve" to (12 to 31), "new years day" to (1 to 1), "valentines day" to (2 to 14))
        private val AGO = Regex("\\b(?:about )?(a couple of|a|an|one|\\d{1,3}) (days?|weeks?|nights?) (?:ago|back|before)\\b", I)
        private val BEFORE_YESTERDAY = Regex("\\b(?:the )?day before yesterday$PART_OF_DAY\\b", I)
        private val YESTERDAY = Regex("\\b(?:(?:it was |that was |on |from )?yesterday$PART_OF_DAY|last (?:night|evening|nite))\\b", I)
        private val TODAY = Regex("\\b(?:for |from )?(?:today$PART_OF_DAY|tonight|this (?:morning|afternoon|evening|noon)|right now|just now)\\b", I)
        private val DAY = Regex("(?:\\b(?:on|last|this|past)\\s+)*\\b(yesterday|monday|tuesday|wednesday|thursday|friday|saturday|sunday)$PART_OF_DAY\\b", I)
        private val MONTHS = "jan feb mar apr may jun jul aug sep oct nov dec".split(" ")
        private const val MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
        private val DATE = Regex("\\b(?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)? (?:of )?($MONTH)\\b(?:,? (20\\d\\d)\\b)?", I)
        private val DATE_BACKWARDS = Regex("\\b(?:on )?($MONTH) (\\d{1,2})(?:st|nd|rd|th)?(?![\\d.])\\b(?:,? (20\\d\\d)\\b)?", I)
        private val ON_THE = Regex("\\bon (?:the )?(\\d{1,2})(?:st|nd|rd|th)\\b", I)
        private val REPEAT = Regex("\\b(?:every|each|per) (?:week|month|year)\\b|\\b(?:weekly|monthly|yearly|annually)\\b(?! (?:shop|shopping|groceries|grocery|food|market|bazar|bazaar))|(?<=\\d) ?(?:/|a) ?(?:week|month|year)\\b", I)

        // ---- Sharing a bill ----

        private val SPLIT_FIRST = Regex("^(?:i |we )?(?:split|shared) (?:the |a |an )?(.*\\d.*) ((?:with|between|among|by) .+)$", I)
        private val SPLIT_LAST = Regex("^(.+?),? with ([\\p{L} ,&]+?)((?: \\d[\\d.,]*)?)[, ]+(?:and |but |so )?(?:we |i |they )?(?:both |all )?(?:split|shared|divided)(?: (?:it|that|this|the (?:bill|cost|price)))?(?: (?:equally|evenly|half half|half and half|50/50|in half|between us))?$", I)
        private val SPLIT_IT = Regex("\\b(split|shared|divided) (?:it|that|this|the (?:bill|cost|price))(?= with | between | among | by |$)", I)
        private val SPLIT = Regex("\\b(?:split|shared|divided)\\s+(?:(with|between|by|among|into)\\s+)?(?:(\\d{1,2})\\b)?(.*)$", I)
        private val OWED = Regex("(?:[,;]|\\band\\b|\\bbut\\b)\\s*([\\p{L} ]+?)\\s+(?:still\\s+)?owes?(?:\\s+me)?\\s+(\\S+)\\s*$", I)
        private val NAMES = Regex(",|&|\\band\\b", I)

        // ---- Cutting up ----

        private val PART_OF = Regex("(\\d) (?:out )?of (?:(?:the|my|his|her|their|that|those) )?\\$?\\d[\\d.,]*(?= *$| i | he | she | they | you )", I)
        private val GAVE_MORE = Regex(" (?:was|cost|came to) \\$?\\d[\\d.,]*,? but (?:i |we )?(?:gave|paid|left|ended up paying) (\\$?\\d)", I)
        private val CUT = Regex(",(?!\\d)|(?<!\\d),|[;]|\\s(?:and then|and also|and|&|then|plus(?= .*\\d)|also)\\s", I)
        private val FOREIGN = Regex("(?:\\d|\\b(?:hundred|thousand)) ?([a-z]+)\\b", I)
        private val HELLO = Regex("^(?:hello|hi|hey|yo|test|testing|how are you|good (?:morning|night|evening)|thanks|thank you|what is up|sup)\\b.{0,12}$", I)

        /** Shops people write as two words. */
        private val BRANDS = mapOf(
            "food panda" to "foodpanda", "door dash" to "doordash", "you tube" to "youtube", "chat gpt" to "chatgpt", "uber eats" to "ubereats", "face book" to "facebook",
            "burger king" to "burger king", "ice cream" to "ice cream", "ali express" to "aliexpress", "cloud ai" to "claude", "claude ai" to "claude", "net flix" to "netflix",
            "ate out" to "eating out", "eat out" to "eating out", "hair cut" to "haircut", "wi fi" to "wifi", "top up" to "topup", "tooth paste" to "toothpaste",
        )

        // ---- Patterns. # is an amount, @ an account, % someone known. ----

        private const val W = "[^ #@&]+"
        /** Someone, known or not. */
        private const val WHO = "(?:(?:my|the|his|her|our) )?(?:%|(?!(?:i|we|you|it|me|us|this|that|for|from|to|on|in|at|with|and|just|only|got|get|received|paid|pay|gave|give|sent|send|back|a|an|bought|spent) )$W(?: (?!(?:just|finally|has|had|have|also|still|already|now|then|gave|paid|sent|will|owes|took|borrowed|transferred|returned|for|from|to|on|in|at|with|back|lent|refunded|gives|pays|repaid|a|as|and) )$W)?)"
        private const val ADV = "(?: (?:just|finally|has|had|have|also|still|already|now|then|only|so))*"
        private const val PL = "(?:(?:my|the|our) )?@(?: (?:card|account|balance|wallet|app|money))*"
        private val PREPOSITIONS = set("for from to with on at in by using via through of into out and as because about")
        private val NOT_NAMES = set("i we me us my the a an his her him them he she it back loan of some money cash as for to from that this will and just also extra")

        private val ON_ME = Regex("^ (?:(?:i|we) (?:only |still )*have(?: only| still)* |there (?:is|are) (?:only |still )*|only )?# (?:left |still )*(?:on me|in hand|with me|left)(?: now)? $")
        private val COUNTS = listOf(
            ON_ME,
            Regex("^ (?:i |we )(?:only |still |now )*have(?: got| only| still| now)* # (?:left |remaining |now )*(?:in|on|at) $PL(?: (?:left|now|right|today))* $"),
            Regex("^ (?:there (?:is|are) )?(?:only |just |still )*# (?:left|remaining) (?:in|on) $PL $"),
            Regex("^ there (?:is|are) (?:only |just |still )*# (?:left |remaining |now )*(?:in|on) $PL(?: (?:left|now))* $"),
            Regex("^ $PL(?: has| have| is| are| at| now| =| holds| only| still| balance| got| to)+ #(?: now| left| in it| remaining)* $"),
            Regex("^ (?:i |we )?(?:just )?(?:counted(?: up| it)?|there is|there's)(?: i have| i've)? # (?:in|on) $PL $"),
            Regex("^ $PL (?:has|holds|have) # (?:in it|left|now|in)?(?: now)? ?$"),
            Regex("^ $PL (?:balance|shows|says|showing|reads) # $"),
            Regex("^ (?:i |we )?(?:just )?checked (?:my )?$PL(?: and)? (?:there is|it is|it has|it says|has)? ?# $"),
            Regex("^ (?:i |we )(?:have |got )+# (?:sitting|saved|saved up|lying|left)(?: around)? (?:in|on) $PL $"),
            Regex("^ (?:the |my )?balance (?:of|in|on|for) $PL(?: is| now| at| to)* # $"),
            Regex("^ (?:set|change|correct|fix|update|adjust|make|edit|reset) (?:the balance (?:of|in|on) )?$PL(?: to| is| as| =)* # $"),
            Regex("^ @ # $"),
        )

        private val ALSO_COUNTS = Regex("^ (?:i |we |have |and |only |also )*# (?:left |more )?(?:in|on) $PL $")

        // Sorting one sum over accounts.
        private val STARTING = set("i we got received have just get earned made")
        private const val PART = "(#|(?:the |a |one |other )*(?:half|twothirds|threequarters|quarter|third|rest|remaining|remainder|others?|balance)|everything else|\\d{1,3}%)"
        private val PORTION = Regex(
            " (?:(?:and|i|we|it|then|just|also|have|kept|keep|keeping|put|putting|left|leave|leaving|save|saved|paid|pay|paying|deposited|deposit|stored|used|using|with|sent|move|moved|transferred|the|other|my|of) )*$PART " +
                "(?:(?:i|we|of|it|that|them|this|which|the|money|amount|is|was|were|are|goes|went|go|going|came|kept|left|stays|put|sits|sitting|in|into|to|from|with|on|at|by|using|through|via|inside|as) )*$PL(?= )",
        )
        private val PORTION_AFTER = Regex(" (?:(?:and|in|into|to|from|with|on|by|using) )*$PL (?:(?:got|gets|is|for|paid|with|has|takes) )*$PART(?= )")
        private val PLACES_FIRST = Regex(" $PL (?:(?:got|gets|is|for|paid) )*$PART(?: and)?(?: $PL (?:(?:got|gets|is|for|paid) )*$PART)* $")
        private val TIP_WORD = Regex("\\b(?:tips?|tipped|tipping|delivery|delivered|shipping)\\b", I)
        private val TIP_AFTER = Regex("(?: (?:dollars?|bucks|caps))?(?: (?:extra|more|on top))?(?: (?:as|for|in|to))?(?: (?:a|the))? (?:tip|delivery|shipping|(?:get|have|getting) (?:it|them) delivered)\\b", I)
        private val SUM_IN = Regex("(?<![\\p{L}\\d.])\\p{Sc}?(\\d[\\d,]*(?:\\.\\d+)?)(?![\\d%]|st\\b|nd\\b|rd\\b|th\\b)")
        private val ON_TOP = set("fee charge and plus with then also i we gave added paid left him her them the a an an extra was is came to on top for as another more it they asked got charged there's there my")
        private val MONEY_WORD = Regex("dollars?|bucks?|caps?|cash", I)
        private val MANY_AT = Regex("\\b(\\d{1,3}) ((?:\\p{L}+ ){1,3}?)(?:(?:at|for|x|@) ?)?\\p{Sc}?(\\d[\\d.]*\\d|\\d)(?: (?:dollars|bucks))? ?per \\p{L}+\\b", I)
        private val MANY_AT_PLAIN = Regex("\\b(\\d{1,3}) ((?!(?:dollars|bucks|caps|am|pm)\\b)(?:\\p{L}+ ){1,2}?)(?:at|@) ?\\p{Sc}?(\\d[\\d.]*\\d|\\d)(?= (?:for|from|with|on|and|yesterday)\\b|[,;]| ?$)", I)
        private val TIMES = Regex("(?<![\\d.])(\\d+(?:\\.\\d+)?) ?x ?(\\d{1,2})\\b(?![.\\d])", I)
        private val SOME_EACH = Regex("\\b(\\d[\\d.]*) each for (?:the )?(\\d{1,2})(?: of (?:them|us|you)| people| kids)?\\b", I)
        private val ONLY_COUNTS = Regex("(?:i |we |just |also |so )*(?:bought|grabbed|got|picked up|ordered|had|ate|purchased) (?:like |about )?([2-9]|1\\d|20|a couple of|a few) (?:[a-z]+ )?([a-z]{3,}s)(?: [^\\d]*)?", I)
        private val NOT_THINGS = set("bucks dollars caps pounds euros cents rupees taka yen pesos quid hours minutes days weeks months years times percent back this was towards its discounts")
        private val SHARES = listOf(
            Regex("\\b(?:two|2)[ -]?thirds?(?: of (?:it|that|the money))?\\b|\\b2/3\\b", I) to "twothirds", Regex("\\b(?:three|3)[ -]?quarters?(?: of (?:it|that|the money))?\\b|\\b3/4\\b", I) to "threequarters",
            Regex("\\b(?:one|a|1)[ -]third(?: of (?:it|that|the money))?\\b|\\b1/3 (?=in|to|into|bank|cash)", I) to "third ", Regex("\\bthe (debit|credit) one\\b", I) to "$1 card",
        )
        private val ALL_BUT = Regex("\\b(?:all|everything|all of it) (?:but|except(?: for)?) (?:the |about )?(\\d[\\d.,]*\\d|\\d)(?: dollars| bucks| caps)?(?: (?:goes|went|is|was|came))?(?: (?:to|in|into|on|for))? ((?:the |my |our )?[^,;]+?)((?:,| and|;) ?(?:the |that |other |my )*(?:\\1|rest|others?)?(?: (?:dollars|bucks|caps))?(?: (?:is|was|are|stays?|goes|went|kept|as|in|to|into|on|i kept))* ?(.*))?$", I)
        private val EACH_IN = Regex("\\b(\\d[\\d.,]*) each (?:in|into|to|for) ((?:the |my )?\\w+(?: ?, ?(?:and )?(?!the rest|rest)(?:the |my )?\\w+| and (?!the rest|rest)(?:the |my )?\\w+)+)", I)
        private val EXTRA_WORDS = set("and i we gave paid left him her them the a on it top for driver guy waiter waitress oh also plus then with another more too forgot there was to of that my")
        private val TIPPING = set("tipped tip tips tipping")
        private val SENT_ON = Regex(" (?:he|she|they|sent|transferred|arrived|landed|deposited|dropped|came|through|via|out|of|over|straight)(?= )")
        private val EVENLY = Regex("((?: (?:and|i|it))*(?: (?:half half|half and half|50 50|50/50|fifty fifty|equally|evenly|split|divided|split it|divided it))+(?: (?:equally|evenly|between|in|into|across|over|on|from|with))* $PL(?:(?: (?:and|in|on|from|with|into))+ $PL)+) $")
        private val ANSWER_WORDS = Regex(" (?:out of|amount|price|total|it|its|that|this|they|is|was|were|are|went|goes|go|came|all|all of it|everything|the whole thing|whole|put|kept|keep|in|into|to|from|with|on|at|my|the|i|we|use|used|using|got|received|paid|by|just|only|no|nope|sorry|oops|wait|actually|meant|mean|make|change|should|be|not|have|think|call|rename|name|yes|yeah|directly|straight|inside|there|account|together|both|hand)(?= )")
        private val HANDED = Regex("\\b(?:gave|give|handed|found|won|tips?|pocket money|sold|street|cash)\\b", I)

        private val EXTRA_KINDS = set("service sales delivery transfer bank processing handling extra plus there there's small with including booking platform")
        private val ONE_OF_THEM = set("one first second third other another each last")
        private const val SURE_ENOUGH = 0.6
        private val SOMEONE = set("friend friends cousin cousins brother sister bro sis uncle aunt aunty auntie neighbour neighbor colleague coworker roommate flatmate housemate boss client customer landlord tenant driver guy lady man woman mom mum mother dad father mama papa " +
            "husband wife son daughter grandma grandpa nephew niece boyfriend girlfriend bf gf partner buddy mate pal kid kids grandson granddaughter teacher student classmate somebody someone sis roomie hubby wifey granny gran nan bhai apu bhaiya didi kuya ate mechanic plumber electrician carpenter tailor barber doctor dentist tutor maid cleaner driver babysitter supplier vendor buyer stranger") + Words.FAMILY
        private val BEFORE_NAMES = set("to from for with by my our the and gave lent paid owe owes owed told that because since when back loaned let sent helped spotted brother sister cousin uncle aunt friend")
        private val FIRST_NAMES: Set<String> by lazy { Parser::class.java.getResourceAsStream("/names.txt")?.bufferedReader()?.readLines()?.toSet().orEmpty() }
        private val AT_HAND = Regex(" (?:on me|on hand|in hand|left|remaining|with me|to my name) ")
        private val INTO_PLACE = Regex(" (?:to|into|in|onto|on|towards|inside|toward|topped up|loaded|recharged|filled) (?:my |the |our )?($PL)(?= )")
        private val OUT_OF_PLACE = Regex(" (?:from|out of|off|leaving|left) (?:my |the |our )?($PL)(?= )")
/** Words that are names as well, when they are written like one: ordinary words, and nine thousand names from everywhere. */
        private val ALSO_NAMES: Set<String> by lazy {
            set("jack grace mark will mercy bola jean jay mason joy hope faith may june rose lily daisy ruby pearl victor frank bill rich pat rob sunny summer dawn chase hunter drew paige winnie nick owen cole oscar tom molly josh jun njeri miguel caleb hugo gopal liv olivia zara max gary terry jerry angel precious blessing patience") + Parser::class.java.getResourceAsStream("/rare-names.txt")?.bufferedReader()?.readLines().orEmpty()
        }
        private val AFTER_DAY: Set<String> by lazy { EDGES + PREPOSITIONS + set("i we he she they it and but so then night morning evening bought paid spent got had was were sent gave lent took my the") }
        private val DAYS = set("monday tuesday wednesday thursday friday saturday sunday january february march april may june july august september october november december")
        private val GAVE_SOMEONE = Regex(" (?:gave|give|sent|send|tipped|handed|slipped|treated) ")
        private val PIECE = Regex(" of (?:it|that|this|them)(?= )")
        private val TITLES = set("mr mrs ms miss dr sir madam mister uncle aunty")
        private val VAGUE = set("someone somebody guy man lady woman person people dude bloke girl boy a some this that friend stranger")
        private val ANY_DOING = Regex(" (?:%|i|we|he|she|they|me|us|got|get|gave|paid|sent|back|from(?! (?:the |my )?@)|to|owes?|came|in|left|salary|wages?|income|tips?|bonus|refund\\w*|sold|sale|sales|won|\\S+ed) ")
        private val HASNT_PAID = Regex(" (?:hasn't|hasnt|has not|haven't|didn't|did not|won't|not) (?:yet |even )?(?:paid|pay|returned|return|given|give)(?: me| us)?(?: back)? ")
        private val DUE = Regex("(?: (?:is|are|was|will be))? due(?: (?:tomorrow|soon|today|now|next (?:week|month)|this (?:week|month)|on .*|in .*))?(?= )")
        private val PAIRS = Regex(" (?:@ # )+")
        private val GENERAL = set("both all everything them times each one expenses expense payments purchases recent my") + ""
        private val AGAIN = set("respectively same day second third other another first last one additional items item thing more purchase expense") + ""
        private val UTILITY = Regex("\\b(?:electric\\w*|power|internet|wifi|utility|utilities|gas|water) ?(?:bill)?", I)
        private val PIPED = Regex("^(?:the )?(?:water|gas|heating|sewage|trash|garbage)(?: (?:bill|charges|to .*))?$", I)
        private val SAME_PLACE = Regex(" same (?:card|account|one|way|wallet|@)(?= )")
        private val SAME_PLACE_NOTE = Regex(" ?(?:on |with |using |from |by )?(?:the )?same(?: card| account| one| way| wallet)?$", I)
        private val SUM = set("total altogether overall")
        private val TOTALS = set("total cost costs was altogether spent paid for")
        private val ENDS_WITH_PLACE = Regex(" both (?:on |with |by |from )?$PL $| (?:(?:both|all) .*|)(?:with|using|from|by|through|via|in|on|both|all) $PL $")
        private val STARTS_WITH_PLACE = Regex("^ (?:(?:with|using|from|by|in|on|used|use) )?$PL ")

        // Owing someone.
        private val TREATED = Regex("^ ($WHO)$ADV (?:paid|covered|bought|pays|got)(?: #)?(?: for)?( (?:my|our) .+) $")
        private val ON_CREDIT = Regex(" (?:(?:will|have to|need to|i will|to) pay(?: (?:it|him|her|them|back))* later| pay later|pay later|on (?:a |the )?tab|on credit|as credit|on baki|baki|on due)(?= )")
        private val FROM_WHO = Regex(" (?:from|at|by) ((?:(?:my|the|our) )?(?:@|$WHO)(?: (?!for |in |on |with |and |it |i |he |she |they |is |last |to |from |some |someone |somebody )$W)?)(?= )")
        private val TO_WHO = Regex(" (?:to|for) ($WHO)(?= )")
        private val THEY_START = Regex("^ ($WHO)$ADV (?:paid|pays|gave|gives|sent|returned|repaid|transferred|owes|borrowed|took|lent|has|needs|have|give)\\b")
        private val PAYING = Regex("(?:^| )(?:paid|pay|paying|gave|give|giving|sent|returned|return|repaid|repay|transferred|settled|cleared) ")
        private val I_OWED = Regex(" i (?:owe|owed|borrowed)(?= )")
        private val PAYING_BACK = Regex("(?:^| i| we)$ADV (?:repaid|repay|(?:paid|pay|paying|gave|give|giving|sent|returned|returning|transferred)(?: $WHO| to| his| her| their| #| the)* back|returned (?:# to|$WHO #)) |(?:^| i| we)$ADV (?:sent|gave|paid|transferred) $WHO (?:the |his |her |their )?# i (?:owe|owed|borrowed) ")
        private val PAID_BACK_TO = Regex("(?:paid|pay|paying|gave|give|sent|returned|repaid|repay)(?: back)? ($WHO)(?: his| her| their| the)*(?: #| back)")
        private val CLEARED = Regex(" (?:cleared|settled|paid off|paid) #? ?(?:of |off )?(?:what i owe|my debt|the debt)")
        private val MUST_PAY = Regex(" (?:have|need|got|has|must|should|supposed)(?: to)?(?: still)? (?:pay|give|return)(?= )")
        private val I_OWE = Regex("(?:^| i| we| still| already) (?:still |already |also |now )*owe |^ owe | (?:have to|need to|must|should) (?:give|pay back) $WHO #| in debt (?:to|with) | (?:have a |my )?debt (?:of # )?(?:to|with|from) | due to | to pay back ")
        private val I_OWE_WHO = Regex(" (?:owe|give|pay back) ($WHO)(?: a total of)? #")
        private val OWE_AFTER = Regex(" (?:debt|owe) ($WHO)(?= )")
        private val I_BORROW = Regex("(?:^| i| we| also| just| have) (?:borrowed|borrow) | (?:lent|loaned|lend) (?:me|us) | gave (?:me|us) (?:a |# as (?:a )?)?(?:# )?loan | (?:gave|sent) (?:me|us) # .*(?:i )?(?:have to|need to|will|must) (?:pay|give|return)(?: it| him| her| them)?(?: back| later) |^(?: i| we)?$ADV (?:took|take|got|get) (?:out )?(?:a |another )?(?:# )?loan ")
        private val LENT_ME = Regex("^ ($WHO)$ADV (?:lent|loaned|lend|gave)(?: me| us)")
        private val BORROW_AFTER = Regex(" (?:borrowed|borrow) # ($WHO)(?= )")

        // Lending.
        private val LEND = Regex("(?:^| i| we| just| also| have) (?:lent|lend|loaned|loan|lending)(?! me)(?= )| loan(?: back)?(?= )|^ (?:owe|owes) ")
        private val LENT_WHO = Regex(" (?:lent|lend|loaned|loan|gave|give|sent|send|paid) (?:out )?(?:# (?:to )?)?($WHO)(?= )")
        private val LET_WHO = Regex(" let ($WHO) (?:borrow|have|use|take)(?= )")
        private val THEY_TAKE = Regex(
            "^ ($WHO)$ADV (?:owes?(?: me| us)?(?= )|borrowed (?!.*from (?!me ))|borrow |(?:has|needs|have|had) to (?:give|pay|return)(?: back)?(?: me| us)(?= )|took .*(?:from me|pay|return|give) .*|(?:will|needs to) (?:pay|give|return)(?: me| it)?(?: back)? )| let ($WHO) (?:borrow|have) ",
        )
        private val GAVE_FOR_NOW = Regex(" (?:gave|give|paid|sent) .*(?: as (?:a )?loan|(?:will|has to|have to|needs to|should|going to|to) (?:pay|give|return|repay)(?: it| me| this| us)*(?: back| later)?) ")
        private val I_GAVE_THEM = Regex("(?:^| i| we| just| also| have)$ADV (?:gave|give|sent|send|handed) .*%")

        // Getting money.
        private val COMING_BACK = Regex(" (?:got|received|get|collected)(?: back| me)? #| back(?= )| returned | repaid | (?!(?:i|we|and|then|also|just) )[^ #@]+ (?:gave|give|sent|paid)(?: me| us)?(?: back)? #")
        private const val PAYERS = "client|customer|boss|student|tenant|employer|buyer|company|office|friend|brother|sister|uncle|aunt|mom|mum|dad|mother|father|cousin|guy|lady|roommate|flatmate|manager|colleague"
        private val THEY_SEND = Regex("^(?: ($WHO)$ADV (?:(?:gave|sent|returned|repaid|transferred|refunded|deposited|paid|pays|gives|sends)(?: back)? (?:me|us|it)(?= )|(?:gave|sent|returned|repaid|transferred|refunded|deposited|give) (?!the |a |to (?!(?:my )?@|me))|(?:paid|pay|gave|sent|#) back |# back |paid(?= #(?: to (?:my )?@| with @| @)? $)|(?:gave|sent|paid) (?:the|my|his|her) money(?= )))|^ ((?:$W ){0,2}(?:%|$PAYERS)) paid # (?!for )")
        private val GOT_FROM = Regex("(?:^| i| we| have)$ADV (?:got|received|get|receive|collected|took|taken) (?:my |back |the )*#(?: back)?(?: in $PL| on $PL)?(?: back)? from ($WHO)(?= )")
        private val GOT_FROM_ME = Regex("^ ($WHO)$ADV (?:got|took|received) # from me $")
        private val THEIR_MONEY = Regex(" (?:from|by) ")
        private val BACK = Regex(" (?:back|returned|repaid|return)(?= )")
        private val REFUND = Regex(" (?:refund|refunded|cashback) ")
        private val GOT_MONEY = Regex(
            "(?:^| )(?:they|he|she|people|someone) (?:gave|paid|sent|handed|tipped|slipped) me #(?= )|" +
            "(?:^| i| we| have| and| just)$ADV (?:(?:got|received|get|receive|earned|earn|made|make|collected) (?:paid )?# (?=$|(?:from|for|as|in|on|by|to|today|@|back|with|and|via|through|doing|this|off)\\b|@)|(?:got|get) paid |(?:sold|found|won|earned) )|^ (?:sold|pocket money) | tip money " +
                "| (?:got|received) (?:a |my |the )?(?:# )?(?:[^ #@]+ )?(?:tip|tips|pay|payment|tuition|tuition fee|tuition money|share|commission)(?= )| (?:got|received) it(?= )| (?:got|received) #(?: (?:in|on) $PL)? $" +
                "| took in #| (?:came in|came through|landed|hit (?:my |the )?@|credited|arrived)(?= )|(?:invoice|payment) (?:cleared|received)(?= )",
        )
        private val I_PAY = Regex("(?:^| i| we)$ADV (?:paid|pay|spent|gave|give|bought|sent)(?! back me)(?= )")
        private val FOR_NAME = Regex(" (?:for|to) (?:my |the )?(?:%|kids|son|daughter|maid|driver|staff)(?= )")
        private val TRAVEL = set("taxi bus uber train cab rickshaw cng flight ride way trip going coming")
        private val TRAVEL_BACK = Regex(" (?:${TRAVEL.joinToString("|")})(?: ride| home)? back(?= )")
        private val INCOME_WORDS = Regex("(?:^| )(?:i |we |my |have |just |also |has )*(?:(?:got|received|get|receive|earned|made|make|collected)(?: back)?(?: paid)?|came(?: in)?|back|paid|credited|arrived)(?= )")

        // Moving money between accounts.
        private val FROM_PLACE = Regex(" (?:from|out of|using|with|by|via|through) ($PL)(?= )")
        private val TO_PLACE = Regex(" (?:to|into|in|onto|towards|toward|inside|on) ($PL)(?= )")
        private val TO_ONLY = Regex(" (?:to|into|onto) $PL ")
        private val PLACE_TO_PLACE = Regex(" $PL (?:to|into) $PL(?= )")
        private val TOOK_OUT = Regex(" (?:i )?(?:took|take|taken|pulled|got|removed|taking)(?: out)?(?: # out)?(?= )| out(?= )")
        private val ADD_MONEY = Regex(" add(?:ed)? (?:# )?money (?=.*@)")
        private const val MOVES = "transferred|transfer|moved|move|shifted|put|putting|added|add|adding|loaded|load|top up|topped up|topup|recharged|recharge|refilled|deposited|deposit|saved|save|sent|send|sending|cash|kept|set aside"
        private val MOVING = Regex("(?:^| )(?:i |we |have |just |also )*(?:$MOVES)(?: up)?(?= )")
        private val HALF_MOVING = Regex(" (?:cash|money|some|aside|away|over|worth)(?= )")
        private val FILLING = Regex(" (?:added|add|loaded|load|top up|topped up|topup|recharged|recharge|refilled) ")
        private val FILL_PLACE = Regex(" (?:topped up|top up|topup|loaded|load|recharged|recharge|refilled|filled|filled up) ($PL)(?= )")
        private val DEPOSITING = Regex("^(?: i| we| just| have)* deposit | deposited (?!by )")
        private val SAVED = Regex("^(?: i| we)?$ADV (?:put|set|kept|keep|putting) (?:aside |away |by )?# (?:aside|away|by) (?:for .*)?$|^(?: i| we)?$ADV (?:saved|save|saving)(?: #)?(?: of (?:it|that|this))?(?= )")
        private val PAYING_CARD = Regex(" (?:paid|pay|paying|payment|bill|cleared|settled|towards|off) ")
        private val WITH_PLACE_CARD = Regex(" (?:with|using|on|by|via|through) (?:my |the )?@ (?!payment|bill)")
        private val CARD_WORDS = Regex(" (?:paid|pay|paying|payment|bill|cleared|settled|towards|off|dues?|balance)(?= )")

        // What was bought.
        private val WITH_ON = Regex("^(?: i| we)?$ADV spent # with [^@#]+? on( .+) $")
        private val PLACE = Regex(
            " (?:(?:and )?(?:i )?(?:paid|pay|paying|used|using|use|swiped|charged|it came|came|it went|taken|(?:they |it )?(?:both|all) (?:were |was )?(?:paid)?|charged(?: both)?|(?:were |was )paid)(?: it| both| all| them| for it| out)? )?(?:(?:with|using|from|by|through|via|on|in|to|into|out of|of|both|all) )*$PL(?: to (?:pay|buy|get|order)(?: for)?(?= ))?(?= )",
        )
        private val PRICE = Regex(
            " (?:(?:and|,|it|that|which|they|we|i|just|only|also|took|takes|had|cost|costs|costed|costing|was|were|is|are|came|out|to|charged|spent|spend|paid|pay|for|at|of|around|about|like|roughly|me|us|total|worth|price) )*#(?: (?:in total|total|altogether|dollar|dollars))?(?= )",
        )
        private val LEAD = Regex(
            "^(?: (?:i|we|so|then|and|also|just|have|had|has|did|only|finally|went|gone|got|get|getting|bought|buy|buying|paid|pay|paying|spent|spend|spending|ordered|order|purchased|purchase|grabbed|took|take|taking|" +
                "picked up|later|few|purchasing|traveled|wanted|gave|give|giving|donated|sent|put|blew|burned|burnt|dropped|wasted|treated|used|renewed|recharged|topped up|top up|swiped|ate|drank|hired|booked|rented|needed|to|for|on|at|a|an|the|my|our|some|of|myself|that|this|it|is|was|were|am|in|from|with|by|one|" +
                "around|like|about|another|today|now)(?= ))+",
        )
        private val TOPPING_UP = Regex(" (?:topped up|top up|recharged|refilled|loaded) .*(?:phone|mobile|sim|number|data|airtime|load|credit) ")
        private val EDGES = Words.EDGES + set("paid cost costs each today now please it that this for at by which total be been me")

        // Kinds of spending.
        private val STRONG = set("tipped donated bill bills rent gift gifts repair insurance subscription recharge tuition donation charity zakat tax fine church mosque temple")
        private val WEAK = set("ticket tickets fee fees topup visit order delivery home small big new old trip box pack")
        private val BUYING = Regex("\\b(?:bought|buy|got|get|paid|pay|ordered|order|grabbed|picked up|booked|ate|had|took|filled|recharged|refilled|renewed|spent|purchased|lent|borrowed|gave|sold|received|earned|owe|owes|sent|moved|withdrew|deposited|tipped|donated|for|from|with|to|at)\\b", I)
        private val SAYING = Regex("^(?:you(?:'re| are)|it(?:'s| is)|she(?:'s| is)|he(?:'s| is)|they(?:'re| are)|what|why|lemme|let me|sorry)\\b", I)
        private val STARTS_WITH_DAY = Regex("^(?:and |so |then )?(mon|tues|wednes|thurs|fri|satur|sun)day\\b(?! (?:market|roast|school|club|best|night out))", I)
        private val TODAYS = Regex("\\b(?:today|tonight|this (?:morning|afternoon|evening)|just now)\\b", I)
        private val SENT_AWAY = Regex("(\\b(?:sent|transferred|moved) \\$?\\d[\\d.,]* (?:in)?to (?:my |the )?(?:savings|bkash|bikash|bcash|paypal))\\b(?!.*\\bfrom\\b)", I)
        private val FEE_WORD = Regex(" (?:fee|fees|charge|charges|charged|commission|took) ")
        private val PAID_CARD = Regex("(?:^|\\b)(?:i )?(?:(?:have |just |finally )*(?:paid|pay|paying|payed|cleared|settled|put)(?: off)?(?: (?:the|my|a|whole|full|entire|minimum|payment|balance|on|of|for|towards?))* )?(?<!with )(?<!on )(credit card|card|visa|mastercard|amex)(?: (?:card|bill|balance|off|on zero|payment|statement|minimum))*(?=[ ,]|$)", I)
        private val CARD_TALK = set("the my a whole full entire minimum payment balance paid pay off bill of it all this month i just from how much")
        private val PHRASES = mapOf(
            "puncture repair" to Category.TRANSPORT, "tyre puncture" to Category.TRANSPORT, "puncture" to Category.TRANSPORT, "wipers" to Category.TRANSPORT, "car wash" to Category.TRANSPORT, "trash pickup" to Category.BILLS, "garbage pickup" to Category.BILLS, "dish connection" to Category.BILLS, "phone load" to Category.BILLS, "airtime" to Category.BILLS,
            "tube to" to Category.TRANSPORT, "tube home" to Category.TRANSPORT, "water rates" to Category.BILLS, "council rates" to Category.BILLS,
            "vending machine" to Category.FOOD, "nasi goreng" to Category.FOOD, "zobo" to Category.FOOD, "breakfast" to Category.FOOD, "chinese" to Category.FOOD, "plasters" to Category.HEALTH, "chemist" to Category.HEALTH, "council tax" to Category.BILLS, "bus fare" to Category.TRANSPORT, "shop bill" to Category.BILLS,
            "uber eats" to Category.FOOD, "gift card" to Category.GIVING, "ice cream" to Category.FOOD, "school bus" to Category.TRANSPORT, "phone" to Category.SHOPPING,
            "eye doctor" to Category.HEALTH, "dog food" to Category.SHOPPING, "cat food" to Category.SHOPPING, "date night" to Category.FUN, "flat white" to Category.FOOD, "happy meal" to Category.FOOD, "oil change" to Category.TRANSPORT, "eating out" to Category.FOOD,
            "phone bill" to Category.BILLS, "oil change" to Category.TRANSPORT, "pad thai" to Category.FOOD, "ordered chinese" to Category.FOOD, "meal prep" to Category.FOOD, "cardigan" to Category.SHOPPING, "sponges" to Category.SHOPPING, "cleaning supplies" to Category.SHOPPING, "butcher" to Category.FOOD, "hair cut" to Category.HEALTH, "car wash" to Category.TRANSPORT, "egg roll" to Category.FOOD, "filled up" to Category.TRANSPORT, "travel-visa" to Category.TRANSPORT, "phone topup" to Category.BILLS, "thank you card" to Category.SHOPPING, "brake pads" to Category.TRANSPORT, "chain lube" to Category.TRANSPORT, "bike oil" to Category.TRANSPORT, "engine oil" to Category.TRANSPORT, "es teh" to Category.FOOD, "pocket money" to Category.GIVING,
            "gym membership" to Category.HEALTH, "food bank" to Category.GIVING, "blood pressure" to Category.HEALTH, "gp visit" to Category.HEALTH, "birthday card" to Category.GIVING, "school board" to Category.OTHER, "tote bag" to Category.SHOPPING, "swimming pool" to Category.FUN,
            "bus card" to Category.TRANSPORT, "metro card" to Category.TRANSPORT, "bus pass" to Category.TRANSPORT, "gift card" to Category.GIVING, "sim card" to Category.BILLS, "school fees" to Category.BILLS, "service charge" to Category.BILLS, "video game" to Category.FUN, "board game" to Category.FUN,
            "credit card fee" to Category.BILLS, "cooking gas" to Category.BILLS, "gas cylinder" to Category.BILLS, "gas bill" to Category.BILLS, "text book" to Category.SHOPPING, "movie night" to Category.FUN, "food" to Category.FOOD, "water" to Category.FOOD,
        )

        /** What was paid for a group, as the owner's own share and what each friend still has to pay. */
        fun shared(paid: Entry, owed: Long, friends: List<String> = listOf(FRIENDS)): List<Entry> {
            val each = owed / friends.size
            val own = paid.amount - owed
            return listOfNotNull(paid.copy(amount = own).takeIf { own > 0 }) + friends.mapIndexed { i, who ->
                Entry(
                    Kind.LEND, if (i == 0) owed - each * (friends.size - 1) else each, paid.account,
                    category = paid.category, person = who, note = paid.note,
                )
            }
        }

        /** The form of a note used to remember things about it. */
        private val PLAIN_THING = Regex("^ (?:i |we |just |also |then |oh |and )*(?:(?:got|get) )?(?:an?|some|another|new) (?!(?:lot|bit|total) )")
        private val GETTING = set("money tutoring freelancing babysitting got get came comes sold sell earned made won paid pays gave gives sent sends from owed returned back collected refunded landed arrived received takings sales")
        private val INCOMING = set("refund bonus raise tip gift payment payout cheque check loan grant prize commission deposit advance scholarship stipend rebate cashback allowance gig job client customer sale order dividend interest pension invoice shift fare ride lesson salary wage win jackpot reward royalty rent tenant lodger transfer buyer")
        private val AT_THE_DOCTOR = Regex("\\b(?:registration|register|visit|appointment|check ?up|consultation|fees?|bill|card|test|queue|serial)\\b.*\\b(?:clinic|hospital|doctor|dentist|gp|surgery|physio)\\b")
        private val TICKETS_AT = Regex("\\b(?:tickets?|seats?|entry|entrance) (?:at|for|to) (?:the )?(?!airport|station|terminal|bus|train|ferry|metro)(?:\\p{L}+ )?(?:show|game|match|gig|concert|play|museum|zoo|park|stadium|arena|final|derby|festival|cinema|theatre|theater|circus|fair|aquarium|gallery|opera|musical)\\b|\\b(?:tickets?|seats?) at (?:the )?\\p{L}+")
        private val MEASURE = Regex("^(?:(?:a|an|the|some|my|half|one|two|three|big|small|large|little|whole|couple of) )*(?:plates?|bowls?|cups?|glass(?:es)?|bottles?|cans?|packs?|packets?|boxe?s?|bags?|jars?|tins?|bunch|bunche?s|pairs?|sets?|pieces?|slices?|portions?|servings?|kilos?|kg|litres?|liters?|pints?|dozen|sachets?|strips?|trays?|crates?|loa(?:f|ves)|sticks?|tubes?|tubs?|rolls?|bit|lots?) of (?:the |my |some )?")

        fun keyOf(note: String): String =
            note.lowercase().split(Regex("\\s+")).filter { w -> w.any { it.isLetter() } }.joinToString(" ")
    }
}

/** This purchase, owed by [who]. With [half] the other half was one's own. */
internal fun Entry.backFrom(who: String, half: Boolean = false): List<Entry> {
    val theirs = copy(kind = Kind.LEND, person = who, paidBack = 0, paidBackAccount = null)
    return if (!half || kind != Kind.EXPENSE) listOf(theirs) else listOf(copy(amount = amount - amount / 2), theirs.copy(amount = amount / 2))
}
