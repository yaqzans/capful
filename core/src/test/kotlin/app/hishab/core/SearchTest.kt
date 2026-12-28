package app.hishab.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SearchTest {
    private val today = LocalDate.parse("2026-12-28") // A Monday.
    private fun s(text: String) = Ask.search(text, today).let { (what, days) -> listOf(what, days?.start?.toString(), days?.endInclusive?.toString()) }

    @Test fun understandsWhen() {
        assertEquals(listOf("coffee", "2026-12-21", "2026-12-27"), s("coffee last week"))
        assertEquals(listOf("coffee", "2026-12-28", "2026-12-28"), s("Coffee today"))
        assertEquals(listOf("food", "2026-05-01", "2026-05-31"), s("food in may"))
        assertEquals(listOf("", "2026-11-01", "2026-11-30"), s("last month"))
        assertEquals(listOf("lunch", "2026-12-25", "2026-12-25"), s("lunch on friday"))
        assertEquals(listOf("rent", "2026-10-01", "2026-10-31"), s("rent oct"))
        assertEquals(listOf("sam", "2026-01-01", "2026-12-28"), s("sam this year"))
        assertEquals(listOf("Sam 250", null, null), s("Sam 250"))
        assertEquals(listOf("may", null, null), s("may"))
    }
}
