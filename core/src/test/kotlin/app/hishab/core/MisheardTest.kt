package app.hishab.core

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a real phone wrote down when these were said to it, and what has to come out. */
class MisheardTest {
    private val book = Book(Money("CAPS", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS), Account(4, "bKash", AccountType.WALLET)))
    private val people = listOf("Sam", "Leo", "Maya")
    private val own = listOf("Cash", "Bank", "Savings", "bKash") + people

    private fun parser(history: List<Entry> = emptyList()) =
        Parser(book, listOf("Sam", "Leo", "Maya"), creditors = setOf("leo"), debtors = setOf("sam"), prices = Habits.prices(history), payer = Payer(book, history))

    private fun say(text: String, history: List<Entry> = emptyList()): Talk.Heard =
        Talk(parser(history), book, today = LocalDate.of(2027, 1, 15)).hear(Misheard.mend(text, own, people) ?: text, spoken = true)

    private fun brief(h: Talk.Heard): String = when (h) {
        is Talk.Heard.Save -> h.result.entries.joinToString(" + ") { e -> listOfNotNull(e.kind.name.lowercase(), book.money.plain(e.amount), e.category?.label, book.name(e.account), e.toAccount?.let { "to " + book.name(it) }, e.person, h.result.every?.label).joinToString(" ") }
        is Talk.Heard.Asks -> "? " + h.ask.options.joinToString(" / ") { it.label }.replace("\u00A0", " ")
        is Talk.Heard.Rule -> "always ${h.label} ${book.name(h.account)}"
        is Talk.Heard.Count -> h.places.joinToString { (a, m) -> "${book.name(a)} is ${book.money.plain(m)}" }
        else -> h.toString()
    }

    @Test fun whatThePhoneHeard() {
        val wrong = """
            Bought a soda can for five > expense 5 Food Cash
            Coffee 450 > ? 4.50 caps / 450 caps
            Spent 12 on lunch with my card > expense 12 Food Bank
            Lent Sam 20 > lend 20 Cash Sam
            Sam paid me back 10 > repay 10 Cash Sam
            Took a taxi home for 15 > expense 15 Transportation Cash
            Rosaries 43 from the bank > expense 43 Food Bank
            Pay the electricity bill 85 > expense 85 Bills Cash
            Netflix 1599 every month > ? 15.99 caps / 1,599 caps
            Bordered food for 22 and paid with cash > expense 22 Food Cash
            Move 200 from bank to savings > transfer 200 Bank to Savings
            Withdrew 100 from the bank > transfer 100 Bank to Cash
            I borrowed 30 from Leo > borrow 30 Cash Leo
            Paid Leo back 30 > pay_back 30 Cash Leo
            Bus 2 and coffee four > expense 2 Transportation Cash + expense 4 Food Cash
            Bot medicine for 18 > expense 18 Health Cash
            Haircut 25 plus 5 tip > expense 30 Health Cash
            Gave my brother 40 > expense 40 Giving Cash Brother
            Uber 1850 from the bank > ? 18.50 caps / 1,850 caps
            Movie tickets for $24 > expense 24 Fun Cash
            My cash is 210 > Cash is 210
            Snacks 375 > ? 3.75 caps / 375 caps
            Page rent 600 > expense 600 Bills Cash
            Always paid taxis with cash > always taxis Cash
            Parking six dollars this morning > expense 6 Transportation Cash
            Bought two shirts for 45 each > expense 90 Shopping Cash
            Phone Bill 30 > expense 30 Bills Cash
            Donated 20 to charity > expense 20 Giving Cash
            Jim membership 40 a month > expense 40 Health Cash month
            coffee for > expense 4 Food Cash
            lunch ate > expense 8 Food Cash
            I just bought a coffee for three dollars in a sandwich for seven > expense 3 Food Cash + expense 7 Food Cash
            I spend like 20 bucks on a taxi > expense 20 Transportation Cash
            Took out 60 from the ATM > transfer 60 Bank to Cash
            My boss paid me 500 > income 500 Cash
            Dad sent me 200 to the bank > income 200 Bank
            Put 50 into savings > transfer 50 Bank to Savings
            Bobbred milk and eggs for 11 > expense 11 Food Cash
            I paid 90 for the internet from my bank account > expense 90 Bills Bank
            Got 300 for tutoring 100 in cash and the rest in the bank > income 100 Cash + income 200 Bank
            Maya owes me 15 for pizza > lend 15 Cash Maya
            Iolio 12 > old_debt 12 Cash Leo
            Leo paved for my lunch $12 > borrow 12 Cash Leo + expense 12 Food Cash
            Gave the driver a three dollar tip > expense 3 Transportation Cash
            The plumber charged me 75 > expense 75 Bills Cash
            Dentist 120 with my card > expense 120 Health Bank
            Buy a jacket for 65 and shoes for 80 > expense 65 Shopping Cash + expense 80 Shopping Cash
            Spotify 10 a month from the bank > expense 10 Bills Bank month
            Lost 10 dollars > expense 10 Cash
            Found five dollars on the street > income 5 Cash
            I have 180 in cash > Cash is 180
            Toped up my phone with 10 > expense 10 Bills Cash
            Boss fair 250 > ? 2.50 caps / 250 caps
            Lunch was eight but I gave 10 > expense 10 Food Cash
            Tuition 2000 from the bank > expense 2,000 Bills Bank
            Renters do paid 700 > expense 700 Bills Cash
            Bot batteries in a charger for 22 > expense 22 Shopping Cash
            Sun gave back 15 of the 20 > repay 15 Cash Sam
            Two coffees 4 each > expense 8 Food Cash
            Flowers for Mom 30 > expense 30 Giving Cash
            The movie was 14 in popcorn 6 > expense 14 Fun Cash + expense 6 Food Cash
        """.trimIndent().lines().mapNotNull { line ->
            val (said, want) = line.split(" > ")
            brief(say(said)).takeIf { it != want }?.let { "$said\n   want $want\n   got  $it" }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun whatItUsuallyCostsSettlesIt() {
        val day = 86_400_000L
        val history = List(3) { Entry(Kind.EXPENSE, 450, 1, category = Category.FOOD, note = "coffee", at = it * day + 1) } + List(3) { Entry(Kind.EXPENSE, 21_000, 2, category = Category.FOOD, note = "groceries", at = it * day + 2) }
        assertEquals("expense 4.75 Food Cash", brief(say("Coffee 475", history)))
        assertEquals("expense 225 Food Bank", brief(say("Groceries 225", history)))
        assertEquals("expense 1.50 Transportation Cash + expense 4.50 Food Cash", brief(say("bus 1.50 and coffee 450", history)))
    }

    @Test fun ordinaryWordsAreLeftAlone() {
        for (fine in listOf("Bought a page turner for 12", "Bread 3", "Got paid 80 for babysitting", "Dinner was 90 and we split it three ways", "Lent Maya 30", "Birthday present for Maya 30", "Bus to work 2", "Sold my old phone for 150", "Paint 14", "Order 66 comic 5", "Move out party 50"))
            assertNull(fine, Misheard.mend(fine, own, people))
    }

    @Test fun typingIsTakenAsItIs() {
        val h = Talk(parser(), book).hear("coffee 450")
        assertEquals("expense 450 Food Cash", brief(h))
    }
}
