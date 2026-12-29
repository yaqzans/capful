package app.hishab.core

import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AheadTest {
    /** A bill that a place can't pay is worth knowing before the day itself. */
    @Test fun whatBillsTakeFromEachPlace() {
        val today = java.time.LocalDate.of(2027, 1, 15); val zone = java.time.ZoneOffset.UTC
        val book = Book(Money("CAPS"), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK)))
        val entries = listOf(Entry(Kind.OPENING, 9_000, 2, at = today.minusDays(3).atStartOfDay(zone).toInstant().toEpochMilli()))
        val bills = listOf(Bill("Phone", 2_000, 2, Category.BILLS, Every.MONTH, java.time.LocalDate.of(2027, 1, 20)), Bill("Water", 500, 2, Category.BILLS, Every.WEEK, java.time.LocalDate.of(2027, 1, 18)), Bill("Rent", 60_000, 2, Category.BILLS, Every.MONTH, java.time.LocalDate.of(2027, 2, 3)))
        val a = Ahead(book, entries, Ledger.summarize(entries, today, zone), bills, today, zone)
        org.junit.Assert.assertEquals(mapOf(2L to 3_000L), a.dueFrom) // the phone once and the water twice, and the rent is next month
    }

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 28)
    private val places = listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS))
    private val book = Book(Money("USD", Locale.US), places)
    private fun at(day: LocalDate) = day.atTime(12, 0).toInstant(zone).toEpochMilli()
    private fun ahead(entries: List<Entry>, bills: List<Bill> = emptyList(), on: LocalDate = today) = Ahead(book, entries, Ledger.summarize(entries, on, zone), bills, on, zone)
    private val rent = Bill("Rent", 42_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 1, 1))

    /** Two months of coffee, and a salary on the 5th. */
    private val life = buildList {
        add(Entry(Kind.OPENING, 100_000, 2, at = at(LocalDate.of(2026, 11, 1)))); add(Entry(Kind.OPENING, 50_000, 3, at = at(LocalDate.of(2026, 11, 1))))
        for (m in listOf(11, 12)) add(Entry(Kind.INCOME, 140_000, 2, note = "salary", at = at(LocalDate.of(2026, m, 5))))
        var d = LocalDate.of(2026, 11, 1)
        while (d <= today) { add(Entry(Kind.EXPENSE, 1_000, 2, category = Category.FOOD, note = "coffee", at = at(d))); d = d.plusDays(1) }
    }

    @Test fun theDaysBehindAreWhatTheyWere() {
        val a = ahead(life)
        val now = a.days.single { it.date == today }
        assertEquals(Ledger.summarize(life, today, zone).total, now.total)
        assertEquals(now.total + 1_000, a.days.single { it.date == today.minusDays(1) }.total)
        assertEquals(1_000L, now.spent)
        // The salary came on the 5th, so the evening before had that much less.
        val (before, after) = listOf(4, 5).map { n -> a.days.single { it.date == LocalDate.of(2026, 12, n) }.total }
        assertEquals(139_000L, after - before)
        assertEquals(41, a.days.size)
    }

    @Test fun theDaysAheadKnowBillsAndPayday() {
        val a = ahead(life, listOf(rent))
        assertEquals(LocalDate.of(2027, 1, 5), a.payday)
        assertEquals(1_000L, a.everyday)
        val now = a.days.single { it.date == today }.total
        val first = a.days.single { it.date == LocalDate.of(2027, 1, 1) }
        assertEquals(listOf(Ahead.Coming("Rent", -42_000)), first.coming)
        assertEquals(now - 42_000 - 4_000, first.total)
        assertEquals("Payday", a.days.single { it.date == a.payday }.coming.single().name)
        assertEquals(LocalDate.of(2027, 1, 4) to now - 42_000 - 7_000, a.lowest!!.let { it.date to it.total })
    }

    @Test fun safeToSpendLeavesBillsAndSavingsAlone() {
        val a = ahead(life, listOf(rent))
        val bank = Ledger.summarize(life, today, zone).accounts.getValue(2)
        assertTrue("there is much more", (bank - 42_000) / 8 > 30_000); assertEquals("but only what comes in, after the rent, can be spent for ever", (140_000L - 42_000) / 30 / 100 * 100, a.aDay); assertEquals(Ahead.By.INCOME, a.by)
        assertEquals(0L, ahead(life, listOf(rent.copy(amount = 9_000_000))).aDay)
    }

    /** Said once, it counts more than what was seen, and it works from the first day. */
    @Test fun theySaidWhenTheyGetPaid() {
        val new = listOf(Entry(Kind.OPENING, 300_000, 2, at = at(today)))
        fun with(p: Payday?, some: List<Entry> = new, income: Long? = null) = Ahead(book, some, Ledger.summarize(some, today, zone), listOf(rent), today, zone, p, income)
        assertEquals(LocalDate.of(2027, 1, 25), with(Payday.Monthly(25)).payday); assertEquals("nobody knows how much comes then", (300_000L - 42_000) / 30 / 100 * 100, with(Payday.Monthly(25)).aDay); assertEquals((90_000L - 42_000) / 30 / 100 * 100, with(Payday.Monthly(25), new, 90_000).aDay); assertEquals("little is left, and it has to last", (60_000L - 42_000) / 28, with(Payday.Monthly(25), listOf(Entry(Kind.OPENING, 60_000, 2, at = at(today))), 90_000).aDay)
        assertEquals(LocalDate.of(2026, 12, 31), with(Payday.Monthly(31)).payday); assertEquals(LocalDate.of(2027, 1, 1), with(Payday.Weekly(java.time.DayOfWeek.FRIDAY)).payday)
        assertEquals("rent is before that", (300_000L - 42_000) / 30 / 100 * 100, with(null).aDay)
        assertEquals("they say it varies", null, with(Payday.Never, life).payday); assertEquals(LocalDate.of(2027, 1, 10), with(Payday.Monthly(10), life).payday)
        assertEquals("Payday", with(Payday.Monthly(5), new, 90_000).days.single { it.date == LocalDate.of(2027, 1, 5) }.coming.single().name); assertTrue("nobody knows how much", with(Payday.Monthly(5)).days.none { d -> d.coming.any { it.name == "Payday" } })
        // Three days before the end of the month it looks at the end of the next one.
        val a = with(Payday.Never, life); assertEquals(LocalDate.of(2027, 1, 31), a.lowest!!.date); assertEquals(Ledger.summarize(life, today, zone).total - 42_000 - 34 * 1_000, a.lowest!!.total)
        assertEquals(LocalDate.of(2027, 2, 28), Payday.Monthly(31).next(LocalDate.of(2027, 1, 31))); assertEquals(LocalDate.of(2027, 2, 28), Payday.Monthly(30).next(LocalDate.of(2027, 2, 1)))
        for (p in listOf(Payday.Monthly(1), Payday.Monthly(31), Payday.Weekly(java.time.DayOfWeek.MONDAY), Payday.Never)) assertEquals(p, Payday.read(p.write())); assertNull(Payday.read("m99")); assertNull(Payday.read(null))
    }

    @Test fun anOddBigThingIsNotEveryDay() {
        val tv = Entry(Kind.EXPENSE, 80_000, 2, category = Category.SHOPPING, note = "tv", at = at(today.minusDays(3)))
        assertEquals(1_000L, ahead(life + tv).everyday)
    }

    @Test fun aNewOwnerGetsNoPromises() {
        val a = ahead(listOf(Entry(Kind.OPENING, 5_000, 1, at = at(today))))
        assertNull(a.payday)
        assertEquals(0L, a.everyday)
        assertEquals(1 + Ahead.FORWARD.toInt(), a.days.size)
        assertTrue(a.days.all { it.total == 5_000L })
        assertEquals("a whole month, not the three days that are left of this one", LocalDate.of(2027, 1, 27), a.until); assertEquals("5,000 over thirty days", 166L, a.aDay); assertNull("nothing is made up", a.lowest); assertEquals(1, a.learned)
        assertTrue(ahead(emptyList()).days.isNotEmpty())
    }

    @Test fun paidEarlyMeansTheNextIsAMonthAway() {
        val early = LocalDate.of(2026, 12, 3)
        val some = life.filter { it.at <= at(early) } + Entry(Kind.INCOME, 140_000, 2, note = "salary", at = at(early))
        assertEquals(2027, ahead(some, on = early).payday!!.year)
    }

    @Test fun blocksFillTheRoomAndStayBigEnough() {
        for (amounts in listOf(listOf(5L), listOf(100L, 0L), listOf(410_000L, 34_000L, 50_000L, 32_000L), listOf(9_000_000L, 10L, 0L, -500L, 70L), List(8) { it * 1_000L })) {
            val height = if (amounts.size > 4) 420f else 300f
            val boxes = Blocks.lay(amounts, 350f, height, 6f)
            assertEquals(amounts.size, boxes.size)
            assertTrue("$amounts $boxes", boxes.all { it.width >= 72 && it.height >= 56 && it.x >= -0.01f && it.y >= -0.01f && it.x + it.width <= 350.1f && it.y + it.height <= height + 0.1f })
            for (i in boxes.indices) for (j in 0 until i) boxes[i].let { a -> boxes[j].let { b -> assertTrue(a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y) } }
            val big = amounts.indexOf(amounts.max())
            assertTrue(boxes.indices.all { boxes[big].width * boxes[big].height >= boxes[it].width * boxes[it].height * 0.75f })
        }
    }

    /** The weeks before are the same money, one day earlier each time, down to the very first day. */
    @Test fun earlierWeeksJoinUp() {
        val entries = listOf(Entry(Kind.OPENING, 100_000, 2, at = at(today.minusDays(100)))) + (1L..99).map { Entry(if (it % 30 == 0L) Kind.INCOME else Kind.EXPENSE, 100 + it, 2, at = at(today.minusDays(it))) }
        val a = ahead(entries)
        var next = a.days.first(); var steps = 0; val change = entries.groupBy { today.toEpochDay() - java.time.Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate().toEpochDay() }
        while (a.before(steps + 1).isNotEmpty()) {
            steps++
            a.before(steps).asReversed().forEach { d ->
                assertEquals(next.date.minusDays(1), d.date)
                assertEquals(next.total - change[today.toEpochDay() - next.date.toEpochDay()].orEmpty().sumOf { it.totalChange }, d.total)
                next = d
            }
        }
        assertEquals(today.minusDays(100), next.date); assertEquals(100_000L, next.total); assertTrue(steps >= 3)
        assertTrue(a.before(steps + 1).isEmpty())
    }
}
