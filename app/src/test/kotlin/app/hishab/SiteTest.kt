package app.hishab

import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Kind
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pictures on the website, and the same made-up life as a file for the phone that is recorded. In bottle caps, from nowhere in particular. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class SiteTest : Screens() {
    private val places = listOf(cash, bank, savings, Account(4, WALLET, AccountType.WALLET), Account(5, "Gold", AccountType.THING), prizes)
    private val made by lazy {
        fun buy(ago: Int, hour: Int, amount: Long, from: Long, kind: Category, what: String) = Entry(Kind.EXPENSE, amount, from, category = kind, note = what, at = ago(ago, hour), picked = true)
        (usual.map { if (it.note == "foodpanda") it.copy(note = "pizza") else it } + listOf(
            Entry(Kind.OPENING, 240_000, 5, at = ago(80, 8)),
            buy(4, 11, 1_200, 2, Category.HEALTH, "medicine"), buy(18, 11, 6_000, 2, Category.HEALTH, "dentist"), buy(9, 19, 2_400, 4, Category.FUN, "cinema"),
            buy(6, 15, 2_800, 2, Category.SHOPPING, "book"), buy(1, 20, 3_400, 2, Category.FOOD, "sushi"), buy(11, 16, 3_500, 1, Category.GIVING, "birthday gift"),
        )).sortedBy { it.at }
    }
    private fun lived() = life(made, places, bills = bills)
    private fun shot(name: String) = picture("site/$name")

    private fun look(theme: Theme) { lived(); show(theme); shot("theme-${theme.name.lowercase()}") }
    @Test fun saddle() = look(Theme.SADDLE)
    @Test fun hearth() = look(Theme.HEARTH)
    @Test fun dusk() = look(Theme.DUSK)
    @Test fun bone() = look(Theme.BONE)
    @Test fun saddleNight() = look(Theme.SADDLE_NIGHT)
    @Test fun hearthNight() = look(Theme.HEARTH_NIGHT)
    @Test fun oxblood() = look(Theme.OXBLOOD)
    @Test fun nightMarket() = look(Theme.NIGHT_MARKET)

    @Test fun pages() {
        lived()
        show()
        shot("home")
        tap("Money"); shot("money")
        find("Sam"); tap("Sam"); shot("person"); press("Back")
        tap("Insights"); shot("insights")
        tap("Home"); press("Number pad"); pad("12"); tapLast("Food"); shot("entry"); press("Close")
        press("Settings"); tap("Sections"); shot("sections"); press("Back"); press("Back")
        press("Settings"); tap("Budget"); tap("Next"); tap("Next"); shot("budget-choose"); press("Back"); press("Back"); press("Back"); press("Back"); tap("Home"); say("save 300 a month"); press("Close"); press("Settings"); tap("Budget"); shot("budget"); find("Stop using it"); tap("Stop using it"); press("Back")
        tap("Insights"); find("Your week"); tapLast("Open the report"); shot("week"); press("Back"); tap("Home")
        say("lunch 12, bus 2 and lent Maya 20"); shot("saved")
    }

    /** The same life, moved to end today. */
    @Test fun seed() {
        clock = System.currentTimeMillis()
        val days = (clock - at(today, 21)) / 86_400_000
        life(made.map { it.copy(at = it.at + days * 86_400_000) }, places, bills = bills.map { it.copy(next = java.time.LocalDate.now().plusDays(it.day.toLong() + 1)) })
        java.io.File("build/site-seed.json").writeText(runBlocking { store.export()!! })
    }
}
