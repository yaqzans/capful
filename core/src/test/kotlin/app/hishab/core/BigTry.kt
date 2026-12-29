package app.hishab.core

import java.time.LocalDate

/** Judges a file of lines: "# Name, Name" opens sections, "sentence => wanted". With "sec" only the section is compared. Prints what is wrong. */
fun main(args: Array<String>) = BigTry.judge(java.io.File(args[0]).readLines(), args.getOrNull(1) == "sec").let { (right, all, wrong) -> println(wrong.joinToString("\n")); println("$right of $all") }

object BigTry { fun judge(lines: List<String>, onlySection: Boolean): Triple<Int, Int, List<String>> {
    val wrong = mutableListOf<String>()
    val places = listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS), Account(4, "bKash", AccountType.WALLET))
    val money = Money("USD", java.util.Locale.US); val today = LocalDate.of(2026, 12, 29)
    var book = Book(money, places); var parser = Parser(book, listOf("Sam", "Nina", "Maya")); var right = 0; var all = 0
    for (l in lines.filter { it.isNotBlank() }) {
        if (l.startsWith("#")) { val own = l.drop(1).split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { n -> OwnSection(Category.own(n, Ready.signFor(n))) }; book = Book(money, places, sections = own); parser = Parser(book, listOf("Sam", "Nina", "Maya")); continue }
        val (said, want) = l.split(" => ").let { it[0].trim() to it.getOrElse(1) { "" }.trim() }
        val got = runCatching {
            val heard = Telling(parser, book, today).hear(said)?.items?.map { it.entry } ?: (Talk(parser, book, emptyList(), null, today).hear(said) as? Talk.Heard.Save)?.result?.entries
            heard?.joinToString(" + ") { e -> if (onlySection) e.category?.label ?: "-" else "${e.kind.name.lowercase()} ${money.plain(e.amount)} ${e.person ?: "-"} ${e.note.lowercase()}" } ?: "nothing"
        }.getOrElse { "BROKE ${it.message}" }
        fun same(): Boolean { val a = want.split(" + "); val b = got.split(" + "); return a.size == b.size && a.zip(b).all { (x, y) -> if (x.endsWith(" ~")) y.startsWith(x.dropLast(1), true) || y.trim().equals(x.dropLast(2), true) else x.trim().equals(y.trim(), true) } }
        all++; if (same()) right++ else wrong += "$said\n    want $want\n    got  $got"
    }
    return Triple(right, all, wrong)
} }

/** Sections of every sort, also ones nobody thought of, and money that comes back or has to go back. The numbers may go up, never down. */
class BigTest {
    private fun read(name: String) = BigTest::class.java.getResourceAsStream("/$name")!!.bufferedReader().readLines()
    @org.junit.Test fun sections() = check("big-sections.txt", true, SECTIONS)
    @org.junit.Test fun loans() = check("big-loans.txt", false, LOANS)
    private fun check(file: String, sec: Boolean, least: Int) { val (right, all, wrong) = BigTry.judge(read(file), sec); println("EXAM $right of $all, wanted $least"); org.junit.Assert.assertTrue("$right of $all right\n" + wrong.joinToString("\n"), right >= least) }
    private companion object { const val SECTIONS = 209; const val LOANS = 158 }
}
