package app.hishab

import androidx.compose.ui.test.performTouchInput
import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Bill
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Every
import app.hishab.core.Kind
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.robolectric.Shadows.shadowOf

/**
 * The real app on a made-up phone: the real store, the real conversation, the real screens. Tests touch
 * and type like a person would, and save pictures to app/build/screens. All data is made up.
 */
abstract class Screens {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    protected val zone = ZoneOffset.UTC
    protected val today: LocalDate = LocalDate.of(2027, 1, 15) // a Friday
    protected var clock = today.atTime(21, 30).toInstant(zone).toEpochMilli()
    private lateinit var database: HishabDatabase
    protected lateinit var store: Store
    protected lateinit var model: HomeViewModel

    protected val cash = Account(1, "Cash", AccountType.CASH)
    protected val bank = Account(2, "Bank", AccountType.BANK)
    protected val savings = Account(3, "Savings", AccountType.SAVINGS)
    protected val bkash = Account(4, "bKash", AccountType.WALLET)
    protected val prizes = Account(9, "Prize money", AccountType.HELD)

    @Before fun open() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Thinking.on = Dispatchers.Unconfined
        val app = ApplicationProvider.getApplicationContext<Application>()
        database = Room.inMemoryDatabaseBuilder(app, HishabDatabase::class.java).allowMainThreadQueries().build()
        store = Store(database) { clock }
        Store.use(store)
        model = HomeViewModel(app)
    }

    @After fun shut() = database.close()

    protected fun at(day: LocalDate, hour: Int = 12) = day.atTime(hour, 0).toInstant(zone).toEpochMilli()
    protected fun ago(days: Int, hour: Int = 12) = at(today.minusDays(days.toLong()), hour)

    /** Fills the app as if it had been used. */
    protected fun life(entries: List<Entry>, accounts: List<Account> = listOf(cash, bank, savings, bkash), currency: String = "CAPS", bills: List<Bill> = emptyList(), settings: Map<String, String> = emptyMap()) = runBlocking {
        val dao = database.dao()
        dao.insertAccounts(accounts.map { AccountRow(it.id, it.name, it.type) })
        dao.insert(entries.map { EntryRow(0, it.at, it.kind, it.amount, it.account, it.toAccount, it.fee, it.paidBack, it.paidBackAccount, it.category, it.person, it.note, it.picked) })
        bills.forEach { store.setBill(it) }
        // The hints have a test of their own.
        (mapOf(Store.NO to "tour|tip.home|tip.ask|tip.money|tip.wheel|peek.settings|budget") + settings + ("currency" to currency)).forEach { (k, v) -> store.set(k, v) }
    }

    protected val opening = listOf(
        Entry(Kind.OPENING, 34_000, 1, at = ago(80, 8)), Entry(Kind.OPENING, 410_000, 2, at = ago(80, 8)), Entry(Kind.OPENING, 50_000, 3, at = ago(80, 8)), Entry(Kind.OPENING, 32_000, 4, at = ago(80, 8)),
    )

    /** Eleven weeks of an ordinary life. */
    protected val usual: List<Entry> by lazy {
        val r = Random(4)
        buildList {
            addAll(opening)
            fun buy(ago: Int, hour: Int, amount: Long, account: Long, kind: Category, note: String) = add(Entry(Kind.EXPENSE, amount, account, category = kind, note = note, at = ago(ago, hour), picked = true))
            for (d in 79 downTo 0) {
                val weekday = today.minusDays(d.toLong()).dayOfWeek.value
                if (weekday <= 5) { buy(d, 8, 150, 1, Category.TRANSPORT, "bus"); buy(d, 18, 150, 1, Category.TRANSPORT, "bus") }
                if (r.nextInt(10) < 7) buy(d, 10, 450, 1, Category.FOOD, "coffee")
                if (weekday <= 5) buy(d, 13, 700L + r.nextInt(6) * 50, 1, Category.FOOD, "lunch")
                if (weekday == 6) buy(d, 17, 5_200L + r.nextInt(20) * 100, 2, Category.FOOD, "groceries")
                if (weekday == 5 && d > 0) buy(d, 20, 1_900L + r.nextInt(8) * 100, 4, Category.FOOD, "foodpanda")
                if (r.nextInt(12) == 0) buy(d, 16, 2_500L + r.nextInt(40) * 100, 2, Category.SHOPPING, listOf("shirt", "headphones", "book", "gift wrap").random(r))
                val day = today.minusDays(d.toLong()).dayOfMonth
                if (day == 1) buy(d, 9, 60_000, 2, Category.BILLS, "rent")
                if (day == 5) buy(d, 9, if (d < 30) 1_500 else 1_200, 2, Category.BILLS, "Netflix")
                if (day == 7) buy(d, 9, 3_500, 2, Category.BILLS, "internet")
                if (day == 28) add(Entry(Kind.INCOME, 210_000, 2, note = "salary", at = ago(d, 9), picked = true))
                if (day == 2 || day == 16) add(Entry(Kind.TRANSFER, 25_000, 2, toAccount = 1, at = ago(d, 11), picked = true))
            }
            add(Entry(Kind.LEND, 4_000, 1, person = "Sam", at = ago(40), note = "")); add(Entry(Kind.LEND, 2_500, 1, person = "Maya", at = ago(3)))
            add(Entry(Kind.BORROW, 10_000, 1, person = "Leo", at = ago(12))); add(Entry(Kind.EXPENSE, 6_200, 2, category = Category.SHOPPING, note = "sneakers", at = ago(0, 15), picked = true))
            add(Entry(Kind.HELD_IN, 500_000, 9, at = ago(9))); add(Entry(Kind.HELD_OUT, 150_000, 9, person = "Ali", at = ago(6)))
            add(Entry(Kind.TRANSFER, 20_000, 2, toAccount = 3, at = ago(8), picked = true))
            add(Entry(Kind.EXPENSE, 7_800, 1, category = Category.FUN, note = "concert", at = ago(2, 20), picked = true)); add(Entry(Kind.EXPENSE, 1_500, 1, category = Category.GIVING, person = "Nana", at = ago(5)))
        }.sortedBy { it.at }
    }
    protected val everywhere = listOf(cash, bank, savings, bkash, prizes)
    protected val bills = listOf(
        Bill("Rent", 60_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 2, 1)), Bill("Netflix", 1_500, 2, Category.FUN, Every.MONTH, LocalDate.of(2027, 2, 5)), Bill("Internet", 3_500, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 2, 7)),
    )
    protected fun usualLife(settings: Map<String, String> = emptyMap()) = life(usual, everywhere, bills = bills, settings = settings)

    private object FakeVoice : Voice {
        override val listening = false
        override val words = ""
        override val level = 0f
        override fun toggle() = Unit
    }

    protected fun show(theme: Theme = Theme.SADDLE, tab: Tab = Tab.HOME, voice: Voice? = FakeVoice) {
        model.refresh()
        compose.setContent {
            CompositionLocalProvider(LocalThinking provides Dispatchers.Main.immediate, LocalVoice provides voice) {
                val screen by model.screen.collectAsState()
                HishabTheme(theme, sizing = (screen as? Screen.Ready)?.state?.settings?.sizing ?: Sizing.NORMAL) {
                    val reply by model.reply.collectAsState()
                    when (val s = screen) {
                        is Screen.Ready -> AppScreen(s.state, reply, model, "BDT", start = tab)
                        Screen.Welcome -> SetupScreen(onDone = model::setUp)
                        Screen.Loading -> Unit
                    }
                }
            }
        }
        val patience = System.currentTimeMillis() + 20_000
        while (model.screen.value == Screen.Loading) { settle(); check(System.currentTimeMillis() < patience) { "Never finished loading" } }
        settle()
    }

    /** Lets the store, the conversation and the animations finish. */
    protected fun settle() {
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(25)
        }
        compose.waitForIdle()
    }
    protected fun state() = runBlocking { store.state.first()!! }
    protected fun balance(a: Account) = state().summary.accounts[a.id] ?: 0
    protected fun latest(n: Int = 1) = state().entries.sortedByDescending { it.id }.take(n)

    private fun node(text: String): SemanticsNodeInteraction = compose.onAllNodesWithText(text)[0]
    protected fun there(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    protected fun need(text: String) { if (!there(text)) throw AssertionError("“$text” is not on the screen") }
    /** For what takes a moment, like putting fifty entries somewhere else. */
    protected fun waitFor(text: String) { val end = System.currentTimeMillis() + 10_000; while (!there(text) && System.currentTimeMillis() < end) settle(); need(text) }
    protected fun find(text: String) { compose.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText(text)); settle() }
    /** The tabs are away while reading on. A person goes back up a little to get them. */
    private fun tabsBack(text: String) {
        if (Tab.entries.any { it.label == text } && compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty())
            compose.onAllNodes(hasScrollToNodeAction())[0].performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 14f)); advanceEventTime(30) }; up() }.also { settle() }
    }
    protected fun tap(text: String) { tabsBack(text); node(text).let { runCatching { it.performScrollTo() }; settle(); it.performClick() }; settle() }

    /** The last one, for when a screen on top has the same words as the one under it. */
    protected fun tapLast(text: String) { tabsBack(text); compose.onAllNodesWithText(text).let { it[it.fetchSemanticsNodes().lastIndex] }.let { runCatching { it.performScrollTo() }; it.performClick() }; settle() }
    /** The button at the bottom of the number pad: "Save 5 for Food". */
    protected fun saveIt() { compose.onAllNodes(hasText("Save", substring = true) and androidx.compose.ui.test.hasClickAction()).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick(); settle() }
    private fun exists(label: String) = compose.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty()
    protected fun press(what: String) {
        // A receipt has "Done", and the short "Saved" goes by itself.
        val label = if (what == "Close" && !exists("Close")) "Done" else what
        if (label == "Done" && !exists("Done")) return
        compose.onAllNodes(hasContentDescription(label)).let { it[it.fetchSemanticsNodes().lastIndex] }.let { runCatching { it.performScrollTo() }; settle(); it.performClick() }; settle()
    }
    protected fun top() { compose.onAllNodes(hasScrollToNodeAction())[0].performScrollToIndex(0); settle() }
    protected fun pad(keys: String) = keys.forEach { tapLast(it.toString()) }
    protected fun write(text: String, field: Int = 0) { compose.onAllNodes(hasSetTextAction())[field].performTextInput(text); settle() }

    /** Everything that was written down is one touch from the home screen. */
    protected fun history() { find("See all"); tap("See all") }

    /** Types into the text box and sends it. */
    protected fun say(text: String) { write(text); press("Save") }
    protected fun picture(name: String) { settle(); compose.onRoot().captureRoboImage("build/screens/$name.png") }

}
