package app.hishab

import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Kind
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A picture of every screen, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
class LookTest : Screens() {
    @Test fun sections() {
        usualLife()
        show()
        picture("1-home")
        history(); picture("2-history"); press("Back")
        tap("Money"); picture("3-money")
        tap("Insights"); picture("4-insights")
    }

    @Test @Config(qualifiers = "w393dp-h2100dp-xhdpi")
    fun wholeSections() {
        usualLife()
        show()
        picture("all-home")
        tap("Money"); picture("all-money")
        tap("Insights"); picture("all-insights")
    }

    /** Each palette on the three sections, to be compared side by side. */
    private fun palette(theme: Theme) {
        usualLife()
        show(theme)
        picture("theme-${theme.name.lowercase()}-1")
        tap("Money"); picture("theme-${theme.name.lowercase()}-2")
        tap("Insights"); picture("theme-${theme.name.lowercase()}-3")
    }
    @Test fun hearth() = palette(Theme.HEARTH)
    @Test fun dusk() = palette(Theme.DUSK)
    @Test fun bone() = palette(Theme.BONE)
    @Test fun saddleNight() = palette(Theme.SADDLE_NIGHT)
    @Test fun oxblood() = palette(Theme.OXBLOOD)
    @Test fun nightMarket() = palette(Theme.NIGHT_MARKET)

    @Test fun talking() {
        usualLife()
        show()
        write("bought a soda can for 5"); picture("talk-1-typing"); press("Save"); picture("talk-2-saved")
        say("got my salary 3000"); picture("talk-3-asks")
        say("1000 in cash and the rest in the bank"); picture("talk-4-portioned")
        say("foodpanda"); picture("talk-5-howmuch")
    }

    @Test fun pages() {
        usualLife()
        show()
        press("Number pad"); pad("250"); tapLast("Food"); picture("5-entry")
        tap("Move"); picture("5-entry-move")
        press("Close")
        tap("Money"); tap("Bank"); picture("6-place")
        press("Back")
        tap("Move money"); picture("6-move"); press("Back")
        tap("Add a place"); picture("6-place-new")
        press("Back")
        tap("Home"); press("Settings"); picture("7-settings")
        tap("Monthly bills"); picture("7-bills"); press("Back")
        tap("What you pay with"); picture("7-rules"); press("Back")
        tap("Home screen"); picture("7-arrange"); press("Back")
        tap("Backup"); picture("7-backup"); press("Back")
        press("Back")
        tap("Money"); find("Sam"); tap("Sam"); picture("3-person"); tap("Paid you back"); picture("3-person-repaid"); press("Close"); press("Back")
        tap("Home"); history(); tap("Sneakers"); picture("2-fix")
    }

    @Test fun firstTime() {
        show()
        picture("0-setup-0"); write("euro"); tap("Euro"); picture("0-setup-0b"); need("Count in Euro"); press("Clear"); find("US Dollar"); tap("US Dollar"); tap("Count in US Dollar")
        picture("0-setup-1")
        tap("Bank"); tap("Mobile wallet"); picture("0-setup-2")
        tap("Next"); pad("340"); picture("0-setup-3"); tap("Next"); pad("4100"); tap("Next"); tap("Nothing"); picture("0-setup-4")
        tap("Cash"); picture("0-setup-5")
    }

    /** The first page and the tour, caught at three moments each. None of them may look empty or unfinished. */
    private fun tour(name: String, currency: String = "USD") {
        life(opening, currency = currency, settings = mapOf(Store.NO to "")); show()
        for (n in 1..6) {
            picture("tour/$name-$n-a"); compose.mainClock.advanceTimeBy(2_600); picture("tour/$name-$n-b"); compose.mainClock.advanceTimeBy(3_300); picture("tour/$name-$n-c")
            tapLast(if (n < 6) "Next" else "Start")
        }
        need("You have")
    }
    @Test fun tourInDollars() = tour("usd")
    @Test fun tourInYen() = tour("jpy", "JPY")
    @Test fun tourInCaps() = tour("caps", "CAPS")
    @Test @Config(qualifiers = "w320dp-h533dp-hdpi", fontScale = 1.3f) fun tourOnALittlePhone() = tour("little")
    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi") fun tourOnATablet() = tour("tablet")
    @Test @Config(qualifiers = "w673dp-h841dp-xhdpi") fun tourOnAFoldable() = tour("fold")

    @Test @Config(qualifiers = "w320dp-h533dp-hdpi", fontScale = 1.3f)
    fun firstPageOnALittlePhone() { show(); picture("0-setup-little"); tap("Count in bottle caps"); need("Where do you keep money?") }

    /** The made-up life as a file, to put on a phone (see VoiceLab). */
    @Test fun seed() {
        clock = System.currentTimeMillis()
        val shift = clock - at(today, 21)
        life(usual.map { it.copy(at = it.at + shift / 86_400_000 * 86_400_000) }, everywhere, bills = bills.map { it.copy(next = java.time.LocalDate.now().plusDays(it.day.toLong() + 1)) })
        java.io.File("build/seed.json").writeText(kotlinx.coroutines.runBlocking { store.export()!! })
    }

