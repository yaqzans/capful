package app.hishab

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole app from the very first start, on the oldest Android it promises, on some in between, and on screens of every shape. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VersionsTest : Screens() {
    private fun walk(name: String) {
        show()
        picture("versions/$name-1-start"); tap("Count in bottle caps"); tap("Bank"); tap("Next"); pad("50"); tap("Next"); pad("1200"); tap("Next"); tap("Cash")
        settle(); picture("versions/$name-1-tour"); tapLast("Next"); compose.mainClock.advanceTimeBy(2_000); tapLast("Skip"); settle(); picture("versions/$name-1-settings"); tap("Got it")
        need("You have"); say("lunch 12, bus 2 and lent Sam 20"); picture("versions/$name-2-said"); press("Close")
        press("Number pad"); pad("5"); tapLast("Food"); picture("versions/$name-3-pad"); saveIt()
        tap("Money"); picture("versions/$name-4-money"); tap("Insights"); picture("versions/$name-5-insights")
        tap("Home"); press("Settings"); picture("versions/$name-6-settings"); tap("Backup"); need("Backup"); press("Back"); press("Back")
        history(); picture("versions/$name-7-history")
        org.junit.Assert.assertEquals(1_211_00L, state().summary.accounts.values.sum())
    }
    private companion object { const val USUAL = "w393dp-h852dp-xhdpi" }

    @Test @Config(sdk = [26], qualifiers = USUAL) fun android8() = walk("8")
    @Test @Config(sdk = [29], qualifiers = USUAL) fun android10() = walk("10")
    @Test @Config(sdk = [31], qualifiers = USUAL) fun android12() = walk("12")
    @Test @Config(sdk = [34], qualifiers = USUAL) fun android14() = walk("14")

    @Test @Config(sdk = [36], qualifiers = "w320dp-h480dp-mdpi") fun aVeryLittleOldPhone() = walk("tiny")
    @Test @Config(sdk = [36], qualifiers = "w360dp-h640dp-hdpi", fontScale = 1.5f) fun hugeLetters() = walk("huge-letters")
    @Test @Config(sdk = [36], qualifiers = "w412dp-h1004dp-xxhdpi") fun aVeryLongPhone() = walk("long")
    @Test @Config(sdk = [36], qualifiers = "w673dp-h841dp-xhdpi") fun aFoldableOpen() = walk("fold")
    @Test @Config(sdk = [36], qualifiers = "w800dp-h1280dp-xhdpi") fun aTablet() = walk("tablet")
    @Test @Config(sdk = [36], qualifiers = "w960dp-h600dp-land-xhdpi") fun aTabletOnItsSide() = walk("side")
    @Test @Config(sdk = [36], qualifiers = "ldrtl-w393dp-h852dp-xhdpi") fun aPhoneThatReadsFromTheRight() = walk("rtl")
}
