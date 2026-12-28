package app.hishab.core

import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HabitsTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2027, 1, 15) // a Friday
    private fun at(daysAgo: Int, hour: Int = 9) = today.minusDays(daysAgo.toLong()).atTime(hour, 0).toInstant(zone).toEpochMilli()
    private fun buy(note: String, amount: Long, daysAgo: Int, hour: Int = 9, category: Category? = null) =
        Entry(Kind.EXPENSE, amount, 1, category = category, note = note, at = at(daysAgo, hour))

    private val bus = (1..10).map { buy("bus", 300, it, 8, Category.TRANSPORT) }

    @Test fun dailyThingsThatWereForgotten() {
        assertEquals(listOf(Habits.Missed(Entry(Kind.EXPENSE, 300, 1, category = Category.TRANSPORT, note = "bus"), 0)), Habits.missed(bus, at(0, 13), zone))
        assertEquals(emptyList<Any>(), Habits.missed(bus + buy("Bus", 300, 0), at(0, 13), zone)) // written down
        assertEquals(emptyList<Any>(), Habits.missed(bus, at(0, 13), zone, setOf("bus@2027-01-15"))) // turned down
        assertEquals(1, Habits.missed(bus.drop(1), at(0, 9), zone).single().daysAgo) // in the morning it is about yesterday
        assertEquals(emptyList<Any>(), Habits.missed(bus.take(2), at(0, 13), zone)) // twice is no habit
        assertEquals(emptyList<Any>(), Habits.missed((1..10).map { buy("dinner", 900, it, 20) }, at(0, 13), zone)) // too early to ask
    }

    @Test fun weeklyThings() {
        val fridays = listOf(7, 14, 21).map { buy("cinema", 1_000, it, 12) } + (1..21).map { buy("tea", 100, it, 7) }
        assertEquals("cinema", Habits.missed(fridays + buy("tea", 100, 0, 7), at(0, 18), zone).single().entry.note)
        assertEquals(emptyList<Any>(), Habits.missed(fridays + buy("tea", 100, 0, 7), at(1, 18), zone).filter { it.entry.note == "cinema" })
    }

    @Test fun pricesAndSuggestions() {
        val all = bus + listOf(buy("Coffee", 450, 3), buy("coffee", 450, 2), buy("coffee", 500, 1), buy("cola", 200, 1))
        assertEquals(450L, Habits.prices(all).getValue("coffee").amount)
        assertEquals(null, Habits.prices(all)["cola"])
        assertEquals(listOf("coffee", "cola"), Habits.startingWith("co", all).map { it.note })
        assertEquals(emptyList<Any>(), Habits.startingWith("coffee 5", all))
        assertEquals(emptyList<Any>(), Habits.startingWith("c", all))
    }

    @Test fun somethingWorthKnowing() {
        val money = Money("USD", java.util.Locale.US)
        fun coffee(at: Long, amount: Long = 450) = Entry(Kind.EXPENSE, amount, 1, category = Category.FOOD, note = "coffee", at = at)
        val three = listOf(coffee(5), coffee(10), coffee(20), coffee(30, 500))
        assertEquals("3rd coffee this week, \$14 so far", Habits.aside(three[3], three, emptyList(), emptyList(), money, monday = 8))
        assertEquals(null, Habits.aside(three[1], three.take(2), emptyList(), emptyList(), money, 8))
        val back = Entry(Kind.REPAY, 2_000, 1, person = "Sam")
        assertEquals("You and Sam are all square", Habits.aside(back, listOf(back), emptyList(), emptyList(), money, 0))
        assertEquals(null, Habits.aside(back, listOf(back), listOf("Sam" to 500L), emptyList(), money, 0))
        assertEquals("Bought 4 times, usually \$4.50. This one was more", Habits.about(coffee(1, 900), three, money))
        assertEquals(null, Habits.about(coffee(1), three.take(1), money))
    }

    @Test fun howLongItLasts() {
        assertEquals(100, Habits.daysLeft((0..9).map { buy("x", 100, it) }, 10_000, today, zone))
        assertNull(Habits.daysLeft(bus.take(3), 10_000, today, zone))
        assertNull(Habits.daysLeft(bus, 0, today, zone))
    }

    @Test fun lastCounted() {
        val start = Entry(Kind.OPENING, 9_000, 1, at = at(12))
        assertEquals(12, Habits.daysSinceCount(bus + start, 1, at(0)))
        assertNull(Habits.daysSinceCount(listOf(start), 1, at(0)))
        assertEquals(2, Habits.daysSinceCount(bus + start + Entry(Kind.CORRECTION, -5, 1, at = at(2, 9)), 1, at(0)))
    }

    // ---- bills ----

    private val rent = Bill("Rent", 50_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2026, 12, 31), 31)

    @Test fun billsComeDue() {
        val (due, after) = Bills.settle(listOf(rent.copy(next = LocalDate.of(2026, 11, 30))), LocalDate.of(2027, 3, 1))
        assertEquals(listOf("2026-11-30", "2026-12-31", "2027-01-31", "2027-02-28"), due.map { it.second.toString() })
        assertEquals("2027-03-31", after.single().next.toString())
        assertEquals("2028-02-29", Bill("x", 1, 1, null, Every.YEAR, LocalDate.of(2027, 2, 28), 29).following.toString())
        assertEquals(emptyList<Any>(), Bills.settle(listOf(rent), LocalDate.of(2026, 12, 30)).first)
    }

    @Test fun payingABillYourself() {
        val e = Entry(Kind.EXPENSE, 52_000, 2, note = "rent")
        assertEquals(rent, Bills.paidBy(e, listOf(rent), LocalDate.of(2026, 12, 28)))
        assertNull(Bills.paidBy(e, listOf(rent), LocalDate.of(2026, 12, 10)))
        assertNull(Bills.paidBy(e.copy(note = "tea"), listOf(rent), LocalDate.of(2026, 12, 31)))
    }

    @Test fun billsNobodyMentioned() {
        val netflix = listOf(5, 36, 66).map { buy("netflix", 1_500, it, category = Category.BILLS) }
        val found = Bills.spot(netflix + bus, emptyList(), emptySet(), today, zone)!!
        assertEquals("Netflix" to "2027-02-10", found.name to found.next.toString())
        assertNull(Bills.spot(netflix, listOf(found), emptySet(), today, zone))
        assertNull(Bills.spot(netflix, emptyList(), setOf("netflix"), today, zone))
        assertNull(Bills.spot(netflix.take(2) + bus, emptyList(), emptySet(), today, zone))
    }

    // ---- loans that never come back, and borrowing ----

    @Test fun givingUpOnALoan() {
        val all = listOf(
            Entry(Kind.OPENING, 100_000, 1, at = at(13)), Entry(Kind.OLD_LOAN, 5_000, 1, person = "Sam", at = at(13)),
            Entry(Kind.LEND, 8_000, 1, category = Category.FOOD, person = "Sam", at = at(5)), Entry(Kind.REPAY, 6_000, 1, person = "sam", at = at(4)),
        )
        val end = Ledger.giveUp(all, "sam")!!
        assertEquals(Entry(Kind.GIVE_UP, 7_000, 1, fee = 7_000, category = Category.FOOD, person = "Sam"), end)
        val s = Ledger.summarize(all + end.copy(at = at(0)), today, zone)
        assertEquals(emptyList<Any>(), s.owed)
        assertEquals(98_000L, s.total)
        assertEquals(7_000L, s.monthSpending)
        assertEquals(listOf(Category.FOOD to 7_000L), s.monthByCategory)
        assertEquals(s.monthChange, s.monthIncome - s.monthSpending + s.monthLoanChange)
        assertNull(Ledger.giveUp(all + end.copy(at = at(0)), "Sam"))
        assertEquals(0L, Ledger.giveUp(all.take(2), "Sam")!!.spending) // an old loan was never in the total
    }

    @Test fun borrowingIsNotIncome() {
        val s = Ledger.summarize(
            listOf(Entry(Kind.BORROW, 5_000, 1, person = "Maya", at = at(3)), Entry(Kind.PAY_BACK, 2_000, 1, person = "maya", at = at(1))), today, zone,
        )
        assertEquals(listOf("Maya" to 3_000L), s.owes)
        assertEquals(listOf(3_000L, 0L, 0L, 3_000L), listOf(s.total, s.monthIncome, s.monthSpending, s.monthLoanChange))
    }

    // ---- questions ----

    private fun ask(text: String): String? {
        val all = listOf(
            buy("coffee", 500, 0, category = Category.FOOD), buy("Coffee", 400, 7, category = Category.FOOD), buy("coffee", 300, 20, category = Category.FOOD),
            buy("bus", 200, 1, category = Category.TRANSPORT), Entry(Kind.INCOME, 90_000, 2, note = "salary", at = at(2)),
            Entry(Kind.LEND, 5_000, 1, person = "Sam", at = at(3)), Entry(Kind.HELD_IN, 7_000, 9, at = at(3)),
        )
        val book = Book(Money("USD", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK)), listOf(Account(9, "Prize money", AccountType.HELD)))
        return Ask(book, all, Ledger.summarize(all, today, zone), today, zone).answer(text)
    }

    /** December 2026, seen from the test's own day; 900 came in, 14 and 50 went out. */
    @Test fun canIAfford() {
        val money = Money("USD", Locale.US)
        val places = listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS))
        val all = listOf(Entry(Kind.INCOME, 50_000, 2, at = at(1)), Entry(Kind.INCOME, 90_000, 3, at = at(1)))
        val day = LocalDate.of(2026, 12, 22)
        fun ask(text: String) = Ask(Book(money, places), all, Ledger.summarize(all, day, zone), day, zone, listOf(Bill("Rent", 30_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2026, 12, 28)))).answer(text)
        assertEquals("Yes, with $150 left after your bills for 10 days, about $15 a day", ask("can i afford 50?"))
        assertEquals("Not without your savings: it's $50 more than you have after your bills", ask("can I buy shoes for 250"))
        assertEquals("You have $200 left after your bills for 10 days, about $20 a day", ask("how much can i spend"))
        assertNull(ask("spend 50 on shoes"))
    }

    @Test fun questions() {
        assertEquals("$9 on food this month, twice", ask("how much on food?"))
        assertEquals("$5 on coffee today, once", ask("How much did I spend on coffee today"))
        assertEquals("$4 on coffee last week, once", ask("coffee last week?"))
        assertEquals("$3 on coffee in December, once", ask("how much on coffee in december"))
        assertEquals("$12 on coffee in the last 30 days, 3 times", ask("coffee last 30 days?"))
        assertEquals("You spent $11 this month, 3 times", ask("how much did i spend this month?"))
        assertEquals("You spent $2 yesterday, once", ask("how much yesterday?"))
        assertEquals("Sam owes you $50", ask("how much does sam owe me?"))
        assertEquals("You gave Sam $50 this month, once", ask("how much did i give sam?"))
        assertEquals("$900 came in this month", ask("how much did i earn?"))
        assertEquals("$900 in Bank", ask("how much do i have in bank?"))
        assertEquals("$70 left in Prize money", ask("prize money?"))
        assertEquals("I can't find anything called unicorns this month", ask("how much on unicorns?"))
        assertNull(ask("coffee 5"))
        assertNull(ask("lunch"))
    }

    /** Settled in March and lent again in May: it is since May. */
    @Test fun sinceWhenSomeoneOwes() {
        fun e(kind: Kind, amount: Long, at: Long) = Entry(kind, amount, 1, person = "Sam", at = at)
        assertEquals(50L, Habits.since(listOf(e(Kind.LEND, 100, 10), e(Kind.REPAY, 100, 30), e(Kind.LEND, 40, 50), e(Kind.REPAY, 10, 60))))
        org.junit.Assert.assertNull(Habits.since(listOf(e(Kind.LEND, 100, 10), e(Kind.REPAY, 100, 30))))
        assertEquals(5L, Habits.since(listOf(e(Kind.BORROW, 100, 5), e(Kind.PAY_BACK, 60, 30))))
    }

    @Test fun knowsHowSoonSomeonePaysBack() {
        fun e(kind: Kind, amount: Long, day: Int) = Entry(kind, amount, 1, person = "Sam", at = day * 24L * 60 * 60 * 1000)
        val once = listOf(e(Kind.LEND, 500, 1), e(Kind.REPAY, 500, 6))
        assertEquals(null, Habits.paysBackIn(once))
        assertEquals(5, Habits.paysBackIn(once + listOf(e(Kind.LEND, 300, 10), e(Kind.REPAY, 100, 11), e(Kind.REPAY, 200, 13), e(Kind.LEND, 900, 20))))
    }
}
