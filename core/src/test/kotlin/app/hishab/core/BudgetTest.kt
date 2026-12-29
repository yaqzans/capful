package app.hishab.core

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetTest {
    private val zone = ZoneId.of("UTC")
    private val book = Book(Money("USD", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK)))
    private fun at(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun buy(d: LocalDate, whole: Long, kind: Category, note: String) = Entry(Kind.EXPENSE, whole * 100, 1, category = kind, note = note, at = at(d))
    private val today = LocalDate.of(2026, 4, 15)

    /** Each month: 2,000 comes in, rent 800, a lunch of 12 every day, 200 of clothes and 100 of cinema. */
    private fun life(from: LocalDate, to: LocalDate, lunch: (LocalDate) -> Long = { 12 }) = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.flatMap { d ->
        listOfNotNull(
            buy(d, lunch(d), Category.FOOD, "lunch"), if (d.dayOfMonth == 1) Entry(Kind.INCOME, 200_000, 2, note = "salary", at = at(d)) else null, if (d.dayOfMonth == 2) buy(d, 800, Category.BILLS, "rent") else null,
            if (d.dayOfMonth == 9) buy(d, 200, Category.SHOPPING, "clothes") else null, if (d.dayOfMonth == 12) buy(d, 100, Category.FUN, "cinema") else null,
        )
    }.toList()
    private fun budget(all: List<Entry>, keep: Long? = null, said: Long? = null, day: LocalDate = today, limits: (Category) -> Long? = { null }) =
        Budget(book, all, emptyList(), Months.view(all, day, zone), day, zone, keep?.times(100), said?.times(100), limits)

    @Test fun itSharesOutWhatThereIs() {
        val b = budget(life(LocalDate.of(2026, 1, 1), today))
        assertTrue(b.ready); assertEquals(200_000L, b.income)
        // 800 + about 360 + 200 + 100 goes out, so about 540 stays now, and it can be more without touching the rent.
        assertTrue("${b.keptNow}", b.keptNow in 52_000..56_000); assertTrue("${b.most}", b.most in 72_000..75_000); assertTrue(b.easy in b.keptNow..b.most)
        val p = b.parts(65_000).associateBy { it.kind }
        assertEquals(80_000L, p.getValue(Category.BILLS).plan)
        assertTrue(p.getValue(Category.FOOD).let { it.plan < it.usual && it.plan > it.usual * 84 / 100 })
        assertTrue(p.getValue(Category.SHOPPING).let { it.plan < it.usual * 80 / 100 })
        // What is planned and what is kept is never more than what comes in.
        for (k in 0..b.most step 1_000) assertTrue("$k", b.parts(k).sumOf { it.plan } <= maxOf(b.coming - k, b.parts(0).sumOf { it.plan }) + 200)
        // Keeping no more than now changes nothing.
        assertTrue(b.parts(30_000).all { it.plan in it.usual..it.usual + 100 })
    }

    @Test fun itSaysHowItGoes() {
        val fine = budget(life(LocalDate.of(2026, 1, 1), today), 600)
        assertTrue(fine.verdict, fine.left > 0); assertTrue(fine.aDay > 0)
        // Dear lunches this month: it says so, with something that can be done.
        val fast = budget(life(LocalDate.of(2026, 1, 1), today) { if (it.month == today.month) 18 else 12 }, 600)
        val food = fast.part(Category.FOOD)!!
        assertEquals(Budget.State.FAST, food.state); assertTrue(fast.verdict, fast.verdict.contains("more than planned by now"))
        val a = fast.advice.first { it.kind == Category.FOOD }
        assertEquals("Food goes a bit fast", a.title); assertTrue(a.what, Regex("Lunch is about \\$18\\.00 each time\\. Skip \\d+ of them this month and it fits\\.|Lunch is about \\$18 each time.*").containsMatchIn(a.what))
        assertTrue(fast.keeping < fine.keeping)
        // Rent on the second is no reason to worry on the third.
        assertEquals(Budget.State.FINE, budget(life(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 3)), 600, day = LocalDate.of(2026, 4, 3)).part(Category.BILLS)!!.state)
    }

    /** Two sections over in a month that still fits are one sentence, not two. */
    @Test fun overButItFits() {
        val all = life(LocalDate.of(2026, 1, 1), today) + buy(LocalDate.of(2026, 4, 10), 60, Category.SHOPPING, "bag") + buy(LocalDate.of(2026, 4, 11), 60, Category.FUN, "concert")
        val b = budget(all, 100); assertTrue(b.good)
        assertEquals(listOf("It still fits"), b.advice.map { it.title }); assertTrue(b.advice[0].what, "Shopping" in b.advice[0].what && "Fun" in b.advice[0].what)
    }

    /** Something big that is over does not come again: a dentist of 150 costs 150, not 300. */
    @Test fun aBigThingOnce() {
        val all = life(LocalDate.of(2026, 1, 1), today) + buy(LocalDate.of(2026, 4, 10), 150, Category.HEALTH, "dentist")
        val with = budget(all, 200); val without = budget(life(LocalDate.of(2026, 1, 1), today), 200)
        assertEquals(15_000L, without.keeping - with.keeping)
        assertTrue(with.verdict, with.good); assertTrue("${with.keeping}", with.keeping in 20_000..32_000)
    }

    /** "Can I afford it" looks at the budget too, and at what it does to what is being saved for. */
    @Test fun canIAffordIt() {
        val all = listOf(Entry(Kind.OPENING, 900_000, 2, at = at(LocalDate.of(2025, 12, 31)))) + life(LocalDate.of(2026, 1, 1), today)
        val b = budget(all, 500)
        fun ask(q: String, goals: List<Goal> = emptyList()) = Ask(book, all, Ledger.summarize(all, today, zone), today, zone, emptyList(), b, goals).answer(q)!!
        assertTrue(ask("can i afford shoes for 80"), ask("can i afford shoes for 80").startsWith("Yes, it fits."))
        val much = ask("can i buy a phone for 900?", listOf(Goal("Trip", 300_000)))
        assertTrue(much, much.startsWith("You have it, but it's ") && "instead of \$500" in much && "Trip takes about" in much)
        assertTrue(ask("can i afford a car for 90000"), ask("can i afford a car for 90000").startsWith("Not without your savings"))
        assertEquals("\$0 of \$3,000 saved for Trip, \$3,000 to go. At \$500 a month it's there in October", ask("how much have i saved for the trip?", listOf(Goal("Trip", 300_000))))
    }

    @Test fun aNewOwner() {
        val few = budget(life(LocalDate.of(2026, 4, 10), today)); assertEquals(8, few.wait); assertTrue(!few.ready)
        val nothing = budget(emptyList()); assertTrue(!nothing.ready); assertEquals(0L, nothing.most); assertEquals(emptyList<Budget.Part>(), nothing.parts)
        // Two weeks are enough, and a rent that was paid once in them is not paid twice a month.
        val b = budget(life(LocalDate.of(2026, 4, 1), today)); assertTrue(b.ready)
        assertEquals(80_000L, b.part(Category.BILLS)!!.usual); assertEquals(36_000L, b.part(Category.FOOD)!!.usual)
    }

    @Test fun withoutAnIncome() {
        val b = budget(life(LocalDate.of(2026, 1, 1), today).filter { it.kind != Kind.INCOME }, 100)
        assertEquals(null, b.income); assertEquals(0L, b.keptNow); assertTrue(b.most > 0); assertTrue(b.parts.sumOf { it.plan } < b.parts.sumOf { it.usual })
        // More goes out than comes in: nothing can be kept, and it doesn't break.
        val poor = budget(life(LocalDate.of(2026, 1, 1), today), said = 900); assertEquals(0L, poor.most); assertEquals(0L, poor.easy); assertTrue(poor.keptNow < 0)
    }

    @Test fun oneSetByHandStays() {
        val b = budget(life(LocalDate.of(2026, 1, 1), today), 600) { if (it == Category.FOOD) 30_000 else null }
        assertEquals(30_000L, b.part(Category.FOOD)!!.plan); assertTrue(b.part(Category.FOOD)!!.own)
    }

    @Test fun nothingBreaksIt() {
        for (seed in 1..300) {
            val r = Random(seed); val day = LocalDate.of(2026, 1 + r.nextInt(12), 1 + r.nextInt(28))
            val all = List(r.nextInt(0, 200)) { val d = day.minusDays(r.nextLong(0, 1 + r.nextLong(1, 200))); if (r.nextInt(9) == 0) Entry(Kind.INCOME, r.nextLong(1, 900_000), 1, at = at(d)) else buy(d, r.nextLong(1, 900), Category.entries.random(r), listOf("a", "bus", "tea", "").random(r)) }
            for (keep in listOf(null, 0L, 100L, 1_000_000L)) {
                val b = budget(all, keep, day = day)
                assertTrue("seed $seed", b.parts.all { it.plan >= 0 && it.spent >= 0 } && b.aDay >= 0 && b.most >= b.easy && b.advice.size <= 3 && b.verdict.isNotBlank())
                assertEquals("seed $seed", all.filter { it.spending > 0 && java.time.Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate().let { d -> d.month == day.month && d.year == day.year } }.sumOf { it.spending }, b.parts.sumOf { it.spent })
            }
        }
    }
}
