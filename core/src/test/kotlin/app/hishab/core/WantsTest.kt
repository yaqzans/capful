package app.hishab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Advice, orders and notes, on the life in WantsTry.kt, which can be worked out by hand. */
class WantsTest {
    private fun say(t: String) = (Life.wise.hear(t) as? Wise.Act.Say)?.line

    /** The words are pieces of a table made elsewhere: if it is read wrong here, everything after it is wrong. */
    @Test fun theTableIsRead() {
        for ((t, k) in listOf("is it okay to spend 200" to "afford", "how long will my money last" to "last", "coffee 5" to "entry", "where can i cut back" to "advice", "i want 1500 left by friday, how much can i spend" to "target")) Wants.of(t)!!.let { assertEquals(t, k, it.kind); assertTrue(t, it.sure > 0.8) }
        assertNull(Wants.of("")); assertTrue(Wants.of("ćoffée 5")!!.kind == "entry")
    }

    @Test fun answers() {
        for ((q, a) in listOf(
            "is it okay to spend 200" to "Yes. That leaves $3,144 after your bills, and payday is on Monday.",
            "is it okay to spend 200 if i want 1000 left at the end of the week" to "Yes. Living as usual you'd have about $3,067 on Sunday, and you want $1,000.",
            "is 50 a day too much" to "That's too much: $41 a day is what works with what comes in, after your bills. At $50 a day you'd use up $270 a month of what you have.",
            "how much do i save in a week" to "You keep about $181 a week, $774 a month. $200 of the last 30 days went into savings.",
            "if i skip taxis how much do i save" to "Taxi comes to about $77 a month. Without it that's $924 more in a year.",
            "how much should i put aside every month for 1200 by june" to "$226 a month, or $53 a week to have $1,200 on 31 May. You keep about $774 a month now, so that works.",
            "how much will i have on friday" to "About $4,035 on Friday, after about $19 a day.", "who owes me the longest" to "Maya: $40, for 41 days.", "is coffee getting more expensive" to "Yes: about $4.85 each time now, and $4 before. That's 21% more.",
            "do i spend more on weekends" to "Yes: about $33 a day at weekends and $11 on other days.", "what is my net worth" to "$4,084: $4,074 you have, plus $70 others owe you, less $60 you owe.", "what is the gym code" to "The gym code is 4471. You told me 5 days ago.",
        )) assertEquals(q, a, say(q))
    }

    @Test fun orders() {
        fun saved(t: String) = (Life.wise.hear(t) as Wise.Act.Save).entries.single().let { listOf(it.kind, it.amount, it.account, it.toAccount) }
        assertEquals(listOf<Any?>(Kind.INCOME, 50_000L, 2L, null), saved("add 500 to bank")); assertEquals(listOf<Any?>(Kind.EXPENSE, 30_000L, 2L, null), saved("remove 300 from bank")); assertEquals(listOf<Any?>(Kind.INCOME, 9_000L, 2L, null), saved("there's 90 extra in the bank"))
        val cash = Life.summary.accounts.getValue(1); assertEquals(listOf<Any?>(Kind.TRANSFER, cash, 1L, 2L), saved("move all my cash to the bank")); assertEquals(listOf<Any?>(Kind.EXPENSE, cash, 1L, null), saved("lost my wallet, everything's gone")); assertEquals(listOf<Any?>(Kind.EXPENSE, 8_000L, 1L, null), saved("i lost my wallet with 80 in it"))
        assertTrue(Life.wise.hear("i lost my wallet") is Wise.Act.Ask); assertEquals(Wise.Act.Count(4, 0, "bKash is at zero now"), Life.wise.hear("bkash is at zero now"))
        // What was bought is none, whatever words are in it. And moving is done elsewhere.
        for (t in listOf("add milk 5", "put 5 on coffee", "bought a wallet for 30", "lost 40 on a bet", "take 300 out of savings", "add 500 to my savings", "move 100 from bank to savings", "cash 20 for tea")) assertNull(t, Life.wise.hear(t))
    }

    @Test fun notes() {
        for ((t, m) in listOf("remember the gym code is 4471" to "The gym code is 4471", "locker 33, don't forget" to "Locker 33", "Please note the plumber is called Tariq" to "The plumber is called Tariq")) assertEquals(t, m, (Life.wise.hear(t) as Wise.Act.Remember).memo.text)
        assertEquals(listOf("The gym code is 4471"), (Life.wise.hear("forget the gym code") as Wise.Act.Forget).memos.map { it.text }); assertEquals(3, (Life.wise.hear("clear all notes") as Wise.Act.Forget).memos.size)
        for (t in listOf("write down lunch 12", "Please note that I paid 45 dollars for medicine", "don't forget the coffee 5", "how much cash do i have")) assertNull(t, Life.wise.hear(t))
        assertEquals(Life.memos, Memo.read(Memo.write(Life.memos)))
    }

    /** Four thousand things that people write down, and small talk. Hardly any may be taken for a question. */
    @Test fun whatIsWrittenDownStaysThat() {
        fun lines(n: String) = WantsTest::class.java.getResourceAsStream("/$n")?.bufferedReader()?.readLines().orEmpty()
        val said = listOf("phrases.txt", "phrases-learned.txt", "phrases-exam3.txt", "phrases-spoken.txt", "big-loans.txt", "big-sections.txt").flatMap(::lines).filter { " => " in it && !it.startsWith("#") }.map { it.substringBefore(" => ").trim() }.distinct()
        assertTrue(said.size > 1_000); assertEquals(emptyList<String>(), said.filter { Life.wise.hear(it) != null })
        for (t in listOf("ok", "thanks a lot!", "good morning", "its raining so much today", "you're useless", "lunch", "hello?")) assertNull(t, say(t))
        for (t in listOf("i want 2500 by summer, how much a week", "how long will it take to save 1000", "what happens if i spend 400")) assertTrue(t, Life.wise.onlyAsks(t))
        for (t in listOf("coffee 5", "what a day, lunch 12", "is it ok to write bus 2", "when i got home i ordered pizza 14", "who knew parking could cost 25")) assertTrue(t, !Life.wise.onlyAsks(t))
    }
}
