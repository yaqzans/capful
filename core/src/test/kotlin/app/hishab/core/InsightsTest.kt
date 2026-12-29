package app.hishab.core

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 23) // a Wednesday
    private val book = Book(Money("USD", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS)))
    private var id = 0L
    private fun on(day: LocalDate, e: Entry) = e.copy(id = ++id, at = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
    private fun buy(day: LocalDate, dollars: Int, c: Category?, note: String) = on(day, Entry(Kind.EXPENSE, dollars * 100L, 1, category = c, note = note))
    private fun look(entries: List<Entry>, bills: List<Bill> = emptyList(), no: Set<String> = emptySet()) = Insights(book, entries, Ledger.summarize(entries, today, zone), bills, today, zone).all(no)

    /** Ten a day on food for some months, starting with plenty. */
    private fun calm(days: Int = 85) = listOf(on(today.minusDays(days.toLong()), Entry(Kind.OPENING, 2_000_000, 2))) + (0 until days).map { buy(today.minusDays(it.toLong()), 10, Category.FOOD, "lunch $it") }

    @Test fun quietLifeHasNothingToComplainAbout() {
        assertTrue(look(calm()).none { it.mood == Insight.Mood.WATCH })
        assertTrue(look(emptyList()).isEmpty())
        assertTrue(look(calm(5)).isEmpty())
    }

    @Test fun moreAndLessThanUsual() {
        val busy = look(calm() + buy(today.minusDays(1), 60, Category.FUN, "concert"))
        val week = busy.first { it.key.startsWith("week") }
        assertEquals("$60 more than usual this week", week.title)
        assertEquals("By Wednesday you've usually spent $30. This week it's $90, mostly fun.", week.detail)
        val calmWeek = calm().filter { e -> e.kind == Kind.OPENING || e.at < today.minusDays(2).atStartOfDay(zone).toInstant().toEpochMilli() } + buy(today, 5, Category.FOOD, "soup")
        assertEquals("$25 less than usual this week", look(calmWeek).first { it.key.startsWith("week") }.title)
    }

    @Test fun kindsAgainstEarlierMonths() {
        val taxis = listOf(0L, 1L, 2L).flatMap { m -> val base = LocalDate.of(2026, 12, 1).minusMonths(m); (1..4).map { buy(base.plusDays(it * 4L), if (m == 0L) 20 else 10, Category.TRANSPORT, "taxi") } }
        val up = look(calm() + taxis).first { it.key.startsWith("up TRANSPORT") }
        assertEquals("Transportation is double your usual", up.title)
        assertTrue(up.tip!!, "$480 a year" in up.tip!!)
    }

    @Test fun smallThingsAddUp() {
        val coffee = (0 until 15).map { buy(today.minusDays(it * 2L), 4, Category.FOOD, "Coffee") }
        val i = look(calm() + coffee).first { it.key.startsWith("small coffee") }
        assertEquals("Coffee adds up to $60 a month", i.title)
        assertEquals("Skipping one in three would keep $20 a month.", i.tip)
        assertTrue(look(calm() + coffee, no = setOf(i.key)).none { it.key == i.key })
    }

    @Test fun lastsUntilPayday() {
        val pay = listOf(1L, 2L).map { on(LocalDate.of(2026, 12, 28).minusMonths(it), Entry(Kind.INCOME, 100_000, 2, note = "salary")) }
        val poor = calm().filter { it.kind != Kind.OPENING }.let { all -> all + on(today.minusDays(84), Entry(Kind.OPENING, all.sumOf { it.amount } - 200_000 + 3_000, 2)) } + pay
        val i = look(poor).first { it.key.startsWith("last") }
        assertEquals("It lasts about 3 more days", i.title)
        assertTrue(i.detail, i.detail.endsWith("Payday is in 5 days."))
        assertEquals(i, look(poor).first())
        val bills = listOf(Bill("Rent", 50_000, 2, Category.BILLS, Every.MONTH, today.plusDays(2)))
        assertTrue(look(poor, bills).first().title.startsWith("Bills need $500"))
    }

    @Test fun pricesThatWentUpAndFees() {
        val bills = listOf(buy(today.minusDays(35), 12, Category.BILLS, "Netflix"), buy(today.minusDays(4), 15, Category.BILLS, "Netflix"))
        assertEquals("Netflix costs $3 more", look(calm() + bills).first { it.key.startsWith("dearer") }.title)
        val fees = (1..4).map { on(today.minusDays(it * 5L), Entry(Kind.TRANSFER, 10_000, 2, toAccount = 1, fee = 250)) }
        assertEquals("$10 went on fees", look(calm() + fees).first { it.key.startsWith("fees") }.title)
    }

    @Test fun someoneWhoOwesForLong() {
        val lent = on(today.minusDays(50), Entry(Kind.LEND, 4_000, 1, person = "Sam"))
        assertEquals("Sam still has $40 of yours", look(calm() + lent).first { it.person == "Sam" }.title)
        assertNull(look(calm() + lent.copy(at = today.minusDays(3).atStartOfDay(zone).toInstant().toEpochMilli())).find { it.person == "Sam" })
    }

    @Test fun savingIsGood() {
        val put = on(today.minusDays(3), Entry(Kind.TRANSFER, 20_000, 2, toAccount = 3))
        assertNotNull(look(calm() + put).find { it.title == "$200 put away this month" && it.mood == Insight.Mood.GOOD })
    }
}
