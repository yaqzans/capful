package app.hishab

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import app.hishab.core.Entry
import app.hishab.core.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Took 500 from John for car repair", with no John and with several, and with a section nobody told it about. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
class SameNameTest : Screens() {
    private fun owes(who: String) = state().summary.owes.find { it.first == who }?.second ?: 0
    /** An answer is written down in a few steps, so it may take a moment. */
    private fun gone(text: String) { val end = System.currentTimeMillis() + 8_000; while (there(text) && System.currentTimeMillis() < end) settle(); assertFalse("$text is still there", there(text)) }
    private fun until(text: String) { val end = System.currentTimeMillis() + 8_000; while (!there(text) && System.currentTimeMillis() < end) settle(); need(text) }
    private fun people() = state().everybody.filter { it.startsWith("John") }.sorted()

    @Test fun johnAndJohn() {
        usualLife(); show(); say("add a section called Car"); val total = state().summary.total
        say("took 500 from John for car repair")
        need("Borrowed from John"); need("Car repair"); need("Counts as Car now"); assertFalse("he is new", there("The same John")); picture("john-new")
        assertEquals("nothing left yet", total, state().summary.total); assertEquals(50_000L, owes("John"))
        assertEquals("Car", state().entries.first { it.kind == Kind.EXPENSE && it.note == "car repair" }.category!!.label)

        // The same one, only this time. Then for good.
        say("took 20 from John for lunch"); need("The same John as before?"); picture("john-same"); tap("Yes, this time"); gone("The same John"); assertEquals(52_000L, owes("John"))
        say("took 10 from John for lunch"); need("The same John as before?"); tap("Always this John"); until("always this one"); assertEquals("John", state().settings.always("john"))
        say("took 5 from John for lunch"); assertFalse(there("The same John")); need("Another John"); picture("john-always"); assertEquals(53_500L, owes("John"))

        // It was another one after all: that ends "always", and he gets a name.
        tap("Another John"); until("This is a new John"); picture("john-another"); assertEquals(53_000L, owes("John")); assertEquals(500L, owes("John B")); assertNull(state().settings.always("john"))
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("John from work"); settle(); press("Save the name"); until("called John from work now"); assertEquals(listOf("John", "John from work"), people()); assertEquals(500L, owes("John from work"))

        say("lent John 40"); until("Which John is it?"); assertFalse("not with this one in it", there("owes you 40")); picture("john-which"); tap("John"); until("Always John"); tap("Always John"); until("from now on"); assertEquals("John", state().settings.always("john"))
        // Who pays back is who owed something, and saying it whole is saying who.
        say("paid John from work back 5"); assertEquals(0L, owes("John from work"))

        // The total goes down on the day he has it back.
        val before = state().summary.total; val left = owes("John"); say("paid John back ${left / 100}"); assertEquals(before - left, state().summary.total); assertEquals(0L, owes("John"))
    }

    @Test fun allOfItByTyping() {
        usualLife(); show()
        say("took 30 from Lee for lunch"); say("took 50 from another Lee for lunch"); until("This is a new Lee"); press("Done"); assertEquals(3_000L to 5_000L, owes("Lee") to owes("Lee B"))
        say("rename Lee B to Lee Khan"); assertEquals(5_000L, owes("Lee Khan")); say("undo"); assertEquals(5_000L, owes("Lee B"))
        say("took 7 from Lee"); until("Which Lee is it?"); say("lee b"); gone("Which Lee"); assertEquals(5_700L, owes("Lee B")); say("always lee b"); until("from now on"); say("took 1 from lee"); assertEquals(5_800L, owes("Lee B"))
        say("took 9 from Lee for dinner"); val spent = state().entries.count { it.kind == Kind.EXPENSE }; need("Not spent yet"); say("not spent yet"); need("only borrowed"); assertEquals(spent - 1, state().entries.count { it.kind == Kind.EXPENSE }); assertEquals(6_700L, owes("Lee B"))
        // Another thing to write down is no answer, and undo takes the whole of it back.
        say("took 11 from Lee for dinner"); say("coffee 4"); say("took 12 from Lee for dinner"); tap("Undo"); assertEquals(7_800L, owes("Lee B")); assertTrue(there("You have"))
    }

