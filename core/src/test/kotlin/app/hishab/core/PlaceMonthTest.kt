package app.hishab.core

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceMonthTest {
    private val today = LocalDate.of(2027, 1, 15)
    private fun at(ago: Long) = today.minusDays(ago).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val places = listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS))

    @Test fun eachPlaceHasItsOwnMonth() {
        val all = listOf(
            Entry(Kind.OPENING, 100_00, 1, at = at(60)), Entry(Kind.OPENING, 500_00, 2, at = at(60)),
            Entry(Kind.EXPENSE, 20_00, 1, note = "shoes", at = at(20)), Entry(Kind.INCOME, 300_00, 2, note = "salary", at = at(10)),
            Entry(Kind.TRANSFER, 50_00, 2, toAccount = 1, fee = 1_00, at = at(3)), Entry(Kind.EXPENSE, 5_00, 1, note = "coffee", at = at(0)),
        )
        val sums = mapOf(1L to 125_00L, 2L to 749_00L, 3L to 0L)
        val m = PlaceMonth.of(all, places, sums, today, ZoneOffset.UTC)
        val cash = m.getValue(1)
        assertEquals(PlaceMonth.DAYS, cash.line.size)
        assertEquals(listOf(100_00L, 125_00L), listOf(cash.line.first(), cash.line.last()))
        assertEquals(80_00L, cash.line[PlaceMonth.DAYS - 1 - 4]) // before the 50 came
        assertEquals(50_00L to 5_00L, cash.cameIn to cash.wentOut) // the shoes were last month
        assertEquals(listOf("coffee", "", "shoes"), cash.lately.map { it.note })
        assertEquals(300_00L to 51_00L, m.getValue(2).let { it.cameIn to it.wentOut })
        // Nothing ever happened here.
        assertEquals(listOf(0L), m.getValue(3).line.distinct()); assertEquals(0, m.getValue(3).lately.size)
    }
}
