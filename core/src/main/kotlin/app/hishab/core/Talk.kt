package app.hishab.core

import java.time.LocalDate

/**
 * One conversation with the text box or the microphone. It takes what is said, and either saves it,
 * changes what was just saved, or asks back. Whatever it asks can be answered in words or by tapping
 * an [Option], which is the same as saying it.
 */
class Talk(
    private val parser: Parser,
    private val book: Book,
    /** What was saved last, so "no, it was 6" has something to change. */
    private val last: List<Entry> = emptyList(),
    /** What the app asked before this. */
    private val waiting: Waiting? = null,
    private val today: LocalDate = LocalDate.now(),
    /** What was counted last, for "i have 90 in my wallet", "sorry, 70". */
    private val counted: List<Pair<Long, Long>> = emptyList(),
    /** The words that [last] came from, so "he owes half" can be read together with them. */
    private val before: String = "",
    /** What was written down in this conversation before [last], newest at the end, for "remove the bread". */
    private val recent: List<Entry> = emptyList(),
) {
    data class Option(val label: String, val say: String)

    /** A question that is still open. */
    sealed interface Waiting {
        val question: String
        val options: List<Option>

        /** The entry is saved with a guess already, so not answering is fine. */
        data class Place(override val question: String, override val options: List<Option>, val entries: List<Entry>, val amount: Long) : Waiting
        data class Share(override val question: String, override val options: List<Option>, val entry: Entry, val first: Long, val second: Long) : Waiting
        data class Price(override val question: String, override val options: List<Option>, val line: String, val note: String) : Waiting
        data class Paid(override val question: String, override val options: List<Option>, val entry: Entry) : Waiting
        data class Which(override val question: String, override val options: List<Option>, val entries: List<Entry>, val daysAgo: Int) : Waiting
        /** Someone owes this. It is saved as lent just now, but it may have left the owner's pocket long ago. */
        data class When(override val question: String, override val options: List<Option>, val entry: Entry) : Waiting
        data class Person(override val question: String, override val options: List<Option>, val line: String, val joiner: String) : Waiting
    }

    sealed interface Heard {
        data class Save(val result: ParseResult.Ok, val ask: Waiting? = null, /** All the words it came from, when that is more than the last message. */ val said: String? = null) : Heard

        /** Replaces [old] with [new]. */
        data class Change(val old: List<Entry>, val new: List<Entry>, val daysAgo: Int? = null, val ask: Waiting? = null, val said: String? = null) : Heard
        data class Count(val places: List<Pair<Long, Long>>) : Heard

        /** A whole day in one go. */
        data class Day(val told: Telling.Told) : Heard
        data class Asks(val ask: Waiting) : Heard

        /** "Always pay foodpanda with bKash". [key] is a note, "#FOOD" for a kind of spending, or null for everything. */
        data class Rule(val key: String?, val label: String, val account: Long) : Heard
        data class Lost(val message: String) : Heard
        data object Undo : Heard

        /** Only "undo": one step back, so a change is taken back and not the whole entry. */
        data object Back : Heard

        /** "skip" or "never mind": the open question goes away. */
        data object Dropped : Heard
    }

    /** [spoken] is for the microphone, where "four fifty" arrives as 450. */
    fun hear(text: String, spoken: Boolean = false): Heard {
        val heard = hear(text)
        if (!spoken || heard !is Heard.Save) return heard
        val e = heard.result.entries.singleOrNull()
        val sure = heard.result.entries.map { x -> Misheard.cents(text, x, book)?.takeIf { parser.usualPrice(x.note)?.let { Misheard.smaller(x.amount, it) } == true }?.let { x.copy(amount = it) } ?: x }
        if (sure != heard.result.entries) return heard.copy(result = heard.result.copy(entries = sure))
        val small = e?.let { Misheard.cents(text, it, book) } ?: return heard
        // Someone who has bought this before for about as much means what they said, and in some money 450 is a cup of tea.
        if (parser.usualPrice(e.note)?.let { Misheard.smaller(e.amount, it) } == false || !parser.smallMoney) return heard
        if (e.category?.base !in setOf(Category.FOOD, Category.TRANSPORT) && !Words.isOnline(Parser.keyOf(e.note))) return heard
        val both = listOf(e.copy(amount = small), e)
        return Heard.Asks(Waiting.Which("${e.note.replaceFirstChar { it.uppercase() }.ifEmpty { "It" }}: how much?", both.map { book.money.format(it.amount).let { a -> Option(a, a) } }, both, heard.result.daysAgo))
    }

    /** Answers that say the same as one that is understood further on. */
    private fun reworded(line: String): String {
        val e = last.singleOrNull() ?: return line
        val said = line.trim().trimEnd('.', '!')
        val sum = book.money.toTyped(e.amount)
        for ((from, to) in REPLIES) from.matchEntire(said)?.let { m -> return to.replace("\$1", m.groupValues.getOrElse(1) { "" }) }
        // "No, Sam paid me": the same money, the other way.
        THE_OTHER_WAY.matchEntire(said)?.let { return "no, ${it.groupValues[1]} paid me back ${book.money.toTyped(e.amount)}" }
        // "I owe Hamid 24", "gave him 10 of it in cash"
        if ((e.kind == Kind.OLD_DEBT || e.kind == Kind.BORROW) && e.person != null) GAVE_THEM.matchEntire(said)?.let { return "paid ${e.person} back ${it.groupValues[1]}${it.groupValues[2]}" }
        // "Transferred 80 from bkash", "to savings"
        if (e.kind == Kind.EXPENSE && e.note.lowercase() in setOf("transferred", "moved", "sent", "shifted")) TO_THERE.matchEntire(said)?.let { return "no it was moved $sum from ${book.name(e.account)} to ${it.groupValues[1]}" }
        // "It was 26 return, on the debit card" repeats the sum. What is new is the card.
        SAID_AGAIN.matchEntire(said)?.let { m -> if (book.money.parse(m.groupValues[1]) == e.amount) return m.groupValues[2] }
        // "One samosa 0.60", "make it four"
        MORE_OF_IT.matchEntire(said)?.let { m -> if (ONLY_ONE.containsMatchIn(before)) parser.amountIn(m.groupValues[1])?.first?.let { n -> return "no it was ${book.money.toTyped(e.amount * (n / book.money.one))}" } }
        return line
    }

    private fun hear(text: String): Heard {
        // "Got 18 in tips" is money earned, and no extra on what was bought last.
        if (last.isNotEmpty() && waiting == null && EARNED_TIPS.containsMatchIn(text.trim())) return Talk(parser, book, emptyList(), null, today).hear(text)
        // "Last Sunday, on visa" changes two things at once.
        if (last.size == 1 && waiting == null && ',' in text && text.none(Char::isDigit)) {
            val parts = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size == 2 && !Regex("\\b(?:not|no|sorry|meant|mean|wait)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                val one = runCatching { hear(parts[0]) }.getOrNull() as? Heard.Change
                val two = one?.takeIf { it.ask == null && it.new.size == 1 }?.let { runCatching { Talk(parser, book, it.new, null, today, emptyList(), before).hear(parts[1]) }.getOrNull() as? Heard.Change }
                if (one != null && two != null && two.new.size == 1) return two.copy(old = one.old, daysAgo = two.daysAgo ?: one.daysAgo)
            }
        }
        // "monday btw", "not to the bank, bikash": what is left out changes nothing, or says what it isn't.
        val line = text.trim().replace(THINKING, "")
            // "was that last night? yes last night": the question is answered in the same breath.
            .let { t -> if (last.isEmpty() && waiting == null) t else t.substringAfterLast("? ").ifBlank { t } }.let { t -> if (last.isEmpty()) t else t.replace(TRAILING, "").replace(NOT_THERE) { m -> if (parser.onlyPlace(m.groupValues[1]) != null) "" else m.value }.trim().ifEmpty { t } }
            .let(::reworded)
        val low = line.lowercase().replace('’', '\'').trim('.', '!', ' ')
        rule(line)?.let { return it }
        if (waiting != null && HUH.matches(low)) return Heard.Asks(waiting)
        if (waiting != null) answer(line, low, waiting)?.let { return it }
        // "he paid back 30 already": he is whoever this was about.
        about(line)?.let { named -> if (named != line.replace(LINKS, "") && MARK.find(low)?.value?.contains(Regex("no|mean|actually|sorry|wait")) != true) (heard(named, parser.parse(named, today)) as? Heard.Save)?.takeIf { h -> h.result.entries.all { it.person != null } }?.let { return it } }
        counted.singleOrNull()?.let { (account, _) ->
            val marked = MARK.find(low)
            if (marked != null) parser.amountIn(line.substring(minOf(marked.range.last + 1, line.length)).trim(' ', ',', '.'))?.let { (minor, other) -> return Heard.Count(listOf((other ?: account) to minor)) }
        }
        if (last.isNotEmpty()) {
            if (BACK.matches(low)) return Heard.Back
            if (UNDO.matches(low)) return Heard.Undo
            aside(low)?.let { return it }
            quick(line, low)?.let { return it }
            together(line, low)?.let { return it }
            change(line, low)?.let { return it }
        }
        val alone = heard(line, parser.parse(line, today))
        // "received 45", "its sam paying me back": it says nothing by itself, but it explains what came before.
        val many = (alone as? Heard.Save)?.result?.entries.orEmpty()
        // "paid 33", "it was 20 for data and 13 for food"
        if (last.size == 1 && last[0].note.isEmpty() && many.size > 1 && last[0].kind == Kind.EXPENSE && many.all { it.kind == Kind.EXPENSE } && many.sumOf { it.amount } == last[0].amount) return Heard.Change(last, many.map { if (last[0].picked && !it.picked) it.copy(account = last[0].account, picked = true) else it })
        // "charger 8", "wait that was two chargers 8 each"
        if (last.size == 1 && many.size == 1 && MARK.find(low)?.value?.contains(Regex("no|wait|sorry|actually|mean")) == true && many[0].kind == Kind.EXPENSE && last[0].kind == Kind.EXPENSE && last[0].note.isNotEmpty() && many[0].note.lowercase().trimEnd('s').contains(last[0].note.lowercase().trimEnd('s'))) return Heard.Change(last, many)
        // "then move 200 of it to savings", "they took 2 as a fee": it comes out of the place this was about.
        val one = (alone as? Heard.Save)?.result?.entries?.singleOrNull()
        val from = last.lastOrNull()
        if (alone is Heard.Save && one != null && from != null && !one.picked && (one.kind == Kind.TRANSFER || one.kind == Kind.EXPENSE)) {
            if (OUT_OF_IT.containsMatchIn(low) && from.kind != Kind.EXPENSE) {
                val place = from.toAccount ?: from.account
                if (place != one.toAccount) return alone.copy(result = alone.result.copy(entries = listOf(one.copy(account = place, note = one.note.replace(OUT_OF_IT_NOTE, "").trim(), picked = true)), where = null))
            }
            // "and electricity 48 same way"
            if (SAME_WAY.containsMatchIn(low)) return alone.copy(result = alone.result.copy(entries = listOf(one.copy(account = from.toAccount ?: from.account, note = one.note.replace(SAME_WAY_NOTE, "").trim(), picked = true)), where = null))
            if (one.kind == Kind.EXPENSE && from.kind == Kind.TRANSFER && FEE.containsMatchIn(low)) return alone.copy(result = alone.result.copy(entries = listOf(one.copy(account = from.account, category = book.now(Category.BILLS), note = "fee", picked = true))))
        }
        if (last.isNotEmpty() && before.isNotBlank() && (alone !is Heard.Save && alone !is Heard.Count || JOINING.containsMatchIn(low) && low.none(Char::isDigit))) explained(line)?.let { return it }
        return alone
    }

    /** The same line with the name instead of "he", "she" or "they", or null when nobody was mentioned. */
    private fun about(line: String): String? {
        val who = last.mapNotNull { it.person }.distinct().singleOrNull()?.takeIf { it != Parser.FRIENDS } ?: return null
        if (parser.names().any { it != who && Regex("\\b${Regex.escape(it)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(line) }) return null
        return line.replace(LINKS, "").replace(Regex("^already ", RegexOption.IGNORE_CASE), "").replace(Regex("\\b(?:he|she|they)(?:'s| has| have| is)?(?: already| just)? (?=paid|gave|sent|returned|transferred|owes)", RegexOption.IGNORE_CASE), "$who ")
            .replace(Regex("\\b(gave|paid|sent|lent|returned) (?:him|her|them)\\b", RegexOption.IGNORE_CASE), "$1 $who").replace(Regex("\\b$who (?:gave|sent) (?:me )?(?:back )?(?:his |her |their )?", RegexOption.IGNORE_CASE)) { if (last.any { e -> e.kind == Kind.LEND }) "$who paid me back " else it.value }
            .replace(Regex("\\bpaid (?!me)(?:it )?(?:back )?(?=\\d)", RegexOption.IGNORE_CASE)) { if (last.any { e -> e.kind == Kind.LEND } && line.contains(Regex("\\b(?:he|she|they)\\b", RegexOption.IGNORE_CASE))) "paid me back " else it.value }
    }

    /** What people add about the last thing in a sentence of its own. */
    private fun aside(low: String): Heard? {
        val e = last.last(); val said = low.trimEnd('.', '!', ' ')
        if (FELL_THROUGH.containsMatchIn(said) && said.none(Char::isDigit)) return Heard.Undo
        // "Noodles 7", "drink 2", "both from my wallet": the two last ones, or all of this conversation.
        ALL_OF_THEM.matchEntire(said)?.let { m ->
            val place = parser.onlyPlace(m.groupValues[2]) ?: parser.placeIn(m.groupValues[2]) ?: return@let
            val some = if (last.size > 1) last else if (m.groupValues[1] == "both") recent.takeLast(1) + last else if (recent.isEmpty()) return@let else recent + last
            if (some.size > 1 && some.all { it.kind != Kind.TRANSFER }) return Heard.Change(some, some.map { it.copy(account = place, picked = true) })
        }
        // "Forget the snacks, my friend bought them"
        FORGET.matchEntire(said)?.let { m -> val what = m.groupValues[1].trimEnd('s'); (recent + last).lastOrNull { what in it.note.lowercase() }?.let { return Heard.Change(listOf(it), emptyList()) } }
        if (last.size > 1) return null
        // "Coffee 4", "make that two coffees, 8 altogether"
        MADE_TO.matchEntire(said)?.let { m -> parser.amountIn(m.groupValues[1])?.first?.let { return Heard.Change(last, listOf(e.copy(amount = it))) } }
        // "I owe the tailor 40", "paid him 15 of it", and "no wait, she owes me"
        if ((e.kind == Kind.OLD_DEBT || e.kind == Kind.BORROW) && e.person != null) {
            PAID_SOME.matchEntire(said)?.let { m -> parser.amountIn(m.groupValues[1])?.first?.let { return Heard.Save(ParseResult.Ok(listOf(Entry(Kind.PAY_BACK, it, parser.placeIn(said) ?: book.cash, person = e.person)))) } }
            if (OWES_ME_THEN.matches(said)) return Heard.Change(last, listOf(e.copy(kind = Kind.LEND)))
        }
        // "Got 40 from mom", "nah it was a present": it is one already.
        if (e.kind == Kind.INCOME && said.none(Char::isDigit) && WAS_GIFT.matches(said)) return Heard.Change(last, last)
        // "Leo owes me 45 of that"
        OWES_OF_IT.matchEntire(said)?.let { m ->
            val his = parser.amountIn(m.groupValues[2])?.first ?: return@let
            val who = parser.everyone().find { it.equals(m.groupValues[1], true) } ?: m.groupValues[1].replaceFirstChar(Char::uppercase)
            if (e.kind == Kind.EXPENSE && his in 1 until e.amount) return Heard.Change(last, listOf(e.copy(amount = e.amount - his), e.copy(id = 0, kind = Kind.LEND, amount = his, person = who)))
        }
        // "Returned it, got the 45 back"
        if (e.kind == Kind.EXPENSE && TOOK_BACK.containsMatchIn(said)) {
            val sum = Regex("\\d[\\d.,]*").find(said)?.value?.let { parser.amountIn(it.trimEnd('.', ','))?.first } ?: e.amount
            if (sum <= e.amount) return Heard.Save(ParseResult.Ok(listOf(Entry(Kind.INCOME, sum, parser.placeIn(said) ?: e.account, note = "refund ${e.note}".trim()))))
        }
        // "Card." is the bank, unless there is a card of its own.
        if (BY_CARD.matches(said)) (book.accounts.find { it.name.contains("card", true) } ?: book.first(AccountType.BANK))?.let { return Heard.Change(last, listOf(e.copy(account = it.id, picked = true))) }
        // "He handed it to me in cash"
        if (IN_CASH.matches(said)) return Heard.Change(last, listOf(e.copy(account = book.cash, picked = true)))
        // "Paid it 3 days ago from the bank", "that's monthly, came out of my bank on sunday": where and when at once.
        if (ABOUT_IT.containsMatchIn(said) && !Telling.priced(said.replace(AGO, " "))) {
            val place = parser.placeIn(said); val day = parser.dayOf(said, today)
            if (place != null && day != null && day > 0 && e.kind != Kind.TRANSFER) return Heard.Change(last, listOf(e.copy(account = place, picked = true)), daysAgo = day)
        }
        return null
    }

    /** Short things people say about what was just written down: "same again", "two of those", "remove the bread", "make it 50". */
    private fun quick(line: String, low: String): Heard? {
        val e = last.last()
        val said = parser.figures(low.replace(LINKS, "").trim())
        // "Gave Rafi 500", "it was a gift"
        if (last.size == 1 && (e.kind == Kind.LEND || e.kind == Kind.EXPENSE && (e.person != null || Regex("\\b(?:gave|sent|give|send)\\b").containsMatchIn(before.lowercase()))) && said.none(Char::isDigit) && KEEPS_IT.containsMatchIn(said) && !Regex("\\bnot a (?:gift|present)\\b").containsMatchIn(said))
            return Heard.Change(last, listOf(e.copy(kind = Kind.EXPENSE, category = book.now(Category.GIVING))))
        // "Office chair 120", "work will reimburse me"
        if (last.all { it.kind == Kind.EXPENSE && it.paidBack == 0L } && said.none(Char::isDigit)) Repaid.find(line)?.let { f ->
            val who = f.who ?: Repaid.named(f.rest, parser.everyone()) ?: Repaid.named(before, parser.everyone()) ?: if (f.they) null else "Someone"
            if (who != null) return Heard.Change(last, last.flatMap { x -> x.copy(note = Repaid.without(x.note, who)).backFrom(who, f.half) })
        }
        // "leo", when it is Leo already, and "cash", when it is in cash already.
        if (e.person?.lowercase() == said || last.size == 1 && parser.placeAlone(line) == e.account && e.kind != Kind.TRANSFER) return Heard.Change(last, last.map { it.copy(picked = it.picked || e.person?.lowercase() != said) }, said = before)
        // "not sam, leo"
        NOT_WHO.matchEntire(said)?.let { m -> val (no, yes) = m.destructured; last.filter { it.person?.lowercase() == no }.takeIf { it.isNotEmpty() && parser.onlyPlace(yes) == null }?.let { some -> return Heard.Change(some, some.map { it.copy(person = yes.replaceFirstChar(Char::uppercase)) }) } }
        // "put 300 in the bank", "sorry i meant savings"
        if (last.size == 1 && e.kind == Kind.TRANSFER) INSTEAD.matchEntire(said)?.let { m ->
            val place = parser.onlyPlace(m.groupValues[2]) ?: return@let
            val from = m.groupValues[1] == "from" || m.groupValues[1].isEmpty() && !Regex("\\b(?:in|to|into) (?:the |my )?\\p{L}+").containsMatchIn(before.lowercase())
            val new = if (from) e.copy(account = place, picked = true) else e.copy(toAccount = place)
            if (new.account != new.toAccount) return Heard.Change(last, listOf(new))
        }
        // "its 279", when nothing else is said.
        if (last.size == 1) ITS.matchEntire(said)?.let { m -> parser.amountIn(m.groupValues[1])?.let { (minor, account) -> return Heard.Change(last, listOf(e.copy(amount = minor, account = account ?: e.account))) } }
        // "that was for the money i lent her", "its what i owed her"
        if (last.size == 1 && said.none(Char::isDigit)) FOR_LOAN.find(said)?.let { m ->
            val who = e.person ?: e.note.split(" ").lastOrNull { it.isNotEmpty() }?.replaceFirstChar(Char::uppercase) ?: return@let
            val lent = m.groupValues[1].let { it == "lent" || it == "loaned" }
            if (e.totalChange > 0 == lent) return Heard.Change(last, listOf(e.copy(kind = if (lent) Kind.REPAY else Kind.PAY_BACK, person = who, note = "", category = null)))
        }
        // "i owe leo 30", "paid it just now"
        if (last.size == 1 && (e.kind == Kind.OLD_DEBT || e.kind == Kind.BORROW) && said.none(Char::isDigit) && PAID_IT.containsMatchIn(said) && MARK.find(low) == null)
            return Heard.Save(ParseResult.Ok(listOf(Entry(Kind.PAY_BACK, e.amount, parser.placeIn(line) ?: e.account, person = e.person, picked = parser.placeIn(line) != null))))
        // "tunde bought it, i owe him", "it was on sam"
        if (last.size == 1 && e.kind == Kind.EXPENSE) THEY_PAID.find(said)?.let { m ->
            val who = m.groupValues[1]
            if ((parser.guess(who) == null || parser.everyone().any { it.equals(who, true) }) && who !in setOf("i", "we", "me", "it")) return if (Regex("\\bowe\\b|\\bpay (?:him|her|them)\\b").containsMatchIn(said)) Heard.Change(last, listOf(Entry(Kind.BORROW, e.amount, e.account, person = who.replaceFirstChar(Char::uppercase)), e)) else if (Regex("treat|\\bon (?:him|her|them)\\b|gift").containsMatchIn(said)) Heard.Undo else null
        }
        // "no sorry card"
        if (last.size == 1 && e.kind != Kind.TRANSFER) MARK.find(low)?.let { m -> low.substring(minOf(m.range.last + 1, low.length)).trim(' ', ',').let { r -> if (r.isNotEmpty() && ' ' !in r.removePrefix("my ")) (parser.onlyPlace(r) ?: parser.onlyPlace("my $r"))?.let { return Heard.Change(last, listOf(e.copy(account = it, picked = true))) } } }
        // "and another 15"
        ANOTHER.matchEntire(said)?.let { m -> parser.amountIn(m.groupValues[1])?.let { (minor, account) -> return Heard.Save(ParseResult.Ok(listOf(e.copy(id = 0, at = 0, amount = minor, account = account ?: e.account)))) } }
        // "thats a loan, i have to give it back"
        if (last.size == 1 && e.kind == Kind.INCOME && said.none(Char::isDigit) && IS_LOAN.containsMatchIn(said) && "not a loan" !in said) (e.person ?: e.note.split(" ").firstOrNull { it.isNotEmpty() })?.let { who -> return Heard.Change(last, listOf(e.copy(kind = Kind.BORROW, person = who.replaceFirstChar(Char::uppercase), note = ""))) }
        // "one came back, so take 6 off"
        if (last.size == 1) TAKE_OFF.find(said)?.let { m -> parser.amountIn(m.groupValues[1])?.let { (less, _) -> if (less < e.amount) return Heard.Change(last, listOf(e.copy(amount = e.amount - less))) } }
        // "both bkash", "all of it with my card"
        BOTH.matchEntire(said)?.let { m -> (parser.onlyPlace(m.groupValues[2]) ?: parser.onlyPlace("my ${m.groupValues[2]}"))?.let { place ->
            val some = (if (m.groupValues[1].startsWith("both")) (recent + last).takeLast(2) else last).filter { it.kind == Kind.EXPENSE || it.kind == Kind.LEND }
            if (some.isNotEmpty()) return Heard.Change(some, some.map { it.copy(account = place, picked = true) })
        } }
        // "loaned my cousin 100", "Deepak"
        if (last.size == 1 && e.person?.lowercase() in Shares.RELATIVES && Regex("\\p{L}{3,}").matches(said) && parser.guess(said) == null && parser.onlyPlace(said) == null && !HUH.matches(said) && !AGAIN.matches(said))
            return Heard.Change(last, listOf(e.copy(person = said.replaceFirstChar(Char::uppercase))))
        // The last one once more.
        if (AGAIN.matches(said)) return Heard.Save(ParseResult.Ok(listOf(e.copy(id = 0, at = 0))))
        val times = TWICE.matchEntire(said)?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.let { n -> COUNT[n] ?: n?.toIntOrNull() } ?: 2 } ?: MORE_OF.matchEntire(said)?.let { m -> m.groupValues[1].let { n -> COUNT[n] ?: n.toIntOrNull() }?.plus(1) }
        if (times != null && times in 2..50 && last.size == 1) return Heard.Change(last, listOf(e.copy(amount = e.amount * times)))
        // "3 tickets at 8", "wait it was 4 tickets"
        COUNTED.find(said)?.let { m -> if (before.isNotBlank() && (m.groupValues[2].isNotEmpty() || said.startsWith("i ") || MARK.find(low) != null)) {
            val what = if (m.groupValues[2].isEmpty()) "\\p{L}+ (?:at|for) " else Regex.escape(m.groupValues[2].trimEnd('s'))
            val again = before.lowercase().replaceFirst(Regex("\\b\\d{1,3} (?=(?:\\p{L}+ )?$what)"), "${m.groupValues[1]} ")
            if (again != before.lowercase()) (parser.parse(again, today) as? ParseResult.Ok)?.let { return Heard.Change(last, it.entries, said = again) }
        } }
        // Gone, or never paid by the owner.
        if (NEVER_MIND.containsMatchIn(said) && said.none(Char::isDigit)) return Heard.Undo
        (REMOVE.matchEntire(said) ?: ON_SOMEONE.matchEntire(said))?.let { m ->
            val what = m.groupValues[1].trim()
            (recent + last).filter { it.note.isNotEmpty() && (it.note.lowercase() in what || what in it.note.lowercase()) }.takeLast(1).takeIf { it.isNotEmpty() }?.let { return Heard.Change(it, emptyList()) }
        }
        // "the bananas were 2"
        THE_ONE.matchEntire(said)?.let { m ->
            val one = (recent + last).lastOrNull { it.note.isNotEmpty() && it.note.lowercase().trimEnd('s') == m.groupValues[1].trim().trimEnd('s') } ?: return@let
            parser.amountIn(m.groupValues[2])?.let { (minor, account) -> return Heard.Change(listOf(one), listOf(one.copy(amount = minor, account = account ?: one.account))) }
        }
        // "make it 50, i'm feeling generous"
        MAKE_IT.find(said)?.let { m -> if (last.size == 1 && parser.placeIn(line) == null) parser.amountIn(m.groupValues[1])?.let { (minor, _) -> return Heard.Change(last, listOf(e.copy(amount = minor))) } }
        // "plus gave him 2 extra", "egg on top 1"
        if (last.size == 1 && e.kind == Kind.EXPENSE && e.paidBack == 0L) ON_TOP.matchEntire(said)?.let { m ->
            m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.let(parser::amountIn)?.let { (more, _) -> return Heard.Change(last, listOf(e.copy(amount = e.amount + more))) }
        }
        if (last.size == 1 && e.kind == Kind.INCOME) ON_TOP.matchEntire(said)?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.let(parser::amountIn)?.let { (more, _) -> return Heard.Save(ParseResult.Ok(listOf(Entry(Kind.INCOME, more, e.account, note = "tip", picked = e.picked)))) } }
        // "I lent Noah 14", "he returned it"
        if (last.size == 1 && e.kind == Kind.LEND && GAVE_BACK.containsMatchIn(said) && said.none(Char::isDigit)) return Heard.Save(ParseResult.Ok(listOf(Entry(Kind.REPAY, e.amount, e.account, person = e.person))))
        // "donated 20", "to the mosque"
        if (last.size == 1 && e.kind == Kind.EXPENSE && (e.note.isBlank() || e.note.lowercase() in setOf("donation", "gift", "charity"))) TO_THE.matchEntire(said)?.let { m -> return Heard.Change(last, listOf(e.copy(note = m.groupValues[1], category = e.category ?: parser.guess(m.groupValues[1])))) }
        // "returned it, got the money back"
        if (last.size == 1 && e.kind == Kind.EXPENSE && RETURNED.containsMatchIn(said) && said.none(Char::isDigit)) return Heard.Save(ParseResult.Ok(listOf(Entry(Kind.INCOME, e.amount, e.account, note = "refund ${e.note}".trim(), picked = true))))
        // "forget the split, my treat"
        if (MY_TREAT.containsMatchIn(said) && last.none { it.kind == Kind.LEND } && e.kind == Kind.EXPENSE) return Heard.Change(last, last)
        if (last.size > 1 && MY_TREAT.containsMatchIn(said) && last.any { it.kind == Kind.LEND }) last.firstOrNull { it.kind == Kind.EXPENSE }?.let { mine -> return Heard.Change(last, listOf(mine.copy(amount = last.sumOf { it.amount }))) }
        // "bo didn't come, so just me and sam"
        JUST_US.find(said)?.let { m ->
            val here = last.filter { it.kind == Kind.LEND && it.person.orEmpty().lowercase() in m.groupValues[1] }
            val mine = last.firstOrNull { it.kind == Kind.EXPENSE }
            if (mine != null && here.isNotEmpty() && here.size < last.count { it.kind == Kind.LEND }) {
                val whole = last.sumOf { it.amount }; val each = whole / (here.size + 1)
                return Heard.Change(last, listOf(mine.copy(amount = whole - each * here.size)) + here.map { it.copy(amount = each) })
            }
        }
        // "his name is dan"
        NAMED.find(line)?.let { m -> last.filter { it.person != null }.takeIf { it.isNotEmpty() && it.mapNotNull { p -> p.person }.distinct().size == 1 }?.let { some -> return Heard.Change(some, some.map { it.copy(person = m.groupValues[1].replaceFirstChar(Char::uppercase)) }) } }
        // "no, she gave it to me, not a loan"
        if (last.size == 1 && e.kind == Kind.BORROW && Regex("\\b(?:not a loan|gift|gave it to me|for keeps|mine to keep|don't have to (?:pay|give) (?:it )?back)\\b").containsMatchIn(said)) return Heard.Change(last, listOf(e.copy(kind = Kind.INCOME, note = e.person.orEmpty(), person = null)))
        return null
    }

    /** Reads the line as the end of the sentence before it, if that says something new about the same money. */
    private fun explained(line: String): Heard? {
        val whole = last.sumOf { it.amount }
        val rest = line.replace(LINKS, "").replace(Regex("^(?:it'?s|its|it is|it was|that'?s|that was|that is|this is) ", RegexOption.IGNORE_CASE), "").trim()
        for (said in listOf("$before $rest", "$before , $rest", if (rest.split(" ").size > 2) "$rest $before" else "")) {
            if (said.isEmpty()) continue
            val both = parser.parse(said, today) as? ParseResult.Ok ?: continue
            val new = both.entries
            if (new.sumOf { it.amount } != whole && !parser.worked) continue
            fun shape(e: Entry) = listOf(e.kind, e.amount, e.account, e.toAccount, e.person?.lowercase())
            val place = last.firstOrNull()?.takeIf { l -> l.picked && last.all { it.account == l.account } }?.account
            val kept = new.map { if (place != null && !it.picked && it.kind != Kind.TRANSFER) it.copy(account = place, picked = true) else it }
            val told = kept.size == 1 && last.size == 1 && kept[0].kind == last[0].kind && last[0].note.isEmpty() && kept[0].note.isNotEmpty()
            if (kept.map(::shape) == last.map(::shape) && !told) continue
            // What it was stays known, and a purchase doesn't turn into another purchase.
            if (last[0].note.isNotEmpty() && kept.size == 1 && last.size == 1 && kept[0].kind == last[0].kind && kept[0].kind == Kind.EXPENSE && kept[0].account == last[0].account) continue
            return Heard.Change(last, kept, daysAgo = both.daysAgo.takeIf { it > 0 }, ask = both.where?.let(::place), said = said)
        }
        return null
    }

    /** "dinner 40 with raj", "he owes half": only the two together make sense, so they are read as one. */
    private fun together(line: String, low: String): Heard? {
        if (before.isBlank() || !(Sums.CUE.containsMatchIn(low) || Shares.CUE.containsMatchIn(low) || Shares.LATER.containsMatchIn(low))) return null
        val own = parser.parse(line, today)
        // "3 teas at 2 each" is something new.
        if (own is ParseResult.Ok && own.entries.any { it.kind == Kind.EXPENSE && it.category != null || it.kind == Kind.INCOME || it.kind == Kind.TRANSFER } && !Regex("^(?:minus|less|plus|they|he|she|actually|wait|oh|its|it)\\b").containsMatchIn(low)) return null
        val said = "$before , ${line.replace(LINKS, "")}"
        val both = parser.parse(said, today) as? ParseResult.Ok ?: return null
        if (!parser.worked || both.entries.size == last.size && both.entries.sumOf { it.amount } == last.sumOf { it.amount } && both.entries.map { it.kind } == last.map { it.kind }) return null
        // Where it came from may have been settled in the meantime.
        val place = last.firstOrNull()?.takeIf { l -> l.picked && last.all { it.account == l.account } }?.account
        return Heard.Change(last, both.entries.map { if (place != null && !it.picked) it.copy(account = place, picked = true) else it }, ask = both.where?.let(::place), said = said)
    }

    /** "I always pay foodpanda with bkash", "always use the bank for bills", "always pay with bkash". */
    private fun rule(line: String): Heard.Rule? {
        if (line.any(Char::isDigit)) return null
        for ((pattern, thing, place) in ALWAYS) {
            val m = pattern.find(line.trim('.', '!', ' ')) ?: continue
            val account = parser.onlyPlace(m.groups[place]!!.value.trim()) ?: continue
            val what = thing.takeIf { it > 0 }?.let { m.groups[it]?.value?.trim() }?.replace(Regex("^(?:my|the|any|all|all my) ", RegexOption.IGNORE_CASE), "").orEmpty()
            if (Regex("(?:this|it|that|these|those)(?: one)?", RegexOption.IGNORE_CASE).matches(what)) {
                val note = last.firstOrNull()?.note.orEmpty()
                return if (note.isEmpty()) null else Heard.Rule(Parser.keyOf(note), note, account)
            }
            if (what.isEmpty() || EVERYTHING.matches(what)) return Heard.Rule(null, "everything", account)
            val kind = book.kindNamed(what) ?: if (what.equals("transport", ignoreCase = true)) book.now(Category.TRANSPORT) else null
            if (kind != null) return Heard.Rule("#${kind.name}", kind.label.lowercase(), account)
            val key = Parser.keyOf(parser.words(what))
            if (key.isNotEmpty() && key.split(" ").size <= 4) return Heard.Rule(key, parser.words(what), account)
        }
        return null
    }

    private fun heard(line: String, r: ParseResult): Heard = when (r) {
        is ParseResult.Ok -> Heard.Save(r, r.where?.let(::place) ?: r.entries.singleOrNull()?.takeIf { it.kind == Kind.LEND && !it.picked && OWES_ME.containsMatchIn(line) }?.let { e ->
            Waiting.When("Did that leave ${book.name(e.account)} just now?", listOf(Option("Just now", "just now"), Option("It was before", "it was before")), e)
        })
        is ParseResult.Count -> Heard.Count(r.places)
        is ParseResult.Missing -> Heard.Asks(Waiting.Price(r.note.replaceFirstChar { it.uppercase() }.let { if (it.isEmpty()) "" else "$it. " } + "How much was it?", parser.usualPrices(r.note).map { book.money.format(it).let { sum -> Option(sum, book.money.toTyped(it)) } }, line, r.note))
        is ParseResult.Who -> Heard.Asks(Waiting.Person(r.question, parser.names().map { Option(it, it) }, line, r.joiner))
        is ParseResult.Which -> Heard.Asks(Waiting.Which("Which one is it?", r.entries.map { Option(meaning(it), meaning(it)) }, r.entries, r.daysAgo))
        is ParseResult.Due -> Heard.Asks(Waiting.Paid("Did you pay it already?", listOf(Option("Yes", "yes"), Option("Not yet", "not yet")), r.entry))
        is ParseResult.Unclear -> Heard.Lost(r.message)
    }

    private fun meaning(e: Entry): String = when (e.kind) {
        Kind.LEND -> "${e.person} will pay it back"
        Kind.REPAY -> "${e.person} paid me back"
        Kind.BORROW -> "I have to give it back"
        Kind.PAY_BACK -> "I paid ${e.person} back"
        Kind.OLD_DEBT -> "I still owe ${e.person}"
        Kind.INCOME -> "It's mine to keep"
        Kind.TRANSFER -> "Moved it to ${book.name(e.toAccount)}"
        else -> "I spent it"
    }

    /** Asks where money went, with the accounts as buttons. */
    private fun place(where: Where): Waiting.Place {
        val e = where.entries.first()
        val taken = (last + where.entries).filter { it.picked }.map { it.account }
        val accounts = book.accounts.filter { it.type != AccountType.CREDIT && it.id !in taken }.sortedByDescending { it.id == e.account }
        val before = where.before.takeIf { it.isNotEmpty() }?.let { shares ->
            Option("Like last time", shares.joinToString(" and ") { (id, minor) -> "${book.money.plain(minor)} ${book.name(id)}" })
        }
        val amount = book.money.format(where.amount)
        val spent = e.kind == Kind.EXPENSE || e.kind == Kind.LEND || e.kind == Kind.PAY_BACK
        return Waiting.Place(if (spent) "Where did the other $amount come from?" else "Where did the $amount go?", listOfNotNull(before) + accounts.map { Option(it.name, it.name) }, where.entries, where.amount)
    }

    private fun answer(line: String, low: String, waiting: Waiting): Heard? {
        if (SKIP.matches(low)) return Heard.Dropped
        when (waiting) {
            is Waiting.Place -> {
                val entry = waiting.entries.first()
                return when (val sorted = parser.sort(entry, line)) {
                    is Parser.Sorted.Done -> Heard.Change(waiting.entries, sorted.entries, ask = sorted.where?.let(::place))
                    is Parser.Sorted.HowMuch -> {
                        val (a, b) = sorted
                        val half = book.money.plain(entry.amount / 2)
                        Heard.Asks(Waiting.Share("How much of it in ${book.name(a)}?", listOf(Option("Half", half)), entry, a, b))
                    }
                    null -> parser.onlyPlace(line)?.let { Heard.Change(waiting.entries, listOf(entry.copy(account = it, picked = true))) }
                }
            }
            is Waiting.Share -> {
                val e = waiting.entry
                val (minor, named) = parser.amountIn(line) ?: return parser.sort(e, line)?.let { it as? Parser.Sorted.Done }?.let { Heard.Change(listOf(e), it.entries) }
                if (minor > e.amount) return Heard.Asks(waiting.copy(question = "That's more than ${book.money.format(e.amount)}. How much of it in ${book.name(waiting.first)}?"))
                val (one, other) = if (named == waiting.second) waiting.second to waiting.first else waiting.first to waiting.second
                val new = listOf(e.copy(amount = minor, account = one, picked = true), e.copy(amount = e.amount - minor, account = other, picked = true))
                return Heard.Change(listOf(e), new.filter { it.amount > 0 })
            }
            is Waiting.Price -> {
                // "4.50 each" belongs to the 3 sandwiches in the first line, and "32 and i tipped him 3" is one ride.
                if (EACH.containsMatchIn(low)) (heard(line, parser.parse("${waiting.line} $line", today)) as? Heard.Save)?.let { return it.copy(said = "${waiting.line} $line") }
                parser.withExtra(line)?.takeIf { it.second }?.let { (sum, _) ->
                    val place = parser.placeIn(line)?.let { " with ${book.name(it)}" }.orEmpty()
                    return heard(line, parser.parse("${waiting.line} ${book.money.plain(sum)}$place", today))
                }
                val (minor, account) = parser.priceIn(line) ?: return null
                val day = parser.dayIn(line, today)
                val whole = heard(line, parser.parse("${waiting.line} ${book.money.plain(minor)}" + (account?.let { " with ${book.name(it)}" } ?: ""), today))
                val all = "${waiting.line} $line"
                return if (whole is Heard.Save) whole.copy(result = if (day != null) whole.result.copy(daysAgo = day) else whole.result, said = all) else whole
            }
            is Waiting.Paid -> return when {
                Regex("^(?:not? |no$|nope|later|tomorrow|haven't|still)").containsMatchIn("$low ") || low == "no" -> Heard.Dropped
                Regex("^(?:yes|yeah|yep|yup|sure|paid|i did|already|done|just)\\b").containsMatchIn(low) -> {
                    val place = parser.onlyPlace(line)
                    Heard.Save(ParseResult.Ok(listOf(if (place == null) waiting.entry else waiting.entry.copy(account = place, picked = true)), parser.dayIn(line, today) ?: 0))
                }
                else -> null
            }
            // "Loan or gift?", "it was a gift"
            is Waiting.Which if (KEEPS_IT.containsMatchIn(low) && !Regex("\\bnot a (?:gift|present)\\b").containsMatchIn(low) && waiting.entries.any { it.kind == Kind.EXPENSE }) ->
                return Heard.Save(ParseResult.Ok(listOf(waiting.entries.first { it.kind == Kind.EXPENSE }), waiting.daysAgo))
            is Waiting.Which -> {
                val picked = waiting.entries.zip(waiting.options).firstOrNull { (_, o) -> o.say.equals(line, ignoreCase = true) }?.first
                    ?: parser.amountIn(line)?.first?.let { a -> waiting.entries.singleOrNull { it.amount == a } }
                    ?: waiting.entries.filter { MEANS.getValue(it.kind).containsMatchIn(low) }.singleOrNull()
                    ?: (if (Regex("^(?:the )?(?:first|1st|1|yes|yeah)\\b").containsMatchIn(low)) waiting.entries[0] else if (Regex("^(?:the )?(?:second|2nd|2|other)\\b").containsMatchIn(low)) waiting.entries[1] else return null)
                return Heard.Save(ParseResult.Ok(listOf(picked), waiting.daysAgo))
            }
            is Waiting.When -> return when {
                Regex("\\b(?:before|old|earlier|ago|already|last (?:week|month|year)|long|no|nope|not now)\\b").containsMatchIn(low) && low.none(Char::isDigit) -> Heard.Change(listOf(waiting.entry), listOf(waiting.entry.copy(kind = Kind.OLD_LOAN, note = "", category = null)))
                Regex("^(?:just now|now|yes|yeah|yep|today|just)\\b").containsMatchIn(low) -> Heard.Dropped
                else -> null
            }
            is Waiting.Person -> {
                val name = parser.words(line.replace(WHO_FILLER, ""))
                if (name.isEmpty() || name.any { it.isDigit() } || name.split(" ").size > 3) return null
                return heard(line, parser.parse("${waiting.line} ${waiting.joiner} $name", today))
            }
        }
    }

    // ---- "no, it was 6", "that was from bkash", "it was yesterday" ----

    private fun change(said: String, lowered: String): Heard? {
        // "split it, 50 cash and 400 bank"
        val line = said.replace(SPLIT_IT, "")
        val low = lowered.replace(SPLIT_IT, "")
        val marked = MARK.find(low)
        val rest = if (marked == null) line else line.substring(minOf(marked.range.last + 1, line.length)).trim(' ', ',', '.')
        if (marked == null && (last.size == 1 || last.all { it.note == last[0].note && it.kind == last[0].kind }))
            parser.sameSorted(last[0].copy(amount = last.sumOf { it.amount }), line)?.let { return Heard.Change(last, it) }
        // "oh and i tipped 1 on it"
        last.singleOrNull()?.takeIf { it.kind == Kind.EXPENSE && it.paidBack == 0L }?.let { e ->
            parser.withExtra(line)?.takeIf { !it.second }?.let { (more, _) -> return Heard.Change(last, listOf(e.copy(amount = e.amount + more))) }
        }
        rethought(line, low)?.let { return it }
        // "put it under bills not shopping", "that's food not fun"
        UNDER.find(low)?.let { m ->
            val e = last.singleOrNull()?.takeIf { it.kind == Kind.EXPENSE } ?: return@let
            kindNamed(m.groupValues[1])?.let { return Heard.Change(last, listOf(e.copy(category = it))) }
        }
        if (marked == null && last.size == 1) parser.placeAlone(line)?.takeIf { it != last[0].account }?.let { return Heard.Change(last, listOf(last[0].copy(account = it, picked = true))) }
        // "from savings not the bank"
        val pure = PURE_PLACE.containsMatchIn(low.replace(NOT_THAT, " ").trim())
        if (marked == null && !pure && !WAS.containsMatchIn(low)) return parser.dayIn(line, today)?.takeIf { it > 0 || TODAY.matches(low) }?.let { Heard.Change(last, last, daysAgo = it) }
        if (rest.isEmpty()) return null
        // "that was for my lunch" says what it was, and "it was for mom" says who got it.
        WHAT_FOR.matchEntire(rest.lowercase())?.let { m ->
            val e = last.singleOrNull()?.takeIf { it.kind == Kind.EXPENSE } ?: return@let
            val what = parser.words(m.groupValues[1])
            parser.guess(what)?.let { return Heard.Change(last, listOf(e.copy(note = what, category = it))) }
        }
        FOR_WHOM.find(rest.lowercase())?.let { m ->
            val e = last.singleOrNull() ?: return@let
            val who = parser.words(rest.substring(m.range.last + 1))
            if (e.kind == Kind.EXPENSE && who.isNotEmpty() && who.none(Char::isDigit) && parser.guess(who) == null) return Heard.Change(last, listOf(e.copy(note = "${e.note} for $who".trim())))
        }
        // "no, the coffee was 6" picks one of several.
        val target = last.filter { it.note.isNotEmpty() && Regex("\\b${Regex.escape(it.note.lowercase())}\\b").containsMatchIn(low) }.takeIf { it.size == 1 } ?: last
        val named = target.singleOrNull()?.note?.takeIf { it.isNotEmpty() }?.let { rest.replace(Regex("\\b(?:the )?${Regex.escape(it)}\\b", RegexOption.IGNORE_CASE), " ").trim() }?.ifEmpty { rest } ?: rest
        // "6 not 5" and "not 5, 6"
        val clean = named.replace(NOT_THAT, " ").trim(' ', ',').replace(Regex("^(?:it|that) (?:was|is) ", RegexOption.IGNORE_CASE), "")
        val one = target.first()

        parser.dayIn(clean, today)?.let { return Heard.Change(target, target, daysAgo = it) }
        val whole = target.sumOf { it.amount }
        if (target.size == 1 || target.all { it.note == one.note && it.kind == one.kind }) {
            val base = one.copy(amount = whole)
            when (val sorted = parser.sort(base, clean)) {
                is Parser.Sorted.Done -> return Heard.Change(target, sorted.entries, ask = sorted.where?.let(::place))
                is Parser.Sorted.HowMuch, null -> Unit
            }
        }
        parser.amountIn(clean)?.let { (minor, account) ->
            if (target.size != 1) return Heard.Lost("Which one do you mean?")
            return Heard.Change(target, listOf(one.copy(amount = minor, account = account ?: one.account, picked = one.picked || account != null)))
        }
        val word = parser.words(clean)
        if (target.size != 1 || word.isEmpty()) return null
        val kind = kindNamed(word)
        if (kind != null && one.kind == Kind.EXPENSE) return Heard.Change(target, listOf(one.copy(category = kind)))
        if (NAMING.containsMatchIn(low) && clean.none { it.isDigit() } && word.split(" ").size <= 6) {
            val category = if (one.kind == Kind.EXPENSE) parser.guess(word) ?: one.category else one.category
            return Heard.Change(target, listOf(one.copy(note = word, category = category)))
        }
        return null
    }

    /** "that was me borrowing it", "no wait, i lent sam 25", "it was the other way round": the same money, but something else happened. */
    private fun rethought(line: String, low: String): Heard? {
        val e = last.singleOrNull() ?: return null
        if (ROUND.containsMatchIn(low)) {
            val new = when (e.kind) {
                Kind.TRANSFER -> e.copy(account = e.toAccount!!, toAccount = e.account)
                Kind.LEND -> e.copy(kind = Kind.BORROW); Kind.BORROW -> e.copy(kind = Kind.LEND)
                Kind.REPAY -> e.copy(kind = Kind.PAY_BACK); Kind.PAY_BACK -> e.copy(kind = Kind.REPAY)
                else -> return null
            }
            return Heard.Change(last, listOf(new))
        }
        val marked = MARK.find(low)
        val rest = if (marked == null) line else line.substring(minOf(marked.range.last + 1, line.length)).trim(' ', ',', '.')
        val who = e.person ?: e.note.takeIf { it.isNotEmpty() && ' ' !in it }?.replaceFirstChar { it.uppercase() }
        // "i also lent Sam ten dollars" has its own sum, in words.
        if (low.none(Char::isDigit) && parser.parse(line, today) !is ParseResult.Ok) {
            if (who == null || marked == null && !WAS_ABOUT.containsMatchIn(low)) return null
            // What it wasn't doesn't count: "that wasn't paying him back, i was lending it".
            val said = low.replace(Regex("\\b(?:wasn't|was not|isn't|is not|not)\\b[^,;.]*[,;.]?"), " ")
            val kind = when {
                Regex("\\b(?:me |i was |i'm |i )?borrow(?:ed|ing)?\\b").containsMatchIn(said) -> Kind.BORROW
                Regex("\\b(?:lent|lend|lending|loan(?:ed|ing)?)\\b").containsMatchIn(said) -> if (e.totalChange > 0) Kind.BORROW else Kind.LEND
                Regex("\\b(?:pay|paid|paying|gave|giving) (?:it |me |him |her |them )?back\\b|\\bowed?\\b|\\bpaying (?:me|him|her|them)\\b").containsMatchIn(said) -> if (e.totalChange > 0) Kind.REPAY else Kind.PAY_BACK
                else -> return null
            }
            return if (kind == e.kind) null else Heard.Change(last, listOf(e.copy(kind = kind, person = who, note = "", category = null)))
        }
        // A whole new sentence about the same sum, after "no" or "i mean", takes the place of the old one.
        if (marked == null) return null
        val named = if (who == null) rest else rest.replace(Regex("\\b(?:him|her|them)\\b", RegexOption.IGNORE_CASE), who)
        val new = (parser.parse(named, today) as? ParseResult.Ok)?.entries?.singleOrNull() ?: return null
        // "i owe the landlord 200", "i mean i just paid him 200"
        if (new.amount == e.amount && new.kind == Kind.EXPENSE && who != null && (e.kind == Kind.OLD_DEBT || e.kind == Kind.BORROW) && who.lowercase() in "${new.person} ${new.note}".lowercase())
            return Heard.Change(last, listOf(new.copy(kind = Kind.PAY_BACK, person = who, note = "", category = null)))
        if (new.amount != e.amount || new.kind == e.kind && (new.kind != Kind.TRANSFER || new.account == e.account) || new.kind == Kind.EXPENSE) return null
        return Heard.Change(last, listOf(new))
    }

    private fun kindNamed(word: String): Category? = book.kindNamed(word) ?: if (word.equals("transport", ignoreCase = true)) book.now(Category.TRANSPORT) else null

    companion object {
        private val COUNT = "two three four five six seven eight nine ten".split(" ").withIndex().associate { it.value to it.index + 2 }
        private const val NUMBER = "(\\d{1,2}|two|three|four|five|six|seven|eight|nine|ten)"
        private val TRAILING = Regex("[ ,]+(?:btw|by the way|actually|i think|sorry|lol|though|tho|thanks|pls|please|my bad|typo|oops)[.! ]*$", RegexOption.IGNORE_CASE)
        private val NOT_THERE = Regex("\\bnot (?:to |in |on |from |with |into )?((?:the |my )?\\p{L}+)[, ]+(?=(?:but |it was |its )?(?:to |in |on |from |with |into )?\\p{L})", RegexOption.IGNORE_CASE)
        private val THINKING = Regex("^(?:how much(?: was it)?|let me (?:see|think)|hm+|umm*|erm|uh)(?: now)?[?,. ]+(?=\\S*\\d)", RegexOption.IGNORE_CASE)
        private val HUH = Regex("(?:who|what|who to|who from|to who|from who|which one|where|how|huh|hm+|what do you mean|\\?+)\\??")
        private val OUT_OF_IT = Regex("\\b(?:of it|of that|from (?:it|there|that))\\b")
        private val OUT_OF_IT_NOTE = Regex(" ?\\b(?:of it|of that|from (?:it|there|that))\\b", RegexOption.IGNORE_CASE)
        private const val SOMEBODY = "(?:my (?:friend|cousin|brother|sister|colleague|roommate|flatmate|mate) )?"
        private val REPLIES = listOf(
            "(?:and |but )?(?:she|he|they)(?:'s| has| have| needs?| must)(?: got)?(?: to)? (?:pay|give) (?:me|it) back.*" to "it's a loan",
            "(?:it'?s|that'?s|that was|it was) (?:a |just a )?loan,? (?:and )?(?:i'?ll|i will|i have to|i must|i need to|to be) (?:return|repay|pay|give) .*" to "thats a loan i have to give it back",
            "(?:no,? |wait,? |oh,? )*(?:that'?s|this is|that is|that was) (?:wrong|not right|incorrect),? (?:it was |it'?s |should be )?(?=.*\\d)(.*)" to "no it was \$1",
            "(?:no,? |wait,? |oh,? )*(?:forget|scratch|ignore|cancel) (?:that|it),? (?:it was |it'?s |should be )(?=.*\\d)(.*)" to "no it was \$1",
            "(?:sorry,? |oh,? )*wrong day,? (?:it was |that was |should be )?(.+)" to "that was \$1",
            "(?:sorry,? |oh,? |wait,? )*(?:it|that|this|those) (?:was|were|is) (?:for|from) ((?:the day before )?yesterday|last night|(?:last |on )?(?:mon|tues|wednes|thurs|fri|satur|sun)day)" to "that was \$1",
            "(?:it|that) was (?:a |just a |my )?(?:present|gift)\\b.*" to "not a loan its a present",
            "(?:and )?(?:the )?(?:again|same|same again|the same) (?:coming|going|on the way|for the way) (?:back|home)" to "same again",
            "take (?:off|out|away) (?:the )?(\\p{L}+(?: \\p{L}+)?)" to "remove the \$1",
            "from (?:the )?cash in my (?:pocket|wallet|purse)" to "from cash",
            "$SOMEBODY(?!(?:i|he|she|they|we)\\b)(\\p{L}+) will pay me back for (?:his|hers|her|their|theirs)\\b.*\\bhalf\\b.*" to "split it with \$1",
            "(\\p{Sc}?\\d[\\d.,]*) actually" to "no it was \$1",
            "half (?:of (?:that|it) )?(?:is|was) (?!mine)(\\p{L}+)'s\\b.*" to "split it with \$1",
            "(?:we )?split (?:it )?(?:two|three|four|five|six|\\d) ways? with ((?:\\p{L}+,? )*(?:and )?\\p{L}+?)(?:,? (?:and )?i paid.*)?" to "split it with \$1",
            "$SOMEBODY(?!(?:i|he|she|they|we)\\b)(\\p{L}+)(?:'ll| will| is going to) (?:give|pay|send) (?:me )?(?:back )?half(?: back)?.*" to "split it with \$1",
        ).map { (a, b) -> Regex(a, RegexOption.IGNORE_CASE) to b }
        private val GAVE_THEM = Regex("(?:i )?(?:gave|paid|sent) (?:him|her|them)(?: back)? (\\p{Sc}?\\d[\\d.]*)(?: of (?:it|that))?((?: (?:in|from|with|by) .+)?)", RegexOption.IGNORE_CASE)
        private val TO_THERE = Regex("(?:it (?:was|went) )?(?:to|into) (?:my |the )?(\\p{L}+(?: \\p{L}+)?)", RegexOption.IGNORE_CASE)
        private val EARNED_TIPS = Regex("^(?:i |we )?(?:got|made|received|earned|took) (?:home )?\\p{Sc}?\\d[\\d.]*(?: \\p{L}+)? (?:in |from |of )?tips?\\b(?! (?:for|to) (?:the|him|her))", RegexOption.IGNORE_CASE)
        private val THE_OTHER_WAY = Regex("(?:no|wait|oh|actually)[, ]+(?:no,? )?(?!i\\b|he\\b|she\\b|they\\b)(\\p{L}+) (?:paid|gave|sent) (?:it to )?me", RegexOption.IGNORE_CASE)
        private val SAID_AGAIN = Regex("it was (\\p{Sc}?\\d[\\d.]*\\d|\\d)(?: \\p{L}+)?,? ((?:on|from|with|by) .+)", RegexOption.IGNORE_CASE)
        private val MORE_OF_IT = Regex("(?:no,? |oh,? )?make (?:it|that) (two|three|four|five|six|seven|eight|nine|ten)(?: of them)?", RegexOption.IGNORE_CASE)
        private val ONLY_ONE = Regex("\\b(?:one|1|a single) \\p{L}", RegexOption.IGNORE_CASE)
        /** What the bank or the machine takes, not the gym's fee or what the barber charged. */
        private val FEE = Regex("(?:^|\\b(?:a|an|the|as|of|in|for|with|its|their|transfer|bank|atm|service|transaction|withdrawal|cash ?out|bkash|extra|small|\\d) )(?:fees?|charges?|commission)\\b|(?:^|\\b(?:they|it|atm|bank|bkash|agent|machine|also|got) )charged\\b(?! me \\d+$)")
        private val NOT_WHO = Regex("not (\\p{L}+)[, ]+(?:it was |its |it's |but )?(\\p{L}+)")
        private val INSTEAD = Regex("(?:(?:i )?(?:meant|mean|said) |it was |should be |(?:it )?went )*(from|to|into|in)? ?((?:the |my )?\\p{L}+(?: account)?)(?:,? not .*)?")
        private val ITS = Regex("(?:it'?s|its|it is|it was|that'?s|that is|that was) (\\$?\\d.*)")
        private val FOR_LOAN = Regex("\\b(?:money|cash|loan|what|that|the \\d+) (?:that )?i (?:had )?(lent|loaned|owed|owe|borrowed)\\b")
        private val PAID_IT = Regex("^(?:i )?(?:have )?(?:just |already |now )*(?:paid|returned|settled|cleared|gave) (?:it|him|her|them|that)\\b")
        private val ALL_OF_THEM = Regex("(?:(?:and|oh|all right|ok) )*(both|all|everything|all of (?:it|them|that)|all three)(?: of them)?(?: (?:was|were|is|are|paid|went|came|on autopay))*(?: (?:out of|on|with|from|by|in|via|using))+ ((?:my |the )?\\p{L}[\\p{L} ]*)")
        private val FORGET = Regex("(?:(?:no|oh|actually|wait|ok)[, ]+)*(?:forget|scrap|drop|skip|ignore|leave out|take out|cancel) (?:about )?(?:the |my |that )?(\\p{L}{3,}(?: \\p{L}+)?)(?:,.*| (?:my|i|he|she|they|it) .*)?")
        private val MADE_TO = Regex("(?:(?:no|oh|actually|wait|sorry)[, ]+)*make (?:it|that) (?:\\d+|two|three|four|five|six)(?: \\p{L}+)?,? (?:so |that'?s |it'?s |and )?(\\$?\\d[\\d.,]*)(?: (?:dollars|bucks))? ?(?:altogether|total|in total|in all|all together)?")
        private val PAID_SOME = Regex("(?:(?:and|but|then|i|just|already) )*(?:paid|gave|sent) (?:him|her|them)(?: back)? (\\$?\\d[\\d.,]*)(?: (?:dollars|bucks))?(?: (?:of it|of that|just now|already|today|back|so far|in cash|from .*|with .*))*")
        private val OWES_ME_THEN = Regex("(?:(?:no|oh|wait|sorry|actually|other way round)[, ]+)*(?:he|she|they|it'?s (?:him|her|them) who|\\p{L}+) owes? me(?: (?:that|it|not me|i mean))?")
        private val FELL_THROUGH = Regex("\\b(?:it|that|payment|they)? ?(?:did ?n[o']?t go through|got (?:declined|cancell?ed|rejected)|was (?:declined|cancell?ed|rejected)|bounced|fell through|never happened|didn'?t happen)\\b")
        private val WAS_GIFT = Regex("(?:(?:no|nah|oh|actually|well|yeah|yes)[, ]+)*(?:it|that)(?:'?s| was) (?:just )?(?:a |my )?(?:\\p{L}+ )?(?:gift|present)(?: (?:from|for) .*)?")
        private val OWES_OF_IT = Regex("(?:(?:and|but|oh|so) )*(?:my )?(\\p{L}+) (?:still )?owes? me (\\$?\\d[\\d.,]*)(?: (?:dollars|bucks))?(?: back)? (?:of|for|from) (?:that|it|this)")
        private val TOOK_BACK = Regex("\\b(?:i )?(?:returned|took|sent|brought) (?:it|them|that)(?: back| in)?\\b(?=.*\\b(?:back|refund\\w*)\\b)|^(?:they |shop |the shop )?refunded (?:me|it)\\b|\\bgot (?:a|my|the) (?:full )?refund\\b|\\bgot (?:my|the) money back\\b")
        private val BY_CARD = Regex("(?:(?:by|on|with|via|paid by|paid with|paid) )?(?:my |the )?(?:debit |bank )?card(?: payment)?")
        private val IN_CASH = Regex("(?:(?:he|she|they|\\p{L}+) )?(?:handed|gave|gives|paid) (?:it|them|that|the money|me)?(?: to me| me)? ?(?:in|as) cash")
        private val ABOUT_IT = Regex("^(?:(?:and|oh|but|actually) )*(?:i |we )?(?:paid|did|got|bought|had) (?:it|that|them)\\b|^(?:(?:and|oh|but|actually) )*(?:it|that|this|they)(?:'?s| was| were| is)?\\b|\\bcame out of\\b|\\bwent out\\b")
        private val AGO = Regex("\\b(?:\\d+|two|three|four|five|six|seven) (?:days?|weeks?|months?) ago\\b")
        private val KEEPS_IT = Regex("\\b(?:gift|present|not a loan|(?:he|she|they) can keep (?:it|that)|for (?:him|her|them) to keep|don'?t want it back)\\b")
        private val THEY_PAID = Regex("^(\\p{L}+) (?:bought|paid(?: for)?|covered|got|treated) (?:it|that|this|mine|for it|me)\\b")
        private val BOTH = Regex("(both|all)(?: of (?:them|it|that))?(?: (?:was|were|is|are|paid))?(?: (?:with|from|on|by|in|through))? ((?:my |the )?\\p{L}+(?: card| account)?)")
        private val SAME_WAY = Regex("\\bsame (?:way|place|card|account)\\b")
        private val SAME_WAY_NOTE = Regex(" ?\\b(?:the )?same (?:way|place|card|account)\\b", RegexOption.IGNORE_CASE)
        private val ANOTHER = Regex("(?:and )?(?:another|one more|again) (\\$?\\d[\\d.,]*)(?: (?:just now|now|today|again))?")
        private val IS_LOAN = Regex("\\b(?:it'?s|its|that'?s|thats|it was|as) a loan\\b|\\b(?:have to|must|need to|will|gotta) (?:give|pay|send|return) (?:it|that|him|her|them)(?: back)?\\b")
        private val TAKE_OFF = Regex("\\b(?:take|knock|took) (\\$?\\d[\\d.,]*) off\\b")
        private val AGAIN = Regex("(?:(?:and |then )?(?:the )?same(?: again| thing| thing again| one| amount)?(?: (?:coming back|going back|on the way (?:back|home)|back|home|there|for (?:my |the )?\\p{L}+|today|tonight|this morning))?|again|another(?: one| of those| of them)?|one more|and again|same again please|had it again)")
        private val TWICE = Regex("(?:it was |i (?:got|had|bought) )?(?:make that (two|three|four|five|six|[2-6])(?: of (?:them|those))?|there and back.*|both ways.*|double(?: it| that)?|twice|x ?$NUMBER|(?:there (?:are|were) )?$NUMBER of (?:those|them|these)(?: actually| in fact)?)")
        private val MORE_OF = Regex("(?:i )?(?:buying|bought|got|getting|took|had)? ?$NUMBER more(?: of (?:them|those))?(?: (?:for |at )?(?:the )?same price)?")
        private val COUNTED = Regex("^(?:it was |there were |i (?:got|bought|had) )?(\\d{1,3})(?: (?:of the )?(\\p{L}{3,}))?(?: not \\d+)?$")
        private val NEVER_MIND = Regex("(?:didn'?t|did not|never) (?:actually |even )?(?:buy|bought|pay|paid|take|get) (?:it|that|them)|\\b(?:don'?t|do not|dont) (?:put|add|count|log|save|write|include) (?:it|that|this)\\b|^(?:please )?(?:remove|delete) (?:it|that|this)\\b|\\b(?:delete|remove|scrap|cancel|undo) (?:that|this)\\b(?!.* (?:one|and put|instead))|, ?(?:remove|delete) (?:it|that)$|\\bcancell?ed (?:it |before )|\\bforget (?:it|that|about it|about that)\\b")
        private val REMOVE = Regex("(?:please )?(?:remove|delete|scrap|drop|cancel|take out|forget|without) (?:the )?(.+)")
        private val ON_SOMEONE = Regex("(?:the )?(.+?) (?:was|were) (?:on (?!me\\b|my\\b|top)\\p{L}+|free|a gift|not mine|paid by \\p{L}+).*")
        private val THE_ONE = Regex("(?:the )?(.+?) (?:was|were|is|are|cost)(?: actually| really)? (\\$?\\d[\\d.,]*(?: .*)?)")
        private val MAKE_IT = Regex("^(?:make|change) (?:it|that)(?: to)? (\\$?\\d[\\d.,]*)(?=,|\\D*$)(?! (?:in|from|with|for|cash|bank))")
        private val ON_TOP = Regex("(?:plus|and|with)? ?(?:i )?(?:gave|tipped)? ?(?:him|her|them|the \\p{L}+)? ?(\\$?\\d[\\d.]*) (?:extra|on top|more on top)|(?:plus |and |with )?(?:an? )?(?:\\p{L}+ )?(?:extra|on top)(?: was| for)? (\\$?\\d[\\d.]*)")
        private val GAVE_BACK = Regex("^(?:and |then |but )*(?:he|she|they|\\p{L}+) (?:already |just |has |have )*(?:returned it|returned the money|paid (?:me|it) back|paid me back|gave (?:it|me the money) back|sent it back|paid it all back|gave it all back)(?: already| today| now)?$")
        private val TO_THE = Regex("(?:to|for|at) (?:the |my |a |an )?(\\p{L}+(?: \\p{L}+)?)")
        private val RETURNED = Regex("\\b(?:returned|sent|gave|took) (?:it|them|that) back\\b|\\breturned (?:it|them)\\b|\\bgot (?:the|my|all the|all my) money back\\b|\\bgot (?:a |the )?(?:full )?refund\\b")
        private val MY_TREAT = Regex("\\bmy treat\\b|\\bforget the split\\b|\\b(?:it'?s |its )?(?:all )?on me\\b|\\bno need to (?:pay|split)\\b|\\bi(?:'ll| will)? (?:pay|paid|cover|covered) (?:for )?(?:it all|everything|everyone|all of it)\\b")
        private val JUST_US = Regex("\\b(?:just|only) (?:me and |me n |me & )(.+)$")
        private val NAMED = Regex("\\b(?:name is|named|name's|called|it'?s with|names?) (\\p{L}{2,})$", RegexOption.IGNORE_CASE)
        private val JOINING = Regex("^(?:from|to|for|its|it's|it is|on|into|by|bank to|cash to) ")
        private val LINKS = Regex("^(?:(?:yes|yep|hmm+|and|but|oh|so|actually|wait|no|well|yeah|ok|okay|hey|also|then|btw)[ ,]+)+", RegexOption.IGNORE_CASE)

        /** The words to remember for entries that were changed since. */
        fun retold(entries: List<Entry>, book: Book): String =
            entries.singleOrNull()?.takeIf { it.kind == Kind.EXPENSE && it.note.isNotEmpty() }?.let { "${it.note} ${book.money.plain(it.amount).replace(",", "")}" + if (it.picked) " with ${book.name(it.account)}" else "" }.orEmpty()

        private val ROUND = Regex("\\b(?:(?:the )?other way (?:a?round)|the opposite|backwards|the wrong way (?:a?round)|in reverse|reversed|swapped)\\b")
        private val WAS_ABOUT = Regex("^(?:no[, ]+|oh[, ]+|actually[, ]+|wait[, ]+)*(?:it|that|this|he|she|they|i)(?:'s|'m| was| is| were)? ")
        private val EACH = Regex("\\b(?:each|apiece|a piece|per piece|ea)\\b")
        private val UNDER = Regex("^(?:(?:no|oh|wait|actually|sorry|please|can you|and)[ ,]+)*(?:put|file|count|mark|move|log|set|make|change|sort)? ?(?:it|that|this|that's|it's)?(?: should be| is| was| goes)? ?(?:under|as|into|in|to|for) (?:the )?([a-z]+)(?: category| section| kind)?(?:,? (?:not|instead of) (?:the )?[a-z]+)?$")
        private const val PAYS = "(?:pay(?: for)?|buy|get|order|do|put|take)"
        private const val BY = "(?:with|from|using|by|via|through|on|out of|in)"
        private const val ALWAYS_WORD = "(?:always|usually|normally|every ?time|from now on,?)"
        private val EVERYTHING = Regex("(?:everything|every thing|stuff|things|anything|it all)(?: else)?", RegexOption.IGNORE_CASE)

        /** Pattern, group of the thing (0 for everything), group of the account. */
        private val ALWAYS = listOf(
            Triple("^(?:please )?(?:i )?$ALWAYS_WORD (?:i )?(?:pay|use|using)(?: (?:with|by|from|using))? (?:my )?(\\S+(?: \\S+)?) (?:for|when i (?:buy|get|pay)) (.+)$", 2, 1),
            Triple("^(?:please )?(?:i )?$ALWAYS_WORD (?:i )?$PAYS (.+?) $BY (?:my |the )?(\\S+(?: \\S+){0,2})$", 1, 2),
            Triple("^(.+?) (?:is|are|comes|goes|should be|should come)?(?: out)? ?always (?:is |are |comes |goes |paid )?(?:$BY )?(?:my |the )?(\\S+(?: \\S+)?)$", 1, 2),
            Triple("^(?:please )?(?:i )?$ALWAYS_WORD (?:i )?(?:pay|use)(?: $BY)? (?:my |the )?(\\S+(?: \\S+)?)$", 0, 1),
        ).map { (p, a, b) -> Triple(Regex(p, RegexOption.IGNORE_CASE), a, b) }

        private val OWES_ME = Regex("\\b(?:owes? me|owe to me|has to pay me)\\b", RegexOption.IGNORE_CASE)
        private val WHO_FILLER = Regex("^(?:(?:oh|um|uh|sorry|it's|its|it was|that's|that was|to|from|for|my friend|a guy named|a guy called|someone called|someone named|called|named) )+", RegexOption.IGNORE_CASE)
        private val BACK = Regex("(?:no |oops |oh |wait |sorry |actually |please )*(?:undo|go back|change it back|put it back)(?: (?:that|it|this|the change|the last change))?(?: please)?")
        private val UNDO = Regex(
            "(?:no |oops |oh |wait |sorry |actually |nah |please |can you )*(?:undo|delete|remove|cancel|scratch|scrap|ditch|drop|void|erase|take back|forget|discard|ignore)(?: (?:that|it|this|the last|last|one|entry|thing|the last one|expense|please))*|(?:that|it) was (?:a |by )?(?:mistake|wrong)|(?:oops )?(?:that's|that is) (?:wrong|a mistake)|(?:no |oops |oh |wait |sorry |actually |nah |please )*(?:undo|delete|remove|cancel|scratch|scrap|ditch|drop|void|erase|forget|ignore)(?: (?:that|it|this))(?: (?:one|entry|last one))?[, ]+\\D*|(?:that|it|this) (?:never|didn't|did not) (?:actually |really )?happen(?:ed)?|take (?:that|it) back(?:[, ]+\\D*)?|never ?mind",
        )
        private val SKIP = Regex("(?:skip|later|not (?:quite )?sure(?: yet)?|no clue|can't remember|i forgot|not now|never ?mind|i don't know|dont know|don't know|idk|doesn't matter|whatever|leave it|no idea|cancel|forget it)(?: it)?")
        private val MARK = Regex(
            "^(?:not \\S+(?: \\S+)?, |wrong[ ,.]+|i mean[ ,.]+|(?:the |that )?(?:amount|price|number|total|sum|account|place|date|day|name)(?: (?:is|was|'s))? (?:wrong|off|incorrect|not right)[ ,.:;]*|wrong (?:amount|price|number|account|place|day|date)[ ,.:;]*|(?:no|nope|nah|oh|ah|hmm|hm|umm?|ugh|damn|my bad|sorry|oops|only|wait|actually|correction|i meant|i mean|meant|change (?:it|that)(?: to)?|make (?:it|that)|it should (?:be|have been)|should (?:be|have been)|(?:it|that) (?:was|is) actually|not that)\\b[ ,.:]*)+(?:(?:it|that|this) (?:was|is|were)\\b *|(?:it|that)'s *)?",
        )
        private val WAS = Regex("^(?:(?:the )?(?:amount|price|total) (?:was|is|should be|should have been)|(?:it|that|this) (?:was|is|came|went|goes)|(?:it|that)'s|i (?:paid|used)(?: (?:it|that))? (?:with|from|using|by)?|paid (?:it |that )?(?:with|from|by|using)|(?:put|call|name|rename) (?:it|that)|add (?:a )?note|note:)\\b(?!.* for \\d)")
        private val PURE_PLACE = Regex("^(?:from|with|using|by|via|use) \\S+(?: \\S+)?(?: \\S+)?$")
        private val SPLIT_IT = Regex("^(?:i |and |so |just )*(?:split|divided?|sorted|put) (?:it|that)(?: up)?[ ,:]+(?=\\p{Sc}?\\d)", RegexOption.IGNORE_CASE)
        private val WHAT_FOR = Regex("(?:it |that |this )?(?:was |is )?for (?:my |the |some |our )?([\\p{L} ]{3,30})")
        private val FOR_WHOM = Regex("^(?:it |that |this )?(?:was |is )?for (?!\\p{Sc}?\\d)")
        private val NAMING = Regex("^(?:no|nope|sorry|oops|wait|actually|i meant?|meant|call|name|rename|it was|that was|it's|that's|change|add|note|make|put|not|nah|oh|hmm)\\b")
        private val NOT_THAT = Regex("(?:, ?)?\\bnot (?:(?:the|my|from|with|in|on|to|a) )*\\S+(?: ?(?:dollars|bucks))?(?:, ?| but |$)", RegexOption.IGNORE_CASE)
        /** What people say when they mean one kind and not another. */
        private val MEANS = Kind.entries.associateWith { k ->
            Regex(when (k) {
                Kind.LEND -> "\\b(?:loan|lent|lend|will pay|pay (?:it|me) back|owes?|give (?:it )?back)\\b"
                Kind.REPAY -> "\\b(?:paid (?:me )?back|repaid|returned|owed me)\\b"
                Kind.BORROW -> "\\b(?:borrow\\w*|loan|have to|give it back|owe)\\b"
                Kind.PAY_BACK -> "\\b(?:i paid|paid (?:him|her|them|\\w+) back|i owed|settled)\\b"
                Kind.OLD_DEBT -> "\\b(?:still|owe|not yet|haven't)\\b"
                Kind.INCOME -> "\\b(?:keep|mine|gift|income|earned|got|received)\\b"
                Kind.TRANSFER -> "\\b(?:moved?|transfer\\w*|withdr\\w+|deposit\\w*)\\b"
                else -> "\\b(?:spen[dt]|bought|gift|paid for|expense|cost)\\b"
            }, RegexOption.IGNORE_CASE)
        }
        private val TODAY = Regex("(?:it was |that was )?today")
    }
}
