package app.hishab.core

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManyTest {
    private val book = Book(Money("USD", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS)))
    private fun buy(what: String, kind: Category) = Entry(Kind.EXPENSE, 900, 1, category = kind, note = what)
    private val entries = listOf(buy("pizza", Category.FOOD), buy("pizza with Sam", Category.FOOD), buy("coffee", Category.FOOD), buy("Netflix", Category.BILLS), buy("concert", Category.FUN), Entry(Kind.TRANSFER, 900, 1, toAccount = 3))
    private val places = setOf("savings", "cash", "bank", "my savings")
    private fun read(text: String) = Many.read(text, book, entries) { it.lowercase() in places }

    @Test fun manyAtOnce() {
        for (text in listOf("move all pizza to fun", "Put all my pizza in fun.", "all pizza should be fun", "please change every pizza to Fun", "move all the pizza orders into the fun section", "all pizza goes to fun"))
            read(text).let { w -> assertEquals(text, 2, w?.entries?.size); assertEquals(text, Category.FUN, w?.to) }
        assertEquals(3, read("move all food to fun")!!.entries.size)
        assertEquals(0, read("move all concert to fun")!!.entries.size)
    }

    @Test fun aSectionThatIsNotThere() = read("move all pizza to eating out").let { assertNull(it!!.to); assertEquals("eating out", it.named) }

    @Test fun somethingElse() {
        for (text in listOf("move all cash to savings", "put all my money in savings", "move all to savings", "move 50 to savings", "all pizza 40", "pizza", "move all sushi to fun", "put it all in savings", "every coffee is cash"))
            assertNull(text, read(text))
    }
}
