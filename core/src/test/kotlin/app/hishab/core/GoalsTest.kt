package app.hishab.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalsTest {
    private val money = Money("USD", Locale.US)
    private val today = LocalDate.of(2026, 12, 29) // a Tuesday
    private val zone = ZoneId.of("UTC")
    private fun at(d: LocalDate, hour: Int = 12) = d.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val laptop = Goal("Laptop", 120_000, LocalDate.of(2027, 6, 1))
    private fun read(text: String, goals: List<Goal> = emptyList()) = Wish.read(text, money, today, goals)

    @Test fun thingsToSaveFor() {
        for (line in listOf("save 1200 for a laptop by june", "I want to save 1,200 for a laptop by June", "saving 1200 for laptop before june", "save for a laptop 1200 by june", "I'm saving for a laptop, it costs 1200 by june", "i need to save up 1.2k for the laptop by 1 june", "Saving up for my laptop, 1200 dollars by June 1st"))
            assertEquals(line, Wish.Save(laptop), read(line))
        assertEquals(Wish.Save(Goal("Trip to japan", 300_000, LocalDate.of(2027, 12, 29))), read("save 3000 for a trip to japan in 12 months"))
        assertEquals(Wish.Save(Goal("Emergencies", 50_000)), read("save 500 for emergencies"))
        for (line in listOf("lunch 12", "save 300 a month", "saved 50", "put 50 in savings", "save 20 for later", "bought a laptop for 1200", "save 300 for each month", "paid 20 for parking", "save 500 for a car by whenever", "")) assertNull(line, read(line))
    }

    @Test fun puttingSomethingAside() {
        for (line in listOf("put 50 aside for the laptop", "put 50 for laptop", "saved 50 for my laptop", "add 50 to laptop", "move 50 to laptop", "set aside 50 for laptop")) assertEquals(line, Wish.Put(laptop, 5_000), read(line, listOf(laptop)))
        assertNull(read("put 50 for the bike", listOf(laptop)))
    }

    @Test fun trials() {
        for (line in listOf("netflix trial ends friday", "netflix free trial until friday", "my netflix trial is over on 1 january", "free trial of netflix ends jan 1", "started a free trial for netflix that ends on friday")) assertEquals(line, Wish.Free(Trial("Netflix", LocalDate.of(2027, 1, 1))), read(line))
        assertEquals(Wish.Free(Trial("Spotify", LocalDate.of(2027, 1, 29), 1_100)), read("spotify trial for a month then 11 a month"))
        assertEquals(Wish.Free(Trial("Gym", LocalDate.of(2027, 1, 5), 3_000)), read("gym trial ends in 7 days, after that 30"))
        assertNull(read("the trial was fun"))
    }

    @Test fun daysToCome() {
        fun d(s: String) = Later.read(s, today)
        assertEquals(listOf(LocalDate.of(2027, 1, 5), LocalDate.of(2027, 1, 1), LocalDate.of(2027, 3, 1), LocalDate.of(2028, 3, 1), LocalDate.of(2027, 12, 25), LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 15), LocalDate.of(2027, 5, 1)), listOf(d("tuesday"), d("next month"), d("march"), d("march 2028"), d("christmas"), d("the end of the year"), d("the 15th"), d("may")))
        for (s in listOf("banana", "march 2020", "31 february", "marching", "0 days", "monkey", "")) assertNull(s, d(s))
    }

    @Test fun howFarItIs() {
        val savings = setOf(3L)
        val all = listOf(Entry(Kind.TRANSFER, 20_000, 2, toAccount = 3, note = "Laptop"), Entry(Kind.TRANSFER, 5_000, 3, toAccount = 1, note = "laptop"), Entry(Kind.TRANSFER, 9_000, 2, toAccount = 3, note = "Bike"), Entry(Kind.EXPENSE, 700, 1, note = "laptop"))
        assertEquals(25_000L, laptop.copy(had = 10_000).saved(all, savings))
        assertEquals(20_000L, laptop.monthly(100_000, today)); assertEquals(0L, laptop.monthly(0, today)); assertNull(laptop.copy(by = null).monthly(5, today))
        assertEquals(100_000L, laptop.copy(by = today.minusDays(5)).monthly(100_000, today))
        assertEquals(YearMonth.of(2027, 5), Goal.ready(100_000, 20_000, today)); assertNull(Goal.ready(100_000, 0, today)); assertNull(Goal.ready(100_000, 1, today))
        val some = listOf(laptop, Goal("New bike", 100, null, 5)); assertEquals(some, Goal.read(Goal.write(some))); assertEquals(emptyList<Goal>(), Goal.read("x\t\nbad"))
        val t = listOf(Trial("Netflix", today, 5)); assertEquals(t, Trial.read(Trial.write(t)))
    }

    @Test fun sharingIt() {
        assertEquals(listOf<Pair<String?, Long>>("A" to 200L, "B" to 100L, null to 50L), Goal.split(350, listOf("A" to 200L, "B" to 100L)))
        for (n in 1L..400) assertEquals(n, Goal.split(n, listOf("A" to 200L, "B" to 100L, "C" to 7L)).sumOf { it.second })
        assertEquals(listOf<Pair<String?, Long>>(null to 9L), Goal.split(9, emptyList()))
    }

    @Test fun payAndLeftovers() {
        val pay = Entry(Kind.INCOME, 200_000, 2, at = at(today.minusDays(1)), id = 5)
        fun find(vararg more: Entry) = Aside.payday(listOf(pay) + more, today, zone, 210_000, setOf(3L))
        assertEquals(pay, find()); assertEquals(pay, find(Entry(Kind.INCOME, 500, 2, at = at(today))))
        assertNull(find(Entry(Kind.TRANSFER, 100, 2, toAccount = 3, at = at(today)))); assertEquals(pay, find(Entry(Kind.TRANSFER, 100, 2, toAccount = 3, at = at(today.minusDays(4)))))
        assertNull(Aside.payday(listOf(pay), today, zone, null, setOf(3L))); assertNull(Aside.payday(listOf(pay), today.plusDays(4), zone, 210_000, setOf(3L)))
        val november = LocalDate.of(2026, 11, 10)
        val all = listOf(Entry(Kind.INCOME, 1_000, 2, at = at(november)), Entry(Kind.EXPENSE, 600, 2, at = at(november)), Entry(Kind.TRANSFER, 150, 2, toAccount = 3, at = at(november)))
        val view = Months.view(all, today, zone).first(); assertEquals(250L, Aside.leftover(all, view, zone, setOf(3L)))
        assertTrue(Aside.leftover(all + Entry(Kind.TRANSFER, 900, 2, toAccount = 3, at = at(today)), view, zone, setOf(3L)) == 0L)
    }
}
