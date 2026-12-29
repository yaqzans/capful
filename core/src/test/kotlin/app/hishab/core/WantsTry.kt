package app.hishab.core

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** A life of two months for trying out what somebody could want: the same order as the app goes through a sentence. */
internal object Life {
    val zone: ZoneId = ZoneId.of("UTC"); val today: LocalDate = LocalDate.of(2026, 12, 23) // a Wednesday
    private fun at(month: Int, day: Int) = LocalDate.of(2026, month, day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun buy(m: Int, d: Int, n: Int, kind: Category, what: String, from: Long = 1) = Entry(Kind.EXPENSE, n * 100L, from, category = kind, note = what, at = at(m, d))
    val entries: List<Entry> = (listOf(
        Entry(Kind.OPENING, 100_000, 2, at = at(10, 20)), Entry(Kind.OPENING, 60_000, 1, at = at(10, 20)), Entry(Kind.OPENING, 50_000, 3, at = at(10, 20)), Entry(Kind.OPENING, 40_000, 4, at = at(10, 20)),
        buy(11, 1, 600, Category.BILLS, "rent", 2), buy(12, 1, 600, Category.BILLS, "rent", 2), buy(11, 5, 12, Category.BILLS, "Netflix", 2), buy(12, 5, 15, Category.BILLS, "Netflix", 2), buy(12, 12, 90, Category.SHOPPING, "sneakers", 2), buy(11, 28, 25, Category.HEALTH, "haircut"),
        Entry(Kind.INCOME, 190_000, 2, note = "salary", at = at(11, 28)), Entry(Kind.INCOME, 190_000, 2, note = "salary", at = at(10, 28)), Entry(Kind.TRANSFER, 20_000, 2, toAccount = 3, at = at(12, 21)),
        Entry(Kind.LEND, 5_000, 1, person = "Sam", at = at(12, 10)), Entry(Kind.REPAY, 2_000, 1, person = "Sam", at = at(12, 17)), Entry(Kind.LEND, 4_000, 1, person = "Maya", at = at(11, 12)), Entry(Kind.BORROW, 6_000, 1, person = "Leo", at = at(12, 8)),
    ) + (1..30).flatMap { d -> listOfNotNull(if (d % 2 == 0) buy(11, d, 4, Category.FOOD, "coffee") else null, if (d % 3 == 0) buy(11, d, 12, Category.FOOD, "lunch") else null, if (d % 7 == 0) buy(11, d, 48, Category.FOOD, "groceries", 2) else null, if (d % 5 == 0) buy(11, d, 14, Category.TRANSPORT, "taxi") else null) } +
        (1..23).flatMap { d -> listOfNotNull(if (d % 2 == 1) buy(12, d, 5, Category.FOOD, "coffee") else null, if (d % 3 == 0) buy(12, d, 12, Category.FOOD, "lunch") else null, if (d % 6 == 0) buy(12, d, 52, Category.FOOD, "groceries", 2) else null, if (d % 4 == 0) buy(12, d, 14, Category.TRANSPORT, "taxi") else null, if (d % 9 == 0) buy(12, d, 24, Category.FUN, "cinema") else null) }
        ).mapIndexed { i, e -> e.copy(id = i + 1L) }
    val bills = listOf(Bill("Rent", 60_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 1, 1), id = 1), Bill("Netflix", 1_500, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 1, 5), id = 2), Bill("Gym", 3_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2026, 12, 26), id = 3))
    val book = Book(Money("USD", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS), Account(4, "bKash", AccountType.WALLET)))
    val summary = Ledger.summarize(entries, today, zone)
    val parser = Parser(book, listOf("Sam", "Maya", "Leo"), debtors = setOf("sam", "maya"), creditors = setOf("leo"))
    val ask = Ask(book, entries, summary, today, zone, bills)
    val commands = Commands(book, bills, listOf("Sam", "Maya", "Leo"), emptyList(), emptyList(), today)

    val ahead = Ahead(book, entries, summary, bills, today, zone)
    private val months = Months.view(entries, today, zone)
    val budget = Budget(book, entries, bills, months, today, zone, null)
    val memos = listOf("I park at garage 12", "The gym code is 4471", "Landlord wants cash").map { Memo(it, today.minusDays(5)) }
    val wise = Wise(book, entries, summary, today, zone, bills, ahead, budget, emptyList(), memos)

    fun hear(text: String): String = runCatching {
        commands.read(text)?.let { return "CMD   $it" }
        when (val a = wise.hear(text)) {
            is Wise.Act.Say -> return "SAY   ${a.line}"; is Wise.Act.Save -> return "DO    " + a.entries.joinToString { "${it.kind.name.lowercase()} ${book.money.plain(it.amount)} ${book.name(it.account)}${it.toAccount?.let { t -> " to " + book.name(t) } ?: ""} '${it.note}'" } + " | " + a.line
            is Wise.Act.Count -> return "DO    count ${book.name(a.account)} ${a.amount}"; is Wise.Act.Ask -> return "ASKS  ${a.question} ${a.answers}"; is Wise.Act.Remember -> return "NOTE  ${a.memo.text}"; is Wise.Act.Forget -> return "FORGET ${a.memos.map { it.text }}"
            null -> if (wise.onlyAsks(text) && ask.answer(text) == null) return "NOIDEA"
        }
        ask.answer(text)?.let { return "ASK   $it" }
        fun one(e: Entry) = "${e.kind.name.lowercase()} ${book.money.plain(e.amount)} ${book.name(e.account)}${e.toAccount?.let { " to " + book.name(it) } ?: ""} ${e.person ?: ""} '${e.note}'"
        Telling(parser, book, today).hear(text)?.let { t -> if (t.items.isNotEmpty() || t.counts.isNotEmpty()) return "SAVE  " + (t.items.map { one(it.entry) } + t.counts.map { "count ${book.name(it.first)} ${book.money.plain(it.second)}" }).joinToString(" + ") }
        when (val h = Talk(parser, book, emptyList(), null, today).hear(text)) {
            is Talk.Heard.Save -> "SAVE  " + h.result.entries.joinToString(" + ", transform = ::one); is Talk.Heard.Count -> "COUNT " + h.places.joinToString { "${book.name(it.first)} ${book.money.plain(it.second)}" }
            is Talk.Heard.Asks -> "ASKS  ${h.ask.question}"; is Talk.Heard.Lost -> "LOST  ${h.message}"; else -> "OTHER $h"
        }
    }.getOrElse { "BROKE $it" }
}

