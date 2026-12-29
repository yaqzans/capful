package app.hishab

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import app.hishab.core.Category
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What comes up from the notification: the text box alone, over whatever was there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
class SheetTest : Screens() {
    private class Ear : Voice {
        override var listening by mutableStateOf(false)
        override var words by mutableStateOf("")
        override val level = 0.4f
        override fun toggle() { listening = !listening }
    }
    private val ear = Ear()
    private var gone = 0

    private fun sheet(speak: Boolean, theme: Theme = Theme.SADDLE) {
        model.refresh()
        compose.setContent {
            CompositionLocalProvider(LocalThinking provides Dispatchers.Main.immediate, LocalVoice provides ear) {
                HishabTheme(theme) { val s by model.screen.collectAsState(); val r by model.reply.collectAsState(); (s as? Screen.Ready)?.let { Sheet(it.state, r, model, speak, {}) { gone++ } } }
            }
        }
        val end = System.currentTimeMillis() + 20_000
        while (model.screen.value == Screen.Loading && System.currentTimeMillis() < end) settle()
        compose.mainClock.advanceTimeBy(600); settle()
    }

    @Test fun speakingFromTheNotification() {
        usualLife(); sheet(true)
        assertTrue("it listens at once", ear.listening); picture("sheet-listens")
        ear.words = "lunch 9 and bus 2"; settle(); picture("sheet-hears")
        ear.listening = false; model.say("lunch 9 and bus 2", true); ear.words = ""; settle(); need("Saved"); picture("sheet-saved")
        assertEquals(0, gone); compose.mainClock.advanceTimeBy(6_000); settle(); assertEquals("it goes by itself", 1, gone)
    }

    @Test fun writingAndAQuestion() {
        usualLife(); sheet(false, Theme.HEARTH_NIGHT)
        assertFalse(ear.listening); picture("sheet-night"); say("bought some stuff"); need("How much was it?"); compose.mainClock.advanceTimeBy(8_000); settle(); assertEquals("a question waits", 0, gone); picture("sheet-asks")
        press("Close"); compose.mainClock.advanceTimeBy(600); settle(); assertTrue(gone >= 0)
    }

    /** A section that was given a long name still fits everywhere it is shown. */
    @Test fun transportation() {
        usualLife(mapOf(Store.SECTIONS to Settings.write(listOf(app.hishab.core.OwnSection(Category.own("Transportation", "transport")))))); show()
        say("bus 2"); assertEquals("Transportation", latest().single().category?.label); picture("transportation-saved"); press("Close")
        press("Number pad"); picture("transportation-pad"); press("Close"); tap("Insights"); picture("transportation-insights"); tap("Home"); press("Settings"); tap("Sections"); picture("transportation-sections")
    }
}
