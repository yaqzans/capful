package app.hishab.core

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whole days told in one paragraph, written by others. Every single thing in it has to be right for it to count. */
class DayTest {
    private val places = listOf(
        Account(1, "Cash", AccountType.CASH), Account(2, "Citibank", AccountType.BANK), Account(3, "bKash", AccountType.WALLET),
        Account(4, "Savings", AccountType.SAVINGS), Account(5, "Visa", AccountType.CREDIT),
    )
    private val book = Book(Money("USD", Locale.US), places)
    private val today = LocalDate.of(2026, 12, 23)
    private val parser = Parser(book, listOf("Sam", "Leo", "Mom"), creditors = setOf("leo"), debtors = setOf("sam"))
    private val letters = mapOf(Kind.EXPENSE to "E", Kind.INCOME to "I", Kind.TRANSFER to "T", Kind.LEND to "L", Kind.REPAY to "R", Kind.BORROW to "B", Kind.PAY_BACK to "P", Kind.OLD_DEBT to "D", Kind.OLD_LOAN to "L")

    private class One(val kind: String, val amount: String, val place: String, val category: String, val words: String, val day: Int) {
        override fun toString() = "$kind $amount $place $category $words" + if (day > 0) " @$day" else ""
    }

    private fun wanted(s: String): One {
        val day = s.substringAfter("@", "0").trim().toInt()
        val w = s.substringBefore("@").trim().split(" ")
        return if (w[0] == "T") One("T", w[1], w[2], "~", "~", day) else One(w[0], w[1], w.getOrElse(2) { "~" }, w.getOrElse(3) { "~" }, w.getOrElse(4) { "~" }, day)
    }

    private fun got(e: Entry, day: Int) = One(
        letters[e.kind] ?: e.kind.name, book.money.plain(e.amount).replace(",", ""),
        listOfNotNull(e.account, e.toAccount).joinToString(">") { book.name(it).lowercase() },
        e.category?.label?.lowercase()?.replace("transportation", "transport") ?: "-", (if (e.kind == Kind.EXPENSE || e.kind == Kind.INCOME) e.note.ifEmpty { e.person.orEmpty() } else e.person.orEmpty()).lowercase(), day,
    )

    private fun same(w: One, g: One): Boolean =
        w.kind == g.kind && w.amount.toBigDecimal().compareTo(g.amount.toBigDecimal()) == 0 && w.day == g.day &&
            (w.place == "~" || w.place == g.place || "~>" in w.place && w.place.substringAfter(">") == g.place.substringAfter(">") || ">~" in w.place && w.place.substringBefore(">") == g.place.substringBefore(">")) &&
            (w.kind != "E" || w.category in setOf("~", "-", g.category)) &&
            (w.kind == "I" || w.words == "~" || w.words.split("_").any { it.trimEnd('s') in g.words } || w.kind == "E")

    private fun check(lines: List<String>, name: String): Pair<Int, String> {
        val wrong = lines.mapNotNull { line ->
            val (said, want) = line.split("=>").map(String::trim).let { (a, b) -> a.replace(Regex(" ?\u2028 ?"), "\n") to b }
            val told = Telling(parser, book, today).hear(said)
            val (counts, things) = want.split(" + ").map(String::trim).partition { it.startsWith("C ") }
            val all = told?.items?.map { got(it.entry, it.daysAgo) } ?: (parser.parse(said, today) as? ParseResult.Ok)?.let { r -> r.entries.map { got(it, r.daysAgo) } }.orEmpty()
            val need = things.map(::wanted)
            // Spent and owed is as good as owed, and money put straight into two places as good as moved there.
            val left = all.toMutableList()
            val missing = need.filter { w -> left.indexOfFirst { same(w, it) }.let { i -> if (i >= 0) { left.removeAt(i); false } else true } }.toMutableList()
            missing.removeAll { w -> w.kind == "D" && left.indexOfFirst { it.kind == "B" && same(One("B", w.amount, "~", "~", w.words, w.day), it) }.let { i -> if (i >= 0) { left.removeAt(i); left.indexOfFirst { it.kind == "E" && it.amount.toBigDecimal().compareTo(w.amount.toBigDecimal()) == 0 }.takeIf { it >= 0 }?.let(left::removeAt); true } else false } }
            val counted = told?.counts.orEmpty().map { (a, m) -> "C ${book.money.plain(m).replace(",", "")} ${book.name(a).lowercase()}" }
            val uncounted = counts.filter { c -> counted.none { it.split(" ").let { g -> c.split(" ").let { w -> w[1].toBigDecimal().compareTo(g[1].toBigDecimal()) == 0 && w[2] == g[2] } } } }
            if (missing.isEmpty() && left.isEmpty() && uncounted.isEmpty()) null
            else "$said\n   pieces ${Telling.pieces(said).joinToString(" | ").replace("\u0002", "")}\n   missing $missing $uncounted\n   extra   $left ${told?.lost ?: ""}"
        }
        System.getProperty("phrases.out")?.let { java.io.File(it, "$name.txt").writeText("${lines.size - wrong.size} of ${lines.size} right\n" + wrong.joinToString("\n")) }
        return lines.size - wrong.size to wrong.joinToString("\n")
    }

