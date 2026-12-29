package app.hishab.core

import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 30,000 comes in, 9,000 are bills. Everything else can be worked out by hand from there. */
class PlanTest {
    private val zone = ZoneOffset.UTC; private val today = LocalDate.of(2026, 12, 20)
    private val skin = Category.own("Skincare", "care")
    private val book = Book(Money("BDT", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS)), sections = listOf(OwnSection(skin)))
    private fun at(d: LocalDate) = d.atTime(12, 0).toInstant(zone).toEpochMilli()
    private fun buy(d: LocalDate, n: Long, k: Category = Category.FOOD) = Entry(Kind.EXPENSE, n * 100, 2, category = k, note = "x", at = at(d))
    private val rent = Bill("Rent", 900_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 1, 1))
    private val old = listOf(Entry(Kind.OPENING, 2_000_000, 2, at = at(LocalDate.of(2026, 10, 1))), Entry(Kind.OPENING, 1_840_000, 3, at = at(LocalDate.of(2026, 10, 1))))
    private fun plan(choice: Plan.Choice?, entries: List<Entry> = old, income: Long? = 3_000_000, limits: Map<Category, Long> = emptyMap(), on: LocalDate = today, paid: Payday? = Payday.Monthly(28)): Plan {
        val s = Ledger.summarize(entries, on, zone); val a = Ahead(book, entries, s, listOf(rent), on, zone, paid, income)
        return Plan(book, entries, s, listOf(rent), a, Budget(book, entries, listOf(rent), Months.view(entries, on, zone), on, zone, null, income), choice, limits::get, on, zone)
    }
    private val save = Plan.Choice(save = 500_000)

    @Test fun bothWaysAreOneChoice() {
        val none = plan(null); assertEquals(listOf(0L, 2_100_000L), listOf(none.save, none.yours)); assertTrue(none.verdict, "saves nothing" in none.verdict)
        val a = plan(save); val b = plan(Plan.Choice(spend = 1_600_000)); assertEquals(listOf(500_000L, 1_600_000L), listOf(a.save, a.yours)); assertEquals(listOf(a.save, a.yours, a.even), listOf(b.save, b.yours, b.even)); assertEquals("533 a day", 53_300L, a.even)
        // More than there is: said, and not hidden.
        plan(Plan.Choice(save = 2_500_000)).let { assertEquals(2_100_000L, it.save); assertEquals(400_000L, it.short); assertTrue(it.verdict, "The most is" in it.verdict) }
        assertEquals(400_000L, plan(Plan.Choice(spend = 2_500_000)).short)
    }

    /** "Spend 5,000 and save 5,000": are both possible, and what stays over? */
    @Test fun bothNumbersAtOnce() {
        val a = plan(Plan.Choice(save = 500_000, spend = 500_000)); assertEquals(listOf(500_000L, 500_000L, 0L, 1_100_000L), listOf(a.save, a.yours, a.short, a.extra)); assertEquals("166 a day", 16_600L, a.even)
        val b = plan(Plan.Choice(save = 1_000_000, spend = 1_300_000)); assertEquals("saving goes first", listOf(1_000_000L, 1_100_000L, 200_000L, 0L), listOf(b.save, b.yours, b.short, b.extra)); assertTrue(b.verdict, "Both together" in b.verdict)
        val c = plan(Plan.Choice(save = 200_000, spend = 300_000), old + buy(LocalDate.of(2026, 12, 4), 5_000)); assertTrue(c.tight); assertTrue(c.verdict, "2,000 more than the" in c.verdict)
    }

    @Test fun todayGoesByWhatWasSpent() {
        // 16,000 for 31 days. After 19 days of 500 there are 6,500 left for 12 days.
        val days = (1..19).map { buy(LocalDate.of(2026, 12, it), 500) }; val money = old + Entry(Kind.INCOME, 3_000_000, 2, at = at(LocalDate.of(2026, 11, 28)))
        val a = plan(save, money + days); assertEquals("6,500 over 12 days", 54_100L, a.day); assertEquals(54_100L, a.left)
        assertEquals("120 are gone today", 54_100L - 12_000, plan(save, money + days + buy(today, 120)).left); assertTrue("too much today", plan(save, money + days + buy(today, 700)).left < 0)
        // A dear day makes the next ones tighter, a cheap one roomier.
        val next = today.plusDays(1); assertEquals("5,800 over 11", 52_700L, plan(save, money + days + buy(today, 700), on = next).day); assertEquals("6,400 over 11", 58_100L, plan(save, money + days + buy(today, 100), on = next).day)
        // A cheap month doesn't put everything into its last day.
        val cheap = plan(save, money + buy(LocalDate.of(2026, 12, 5), 100), on = LocalDate.of(2026, 12, 31)); assertEquals("twice an even day", 1_600_000L * 2 / 31 / 100 * 100, cheap.day); assertTrue(cheap.spare > 1_000_000)
        assertEquals("rent is no choice", a.day, plan(save, money + days + buy(LocalDate.of(2026, 12, 1), 9_000, Category.BILLS)).day)
    }

    @Test fun savedIsWhatWasAdded() {
        val put = Entry(Kind.TRANSFER, 200_000, 2, toAccount = 3, at = at(LocalDate.of(2026, 12, 3)))
        val a = plan(save, old + put); assertEquals("not the 18,400 that were there", 200_000L, a.saved); assertEquals(300_000L, a.toSave)
        val out = Entry(Kind.TRANSFER, 50_000, 3, toAccount = 1, at = at(LocalDate.of(2026, 12, 9))); assertEquals("taking some out counts too", 150_000L, plan(save, old + put + out).saved)
    }

    @Test fun howItEnds() {
        fun month(n: Long): List<Entry> { return (0L..30).map { buy(today.minusDays(it), n) } }
        val days = month(500); val a = plan(save, old + days)
        assertEquals(50_000L, a.usual); assertEquals("11 days more", 550_000L, a.toCome); assertEquals("30,000 less 9,000 less 31 times 500", 550_000L, a.keeps); assertEquals(false, a.tight)
        assertEquals("with the pay of the 28th", 3_840_000L - 1_550_000 - 550_000 + 3_000_000, a.atEnd)
        val fast = plan(save, old + month(600)); assertEquals(240_000L, fast.keeps); assertTrue(fast.tight); assertTrue(fast.verdict, "you save" in fast.verdict && "of" in fast.verdict)
        assertNull("nothing is made up in the first week", plan(save).atEnd)
    }

    /** Somebody who starts on the 29th isn't given a whole month for three days. */
    @Test fun theFirstMonth() {
        val on = LocalDate.of(2026, 12, 29); val new = listOf(Entry(Kind.OPENING, 5_000_000, 2, at = at(on)))
        val a = plan(save, new, on = on); assertTrue(a.began); assertEquals("three days of 516", 1_600_000L * 3 / 31 / 3 / 100 * 100, a.day); assertEquals(500_000L * 3 / 31, a.saveNow)
    }

    /** Nobody knows what comes in: then it goes by what is there, for a month. */
    @Test fun whenPayVaries() {
        val on = LocalDate.of(2026, 12, 29); val new = listOf(Entry(Kind.OPENING, 3_900_000, 2, at = at(on)))
        val none = plan(null, new, null, on = on, paid = Payday.Never); assertNull(none.comes); assertEquals("39,000 less the rent, over thirty days", 100_000L, none.even)
        val a = plan(save, new, null, on = on, paid = Payday.Never); assertEquals(2_500_000L, a.yours); assertTrue("${a.day}", a.day in 70_000L..83_400L)
        val more = plan(save, new + Entry(Kind.INCOME, 1_200_000, 2, at = at(on)), null, on = on, paid = Payday.Never); assertTrue("more came in", more.yours > a.yours)
        // Putting the 5,000 aside is what was planned, so today stays what it was. And what was spent is off already, not twice.
        val put = plan(save, new + Entry(Kind.TRANSFER, 500_000, 2, toAccount = 3, at = at(on)), null, on = on, paid = Payday.Never); assertEquals(a.day, put.day); assertEquals(0L, put.toSave)
        val since = listOf(Entry(Kind.OPENING, 5_400_000, 2, at = at(LocalDate.of(2026, 11, 20)))) + (1..28).map { buy(LocalDate.of(2026, 12, it), 500) }
        assertEquals("54,000 less 14,000, rent and savings, over thirty days", 86_600L, plan(save, since, null, on = on, paid = Payday.Never).day)
        assertEquals("the same after lunch", 86_600L - 12_000, plan(save, since + buy(on, 120), null, on = on, paid = Payday.Never).left)
    }

    @Test fun limitsForSections() {
        val some = old + buy(LocalDate.of(2026, 12, 4), 4_100) + buy(LocalDate.of(2026, 12, 6), 1_150, skin) + buy(LocalDate.of(2026, 12, 8), 900, Category.FUN) + buy(LocalDate.of(2026, 12, 9), 2_000, Category.SHOPPING)
        val a = plan(save, some, limits = mapOf(Category.FOOD to 600_000L, Category.FUN to 150_000L, skin to 100_000L))
        assertEquals(listOf("Food" to 190_000L, "Fun" to 60_000L, "Skincare" to -15_000L), a.limits.map { it.kind.label to it.left }); assertEquals("of 16,000", 750_000L, a.free); assertEquals(200_000L, a.freeSpent)
        a.over!!.let { (o, h) -> assertEquals("Skincare" to "Food", o.kind.label to h!!.kind.label) }; assertNull(plan(save, some).over)
    }

    /** The questions about it. */
    @Test fun askedInWords() {
        val some = old + (1L..19).map { buy(LocalDate.of(2026, 12, it.toInt()), 500) } + buy(today, 120)
        fun wise(c: Plan.Choice?): Wise { val p = plan(c, some); val s = Ledger.summarize(some, today, zone); val a = Ahead(book, some, s, listOf(rent), today, zone, Payday.Monthly(28), 3_000_000)
            return Wise(book, some, s, today, zone, listOf(rent), a, Budget(book, some, listOf(rent), Months.view(some, today, zone), today, zone, p.save, 3_000_000), emptyList(), emptyList(), p) }
        fun say(q: String, c: Plan.Choice? = null) = (wise(c).hear(q) as? Wise.Act.Say)?.line.orEmpty().replace('\u00A0', ' ')
        say("how much can i spend today and still have 5000 left?").let { assertTrue(it, "421" in it && "5,000" in it) }
        say("how much can i spend today", save).let { assertTrue(it, "421" in it && "still save" in it) }
        say("how is my budget?", save).let { assertTrue(it, "left for today" in it) }; say("by the end of the month how much money would i have if i keep going like this").let { println(it); assertTrue(it, it.isNotEmpty()) }
    }
}
