package app.hishab.core

import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * One payment is often told more than once: the bank texts, its app shows a notification, and the wallet that got the money says so
 * too. Those are one payment. Two bus rides for the same price are two. What tells them apart is who has already told about it:
 * nobody tells the same thing twice, except word for word.
 */
object Twice {
    /** What was heard about an entry, without the words themselves: only a [mark] that tells whether it was the same text. */
    data class Seen(val at: Long, val source: String, val ref: String, val mark: String, val entry: Long, val moved: Long, val balance: Long?, val sure: Boolean)

    sealed interface Verdict {
        data object New : Verdict

        /** Told already. [better] is the entry with what this adds to it. [certain] when it can't be anything else. */
        data class Same(val entry: Long, val better: Entry?, val certain: Boolean) : Verdict
    }

    private const val MINUTE = 60_000L
    private const val KEEP = 4L * 24 * 60 * MINUTE

    /** The number a bank gives a payment. The same number is the same payment, wherever it comes from. */
    fun reference(text: String): String = REFERENCES.firstNotNullOfOrNull { r -> r.findAll(text).map { it.groupValues[1] }.firstOrNull { n -> n.length >= 6 && n.any(Char::isDigit) } }?.uppercase().orEmpty()
    private val REFERENCES = listOf(
        "\\b(?:trx|txn|transaction|tran)[ .]?(?:id|no|number|ref|reference|#)?[ .:#-]*([A-Za-z0-9]{6,})", "\\b(?:utr|rrn|upi ref(?: no)?)[ .:#-]*([A-Za-z0-9]{6,})",
        "\\b(?:ref|reference)[ .]?(?:id|no|number|#)?[ .:#-]*([A-Za-z0-9]{6,})",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    fun mark(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.lowercase().filter { it.isLetterOrDigit() }.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    /**
     * [read] came from [source] at [at]. [entries] are the ones there are now, [seen] what was heard before. [own] says whether some
     * words are about a place where the owner has money, and not about a shop or a friend.
     */
    fun judge(read: MessageReader.Read, source: String, ref: String, mark: String, at: Long, entries: List<Entry>, seen: List<Seen>, own: (String) -> Boolean): Verdict {
        val byId = entries.associateBy { it.id }
        fun same(id: Long, certain: Boolean) = Verdict.Same(id, byId[id]?.let { old -> join(old, read, seen.filter { it.entry == id }, own) }?.takeIf { it != byId[id] }, certain)
        // The same number, or word for word the same with a balance in it. Also when the owner has thrown the entry away since.
        if (ref.isNotEmpty()) seen.lastOrNull { it.ref == ref && at - it.at < KEEP }?.let { return same(it.entry, true) }
        val exact = if (ref.isNotEmpty() || read.balance != null) KEEP else 5 * MINUTE
        seen.lastOrNull { it.mark == mark && at - it.at < exact }?.let { return same(it.entry, true) }
        return entries.filter { e -> e.kind != Kind.OPENING && e.kind != Kind.CORRECTION }.mapNotNull { e ->
            val away = kotlin.math.abs(at - e.at); val told = seen.filter { it.entry == e.id }
            val soon = away < 45 * MINUTE
            // Written down this morning, or by the list of bills, under the same name.
            val named = told.isEmpty() && away < 14 * 60 * MINUTE && e.note.isNotBlank() && e.note.equals(read.entry.note, true)
            if (!soon && !named) return@mapNotNull null
            // Who has told about this one already is telling about another now. Only an app that says it again in other words is not.
            if (told.any { it.source == source && another(it, ref, read.balance, at) }) return@mapNotNull null
            join(e, read, told, own)?.let { Triple(away, e, it) }
        }.minByOrNull { it.first }?.let { (_, e, joined) -> Verdict.Same(e.id, joined.takeIf { it != e }, false) } ?: Verdict.New
    }

    /**
     * Whether the same bank is telling about another payment now. First "purchased", and right after it "your balance is now", are
     * about one: the numbers don't say otherwise. Two numbers, or two balances, are two.
     */
    private fun another(before: Seen, ref: String, balance: Long?, at: Long): Boolean = when {
        ref.isNotEmpty() && before.ref.isNotEmpty() -> ref != before.ref
        balance != null && before.balance != null -> balance != before.balance
        // Only one of them says what is left, so the second one adds that to the first.
        balance != null || before.balance != null -> at - before.at > 10 * MINUTE
        else -> at - before.at > 2 * MINUTE
    }

    /** [old] with what [read] says about the same money, or null when they can't be about the same. */
    private fun join(old: Entry, read: MessageReader.Read, told: List<Seen>, own: (String) -> Boolean): Entry? {
        val new = read.entry
        val sums = setOf(old.amount, old.amount + old.fee) + told.map { it.moved }
        if (new.amount !in sums && read.moved !in sums && new.amount + new.fee !in sums) return null
        fun out(e: Entry) = e.movements.filterValues { it < 0 }.keys.singleOrNull()
        fun into(e: Entry) = e.movements.filterValues { it > 0 }.keys.singleOrNull()
        val (from, to) = out(old) to into(old); val (outOf, inTo) = out(new) to into(new)
        val byHand = told.isEmpty(); val sure = told.any { it.sure }
        fun fuller(e: Entry) = if (!byHand && e.kind == new.kind && e.note.isBlank() && new.note.isNotBlank()) e.copy(note = new.note, category = e.category ?: new.category) else e
        return when {
            // Both ways: the whole move, or one side of it.
            from != null && to != null -> if ((outOf == null || outOf == from) && (inTo == null || inTo == to) && (outOf ?: inTo) != null) old else null
            outOf != null && inTo != null -> if (!byHand && (from == outOf || to == inTo)) new.copy(id = old.id, at = old.at, picked = old.picked) else null
            from != null && outOf != null || to != null && inTo != null -> {
                val (mine, theirs) = (from ?: to!!) to (outOf ?: inTo!!)
                if (mine == theirs) fuller(old)
                // Nobody said where it came from when it was written down. The message knows.
                else if (byHand) if (!old.picked && old.paidBack == 0L && alike(old, new)) old.copy(account = theirs, picked = true) else null
                else if (!read.sure) fuller(old) else if (!sure) fuller(old).copy(account = theirs) else null
            }
            // Out of the bank and into the wallet: that is one move between two places, and nothing was spent.
            byHand || old.kind !in PLAIN || new.kind !in PLAIN || !own(old.note) || !own(new.note) || old.note.isBlank() && new.note.isBlank() -> null
            from != null && inTo != null && from != inTo -> Entry(Kind.TRANSFER, minOf(old.amount, new.amount), from, toAccount = inTo, id = old.id, at = old.at)
            to != null && outOf != null && to != outOf -> Entry(Kind.TRANSFER, minOf(old.amount, new.amount), outOf, toAccount = to, id = old.id, at = old.at)
            else -> null
        }
    }
    /** Lunch and Starbucks can be the same money, coffee and the metro can't. */
    private fun alike(a: Entry, b: Entry): Boolean {
        fun words(e: Entry) = e.note.lowercase().split(Regex("[^\\p{L}\\d]+")).filter { it.length > 2 }.toSet()
        return a.note.isBlank() || b.note.isBlank() || words(a).any { it in words(b) } || a.category != null && a.category == b.category
    }

    /** Something typed by hand, and a message had told about it before: that entry, or null. */
    fun toldBefore(typed: Entry, entries: List<Entry>, seen: List<Seen>, now: Long): Entry? {
        if (typed.kind != Kind.EXPENSE && typed.kind != Kind.INCOME || typed.paidBack != 0L) return null
        val told = seen.filter { now - it.at < 3 * 60 * MINUTE }.map { it.entry }.toSet()
        return entries.filter { it.id in told && it.id != typed.id && it.kind == typed.kind && (it.amount == typed.amount || seen.any { s -> s.entry == it.id && s.moved == typed.amount }) && (!typed.picked || it.account == typed.account) && alike(it, typed) }.maxByOrNull { it.at }
    }

    private val PLAIN = setOf(Kind.EXPENSE, Kind.INCOME)

    // ---- how it is kept, one on each line

    fun read(text: String?): List<Seen> = text.orEmpty().lines().mapNotNull { l ->
        runCatching { val p = l.split('\t'); Seen(p[0].toLong(), p[1], p[2], p[3], p[4].toLong(), p[5].toLong(), p[6].toLongOrNull(), p[7] == "1") }.getOrNull()
    }
    fun write(all: List<Seen>, now: Long): String = all.filter { now - it.at < KEEP }.takeLast(150).joinToString("\n") { s ->
        listOf(s.at, s.source.replace(Regex("\\s"), " "), s.ref, s.mark, s.entry, s.moved, s.balance ?: "", if (s.sure) "1" else "0").joinToString("\t")
    }

    /** An entry as one line, for the button that says it was two after all. */
    fun pack(e: Entry): String = listOf(e.kind.name, e.amount, e.account, e.toAccount ?: "", e.fee, e.category?.name.orEmpty(), e.person.orEmpty(), e.note, e.at, e.id, e.picked).joinToString("&") { URLEncoder.encode("$it", "UTF-8") }
    fun unpack(line: String): Entry? = runCatching {
        val p = line.split("&").map { URLDecoder.decode(it, "UTF-8") }
        Entry(Kind.valueOf(p[0]), p[1].toLong(), p[2].toLong(), p[3].toLongOrNull(), p[4].toLong(), category = p[5].ifEmpty { null }?.let(Category::valueOf), person = p[6].ifEmpty { null }, note = p[7], at = p[8].toLong(), id = p[9].toLong(), picked = p[10] == "true")
    }.getOrNull()
}
