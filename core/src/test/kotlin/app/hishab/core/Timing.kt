package app.hishab.core

import java.time.LocalDate

/** How long reading takes: the first time, and once everything has been used a few times. */
fun main() {
    val places = listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS))
    val book = Book(Money("USD", java.util.Locale.US), places); val today = LocalDate.of(2026, 12, 23)
    val lines = listOf("coffee 5", "lunch 12, bus 2 and lent Sam 20", "woke up late so i took a cab for 13, skipped breakfast, then had a big burrito for 11 and picked up detergent for 8", "meds 9, restaraunt 40", "got paid 1900 today, sent 600 rent from the bank, moved 300 to savings and treated myself to sushi for 28")
    val t0 = System.nanoTime(); Parser.warmUp(); println("warm up ${(System.nanoTime() - t0) / 1_000_000} ms")
    System.getenv("LOOP")?.toInt()?.let { n -> repeat(n) { val p = Parser(book, listOf("Sam"), emptyMap()); Telling(p, book, today).hear(lines[2] + " " + it); Telling(p, book, today).hear(lines[4] + " " + it) } }
    for (round in 1..4) for (l in lines) {
        val parser = Parser(book, listOf("Sam"), emptyMap()); parser.parse("tea 1", today)
        val t = System.nanoTime(); val told = Telling(parser, book, today).hear(l); val a = System.nanoTime()
        if (told == null) Talk(parser, book, emptyList(), null, today).hear(l); val b = System.nanoTime()
        if (round != 2 && round != 3) println("round $round story ${(a - t) / 1_000_000} ms, message ${(b - a) / 1_000_000} ms  $l".take(110))
    }
}
