package app.hishab.core

import java.time.LocalDate

/**
 * A whole day, or several, told in one go: "coffee 4 this morning, then a taxi, that was 12, no wait 15. Sam paid me back
 * 20. All of it with my card." It is cut into the things that happened, and each is heard like a message of its own in one
 * conversation, so corrections, answers and "he owes half" work in the middle of it too.
 */
class Telling(private val parser: Parser, private val book: Book, private val today: LocalDate) {
    data class Item(val entry: Entry, val daysAgo: Int)

    /** [ask] is one question that is still open, about something in [items] or something without a price. [lost] are the parts nobody could read. */
    data class Told(val items: List<Item>, val counts: List<Pair<Long, Long>>, val ask: Talk.Waiting?, val lost: List<String>)

    /** Null when this is one ordinary message. */
    fun hear(said: String): Told? {
        Repaid.apart(said, parser.everyone(), parser::isName, parser::isPlace)?.let { some ->
            val each = some.map { s -> hear(s) ?: (parser.parse(s, today) as? ParseResult.Ok)?.let { r -> Told(r.entries.map { Item(it, r.daysAgo) }, emptyList(), null, emptyList()) } }
            if (each.all { it != null && it.items.isNotEmpty() && it.ask == null }) return each.filterNotNull().let { all -> all[0].copy(items = all.flatMap { it.items }) }
        }
        val text = Idioms.noSums(Repaid.tidy(said, parser.everyone(), parser::isPlace))
        // "Shirt 600, pants 900 and biryani 250, Nina will pay for the shirt"
        val (who, what, rest) = Repaid.forOne(text) ?: return heard(text)
        val t = heard(rest) ?: return heard(text)
        val at = t.items.indexOfFirst { i -> i.entry.kind == Kind.EXPENSE && i.entry.note.lowercase().split(" ").any { it.trimEnd('s') == what.trimEnd('s') } }
        if (at < 0) return heard(text)
        val name = parser.everyone().find { it.equals(who, true) } ?: who
        return t.copy(items = t.items.mapIndexed { i, x -> if (i == at) x.copy(entry = x.entry.backFrom(name).single()) else x })
    }

    private fun heard(text: String): Told? = best(text)?.let { t ->
        // Rides at a fair are fun, not travel.
        if (FAIR.containsMatchIn(text)) t.copy(items = t.items.map { i -> if (i.entry.category?.base == Category.TRANSPORT && "ride" in i.entry.note.lowercase()) i.copy(entry = i.entry.copy(category = book.now(Category.FUN))) else i }) else t
    }

    /**
     * A story can be cut in more than one way. Each way is read, and the reading that explains the most wins: every sum is
     * somewhere, nothing is lost, and what was bought sounds like a thing and not like half a sentence. The first way wins a tie.
     */
    private fun best(text: String): Told? {
        val first = told(text, 0)
        if (!readings) return first
        val doubt = first?.let { doubt(it, text) } ?: 0.0
        // The network has read thousands of stories. It is asked about every one, and only not about those where something said
        // later changes what came before.
        if (byNet && SUM.findAll(text).count() > 1 && !TAKEN_BACK.containsMatchIn(text) && !LATER.containsMatchIn(text)) runCatching { Story(parser, book, today).read(parser.mended(text)) }.getOrNull()?.let { r ->
            val told = Told(r.items.mapIndexed { i, x -> x.copy(entry = x.entry.copy(id = -(i + 1L))) }, r.counts, first?.ask?.takeIf { it is Talk.Waiting.Price }, emptyList())
            if (first == null) {
                // One message as far as the rules can see. If they read all of it, it is one.
                val one = runCatching { parser.parse(text, today) }.getOrNull() as? ParseResult.Ok
                val all = one != null && one.entries.map { it.amount }.sorted() == r.items.map { it.entry.amount }.sorted() && one.entries.all { it.note.split(" ").size <= 4 }
                return if (!all && r.sure >= 0.7 && (one == null || one.entries.size < r.items.size || one.entries.any { it.note.split(" ").size > 4 }) && !WORKED.containsMatchIn(text)) told else null
            }
            // The same sums: the rules know better where they came from and whose they are, the network what they were for.
            if (first.items.map { it.entry.amount }.sorted() == told.items.map { it.entry.amount }.sorted()) return first.copy(items = first.items.mapIndexed { n, x0 ->
                // "Two days ago was my anniversary: roses 27, ..." is about all of them.
                val x = if (first.items.all { it.daysAgo == 0 } && told.items.getOrNull(n)?.let { it.entry.amount == x0.entry.amount } == true) x0.copy(daysAgo = told.items[n].daysAgo) else x0
                val same = told.items.filter { it.entry.amount == x.entry.amount && it.entry.kind == x.entry.kind }.map { it.entry }.singleOrNull()
                val long = x.entry.note.lowercase().split(" ").filter { it.isNotEmpty() }; val short = same?.note?.lowercase()?.split(" ").orEmpty().filter { it.isNotEmpty() }
                if (same == null || x.entry.kind != Kind.EXPENSE || long.size < 3 || short.isEmpty() || short.size >= long.size || !long.containsAll(short) || same.category == null) x else x.copy(entry = x.entry.copy(note = same.note, category = same.category))
            })
            val explains = unexplained(told, text) < unexplained(first, text)
            if (r.sure >= 0.7 && (doubt >= 0.6 || explains || first.lost.isNotEmpty()) && doubt(told, text) <= doubt + 0.3) return told
        }
        if (first == null) return null
        if (doubt < 0.6) return first
        val second = runCatching { told(text, SEARCH) }.getOrNull() ?: return first
        // It has to explain more of the sums, and may not lose anything or turn spending into income.
        val better = unexplained(second, text) < unexplained(first, text) || first.lost.size > second.lost.size
        val income = { t: Told -> t.items.count { it.entry.kind == Kind.INCOME } }
        return if (better && second.items.size >= first.items.size && income(second) <= income(first) && doubt(second, text) + MARGIN < doubt) second else first
    }

    /** Sums in the text that went nowhere. */
    private fun unexplained(t: Told, text: String): Int {
        val all = t.items.map { it.entry }
        val sums = (all.map { it.amount } + t.counts.map { it.second } + all.groupBy { it.note }.values.map { same -> same.sumOf { it.amount } } + all.map { it.amount + it.paidBack }).toMutableList()
        return SUM.findAll(parser.figures(text)).count { m -> book.money.parse(m.value.trimEnd('.', ','))?.let { !sums.remove(it) } ?: false }
    }

    /** How much of a story a reading leaves unexplained. */
    internal fun doubt(t: Told, text: String): Double {
        val all = t.items.map { it.entry }
        val sums = all.map { it.amount } + t.counts.map { it.second } + all.filter { it.kind == Kind.EXPENSE || it.kind == Kind.LEND }.groupBy { it.note }.values.map { same -> same.sumOf { it.amount } } + all.map { it.amount + it.paidBack }
        val left = sums.toMutableList()
        var bad = 3.0 * t.lost.size
        for (m in SUM.findAll(parser.figures(text))) {
            val n = book.money.parse(m.value.trimEnd('.', ',')) ?: continue
            if (left.remove(n)) continue
            // A small whole number may say how many. The rest has to be money that went somewhere.
            bad += if (n in sums) 0.3 else if (n <= 20 * book.money.one && n % book.money.one == 0L) 0.4 else 1.5
        }
        // Sums out of nowhere: worked out from others, or misread.
        bad += 0.4 * left.count { n -> n in all.map { it.amount } }
        for (e in all) {
            val words = e.note.lowercase().split(" ").filter { it.isNotEmpty() }
            if (words.size > 5) bad += 0.5 + 0.1 * (words.size - 5)
            bad += 0.7 * words.count { it in NOT_IN_NAMES }
            if (e.kind == Kind.EXPENSE && words.isEmpty()) bad += 0.6
            if (e.kind == Kind.EXPENSE && e.category == null) bad += 0.3
        }
        return bad
    }

