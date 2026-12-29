package app.hishab.core

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LedgerTest {
    private val zone = ZoneId.of("Asia/Dhaka")
    private val today = LocalDate.of(2027, 1, 15)
    private fun day(month: Int, day: Int) =
        LocalDate.of(if (month == 12) 2026 else 2027, month, day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun sum(vararg e: Entry) = Ledger.summarize(e.toList(), today, zone)

    @Test fun setupMoneyIsNotAGain() {
        val s = sum(Entry(Kind.OPENING, 100_000, 2, at = day(1, 2)))
        assertEquals(100_000, s.total)
        assertEquals(0, s.monthChange)
    }

    @Test fun oldLoanReturnedIsIncome() {
        val s = sum(
            Entry(Kind.OPENING, 100_000, 1, at = day(1, 2)),
            Entry(Kind.OLD_LOAN, 50_000, 1, person = "Rafi", at = day(1, 2)),
            Entry(Kind.REPAY, 20_000, 1, person = "rafi", at = day(1, 10)),
        )
        assertEquals(120_000, s.total)
        assertEquals(20_000, s.monthChange)
        assertEquals(20_000, s.monthIncome)
        assertEquals(listOf("Rafi" to 30_000L), s.owed)
    }

    @Test fun newLoanIsNeitherSpendingNorIncome() {
        val lend = Entry(Kind.LEND, 50_000, 1, person = "Rafi", at = day(1, 3))
        val before = sum(Entry(Kind.OPENING, 100_000, 1, at = day(1, 2)), lend)
        assertEquals(50_000, before.total)
        assertEquals(-50_000, before.monthLoanChange)
        val after = sum(Entry(Kind.OPENING, 100_000, 1, at = day(1, 2)), lend, Entry(Kind.REPAY, 50_000, 1, person = "Rafi", at = day(1, 9)))
        assertEquals(100_000, after.total)
        for (s in listOf(before, after)) assertEquals(0L to 0L, s.monthSpending to s.monthIncome)
        assertEquals(emptyList<Any>(), after.owed)
    }

    @Test fun oldLoanIsClearedBeforeNewOne() {
        val s = sum(
            Entry(Kind.OLD_LOAN, 30_000, 1, person = "Rafi", at = day(1, 1)),
            Entry(Kind.LEND, 50_000, 1, person = "Rafi", at = day(1, 2)),
            Entry(Kind.REPAY, 40_000, 1, person = "Rafi", at = day(1, 3)),
        )
        assertEquals(30_000, s.monthIncome)
        assertEquals(-40_000, s.monthLoanChange)
        assertEquals(listOf("Rafi" to 40_000L), s.owed)
    }

    @Test fun groupPaymentAndTransferFee() {
        val s = sum(
            Entry(Kind.OPENING, 200_000, 2, at = day(1, 1)),
            Entry(Kind.EXPENSE, 120_000, 2, paidBack = 80_000, paidBackAccount = 1, category = Category.FOOD, at = day(1, 15)),
            Entry(Kind.TRANSFER, 50_000, 2, 1, fee = 925, at = day(1, 15)),
        )
        assertEquals(29_075L, s.accounts[2])
        assertEquals(130_000L, s.accounts[1])
        assertEquals(40_925, s.todaySpending)
        assertEquals(listOf(Category.FOOD to 40_000L, Category.BILLS to 925L), s.monthByCategory)
    }

    @Test fun onlyThisMonthCounts() {
        val s = sum(
            Entry(Kind.EXPENSE, 10_000, 1, at = day(12, 31)),
            Entry(Kind.EXPENSE, 3_000, 1, at = day(1, 1)),
        )
        assertEquals(-13_000, s.total)
        assertEquals(-3_000, s.monthChange)
        assertEquals(0, s.todaySpending)
    }

    @Test fun countingCash() {
        val missing = Ledger.correction(1, expected = 140_000, counted = 115_000)!!
        assertEquals(25_000, missing.spending)
        assertEquals(115_000, sum(Entry(Kind.OPENING, 140_000, 1, at = day(1, 1)), missing.copy(at = day(1, 2))).total)
        assertEquals(0, Ledger.correction(1, 100, 200)!!.spending)
        assertNull(Ledger.correction(1, 100, 100))
    }

    @Test fun repeatedExpensesBecomeButtons() {
        val ride = Entry(Kind.EXPENSE, 3_000, 1, category = Category.TRANSPORT, note = "rickshaw", at = day(1, 14))
        val list = listOf(ride, ride.copy(id = 2), ride.copy(amount = 5_000), ride.copy(note = ""), ride.copy(note = ""))
        assertEquals(listOf("rickshaw" to 3_000L), Ledger.suggestions(list, day(1, 15), zone).map { it.note to it.amount })
    }

    @Test fun buttonsFollowTheTimeOfDay() {
        fun at(day: Int, hour: Int) = LocalDate.of(2027, 1, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        val coffee = Entry(Kind.EXPENSE, 500, 1, note = "coffee")
        val beer = Entry(Kind.EXPENSE, 700, 1, note = "beer")
        val list = listOf(coffee.copy(at = at(10, 8)), coffee.copy(at = at(11, 8)), beer.copy(at = at(10, 21)), beer.copy(at = at(11, 21)))
        assertEquals("coffee", Ledger.suggestions(list, at(12, 9), zone).first().note)
        assertEquals("beer", Ledger.suggestions(list, at(12, 22), zone).first().note)
    }

    @Test fun usualSpending() {
        fun spend(minor: Long, month: Int, d: Int) = Entry(Kind.EXPENSE, minor, 1, at = day(month, d))
        assertNull(sum(spend(1_000, 1, 2)).usualByNow)
        // December counts from its first day up to the 15th.
        val s = sum(Entry(Kind.OPENING, 0, 1, at = day(12, 1)), spend(4_000, 12, 10), spend(9_000, 12, 20), spend(5_000, 1, 3))
        assertEquals(4_000L, s.usualByNow)
    }

    @Test fun moneyFormat() {
        assertEquals("৳1,20,000.05", Money("BDT").format(12_000_005))
        assertEquals("−$950", Money("USD").format(-95_000))
        assertEquals("$1,234,567.80", Money("USD").format(123_456_780))
        assertEquals("¥1,200", Money("JPY").format(1_200))
        assertEquals("€1.200,50", Money("EUR", java.util.Locale.GERMANY).format(120_050))
        assertEquals("kr\u00A050", Money("SEK").format(5_000))
        assertEquals("1,200.", Money("USD").typed("1200."))
        assertEquals("1200.50", Money("USD").toTyped(120_050))
        assertEquals(45_050L, Money("USD").parse("450.5"))
        assertNull(Money("USD").parse("abc"))
    }

    @Test fun historyOfTheTotal() {
        val zone = java.time.ZoneOffset.UTC
        val today = java.time.LocalDate.of(2027, 1, 15)
        fun at(day: Int) = today.withDayOfMonth(day).atTime(12, 0).toInstant(zone).toEpochMilli()
        val entries = listOf(
            Entry(Kind.OPENING, 1_000, 1, at = at(12)), Entry(Kind.EXPENSE, 100, 1, at = at(13)),
            Entry(Kind.INCOME, 50, 1, at = at(15)), Entry(Kind.OPENING, 500, 2, at = at(15)),
        )
        val summary = Ledger.summarize(entries, today, zone)
        assertEquals(listOf(1_500L, 1_400L, 1_400L, 1_450L), summary.history)
        assertEquals(summary.total, summary.history.last())
        assertEquals(30, Ledger.summarize(entries, today.plusDays(60), zone).history.size)
    }

    @Test fun bottleCaps() {
        val caps = Money(Currencies.CAPS)
        assertEquals("1,250 caps".replace(' ', '\u00A0'), caps.format(125_000))
        assertEquals("1\u00A0cap", caps.format(100))
        assertEquals("−4.50\u00A0caps", caps.format(-450))
        assertEquals("BDT", Currencies.of("BD"))
        assertNull(Currencies.of("IL"))
        assertNull(Currencies.of(""))
    }

    @Test fun switchingCurrencyLosesNothing() {
        // 4.50 stored with two decimals, shown in yen, then in dollars again.
        assertEquals("¥5", Money("JPY", scale = 2).format(450))
        assertEquals("$4.50", Money("USD", scale = 2).format(450))
        assertEquals(500L, Money("JPY", scale = 2).parse("5"))
        assertEquals(4_500L, Money("USD", scale = 3).parse("4.5"))
    }

    @Test fun numberPad() {
        fun type(keys: String, money: Money) = keys.fold("") { text, key -> money.press(text, key) }
        assertEquals("12.50", type("12.509", Money("USD")))
        assertEquals("0.5", type(".5", Money("USD")))
        assertEquals("7", type("007", Money("USD")))
        assertEquals("900", type("9.00", Money("JPY")))
        assertEquals("1.234", type("1.2345", Money("KWD")))
    }

    @Test fun heldMoneyIsNeverYours() {
        val s = sum(
            Entry(Kind.OPENING, 10_000, 1, at = day(1, 2)),
            Entry(Kind.HELD_IN, 500_000, 9, at = day(1, 3)),
            Entry(Kind.HELD_OUT, 150_000, 9, person = "Ali", at = day(1, 4)),
        )
        assertEquals(mapOf(9L to 350_000L), s.held)
        assertEquals(mapOf(1L to 10_000L), s.accounts)
        assertEquals(listOf(10_000L, 0L, 0L, 0L), listOf(s.total, s.monthChange, s.monthIncome, s.monthSpending))
        assertEquals(emptyList<Any>(), s.owed)
        assertEquals(setOf(10_000L), s.history.toSet())
    }

    @Test fun spendingOfEachDay() {
        val s = sum(
            Entry(Kind.EXPENSE, 700, 1, at = day(12, 31)), Entry(Kind.EXPENSE, 100, 1, at = day(1, 1)),
            Entry(Kind.EXPENSE, 200, 1, at = day(1, 15)), Entry(Kind.EXPENSE, 300, 1, paidBack = 250, at = day(1, 15)),
        )
        assertEquals(15, s.daily.size)
        assertEquals(100, s.daily.first())
        assertEquals(250, s.daily.last())
        assertEquals(s.monthSpending, s.daily.sum())
    }

    @Test fun peopleYouPayOften() {
        fun gift(who: String, amount: Long, on: Long) = Entry(Kind.EXPENSE, amount, 1, category = Category.GIVING, person = who, at = on)
        val all = listOf(
            gift("Maya", 500, day(1, 3)), gift("maya", 500, day(1, 5)), gift("Maya", 800, day(1, 8)),
            Entry(Kind.LEND, 900, 1, person = "Leo", at = day(1, 9)), Entry(Kind.OLD_LOAN, 900, 1, person = "Nana", at = day(1, 10)),
            Entry(Kind.HELD_OUT, 900, 9, person = "Winner", at = day(1, 11)), Entry(Kind.EXPENSE, 100, 1, note = "tea", at = day(1, 12)),
        )
        assertEquals(listOf("Maya", "Leo", "Nana"), Ledger.people(all, day(1, 15)))
        assertEquals(listOf(500L, 800L), Ledger.usualAmounts(all, "MAYA"))
        assertEquals(setOf("maya"), Ledger.giftsTo(all))
        assertEquals(emptySet<String>(), Ledger.giftsTo(all + Entry(Kind.LEND, 100, 1, person = "Maya", at = day(1, 14))))
    }

    /** Between two pots nothing of one's own changes. To a place of one's own the total grows, and still it is no income. */
    @Test fun heldMoneyMovesAround() {
        val at = LocalDate.of(2026, 1, 3).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val book = Book(Money("USD", java.util.Locale.US), listOf(Account(1, "Cash", AccountType.CASH)), listOf(Account(9, "A", AccountType.HELD), Account(10, "B", AccountType.HELD)))
        val all = listOf(Entry(Kind.OPENING, 1_000, 1, at = at), Entry(Kind.HELD_IN, 500, 9, at = at), book.move(200, 9, 10).copy(at = at), book.move(100, 9, 1).copy(at = at), book.move(30, 1, 10).copy(at = at))
        val s = Ledger.summarize(all, LocalDate.of(2026, 1, 4), ZoneId.of("UTC"))
        assertEquals(mapOf(9L to 200L, 10L to 230L), s.held); assertEquals(1_070L, s.total); assertEquals(0L to 0L, s.monthIncome to s.monthSpending)
        assertEquals(listOf(false, true, true, false, false), all.map { it.aside })
        assertEquals(listOf(9L to 10L, 9L to 1L, 1L to 10L), all.drop(2).map(book::ends))
    }
}
