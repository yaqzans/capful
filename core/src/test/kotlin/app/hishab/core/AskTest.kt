package app.hishab.core

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Questions, asked the way people ask them, about a life that can be worked out by hand. */
class AskTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 23) // a Wednesday
    private fun at(month: Int, day: Int, hour: Int = 12) = LocalDate.of(2026, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun buy(m: Int, d: Int, n: Number, kind: Category, what: String, from: Long = 1) = Entry(Kind.EXPENSE, (n.toDouble() * 100).toLong(), from, category = kind, note = what, at = at(m, d))
    private val all = listOf(
        Entry(Kind.OPENING, 100_000, 2, at = at(10, 20)), Entry(Kind.OPENING, 20_000, 1, at = at(10, 20)), Entry(Kind.OPENING, 50_000, 3, at = at(10, 20)),
        buy(11, 1, 600, Category.BILLS, "rent", 2), buy(12, 1, 600, Category.BILLS, "rent", 2), buy(11, 5, 12, Category.BILLS, "Netflix", 2), buy(12, 5, 15, Category.BILLS, "Netflix", 2),
        buy(11, 10, 4, Category.FOOD, "coffee"), buy(12, 2, 4, Category.FOOD, "coffee"), buy(12, 15, 5, Category.FOOD, "coffee"), buy(12, 22, 4, Category.FOOD, "coffee"), buy(12, 23, 5, Category.FOOD, "coffee"),
        buy(12, 21, 11, Category.FOOD, "lunch"), buy(12, 23, 12, Category.FOOD, "lunch"), buy(11, 14, 50, Category.FOOD, "groceries", 2), buy(12, 19, 62, Category.FOOD, "groceries", 2),
        buy(12, 12, 90, Category.SHOPPING, "sneakers", 2), buy(12, 22, 14, Category.TRANSPORT, "taxi"), buy(11, 28, 25, Category.HEALTH, "haircut"),
        Entry(Kind.INCOME, 190_000, 2, note = "salary", at = at(11, 28)), Entry(Kind.INCOME, 190_000, 2, note = "salary", at = at(12, 20)), Entry(Kind.INCOME, 4_000, 1, note = "tips", at = at(12, 18)),
        Entry(Kind.TRANSFER, 20_000, 2, toAccount = 3, at = at(12, 21)),
        Entry(Kind.LEND, 5_000, 1, person = "Sam", at = at(12, 10)), Entry(Kind.REPAY, 2_000, 1, person = "Sam", at = at(12, 17)), Entry(Kind.BORROW, 6_000, 1, person = "Leo", at = at(12, 8)),
        Entry(Kind.PAY_BACK, 1_000, 1, person = "Leo", at = at(12, 16)), Entry(Kind.EXPENSE, 3_000, 1, category = Category.GIVING, person = "Mom", at = at(12, 6)),
    )
    private val bills = listOf(Bill("Rent", 60_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 1, 1)), Bill("Netflix", 1_500, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 1, 5)))
    private val book = Book(Money("USD", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS)))
    private val ask = Ask(book, all, Ledger.summarize(all, today, zone), today, zone, bills)

    @Test fun everyWayOfAsking() {
        val wrong = mutableListOf<String>()
        QUESTIONS.trim().lines().filter { it.isNotBlank() }.forEach { l ->
            val (q, a) = l.trim().split(" => "); val got = ask.answer(q)
            if (got != a) wrong += "$q\n      want $a\n      got  $got"
        }
        assertTrue("${wrong.size} wrong\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** What is something to write down is never taken for a question. */
    @Test fun notAQuestion() {
        for (t in listOf("coffee 5", "lunch", "lent sam 20", "sam owes me 30", "i owe leo 20", "gave mom 50", "got paid 1900", "what a day, lunch 12", "is it ok to write bus 2", "last week i bought shoes for 40", "yesterday taxi 12", "when i got home i ordered pizza 18",
            "did the shopping 45", "how annoying, parking fine 60", "paid the rent", "balance 300", "who knew parking could cost 25", "where i parked they charged me 9"))
            assertNull(t, ask.answer(t))
    }

    private companion object {
        const val QUESTIONS = """
            who do i owe? => You owe Leo $50
            How much do I owe? => You owe Leo $50
            how much do i owe leo => You owe Leo $50
            who owes me money => Sam owes you $30
            does sam owe me anything? => Sam owes you $30
            do i owe sam anything? => Sam owes you $30
            how much does Leo owe me? => You owe Leo $50
            when is rent due => Rent, $600, is due on 1 January 2027, in 9 days
            when's the rent due? => Rent, $600, is due on 1 January 2027, in 9 days
            what bills are coming up? => Next: Rent $600 on 1 January 2027 and Netflix $15 on 5 January 2027
            next bill? => Next: Rent $600 on 1 January 2027 and Netflix $15 on 5 January 2027
            when did i last pay rent? => Rent, $600, on 1 December, 22 days ago
            when was my last haircut => Haircut, $25, on 28 November, 25 days ago
            when did i last get a haircut? => Haircut, $25, on 28 November, 25 days ago
            last time i bought groceries? => Groceries, $62, on Saturday, 4 days ago
            when did i buy the sneakers? => Sneakers, $90, on 12 December, 11 days ago
            when did i last get paid? => Salary, $1,900, on Sunday, 3 days ago
            when did i last take a taxi => Taxi, $14, yesterday
            what was my biggest expense this month => Rent, $600, on 1 December, 22 days ago
            biggest purchase last month? => Rent, $600, on 1 November, 52 days ago
            most expensive thing this week? => Taxi, $14, yesterday
            cheapest coffee? => Coffee, $4, yesterday
            what do i spend the most on? => Mostly bills $615, food $103 and shopping $90 this month
            where does my money go => Mostly bills $615, food $103 and shopping $90 this month
            where did all my money go last month? => Mostly bills $612, food $54 and health $25 last month
            how many times did i have coffee this month? => 4 times this month, $18 in all
            how often do i buy coffee => 4 times this month, $18 in all
            how many coffees this week? => Twice this week, $9 in all
            how many taxis last month => Not once last month
            what did i buy yesterday? => Taxi $14 and coffee $4. $18 in all yesterday
            what did i spend money on today => Lunch $12 and coffee $5. $17 in all today
            show me this week => Taxi $14, lunch $12, lunch $11, coffee $5 and 1 more. $46 in all this week
            list my coffees in november => Coffee $4. $4 in all in November
            did i pay the rent? => Yes, $600 on 1 December, 22 days ago
            did i pay rent this week? => Not this week. The last time was on 1 December, 22 days ago
            have i paid netflix => Yes, $15 on 5 December, 18 days ago
            did i buy milk => No, there is nothing about milk yet
            did sam pay me back? => Sam paid back $20, the last time on Thursday, 6 days ago. $30 is still open
            how much did sam pay back => Sam paid back $20, the last time on Thursday, 6 days ago. $30 is still open
            did i pay leo back? => You paid Leo back $10, the last time on 16 December, 7 days ago. You still owe $50
            how much did i lend sam? => You lent Sam $50 this month, once
            how much have i given mom => You gave Mom $30 this month, once
            how much is in the bank? => $3,171 in Bank
            how much do i have in my savings => $700 in Savings
            how much cash do i have? => $146 in Cash
            what's my balance => You have $4,017
            how much money do i have left? => You have $4,017
            total? => You have $4,017
            where is my money? => $3,171 in Bank, $700 in Savings and $146 in Cash
            how much did i have on december 1? => You had $2,309 on 1 December, at the end of the day
            how much did i save this month? => You put $200 into savings this month. $1,940 came in and $852 went out, so $1,088 was kept
            how much did i save last month => $1,900 came in and $691 went out last month, so $1,209 was kept
            how much did i earn last month? => $1,900 came in last month
            how much did i make in tips => $40 came in this month
            how much came in this month? => $1,940 came in this month
            am i spending more than last month? => $186 more than by this time last month: $852 now, $666 then
            did i spend more on food than last month? => $49 more on food than by this time last month: $103 now, $54 then
            am i spending too much => $186 more than by this time last month: $852 now, $666 then
            how much do i usually spend on coffee? => About $4.40 each time for coffee, 5 times
            whats my average coffee => About $4.40 each time for coffee, 5 times
            how much do i spend a day => About $29 a day, over the last 30 days
            how much do i spend per month on groceries => About $84 a month on groceries
            how much on food and transport this month? => $117 on food and transportation this month, 8 times
            how much did i spend on monday? => You spent $11 on Monday, once
            how much since monday => You spent $46 since Monday, 5 times
            how much did i spend last weekend? => You spent $62 last weekend, once
            how much on coffee in the last 2 weeks => $14 on coffee in the last 2 weeks, 3 times
            how much did i spend in november? => You spent $691 in November, 5 times
            how much on cofee this mnth? => $18 on coffee this month, 4 times
            how much did i spend on groceris last month => $50 on groceries last month, once
            hey how much did i spend today => You spent $17 today, twice
            tell me how much i spent on food => $103 on food this month, 7 times
            how much from the bank this month? => $767 from Bank this month, 4 times
            how much is netflix? => $15 on netflix this month, once
            how much was the taxi yesterday? => $14 on taxi yesterday, once
            can i afford 100? => Yes, with $3,217 left for 9 days, about $357 a day
            how much can i spend today? => You have $3,317 left for 9 days, about $368 a day
        """
    }
}
