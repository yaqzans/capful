package app.hishab

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Nothing may blend into what it lies on, in any look. Measured, because looking at it missed it again and again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ColoursTest {
    @Test fun nothingBlends() {
        val wrong = mutableListOf<String>()
        fun need(theme: Theme, what: String, far: Float, least: Float) { if (far < least) wrong += "${theme.label}: $what is only %.3f away".format(far) }
        for (t in Theme.entries) {
            val c = t.colors
            if (c.shades.size < 12) wrong += "${t.label}: only ${c.shades.size} colours for sections"
            c.shades.drop(1).forEachIndexed { i, (s, _) -> c.grounds.forEach { g -> if (!clear(s, g)) wrong += "${t.label}: section ${i + 1} runs into its ground" } }
            for (a in 0 until 9) for (b in 0 until a) need(t, "section $a next to $b", away(c.shades[a].first, c.shades[b].first), if (t == Theme.BONE) 0.04f else 0.06f)
            c.places.forEachIndexed { i, (p, _) -> need(t, "place $i on the page", away(p, c.hero), 0.1f) }
            for (a in 0 until 6) for (b in 0 until a) need(t, "place $a next to $b", away(c.places[a].first, c.places[b].first), 0.08f)
            c.calm.forEachIndexed { i, (p, _) -> c.grounds.forEach { g -> need(t, "big button $i on its ground", away(p, g), 0.1f) } }
            for (a in c.calm.indices) for (b in 0 until a) need(t, "big button $a next to $b", away(c.calm[a].first, c.calm[b].first), 0.08f)
            if (c.calm.size < 3) wrong += "${t.label}: too few calm colours"
            need(t, "a card on the page", away(c.field, if (t.night) c.ground else c.soft), 0.065f); need(t, "a button on a card", away(c.soft, c.field), 0.065f)
            need(t, "a card on the coloured top", away(c.raised().ground, c.hero), 0.065f)
            // The keys of the lock, and what is written on them.
            val (key, quiet, strong) = c.lockKeys(); val ink = if (c.hero.luminance() < 0.2f) c.hero else c.field
            need(t, "a key of the lock", away(key, c.hero), 0.065f); need(t, "the Forgot key", away(quiet, c.hero), 0.03f); need(t, "the dark key", away(strong, c.hero), 0.15f)
            for ((what, a, on) in listOf(Triple("a number", c.onHero, key), Triple("Forgot", c.onHero, quiet), Triple("PIN", ink, strong))) { val (x, y) = listOf(a.luminance(), on.luminance()).sortedDescending(); if ((x + 0.05f) / (y + 0.05f) < 4.5f) wrong += "${t.label}: $what on its key of the lock" }
            need(t, "the area of the month", away(c.heroArea, c.hero), 0.085f); need(t, "the bars on the area", away(c.heroBar, c.heroArea), 0.12f)
            need(t, "the bars to come", away(c.heroSoon, c.hero), 0.12f); need(t, "the strip", away(c.heroDeep, c.hero), 0.07f)
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** One look flows into another, and at every moment of that there is a colour for everything. An empty list closed the app once. */
    @Test fun halfwayBetweenTwoLooks() {
        for (a in Theme.entries) for (b in Theme.entries) for (t in listOf(0.01f, 0.2f, 0.5f, 0.8f, 0.99f)) {
            val c = a.colors.toward(b.colors, t)
            for (x in listOf(c, c.page(), c.raised())) assertTrue("${a.label} to ${b.label} at $t", x.shades.size >= 12 && x.places.size >= 6 && x.calm.size == 3)
        }
    }

    /** The palettes as the website uses them (docs/site.py). */
    @Test fun palettesForTheWebsite() {
        fun hex(c: androidx.compose.ui.graphics.Color) = "\"#%06X\"".format(c.toArgb() and 0xFFFFFF)
        val all = Theme.entries.joinToString(",\n") { t ->
            val c = t.colors; val page = c.page(); val card = if (t.night) c.raised().ground else c.field
            val name = t.label + if (t.night && Theme.entries.count { it.label == t.label } > 1) " night" else ""
            val one = mapOf("case" to page.ground, "key" to card, "low" to if (t.night) c.hero else c.ground, "line" to page.line, "text" to c.text, "dim" to c.dim, "touch" to c.touch, "ontouch" to c.onTouch, "hero" to c.hero, "onhero" to c.onHero, "herodim" to c.heroDim, "good" to c.good)
            """{"id":"${t.name.lowercase()}","name":"$name","night":${t.night},""" + one.entries.joinToString(",") { (k, v) -> "\"$k\":${hex(v)}" } +
                ""","parts":[${c.shades.take(12).joinToString(",") { hex(it.first) }}],"inks":[${c.shades.take(12).joinToString(",") { hex(it.second) }}]}"""
        }
        java.io.File("build/palettes.json").writeText("[$all]")
    }
}