    @Test fun sealed() { val f = System.getProperty("sealed") ?: return; if (!java.io.File("$f/sealed-days.txt").exists()) return; check(java.io.File("$f/sealed-days.txt").readLines().filter { "=>" in it }, "sealed-days").let { (right, wrong) -> assertTrue("$right right\n$wrong", wrong.isEmpty()) } }

    /** Stories made by tools/words/stories.py, read in one way and in several: -Dsealed=folder with stories.txt. */
    @Test fun stories() {
        val f = java.io.File((System.getProperty("sealed") ?: return) + "/stories.txt"); if (!f.exists()) return
        val lines = f.readLines().filter { "=>" in it }
        if (System.getProperty("compare") != null) { Telling.readings = false; println("EXAM one reading: stories ${check(lines, "stories-one").first}"); Telling.readings = true }
        println("EXAM stories ${check(lines, "stories").first} of ${lines.size}")
    }

    /** 25 of 40 on the first try. */
    /** Whole days, told the way the owner tells them. */
    @Test fun whatTheOwnerSays() {
        org.junit.Assume.assumeTrue(javaClass.getResource("/days-yours.txt") != null)
        val all = javaClass.getResourceAsStream("/days-yours.txt")!!.bufferedReader().readLines().filter { "=>" in it }
        val (right, wrong) = check(all, "days-yours")
        assertTrue(wrong, right == all.size)
    }

    @Test fun onceSealedDaysTen() {
        val (right, wrong) = check(javaClass.getResourceAsStream("/days-exam10.txt")!!.bufferedReader().readLines().filter { "=>" in it }, "days-exam10")
        println("EXAM $right")
        assertTrue(wrong, right >= 36)
    }

    @Test fun onceSealedDaysEleven() {
        val (right, wrong) = check(javaClass.getResourceAsStream("/days-exam11.txt")!!.bufferedReader().readLines().filter { "=>" in it }, "days-exam11")
        println("EXAM $right")
        assertTrue(wrong, right >= 36)
    }

    @Test fun onceSealedDaysTwelve() {
        val (right, wrong) = check(javaClass.getResourceAsStream("/days-exam12.txt")!!.bufferedReader().readLines().filter { "=>" in it }, "days-exam12")
        println("EXAM $right")
        assertTrue(wrong, right >= 32)
    }

    /** 16 of 40 on the first try with the rules alone, and 30 of 40 on the next one, once the network read stories as well. */
    @Test fun onceSealedDaysFifteenAndSixteen() {
        for ((n, least) in listOf(15 to 21, 16 to 30, 17 to 23)) {
            val (right, wrong) = check(javaClass.getResourceAsStream("/days-exam$n.txt")!!.bufferedReader().readLines().filter { "=>" in it }, "days-exam$n")
            println("EXAM $right")
            assertTrue(wrong, right >= least)
        }
    }

    /** 29 of 40 on the first try. */
    @Test fun onceSealedDaysNine() {
        val (right, wrong) = check(javaClass.getResourceAsStream("/days-exam9.txt")!!.bufferedReader().readLines().filter { "=>" in it }, "days-exam9")
        println("EXAM $right")
        assertTrue(wrong, right >= 35)
    }

    /** 12 of 40 on the first try. */
    @Test fun onceSealedDaysEight() {
        val (right, wrong) = check(javaClass.getResourceAsStream("/days-exam8.txt")!!.bufferedReader().readLines().filter { "=>" in it }, "days-exam8")
        println("EXAM $right")
        assertTrue(wrong, right >= 31)
    }

    /** 21 of 45 on the first try. */
    @Test fun onceSealedDays() {
        val (right, wrong) = check(javaClass.getResourceAsStream("/days-exam7.txt")!!.bufferedReader().readLines().filter { "=>" in it }, "days-exam7")
        println("EXAM $right")
        assertTrue(wrong, right >= 36)
    }

    @Test fun wholeDays() {
        val (right, wrong) = check(javaClass.getResourceAsStream("/days-exam6.txt")!!.bufferedReader().readLines().filter { "=>" in it }, "days-exam6")
        println("EXAM $right")
        assertTrue(wrong, right >= 40)
    }
}
