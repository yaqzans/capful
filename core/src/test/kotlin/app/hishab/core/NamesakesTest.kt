package app.hishab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Two people with one name, and money that was borrowed for something. */
class NamesakesTest {
    private fun e(who: String?, kind: Kind = Kind.BORROW) = Entry(kind, 500, 1, person = who)
    private fun look(who: String, people: List<String>, kind: Kind = Kind.BORROW, owed: List<String> = emptyList(), always: Map<String, String> = emptyMap()) = Namesakes.look(listOf(e(who, kind)), people, owed, owed) { always[it.lowercase()] }

    @Test fun whoItIs() {
        assertNull("somebody new", look("John", listOf("Sam"))); assertNull("there is one of those", look("Mom", listOf("Mom")))
        look("John", listOf("Sam", "John"))!!.let { assertEquals("John", it.now); assertEquals(false, it.settled) }
        look("John", listOf("John B", "John"))!!.let { assertEquals("the last one", "John B", it.now); assertEquals(listOf("John B", "John"), it.all) }
        assertNull("not every Joh is a John", look("Joh", listOf("John"))); assertEquals("John B", look("John B", listOf("John", "John B"))!!.now)
        look("john", listOf("John", "John B"), always = mapOf("john" to "John"))!!.let { assertEquals("John", it.now); assertEquals(true, it.always) }
        assertEquals("he is gone", false, look("John", listOf("John"), always = mapOf("john" to "John B"))!!.always)
        assertNull("who pays back is who owed", look("John", listOf("John"), Kind.REPAY)); look("John", listOf("John", "John B"), Kind.REPAY, owed = listOf("John B"))!!.let { assertEquals("John B", it.now); assertEquals(true, it.settled) }
        assertEquals("John C", Namesakes.next("John", listOf("John", "john b")))
    }

    @Test fun answers() {
        val s = Namesakes.Same("John", "John", listOf("John", "John B"))
        for (t in listOf("yes", "same john", "the same one", "this time", "Yes, this time")) assertEquals(t, Namesakes.Answer.SAME to "John", Namesakes.answer(t, s))
        for (t in listOf("always", "always this john", "always this one", "Always John")) assertEquals(t, Namesakes.Answer.ALWAYS to "John", Namesakes.answer(t, s))
        for (t in listOf("no", "another john", "it's a different john", "no, another one", "someone else", "new john")) assertEquals(t, Namesakes.Answer.OTHER to "John", Namesakes.answer(t, s))
        assertEquals(Namesakes.Answer.SAME to "John B", Namesakes.answer("john b", s)); assertEquals(Namesakes.Answer.ALWAYS to "John B", Namesakes.answer("always john b", s))
        for (t in listOf("coffee 5", "john 20", "no, 6", "undo", "", "lent john 40")) assertNull(t, Namesakes.answer(t, s))
        val done = s.copy(always = true, settled = true); assertNull("nothing was asked", Namesakes.answer("yes", done)); assertNull(Namesakes.answer("no", done)); assertEquals(Namesakes.Answer.OTHER, Namesakes.answer("another john", done)!!.first)
        assertEquals("took 50 from John for lunch", Namesakes.another("took 50 from another john for lunch", listOf("John"))); assertNull(Namesakes.another("another coffee 5", listOf("John")))
    }

