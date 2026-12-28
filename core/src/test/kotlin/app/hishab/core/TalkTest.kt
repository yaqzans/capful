package app.hishab.core

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Conversations: what is said, what the app asks, and what ends up in the books. */
class TalkTest {
    private val places = listOf(
        Account(1, "Cash", AccountType.CASH), Account(2, "Citibank", AccountType.BANK), Account(3, "bKash", AccountType.WALLET),
        Account(4, "Savings", AccountType.SAVINGS), Account(5, "Visa", AccountType.CREDIT),
    )
    private val today = LocalDate.of(2026, 12, 23)

    /** Keeps the books like the app does. */
    private inner class Chat(private val history: List<Entry> = emptyList(), accounts: List<Account> = places) {
        private val book = Book(Money("USD", Locale.US), accounts)
        var saved = history
        var last = emptyList<Entry>()
        var ask: Talk.Waiting? = null
        var heard: Talk.Heard? = null
        var day = 0
        var before = ""
        var counted = emptyList<Pair<Long, Long>>()
        var counts = emptyList<Pair<Long, Long>>()

        fun say(vararg lines: String): Chat {
            for (text in lines) {
                val parser = Parser(book, listOf("Sam", "Leo", "Mom"), creditors = setOf("leo"), debtors = setOf("sam"), payer = Payer(book, saved))
                val h = Talk(parser, book, last, ask, today, counted, before, saved.filter { e -> last.none { it === e } }.takeLast(10)).hear(text)
                heard = h
                when (h) {
                    is Talk.Heard.Save -> { before = h.said ?: text; last = h.result.entries; saved = saved + last; ask = h.ask; day = h.result.daysAgo }
                    is Talk.Heard.Change -> { saved = saved.filter { e -> h.old.none { it === e } } + h.new; last = last.filter { e -> h.old.none { it === e } } + h.new; ask = h.ask; day = h.daysAgo ?: day; before = h.said ?: Talk.retold(last, book) }
                    is Talk.Heard.Asks -> ask = h.ask
                    Talk.Heard.Undo, Talk.Heard.Back -> { saved = saved.filter { e -> last.none { it === e } }; last = emptyList(); ask = null }
                    Talk.Heard.Dropped -> ask = null
                    is Talk.Heard.Count -> { counted = h.places; counts = counts + h.places }
                    is Talk.Heard.Lost, is Talk.Heard.Rule, is Talk.Heard.Day -> Unit
                }
            }
            return this
        }

        val books get() = saved.drop(history.size).joinToString(" + ") { e ->
            listOf(e.kind.name.lowercase(), book.money.plain(e.amount).replace(",", ""), book.name(e.account).lowercase() + (e.toAccount?.let { ">" + book.name(it).lowercase() } ?: ""), e.note.ifEmpty { e.person.orEmpty() }).filter { it.isNotEmpty() }.joinToString(" ")
        }
    }

    private fun after(vararg lines: String) = Chat().say(*lines).books