    /** Someone has only cash, someone two wallets, someone gold, someone a dozen places. None of it may look empty. */
    @Test fun anyPlaces() {
        fun a(id: Long, name: String, type: AccountType) = app.hishab.core.Account(id, name, type)
        val mixes = listOf(
            listOf(cash), listOf(cash, a(5, "Gold", AccountType.THING)), listOf(cash, bkash, a(6, "Nagad", AccountType.WALLET)), listOf(cash, bank, savings, bkash, a(5, "Gold", AccountType.THING), a(7, "Visa", AccountType.CREDIT)),
            listOf(cash, bank, savings, bkash, a(5, "Gold", AccountType.THING), a(6, "Nagad", AccountType.WALLET), a(7, "Visa", AccountType.CREDIT), a(8, "City Bank Limited", AccountType.BANK), a(10, "Car money", AccountType.CASH), a(11, "PayPal", AccountType.WALLET), a(12, "Emergency fund", AccountType.SAVINGS)),
        )
        val which = System.getProperty("mix")?.toInt()
        val mix = mixes[which ?: 4]
        val ids = mix.map { it.id }.toSet()
        life(usual.filter { it.account in ids && (it.toAccount == null || it.toAccount in ids) } + listOf(Entry(Kind.OPENING, 240_000, 5, at = ago(80)), Entry(Kind.OPENING, 90_000, 6, at = ago(80)), Entry(Kind.EXPENSE, 4_200, 6, category = Category.FOOD, note = "dinner", at = ago(4)), Entry(Kind.EXPENSE, 31_000, 7, category = Category.SHOPPING, note = "headphones", at = ago(6)), Entry(Kind.OPENING, 125_000, 8, at = ago(80))).filter { it.account in ids }, mix)
        show(Theme.SADDLE, Tab.MONEY); picture("places-${mix.size}")
    }
    @Test fun onlyCash() { System.setProperty("mix", "0"); try { anyPlaces() } finally { System.clearProperty("mix") } }
    @Test fun cashAndGold() { System.setProperty("mix", "1"); try { anyPlaces() } finally { System.clearProperty("mix") } }
    @Test fun twoWallets() { System.setProperty("mix", "2"); try { anyPlaces() } finally { System.clearProperty("mix") } }
    @Test fun sixPlaces() { System.setProperty("mix", "3"); try { anyPlaces() } finally { System.clearProperty("mix") } }

    /** Every page for somebody who began a minute ago, and with one single loan. Nothing may look empty. */
    @Test fun dayOne() {
        life(listOf(Entry(Kind.OPENING, 34_000, 1, at = ago(0, 8)), Entry(Kind.OPENING, 410_000, 2, at = ago(0, 8))), listOf(cash, bank))
        show(); picture("one-home")
        tap("Money"); picture("one-money"); tap("Bank"); picture("one-place"); press("Back")
        tap("Insights"); picture("one-insights"); tap("Home")
        press("Settings"); tap("Backup"); picture("one-backup"); press("Back"); tap("Monthly bills"); picture("one-bills"); press("Back"); press("Back")
        say("lent Sam 5"); press("Close"); picture("one-lent")
        tap("Money"); find("Sam"); tap("Sam"); picture("one-person")
    }

    @Test fun night() {
        usualLife()
        show(Theme.HEARTH_NIGHT)
        picture("night-home")
        say("dinner 40 with bkash"); picture("night-saved")
        press("Close"); tap("Money"); picture("night-money")
        tap("Insights"); picture("night-insights")
    }

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f)
    fun smallPhoneBigLetters() {
        usualLife()
        show()
        picture("small-home")
        say("got my salary 3000"); picture("small-asks")
        press("Close")
        press("Number pad"); pad("250"); picture("small-entry"); press("Close")
        tap("Money"); picture("small-money")
        tap("Insights"); picture("small-insights")
    }
}

/** The widget, on something like a home screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
class WidgetTest : Screens() {
    @Test fun widget() {
        usualLife()
        val activity = compose.activity
        fun draw(name: String, views: android.widget.RemoteViews, wide: Int, tall: Int) {
            val view = views.apply(activity, android.widget.FrameLayout(activity))
            val spec = { n: Int -> android.view.View.MeasureSpec.makeMeasureSpec(n, android.view.View.MeasureSpec.EXACTLY) }
            view.measure(spec(wide), spec(tall)); view.layout(0, 0, wide, tall)
            val b = android.graphics.Bitmap.createBitmap(wide, tall, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(b).also { it.drawColor(0xFF8899AA.toInt()) })
            java.io.File("build/screens/$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        draw("widget", HomeWidget.sized(activity, state(), chips = true, line = false), 720, 330)
        draw("widget-low", HomeWidget.sized(activity, state(), chips = false, line = false), 720, 180)
        draw("widget-tall", HomeWidget.sized(activity, state(), chips = true, line = true), 720, 520)
        draw("widget-small", android.widget.RemoteViews(activity.packageName, R.layout.widget_small), 160, 160)
        HomeWidget.views(activity, state())
    }
}
