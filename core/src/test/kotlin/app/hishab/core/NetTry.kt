package app.hishab.core

import java.time.LocalDate

/** Shows what the network sees in each line of a file: java ... app.hishab.core.NetTryKt file */
fun main(args: Array<String>) {
    val places = listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Citibank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS), Account(4, "bKash", AccountType.WALLET), Account(5, "Visa", AccountType.CREDIT))
    val book = Book(Money("USD", java.util.Locale.US), places)
    val parser = Parser(book, listOf("Sam", "Leo", "Mom"), emptyMap())
    val today = LocalDate.of(2024, 1, 3)
    for (l in java.io.File(args[0]).readLines()) {
        val text = parser.mended(l.substringBefore(" => ").trim()); if (text.isEmpty()) continue
        println(text)
        println("   " + Roles.learned!!.of(text).joinToString(" ") { "${it.value}:${it.role}:${"%.2f".format(it.sure)}" } + "   " + Roles.learned!!.things(text).filter { it.third > 0.3 }.joinToString(" ") { "${text.substring(it.first, it.second)}:${"%.1f".format(it.third)}" })
        Story.why = ""
        val r = runCatching { Story(parser, book, today).read(text) }
        println("   " + (r.getOrNull()?.items?.joinToString(" + ") { "${it.entry.kind} ${it.entry.amount / 100.0} ${book.name(it.entry.account)} ${it.entry.category?.name} ${it.entry.person ?: it.entry.note} @${it.daysAgo}" } ?: "nothing: ${Story.why} ${r.exceptionOrNull() ?: ""}"))
        // What the app makes of it in the end.
        fun say(e: Entry, ago: Int) = "${e.kind} ${e.amount / 100.0} ${book.name(e.account)}${e.toAccount?.let { ">" + book.name(it) } ?: ""} ${e.category?.name ?: "-"} ${e.person ?: ""} ${e.note}" + if (ago > 0) " @$ago" else ""
        val told = Telling(parser, book, today).hear(text)
        println("   APP " + (told?.let { t -> t.items.joinToString(" + ") { say(it.entry, it.daysAgo) } + t.counts + (if (t.lost.isEmpty()) "" else " LOST ${t.lost}") } ?: when (val h = Talk(parser, book, emptyList(), null, today).hear(text)) {
            is Talk.Heard.Save -> h.result.entries.joinToString(" + ") { say(it, h.result.daysAgo) } + (h.ask?.let { " ASKS ${it.question}" } ?: "")
            is Talk.Heard.Asks -> "ASKS ${h.ask.question}"
            else -> h.toString().take(160)
        }))
    }
}