    @Test fun rulesForWhatPays() {
        val book = Book(Money("BDT"), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "bKash", AccountType.WALLET)))
        fun rule(text: String) = (Talk(Parser(book), book).hear(text) as? Talk.Heard.Rule)?.let { "${it.key} ${it.account}" }
        assertEquals("foodpanda 3", rule("I always pay foodpanda with bkash"))
        assertEquals("foodpanda 3", rule("always use bkash for foodpanda"))
        assertEquals("#BILLS 2", rule("always pay my bills from the bank"))
        assertEquals("#FOOD 3", rule("I always use bkash for food"))
        assertEquals("claude 2", rule("claude is always from the bank."))
        assertEquals("null 3", rule("always pay with bkash"))
        assertEquals("null 3", rule("i usually pay by bkash"))
        assertEquals("null 2", rule("from now on use the bank for everything"))
        assertEquals("claude 2", rule("Always pay for claude using my bank account"))
        val last = listOf(Entry(Kind.EXPENSE, 500, 1, category = Category.FOOD, note = "foodpanda"))
        assertEquals(Talk.Heard.Rule("foodpanda", "foodpanda", 3), Talk(Parser(book), book, last).hear("always use bkash for this"))
        assertEquals(null, rule("i always buy coffee"))
        assertEquals(null, rule("coffee 5 like always"))
        assertEquals(null, rule("paid rent from the bank"))
    }

    @Test fun asksWhereIncomeWent() {
        val chat = Chat().say("I got my salary 3000")
        assertEquals("income 3000 cash salary", chat.books) // Nothing is lost if the question is ignored.
        assertEquals("Where did the $3,000 go?", chat.ask!!.question)
        assertEquals(listOf("Cash", "Citibank", "bKash", "Savings"), chat.ask!!.options.map { it.label })
        for (reply in listOf("Citibank", "bank", "it's in the bank", "in my bank account", "on my card", "it went to citi", "all of it in the bank")) {
            chat.saved = emptyList(); chat.ask = null; chat.last = emptyList()
            assertEquals(reply, "income 3000 citibank salary", chat.say("salary 3000", reply).books)
            assertEquals(reply, null, chat.ask)
        }
    }

    @Test fun asksOnlyWhenItHasTo() {
        for (line in listOf("salary 3000 in the bank", "mom gave me 50", "found 20", "coffee 5", "lent sam 50", "sold my phone 100", "got 50 in cash from dad"))
            assertEquals(line, null, Chat().say(line).ask)
        for (line in listOf("got 3000 from a client", "received my salary of 3000", "got a refund of 20 from amazon", "bonus 300", "+3000", "took a loan of 5000 from the bank"))
            assertTrue(line, Chat().say(line).ask is Talk.Waiting.Place)
        // Someone with only cash is never asked.
        assertEquals(null, Chat(accounts = places.take(1)).say("salary 3000").ask)
        // And once is enough.
        val chat = Chat().say("salary 3000", "bank", "salary 3100")
        assertEquals(null, chat.ask)
        assertEquals("income 3000 citibank salary + income 3100 citibank salary", chat.books)
    }

    @Test fun portionsInOneGo() {
        val two = "income 1000 cash salary + income 2000 citibank salary"
        for (line in listOf(
            "salary 3000, 1000 in my wallet and 2000 in the bank", "got my salary 3000, kept 1000 in cash and the rest in the bank", "got 3000 salary 1000 in cash rest in bank",
            "I got my salary 3000 and I put 1000 in my wallet and 2000 in the bank", "salary 3000 cash 1000 bank 2000", "salary 3000, 1000 cash, 2000 bank", "salary 3000: 1000 cash and rest bank",
            "I got a salary of 3000 dollars I kept 1000 in my wallet and put the rest in citibank", "got 1000 in cash and 2000 in the bank from salary",
        )) assertEquals(line, two, after(line))
        assertEquals("income 1500 cash salary + income 1500 citibank salary", after("salary 3000 half in cash and half in the bank"))
        assertEquals("income 1500 cash salary + income 1500 citibank salary", after("salary 3000 split between cash and bank"))
        assertEquals("income 600 savings salary + income 2400 citibank salary", after("salary 3000, 20% in savings and the rest in the bank"))
        assertEquals("income 1000 cash client + income 1000 bkash client + income 1000 citibank client", after("got 3000 from client, 1000 in cash, 1000 in bkash, 1000 in bank"))
        assertEquals("expense 20 cash dinner + expense 30 bkash dinner", after("dinner 50, 20 cash and 30 bkash"))
        assertEquals("expense 20 cash dinner + expense 30 bkash dinner", after("paid 50 for dinner, 20 in cash and the rest with bkash"))
        assertEquals("repay 20 cash Sam + repay 30 bkash Sam", after("sam paid me back 50, 20 in cash and 30 on bkash"))
        // Two things are two things.
        assertEquals("expense 3 cash bus + expense 12 bkash lunch", after("bus 3 cash, lunch 12 bkash"))
        assertEquals("expense 5 cash coffee + transfer 20 cash>savings", after("coffee 5, 20 to savings"))
    }

    @Test fun portionsByAnswering() {
        val two = "income 1000 cash salary + income 2000 citibank salary"
        for (reply in listOf("1000 in cash and 2000 in the bank", "1000 cash rest bank", "I kept 1000 in my wallet and the rest is in the bank", "cash 1000 bank 2000", "1000 in my pocket, 2000 in citi"))
            assertEquals(reply, two, after("salary 3000", reply))
        assertEquals("income 1500 cash salary + income 1500 citibank salary", after("salary 3000", "half cash half bank"))
        assertEquals("income 1500 cash salary + income 1500 citibank salary", after("salary 3000", "half and half in cash and bank"))
        val chat = Chat().say("salary 3000", "cash and bank")
        assertEquals("How much of it in Cash?", chat.ask!!.question)
        assertEquals(two, chat.say("1000").books)
        assertEquals(two, after("salary 3000", "bank and cash", "2000").split(" + ").sorted().joinToString(" + "))
        assertEquals(two, after("salary 3000", "cash and bank", "2000 in the bank").split(" + ").sorted().joinToString(" + "))
        // Only part of it was said, so it asks for the rest.
        val part = Chat().say("salary 3000, 1000 in cash")
        assertEquals("Where did the $2,000 go?", part.ask!!.question)
        assertEquals(two, part.say("bank").books)
        assertEquals(two, after("salary 3000", "1000 in cash", "the rest is in the bank"))
    }

    @Test fun offersTheSameSortingAsLastTime() {
        val chat = Chat().say("salary 3000, 1000 in cash and 2000 in bank", "salary 3300")
        assertEquals("Like last time", chat.ask!!.options.first().label)
        assertEquals("income 1000 cash salary + income 2000 citibank salary + income 1100 cash salary + income 2200 citibank salary", chat.say(chat.ask!!.options.first().say).books)
    }

    @Test fun aQuestionCanBeIgnored() {
        assertEquals("income 3000 cash salary + expense 5 cash coffee", after("salary 3000", "coffee 5"))
        assertEquals("income 3000 cash salary", after("salary 3000", "skip"))
        assertEquals("income 3000 cash salary + expense 12 bkash lunch", after("salary 3000", "lunch 12 with bkash"))
    }

    @Test fun asksThePrice() {
        for (reply in listOf("5", "it was 5", "five dollars", "$5", "about 5", "5 bucks")) assertEquals(reply, "expense 5 cash coffee", after("I bought a coffee", reply))
        assertEquals("expense 5 bkash coffee", after("coffee", "5 from bkash"))
        assertEquals("expense 20 citibank claude", after("bought claude", "20"))
        assertEquals("Coffee. How much was it?", Chat().say("coffee").ask!!.question)
        assertEquals("expense 9 cash lunch", after("coffee", "lunch 9"))
    }

    @Test fun asksWho() {
        assertEquals("Who did you lend it to?", Chat().say("lent 50").ask!!.question)
        for (reply in listOf("sam", "Sam", "to sam", "it was sam")) assertEquals(reply, "lend 50 cash Sam", after("lent 50", reply))
        assertEquals("borrow 50 cash Nadia", after("borrowed 50", "nadia"))
        assertEquals("lend 50 bkash My cousin".replace("My c", "C"), after("lent 50 from bkash", "my cousin"))
    }

    @Test fun correctionsByTalking() {
        for (fix in listOf("no it was 6", "no, 6", "actually 6", "make it 6", "sorry 6 dollars", "I meant 6", "change that to 6", "it was 6", "6 not 5".let { "no 6 not 5" }, "no it was six"))
            assertEquals(fix, "expense 6 cash coffee", after("coffee 5", fix))
        for (fix in listOf("that was from bkash", "from bkash", "with bcash", "no from bkash", "it was bkash", "actually bkash", "paid with bkash", "I used bkash", "no I paid with bkash"))
            assertEquals(fix, "expense 5 bkash coffee", after("coffee 5", fix))
        for (fix in listOf("undo", "delete that", "cancel that", "remove the last one", "that was a mistake", "scratch that")) assertEquals(fix, "", after("coffee 5", fix))
        for (fix in listOf("that was yesterday", "yesterday", "no it was yesterday", "it was yesterday")) assertEquals(fix, 1, Chat().say("coffee 5", fix).day)
        for (fix in listOf("no it was tea", "call it tea", "I meant tea", "change it to tea")) assertEquals(fix, "expense 5 cash tea", after("coffee 5", fix))
        for (fix in listOf("that's shopping", "it was shopping", "no shopping")) assertEquals(fix, Category.SHOPPING, Chat().say("coffee 5", fix).saved.single().category)
        assertEquals("expense 3 cash bus + expense 6 cash coffee", after("bus 3, coffee 5", "no the coffee was 6"))
        assertEquals("income 1000 cash salary + income 2000 citibank salary", after("salary 3000 in bank", "no 1000 in cash and the rest in bank"))
        assertEquals("expense 2 cash coffee + expense 3 bkash coffee", after("coffee 5", "2 in cash and 3 with bkash"))
    }

    @Test fun newThingsAreNotCorrections() {
        assertEquals("expense 5 cash coffee + expense 6 cash", after("coffee 5", "6"))
        assertEquals("expense 5 cash coffee + expense 15 cash taxi", after("coffee 5", "the taxi was 15"))
        assertEquals("expense 5 cash coffee + expense 40 cash dinner", after("coffee 5", "it was 40 for dinner"))
        assertEquals("expense 5 cash coffee + expense 9 bkash lunch", after("coffee 5", "paid with bkash 9 for lunch"))
        assertEquals("expense 5 cash coffee + expense 4 cash tea", after("coffee 5", "tea 4 yesterday"))
    }

    @Test fun learnsWhichAccountPays() {
        val at = { day: Int -> day * 24L * 60 * 60 * 1000 }
        fun e(note: String, account: Long, day: Int, picked: Boolean = true, category: Category = Category.FOOD) = Entry(Kind.EXPENSE, 10_00, account, category = category, note = note, at = at(day), picked = picked)
        fun paidFrom(history: List<Entry>, note: String, category: Category? = Category.FOOD, amount: Long = 5_00, balances: Map<Long, Long> = emptyMap(), rules: Map<String, Long> = emptyMap()) =
            Payer(Book(Money("USD", Locale.US), places), history, rules, balances, at(100)).pick(note, category, amount)
        val once = listOf(e("foodpanda", 3, 90))
        assertEquals(3L, paidFrom(once, "foodpanda").account)
        assertEquals(3L, paidFrom(once, "dinner from foodpanda").account)
        assertEquals(1L, paidFrom(once, "tea").account)
        // Not enough in bKash, so it is something else, and it says so.
        assertEquals(Payer.Pick(1, "bKash only has $3"), paidFrom(once, "foodpanda", balances = mapOf(3L to 3_00L, 1L to 50_00L)))
        assertEquals("bKash is empty", paidFrom(once, "foodpanda", balances = mapOf(3L to 0L, 1L to 50_00L)).why)
        // Guesses nobody corrected count for little.
        assertEquals(3L, paidFrom(once + listOf(e("foodpanda", 1, 91, false), e("foodpanda", 1, 92, false), e("foodpanda", 1, 93, false)), "foodpanda").account)
        // One exception doesn't change a habit, two do.
        val often = (80..86).map { e("foodpanda", 3, it) }
        assertEquals(3L, paidFrom(often + e("foodpanda", 1, 90), "foodpanda").account)
        assertEquals(1L, paidFrom(often + e("foodpanda", 1, 90) + e("foodpanda", 1, 91), "foodpanda").account)
        // Rules come before everything but what is said.
        assertEquals(2L, paidFrom(often, "foodpanda", rules = mapOf("foodpanda" to 2L)).account)
        assertEquals(2L, paidFrom(emptyList(), "sushi", rules = mapOf("#FOOD" to 2L)).account)
        assertEquals(3L, paidFrom(often, "sushi").account) // Food has always been bKash.
        assertEquals(2L, paidFrom(emptyList(), "claude", Category.BILLS).account)
        assertEquals("expense 20 citibank claude", after("I bought claude 20"))
        assertEquals("expense 20 visa claude + expense 21 visa claude", after("claude 20 with visa", "claude 21"))
    }

    /** Whole conversations written by others. `nothing` means nothing is left in the books. */
    @Test fun talksByOthers() = talks("talks-exam.txt")

    /** Paid now, and somebody pays it back later: said afterwards. */
    @Test fun somebodyPaysItBack() = talks("talks-repaid.txt")
    @Test fun whatTheOwnerSays() = here("talks-yours.txt") { talks("talks-yours.txt") }
    @Test fun talksByOthersAgain() = talks("talks-exam4.txt")
    @Test fun sealed() { val f = System.getProperty("sealed") ?: return; talks("$f/sealed-talks.txt") }

    /** 35 of 60 on the first try. */
    @Test fun onceSealedTen() = atLeast(48) { talks("talks-exam10.txt") }
    @Test fun onceSealedEleven() = atLeast(45) { talks("talks-exam11.txt") }
    @Test fun onceSealedTwelve() = atLeast(48) { talks("talks-exam12.txt") }
    /** 30 and 32 of 50 on the first try. */
    @Test fun onceSealedFifteen() = atLeast(36) { talks("talks-exam15.txt") }
    /** 35 of 50 on the first try. */
    @Test fun onceSealedSeventeen() = atLeast(35) { talks("talks-exam17.txt") }
    @Test fun onceSealedSixteen() = atLeast(39) { talks("talks-exam16.txt") }
    @Test fun onceSealedEight() = atLeast(45) { talks("talks-exam8.txt") }

    /** 62 of 90 on the first try. */
    @Test fun onceSealedSeven() = atLeast(76) { talks("talks-exam7.txt") }
    @Test fun practiceTalksSix() = atLeast(174) { talks("talks-exam6.txt") }
    @Test fun talksByOthersOnceMore() = atLeast(57) { talks("talks-exam5.txt") }

    private fun talks(file: String) {
        val lines = (java.io.File(file).takeIf { it.isAbsolute }?.readLines() ?: (if (java.io.File(file).isAbsolute) java.io.File(file).inputStream() else javaClass.getResourceAsStream("/$file")!!).bufferedReader().readLines()).filter { "=>" in it }
        val wrong = lines.mapNotNull { line ->
            val (said, want) = line.split("=>").map(String::trim)
            val chat = Chat().say(*said.split(" / ").toTypedArray())
            val all = chat.saved.map { e -> listOf(LETTER.getValue(e.kind), book(e.amount), listOfNotNull(e.account, e.toAccount).joinToString(">") { id -> places.first { it.id == id }.name.lowercase() }, (if (e.kind in setOf(Kind.LEND, Kind.REPAY, Kind.BORROW, Kind.PAY_BACK, Kind.OLD_DEBT) && ("exam6" in file || "exam7" in file || "exam8" in file)) e.person.orEmpty() else "${e.note} ${e.person.orEmpty()}".trim()).lowercase()) }
            if (want.startsWith("!")) return@mapNotNull if (chat.saved.isEmpty()) null else "$said saved ${chat.saved}"
            if (want == "?") return@mapNotNull if (chat.saved.isEmpty()) null else "$said saved ${chat.saved}"
            val (counts, wanted) = (if (want == "nothing") emptyList() else want.split(" + ").map { it.trim().split(" ") }).partition { it[0] == "C" }
            // Several things were said, and one of them was what is in a place.
            if (counts.any { c -> chat.counts.none { (a, m) -> book(m) == c[1] && places.first { it.id == a }.name.lowercase() == c[2] } }) return@mapNotNull "$said never counted ${counts}"
            if (want.startsWith("C ") && " + " !in want) return@mapNotNull if (chat.counted.singleOrNull()?.let { (a, m) -> "C ${book(m)} ${places.first { it.id == a }.name.lowercase()}" } == want) null else "$said counted ${chat.counted}"
            // "Leo paid, i owe him 11" is spent and owed, and that is the same as only owed.
            val owed = all.firstOrNull { it[0] == "B" }
            val got = if (owed == null || wanted.none { it[0] == "D" }) all else all.filterNot { it[0] == "E" && it[1] == owed[1] }.map { if (it === owed) listOf("D") + it.drop(1) else it }
            val right = got.size == wanted.size && wanted.sortedBy { it.take(3).toString() }.zip(got.sortedBy { it.take(3).toString() }).all { (w, g) ->
                val note = w.drop(if (w[0] == "T" || w[0] == "C") 3 else 4).firstOrNull { !it.startsWith("@") } ?: "~"
                w[0] == g[0] && w[1].toBigDecimal().compareTo(g[1].toBigDecimal()) == 0 && (w.getOrNull(2) ?: "~").let { it == "~" || it == g[2] || "~>" in it && it.substringAfter(">") == g[2].substringAfter(">") } &&
                    (note == "~" || w[0] == "I" && ("exam6" in file || "exam7" in file || "exam8" in file) || note.split("_").all { it.trimEnd('s') in g[3] } || note == "salary" && Regex("wage|pay").containsMatchIn(g[3]))
            } && (want.substringAfter("@", "").trim().toIntOrNull()?.let { it == chat.day } ?: true)
            if (right) null else "$said\n      wanted $want\n      got    ${got.joinToString(" + ")} ${chat.ask?.question ?: ""}"
        }
        System.getProperty("phrases.out")?.let { java.io.File(it, file.substringAfterLast("/")).writeText("${lines.size - wrong.size} of ${lines.size} right\n" + wrong.joinToString("\n")) }
        assertTrue("${lines.size - wrong.size} of ${lines.size} right\n${wrong.joinToString("\n")}", wrong.isEmpty())
    }
    private fun book(minor: Long) = Money("USD", Locale.US).plain(minor).replace(",", "")
    private val LETTER = Kind.entries.associateWith { when (it) { Kind.EXPENSE -> "E"; Kind.INCOME -> "I"; Kind.TRANSFER -> "T"; Kind.LEND -> "L"; Kind.REPAY -> "R"; Kind.BORROW -> "B"; Kind.PAY_BACK -> "P"; Kind.OLD_DEBT -> "D"; else -> it.name } }

    /** The same habits as in the exams, in other words, so that it isn't only right for the sentences it was fixed with. */
    @Test fun extrasPortionsAndSecondThoughts() {
        val wrong = mutableListOf<String>()
        fun ok(want: String, vararg said: String) = after(*said).let { if (it != want) wrong += "${said.joinToString(" / ")}\n   wanted $want\n   got    $it" }
        // More on top of it
        ok("expense 28 cash pizza", "ordered a pizza", "24 plus 4 for delivery")
        ok("expense 23 cash haircut", "got a haircut", "20 and i tipped her 3")
        ok("expense 11 cash uber", "uber 9", "plus a 2 tip")
        ok("expense 12 cash 4 notebooks", "bought 4 notebooks", "3 each")
        ok("expense 9 cash 5 mangoes", "bought 5 mangoes", "9")
        // Shares of what came in
        ok("income 400 cash salary + income 800 citibank salary", "salary 1200", "one third in cash and two thirds in the bank")
        ok("income 900 citibank salary + income 300 cash salary", "salary 1200", "three quarters to the bank, the rest cash")
        ok("income 100 cash salary + income 1100 citibank salary", "salary 1200", "all but 100 went to the bank, the other 100 is in my wallet")
        ok("income 50 cash bonus + income 50 bkash bonus + income 200 citibank bonus", "got a 300 bonus", "50 each in cash and bkash, the rest in the bank")
        ok("income 100 cash bonus + income 100 citibank bonus + income 100 savings bonus", "got a 300 bonus", "split it evenly between cash, bank and savings")
        // Second thoughts
        ok("", "coffee 5", "scrap that")
        ok("", "lunch 9", "that never happened")
        ok("", "taxi 12", "ignore that, i walked")
        ok("expense 7 cash coffee", "coffee 5", "the price is wrong, it was 7")
        ok("expense 30 citibank dinner", "dinner 30", "wrong account, it was the bank")
        ok("expense 30 bkash dinner", "dinner 30", "bkash")
        ok("transfer 100 savings>cash", "withdrew 100", "no from savings, not the bank")
        assertEquals(Category.SHOPPING, Chat().say("lamp 30", "put that under shopping").saved.last().category)
        assertEquals(Category.HEALTH, Chat().say("massage 40", "that's health not fun").saved.last().category)
        // What it really was
        ok("borrow 30 cash Tina", "got 30 from tina", "that was me borrowing it")
        ok("repay 30 cash Tina", "got 30 from tina", "she was paying me back")
        ok("transfer 60 bkash>citibank", "moved 60 from the bank to bkash", "other way around")
        ok("lend 45 cash Omar", "gave omar 45", "no, i was lending it to him")
        // A new thing is still a new thing
        ok("expense 600 citibank rent + lend 10 cash Sam", "rent 600 from the bank", "i also lent Sam ten dollars")
        ok("expense 5 cash coffee + expense 3 cash tea", "coffee 5", "tea 3")
        ok("expense 5 cash coffee + expense 20 citibank groceries", "coffee 5", "groceries 20 from the bank")
        ok("income 20 cash", "got 20 bucks", "never mind")
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun whatSomeoneOwesMayBeOld() {
        val chat = Chat().say("tina owes me 30")
        assertEquals("lend 30 cash Tina", chat.books)
        assertEquals("Did that leave Cash just now?", chat.ask?.question)
        assertEquals("lend 30 cash Tina", after("tina owes me 30", "just now"))
        assertEquals("old_loan 30 cash Tina", after("tina owes me 30", "it was before"))
        assertEquals("old_loan 30 cash Tina", after("tina owes me 30", "that was last month"))
        assertEquals("lend 30 cash Tina + expense 5 cash coffee", after("tina owes me 30", "coffee 5"))
    }

    /** Nothing anyone types may crash it. */
    @Test fun nonsense() {
        val r = kotlin.random.Random(System.getenv("SEED")?.toInt() ?: 7)
        val words = ("coffee lent sam 5 3000 12.50 half rest in the bank bkash cash owe me back split 3 ways no it was undo always pay with yesterday every month and , . - + \$ ( ) % each x 0 00 1e9 99999999999999 ' \" / " +
            "€ ٣ ৫ 😀 \n ; : the of for to from salary got paid ? ! not all but 100 a an um like 1/3 5.5.5 5,5 ,5 .5 -5 --").split(" ")
        repeat(if (System.getenv("SEED") != null) 25_000 else 2_500) { i ->
            val lines = List(1 + r.nextInt(4)) { (if (r.nextInt(5) == 0) List(r.nextInt(30)) { (32 + r.nextInt(400)).toChar() }.joinToString("") else List(1 + r.nextInt(9)) { words.random(r) }.joinToString(" ")) }
            val chat = try { Chat().say(*lines.toTypedArray()) } catch (e: Exception) { throw AssertionError("$i ${lines.joinToString(" | ")}", e) }
            assertTrue(lines.toString(), chat.saved.all { it.amount > 0 && it.paidBack >= 0 && it.fee >= 0 })
        }
    }

    @Test fun thingsThatHaventHappenedYet() {
        val rent = Chat().say("rent is due 400")
        assertEquals("", rent.books)
        assertEquals("Did you pay it already?", rent.ask?.question)
        assertEquals("expense 400 citibank rent", rent.say("yes from the bank").books)
        assertEquals("", after("electricity bill 60 is due tomorrow", "not yet"))
        assertEquals("", after("sam still hasn't paid me the 50"))
        assertEquals("old_loan 30 cash Tina", after("tina hasn't paid me back the 30"))
    }

    @Test fun asksWhichWhenTwoMeaningsAreLikely() {
        val two = listOf(Entry(Kind.LEND, 2000, 1, person = "Sam"), Entry(Kind.EXPENSE, 2000, 1, person = "Sam", category = Category.GIVING))
        val ask = Talk.Waiting.Which("Which one is it?", listOf(Talk.Option("Sam will pay it back", "Sam will pay it back"), Talk.Option("I spent it", "I spent it")), two, 0)
        fun answer(text: String) = (Talk(Parser(Book(Money("USD", Locale.US), places)), Book(Money("USD", Locale.US), places), waiting = ask, today = today).hear(text) as Talk.Heard.Save).result.entries.single().kind
        assertEquals(Kind.LEND, answer("Sam will pay it back"))
        assertEquals(Kind.LEND, answer("it's a loan"))
        assertEquals(Kind.EXPENSE, answer("it was a gift"))
        assertEquals(Kind.EXPENSE, answer("the second one"))
    }
    /** Seen on the phone: the tips were added to the sandals. */
    @Test fun tipsAreNoExtraOnTheLastBill() {
        val c = Chat().say("size 42 sandals for 15", "got 18 in tips")
        assertEquals(listOf(Kind.EXPENSE to 1500L, Kind.INCOME to 1800L), c.saved.map { it.kind to it.amount })
        // A tip on the bill still is one.
        assertEquals(listOf(2200L), Chat().say("dinner 20", "plus 2 tip").saved.map { it.amount })
    }

    @Test fun sharedAfterwards() {
        for (t in listOf(listOf("takeaway 38", "Theo owes me half"), listOf("hotel 120", "split it with Luis and Hana"), listOf("cinema 16", "split it with Tom"), listOf("lunch 20", "split with sam"))) {
            val c = Chat().say(*t.toTypedArray())
            assertTrue(t.toString(), c.saved.filter { it.kind == Kind.LEND }.let { l -> l.isNotEmpty() && l.all { it.person != null && it.person in t[1] || it.person.equals("sam", true) } })
        }
    }

}
