package app.hishab.core

import kotlin.math.pow

/**
 * Works out which account paid when nobody says.
 *
 * In order: a rule the owner set ("always pay foodpanda with bKash"), what they said last
 * time for the same thing, what they usually use for that kind of spending, the bank for
 * things that can only be bought online, and then whatever they usually pay with.
 */
class Payer(
    private val book: Book,
    private val entries: List<Entry> = emptyList(),
    /** Account by note ("foodpanda") or by kind of spending ("#FOOD"). */
    private val rules: Map<String, Long> = emptyMap(),
    /** What is in each account. Left empty when it isn't known. */
    private val balances: Map<Long, Long> = emptyMap(),
    private val now: Long = entries.maxOfOrNull { it.at } ?: 0,
) {
    /** [why] is for the owner to read, like "bKash, as usual". Null when there is nothing worth saying. */
    data class Pick(val account: Long, val why: String? = null)

    private val real = book.accounts.map { it.id }.toSet()
    private val bought by lazy {
        entries.filter { it.kind == Kind.EXPENSE && it.account in real && it.note.isNotBlank() }.sortedByDescending { it.at }
    }
    private val byWord by lazy {
        buildMap<String, MutableList<Entry>> {
            bought.forEach { e -> wordsOf(e.note).forEach { getOrPut(it) { mutableListOf() } += e } }
        }
    }

    fun pick(note: String, category: Category?, amount: Long = 0): Pick {
        val ranked = ranked(note, category)
        val first = ranked.firstOrNull() ?: return Pick(book.usual)
        val type = book.accounts.find { it.id == first.account }?.type
        val has = balances[first.account]
        // Counted cash is often a little off, so only accounts that really refuse a payment are skipped.
        if (amount <= 0 || has == null || has >= amount || type == AccountType.CASH || type == AccountType.CREDIT) return first
        val others = ranked.drop(1).map { it.account } + book.usual + listOf(AccountType.CASH, AccountType.WALLET, AccountType.BANK).mapNotNull { book.first(it)?.id }
        val next = others.firstOrNull { it != first.account && (balances[it] ?: 0) >= amount } ?: return first
        val name = book.name(first.account)
        return Pick(next, if (has <= 0) "$name is empty" else "$name only has ${book.money.format(has)}")
    }

    private fun income(note: String): List<Entry> {
        val key = Parser.keyOf(note)
        return entries.filter { it.kind == Kind.INCOME && it.account in real && Parser.keyOf(it.note) == key }.sortedByDescending { it.at }
    }

    /** Where income like this went before. */
    fun incomeAccount(note: String): Long? = income(note).firstOrNull { it.picked }?.account

    /** True when income like this has always gone to one and the same account lately, so there is nothing to ask. */
    fun incomeKnown(note: String): Boolean {
        val said = income(note).filter { it.picked }
        if (said.isEmpty()) return false
        val times = said.groupBy { it.at }.values.take(2)
        return times.all { it.size == 1 } && times.map { it[0].account }.distinct().size == 1
    }

    /** If the last income like this was put in several accounts: the same sorting for [amount]. */
    fun sharesBefore(note: String, amount: Long): List<Pair<Long, Long>> {
        val last = income(note).groupBy { it.at }.values.firstOrNull()?.takeIf { all -> all.size > 1 && all.all { it.picked } } ?: return emptyList()
        val whole = last.sumOf { it.amount }
        if (whole == amount) return last.map { it.account to it.amount }
        val one = book.money.one
        val some = last.drop(1).map { it.account to Math.round(it.amount.toDouble() / whole * amount / one) * one }
        val first = amount - some.sumOf { it.second }
        return if (first <= 0 || some.any { it.second <= 0 }) emptyList() else listOf(last[0].account to first) + some
    }

    private fun ranked(note: String, category: Category?): List<Pick> = buildList {
        val key = Parser.keyOf(note)
        val words = wordsOf(note)
        fun add(account: Long?, why: String?) {
            if (account in real && none { it.account == account }) add(Pick(account!!, why))
        }
        (listOf(key) + words).firstNotNullOfOrNull { rules[it] }?.let { add(it, "Always ${book.name(it)}") }
        history(key, words).forEach { add(it, "${book.name(it)}, like last time") }
        category?.let { c ->
            rules["#${c.name}"]?.let { add(it, "Always ${book.name(it)} for ${c.label.lowercase()}") }
        }
        if (key.isNotEmpty() && Words.isOnline(key)) {
            val account = book.first(AccountType.BANK) ?: book.first(AccountType.CREDIT) ?: book.first(AccountType.WALLET)
            add(account?.id, account?.let { "${it.name}, because it's paid online" })
        }
        category?.let { c -> habit(c)?.let { add(it, "${book.name(it)}, as usual for ${c.label.lowercase()}") } }
        add(book.usual, null)
    }

    /** Accounts used for this before, best first. Something said out loud outweighs any number of guesses. */
    private fun history(key: String, words: List<String>): List<Long> {
        if (key.isEmpty()) return emptyList()
        val exact = bought.filter { Parser.keyOf(it.note) == key }
        // "dinner from foodpanda" should follow "foodpanda", so the rarest shared word decides.
        val alike = exact.ifEmpty { words.filter { it !in COMMON }.mapNotNull { byWord[it] }.minByOrNull { it.size }.orEmpty() }
        val said = alike.filter { it.picked }
        if (said.isEmpty() && alike.size < 2) return emptyList()
        // Twice in a row the same new way is a change of habit, not an exception.
        val latest = said.take(2).map { it.account }
        if (latest.size == 2 && latest[0] == latest[1]) return listOf(latest[0]) + weigh(said).filter { it != latest[0] }
        return weigh(said.ifEmpty { alike })
    }

    private fun habit(category: Category): Long? {
        val some = bought.filter { it.picked && it.category == category }.take(20)
        if (some.size < 3) return null
        val best = weigh(some).first()
        return best.takeIf { some.count { it.account == best } * 10 >= some.size * 7 }
    }

    private fun weigh(some: List<Entry>): List<Long> =
        some.groupBy { it.account }.mapValues { (_, all) -> all.sumOf { 0.5.pow((now - it.at).coerceAtLeast(0) / HALF_LIFE) } }
            .entries.sortedByDescending { it.value }.map { it.key }

    private companion object {
        const val HALF_LIFE = 30.0 * 24 * 60 * 60 * 1000

        /** Words that turn up in the notes of quite different things. */
        val COMMON = "new old big small two three home work online order payment bill food ticket tickets".split(" ").toSet()

        fun wordsOf(note: String) = Parser.keyOf(note).split(" ").filter { it.length > 2 && it !in Words.EDGES }
    }
}