    private fun told(text: String, how: Int): Told? {
        val pieces = if (how == SEARCH) units(text) else pieces(text, how)
        if (pieces.count(::priced) < 2 && pieces.none { !priced(it) && (ALL_WITH.containsMatchIn(it) || PLACING.containsMatchIn(it) || HALF_OF.matches(it)) }) return if (DOTS_FIXED.containsMatchIn(text)) corrected(pieces) else null
        val items = mutableListOf<Item>()
        val counts = mutableListOf<Pair<Long, Long>>()
        val lost = mutableListOf<String>()
        var asked: Talk.Waiting? = null
        var last = emptyList<Entry>()
        var waiting: Talk.Waiting? = null
        var before = ""
        var day = 0
        fun put(e: Entry, ago: Int): Entry = e.copy(id = -(items.size + counts.size + lost.size + 1L) - items.size * 100L).also { items += Item(it, ago) }
        var sentence = 0
        // "Dinner was on the visa and everything else cash" only makes sense for a story, never for one message.
        var settled = false
        var topic = ""
        for (marked in pieces) {
            // Where the sentence began, so "all to bkash" is about that sentence when more follows.
            if (marked.startsWith(START)) sentence = items.size
            val piece = marked.removePrefix(START).let { p ->
                // "From the same account", "on it too": wherever the last thing was paid from.
                val place = items.lastOrNull()?.entry?.let { it.toAccount ?: it.account }
                if (place == null || !SAME_PLACE.containsMatchIn(p)) p else SAME_PLACE.replace(p, " with ${book.name(place)}")
            }
            val came = items.lastOrNull { it.entry.kind == Kind.INCOME && it.entry.account != book.cash }?.entry
            DAY_OF.matchEntire(piece)?.let { topic = it.groupValues[1] }?.let { continue }
            val named = parser.dayOf(piece, today)
            if (named != null) day = named
            // "My pocket had 50 this morning" is how it began, not something that happened.
            if (HAD.containsMatchIn(piece) || BEGAN.containsMatchIn(piece)) continue
            // "Two days, two hospital visits" counts things, not money.
            if (ONLY_COUNTED.matches(piece.trimEnd('.', '!'))) continue
            if (!priced(piece) || LAST_FEW.containsMatchIn(piece) || ALL_WITH.matchEntire(piece.trimEnd('.', '!')) != null) {
                // "All of it with my card."
                val all = ALL_WITH.find(piece)
                val place = all?.let { m -> (m.groupValues[2].ifEmpty { m.groupValues[3] }.ifEmpty { m.groupValues[6] }.ifEmpty { m.groupValues[7] }).let(::placeOf) }
                if (place != null) {
                    // "Both" is the last two, "all to bkash" is what came in, and "all with my card" is what was paid.
                    val first = if (all.value.contains(Regex("\\bboth\\b", I))) items.size - 2 else if (marked !== pieces.last() && all.value.startsWith("all", true)) minOf(sentence, items.size - 1) else 0
                    val cameIn = items.size > first && items.drop(maxOf(first, 0)).all { it.entry.kind == Kind.INCOME }
                    items.replaceAll { if (items.indexOf(it) >= first && (cameIn || it.entry.kind == Kind.EXPENSE || it.entry.kind == Kind.LEND) && (!it.entry.picked || first > 0)) it.copy(entry = it.entry.copy(account = place, picked = true)) else it }
                    last = last.map { e -> items.find { it.entry.id == e.id }?.entry ?: e }
                    if (cameIn) { asked = null; waiting = null }
                    continue
                }
                // "dinner was on the visa and everything else cash", "card for the museum and tea"
                if (placed(piece, items)) { settled = true; last = last.map { e -> items.find { it.entry.id == e.id }?.entry ?: e }; continue }
                if (CHATTER.containsMatchIn(piece) || named != null && piece.split(" ").size <= 4) continue
            }
            // "The cleaner asked for 20 and I added a 2 dollar tip" is one bill of 22.
            if (items.isNotEmpty() && last.lastOrNull()?.kind == Kind.EXPENSE) TIPPED.matchEntire(piece.trimEnd('.', '!'))?.let { m -> parser.amountIn(m.groupValues[1].ifEmpty { m.groupValues[2] })?.first }?.let { more ->
                val at = items.indexOfFirst { it.entry.id == last.last().id }.takeIf { it >= 0 } ?: return@let null
                items[at] = items[at].copy(entry = items[at].entry.copy(amount = items[at].entry.amount + more)); last = last.dropLast(1) + items[at].entry
            }?.let { continue }
            // "Water bill 33 with Leo. Paid from citi." is about what was just said.
            if (last.isNotEmpty() && !priced(piece)) PAID_WITH.matchEntire(piece.trimEnd('.', '!'))?.let { placeOf(it.groupValues[1]) }?.let { place ->
                val into = INTO.containsMatchIn(piece)
                items.replaceAll { i ->
                    val e = i.entry
                    if (last.none { it.id == e.id }) i
                    // "Took 50 out of savings. Put it in my purse." has only moved.
                    else if (into && e.kind == Kind.TRANSFER) i.copy(entry = e.copy(toAccount = place, picked = true))
                    else if (into && e.kind == Kind.EXPENSE && e.account != place && TOOK_OUT.containsMatchIn(before)) i.copy(entry = e.copy(kind = Kind.TRANSFER, toAccount = place, category = null, note = "", picked = true))
                    else i.copy(entry = e.copy(account = place, picked = true))
                }
                last = last.map { e -> items.find { it.entry.id == e.id }?.entry ?: e }
                if (asked is Talk.Waiting.Place && last.any { it.kind == Kind.INCOME }) { asked = null; waiting = null }
            }?.let { continue }
            // "120 dinner, friends owe 80.", and "two friends owe me 12 each"
            THEY_OWE.matchEntire(EACH_OWES.replace(piece.trimEnd('.', '!')) { m ->
                val n = "two three four five six seven eight nine".split(" ").indexOf(m.groupValues[1].lowercase()).let { i -> if (i >= 0) i + 2 else m.groupValues[1].toIntOrNull() ?: 1 }
                "${m.groupValues[2].ifEmpty { "friends" }} owe me ${parser.amountIn(m.groupValues[3])?.let { book.money.toTyped(it.first * n) } ?: m.groupValues[3]}"
            })?.let { m ->
                val his = parser.amountIn(m.groupValues[2])?.first ?: return@let null
                val at = last.lastOrNull()?.let { l -> items.indexOfFirst { it.entry.id == l.id } }?.takeIf { it >= 0 && items[it].entry.kind == Kind.EXPENSE && items[it].entry.amount > his } ?: return@let null
                val old = items[at]
                items[at] = old.copy(entry = old.entry.copy(amount = old.entry.amount - his))
                put(old.entry.copy(kind = Kind.LEND, amount = his, category = null, person = m.groupValues[1].replaceFirstChar(Char::uppercase)), old.daysAgo)
            }?.let { continue }
            // "Meat 34 and drinks 19, Tom owes me half of the meat."
            HALF_OF.matchEntire(piece)?.let { m ->
                val at = items.indexOfLast { it.entry.kind == Kind.EXPENSE && m.groupValues[2].lowercase().trimEnd('s') in it.entry.note.lowercase() }
                if (at < 0) return@let null
                settled = true
                val old = items[at]; val his = old.entry.amount / 2
                items[at] = old.copy(entry = old.entry.copy(amount = old.entry.amount - his))
                items.add(at + 1, Item(put(old.entry.copy(kind = Kind.LEND, amount = his, category = null, person = m.groupValues[1].replaceFirstChar(Char::uppercase)), old.daysAgo).also { items.removeAt(items.lastIndex) }, old.daysAgo))
            }?.let { continue }
            val recent = items.map { it.entry }.filter { e -> last.none { it.id == e.id } }.takeLast(10)
            // Tips earned are no extra on the last bill, and what somebody still owes is from before.
            if (piece.startsWith("received tips") || STILL_OWES.containsMatchIn(piece) || OWN_TAX.containsMatchIn(piece)) { last = emptyList(); waiting = null; before = "" }
            // "a taxi for 7", "no it was 8": a correction is about the thing said last.
            if (last.size > 1 && FIXING.containsMatchIn(piece)) { last = last.takeLast(1); before = Talk.retold(last, book) }
            // "How much was it?" is not answered by something new with a price of its own.
            if (waiting is Talk.Waiting.Price && priced(piece) && piece.split(" ").size > 3 && (runCatching { parser.parse(piece, today) }.getOrNull() as? ParseResult.Ok)?.entries?.any { it.note.isNotBlank() || it.person != null } == true) { waiting = null; before = "" }
            when (val h = Talk(parser, book, last, waiting, today, emptyList(), before, recent).hear(piece.replace(IN_THE, "").replace(FROM_THERE, " ").trim().replace(TODAY, "").replace(OF_IT, "$1").trimEnd('.', '!', ' '))) {
                // "Two days, two hospital visits" and "busy one" hold numbers, but no money.
                // "22 for both, he owes me 11" says the same thing twice.
                is Talk.Heard.Save -> if (OWES_ME.containsMatchIn(piece) && h.result.entries.singleOrNull()?.let { e -> e.kind == Kind.LEND && items.any { it.entry.kind == Kind.LEND && it.entry.person == e.person && it.entry.amount == e.amount } } == true) Unit
                else if (!priced(piece) && waiting == null && h.said == null && h.result.entries.all { it.kind == Kind.EXPENSE && it.amount < 100 * book.money.one } && Regex("\\d|\\b(?:$NUMBER|one)\\b", I).containsMatchIn(piece)) Unit else {
                    val ago = if (h.result.daysAgo > 0) h.result.daysAgo else day
                    // "Mum sent me 40 to the bank and I spent 9 of it": out of where it had just come in.
                    val source = items.lastOrNull()?.entry?.takeIf { (it.kind == Kind.INCOME || it.kind == Kind.TRANSFER) && OF_IT.containsMatchIn(piece) || FROM_THERE.containsMatchIn(piece) }?.let { it.toAccount ?: it.account }
                    val about = topic.also { topic = "" }
                    val saved = h.result.entries.map { e -> if (about.isNotEmpty() && e.kind == Kind.EXPENSE && e.note.isBlank()) e.copy(note = about, category = e.category ?: parser.guess(about)) else e }.map { put(if (source != null && !it.picked && (it.kind == Kind.EXPENSE || it.kind == Kind.PAY_BACK || it.kind == Kind.LEND)) it.copy(account = source, picked = true)
                        // "1750 into citibank... put 250 in savings": out of where the money has just come in.
                        else if (it.kind == Kind.TRANSFER && came != null && it.account == book.cash && it.toAccount != came.account && !Regex("\\bfrom\\b|\\bcash\\b", I).containsMatchIn(piece)) it.copy(account = came.account) else it, ago) }
                    last = saved
                    before = h.said ?: piece
                    waiting = h.ask?.about(h.result.entries, saved)
                    if (waiting is Talk.Waiting.Place && asked == null) asked = waiting
                }
                is Talk.Heard.Change -> {
                    val at = items.indexOfFirst { i -> h.old.any { it.id == i.entry.id } }.takeIf { it >= 0 } ?: items.size
                    val ago = h.daysAgo ?: items.getOrNull(at)?.daysAgo ?: day
                    items.removeAll { i -> h.old.any { it.id == i.entry.id } }
                    val saved = h.new.mapIndexed { i, e -> e.copy(id = -(1000L + items.size * 100 + i + counts.size)) }
                    items.addAll(minOf(at, items.size), saved.map { Item(it, ago) })
                    last = last.filter { e -> h.old.none { it.id == e.id } } + saved
                    before = h.said ?: Talk.retold(last, book)
                    if (asked is Talk.Waiting.Place && h.old.any { o -> (asked as Talk.Waiting.Place).entries.any { it.id == o.id } }) asked = null
                    waiting = h.ask?.about(h.new, saved)
                    if (waiting is Talk.Waiting.Place && asked == null) asked = waiting
                }
                is Talk.Heard.Asks -> {
                    waiting = h.ask
                    // "It was a long day" has no price because it isn't a thing.
                    if (h.ask !is Talk.Waiting.Price || BOUGHT.containsMatchIn(piece)) { if (asked == null && priced(piece)) asked = h.ask else if (priced(piece)) lost += piece } else waiting = null
                }
                is Talk.Heard.Count -> counts += h.places
                Talk.Heard.Undo, Talk.Heard.Back -> { items.removeAll { i -> last.any { it.id == i.entry.id } }; last = emptyList(); before = "" }
                is Talk.Heard.Lost -> { if (priced(piece)) lost += piece; waiting = null }
                is Talk.Heard.Rule, Talk.Heard.Dropped, is Talk.Heard.Day -> waiting = null
            }
        }
        if (asked is Talk.Waiting.Price || asked is Talk.Waiting.Person) if (waiting !== asked) asked = null
        if (items.size + counts.size < 2) return null
        // One sentence may be an ordinary message after all.
        if (!settled && pieces.count(::priced) <= 2 && pieces.all(::priced) && pieces.count { it.startsWith(START) } < 2 && items.map { it.daysAgo }.distinct().size < 2 && !TAKEN_BACK.containsMatchIn(text) && !DAY_HEAD.containsMatchIn(text) && !THEN.containsMatchIn(text)) {
            val whole = runCatching { parser.parse(text, today) }.getOrNull() as? ParseResult.Ok
            // A tip belongs to its bill, so fewer things can be right. A name that is half a sentence never is.
            if (whole != null && (whole.entries.size >= items.size || whole.entries.none { it.note.split(" ").size > 5 })) return null
        }
        return Told(items, counts, asked ?: waiting, lost)
    }

