package app.hishab

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Entry
import kotlinx.coroutines.runBlocking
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

/** Whole errands, done by touching and typing in the real app, and checked in the real store. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
class JourneyTest : Screens() {
    // ---- the text box ----

    /** "Move all coffee to fun", and back again. */
    @Test fun manyAtOnce() {
        usualLife()
        show()
        fun coffee(kind: Category) = state().entries.count { it.note == "coffee" && it.category == kind }
        val all = coffee(Category.FOOD)
        say("move all coffee to fun"); picture("many"); waitFor("$all entries are in Fun now"); picture("many"); assertEquals(all, coffee(Category.FUN))
        press("Close"); say("undo"); waitFor("Back to how it was"); assertEquals(all, coffee(Category.FOOD)); assertEquals(0, coffee(Category.FUN))
    }

    @Test fun aSodaCan() {
        life(opening); show()
        say("bought a soda can for 5")
        need("Soda can"); need("Food"); need("left")
        assertEquals(33_500L, balance(cash))
        latest().single().let { assertEquals(listOf(Kind.EXPENSE, 500L, 1L, Category.FOOD), listOf(it.kind, it.amount, it.account, it.category)) }
        tap("Undo")
        assertEquals(34_000L, balance(cash))
        assertFalse(there("Saved"))
    }

    @Test fun salaryIsAskedAbout() {
        life(opening); show()
        say("got my salary 3000")
        need("Where did the 3,000")
        tapLast("Bank")
        assertEquals(710_000L to 34_000L, balance(bank) to balance(cash))
        assertEquals(1, state().entries.count { it.kind == Kind.INCOME })
        picture("chat-answered")
    }

    @Test fun salaryIsPortionedByTyping() {
        life(opening); show()
        say("got my salary 3000")
        say("1000 in my wallet and 2000 in the bank")
        assertEquals(610_000L to 134_000L, balance(bank) to balance(cash))
    }

    @Test fun theReceiptCanBeCorrectedByTouch() {
        life(opening); show()
        say("notebook 12")
        tap("Cash, 328\u00A0caps left"); picture("chat-pick-place"); tapLast("bKash")
        assertEquals(34_000L to 30_800L, balance(cash) to balance(bkash))
        // From now on notebooks come from there.
        say("notebook 10")
        assertEquals(29_800L, balance(bkash))
    }

    @Test fun talkingBack() {
        life(opening); show()
        say("lunch 9"); say("no it was 11")
        assertEquals(32_900L, balance(cash))
        say("from bkash")
        assertEquals(34_000L to 30_900L, balance(cash) to balance(bkash))
        // One step back is only the change. Once more, and the lunch itself is gone.
        say("undo")
        assertEquals(32_900L to 32_000L, balance(cash) to balance(bkash))
        say("undo")
        assertEquals(34_000L to 32_000L, balance(cash) to balance(bkash))
        say("always pay foodpanda with bkash")
        need("bKash")
        say("foodpanda 20")
        assertEquals(4L, latest().single().account)
    }

    /** Two days in one paragraph, with a correction, a loan coming back and one place for everything else. */
    @Test fun aWholeDayInOneGo() {
        life(opening); show()
        val before = state().summary.total
        write("Yesterday I had lunch for 9 and took a taxi for 20, no wait it was 25. Today I bought milk for 3, then Sam gave me back 40 in cash and I put 100 in savings from the bank.")
        need("things"); picture("day-typing")
        press("Save")
        need("things"); picture("day-saved")
        val new = latest(5)
        assertEquals(5, state().entries.size - opening.size)
        assertEquals(listOf(900L, 2_500L), new.filter { state().day(it) == today.minusDays(1) }.map { it.amount }.sorted())
        assertEquals(before - 900 - 2_500 - 300 + 4_000, state().summary.total)
        assertEquals(60_000L, balance(savings))
        // One touch takes the whole day back.
        tap("Undo")
        assertEquals(before to opening.size, state().summary.total to state().entries.size)
    }

    /** What someone wants to know next is one touch away, or simply there. */
    @Test fun thingsWorthKnowing() {
        usualLife(); show()
        tap("You can spend"); need("You spend"); assertTrue("the same number in both places", there(state().book.money.format(state().safe))); picture("know-safe"); press("Close"); tap("Spent"); need("ordinary day"); picture("know-today"); press("Close")
        write("coffee 4.50"); need("Leaves"); picture("know-leaves"); press("Save"); say("coffee 4.50"); say("coffee 4.50"); need("coffee this week"); picture("know-third")
        say("sam paid me back 40"); need("all square"); press("Close")
        history(); tap("Coffee"); need("Bought"); picture("know-entry"); press("Back")
        press("Back"); tapLast("Money"); tap("Move money"); need("Like last time"); picture("know-move"); tap("Like last time, 250\u00A0caps"); need("Move 250")
    }

    @Test fun awayForAFewDays() {
        clock += 3L * 24 * 60 * 60 * 1000
        usualLife(); show()
        need("Nothing for 3 days"); need("Tell what you remember"); picture("quiet-days")
        tap("I spent nothing"); assertFalse(there("Nothing for 3 days"))
    }

    @Test fun aMonthIsOver() {
        clock += 17L * 24 * 60 * 60 * 1000 // the first of February
        usualLife(); runBlocking { store.add(listOf(Entry(Kind.EXPENSE, 450, 1, category = Category.FOOD, note = "coffee"))) }; show()
        need("January in short"); picture("month-over"); tap("Okay"); assertFalse(there("January in short"))
    }

    /** 4.50 is missing, and the usual coffee wasn't written down today: that is probably it. */
    @Test fun guessingWhatIsMissing() {
        usualLife(); show()
        val coffee = state().missed.first { it.entry.note == "coffee" }.entry
        tap("Money"); tap("Cash"); tap("Fix the amount")
        pad(state().book.money.toTyped(balance(cash) - coffee.amount)); tapLast("That's right")
        need("Coffee, maybe?"); picture("6-place-guess"); tap("Coffee, maybe?")
        assertEquals("coffee", latest().first { it.kind == Kind.EXPENSE }.note)
        assertFalse(there("less than it said"))
    }

    /** 12 + 8 + 5 on the number pad is one thing of 25. */
    @Test fun addingUpOnThePad() {
        usualLife(); show()
        press("Number pad"); pad("12"); press("Add another amount"); pad("8"); press("Add another amount"); pad("5")
        need("12 + 8 + 5"); picture("4-pad-sum"); tap("Food"); saveIt()
        assertEquals(25 * state().book.money.one, latest().first { it.kind == Kind.EXPENSE }.amount)
    }

    /** "What if you spent less?" can be kept to, and after that every receipt says what is left. */
    @Test fun aGentleLimit() {
        usualLife(); show()
        runBlocking { store.set(Settings.limitKey(Category.FOOD), (90_000 * state().book.money.one).toString()) }
        say("pizza 12"); picture("5-limit-receipt"); need("left of your 90,000"); need("for food")
        // The wheel opens on the biggest kind, and that one is offered a limit.
        val most = state().months.last().kinds.first().first!!
        runBlocking { store.set(Settings.limitKey(most), (90_000 * state().book.money.one).toString()) }
        tap("Insights"); find("Your limit for ${most.label.lowercase()}"); picture("5-limit"); tap("Remove it")
        assertNull(state().settings.limit(most)); find("What if you spent less?"); picture("5-limit-offer")
    }

    /** The first day on the screen isn't the first day there is. */
    @Test fun lookingFurtherBack() {
        usualLife(); show()
        val first = state().ahead.days.first()
        compose.onNodeWithContentDescription("Any day of the month").performTouchInput { click(Offset(2f, height / 2f)) }; settle()
        press("Earlier weeks"); val before = state().ahead.before(1)
        assertEquals(first.date.minusDays(1), before.last().date); need(state().sayDay(before.last().date)); need("You had"); picture("1-weeks-back")
        tap("Back to today"); need("You have")
    }

    /** bKash was added as a bank by mistake. Nothing in it changes when that is put right. */
    @Test fun puttingRightWhatAPlaceIs() {
        usualLife(); show()
        val had = balance(bank)
        tap("Money"); tap(bank.name); tap("Change what it is"); picture("6-place-kind"); tap("Mobile wallet")
        assertEquals(AccountType.WALLET, state().book.accounts.first { it.id == bank.id }.type); assertEquals(had, balance(bank))
    }

    /** Hidden is hidden: also on the page of a place and of a person. */
    @Test fun hiddenEverywhere() {
        usualLife(mapOf(Settings.HIDDEN to "yes")); show()
        fun nothing(where: String, amount: Long) = assertFalse(where, there(state().book.money.plain(kotlin.math.abs(amount))))
        tap("Money"); tap(bank.name); nothing("the bank", balance(bank)); need(HIDDEN); picture("6-place-hidden"); press("Back")
        val (who, owed) = state().summary.owed.first()
        find(who); tap(who); nothing(who, owed); need("since"); picture("7-person-hidden")
    }

    @Test fun slidingALine() {
        usualLife(); show(); history()
        val before = state()
        val row = compose.onAllNodes(androidx.compose.ui.test.hasText("Sneakers"))[0]
        fun slide(by: Float) = compose.onAllNodes(androidx.compose.ui.test.hasText("Sneakers"))[0].performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(width * by / 10, 0f)); advanceEventTime(20) } }
        // Not far enough does nothing.
        slide(0.12f); row.performTouchInput { up() }; settle(); assertEquals(before.entries.size, state().entries.size)
        slide(-0.6f); picture("slide-away"); compose.onRoot().performTouchInput { up() }; settle()
        assertEquals(before.entries.size - 1, state().entries.size); need("is gone"); picture("slide-gone")
        tap("Undo"); assertEquals(before.summary.total to before.entries.size, state().summary.total to state().entries.size)
        slide(0.6f); picture("slide-again"); compose.onRoot().performTouchInput { up() }; settle()
        assertEquals(before.entries.size + 1, state().entries.size); need("once more today")
    }

    @Test fun billsAtAGlance() {
        usualLife(); show(); press("Settings"); tap("Monthly bills"); picture("7-bills")
        need("Rent"); tapLast("Rent"); tap("Skip this time")
        assertEquals(java.time.LocalDate.of(2027, 3, 1), state().bills.single { it.name == "Rent" }.next)
    }

    @Test fun aQuestionCanBeClosed() {
        life(opening); show()
        say("bought some stuff"); need("How much was it?"); press("Close")
        assertFalse(there("How much was it?")); assertEquals(opening.size, state().entries.size)
    }

    @Test fun notUnderstoodSavesNothing() {
        life(opening); show()
        say("good morning")
        picture("chat-lost")
        need("good morning"); need(model.reply.value!!.line!!)
        assertEquals(4, state().entries.size)
    }

    @Test fun startingFromNothing() {
        show()
        tap("Count in bottle caps"); tap("Bank"); tap("Next"); pad("50"); tap("Next"); pad("1200"); tap("Next"); tap("Cash")
        assertEquals(125_000L, state().summary.total)
        tapLast("Skip"); need("Your settings are up here"); tap("Got it")
        tap("“coffee 5”"); press("Save")
        assertEquals(124_500L, state().summary.total)
        need("Coffee")
    }

    @Test fun onlyCash() {
        show()
        tap("Count in bottle caps"); tap("Next"); pad("50"); tap("Done")
        assertEquals(listOf("Cash"), state().book.accounts.map { it.name })
        tapLast("Skip"); tap("Got it"); picture("home-only-cash")
        say("got my salary 300") // nowhere else it could have gone
        assertEquals(35_000L, state().summary.total)
        assertFalse(there("Where did"))
    }

    // ---- the number pad ----

    @Test fun fourTouchesForACoffee() {
        life(opening); show()
        press("Number pad"); pad("5"); tapLast("Food"); assertEquals("nothing is saved before Save", 0, state().entries.count { it.note.isEmpty() && it.amount == 500L && it.kind == Kind.EXPENSE }); need("for Food"); picture("5-entry-chosen"); saveIt(); picture("5-saved"); need("Saved")
        assertEquals(Category.FOOD to 500L, latest().single().let { it.category to it.amount })
        need("Saved")
    }

    /** Sections can be added right where they are picked, and what was typed is still there after it. */
    @Test fun addingASectionWhileWritingSomethingDown() {
        life(opening); show()
        press("Number pad"); pad("250"); tapLast("Add or change"); need("Sections"); press("Back")
        need("250"); tapLast("Fun"); need("for Fun"); saveIt()
        assertEquals(Category.FUN to 25_000L, latest().single().let { it.category to it.amount })
        // The next one starts empty.
        press("Number pad"); need("Type how much"); press("Close")
    }

    /** Every section has a colour of its own, in every theme. */
    @Test fun noTwoSectionsLookAlike() {
        for (t in Theme.entries) {
            val some = t.colors.shades.take(10).map { it.first }
            assertTrue("$t has only ${some.size}", some.size >= 9); assertEquals("$t", some.size, some.distinct().size)
        }
    }

    @Test fun theWeeklyReport() {
        usualLife(mapOf(Settings.WEEK_START to "SUNDAY", Settings.REPORT_DAY to "FRIDAY")); show(tab = Tab.INSIGHTS)
        find("Your week"); tapLast("Open the report"); need("This week"); need("10 January to 16 January"); need("What it went on"); picture("8-week")
        tapLast("The week before"); need("Last week"); need("3 January to 9 January"); picture("8-week-before"); press("Back")
        assertEquals(java.time.DayOfWeek.FRIDAY, state().settings.reportDay)
    }

    /** Somebody new sees every feature once, and never again unless they ask for it. */
    @Test fun theTour() {
        life(opening, settings = mapOf(Store.NO to "")); show()
        for (n in 1..7) { need(listOf("Say what you spent", "Or tap it in", "Every day of the month", "How far your money goes", "Where it went", "Where it is, and who has it", "It looks after itself")[n - 1]); picture("0-tour-$n"); tapLast(if (n < 7) "Next" else "Start") }
        need("You have"); assertTrue("tour" in state().settings.no); assertEquals("nothing is written down by it", opening.size, state().entries.size)
    }

    @Test fun hintsShowOnce() {
        usualLife(mapOf(Store.NO to "tour|peek.settings")); show()
        need("Drag the handle on the graph"); picture("1-home-hint"); tapLast("Got it"); assertFalse(there("Drag the handle on the graph"))
        press("Settings"); tap("How it works"); need("Writing something down"); picture("7-guide"); press("Back")
    }

    @Test fun payFromSeveralPlacesByTouch() {
        life(opening); show()
        press("Number pad"); pad("100"); tap("Several places"); picture("5-entry-several")
    }

    @Test fun dinnerWithFriends() {
        life(opening); show()
        press("Number pad"); pad("90"); tap("With friends"); picture("5-entry-friends")
    }

    // ---- places ----

    @Test fun theBalanceWasWrong() {
        life(opening); show()
        tap("Money"); tap("Cash"); tap("Fix the amount"); pad("300"); tapLast("That's right"); picture("6-place-why"); tapLast("I spent it and forgot to write it down")
        assertEquals(30_000L to 4_000L, balance(cash) to state().summary.monthSpending)
        tap("Fix the amount"); pad("500"); tapLast("That's right"); tapLast("The number was just wrong")
        assertEquals(50_000L to 0L, balance(cash) to state().summary.monthIncome)
    }

    @Test fun placesComeAndGo() {
        life(opening); show()
        tap("Money"); tap("Add a place"); tapLast("Mobile wallet"); picture("6-place-amount"); write("GCash", compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().lastIndex); pad("70"); tapLast("Add it")
        val gcash = state().book.accounts.single { it.name == "GCash" }
        assertEquals(AccountType.WALLET to 7_000L, gcash.type to balance(gcash))
        assertEquals(0L, state().summary.monthIncome)
        tap("GCash"); tap("Remove"); picture("6-place-remove"); tapLast("Move it to Bank")
        assertEquals(417_000L, balance(bank))
        assertTrue(state().book.accounts.none { it.name == "GCash" })
        need("Where it is")
    }

    @Test fun movingMoneyByDraggingABlock() {
        life(opening); show()
        tap("Money")
        fun middle(name: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(name) and androidx.compose.ui.test.hasClickAction())[0].fetchSemanticsNode().boundsInRoot.center
        val (bank, pocket) = middle("Bank") to middle("Cash")
        compose.onRoot().performTouchInput { down(bank); advanceEventTime(900); moveTo((bank + pocket) / 2f); advanceEventTime(50); moveTo(pocket) }
        picture("6-dragging")
        compose.onRoot().performTouchInput { up() }; settle()
        need("Move money"); need("Move 400"); picture("6-moving")
        val before = balance(this.bank) + balance(cash)
        compose.onAllNodes(androidx.compose.ui.test.hasText("Move ", substring = true) and androidx.compose.ui.test.hasText(" to Cash", substring = true))[0].performClick(); settle()
        latest().single().let { assertEquals(listOf(Kind.TRANSFER, 2L, 1L), listOf(it.kind, it.account, it.toAccount)); assertTrue(it.amount > 0) }
        assertEquals(before, balance(this.bank) + balance(cash))
    }

    @Test fun movingMoneyWithTheButton() {
        life(opening); show()
        tap("Money"); tap("Move money"); tapLast("Type it exactly, or add a fee"); picture("6-move-typed")
    }

    // ---- the month and the wheel ----

    @Test fun draggingThroughTheMonth() {
        usualLife(); show()
        need("You have")
        val graph = compose.onNodeWithContentDescription("Any day of the month")
        graph.performTouchInput { down(centerRight - androidx.compose.ui.geometry.Offset(width * 0.3f, 0f)); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(-width * 0.05f, 0f)) }; up() }
        settle(); need("You had"); picture("1-home-before")
        graph.performTouchInput { click(centerRight - androidx.compose.ui.geometry.Offset(width * 0.1f, 0f)) }
        settle(); need("You'd have"); picture("1-home-ahead")
        tap("Back to today"); need("You have")
    }

    @Test fun turningTheWheel() {
        usualLife(); show()
        tap("Insights")
        val wheel = compose.onNodeWithContentDescription("What it went on")
        fun on() = wheel.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription]
        val first = on()
        // A quarter of a turn along the ring.
        wheel.performTouchInput {
            val r = width * 0.4f
            fun at(degrees: Double) = center + androidx.compose.ui.geometry.Offset((r * kotlin.math.sin(Math.toRadians(degrees))).toFloat(), (-r * kotlin.math.cos(Math.toRadians(degrees))).toFloat())
            down(at(90.0)); for (d in 85 downTo -60 step 5) moveTo(at(d.toDouble())); up()
        }
        settle(); assertTrue("$first and ${on()}", on() != first); picture("4-wheel-turned")
        wheel.performTouchInput { click(center + androidx.compose.ui.geometry.Offset(width * 0.4f, 0f)) }
        settle(); picture("4-wheel-touched")
    }

    private fun button(label: String) = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty()
    private fun tabs() = compose.onAllNodesWithText("Insights").fetchSemanticsNodes().isNotEmpty()

    /** Reading on leaves only the text box and the microphone down there. A little way back brings the rest. */
    @Test fun theBottomGetsOutOfTheWay() {
        usualLife(); show()
        val list = compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction())[0]
        fun drag(by: Float) { list.performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, by / 10)); advanceEventTime(30) }; up() }; settle() }
        assertTrue(tabs()); assertTrue(button("Hide suggestions"))
        drag(-300f); picture("1-home-folded")
        assertFalse("the tabs are still there", tabs()); assertFalse(button("Hide suggestions")); assertTrue(button("Say it")); need("Say or type it")
        drag(90f); assertTrue("the tabs don't come back", tabs()); assertTrue(button("Hide suggestions"))
    }

    /** The arrow keeps the suggestions down until it is pressed again. While typing, what fits still shows. */
    @Test fun theSuggestionsStayDown() {
        usualLife(); show()
        val before = compose.onAllNodesWithText("Bus 1.50").fetchSemanticsNodes().size; assertTrue(before > 0)
        press("Hide suggestions"); picture("1-home-arrow")
        assertTrue(compose.onAllNodesWithText("Bus 1.50").fetchSemanticsNodes().size < before); assertTrue(state().settings.offersDown); assertTrue(tabs())
        write("bu"); assertTrue(there("Bus 1.50")); press("Clear")
        press("Show suggestions"); assertEquals(before, compose.onAllNodesWithText("Bus 1.50").fetchSemanticsNodes().size)
    }

    /** Everything grows and shrinks together, and it is remembered. */
    @Test fun pickingASize() {
        life(opening); show()
        press("Settings")
        fun tall() = compose.onAllNodesWithText("What you pay with")[0].fetchSemanticsNode().size.height
        val normal = tall(); picture("7-size-normal")
        tapLast("Large"); val large = tall(); picture("7-size-large")
        tapLast("Small"); val small = tall(); picture("7-size-small")
        assertTrue("$small, $normal, $large", small < normal && normal < large)
        assertEquals(Sizing.SMALL, state().settings.sizing)
    }

    @Test fun pickingAPalette() {
        life(opening); show()
        press("Settings"); tapLast("Dark"); tapLast("Oxblood"); picture("7-look")
        assertEquals(Theme.OXBLOOD, state().settings.theme(12))
        tapLast("Light"); tapLast("Dusk")
        assertEquals(Theme.DUSK, state().settings.theme(23))
        tapLast("By itself")
        assertEquals(Theme.DUSK to Theme.OXBLOOD, state().settings.theme(12) to state().settings.theme(20))
    }

    // ---- people ----

    /** Paid now, and somebody pays it back later: by hand on the number pad, on the receipt, and on something from before. */
    @Test fun gettingItBack() {
        life(opening); show()
        val before = balance(cash)
        press("Number pad"); pad("300"); tapLast("I get it back"); picture("5-entry-back"); tapLast("Someone else"); write("Ammu"); tapLast("That's who")
        need("How much does Ammu pay back?"); tap("Done"); need("Ammu pays me back"); tapLast("Food"); need("Ammu owes you"); saveIt()
        latest()[0].let { assertEquals(Kind.LEND, it.kind); assertEquals("Ammu", it.person); assertEquals(30_000L, it.amount); assertEquals(Category.FOOD, it.category) }
        assertEquals(before - 30_000, balance(cash)); assertEquals(0L, state().summary.todaySpending); assertEquals(30_000L, state().summary.owed.single().second)
        press("Close")
        // Right after writing something down.
        say("printer ink 32"); tapLast("I get it back"); picture("5-receipt-back"); tapLast("Work")
        latest()[0].let { assertEquals(Kind.LEND, it.kind); assertEquals("Work", it.person); assertEquals("printer ink", it.note.lowercase()) }
        press("Close")
        // And on something that is there already.
        say("shampoo 25"); press("Close"); history()
        compose.onAllNodes(hasText("Shampoo") and hasClickAction())[0].performClick(); settle()
        tapLast("Do you get it back?"); picture("5-fix-back"); tapLast("Ammu"); tapLast("Save")
        latest()[0].let { assertEquals(Kind.LEND, it.kind); assertEquals("Ammu", it.person) }
        assertEquals(32_500L, state().summary.owed.first { it.first == "Ammu" }.second)
    }

    /** Somebody can be there before any money went back and forth, and is known by name from then on. */
    @Test fun addingSomeone() {
        life(opening); show()
        tap("Money"); find("Add someone"); tapLast("Add someone"); write("Ammu"); tapLast("Add them"); need("Nothing between you"); picture("3-person-new"); press("Back")
        assertEquals(listOf("Ammu"), state().settings.added); assertTrue("Ammu" in state().people)
        tapLast("Home"); say("bought burger for 300 that ammu will pay for")
        latest()[0].let { assertEquals(Kind.LEND, it.kind); assertEquals("Ammu", it.person); assertEquals(30_000L, it.amount); assertTrue(it.note, "burger" in it.note.lowercase()) }
        assertEquals(0L, state().summary.todaySpending)
    }

    @Test fun lendingAndGettingSomeBack() {
        life(opening); show()
        say("lent sam 30")
        tap("Money"); find("Sam"); tap("Sam"); tap("Paid you back"); pad("10"); tapLast("Save")
        assertEquals(listOf("Sam" to 2_000L), state().summary.owed)
        assertEquals(0L, state().summary.monthIncome) // it was mine all along
        assertEquals(32_000L, balance(cash))
    }

    // ---- history ----

    @Test fun changingAndRemoving() {
        life(opening); show()
        say("coffee 5")
        press("Close"); history(); tap("Coffee"); compose.onNode(hasSetTextAction()).performTextReplacement("iced latte"); tapLast("Save")
        assertEquals("iced latte", latest().single().note)
        tap("Iced latte"); press("Delete")
        assertEquals(34_000L, balance(cash))
        picture("2-history-empty")
    }

    @Test fun searching() {
        usualLife(); show()
        history(); write("concert"); picture("2-history-search")
        need("Concert"); assertFalse(there("Sneakers"))
    }

    // ---- settings ----

    @Test fun rules() {
        life(opening); show()
        press("Settings"); tap("What you pay with"); tapLast("Food"); tapLast("bKash"); picture("7-rules-one")
        assertEquals(mapOf("#FOOD" to 4L), state().rules)
        press("Back"); press("Back")
        say("croissant 4")
        assertEquals(4L, latest().single().account)
        press("Settings"); tap("What you pay with"); tapLast("Food")
    }

    @Test fun hidingTheMoney() {
        usualLife(); show()
        press("Hide my money"); picture("home-hidden")
        assertFalse(there("7,348"))
    }

    @Test fun everythingHasAName() {
        usualLife(); show()
        // Someone who can't see the screen must be able to use it: nothing that can be touched is nameless.
        for (tab in Tab.entries) {
            tapLast(tab.label)
            val bad = compose.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().filter { n ->
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).isNullOrEmpty() && n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription).isNullOrEmpty() && SemanticsActions.SetText !in n.config
            }
            assertEquals("${tab.label}: ${bad.map { it.boundsInRoot }}", 0, bad.size)
        }
        assertNull(null)
    }

    @Test fun aPlaceThatIsNamedButNotThere() {
        life(opening); show()
        say("lunch 9 with nagad"); need("You have no Nagad here yet"); picture("place-missing")
        tap("Add Nagad and take it from there")
        assertEquals("Nagad", state().book.name(state().entries.single { it.note == "lunch" }.account))
    }

    /** No brands to pick from: a plain wallet that gets its own name at the start, on its page, or the first time it is typed. */
    @Test fun aWalletWithoutABrand() {
        show(); tap("Count in bottle caps")
        listOf("bKash", "Nagad", "Rocket", "PayPal").forEach { assertFalse(it, there(it)) }
        tap("Mobile wallet"); tap("Next"); pad("50"); tap("Next"); need("How much is in your mobile wallet?"); picture("0-setup-wallet")
        tap("Give it its own name"); write("GoPay"); picture("0-setup-wallet-name"); tap("Save"); need("How much is in GoPay?"); pad("80"); tap("Next"); tap("GoPay")
        assertEquals(listOf("Cash" to 5_000L, "GoPay" to 8_000L), state().book.accounts.map { it.name to balance(it) })
    }

    @Test fun aPlainWalletGetsItsNameWhenItIsTyped() {
        life(opening, listOf(cash, bank, savings, app.hishab.core.Account(4, WALLET, AccountType.WALLET))); show()
        say("lunch 9 with nagad"); need("You have no Nagad here yet"); picture("place-is-my-wallet")
        tap("Nagad is my mobile wallet")
        assertEquals(listOf("Cash", "Bank", "Savings", "Nagad"), state().book.accounts.map { it.name })
        assertEquals(4L, state().entries.single { it.note == "lunch" }.account)
        say("move 20 from savings to nagad")
        assertEquals(4L, state().entries.single { it.kind == Kind.TRANSFER }.toAccount)
    }

    @Test fun theWalletsPageAsksForAName() {
        life(opening, listOf(cash, bank, savings, app.hishab.core.Account(4, WALLET, AccountType.WALLET))); show(tab = Tab.MONEY)
        picture("5-money-wallet"); tap(WALLET); find("Give it its own name"); picture("6-place-wallet"); tap("Give it its own name"); write("M-Pesa"); tap("Save")
        assertEquals("M-Pesa", state().book.name(4))
    }

    @Test fun moneyOfOthers() {
        life(opening, listOf(cash, bank, app.hishab.core.Account(9, "Trip", app.hishab.core.AccountType.HELD))); show(tab = Tab.MONEY)
        find("Trip"); tap("Trip"); need("How it works"); picture("pot-empty")
        tap("Money came in"); pad("40"); write("Sam"); tap("Save"); need("Sam paid in"); need("40\u00A0caps came in from 1")
        tap("Pay someone"); pad("15"); write("Driver"); tap("Save"); need("15\u00A0caps handed out"); need("Share the list"); picture("pot")
        assertEquals(2_500L, state().summary.held[9L])
    }

    /** From one held for others to another, to a place of one's own, and back again. */
    @Test fun heldMoneyMoves() {
        val held = app.hishab.core.AccountType.HELD
        life(opening + listOf(Entry(Kind.HELD_IN, 50_000, 9, at = ago(3))), listOf(cash, bank, app.hishab.core.Account(9, "Company A", held), app.hishab.core.Account(10, "Company B", held))); show(tab = Tab.MONEY)
        val total = state().summary.total
        find("Company A"); tap("Company A"); picture("pot-move-button"); tap("Move money"); need("to Company B"); picture("pot-move")
        tap("Type it exactly"); pad("200"); picture("pot-move-typed"); tap("Move 200\u00A0caps to Company B")
        assertEquals(mapOf(9L to 30_000L, 10L to 20_000L), state().summary.held); assertEquals(total, state().summary.total)
        tap("Money"); find("Company A"); tap("Company A"); need("Company A to Company B"); need("200\u00A0caps went out"); picture("pot-moved"); tap("Move money"); tapLast("Bank"); need("adds to your total"); picture("pot-move-own")
        tap("Type it exactly"); pad("100"); tap("Move 100\u00A0caps to Bank")
        assertEquals(20_000L, state().summary.held[9L]); assertEquals(total + 10_000, state().summary.total); assertEquals(0L, state().summary.monthIncome)
        // It is in the history of the bank, and can be put right from there.
        tap("Money"); tap("Bank"); find("Company A to Bank"); tap("Company A to Bank"); need("How much was moved?"); picture("pot-move-fix"); press("Delete")
        assertEquals(30_000L, state().summary.held[9L]); assertEquals(total, state().summary.total)
        press("Back"); tap("Home"); say("move 50 from company b to cash"); picture("pot-move-said"); assertFalse(there("The same as at the start")); assertEquals(15_000L, state().summary.held[10L]); assertEquals(total + 5_000, state().summary.total)
    }

    /** One number to choose. Then it says what is left, what goes too fast, and it can be changed and stopped. */
    @Test fun theBudget() {
        usualLife(mapOf(Store.NO to "tour|tip.home|tip.ask|tip.money|tip.wheel|peek.settings")); show(); picture("plan-home-none")
        tap("You can spend"); need("You save"); picture("plan-spend-none"); press("Close"); tap("At this pace"); need("ordinary"); picture("plan-end"); press("Close"); tap("Spent"); need("Spent today"); picture("plan-spent"); need("Other days"); press("Close")
        find("Want to save some money?"); picture("plan-offer"); tap("Show me"); need("1 of 3"); picture("plan-1"); tap("Next"); need("2 of 3"); picture("plan-2"); tap("Next"); need("3 of 3"); picture("plan-3")
        for ((n, to) in listOf(0f, 0.25f, 0.5f, 1f).withIndex()) { slide(to); picture("plan-bar-$n") }
        slide(0.4f); tap("Use this"); need("Each month"); picture("plan"); assertTrue(state().settings.keep!! > 0); assertNull(state().settings.spend)
        val was = state().settings.keep!!; slide(0.7f); need("Keep it like this"); picture("plan-changed"); tap("Keep it like this"); assertTrue(state().settings.keep!! > was)
        down(); picture("plan-more"); down(); picture("plan-end-of-page"); press("Back"); need("Your plan"); picture("plan-home")
        tap("You can spend"); need("Left today"); picture("plan-spend"); slide(0.2f); need("Keep it like this"); picture("plan-spend-other"); tap("Keep it like this"); assertTrue(state().settings.keep!! < was)
        say("lunch 9"); need("today"); picture("plan-receipt"); say("how is my budget"); need("today"); picture("plan-asked")
        say("i want to save 100 a month"); need("you can spend"); assertEquals(10_000L, state().settings.keep); say("spend 300 and save 200"); need("Both fit"); assertEquals(30_000L to 20_000L, state().settings.spend to state().settings.keep); picture("plan-said")
        tap("Insights"); find("Your plan"); picture("plan-insights"); tap("Home"); press("Settings"); tap("Budget"); need("Left over"); picture("plan-both"); find("Stop using it"); tap("Stop using it"); assertNull(state().settings.choice)
    }
    private fun slide(to: Float) { compose.onNodeWithContentDescription("How much to save each month").performTouchInput { click(Offset(17f + (width - 34f) * to, height / 2f)) }; settle() }
    private fun down() { compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction())[0].performTouchInput { down(center); repeat(14) { moveBy(Offset(0f, -40f)); advanceEventTime(20) }; up() }; settle() }

    private fun part(of: String) { compose.onAllNodes(hasText(of, substring = true) and hasClickAction())[0].performClick(); settle() }

    /** 336 was paid, Sam gives 300 back. On the number pad, and afterwards on the entry itself. */
    @Test fun aPartComesBack() {
        usualLife(); show(); press("Number pad"); pad("336"); tap("I get it back"); tap("Sam"); need("How much does Sam pay back?"); pad("300"); picture("part-pad"); tap("Done"); tap("Shopping"); picture("part-ready"); part("Save: Sam owes")
        val (own, lent) = state().entries.single { it.kind == Kind.EXPENSE && it.amount == 3_600L } to state().entries.single { it.kind == Kind.LEND && it.amount == 30_000L }; assertEquals(listOf(Kind.EXPENSE, 3_600L, Kind.LEND, 30_000L, "Sam"), listOf<Any?>(own.kind, own.amount, lent.kind, lent.amount, lent.person))
        press("Close"); say("shoes 90"); tap("I get it back"); tap("Sam"); tap("Only a part"); tap("All of it"); pad("60"); picture("part-fix"); tap("Save")
        assertTrue(state().entries.any { it.kind == Kind.EXPENSE && it.amount == 3_000L && it.note == "shoes" }); assertTrue(state().entries.any { it.kind == Kind.LEND && it.amount == 6_000L && it.note == "shoes" && it.person == "Sam" })
    }

    /** Somebody else's money, from the normal number pad and through an own place: that balance moves, nothing is earned or spent. */
    @Test fun theirMoneyFromThePad() {
        usualLife(); show(); val pot = state().book.pots.first(); val total = state().summary.total; val spent = state().summary.todaySpending; val cash = state().book.accounts.first { it.type == AccountType.CASH }; val had = balance(cash); val held = state().summary.held[pot.id] ?: 0
        press("Number pad"); pad("31"); tap("My money"); picture("whose-pad"); tap(pot.name); picture("whose-ready"); tap("From Cash".takeIf { there(it) } ?: "Kept apart"); picture("whose-place"); tap("Cash"); part("Save: ${pot.name}")
        assertEquals(had - 3_100, balance(cash)); assertEquals(held - 3_100, state().summary.held[pot.id]); assertEquals(spent, state().summary.todaySpending); picture("whose-saved")
        press("Close"); press("Number pad"); tap("Got"); pad("500"); tap("My money"); tap(pot.name); part("for ${pot.name}")
        assertEquals("in the wallet, but not theirs to have", total - 3_100, state().summary.total); assertEquals(held - 3_100 + 50_000, state().summary.held[pot.id])
        press("Close"); tap("Money"); find(pot.name); tap(pot.name); need("Where it is"); picture("whose-pot"); tap("Pay someone"); need("Paid from"); picture("whose-pay")
    }

    /** It was written down as their own, and wasn't. */
    @Test fun whoseMoneyWasIt() {
        usualLife(); show(); val pot = state().book.pots.first(); val before = state().summary.monthIncome
        say("got 500 from freelance work"); assertTrue(state().summary.monthIncome > before); val e = state().entries.first { it.kind == Kind.INCOME && it.amount == 50_000L }
        press("Close"); find("Latest"); tap("Freelance work"); tap("Mine"); picture("whose-fix"); tap(pot.name)
        assertEquals(before, state().summary.monthIncome); state().entries.single { it.id == e.id }.let { assertEquals(Kind.HELD_IN to e.account, it.kind to it.through) }
    }

    /** Any section, only where they want one, and one that is over takes from one with room. */
    @Test fun theLimits() {
        usualLife(mapOf(Settings.KEEP to "20000")); show(); press("Settings"); tap("Budget"); find("Set one"); tap("Set one"); need("Pick a section"); picture("limits-none")
        tap("Food"); need("At most, each month"); picture("limit-sheet"); tap("Set this limit"); assertTrue(state().settings.limit(Category.FOOD)!! > 0); need("Everything else"); picture("limits-one")
        press("Back"); press("Back"); press("Back"); say("got 1200 from freelance work"); say("limit food to 5"); assertEquals(500L, state().settings.limit(Category.FOOD)); say("limit fun to 900"); say("lunch 9"); picture("limit-receipt"); need("over your"); tap("Done"); assertEquals(listOf("Food", "Fun"), state().plan.limits.map { it.kind.label }); assertTrue("${state().plan.over}", state().plan.over?.second != null); val take = hasText("from Fun", substring = true)
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction())[0].performScrollToNode(take); settle(); picture("limit-over")
        val food = state().settings.limit(Category.FOOD)!!; compose.onAllNodes(take and hasClickAction())[0].performClick(); settle(); assertTrue(state().settings.limit(Category.FOOD)!! > food); assertTrue(state().plan.limits.first { it.kind == Category.FOOD }.left == 0L); assertFalse(there("Take it from there?"))
        say("how much is left for food?"); need("left for food this month")
    }

    /** By typing and by hand: it is there, the budget makes room, and putting something aside brings it closer. */
    @Test fun savingForSomething() {
        usualLife(); show()
        say("save 1200 for a laptop by june"); need("on your plan"); picture("goal-said")
        val g = state().goals.single(); assertEquals("Laptop" to 120_000L, g.name to g.amount); assertEquals(java.time.LocalDate.of(2027, 6, 1), g.by); assertTrue(state().settings.keep!! > 0)
        say("put 50 aside for the laptop"); need("50\u00A0caps of 1,200\u00A0caps for Laptop"); picture("goal-put")
        assertEquals(5_000L, g.saved(state().entries, state().shelves)); assertEquals("Laptop", state().entries.first { it.kind == Kind.TRANSFER && it.note.isNotEmpty() }.note)
        tap("Undo"); assertEquals(0L, g.saved(state().entries, state().shelves))
        press("Settings"); tap("Budget"); find("Saving for"); picture("goal-budget"); tap("Put aside"); need("How much for Laptop?"); picture("goal-aside"); saveAside()
        assertTrue(g.saved(state().entries, state().shelves) > 0)
        press("Settings"); tap("Budget"); find("Something else"); tap("Something else"); need("What are you saving for?"); write("Trip"); pad("9000"); picture("goal-new"); tap("By when?"); picture("goal-day"); tap("OK"); need("more than you can spare"); picture("goal-much"); tap("Save")
        assertEquals(listOf("Laptop", "Trip"), state().goals.map { it.name })
        find("Laptop"); tap("Laptop"); need("Change Laptop"); compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Notebook"); settle(); tap("Save"); assertTrue(state().goals.first { it.name == "Notebook" }.saved(state().entries, state().shelves) > 0)
        press("Back"); press("Back"); say("how much have i saved for the notebook?"); need("saved for Notebook"); say("can i afford a phone for 900?"); need("more than your plan"); picture("goal-afford")
    }
    private fun saveAside() { compose.onAllNodes(hasText("aside", substring = true) and hasClickAction()).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick(); settle() }

    /** Pay came in today: one touch and part of it is away. And not asked twice. */
    @Test fun payday() {
        val pay = Entry(Kind.INCOME, 210_000, 2, note = "salary", at = ago(0, 9), picked = true)
        life(usual + pay, everywhere, bills = bills, settings = mapOf(Settings.KEEP to "30000", Settings.GOALS to "Laptop\t120000\t${java.time.LocalDate.of(2027, 6, 1).toEpochDay()}\t0")); show()
        need("Payday. Put 300\u00A0caps aside now?"); picture("payday"); val before = balance(savings); tap("Put it aside")
        assertEquals(before + 30_000, balance(savings)); assertFalse(there("Payday.")); picture("payday-done"); tap("Undo"); need("Payday."); tap("Not this time"); assertFalse(there("Payday."))
    }

    /** What is left after the goals: a little goes to the first one, a lot stays free. */
    @Test fun whatGoesWhere() {
        fun parts(keep: Long) = HomeState.of(app.hishab.core.Book(app.hishab.core.Money("CAPS"), everywhere), usual, emptyMap(), java.time.Instant.ofEpochMilli(clock), java.time.ZoneOffset.UTC, Settings(mapOf(Settings.KEEP to "$keep", Settings.GOALS to "Laptop\t120000\t${java.time.LocalDate.of(2027, 6, 1).toEpochDay()}\t0"))).toPutAside(1_000_000)
        assertEquals(listOf<Pair<String?, Long>>("Laptop" to 25_000L), parts(25_000)); assertEquals(listOf<Pair<String?, Long>>("Laptop" to 24_000L, null to 26_000L), parts(50_000)); assertEquals(24_000L, parts(0).sumOf { it.second })
    }

    /** Every feature by typing it, and each can be taken back. */
    @Test fun everythingByTyping() {
        usualLife(); show()
        say("hide my money"); assertTrue(state().settings.hidden); tap("Undo"); assertFalse(state().settings.hidden)
        say("limit food to 300"); need("Food: at most 300"); picture("typed-limit"); assertEquals(30_000L, state().settings.limit(Category.FOOD)); say("undo"); need("Taken back"); assertNull(state().settings.limit(Category.FOOD))
        say("add a wallet called GoPay with 50"); assertEquals(5_000L, balance(state().book.accounts.single { it.name == "GoPay" })); say("rename GoPay to Grab"); assertTrue(state().book.accounts.any { it.name == "Grab" })
        say("add bill gym 30 every month on the 5th"); need("It writes itself down"); assertEquals(3_000L, state().bills.single { it.name == "Gym" }.amount); say("gym is 35 a month"); assertEquals(3_500L, state().bills.single { it.name == "Gym" }.amount); say("cancel gym"); assertTrue(state().bills.none { it.name == "Gym" }); say("undo"); assertTrue(state().bills.any { it.name == "Gym" })
        say("sam will pay me back by friday"); need("I'll remind you about Sam"); assertTrue(state().settings.due("Sam") != null)
        say("open my budget"); need("1 of 3"); press("Back"); say("show insights"); need("Where it went"); tap("Home"); say("find pizza"); press("Back"); say("show sam"); picture("typed-person"); press("Back")
        say("dark mode"); assertEquals(Look.DARK, state().settings.look); say("rename fun to playtime"); assertTrue(state().book.kinds.any { it.label == "Playtime" })
        say("bought meds for 40 that sam will pay be back later for"); latest().single().let { assertEquals(listOf<Any?>(Kind.LEND, 4_000L, "Sam"), listOf(it.kind, it.amount, it.person)); assertTrue(it.note, it.note.startsWith("med")) }; picture("typed-meds")
    }

    /** A section that isn't there yet is there once it is used, and things like it follow. */
    @Test fun aSectionThatIsNotThereYet() {
        usualLife(); show()
        say("toner 12 under skincare"); settle(); settle(); need("Skincare is a new section"); picture("section-by-typing"); assertEquals("Skincare", latest().single().category?.label)
        say("retinol serum 20"); assertEquals("Skincare", latest().single().category?.label); say("shoes 40"); assertEquals("Shopping", latest().single().category?.label)
        say("undo"); say("lunch 9"); assertEquals("Food", latest().single().category?.label)
    }

    /** What keeps coming gets asked about, once. */
    @Test fun aSectionThatWouldHelp() {
        life(opening + listOf("moisturizer", "face wash", "sunscreen", "toner", "lip balm").mapIndexed { i, n -> Entry(Kind.EXPENSE, 1_200, 1, category = Category.SHOPPING, note = n, at = ago(i * 5 + 1)) }, settings = mapOf(Settings.PAID to "no", Store.NO to "tour|tip.home|tip.ask|tip.money|tip.wheel|peek.settings|budget|owes|drive|count")); show()
        need("A section for skincare?"); picture("section-idea"); tapLast("Yes"); assertEquals(5, state().entries.count { it.category?.label == "Skincare" }); assertFalse(there("A section for skincare?"))
    }

    /** Free for now. It is told in time, and it can become a bill. */
    @Test fun freeTrials() {
        usualLife(); show()
        say("spotify trial ends tomorrow, then 11"); need("I'll remind you the day before"); press("Close"); need("Spotify is free until tomorrow"); picture("trial")
        press("Settings"); tap("Monthly bills"); need("Free until"); picture("trial-bills"); tap("Free trial"); need("A free trial"); write("Gym"); picture("trial-new"); tap("Remind me"); assertEquals(listOf("Spotify", "Gym"), state().trials.map { it.name })
        press("Back"); press("Back"); tap("I'll keep it"); assertEquals(listOf("Gym"), state().trials.map { it.name }); assertEquals(1_100L, state().bills.single { it.name == "Spotify" }.amount)
    }

    /** While dragging, last month's line comes up behind this one. */
    @Test fun lastMonthBehindIt() {
        usualLife(); show()
        compose.onNodeWithContentDescription("Any day of the month").performTouchInput { down(Offset(width * 0.6f, height * 0.6f)); repeat(8) { moveBy(Offset(-14f, 0f)); advanceEventTime(30) } }
        settle(); compose.mainClock.advanceTimeBy(400); need("A month before"); picture("graph-before")
        compose.onNodeWithContentDescription("Any day of the month").performTouchInput { up() }; settle(); compose.mainClock.advanceTimeBy(400); assertFalse(there("A month before"))
    }

    /** Pay that is different every time: it goes by what is there. */
    private fun say2(what: String) { press("Back"); press("Back"); say(if (what == "It varies") "my pay varies" else what); assertEquals(app.hishab.core.Payday.Never, state().settings.paid) }

    /** From the first day, without waiting two weeks. */
    @Test fun aBudgetTooEarly() {
        life(opening + listOf(Entry(Kind.EXPENSE, 900, 1, category = Category.FOOD, note = "lunch", at = ago(3)))); show()
        press("Settings"); picture("settings-budget"); tap("Budget"); need("1 of 3"); picture("budget-early"); tap("The same each month"); pad("2100"); tap("Save"); need("2,100\u00A0caps a month"); tap("Next"); tap("Nothing"); tap("Use this"); need("Each month"); assertTrue(state().plan.day > 0); picture("budget-early-plan")
        say2("It varies")
    }

    /** Once, the settings unfold from their corner. Then they never do that again. */
    @Test fun whereTheSettingsAre() {
        usualLife(mapOf(Store.NO to "tour|tip.home|tip.ask|tip.money|tip.wheel|budget")); show()
        need("Your settings are up here"); picture("peek"); tap("Got it"); assertFalse(there("Your settings are up here")); assertTrue(PEEK in state().settings.no)
    }

    @Test fun someoneWhoIsSlowerThanUsual() {
        fun e(kind: Kind, amount: Long, days: Int) = Entry(kind, amount, 1, person = "Sam", at = ago(days))
        life(opening + listOf(e(Kind.LEND, 500, 60), e(Kind.REPAY, 500, 57), e(Kind.LEND, 700, 50), e(Kind.REPAY, 700, 46), e(Kind.LEND, 900, 20))); show()
        need("Sam usually pays back sooner"); picture("slow"); tap("Have a look"); need("Usually pays back within 4 days"); press("Back")
        tap("Okay"); assertFalse(there("usually pays back sooner"))
    }

    // ---- sections of one's own ----

    @Test fun ownSections() {
        life(opening + listOf(Entry(Kind.EXPENSE, 4_000, 1, category = Category.HEALTH, note = "vet", at = ago(3)), Entry(Kind.EXPENSE, 900, 1, category = Category.FOOD, note = "cat food", at = ago(2)))); show()
        press("Settings"); tap("Sections"); need("Something else"); picture("sections")
        tap("Pets"); need("2 things from before fit here"); picture("section-pets")
        tap("Move them here"); assertEquals(2, state().entries.count { it.category?.label == "Pets" })
        press("Back"); tap("Something else"); write("Boat", 0); write("mooring, sails", 1); picture("section-new"); tap("Open it"); need("mooring  ✕"); picture("section-boat")
        press("Back"); tap("Food"); write("Meals".drop(0), 0); press("Back")
        press("Back"); press("Back")
        say("kitten vaccine at the vet 30"); assertEquals("Pets", latest().single().category?.label)
        say("mooring fee 80"); assertEquals("Boat", latest().single().category?.label); picture("section-receipt")
        // Moved by hand twice, and it has understood.
        say("tofu 5"); tapLast("Food"); picture("section-pick"); tapLast("Pets"); assertEquals("Pets", latest().single().category?.label)
        say("tofu 6"); assertEquals("Pets", latest().single().category?.label)
        // By just saying it.
        say("add a section called coffee"); need("Coffee is there"); say("latte 5"); assertEquals("Coffee", latest().single().category?.label)
        tap("Insights"); picture("section-insights")
    }

    @Test fun sectionsAreNotFixed() {
        life(opening + listOf(Entry(Kind.EXPENSE, 900, 1, category = Category.FOOD, note = "lunch", at = ago(2)), Entry(Kind.EXPENSE, 1_200, 1, category = Category.FUN, note = "cinema", at = ago(1)))); show()
        kotlinx.coroutines.runBlocking { store.changeSection(Category.FOOD, "Meals", "", emptyList()); store.removeSection(Category.FUN, null) }; settle()
        assertEquals(listOf("Meals", "Other"), state().entries.filter { it.kind == Kind.EXPENSE }.sortedBy { it.at }.map { it.category?.label })
        say("pizza 8"); assertEquals("Meals", latest().single().category?.label)
        assertFalse(state().book.kinds.any { it.label == "Fun" })
        // A backup keeps all of it.
        kotlinx.coroutines.runBlocking { val all = store.export()!!; store.import(all) }
        assertEquals(listOf("Meals", "Transportation"), state().book.kinds.take(2).map { it.label }); assertEquals(2, state().entries.count { it.category?.label == "Meals" })
    }

    // ---- a month that is over ----

    @Test fun lookingBack() {
        val month = today.withDayOfMonth(1).minusMonths(1)
        fun buy(day: Int, amount: Long, kind: Category, note: String, back: Long = 0) = Entry(Kind.EXPENSE, amount, 1, category = kind, note = note, at = at(month.minusMonths(back).withDayOfMonth(day)))
        life(opening + listOf(
            Entry(Kind.INCOME, 300_000, 2, note = "Salary", at = at(month)), buy(1, 90_000, Category.BILLS, "Rent"), buy(3, 1_200, Category.FOOD, "Coffee"), buy(6, 1_200, Category.FOOD, "Coffee"),
            buy(9, 1_300, Category.FOOD, "Coffee"), buy(12, 42_000, Category.SHOPPING, "Winter coat"), buy(20, 8_000, Category.TRANSPORT, "Train"),
            buy(1, 90_000, Category.BILLS, "Rent", 1), buy(8, 31_000, Category.FOOD, "Groceries", 1),
        ))
        show(tab = Tab.INSIGHTS)
        find("Month by month")
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("What you spent each month"))[0].performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.5f, height * 0.6f)) }; settle()
        val name = month.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
        find("Look back at $name"); tap("Look back at $name")
        need("What you spent"); picture("back-1")
        tap("Next"); need("Most of it went to"); picture("back-2")
        tap("Next"); need("What changed the most"); picture("back-3")
        tap("Next"); need("Coffee"); picture("back-4")
        tap("Next"); need("What you kept"); picture("back-5")
        tap("Done"); assertFalse(there("What you kept"))
    }

    @Test fun theAmountOnTheReceiptCanBeTouched() {
        life(opening); show()
        write("lunch 9 bkash"); picture("typing-lights-up"); press("Save")
        tapLast("9\u00A0caps"); need("Winter coat".take(0) + "What happened"); picture("fix-amount")
        pad("5"); tap("Save")
        assertEquals(9_500L, latest().single().amount)
    }
}
private fun <T> androidx.compose.ui.semantics.SemanticsConfiguration.getOrNull(key: androidx.compose.ui.semantics.SemanticsPropertyKey<T>): T? = getOrElseNullable(key) { null
}
