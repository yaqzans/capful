package app.hishab.core

import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Other people's money that sits in the owner's own wallet. 10 is the pot, 2 the wallet, 1 cash. */
class HeldTest {
    private val zone = ZoneOffset.UTC; private val today = LocalDate.of(2027, 1, 2)
    private val book = Book(Money("BDT", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "PayPal", AccountType.WALLET), Account(3, "Bank", AccountType.BANK)), pots = listOf(Account(10, "Game night", AccountType.HELD)))
    private fun at(day: Int) = today.minusDays(day.toLong()).atTime(12, 0).toInstant(zone).toEpochMilli()
    private val start = listOf(Entry(Kind.OPENING, 20_000, 2, at = at(5)), Entry(Kind.HELD_IN, 90_000, 10, at = at(5)))
    private fun sum(vararg e: Entry) = Ledger.summarize(start + e.mapIndexed { i, x -> x.copy(at = at(3) + i, id = i + 1L) }, today, zone)
    private fun came(n: Long) = Entry(Kind.HELD_IN, n, 10, paidBackAccount = 2)
    private fun paid(n: Long, from: Long? = 2) = Entry(Kind.HELD_OUT, n, 10, paidBackAccount = from)

    /** 5,000 comes in for them and 5,000 goes out again: the wallet follows, and the owner neither earned nor spent a thing. */
    @Test fun throughTheWallet() {
        val a = sum(came(500_000)); assertEquals(520_000L, a.accounts[2]); assertEquals("theirs, not the owner's", 20_000L, a.total); assertEquals(590_000L, a.held[10]); assertEquals(500_000L, a.theirs(2)); assertEquals(0L, a.monthIncome)
        val b = sum(came(500_000), paid(500_000)); assertEquals(listOf(20_000L, 20_000L, 90_000L, 0L), listOf(b.accounts[2], b.total, b.held[10], b.theirs(2))); assertEquals(0L, b.monthSpending + b.todaySpending)
    }

    /** 31 for coins, paid with the wallet although their money was kept apart: the wallet goes down, and it is not spending. */
    @Test fun paidFromTheWallet() {
        val a = sum(paid(3_100)); assertEquals(listOf(16_900L, 16_900L, 86_900L), listOf(a.accounts[2], a.total, a.held[10])); assertEquals(0L, a.monthSpending)
        val apart = sum(paid(3_100, null)); assertEquals(listOf(20_000L, 20_000L, 86_900L), listOf(apart.accounts[2], apart.total, apart.held[10]))
        val more = sum(came(2_000), paid(3_100)); assertEquals("20 were theirs, 11 the owner's", 20_000L - 1_100, more.total)
    }

    @Test fun whatCanBeSpentIsOnlyTheOwners() {
        val all = Ledger.settle(start + came(500_000).copy(at = at(1), id = 9)).first; val s = Ledger.summarize(all, today, zone)
        assertEquals(20_000L, Ahead(book, all, s, emptyList(), today, zone).spendable); assertEquals("settling twice changes nothing", s, Ledger.summarize(all, today, zone)); assertEquals(20_000L, s.history.last())
    }

    @Test fun inWords() {
        val p = Parser(book, listOf("Ammu"))
        fun one(t: String) = (p.parse(t) as ParseResult.Ok).entries.single()
        one("paid 31 for coins from game night with paypal").let { assertEquals(listOf<Any?>(Kind.HELD_OUT, 3_100L, 10L, 2L), listOf(it.kind, it.amount, it.account, it.through)) }
        one("game night +500 paypal").let { assertEquals(listOf<Any?>(Kind.HELD_IN, 50_000L, 10L, 2L), listOf(it.kind, it.amount, it.account, it.through)) }
    }

    /** 336 was paid, 300 of it comes back. */
    @Test fun aPartComesBack() {
        val p = Parser(book, listOf("Ammu"))
        for (t in listOf("shoes 336, ammu will give 300", "bought shoes for 336, ammu will pay 300 of it", "shoes 336 ammu pays back 300", "bought shoes for 336 and ammu will give me 300 back", "shoes 336, 300 from ammu later", "shoes 336, ammu owes me 300 of it")) {
            val e = runCatching { (p.parse(t) as ParseResult.Ok).entries }.getOrNull(); assertEquals(t, listOf("EXPENSE 3600 ", "LEND 30000 Ammu"), e?.map { "${it.kind} ${it.amount} ${it.person ?: ""}" })
        }
    }
}