    /** One sentence with a slip in it: "two rides 6... sorry 7". Read without the slip, and paid from the place that is named after it. */
    private fun corrected(pieces: List<String>): Told? {
        val said = pieces.map { it.removePrefix(START).trim('.', ' ') }
        val r = runCatching { parser.parse(said.first(::priced), today) }.getOrNull() as? ParseResult.Ok ?: return null
        val place = said.filterNot(::priced).firstNotNullOfOrNull(::placeOf)
        return Told(r.entries.mapIndexed { i, e -> Item(e.copy(id = -(i + 1L), account = if (place != null && !e.picked) place else e.account), r.daysAgo) }, emptyList(), null, emptyList())
    }

    /**
     * Where one thing ends and the next begins can't be told from the words between them alone. So every way of cutting a sentence
     * is weighed, and the one wins in which each part makes sense: "petrol 40, my share is 10, Tunde paid it all" stays together,
     * "coffee 5 with bkash and the gardener got 25" does not.
     */
    private fun units(text: String): List<String> = pieces(text, STRONG_ONLY).flatMap { unit ->
        val said = unit.removePrefix(START)
        val small = pieces(said).ifEmpty { listOf(said) }.mapIndexed { i, p -> if (i == 0 && unit.startsWith(START)) START + p.removePrefix(START) else p.removePrefix(START) }
        if (!priced(said) || TAKEN_BACK.containsMatchIn(said)) return@flatMap small
        val cuts = (SOFT.findAll(said) + SOMEONE.findAll(said) + COMMAS.findAll(said) + ANDS.findAll(said)).map { it.range.first to it.range.last + 1 }.filter { it.first > 0 && it.second < said.length }.distinctBy { it.second }.sortedBy { it.second }.toList()
        if (cuts.isEmpty() || cuts.size > 14) return@flatMap small
        val begins = listOf(0) + cuts.map { it.second }; val ends = cuts.map { it.first } + said.length
        // The cheapest way to read everything up to each cut.
        val cost = DoubleArray(ends.size + 1) { Double.MAX_VALUE }; val from = IntArray(ends.size + 1); cost[0] = 0.0
        for (e in 1..ends.size) for (b in 0 until e) {
            if (cost[b] == Double.MAX_VALUE || ends[e - 1] <= begins[b]) continue
            val c = cost[b] + sense(said.substring(begins[b], ends[e - 1]).replace(TAIL, "").replace(KEEP, "").trim(' ', ','), first = b == 0)
            if (c < cost[e] - 1e-9) { cost[e] = c; from[e] = b }
        }
        val out = ArrayDeque<String>(); var e = ends.size
        while (e > 0) { val b = from[e]; out.addFirst(said.substring(begins[b], ends[e - 1]).replace(TAIL, "").replace(if (b == 0) NOTHING else KEEP, "").trim(' ', ',')); e = b }
        out.filter { it.isNotEmpty() }.mapIndexed { i, p -> if (i == 0 && unit.startsWith(START)) START + p else p }
    }

    /** How little sense a part makes by itself, plus a little for being a part of its own. */
    private fun sense(part: String, first: Boolean): Double = parser.senses.getOrPut((if (first) "1" else "0") + part) {
        if (part.none(Char::isLetterOrDigit)) return@getOrPut 3.0
        if (!priced(part)) return@getOrPut if (!first && PAID_WITH.matches(part.trimEnd('.', '!'))) 0.1 else if (HALF_OF.matches(part) || PLACING.containsMatchIn(part) || ALL_WITH.containsMatchIn(part)) 0.3 else 1.6
        if (!first && TIPPED.matches(part.trimEnd('.', '!'))) return@getOrPut 0.3
        val whole = runCatching { parser.parse(part.trimEnd('.', '!'), today) }.getOrNull() as? ParseResult.Ok ?: return@getOrPut 2.2
        0.3 + doubt(Told(whole.entries.map { Item(it, whole.daysAgo) }, emptyList(), null, emptyList()), part)
    }

    private fun placeOf(name: String): Long? = parser.onlyPlace(name) ?: parser.onlyPlace("my $name")

    /** Puts things that were named in the place that is named with them. False when the words are about something else. */
    private fun placed(piece: String, items: MutableList<Item>): Boolean {
        val found = mutableMapOf<Long, Long>()
        val payable = items.filter { it.entry.kind == Kind.EXPENSE || it.entry.kind == Kind.LEND }
        for (part in piece.trim('.', '!', ' ').split(Regex(",? (?:and|but) (?=(?:the |i |every|all |\\p{L}+ (?:was|were|went|came|is)))|, ", I))) {
            val m = NAMED_PLACE.find(part.trim()) ?: OTHERS_PLACE.find(part.trim()) ?: PLACE_FOR.find(part.trim()) ?: return false
            val place = placeOf(m.groups["place"]!!.value) ?: return false
            val what = m.groups["what"]!!.value.lowercase()
            if (REST.containsMatchIn(what)) { payable.filter { it.entry.id !in found && !it.entry.picked }.forEach { found[it.entry.id] = place }; continue }
            LAST_FEW.find("$what were")?.let { few ->
                val n = when (few.groupValues[2]) { "three", "3" -> 3; "four", "4" -> 4; else -> 2 }
                (if (few.groupValues[1] == "first") payable.take(n) else payable.takeLast(n)).forEach { found[it.entry.id] = place }
                true
            }?.let { continue }
            val named = what.split(Regex(",| and | n ")).map { it.trim().removePrefix("the ").removePrefix("my ").trimEnd('s') }.filter { it.length > 1 }
            val these = named.mapNotNull { n -> payable.lastOrNull { n in it.entry.note.lowercase() || it.entry.note.isNotEmpty() && it.entry.note.lowercase() in n } }
            if (these.size < named.size) return false
            these.forEach { found[it.entry.id] = place }
        }
        items.replaceAll { i -> found[i.entry.id]?.let { i.copy(entry = i.entry.copy(account = it, picked = true)) } ?: i }
        return found.isNotEmpty()
    }

