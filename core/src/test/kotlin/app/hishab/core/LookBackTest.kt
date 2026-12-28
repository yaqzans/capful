package app.hishab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class LookBackTest {
    private val zone = ZoneId.of("UTC")
    private fun on(day: String, note: String, amount: Long, category: Category? = Category.FOOD, kind: Kind = Kind.EXPENSE) =
        Entry(kind, amount, 1, category = if (kind == Kind.EXPENSE) category else null, note = note, at = LocalDate.parse(day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli())

    @Test fun saysWhatMattered() {
        val all = listOf(
            on("2026-04-01", "rent", 500_00, Category.BILLS), on("2026-04-09", "lunch", 20_00), on("2026-05-01", "salary", 1000_00, kind = Kind.INCOME),
            on("2026-05-01", "rent", 500_00, Category.BILLS), on("2026-05-02", "Coffee", 3_00), on("2026-05-03", "coffee", 3_00), on("2026-05-07", "coffee", 4_00), on("2026-05-20", "shoes", 90_00, Category.SHOPPING),
        )
        val m = LookBack.of(all, YearMonth.of(2026, 5), zone)!!
        assertEquals(1000_00L, m.income); assertEquals(600_00L, m.spent); assertEquals(400_00L, m.kept); assertEquals(520_00L, m.before)
        assertEquals(listOf(Category.BILLS, Category.SHOPPING, Category.FOOD), m.kinds.map { it.first })
        assertEquals(Category.SHOPPING to 90_00L, m.grew); assertNull(m.shrank)
        assertEquals("shoes", m.biggest?.note); assertEquals(listOf(Triple("coffee", 3, 10_00L)), m.often)
        assertEquals(listOf(Triple(Category.SHOPPING, 0L, 90_00L)), m.changes); assertEquals(503_00L, m.daily[0] + m.daily[1])
        assertEquals(31 - 5, m.quiet)
    }

    @Test fun staysQuietAboutWhatItCannotKnow() {
        assertNull(LookBack.of(listOf(on("2026-04-01", "rent", 1)), YearMonth.of(2026, 5), zone))
        // The first month, begun halfway: nothing to compare with, and no count of quiet days.
        val m = LookBack.of(listOf(on("2026-05-20", "lunch", 5_00)), YearMonth.of(2026, 5), zone)!!
        assertNull(m.before); assertEquals(0, m.quiet); assertEquals(0, m.often.size); assertNull(m.biggest)
    }
}