    /** John is owed more, Jack less, and the total stays what it was. */
    @Test fun fromOneToAnother() {
        val book = Book(Money("USD", java.util.Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Savings", AccountType.SAVINGS)))
        val parser = Parser(book, listOf("Maya", "John B")); val telling = Telling(parser, book, java.time.LocalDate.of(2026, 12, 29))
        fun read(t: String) = telling.hear(t)?.items?.map { it.entry } ?: (parser.parse(t) as? ParseResult.Ok)?.entries.orEmpty()
        for (t in listOf("took 10 from john to pay jack", "borrowed 10 from John to pay Jack back", "Took 10 from John and paid Jack", "got 10 from john to give jack", "john lent me 10 to pay jack", "john gave me 10 to pay back jack", "john paid jack 10 for me",
            "John paid 10 to Jack for me", "paid jack 10 with money i borrowed from john", "paid jack 10, borrowed it from john", "paid jack 10 with john's money", "took 10 from john to pay jack what i owed him", "borrowed 10 from john to return jack's money"))
            assertEquals(t, listOf(Kind.BORROW to "John", Kind.PAY_BACK to "Jack"), read(t).map { it.kind to it.person }.also { assertEquals(t, listOf(1_000L, 1_000L), read(t).map { e -> e.amount }) })
        assertEquals(listOf("John B", "Maya"), read("took 5 from john b to pay maya").map { it.person })
        // Nobody is called Rent, and savings are nobody either.
        assertEquals(listOf(Kind.BORROW, Kind.EXPENSE), read("took 10 from john to pay rent").map { it.kind }); assertEquals(false, read("took 10 from savings to pay jack").any { it.kind == Kind.BORROW })
        for (t in listOf("took 10 from john to pay bill", "took 10 from john to pay netflix", "took 10 from john to pay for food")) assertEquals(t, listOf("John", null), read(t).map { it.person })
        val both = read("took 10 from john to pay jack")
        assertEquals(both, Namesakes.passedOn(both) { 5_000 }); assertEquals(0L, both.sumOf { it.totalChange })
        assertEquals("nothing was owed", listOf(Kind.BORROW, Kind.EXPENSE), Namesakes.passedOn(both) { 0 }.map { it.kind })
        for (t in listOf("took 10 from savings to pay jack", "took 10 from my savings and paid Jack")) read(t).let { all ->
            assertEquals(t, listOf(Kind.EXPENSE), all.map { it.kind }); assertEquals("he is owed that", listOf(Kind.PAY_BACK to "Jack"), Namesakes.passedOn(all) { if (it.equals("jack", true)) 5_000 else 0 }.map { it.kind to it.person }); assertEquals(all, Namesakes.passedOn(all) { 0 })
        }
        assertEquals("a part was", listOf(1_000L, 400L, 600L), Namesakes.passedOn(both) { 400 }.map { it.amount })
    }

    /** It is on the car now, and off the total when John has it back. With a John and a Car that nobody told it about before. */
    @Test fun borrowedForSomething() {
        val book = Book(Money("USD", java.util.Locale.US), listOf(Account(1, "Cash", AccountType.CASH)), sections = listOf(OwnSection(Category.own("Car", "car")), OwnSection(Category.own("Skincare", "care"))))
        val parser = Parser(book); fun read(t: String) = (parser.parse(t) as ParseResult.Ok).entries
        for (t in listOf("took 500 from John for car repair", "John lent me 500 for car repair", "car repair 500, borrowed from John", "borrowed 500 from John and spent it on car repair", "borrowed 500 from John to fix my car", "John paid 500 for my car repair, i owe him")) {
            val all = read(t); assertEquals(t, listOf(Kind.BORROW, Kind.EXPENSE), all.map { it.kind }); assertEquals(t, "John", all[0].person); assertEquals(t, "Car", all[1].category!!.label)
            assertEquals("nothing changes yet", 0L, all.sumOf { it.totalChange }); assertEquals(50_000L, all.sumOf { it.spending })
            assertEquals("it does when he gets it back", -50_000L, (all + read("paid John back 500")).sumOf { it.totalChange })
        }
        assertEquals("Skincare", read("borrowed 60 from Lee for toner")[1].category!!.label)
        for (t in listOf("borrowed 100 from Sam", "borrowed 100 from Sam for a week", "borrowed 100 from John for emergencies", "took 500 from John for his car")) assertEquals(t, listOf(Kind.BORROW), read(t).map { it.kind })
    }
}
