package app.hishab.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The day is what matters most to the owner. The hour doesn't. */
class WhichDayTest {
    private val today = LocalDate.parse("2026-12-30") // A Wednesday.
    private val book = Book(Money("CAPS"), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS), Account(4, "bKash", AccountType.WALLET)))
    private val parser = Parser(book, listOf("Sam", "Leo"))

    /** The amounts and how many days ago each was, however it was said. */
    private fun days(text: String): String = when (val h = runCatching { Telling(parser, book, today).hear(text)?.let(Talk.Heard::Day) ?: Talk(parser, book, today = today).hear(text) }.getOrNull()) {
        is Talk.Heard.Save -> h.result.entries.joinToString { "${it.amount / 100}@${h.result.daysAgo}" }
        is Talk.Heard.Day -> h.told.items.joinToString { "${it.entry.amount / 100}@${it.daysAgo}" }
        else -> "$h"
    }

    @Test fun everyWayOfSayingADay() {
        val wrong = """
            yesterday i spent 40 on groceries => 40@1
            i spent 40 on groceries yesterday => 40@1
            Yesterday: groceries 40 => 40@1
            groceries yesterday 40 => 40@1
            spent 40 yesterday on groceries => 40@1
            yesterday's lunch was 12 => 12@1
            paid yesterday's electricity bill 60 => 60@1
            yday taxi 9 => 9@1
            yesterday morning coffee 4 => 4@1
            last night pizza 18 => 18@1
            pizza last night 18 => 18@1
            the day before yesterday shoes 50 => 50@2
            shoes 50 day before yesterday => 50@2
            2 days ago haircut 15 => 15@2
            haircut 15 two days ago => 15@2
            three days ago i lent sam 20 => 20@3
            a week ago dentist 80 => 80@7
            on monday bus 3 => 3@2
            bus 3 on monday => 3@2
            monday bus 3 => 3@2
            last monday bus 3 => 3@2
            last friday dinner 30 => 30@5
            friday night drinks 25 => 25@5
            sunday lunch 14 => 14@3
            this past saturday cinema 11 => 11@4
            on the 24th gifts 90 => 90@6
            gifts 90 on dec 24 => 90@6
            24 december gifts 90 => 90@6
            christmas day dinner 60 => 60@5
            got my salary 3000 yesterday in the bank => 3000@1
            sam paid me back 20 yesterday => 20@1
            leo lent me 50 on sunday => 50@3
            moved 100 to savings yesterday => 100@1
            took out 200 from the atm yesterday => 200@1
            this morning coffee 4 => 4@0
            today lunch 9 => 9@0
            earlier today bread 2 => 2@0
            yesterday i spent 12 on lunch and 30 on a shirt => 12@1, 30@1
            yesterday lunch 12, shirt 30, bus 2 => 12@1, 30@1, 2@1
            yesterday i bought milk 3. today bread 2 => 3@1, 2@0
            today bread 2. yesterday i bought milk 3 => 2@0, 3@1
            bread 2 today and milk 3 yesterday => 2@0, 3@1
            yesterday taxi 9 and today bus 2 => 9@1, 2@0
            on monday i paid rent 500, yesterday internet 30, and today coffee 4 => 500@2, 30@1, 4@0
            Forgot to add: yesterday petrol 40 => 40@1
            forgot to write down yesterday's groceries, 40 => 40@1
            i forgot, yesterday i also paid 15 for a haircut => 15@1
            oh and yesterday i paid leo back 25 => 25@1
            yesterday was expensive. dinner 45, taxi 12 and then drinks 20 => 45@1, 12@1, 20@1
            i paid the rent 500 on monday and yesterday 30 for internet => 500@2, 30@1
            sam owes me 20 from yesterday => 20@1
            yesterday sam paid me back 15 and i bought dinner 22 => 15@1, 22@1
            yesterday i spent 20 on lunch then today i spent 5 on coffee and 3 on the bus => 20@1, 5@0, 3@0
        """.trimIndent().lines().mapNotNull { l -> val (said, want) = l.split(" => "); days(said).takeIf { it != want }?.let { "$said: wanted $want, got ${it.take(90)}" } }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** Said afterwards, it moves what was just written down. */
    @Test fun theDayAfterwards() {
        for ((said, ago) in listOf("that was yesterday" to 1, "it was yesterday" to 1, "no yesterday" to 1, "yesterday" to 1, "on monday" to 2, "that was on friday" to 5, "it was 2 days ago" to 2, "actually it was last night" to 1, "make it yesterday" to 1, "sorry, that was for yesterday" to 1, "wrong day, it was sunday" to 3)) {
            val lunch = Entry(Kind.EXPENSE, 900, 1, category = Category.FOOD, note = "lunch", id = 5)
            val h = Talk(parser, book, listOf(lunch), null, today, before = "lunch 9").hear(said)
            assertEquals(said, ago to 900L, (h as? Talk.Heard.Change)?.let { it.daysAgo to it.new.single().amount } ?: h)
        }
    }
}
