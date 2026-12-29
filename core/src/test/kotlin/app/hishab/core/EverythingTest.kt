package app.hishab.core

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Throws random months of life at the books. Whatever happens, they have to add up. */
class EverythingTest {
    private val zone = ZoneId.of("Asia/Dhaka")
    private val today = LocalDate.of(2027, 1, 20)
    private val people = listOf("Sam", "Maya", "leo", "Friends")
    private val accounts = listOf(
        Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS), Account(4, "PayPal", AccountType.WALLET),
    )
    private val book = Book(Money("USD", Locale.US), accounts, listOf(Account(9, "Prize money", AccountType.HELD), Account(10, "Trip", AccountType.HELD)))

    private fun Random.entry(before: List<Entry>, at: Long): Entry {
        val amount = nextLong(1, 50_000)
        val account = nextLong(1, 5)
        val who = people[nextInt(people.size)]
        val e = when (val kind = Kind.entries[nextInt(Kind.entries.size)]) {
            Kind.EXPENSE -> Entry(kind, amount, account, category = Category.entries.random(this), note = "x").let {
                if (nextInt(4) == 0) it.copy(paidBack = nextLong(0, amount + 1), paidBackAccount = nextLong(1, 5)) else it
            }
            Kind.TRANSFER -> Entry(kind, amount, account, toAccount = account % 4 + 1, fee = nextLong(0, 100))
            Kind.LEND, Kind.OLD_LOAN, Kind.REPAY, Kind.BORROW, Kind.PAY_BACK -> Entry(kind, amount, account, person = who)
            Kind.GIVE_UP -> Ledger.giveUp(before, who) ?: Entry(Kind.INCOME, amount, account)
            Kind.HELD_IN, Kind.HELD_OUT -> Entry(kind, amount, 9, toAccount = account.takeIf { nextBoolean() })
            Kind.HELD_MOVE -> Entry(kind, amount, 9, toAccount = 10)
            Kind.CORRECTION -> Ledger.correction(account, 0, if (nextBoolean()) amount else -amount)!!
            else -> Entry(kind, amount, account)
        }
        return e.copy(at = at, id = before.size + 1L)
    }

    @Test fun theBooksAlwaysAddUp() {
        for (seed in 1..400) {
            val r = Random(seed)
            val start = today.minusDays(100).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
            val entries = mutableListOf<Entry>()
            repeat(r.nextInt(1, 120)) { entries += r.entry(entries, start + (it + 1L) * 100 * 24 * 60 * 60 * 1000 / 121) }
            val s = Ledger.summarize(entries.shuffled(r), today, zone)
            val name = "seed $seed"
            assertEquals(name, s.accounts.values.sum(), s.total)
            assertEquals(name, entries.sumOf { it.totalChange }, s.total)
            assertEquals(name, s.total, s.history.last())
            assertEquals(name, s.monthSpending, s.daily.sum())
            assertEquals(name, s.monthSpending, s.monthByCategory.sumOf { it.second })
            assertEquals(name, s.todaySpending, s.daily.last())
            assertEquals(name, entries.sumOf { it.heldChange }, s.held.values.sum())
            assertTrue(name, (s.owed + s.owes).all { it.second > 0 })
            assertEquals(name, s.owed.size, s.owed.map { it.first.lowercase() }.distinct().size)
            // Everything the month did to the total is income, spending or loans.
            // The page that looks back has to say the same as the home screen.
            Months.view(entries.shuffled(r), today, zone).last().let { m ->
                assertEquals(name, listOf(s.monthSpending, s.monthIncome, s.monthByCategory.toMap(), s.daily), listOf(m.spent, m.income, m.kinds.toMap(), m.daily))
            }
            if (s.monthChange != s.monthIncome - s.monthSpending + s.monthLoanChange) for (n in 1..entries.size) { val q = Ledger.summarize(entries.take(n), today, zone); if (q.monthChange != q.monthIncome - q.monthSpending + q.monthLoanChange) throw AssertionError("$name after " + entries[n - 1].toString().take(150) + " change ${q.monthChange} in ${q.monthIncome} out ${q.monthSpending} loans ${q.monthLoanChange}") }
            assertEquals(name, s.monthChange, s.monthIncome - s.monthSpending + s.monthLoanChange)
            // Every screen and question has to cope with it as well.
            val ask = Ask(book, entries, s, today, zone)
            for (q in listOf("how much on food?", "who owes me?", "how much do i have?", "how long will it last?", "biggest this month?")) ask.answer(q)
            Habits.missed(entries, start, zone, emptySet())
            entries.forEach { assertTrue(it.describe(book).isNotBlank()) }
        }
    }

    @Test fun nothingTypedCanBreakIt() {
        val words = listOf(
            "coffee", "5", "0", "12.50", "1,200", "split", "3", "with", "sam", "and", "maya", "lent", "owe", "owes", "borrowed", "from", "paypal", "cash", "bank", "+", "-", ",", ".", "=", "?", "yesterday",
            "monday", "monthly", "every", "week", "got", "back", "for", "prize", "money", "atm", "to", "$", "€", "%", "99999999999999999999", "how much", "friends", "sent", "\"", "💸", "five", "hundred", "a", "''", "/", "2x", "bal", "fee",
        )
        val parser = Parser(book, listOf("Sam", "Maya"), prices = mapOf("coffee" to Entry(Kind.EXPENSE, 500, 1, note = "coffee")))
        val r = Random(7)
        repeat(20_000) {
            val text = List(r.nextInt(1, 9)) { words.random(r) }.joinToString(if (r.nextInt(5) == 0) "" else " ")
            val result = runCatching { parser.parse(text, today.dayOfWeek) }.getOrElse { e -> throw AssertionError("\"$text\"", e) }
            if (result is ParseResult.Ok) for (e in result.entries) {
                assertTrue("\"$text\" gave $e", e.amount > 0 && e.fee >= 0 && e.paidBack in 0..Long.MAX_VALUE / 4 && e.amount < Long.MAX_VALUE / 4)
                assertTrue("\"$text\" gave $e", e.account in 1..4 || e.account == 9L)
            }
            runCatching { MessageReader(book, parser).takeIf { _ -> r.nextInt(50) == 0 }?.read(text) }.getOrElse { e -> throw AssertionError("\"$text\"", e) }
        }
    }
}