fun main(args: Array<String>) = java.io.File(args[0]).readLines().filter { it.isNotBlank() }.forEach { l -> if (l.startsWith("#")) println("\n$l") else { val (q, want) = l.split(" => "); println("%-62s [%s]\n      %s".format(q, want, Life.hear(q))) } }

/** Everything that is only written down in the other exams, and what is taken for something else in it. Nothing should be. */
object Never { @JvmStatic fun main(args: Array<String>) {
    fun lines(n: String) = Never::class.java.getResourceAsStream("/$n")?.bufferedReader()?.readLines().orEmpty()
    val said = args.flatMap(::lines).filter { " => " in it && !it.startsWith("#") }.map { it.substringBefore(" => ").trim() }.distinct()
    var n = 0; val t = System.nanoTime()
    for (s in said) Life.wise.hear(s)?.let { n++; println("%-70s %s".format(s.take(70), it.toString().take(130))) }
    println("$n of ${said.size} taken for something else, ${(System.nanoTime() - t) / 1000 / said.size} microseconds each")
} }

/** What was answered well before, next to what is said now. */
object Before { @JvmStatic fun main(args: Array<String>) { java.io.File(args[0]).readLines().map { it.trim() }.filter { " => " in it }.map { it.substringBefore(" => ") }.forEach { q -> val now = Life.wise.hear(q); if (now != null) println("%-52s WAS %s\n%52s NOW %s".format(q, Life.ask.answer(q), "", (now as? Wise.Act.Say)?.line ?: now)) } } }

object Exam { @JvmStatic fun main(args: Array<String>) = java.io.File(args[0]).readLines().filter { it.isNotBlank() }.forEach { l -> val (kind, all) = l.split(":", limit = 2); all.split(" | ").forEach { q -> println("%-9s %-62s %s".format(kind, q.trim(), Life.hear(q.trim()).take(190))) } } }
