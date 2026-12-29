package app.hishab

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.isSpecified
import app.hishab.core.Kind
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every feature in every theme. One long walk through the whole app, and on every screen three things are measured
 * that are easy to miss in a picture: can every word be read on what is really behind it, is anything cut off, and
 * is everything that can be touched big enough for a finger.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
class ThemesTest : Screens() {
    @Test fun saddle() = walk(Theme.SADDLE)
    @Test fun hearth() = walk(Theme.HEARTH)
    @Test fun dusk() = walk(Theme.DUSK)
    @Test fun bone() = walk(Theme.BONE)
    @Test fun saddleNight() = walk(Theme.SADDLE_NIGHT)
    @Test fun hearthNight() = walk(Theme.HEARTH_NIGHT)
    @Test fun oxblood() = walk(Theme.OXBLOOD)
    @Test fun nightMarket() = walk(Theme.NIGHT_MARKET)

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f)
    fun smallPhoneByDay() = walk(Theme.SADDLE, "small-", Sizing.LARGE)

    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f)
    fun smallPhoneByNight() = walk(Theme.HEARTH_NIGHT, "small-")

    private val wrong = linkedSetOf<String>()
    private var folder = ""

    private fun walk(theme: Theme, size: String = "", sizing: Sizing = Sizing.NORMAL) {
        folder = "themes/$size${theme.name.lowercase()}"
        usualLife(mapOf(Settings.SIZE to sizing.name))
        show(theme)

        // A part that breaks is written down, and the walk goes on from the home screen.
        fun part(name: String, steps: () -> Unit) {
            try { steps() } catch (e: Throwable) {
                wrong += "$name BROKE: ${e.message.orEmpty().lines().take(2).joinToString(" ")} at ${e.stackTrace.firstOrNull { "ThemesTest" in it.fileName.orEmpty() && "walk" in it.methodName }?.lineNumber}"
                look("broke-$name")
                repeat(5) { if (!there("You have")) { compose.activity.onBackPressedDispatcher.onBackPressed(); settle() } }
            }
        }
        part("home") {
        // Home: the month before and ahead, hiding, and everything the text box answers with.
        look("home")
        val graph = compose.onNodeWithContentDescription("Any day of the month")
        graph.performTouchInput { click(centerRight - Offset(width * 0.7f, 0f)) }; look("home-before"); need("You had")
        graph.performTouchInput { click(centerRight - Offset(width * 0.1f, 0f)) }; look("home-ahead"); need("You'd have")
        tap("Back to today")
        press("Hide my money"); look("home-hidden"); press("Show my money")
        write("coffee 4.50"); look("typing"); press("Save"); look("saved"); need("Saved")
        val before = state().summary.total
        say("got 3000 from a client"); look("asked"); if (there("Where did")) tapLast("Bank"); look("answered")
        assertEquals(before + 300_000, state().summary.total)
        say("undo"); say("bought some stuff"); look("how-much"); leave()
        say("how much did i spend on food"); look("question"); leave()
        say("good morning"); look("lost"); leave()
        say("dinner 80 with sam split it"); look("shared"); assertEquals(2, latest(2).count { it.kind == Kind.LEND || it.kind == Kind.EXPENSE }); leave()

        }
        part("pad") {
        // The number pad, all the ways in.
        press("Number pad"); look("pad-empty"); pad("250"); tapLast("Food"); look("pad")
        tap("Move"); look("pad-move"); leave()

        }
        part("money") {
        // Money: places, moving, people, other people's money.
        tapLast("Money"); look("money")
        tap("Bank"); look("place"); press("Back")
        tap("Move money"); look("move"); press("Back")
        tap("Add a place"); look("place-new"); press("Back")
        tap("Lend"); look("lend"); leave()
        tap("Borrow"); look("borrow"); leave()
        find("Sam"); look("money-people"); tap("Sam"); look("person"); tap("Paid you back"); look("person-paid"); leave(); press("Back")
        find("Prize money"); tap("Prize money"); look("pot"); tapLast("Move money"); look("pot-move"); press("Back"); press("Back")
        up(); top(); drag("Bank", "Cash"); look("dragged"); press("Back")

        }
        part("insights") {
        // Insights: the wheel, a kind of spending, everything below.
        // The tabs are away while reading on. A little way back, and they are there.
        up(); tapLast("Insights"); look("insights")
        compose.onNodeWithContentDescription("What it went on").performTouchInput { click(center + Offset(width * 0.4f, 0f)) }; look("wheel")
        for (i in 1..4) { down(); look("insights-$i") }

        }
        part("history") {
        // What was written down: finding, changing, removing.
        up(); tapLast("Home"); top(); history(); look("history"); write("sneakers"); look("search")
        compose.onNode(hasSetTextAction()).performTextReplacement("zzzz"); look("search-none")
        compose.onNode(hasSetTextAction()).performTextReplacement("sneakers"); settle()
        compose.onAllNodes(hasText("Sneakers") and hasClickAction())[0].performTouchInput { click() }; look("fix"); leave(); leave()

        }
        part("settings") {
        // Settings, every page.
        up(); top(); press("Settings"); look("settings"); down(); look("settings-more"); up()
        for (page in listOf("What you pay with", "Monthly bills", "Home screen", "Backup", "Currency")) { tap(page); look("settings-" + page.lowercase().replace(' ', '-')); press("Back") }
        tap("Budget"); look("budget-1"); tap("Next"); look("budget-2"); tap("Next"); look("budget-choose"); tap("Use this"); need("Each month"); look("budget"); down(); look("budget-more"); find("Set one"); tap("Set one"); tap("Food"); look("budget-limit"); tap("Set this limit"); look("budget-limits"); press("Back"); find("Save for something"); tap("Save for something"); write("Laptop"); pad("900"); look("goal-new"); tap("Save"); find("Laptop"); look("budget-goal"); up(); press("Back")
        press("Back"); need("Today"); find("Your plan"); look("home-budget"); find("You can spend"); tap("You can spend"); look("home-spend"); press("Close"); find("At this pace"); tap("At this pace"); look("home-end"); press("Close"); find("Spent"); tap("Spent"); look("home-spent"); press("Close")
        }

        java.io.File("build/screens/$folder/problems.txt").writeText(wrong.joinToString("\n"))
        if (wrong.isNotEmpty()) throw AssertionError("$folder: ${wrong.size} things\n" + wrong.joinToString("\n"))
    }

    /** Whatever way out a screen offers: a cross, an arrow, or emptying the text box. */
    private fun leave() {
        fun has(label: String) = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty()
        if (has("Clear")) press("Clear")
        if (has("Close")) press("Close") else if (has("Back")) press("Back")
    }

    private fun up() { compose.onAllNodes(androidx.compose.ui.test.hasScrollAction())[0].performTouchInput { down(center - Offset(0f, height * 0.3f)); repeat(10) { moveBy(Offset(0f, height * 0.06f)); advanceEventTime(30) }; up() }; settle() }
    private fun down() { compose.onAllNodes(androidx.compose.ui.test.hasScrollAction())[0].performTouchInput { down(center + Offset(0f, height * 0.3f)); repeat(10) { moveBy(Offset(0f, -height * 0.06f)); advanceEventTime(30) }; up() }; settle() }

    private fun drag(from: String, to: String) {
        fun middle(name: String) = compose.onAllNodes(hasText(name) and hasClickAction())[0].fetchSemanticsNode().boundsInRoot.center
        val a = middle(from); val b = middle(to)
        compose.onAllNodes(hasText(from) and hasClickAction())[0].performTouchInput {
            down(center); advanceEventTime(700); repeat(10) { moveBy((b - a) / 10f); advanceEventTime(20) }; up()
        }
        settle(); assertTrue("dragging $from to $to", there("Move money"))
    }

    private fun look(name: String) {
        settle()
        val view = compose.activity.window.decorView
        val shot = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        java.io.File("build/screens/$folder").mkdirs()
        java.io.File("build/screens/$folder/$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val unit = view.resources.displayMetrics.density
        val nodes = generateSequence(listOf(compose.onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true).fetchSemanticsNodes().last())) { all -> all.filterNot { it.config.isClearingSemantics }.flatMap { it.children }.ifEmpty { null } }.flatten().toList()
        for (n in nodes) { words(name, n, shot, unit); touch(name, n, view.width, view.height, unit) }
    }

    private fun words(screen: String, n: SemanticsNode, shot: Bitmap, unit: Float) {
        val laid = mutableListOf<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }.firstOrNull() ?: return
        val text = laid.layoutInput.text.text.trim()
        val box = n.boundsInRoot
        if (text.none { it.isLetterOrDigit() } || box.width < 4 || box.height < laid.size.height * 0.9f) return // scrolled half out of sight
        val style = laid.layoutInput.style
        // One line that is wider than its room, or an ending that became dots.
        val clipped = laid.layoutInput.maxLines == 1 && laid.multiParagraph.maxIntrinsicWidth > laid.size.width + 2 * unit
        if (clipped || laid.multiParagraph.didExceedMaxLines || (0 until laid.lineCount).any { laid.isLineEllipsized(it) }) wrong += "$screen: “$text” is cut off"
        val ink = style.color.takeIf { it.isSpecified } ?: return
        val pixels = HashMap<Int, Int>()
        for (y in box.top.toInt().coerceAtLeast(0) until box.bottom.toInt().coerceAtMost(shot.height)) for (x in box.left.toInt().coerceAtLeast(0) until box.right.toInt().coerceAtMost(shot.width)) pixels.merge(shot.getPixel(x, y), 1, Int::plus)
        // Something else is on top of it.
        if (pixels.keys.none { near(it, ink.toArgb()) }) return
        val behind = Color(pixels.filterKeys { !near(it, ink.toArgb()) }.maxByOrNull { it.value }?.key ?: return)
        val big = style.fontSize.isSpecified && style.fontSize.value >= 18
        val contrast = (maxOf(ink.luminance(), behind.luminance()) + 0.05f) / (minOf(ink.luminance(), behind.luminance()) + 0.05f)
        if (contrast < (if (big) 3f else 4.45f)) wrong += "$screen: “$text” is hard to read, ${"%.1f".format(contrast)}"
    }

    private fun near(a: Int, b: Int) = abs((a shr 16 and 255) - (b shr 16 and 255)) + abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255)) < 24

    private fun touch(screen: String, n: SemanticsNode, width: Int, height: Int, unit: Float) {
        if (n.config.getOrNull(SemanticsActions.OnClick) == null) return
        val box = n.touchBoundsInRoot
        if (box.width <= 0 || box.height <= 0 || box.top <= 0 || box.left <= 0 || box.right >= width || box.bottom >= height || n.boundsInRoot.height < n.size.height || n.boundsInRoot.width < n.size.width) return
        val name = n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text ?: n.children.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text } ?: "?"
        if (minOf(box.width, box.height) < 43.5f * unit) wrong += "$screen: “$name” is small to touch, ${(box.width / unit).toInt()} by ${(box.height / unit).toInt()}"
    }
}