    private fun Talk.Waiting.about(new: List<Entry>, saved: List<Entry>): Talk.Waiting {
        fun now(e: Entry) = new.indexOfFirst { it === e || it == e }.takeIf { it >= 0 }?.let(saved::get) ?: e
        return when (this) {
            is Talk.Waiting.Place -> copy(entries = entries.map(::now))
            is Talk.Waiting.Share -> copy(entry = now(entry))
            is Talk.Waiting.When -> copy(entry = now(entry))
            else -> this
        }
    }

    companion object {
        /** Off only to measure what reading a story in several ways is worth. */
        internal var readings = true
        /** "Both on the visa", "split it with Sam", "he owes half": about more than one thing, or a part of it. */
        private val LATER = Regex("\\b(?:both ways|each way|there and back|twice|each|half|halves|split\\w*|shar(?:e|ed|ing)|each of us|per person|will pay|pay me back|paying me back)\\b", RegexOption.IGNORE_CASE)
        /** Sums that belong together in one purchase. */
        private val WORKED = Regex("\\b(?:each|apiece|tip|tipped|discount|off|coupon|plus|minus|of it|of that|instead of|down from|change)\\b", RegexOption.IGNORE_CASE)
        internal var byNet = System.getProperty("bynet") != "off"

        private val I = RegexOption.IGNORE_CASE
        private const val NUMBER = "two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fourty|fifty|sixty|seventy|eighty|ninety|hundred|thousand"
        private val AMOUNT = Regex("(?<![\\p{L}\\d:])\\p{Sc}?\\d[\\d.,]*k?\\b(?! ?(?:%|percent\\b|per cent\\b)|\\.?\\d| ?(?:am|pm|o'?clock|st|nd|rd|th|days?|hours?|minutes?|mins?|times|people|kids|friends|of us|km|miles?)\\b)|\\b(?:$NUMBER)\\b(?! (?:of us|of them|people|kids|friends|hours?|minutes?|days?|times|o'?clock|guys|ways?)\\b)(?! (?!(?:dollars|bucks|pounds|quid|taka|rupees|pesos|naira|euros|caps|cents|times|plus|less)\\b)\\p{L}{3,}s\\b(?! (?:on|for)\\b))|\\b(?:a|one) (?:dollar|buck|quid|pound|euro|hundred)\\b", I)
        internal fun priced(s: String) = AMOUNT.containsMatchIn(s)

        private val HARD = Regex("(?<=[!?])\\s+|(?<=(?<!\\b(?:mr|mrs|ms|dr|st|no|vs|approx|e\\.g|i\\.e))\\.)\\s+|\\.{2,}\\s*|\\s*[\\n;]+\\s*", I)
        private const val DOING = "bought|paid|pay|spent|got|had|took|gave|lent|sent|put|moved|went|ordered|grabbed|picked|borrowed|owe|received|earned|made|sold|topped|filled|refilled|recharged|withdrew|tipped|treated|donated|transferred|booked|ate|returned|deposited|loaned|dropped|cashed|buy|pay|bring|collected|used|covered|kept|saved|settled|cleared|renewed|restocked|replaced|repaired|rented|subscribed|swapped"
        private const val PART = "(?:this |yesterday |last |in the |the next )?(?:morning|afternoon|evening|night)"

        /** Where one thing ends and the next may begin. What follows the cut belongs to the next. */
        private val SOFT = Regex(
            ", (?=my )|,? (?:and )?(?=(?:the )?\\p{L}+ (?:was|were|went) (?:on|from|by|with|out of) )|,? (?:and )?(?=(?:the rest|everything else|all the rest|the others?)\\b)|" +
            ",? (?:and |but |so |oh )*(?:then|after that|after this|afterwards?|later(?: on)?|next|finally|last(?:ly)?|besides that|on top of that|plus)[, ]+(?=\\p{L}|\\d)" +
                "|,? (?:and |but )?also (?=(?:i|we|$DOING)\\b)|,? and (?=(?:$DOING)\\b)" +
                "|,? (?:and |but |so |oh |oh and )+(?=(?:i|we|i'?ve|my|he|she|they|today|yesterday|tonight|(?:my |the )?\\p{L}+ (?:paid|gave|sent|owes?|lent|returned|borrowed|is paying|is giving))\\b)" +
                "|[, ]+(?=(?:oh )?(?:no wait|wait no|no no|no sorry|oh wait|wait|sorry|actually|i mean|no it was|no,? it)\\b)" +
                "|,? (?:oh )?(?:and |but )?(?=the \\p{L}+ (?:was|were) (?:actually|really|in fact) )|, (?=\\p{L}+ owes me half\\b)|,? (?=(?:i|we) (?:also |then |just |even )?(?:$DOING)\\b)|, (?=(?:$DOING)\\b)|, (?=(?:i|we) (?!paid (?:the whole|it all|all|for (?:it|all|everyone))|(?:am|will|owe|have to|need)\\b))|, (?=(?:and )?(?:today|yesterday|tonight|(?:on )?(?:mon|tues|wednes|thurs|fri|satur|sun)day)\\b)|,? (?=$PART\\b(?!,? (?:and )?then\\b|[.;]|$)(?! (?:show|shift|bus|train|snack|class|market|gown|cream)))|,? (?=(?:for|at) (?:breakfast|lunch|dinner|noon|night)\\b[, ]+(?:i|we)\\b)|,? (?=(?:yesterday|today|tonight|on (?:mon|tues|wednes|thurs|fri|satur|sun)day) (?:i|we|my|he|she|they|the|a|it|was|for|$DOING)\\b)|, (?=\\p{L}+ (?:paid|gave|sent|owes?|lent|returned|borrowed)\\b)|,? (?=on (?:the|my) way (?:home|back|there)\\b)",
            I,
        )
        /** "..., and the girl scouts got 10", "..., and chintu's friend's mother returned my 12": somebody else does something. */
        private val SOMEONE = Regex(",? (?:and |but |then )+(?=(?!(?:$DOING|for|on|at|in|with|from|a|an)\\b)(?:the |my )?(?:\\p{L}+(?:'s)? ){1,4}(?:got (?:his|her|their|back|\\p{Sc}?\\d[\\d.]*)|returned|repaid|gave (?:me|my|back)|brought (?:me|my|back|the)|paid (?:me|back)|sent (?:me|my)|(?:was|were) paid \\p{Sc}?\\d|still owes?|owes? me)\\b)", I)
        /** "Leo lent me 60, and taxi 24 shared with Sam": both have a sum of their own. */
        private val AND_ANOTHER = Regex("(?<=\\d.{0,40}), and (?!(?:of|then|it|that|he|she|they|i|we|my|his|her|their|the (?:other|rest)|half|each|both|all|tip|tax|delivery|shipping)\\b)(?=(?:(?!of it|of that|each|half|share|owes?|back)[\\p{L}' ]){3,40}\\p{Sc}?\\d)", I)
        /** "He's paying me half" says enough without a sum. */
        private val HALF = Regex("\\b(?:(?:he|she|they)(?:'?s|'?re|'?ll| is| are| will)? (?:pay(?:ing|s)?|owes?|giv(?:es?|ing))(?: me)?|owes? me) (?:back )?(?:the |his |her |their |a )?(?:other )?half\\b", I)
        /** "Two rides 7 for the rides" */
        private val SAID_TWICE = Regex("\\b((?:two|three|four|five|\\d) (\\p{L}{3,})) (\\p{Sc}?\\d[\\d.]*) for (?:the |all )?\\2\\b", I)
        private val FAIR = Regex("\\b(?:fun ?fair|fair|theme park|amusement park|carnival|circus)\\b", I)
        /** "500... I mean 5.00", "three hundred... joke, 13" */
        private val DOTS_FIXED = Regex("(?:\\p{Sc}?\\d[\\d.]*?|(?:$NUMBER)(?:[ -](?:$NUMBER))*)\\.{2,} ?(?:(?:i mean|no|wait|sorry|joke|jk|oops|actually)[, ]+)+(?:it was |only )?(\\p{Sc}?\\d[\\d.]*|(?:$NUMBER)\\b)", I)
        private val SAME_PLACE = Regex(",? (?:also )?(?:from|with|on|out of|using) (?:the )?same (?:account|card|place|wallet|one)\\b|,? (?:on|with|from) it (?:too|as well|also)\\b", I)
        private const val STRONG_ONLY = 9
        private const val SEARCH = 5
        /** How much better the second reading has to be. */
        internal var MARGIN = 0.25
        private val NOTHING = Regex("(?!)")
        /** Words that only ever stand between two different things. */
        private val STRONG = Regex("[, ]+(?:and |but |so |oh )*(?:then|after that|after this|afterwards?|later(?: on)?|also|besides that|on top of that)[, ]+(?=\\p{L}|\\d)", I)
        private val ENDS_IN_SUM = Regex("(?:\\d|\\b(?:$NUMBER))$", I)
        private val TIPPED = Regex("^(?:and |then |so |i |we |also )*(?:added|gave (?:him|her|them)|left(?: him| her| them)?|tipped(?: him| her| them)?|plus|with) (?:a |an )?(\\p{Sc}?\\d[\\d.]*|(?:$NUMBER))(?: dollars?| bucks?)?(?: more)?(?: extra| as a| on top| tip| delivery(?: fee| charge)?| service| for the)*$|^(?:and |plus |with |paid |i |we )*(?:a |an )?(\\p{Sc}?\\d[\\d.]*|(?:$NUMBER))(?: dollars?| bucks?)? (?:tip|delivery|shipping|service)(?: fee| charge)?$", I)
        private val PAID_WITH = Regex("^(?:and |so |i |it |all |he |she |they |that |was |just |have |now |its |it's )*(?:(?:paid|pay|charged|put|went|covered|kept|sent|stuck|dropped|took|came|settled|did)(?: it| that| the lot| for it| him| her| them| me| straight| right| all| off| out)*)? ?(?:from|with|by|on|w|w/|using|in|to|into|out of|through|via|off) (?:my |the |our )?((?:credit |debit |bank |citi )?(?:cash|card|bank|wallet|purse|pocket|savings|visa|bkash|b-kash|bikash|bcash|citi|citibank|plastic|account))(?: card| account)?(?: now| already| today| this morning)?$", I)
        private val PAID_SO = Regex(",? ?\\b((?:i |he |she |they )?(?:paid|covered) (?:it |for it |him |her |me )?(?:from|with|by|on|w|w/|using|via|through)? ?(?:my |the )?(?:bkash|b-kash|citi(?:bank)?|visa|cash|card|credit card|debit card|bank|savings|wallet))(?:,? and |[,;] ?|\\. |$)(?=\\S|$)", I)
        /** "Spotify took 5.99 off my card" is a payment, no discount. */
        private val OFF_MY_CARD = Regex("\\b(\\p{L}+) (?:took|charged|takes) (\\p{Sc}?\\d[\\d.]*) (?:off|from) (?:my |the )?(credit card|debit card|card|visa|bank|account)\\b", I)
        /** "He sent it to my bank, then ...", "it's in the bank now, ..." is about what came before it. */
        private val PUT_SO = Regex("[,.]? \\b((?:and |so )?(?:(?:i |he |she |they )?(?:just )?(?:put|sent|kept|stuck|charged|dropped|got|paid) it (?:all |straight )?(?:from|with|by|on|in|to|into|through|via|off|out of) (?:my |the )?|(?:it|the money)(?:'?s| is| went) (?:all )?(?:in|on|into|to) (?:my |the )?)(?:bkash|b-kash|citi(?:bank)?|visa|cash|credit card|debit card|card|bank|savings|wallet|purse|pocket)(?: card| account)?(?: now| already)?)(?:,? (?:and then|and|then) |[,;.] ?|$)(?=\\S|$)", I)
        /** "Petrol 40, my share is 10, Tunde paid it all" */
        private val SHARE_OF = Regex("\\b(\\p{L}+(?: \\p{L}+)?) (\\p{Sc}?\\d[\\d.]*),? (?:and |so )?my (?:share|part|half) (?:is|was) (\\p{Sc}?\\d[\\d.]*\\b),? (?:and |but |because )?(?!i\\b)(\\p{L}+) paid (?:it all|for (?:it|all|everyone|us)(?: all)?|the whole (?:thing|bill|lot)|everything|all of it)", I)
        /** "Saved 10 on the headphones, paid 49" */
        private val SAVED_ON = Regex("\\bsaved \\p{Sc}?\\d[\\d.]* on (?:the |my |some |a )?(\\p{L}+(?: \\p{L}+)?)[,.]? (?:and |but |only )?(?:i )?paid (?:only )?(\\p{Sc}?\\d[\\d.]*)", I)
        /** "Drove 4 airport runs, made 120" */
        private val DROVE = Regex("\\b(?:drove|did|worked|finished|had|made) (?:\\d{1,2}|$NUMBER) (?:\\p{L}+ )?(?:runs|rides|trips|deliveries|shifts|hours|jobs|gigs|fares)(?: today)?[,.]? (?:and |i )*(?:made|earned|got) (?=\\p{Sc}?\\d)(\\p{Sc}?\\d[\\d.]*)", I)
        /** "Saving 15 of it" */
        /** "Friday after class: bowling 9" is about Friday. */
        private val DAY_HEAD = Regex("^((?:on )?(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day|today|yesterday))(?: \\p{L}+){0,4}: (?=.*\\d)", I)
        /** "Me and Sam split a large pizza, it was twenty and he paid, so I owe him ten" */
        private val BOTH_HAD = Regex("\\b(?:(?:me|i) and (\\p{L}+)|(\\p{L}+) and (?:me|i)) (?:split|shared|had|did|got|ate|took) (?:a |an |the |some )?(\\p{L}+(?: \\p{L}+){0,2}?),? (?:it was |that was |for |came to |which was )?(\\p{Sc}?\\d[\\d.]*\\d|\\d|(?:$NUMBER)(?:[ -](?:$NUMBER))*)(?: dollars?| bucks?)?(?: altogether| in total| total| in all)?,? (?:and |but )?(?:he|she|they) paid(?: for it| it all| the bill)?,? (?:(?:and |so )*i owe (?:him|her|them) (\\p{Sc}?\\d[\\d.]*\\d|\\d|(?:$NUMBER)(?:[ -](?:$NUMBER))*)|(?:and |so )*(?:my half i(?: still)? owe(?: him| her)?|i(?: still)? owe (?:him|her|them)(?: my| the)? half))", I)
        /** "Fishing was good, sold snapper for 85 and lobster for 120" */
        private val WENT_WELL = Regex("(?:^|(?<=[.!?] ))[^,.\\d]{3,30} (?:was|is|went) (?:good|great|slow|busy|ok|okay|fine|bad|quiet|well|alright), (?=.*\\d)", I)
        private val OF_TAKINGS = Regex("(\\p{Sc}?\\d[\\d.]*) of (?:the|my) (?:takings|money|sales|profits?|cash|earnings)\\b", I)
        private val AS_A_LOAN = Regex("\\b(?:got|received|took) (\\p{Sc}?\\d[\\d.]*) from (?:the |my )?([\\p{L}-]+) as (?:a )?loan (?:in|into|to|on) (?:my |the )?(\\p{L}+)", I)
        private val CAME_OVER = Regex("\\b(?:my |the )?(\\p{L}+(?: in law)?) (?:came (?:over|by|round|along)|visited|stopped by|dropped by)[.,] (?:and )?(?:he|she|they) (?=(?:borrowed|returned|lent|gave|paid)\\b)", I)
        /** "Cash fares 86, fuel 40", "sales 130 cash": what came in, said in one word. */
        private val ONLY_FARES = Regex("(^|[.!?:,;] )(?:cash |today'?s |total |my |the )?(fares|sales|takings) (\\p{Sc}?\\d[\\d.]*\\d|\\d)( cash)?(?=[,.;]|$| and )", I)
        private val LET_TAKE = Regex("\\blet (?:(?:aling|mang|auntie|uncle|mr|mrs|old|the|my) )?(\\p{L}+) (?:take|have) (\\p{Sc}?\\d[\\d.]*\\d|\\d)(?: worth)?(?: of \\p{L}+)? on (?:credit|tick|tab)", I)
        private val SOLD_TWO = Regex("\\bsold (?:a |an |the |my |some )?(\\p{L}+(?: \\p{L}+)?) for (\\p{Sc}?\\d[\\d.]*) and (?:a |an |the |my |some )?(\\p{L}+(?: \\p{L}+)?) for (\\p{Sc}?\\d[\\d.]*\\d|\\d)", I)
        private val SOLD_MY = Regex("\\bsold (?:my |some )?\\p{L}+(?: today)?, (?=(?:\\d{1,2}|(?:$NUMBER)) \\p{L}+ (?:at|for) )", I)
        private val USED_CARD = Regex("(\\bvisa\\b[^.]*?\\d[^.]*?(?:\\.\\d+)?[^.]*?)\\bused (?:the|my) card(?: again)? for ((?:[^.]|\\.(?=\\d))+)", I)
        /** "Had dim sum with Mei, 42 and we went halves, she paid" */
        private val HALVES = Regex("\\b(?:had|got|ate|shared|did) (?:a |an |the |some )?(\\p{L}+(?: \\p{L}+){0,2}) with (\\p{L}+),? (?:it was |for |came to )?\\p{Sc}?(\\d[\\d.]*\\d|\\d),? (?:and )?(?:we )?(?:went (?:halves|dutch|half and half)|split it|shared it)[^.,]*,? (?:and |but )?(?:he|she|they) paid\\b", I)
        /** "Bread 2 today and milk 3 yesterday" are two days. */
        private val TWO_DAYS = Regex("\\b(today|yesterday|last night|this morning|(?:on )?(?:mon|tues|wednes|thurs|fri|satur|sun)day),? (?:and|but|then) (?=[^.!?]*\\d[^.!?]*\\b(?:today|yesterday|last night|this morning|(?:mon|tues|wednes|thurs|fri|satur|sun)day)\\b)", I)
        private val PAYDAY = Regex("\\bpay ?day[!,.]* (?=\\p{Sc}?\\d[\\d.,]* (?:in|into|to|at) )", I)
        private val PART_HEAD = Regex("(?:^|(?<=[.!?]\\s))(?:in the )?(?:morning|afternoon|evening|night|noon)[:,]? (?=(?:i|we|the|my|\\p{L}+ (?:came|gave|paid|borrowed|sent))\\b)", I)
        /** "Nadia took bread on credit for 3 and paid off her old 10" */
        private val ON_CREDIT = Regex("\\b(\\p{L}+) took (?:some |a |an |the )?(\\p{L}+(?: \\p{L}+)?) on (?:credit|tick|tab),? (?:for )?(\\p{Sc}?\\d[\\d.]*?)(?:,? (?:and|then) (?:paid off|settled|cleared|paid) (?:his|her|their) (?:old|earlier|last|previous) (?:one |debt |tab |bill )?(?:of )?(\\p{Sc}?\\d[\\d.]*\\d|\\d))?(?=[ ,.!]|$)", I)
        private val FARES = Regex("\\b(?:\\d{1,2} |(?:$NUMBER) )?(?:fares|passengers|rides) (?:came to|made|brought in|added up to) (\\p{Sc}?\\d[\\d.]*?)( cash)?(?:,? (?:and )?(?:one|another|the other)(?: was| paid)? (?:on|by|with|through) (\\p{L}+) (?:for |was )?(\\p{Sc}?\\d[\\d.]*\\d|\\d))?(?=[ ,.!]|$)", I)
        /** "Takings today: braids 40, wash 15, both cash" */
        private val TAKINGS = Regex("(?:^|(?<=[.!?]\\s))[^.:!?\\d]*\\b(?:takings|sales|earnings|income)\\b[^.:!?\\d]*: ((?:[^.!?]|\\.(?=\\d))*?\\d)(,? (?:both|all) (?:in |to |on )?\\p{L}+)?(?=[.!?](?:\\s|$)|$)", I)
        /** "Paid the gas 46 from there": out of where the last money is. */
        private val FROM_THERE = Regex(",? (?:from|out of|with) (?:there|that(?=,? (?:i|we)\\b)|that account|that one|the same (?:place|account|card)|that card)\\b", I)
        private val SAVING_OF = Regex("\\bsaving (\\p{Sc}?\\d[\\d.]*|(?:$NUMBER)(?:[ -](?:$NUMBER))*) of (?:it|that)\\b", I)
        /** "Sold a print for 30 plus 5 shipping they paid" */
        private val THEY_SHIPPED = Regex("(\\bsold (?:(?!\\d)[^.!?]){2,40} for )\\p{Sc}?(\\d[\\d.]*?)[,.]? (?:plus |and |\\+ ?)?\\p{Sc}?(\\d[\\d.]*?) (?:for )?(?:shipping|delivery|postage),? (?:that |which )?(?:they|he|she|the buyer) paid", I)
        private val HALF_PRICE = Regex("\\b(\\p{L}+) (?:was )?(?:listed at|marked at|tagged at) \\p{Sc}?(\\d[\\d.]*?)[,.]? (?:but |and )?(?:i )?got it (?:for |at )?half(?: the)? price", I)
        /** "I paid 27 for the three of us, ice creams, it's on me" */
        private val ON_ME = Regex("\\b(?:i )?paid (\\p{Sc}?\\d[\\d.]*) for (?:the |all )?(?:$NUMBER|\\d) of us,? (?:for )?(?:the )?(\\p{L}+(?: \\p{L}+)?),? (?:it'?s )?on me\\b", I)
        private val FOR_MY = Regex("\\b(\\p{L}+) paid for my (\\p{L}+),? (?:so |and )?i owe (?:him|her|them) (\\p{Sc}?\\d[\\d.]*)", I)
        private val TWICE = Regex("\\bstopped for (\\p{L}+) twice,? (\\p{Sc}?\\d[\\d.]*?|(?:$NUMBER)(?: (?:$NUMBER))*),? (?:and then|then|and) (\\p{Sc}?\\d[\\d.]*|(?:$NUMBER)(?: (?:$NUMBER))*)", I)
        private val PAY_ME = Regex("\\b(?!(?:to|will|can|must|should|you|they|please|not|'?ll|would|could|gonna|didn'?t|don'?t)\\b)(\\p{L}+) (?:don |don't )?pay me(?= \\p{Sc}?\\d)", I)
        private val HOORAY = Regex(",? \\b(?:woo ?hoo+|yay+|yippee|hurray|hooray|wohoo+)\\b", I)
        private fun plus(a: String, b: String) = (a.trimEnd('.').toBigDecimal() + b.trimEnd('.').toBigDecimal()).toPlainString()
        private fun half(a: String) = (a.trimEnd('.').toBigDecimal() / 2.toBigDecimal()).stripTrailingZeros().toPlainString()
        private val OWN_TAX = Regex("\\b(?:income|council|road|property|land|vehicle) tax\\b", I)
        private val HALF_MINE = Regex("\\bhalf (?:of )?(?:the |a )?(\\p{Sc}?\\d[\\d.]*) (\\p{L}+) was mine,? (?:but|and) (\\p{L}+) paid (?:the lot|it all|for it|everything|it)", I)
        private val KEPT_SOME = Regex("\\bwithdrew \\p{Sc}?\\d[\\d.]*,? (?:and )?kept (\\p{Sc}?\\d[\\d.]*) in (?:my |the )?(?:wallet|pocket|purse)[,.]? (?:and )?put the (?:other|remaining) (\\p{Sc}?\\d[\\d.]*) (?:in|into|on|to) (?:my |the )?(b cash|\\p{L}+)", I)
        private val IN_COINS = Regex(" in (?:coins|notes|an envelope)(?: (?:and|n) (?:coins|notes))?\\b", I)
        private val STILL_OWES = Regex("\\bstill owes? (?:me|us)\\b(?! (?:for|half))|\\bowes? me \\p{Sc}?\\d[\\d.]* more\\b", I)
        private val TOOK_OUT = Regex("\\b(?:took|pulled|withdrew|got|taken) .*(?:out|from)\\b", I)
        private val INTO = Regex("\\b(?:in|into|to)\\b", I)
        private val TIPS_ALONE = Regex("(^|[.,!?\\n] (?:and )?)tips (?:tonight |today |this shift )?(\\p{Sc}?\\d[\\d.]*)", I)
        /** "Dinner 120, friends owe 80": theirs is part of the bill. */
        private val EACH_OWES = Regex("^(?:and |but |so )*(?:i paid(?: (?:it all|for (?:it|all|everyone)))?,? (?:and )?)?(two|three|four|five|six|seven|eight|nine|\\d) (?:of (?:my|the|them) ?)?(friends|others|guys|colleagues|flatmates|roommates)? ?(?:each )?owe me (\\p{Sc}?\\d[\\d.]*) each$", I)
        private val THEY_OWE = Regex("^(?:and |but |so )*(?:my |the )?(friends|others|the others|they|guys|everyone|everybody|the rest|colleagues|flatmates|roommates) (?:all |still )?owe(?:s)?(?: me)? (\\p{Sc}?\\d[\\d.]*)(?: of (?:it|that))?$", I)
        private val TIP_ENDS = Regex("\\b((?:i )?(?:tipped|left)(?: him| her| them)? (?:\\p{Sc}?\\d[\\d.]*|(?:$NUMBER))(?: dollars?| bucks?)?(?: tip)?),? and ", I)
        private val IT_CAME_TO = Regex("\\b(?:and )?(?:that|it) was (?:like |about |around )?(?=\\p{Sc}?\\d|(?:$NUMBER)\\b)", I)
        private val GOT_TIPS = Regex("\\b(?:got (?:a )?|my )?tips?(?: tonight| today| this shift)? (?:of |were |was |came to )?(?<=got tip |got tips |got a tip |got a tip of |got tips of |were |was |came to )(\\p{Sc}?\\d[\\d.]*)", I)
        /** "The 90 I had in cash", "the 45 I owed him": the rest of the same thing. */
        private val STILL_IT = Regex("^(?:i|we|he|she|they) (?:had|owed|owe|borrowed|lent|made|earned|got|took|still)\\b", I)
        /** "Noah paid for both our lunches, 18, so my half is 9 that I owe him" */
        private val PAID_OURS = Regex("\\b(\\p{L}+) paid for (?:both|all) (?:of )?our (\\p{L}+(?: \\p{L}+)?),? (?:it was )?\\p{Sc}?\\d[\\d.]*,? (?:so |and )?my (?:half|share|part) (?:is|was|came to) (\\p{Sc}?\\d[\\d.]*)(?:,? (?:that |which )?i (?:still )?owe (?:him|her|them))?", I)
        private val HER_HALF = Regex("\\b(he|she|they)(?:'ll| will| is going to| said (?:he|she|they)(?:'ll|'d| will)) (?:pay|give|send)(?: me)?(?: back)? (?:his|her|their|the other) half(?: back)?(?: (?:later|soon|tomorrow|tonight|next week))?", I)
        private val WOKE = Regex("(?:^|(?<=[.!?] ))(?:i )?(?:woke|got|was) up(?: early| late| again)?(?: today| this morning)?, ?(?=\\p{L})", I)
        /** "In the evening I sold my old phone" is about the phone. */
        private val IN_THE = Regex("^(?:later |early |late )?(?:in the|this|that|at) (?:morning|afternoon|evening|night),? (?=(?:i|we|my)\\b)", I)
        private val TODAY = Regex("^(?:ok |okay |so )*(?:today|tonight)[,:]? (?=\\p{L}+ )(?!i |we |was |is )", I)
        private val THEN = Regex("(?:, | |\\. )(?:and )?(?:then|after that|also|later)\\b", I)
        /** "Rent day. Paid 650 from the bank." The day says what it was for. */
        private val DAY_OF = Regex("^(?:it was |it's |today (?:was|is) )?(rent|insurance|tuition|school fees?|electricity|loan) (?:day|time|week)[.!]?$", I)
        /** "Up at 5 for milking" is a time. */
        private val UP_AT = Regex("\\b(up|over|woke(?: up)?|awake|started|began|left|home|out|back|arrived|opened|finished|closed|shift|open) (?:at|by|around|before|until|till|from) \\d{1,2}(?::\\d\\d)?(?: ?[ap]m)?\\b(?!\\.\\d)", I)
        /** "Dana lent me 20 for the taxi which cost 17" are two things. */
        private val WHICH_COST = Regex(" (?:for|to cover|to pay for|to pay) (?:the |a |an |my )?(\\p{L}+(?: \\p{L}+){0,2}),? which (?:cost|was|came to) (?:me )?(\\p{Sc}?\\d[\\d.]*)", I)
        private val HALF_OF = Regex("^(?:and |so |then )*(\\p{L}+) (?:owes?(?: me)?|is paying(?: me)?|will pay(?: me)?)(?: for)? half (?:of |for )?(?:the |my )?(\\p{L}+)[.!]?$", I)
        private val CREDIT_ONE = Regex("\\b(?:my |the )?card,? the (credit|debit) one\\b", I)
        private val SUM = Regex("(?<![\\p{L}\\d:.,/])\\p{Sc}?\\d[\\d,]*(?:\\.\\d+)?k?(?![\\d:/%]|(?:am|pm|st|nd|rd|th)\\b)", I)
        private val NOT_IN_NAMES = setOf("i", "he", "she", "they", "we", "him", "them", "me", "then", "also", "later", "grabbed", "took", "spent", "had", "ordered", "my", "after", "paid", "bought", "gave", "sent", "owes", "owe", "lent", "borrowed", "which", "was", "were", "because", "so", "but", "got", "put", "said", "wait", "sorry", "no")
        private val COMMAS = Regex(", (?:and |then )?(?=\\p{L})", I)
        private val ANDS = Regex(" (?:and|then|plus) (?=\\p{L})", I)
        private val LAST_FEW = Regex("^(?:the |and |but )*(last|first|other) (two|three|four|[234]) (?:were|was|went|came)\\b", I)
        private val OWES_ME = Regex("\\bowes? me\\b", I)
        /** "The market trip: ..." only says what the list is about. A day in it does matter. */
        private val HEADING = Regex("(?:^|(?<=[.!?]\\s))(?!(?:\\p{L}+ )*(?:today|yesterday|tonight|\\p{L}+day|morning|afternoon|evening|night)\\b)[^\\d:.!?]{3,40}: (?=.*\\d)", I)
        private val A_NIGHT = Regex("(\\p{Sc}?\\d[\\d.]*) (?:a|per) night,? (?:paid |for |booked |stayed |i |we )*(\\d+|two|three|four|five) nights\\b", I)
        private val TAIL = Regex("[, ]+(?:and|but|then|so|also)$", I)
        private val BEGAN = Regex("^(?:(?:at |the |my )*(?:start|beginning) of (?:the |my )?(?:shift|day|morning|week)|started (?:the |my )?(?:shift|day|morning|week)),? (?:i |we )?(?:had |with |have )?(?=.*\\d)(?=.*\\b(?:in|on) (?:my |the )?(?:pocket|wallet|purse|cash|till|bank|hand)\\b)", I)
        private val ONLY_COUNTED = Regex("(?:(?:and )?(?:a|one|two|three|four|five|six|seven|eight|nine|ten) (?!(?:dollars?|bucks?|pounds?|quid|euros?|taka|rupees?|pesos?|naira|caps?|cents?|hundred|thousand)\\b)\\p{L}+s?(?: (?!for\\b|on\\b|in\\b|at\\b)\\p{L}+s)?(?:, | and |$)){2,}", I)
        private val OF_IT = Regex("(\\d) (?:out )?of (?:it|that|this)\\b(?= (?:on|for|in|at|to|went)\\b|$)", I)
        private val NOTHING_TILL = Regex("\\bnothing (?:else |more |much )?(?:till|until|before) (?:the |this )?\\p{L}+,? (?:when |and then |then )?(?=\\p{L}+ (?:\\p{L}+ )?(?:gave|sent|paid|got|bought|spent))", I)
        private val ALREADY = Regex("\\b(i|we)(?:'?ve| have) (?:already |just |also )*(?=(?:$DOING)\\b)", I)
        /** "Lunch with Sam, 14 total, I paid and he'll give me his 7 later" */
        private val HIS_PART = Regex("(?:,? ?i paid(?: (?:for (?:it|both|all)|it all))?,? (?:and |but )?)?\\b(he|she|they|\\p{L}+)(?:'ll| will| is going to|'s going to) (?:give|pay|send)(?: me)?(?: back)? (?:his|her|their|the)(?: half| part| share)?(?: of)? (\\p{Sc}?\\d[\\d.]*)(?: back)?(?: (?:later|soon|tomorrow|after))?", I)

        private val KEEP = Regex("^(?:(?:and|but|so|oh|then|also|after that|afterwards?|later on|later|next|finally|last(?! (?:night|week|month|year|\\p{L}+day))|lastly|plus|besides that|on top of that)\\b|(?:um+|uh+|omg|okay|ok|well|like|yeah)\\b|[, ])+(?=\\S)", I)
private const val ALL = "(?:all|everything|every thing|both|all of (?:it|that|this|them)|the (?:whole )?(?:lot|thing))"
        private const val PLACE = "(?!(?:and|of|were|was|that|it|i|he|she|they|for|to|in|on|at|with|from|by|out|using|through|via|off|into)\\b)(?:my |the )?(?:debit |credit |bank )?\\p{L}+(?: (?:card|wallet|bank|account))?"
        private const val BY = "(?:with|from|by|on|out of|using|in|into|to|through|via|off)"
        private val ALL_WITH = Regex("^(?:(?:and|oh|btw|by the way|so|i|we) )*(?:(?:paid|pay|did|bought|put) )?(?:for )?($ALL)(?: \\p{L}+){0,4}? $BY ($PLACE)(?:$|[ ,.!])|^(?:(?:and|i|we) )*(?:used|paid with|put) ($PLACE) for ($ALL)|^($ALL) ($PLACE)(?: too| as well| also)?[.!]?$|^(?:and )?($PLACE) for ($ALL)(?: (?:of (?:it|them)|two|three|four|five|\\d))?[.!]?$", I)
        private val ALL_AT_END = Regex(",? (?:and )?((?:(?:i|we) (?:paid|bought|used) )?(?:for )?$ALL(?: \\p{L}+){0,3}? $BY $PLACE|(?:both|all) $PLACE(?: too| as well| also)?|(?:cash|card|visa|bkash|bank) for (?:all|everything|both)(?: (?:of (?:it|them)|two|three|four|five|\\d))?)(?=[.!]?(?:\\s|$))(?! (?:for|and|on|at)\\b)", I)
        private val ALL_BETWEEN = Regex(", (all $BY $PLACE), (?:then |and |also )*", I)
        private val CORRECTED = Regex("\\b(?:no wait|wait no|no sorry|oh wait|sorry|i mean|no,?(?= it was)),? (?:it was |the \\p{L}+ (?:was|were) )?(?:\\p{L}+ ){0,3}?(?:\\p{Sc}?\\d[\\d.]*|(?:$NUMBER)(?:[ -](?:$NUMBER))*)(?: (?:dollars|bucks|pounds))?(?: (?:on|with|from|in) (?:my |the )?\\p{L}+)?,", I)
        private val TAKEN_BACK = Regex("\\b(?:no wait|wait no|no sorry|oh wait|sorry|i mean|actually)\\b", I)
        private val ONLY_MANY = Regex("(?:(?:i |we )?(?:did|drove|finished|worked|had) )?(?:\\d{1,2}|$NUMBER) \\p{L}+(?: \\p{L}+)?(?: today| yesterday)?", I)
        private const val START = "\u0002"
        private val HAD = Regex("^(?:my |the )?(?:pocket|wallet|purse|cash|bank|account|savings) (?:had|started (?:with|at)) ", I)
        private val PLACING = Regex("^(?:and )?(?:(?:the )?\\p{L}+ (?:was|were|went) (?:on|from|by|with|out of) |(?:the rest|everything else|all the rest|the others?)\\b)", I)
        private val KAL = Regex("\\bkal (?=(?:i|we|he|she|my)\\b)", I)
        private val KAHAPON = Regex("\\bkahapon |\\bgotokal ", I)
        private val AAJ = Regex("\\b(?:aaj|ajke|ngayon) (?:sirf |naman,? )?", I)
        private val CUSTOMERS = Regex("(?:\\p{L}+ )?(?:customers|clients|passengers|people|students) (?:paid|gave)(?: me)?(?: today)?,? ((?:\\p{Sc}?\\d[\\d.]* (?:in |into |on |by |to |with )?\\p{L}+(?:, and |, | and )?){2,})", I)
        private val EACH_OF = Regex("(\\p{Sc}?\\d[\\d.]*) (?:in |into |on |by |to |with )?(\\p{L}+)", I)
        private val REST = Regex("\\b(?:rest|everything else|all else|others?|other \\p{L}+|all the rest)\\b", I)
        private val NAMED_PLACE = Regex("^(?:the |my )?(?<what>\\p{L}+(?: (?!was|were|went|came|is)\\p{L}+){0,3}?) (?:was|were|went|came|is|are)(?: paid)?(?: (?:on|from|with|by|in|out of|through))? (?<place>$PLACE)$", I)
        private val OTHERS_PLACE = Regex("^(?<what>(?:the )?(?:rest|everything else|all the rest|others?|other \\p{L}+))(?: (?:was|were|is|i paid|paid|all))*(?: (?:on|from|with|by|in|out of))? (?<place>$PLACE)$", I)
        private val PLACE_FOR = Regex("^(?<place>$PLACE) for (?<what>.+)$", I)
        private val FIXING = Regex("^(?:oh |and |but )*(?:no|wait|sorry|actually|i mean)\\b(?! (?:problem|worries|one|big deal))", I)
        private val CHATTER = Regex("^(?:(?:so|and|ok|okay|hey|hi|well|um|oh)[, ]+)*(?:(?:it|that|today|this) (?:was|is|has been) (?:a |an |such |so |really |very )*(?:long|busy|good|bad|nice|tiring|expensive|crazy|fun|great|normal|quiet|hot|cold|rainy|hectic|slow|lovely)|what a (?:day|week)|here(?:'s| is| are)|let me (?:tell|list)|met |i'?m (?:tired|exhausted|broke)|that'?s (?:it|all|everything)|nothing else|i think that|that was (?:it|all)|the rest )\\b", I)
        private val BOUGHT = Regex("\\b(?:bought|got|paid|ordered|grabbed|picked up|booked|ate|purchased|refilled|recharged|filled)\\b", I)

        /** The things that happened, in order, each in its own words. */
        fun pieces(text: String, how: Int = 0): List<String> {
            val out = mutableListOf<String>()
            // "..., all of it with my card" is about everything before it.
            val whole = text.trim().replace(KAL, "yesterday ").replace(AAJ, "today ").replace(KAHAPON, "yesterday ").replace(OFF_MY_CARD, "$1 $2 from my $3").replace(GOT_TIPS, "received tips $1").replace(TIP_ENDS, "$1. ").replace(PAID_SO, ". $1. ").replace(PUT_SO, ". $1. ").replace(SHARE_OF, "i owe $4 $3 for $1").replace(TIPS_ALONE, "$1received tips $2").replace(SAVED_ON, "$1 $2").replace(DROVE, "earned $1").replace(HALF_MINE, "i owe $3 half of $1 for $2").replace(KEPT_SOME, "withdrew $1. moved $2 from my bank to $3").replace(IN_COINS, " cash").replace(TWO_DAYS, "$1. ").replace(PAYDAY, "salary ").replace(WENT_WELL, "").replace(OF_TAKINGS, "$1").replace(AS_A_LOAN, "borrowed $1 from $2 into $3").replace(CAME_OVER, "$1 ").replace(ONLY_FARES, "$1earned $3$4 from $2")
                .replace(LET_TAKE, "lent $1 $2").replace(SOLD_TWO, "sold $1 for $2. sold $3 for $4").replace(SOLD_MY, "sold ").replace(USED_CARD) { m -> "${m.groupValues[1]}${m.groupValues[2]}. all with visa" }
                .replace(HALVES) { m -> half(m.groupValues[3]).let { "i owe ${m.groupValues[2]} $it for ${m.groupValues[1]}" } }.replace(BOTH_HAD) { m -> val (a, b, what, sum, own) = m.destructured
                    val mine = own.ifEmpty { sum.takeIf { it.any(Char::isDigit) }?.let { half(it.trim { c -> !c.isDigit() }) } }
                    if (mine == null) m.value else "i owe ${a.ifEmpty { b }} $mine for $what" }.replace(DAY_HEAD, "$1 ").replace(PART_HEAD, "")
                .replace(ON_CREDIT) { m -> "lent ${m.groupValues[1]} ${m.groupValues[3]} for ${m.groupValues[2]}" + if (m.groupValues[4].isEmpty()) "" else ". ${m.groupValues[1]} paid me back ${m.groupValues[4]}" }
                .replace(FARES) { m -> "earned ${m.groupValues[1]}${m.groupValues[2]} from fares" + if (m.groupValues[4].isEmpty()) "" else ". earned ${m.groupValues[4]} on ${m.groupValues[3]}" }
                .replace(TAKINGS) { m -> m.groupValues[1].split(Regex(",? and (?=[^,]*\\d)|, ")).joinToString(". ") { "earned " + (SUM.find(it)?.value ?: "") + " from " + it.replace(SUM, "").trim() + m.groupValues[2].replace(Regex(",? (?:both|all) (?:in |to |on )?", RegexOption.IGNORE_CASE), " in ") } }.replace(SAVING_OF, "put $1 in savings").replace(THEY_SHIPPED) { m -> "${m.groupValues[1]}${plus(m.groupValues[2], m.groupValues[3])}" }.replace(HALF_PRICE) { m -> "${m.groupValues[1]} ${half(m.groupValues[2])}" }
                .replace(ON_ME, "$2 $1").replace(FOR_MY, "i owe $1 $3 for $2").replace(TWICE, "$1 $2, $1 $3").replace(PAY_ME, "$1 paid me").replace(HOORAY, "").replace(PAID_OURS, "i owe $1 $3 for $2").replace(HER_HALF, "$1 owes me half").replace(UP_AT, "$1").replace(WOKE, "").replace(DOTS_FIXED, "$1").replace(SAID_TWICE, "$1 $3").replace(WHICH_COST, ". $1 $2").replace(CREDIT_ONE, "my $1 card").replace(HEADING, "").replace(A_NIGHT, "$2 nights at $1 each").replace(NOTHING_TILL, "").replace(ALREADY, "$1 ").replace(HIS_PART) { m -> " ${m.groupValues[1]} owes me ${m.groupValues[2]} of it" }.replace(CUSTOMERS) { m -> EACH_OF.findAll(m.groupValues[1]).joinToString(" ") { "received ${it.groupValues[1]} in ${it.groupValues[2]}." } + " " }.replace(ALL_AT_END) { ". ${it.groupValues[1]}" }.replace(ALL_BETWEEN) { ". ${it.groupValues[1]}. " }
                // "no sorry 38 on the card, then the next thing": the correction ends at the comma.
                .replace(CORRECTED) { "${it.value.dropLast(1)}." }
            for (sentence in whole.split(HARD).map { it.trim(' ', ',') }.filter { s -> s.any(Char::isLetterOrDigit) }) {
                if (!priced(sentence)) { out += sentence; continue }
                val at = out.size
                var from = 0
                val cuts = when (how) { 1 -> emptySequence(); STRONG_ONLY -> STRONG.findAll(sentence); 2 -> SOFT.findAll(sentence) + SOMEONE.findAll(sentence) + COMMAS.findAll(sentence); 3 -> SOFT.findAll(sentence) + SOMEONE.findAll(sentence) + COMMAS.findAll(sentence) + ANDS.findAll(sentence); else -> SOFT.findAll(sentence) + SOMEONE.findAll(sentence) + AND_ANOTHER.findAll(sentence) }.sortedBy { it.range.last }.map { it.range.last + 1 to it.range.first }.filter { it.first < sentence.length } + (sentence.length to sentence.length)
                for ((next, end) in cuts) {
                    if (end <= from) continue
                    if (end > 0 && ENDS_IN_SUM.containsMatchIn(sentence.substring(from, end)) && sentence.substring(end, next).isBlank() && STILL_IT.containsMatchIn(sentence.substring(next))) continue
                    val part = sentence.substring(from, end)
                    val rest = sentence.substring(minOf(next, sentence.length))
                    // Only a cut between two sums is a cut between two things. What has no sum belongs to what comes next.
                    if (rest.isEmpty() || (priced(part) || out.size > at && HALF.containsMatchIn(part)) && (priced(rest) || FIXING.containsMatchIn(rest) || HALF_OF.matches(rest.trim()) || PLACING.containsMatchIn(rest))) { out += part.trim(' ', ',').replace(TAIL, ""); from = next }
                    // "Three deliveries today, earned 27": the first part only says how many.
                    else if (!priced(part) && ONLY_MANY.matches(part.trim(' ', ','))) from = next
                }
                if (out.size > at && !out[at].startsWith("all", true)) out[at] = START + out[at]
            }
            return out.map { p -> (if (p.startsWith(START)) START else "") + p.removePrefix(START).replace(KEEP, "").trim(' ', ',') }.filter { it.removePrefix(START).isNotEmpty() }
        }
    }
}
