package app.hishab.core

import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

class RolesTest {
    /** Read here exactly as where it was taught, the numbers and the things. The file is written by tools/words/roles/net.py. */
    @Test fun theSameAsWhereItLearned() {
        val lines = javaClass.getResourceAsStream("/net-check.txt")!!.bufferedReader().readLines().filter { " => " in it }
        assertTrue(lines.size > 120)
        val wrong = lines.mapNotNull { l ->
            val text = l.substringBeforeLast(" => "); val (sums, things) = l.substringAfterLast(" => ").split(" | ").let { it[0] to it.getOrElse(1) { "" } }
            val got = Roles.learned!!.of(text); val seen = Roles.learned!!.things(text).map { it.third }
            val same = sums.split(" ").let { w -> w.size == got.size && w.zip(got).all { (a, b) -> val (v, r, p) = a.split(":"); abs(v.toDouble() - b.value) < 0.01 && (r[0] == b.role && abs(p.toDouble() - b.sure) < 0.02) } }
            // The words that are no number, one after the other.
            val want = things.split(" ").mapNotNull(String::toDoubleOrNull)
            if (same && seen.all { s -> want.any { abs(it - s) < 0.03 } }) null else "$text\n   want $sums\n   got  ${got.joinToString(" ") { "${it.value}:${it.role}:${"%.3f".format(it.sure)}" }}"
        }
        // A few sentences hold something the two sides cut in different places.
        assertTrue("${wrong.size} of ${lines.size}\n" + wrong.take(12).joinToString("\n"), wrong.size <= lines.size / 40)
    }
}