    /** John is owed more, Jack less. And both of them are asked about, one after the other. */
    @Test fun fromJohnToJack() {
        usualLife(); show(); say("borrowed 30 from Jack"); val total = state().summary.total
        say("took 10 from john to pay jack"); assertFalse("there is one Jack who gets money back", there("The same Jack")); picture("john-jack"); need("Your total stays the same")
        assertEquals(1_000L to 2_000L, owes("John") to owes("Jack")); assertEquals("nothing left", total, state().summary.total); assertEquals(0, state().entries.count { it.kind == Kind.EXPENSE && it.person == "Jack" })
        say("took 5 from john to pay jack"); need("The same John as before?"); tap("Another John"); until("This is a new John"); assertEquals(1_000L to 500L, owes("John") to owes("John B")); assertEquals(1_500L, owes("Jack")); press("Done")
        // More than he had to get: the rest is his to keep, and he never owes less than nothing.
        say("took 20 from Rosa to pay jack"); need("counts as given"); picture("john-given"); assertEquals(0L, owes("Jack")); say("borrowed 7 from jack"); assertEquals(700L, owes("Jack"))
    }

    /** What a bank told about, typed as well: asked once, on the card. */
    @Test fun theSamePayment() {
        usualLife(mapOf(Settings.MESSAGES to "yes")); show(); kotlinx.coroutines.runBlocking { store.hear("Payment of $12.00 to STARBUCKS successful. Balance $188.00", "MYBANK") }; settle()
        say("lunch 12"); until("Is it the same payment?"); picture("twin"); tap("Yes, count it once"); until("Counted once"); picture("twin-once"); assertEquals(1, state().entries.count { it.amount == 1_200L && it.note.lowercase() in setOf("lunch", "starbucks") && it.at >= state().now - 60_000 })
    }

    private fun cash() = state().summary.accounts[1L] ?: 0

    /** Advice, orders and notes, said in the app. */
    @Test fun goodAdvice() {
        usualLife(); show(); val before = state().entries.size
        say("is it okay to spend 200 if i want 1000 left at the end of the week"); until("Living as usual"); picture("wise-okay"); say("how can i save more"); until("a year"); picture("wise-advice"); say("how much do i save in a week"); until("a week"); assertEquals("asking writes nothing down", before, state().entries.size)
        say("remember the door code is 5512"); until("I'll remember"); assertEquals(1, state().settings.memos.size); say("what was the door code?"); until("5512"); picture("wise-memo"); assertEquals(before, state().entries.size)
        say("i lost my wallet"); until("How much was in it?"); picture("wise-lost"); tap("All of it"); until("is at zero now"); assertEquals(0L, cash()); say("undo"); assertTrue(cash() > 0)
        say("move everything from cash to bank"); until("All of Cash"); assertEquals(0L, cash()); say("add 500 to bank"); until("came in")
        press("Close"); press("Settings"); tap("What I remember"); need("door code"); picture("memos"); press("Forget The door code is 5512"); until("You can say"); picture("memos-none"); press("Back"); tap("Payday"); need("When do you get paid?"); picture("payday-page"); press("Day 25"); until("Next on"); picture("payday-picked"); tap("Every week"); picture("payday-week")
    }

    /** Somebody new: nothing is made up, and it asks once when they get paid. */
    @Test fun theFirstWeek() {
        life(listOf(Entry(Kind.OPENING, 300_000, 2, at = ago(1)), Entry(Kind.EXPENSE, 1_200, 1, category = app.hishab.core.Category.FOOD, note = "lunch", at = ago(0))), currency = "USD"); show()
        need("You can spend"); need("Still learning"); need("When do you get paid?"); picture("first-week"); tap("You can spend"); need("it has to last a month"); picture("first-week-open"); press("Close"); say("i get paid on the 25th"); until("You get paid"); assertEquals("m25", state().settings.paid!!.write()); picture("first-week-payday")
    }

    @Test fun anotherNameOnTheirPage() {
        usualLife(); show(); say("took 30 from Lee for lunch"); say("open Lee"); press("Change the name"); picture("person-name")
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Lee Khan"); settle(); tap("Save"); need("Lee Khan"); assertEquals(3_000L, owes("Lee Khan"))
    }
}
