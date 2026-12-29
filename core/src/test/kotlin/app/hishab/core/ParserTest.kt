package app.hishab.core

import java.time.DayOfWeek
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {
    private val cash = 1L
    private val bank = 2L
    private val savings = 3L
    private val paypal = 4L
    private val accounts = listOf(
        Account(cash, "Cash", AccountType.CASH), Account(bank, "Bank", AccountType.BANK),
        Account(savings, "Savings", AccountType.SAVINGS), Account(paypal, "PayPal", AccountType.WALLET),
        Account(5, "Apple Pay", AccountType.WALLET), Account(6, "bKash", AccountType.WALLET),
    )

    private fun parser(code: String = "USD", locale: Locale = Locale.US, people: List<String> = emptyList(), learned: Map<String, Learned> = emptyMap()) =
        Parser(Book(Money(code, locale), accounts), people, learned)

    private fun ok(text: String, parser: Parser = parser()) = when (val r = parser.parse(text, DayOfWeek.WEDNESDAY)) {
        is ParseResult.Ok -> r
        else -> throw AssertionError("\"$text\" was not understood: $r")
    }

    private fun all(text: String, parser: Parser = parser()) = ok(text, parser).entries.map { it.copy(picked = false) }
    private fun one(text: String, vararg people: String) = all(text, parser(people = people.toList())).single()
    private fun unclear(text: String) = assertTrue(text, parser().parse(text) !is ParseResult.Ok)

    private fun expense(amount: Double, category: Category?, note: String, account: Long = cash) =
        Entry(Kind.EXPENSE, Math.round(amount * 100), account, category = category, note = note)

    /** Found by speaking to a real phone. */
    @Test fun severalOfTheSame() {
        assertEquals(expense(90.0, Category.SHOPPING, "2 shirts"), one("bought two shirts for 45 each"))
        assertEquals(expense(15.0, Category.FOOD, "3 beers"), one("bought three beers for five each"))
        assertEquals(expense(20.0, Category.FOOD, "4 beers"), one("4 beers x 5"))
        assertEquals(expense(30.0, Category.HEALTH, "haircut"), one("haircut 25 plus 5 tip"))
        assertEquals(expense(16.0, Category.FOOD, "pizza"), one("pizza 12 plus 3 tip plus 1 tax"))
        assertEquals(Entry(Kind.EXPENSE, 4_000, cash, category = Category.GIVING, person = "Brother"), one("gave my brother 40"))
    }

    // Every example that was promised at the start.
    @Test fun planExamples() {
        assertEquals(expense(5.0, null, ""), one("5"))
        assertEquals(expense(5.0, Category.FOOD, "coffee"), one("coffee 5"))
        assertEquals(expense(45.5, Category.HEALTH, "medicine", paypal), one("paypal 45.50 medicine"))
        assertEquals(Entry(Kind.INCOME, 250_000, cash, note = "salary"), one("+2500 salary"))
        assertEquals(Entry(Kind.LEND, 5_000, cash, person = "Sam"), one("lent sam 50"))
        assertEquals(Entry(Kind.REPAY, 2_000, cash, person = "Sam"), one("sam +20", "Sam"))
        assertEquals(
            Entry(Kind.EXPENSE, 12_000, paypal, paidBack = 8_000, paidBackAccount = cash, category = Category.FOOD, note = "dinner"),
            one("120 dinner paypal, got 80 cash"),
        )
        assertEquals(Entry(Kind.TRANSFER, 10_000, bank, toAccount = cash), one("atm 100"))
    }

    @Test fun amountsInDifferentStyles() {
        for (text in listOf("1200 rice", "1,200 rice", "$1200 rice", "$1,200.00 rice", "1200$ rice", "1200usd rice", "1200 dollars rice", "usd 1200 rice", "1.2k rice", "१२०० rice"))
            assertEquals(text, expense(1200.0, Category.FOOD, "rice"), one(text))
        assertEquals(349, one("3.49 coke").amount)
        assertEquals(349_9, one("gas 34.99").amount)
    }

    @Test fun everyCurrency() {
        fun amount(text: String, code: String, locale: Locale = Locale.US) = all(text, parser(code, locale)).single().amount
        assertEquals(1_250L, amount("12,50 kaffee", "EUR", Locale.GERMANY))
        assertEquals(125_050L, amount("1.250,50 € laptop", "EUR", Locale.GERMANY))
        assertEquals(125_000L, amount("1.250 laptop", "EUR", Locale.GERMANY))
        assertEquals(900L, amount("¥900 ramen", "JPY"))
        assertEquals(1_250L, amount("1.250 tea", "KWD"))
        assertEquals(12_000_000L, amount("1,20,000 rent", "INR"))
        assertEquals(10_000_000L, amount("1 lakh rent", "INR"))
        assertEquals(12_000L, amount("120kr lunch", "SEK"))
        assertEquals(5_000L, amount("R$50 almoco", "BRL"))
        assertEquals(5_000_000L, amount("Rp50.000 nasi", "IDR", Locale.forLanguageTag("id-ID")))
        for (locale in listOf(Locale.FRANCE, Locale.GERMANY, Locale.US)) // whatever the app shows can be typed back
            assertEquals(123_450L, amount("laptop " + Money("EUR", locale).format(123_450), "EUR", locale))
        for (text in listOf("coffee 5", "coffee 5 caps", "5 caps coffee")) assertEquals(text, 500L, amount(text, Currencies.CAPS))
        unclear("€5 coffee") // the app is set to dollars
        for (code in Currencies.codes) {
            val money = Money(code)
            assertEquals(code, 123_456L, money.parse(money.format(123_456)))
            assertEquals(code, 700L, amount("coffee ${money.format(700)}", code))
        }
        assertTrue("ILS" !in Currencies.codes)
    }

    @Test fun walletsAreCalledWhatPeopleNamedThem() {
        assertEquals(expense(5.0, Category.FOOD, "coffee", 5), one("coffee 5 apple pay"))
        assertEquals(6L, one("bikash 50 tea").account)
        assertEquals(bank, one("lunch 12 card").account)
        assertEquals(savings, one("laptop 900 from savings").account)
    }

    @Test fun severalThingsAtOnce() {
        val two = listOf(expense(3.0, Category.TRANSPORT, "bus"), expense(2.0, Category.FOOD, "water"))
        for (text in listOf("3 bus, 2 water", "3 bus,2 water", "3 bus 2 water", "bus 3 water 2", "3 bus and 2 water", "3 bus\n2 water"))
            assertEquals(text, two, all(text))
        val mixed = all("5 coffee, got 50 from mom")
        assertEquals(listOf(Kind.EXPENSE, Kind.INCOME), mixed.map { it.kind })
        assertEquals("mom", mixed[1].note)
    }

    @Test fun extraNumbersAreNotPrices() {
        assertEquals(expense(9.0, Category.FOOD, "2 coffee"), one("2 coffee 9"))
        assertEquals(900, one("coffee 2 cups 9").amount)
        assertEquals(5_000, one("recharge 50 01712345678").amount)
        assertEquals(200, one("7up 2").amount)
    }

    @Test fun taxAndTipJoinThePrice() {
        assertEquals(4_750, one("45 shirt tax 2.50").amount)
        assertEquals(8_600, one("80 shoes, delivery 6").amount)
        assertEquals(6_000, one("dinner 50 tip 10").amount)
    }

    @Test fun groupPayments() {
        for (text in listOf("120 dinner paypal got back 80", "120 dinner paypal 80 back cash", "paypal 120 dinner, sam gave 80"))
            one(text, "Sam").let {
                assertEquals(text, Kind.EXPENSE, it.kind)
                assertEquals(text, mapOf(paypal to -12_000L, cash to 8_000L), it.movements)
                assertEquals(text, 4_000, it.spending)
            }
        assertEquals(bank, one("120 dinner paypal, got 80 bank").paidBackAccount)
    }

    @Test fun loans() {
        for (text in listOf("sam paid back 20", "sam 20 back", "got 20 from sam", "sam gave 20", "sam returned 20", "loan back 20 sam"))
            assertEquals(text, Entry(Kind.REPAY, 2_000, cash, person = "Sam"), one(text, "Sam"))
        for (text in listOf("gave sam 20", "sam 20", "loan sam 20 for lunch"))
            assertEquals(text, Entry(Kind.LEND, 2_000, cash, person = "Sam", note = if ("lunch" in text) "lunch" else ""), one(text, "Sam"))
        assertEquals("Big brother", one("lent 50 to big brother").person)
        assertEquals(paypal, one("sam +20 paypal", "Sam").account)
        // Mentioning someone who owes money does not make it a loan.
        assertEquals(Kind.EXPENSE, one("30 lunch with sam", "Sam").kind)
        assertEquals(Entry(Kind.LEND, 5_000, cash, person = "Sam"), one("sam owes me 50"))
    }

    @Test fun transfers() {
        assertEquals(Entry(Kind.TRANSFER, 10_000, bank, cash, fee = 300), one("atm 100 fee 3"))
        assertEquals(Entry(Kind.TRANSFER, 2_000, paypal, cash), one("paypal cash out 20"))
        assertEquals(Entry(Kind.TRANSFER, 2_000, bank, paypal), one("bank to paypal 20"))
        assertEquals(Entry(Kind.TRANSFER, 2_000, cash, savings), one("20 to savings"))
        assertEquals(Entry(Kind.TRANSFER, 2_000, cash, bank), one("deposit 20"))
        assertEquals(Entry(Kind.TRANSFER, 1_000, cash, 6), one("cash in bkash 10"))
        assertEquals(Entry(Kind.TRANSFER, 1_000, bank, 6), one("add money 10 bkash"))
        assertEquals(Kind.EXPENSE, one("atm fee 3").kind)
        assertEquals("bus to work", one("3 bus to work").note)
    }

    @Test fun incomeOrNot() {
        for (text in listOf("mom gave 50", "got 50", "salary 2500 bank", "got paid 500", "dinner back 80 cash", "refund 20 amazon"))
            assertEquals(text, Kind.INCOME, one(text).kind)
        for (text in listOf("got water 2", "gave homeless 5", "spent 5 on tea", "bought water bottle 2"))
            assertEquals(text, Kind.EXPENSE, one(text).kind)
        assertEquals(expense(5.0, Category.FOOD, "tea"), one("spent 5 on tea"))
    }

    @Test fun earlierDays() { // "today" is a Wednesday
        assertEquals(1, ok("coffee 5 yesterday").daysAgo)
        assertEquals(expense(5.0, Category.FOOD, "coffee"), all("yesterday coffee 5").single())
        assertEquals(5, ok("lunch 12 on friday").daysAgo)
        assertEquals(7, ok("lunch 12 last wednesday").daysAgo)
        assertEquals(0, ok("lunch 12").daysAgo)
    }

    @Test fun learningBeatsBuiltInWords() {
        val taught = parser(learned = mapOf("blah" to Learned(Category.HEALTH, paypal), "water" to Learned(Category.BILLS)))
        assertEquals(expense(50.0, Category.HEALTH, "blah", paypal), all("50 blah", taught).single())
        assertEquals(cash, all("50 blah cash", taught).single().account)
        assertEquals(Category.BILLS, all("2 water", taught).single().category)
        assertEquals(listOf("blah"), taught.keysToLearn("Blah"))
        assertEquals(listOf("office lunch", "office"), taught.keysToLearn("office lunch"))
        assertEquals(emptyList<String>(), taught.keysToLearn(""))
        // An account that no longer exists is ignored.
        assertEquals(cash, all("5 zed", parser(learned = mapOf("zed" to Learned(account = 99)))).single().account)
    }

    @Test fun nonsenseIsRefused() {
        listOf("", "coffee", "0 tea", "99999999999999999 tea", "lent sam", "...").forEach(::unclear)
    }

    @Test fun moneyHeldForOthers() {
        val pots = Parser(Book(Money("USD", Locale.US), accounts, listOf(Account(9, "Prize money", AccountType.HELD), Account(10, "Trip", AccountType.HELD))))
        fun one(text: String) = all(text, pots).single()
        for (text in listOf("prize money sam 500", "gave sam 500 from prize money", "500 to sam prize money", "paid sam 500 prize money"))
            assertEquals(text, Entry(Kind.HELD_OUT, 50_000, 9, person = "Sam"), one(text))
        for (text in listOf("got 5000 for prize money", "prize money +5000", "+5000 prize money"))
            assertEquals(text, Entry(Kind.HELD_IN, 500_000, 9), one(text))
        assertEquals(Entry(Kind.HELD_OUT, 2_000, 10), one("trip 20"))
        assertEquals(expense(5.0, Category.FOOD, "coffee"), one("coffee 5"))
        assertTrue(pots.parse("prize money 5 6") is ParseResult.Unclear)
    }

    /** Held money goes to another one that is held, to a place of one's own, or back. */
    @Test fun heldMoneyMoves() {
        val pots = Parser(Book(Money("USD", Locale.US), accounts, listOf(Account(9, "Company A", AccountType.HELD), Account(10, "Company B", AccountType.HELD), Account(11, "Trip", AccountType.HELD))))
        fun check(e: Entry, vararg lines: String) = lines.forEach { assertEquals(it, e, all(it, pots).single().copy(note = "")) }
        check(Entry(Kind.HELD_MOVE, 20_000, 9, toAccount = 10),
            "move 200 from company a to company b", "transfer 200 from Company A to Company B", "company a to company b 200", "moved 200 to company b from company a", "sent 200 from company a to company b", "200 from company a to company b")
        check(Entry(Kind.HELD_OUT, 20_000, 9, toAccount = bank), "move 200 from company a to my bank", "company a to bank 200", "transfer 200 from company a to the bank", "put 200 from company a in my bank", "took 200 from company a into my bank")
        check(Entry(Kind.HELD_OUT, 5_000, 11, toAccount = cash), "move 50 from trip to cash", "move 50 from trip to my wallet")
        check(Entry(Kind.HELD_IN, 20_000, 9, toAccount = savings), "move 200 from savings to company a", "savings to company a 200", "put 200 from my savings into company a")
        // Paying somebody and money coming in stay what they were.
        check(Entry(Kind.HELD_OUT, 20_000, 9, person = "Sam"), "paid sam 200 from company a")
        check(Entry(Kind.HELD_IN, 20_000, 9), "got 200 for company a")
    }

    @Test fun peopleWhoGetGifts() {
        val p = Parser(Book(Money("USD", Locale.US), accounts), listOf("Maya", "Sam"), gifts = setOf("maya"))
        for (text in listOf("maya 20", "gave maya 20"))
            assertEquals(text, Entry(Kind.EXPENSE, 2_000, cash, category = Category.GIVING, person = "Maya"), all(text, p).single())
        assertEquals(Entry(Kind.LEND, 2_000, cash, person = "Maya"), all("lent maya 20", p).single())
        assertEquals(Entry(Kind.LEND, 2_000, cash, person = "Sam"), all("sam 20", p).single())
        assertEquals(Entry(Kind.REPAY, 2_000, cash, person = "Maya"), all("maya paid back 20", p).single())
    }

    private fun knowing(vararg prices: Entry) = Parser(
        Book(Money("USD", Locale.US), accounts), listOf("Sam", "Maya"), creditors = setOf("maya"), prices = prices.associateBy { Parser.keyOf(it.note) },
    )

    @Test fun borrowing() {
        for (text in listOf("borrowed 50 from maya", "borrow 50 maya", "maya lent me 50"))
            assertEquals(text, Entry(Kind.BORROW, 5_000, cash, person = "Maya"), all(text, knowing()).single())
        // Owing something already changes no account. It counts when it is paid back.
        assertEquals(Entry(Kind.OLD_DEBT, 5_000, cash, person = "Maya"), all("i owe maya 50", knowing()).single())
        // What it went to counts now, and it is still owed.
        all("borrowed 50 from rafi for rent").let { (loan, rent) -> assertEquals("Rafi", loan.person); assertEquals(Kind.EXPENSE to 5_000L, rent.kind to rent.amount); assertEquals("rent", rent.note) }
        for (text in listOf("paid maya back 20", "paid back maya 20", "gave maya 20", "returned maya 20"))
            assertEquals(text, Entry(Kind.PAY_BACK, 2_000, cash, person = "Maya"), all(text, knowing()).single())
        assertEquals(Kind.REPAY, all("sam paid back 20", knowing()).single().kind)
        unclear("borrowed 50")
    }

    @Test fun splittingABill() {
        fun split(own: Long, vararg owed: Pair<String, Long>, from: Long = cash) =
            listOf(Entry(Kind.EXPENSE, own, from, category = Category.FOOD, note = "dinner")) +
                owed.map { Entry(Kind.LEND, it.second, from, category = Category.FOOD, person = it.first, note = "dinner") }
        for (text in listOf("120 dinner split 3", "dinner 120 split 3 ways", "120 dinner split between 3", "120 dinner split with 2 friends", "120 dinner, friends owe 80"))
            assertEquals(text, split(4_000, "Friends" to 8_000), all(text))
        assertEquals(split(4_000, "Sam" to 4_000, "Ali" to 4_000), all("120 dinner split with sam and ali"))
        assertEquals(split(4_000, "Sam" to 4_000, "Ali" to 4_000, from = paypal), all("dinner 120 split with sam and ali paypal"))
        for (text in listOf("dinner 120 with sam split it", "dinner with sam 120 split it", "dinner 120 with sam, we split it", "dinner 120 with sam and we split the bill", "dinner 120 with sam shared", "120 dinner split it with sam", "120 dinner with sam split equally"))
            assertEquals(text, split(6_000, "Sam" to 6_000), all(text))
        assertEquals(split(4_000, "Sam" to 4_000, "Ali" to 4_000), all("dinner 120 with sam and ali, split it"))
        assertEquals(1, all("dinner 120 with sam").size)
        assertEquals(split(4_000, "Sam" to 4_000, "Ali" to 4_000, from = paypal), all("dinner 120 paypal split with sam & ali"))
        assertEquals(split(9_000, "Sam" to 3_000), all("120 dinner, sam owes me 30"))
        assertEquals(10_000L, all("100 dinner split 3").sumOf { it.amount }) // nothing lost to rounding
        assertEquals(expense(5.0, Category.FOOD, "banana split"), one("banana split 5"))
        assertEquals("shared taxi", one("shared taxi 10").note)
        assertEquals(Category.GIVING, one("maya gift 20").category)
        assertEquals("shared taxi", one("10 shared taxi").note)
        unclear("120 dinner split 1")
        unclear("5 tea, sam owes 9")
        unclear("3 bus, 2 water split 2")
    }

    @Test fun billsThatRepeat() {
        for ((text, every) in listOf("netflix 15 monthly" to Every.MONTH, "netflix 15 every month" to Every.MONTH, "netflix 15 per year" to Every.YEAR, "weekly netflix 15" to Every.WEEK)) {
            assertEquals(text, every, ok(text).every)
            assertEquals(text, expense(15.0, Category.BILLS, "netflix", bank), all(text).single())
        }
        assertEquals(null, ok("netflix 15").every)
        unclear("15 monthly")
    }

    @Test fun numbersSaidOutLoud() {
        for ((text, amount) in listOf(
            "coffee five" to 500L, "twenty five coffee" to 2_500L, "coffee one hundred and fifty" to 15_000L, "coffee two thousand three hundred" to 230_000L,
            "coffee four point five" to 450L, "coffee a hundred" to 10_000L, "coffee ninety-nine" to 9_900L,
        )) assertEquals(text, amount, one(text).amount)
        assertEquals(listOf(500L, 300L), all("coffee five, bus three").map { it.amount })
        assertEquals(listOf(500L, 300L), all("coffee five and bus three").map { it.amount })
        unclear("one coffee")
    }

    @Test fun slipsOfTheFinger() {
        for (word in listOf("cofee", "coffe", "coffeee", "cofffe", "cfofee")) assertEquals(word, Category.FOOD, one("$word 5").category)
        assertEquals(Category.HEALTH, one("medicne 5").category)
        for (word in listOf("place", "blah", "house", "zzzzzz")) assertEquals(word, null, one("$word 5").category)
    }

    @Test fun theUsualPrice() {
        val p = knowing(expense(4.5, Category.FOOD, "coffee"), expense(3.0, Category.TRANSPORT, "bus", paypal))
        assertEquals(expense(4.5, Category.FOOD, "Coffee"), all("Coffee", p).single())
        assertEquals(expense(4.5, Category.FOOD, "coffee", paypal), all("coffee paypal", p).single())
        assertEquals(listOf(450L to cash, 300L to paypal), all("coffee and bus", p).map { it.amount to it.account })
        assertEquals(listOf(450L, 700L), all("coffee, lunch 7", p).map { it.amount })
        assertTrue(p.parse("tea") is ParseResult.Missing)
        assertEquals(500L, all("coffee 5", p).single().amount)
    }

    /** "I would say I spent money on biryani. Now it doesn't know that biryani actually is a food." */
    @Test fun thingsFromEverywhere() {
        fun kinds(kind: Category, vararg things: String) = things.forEach { assertEquals(it, kind, one("spent 12 on $it").category) }
        kinds(Category.FOOD, "biryani", "kacchi biryani", "japchae", "pav bhaji", "soju", "sake", "kefir", "frappuccino", "baklava", "some kibbeh", "a plate of jollof rice", "mooncakes", "pão de queijo", "bánh mì", "doro wat", "Adana kebabı", "pierogi")
        kinds(Category.SHOPPING, "a lungi", "lederhosen", "a kimono", "a hanbok", "gym shorts", "salwar kameez", "a camisole", "a dhaka topi", "swim goggles", "tongs", "a water heater")
        kinds(Category.HEALTH, "ibuprofen", "amoxicillin", "an ear thermometer", "loratadine")
        kinds(Category.TRANSPORT, "cox's bazar", "Siliguri")
        // Everyday words keep their everyday meaning.
        kinds(Category.BILLS, "uni fees", "a wire fee")
        assertEquals(Category.FUN, one("28 on tickets to the zoo").category)
    }

    /** Found while testing on 2026-12-28: these were plainly wrong. */
    @Test fun nothingStrangeBecomesIncome() {
        listOf("a jerrycan 5", "a pair of jandals 12", "a strip of cetrizine 1.80", "got a spare key cut 3.50", "a scratching post 18", "a tin of WD40 6.50").forEach { assertEquals(it, Kind.EXPENSE, one(it).kind) }
        listOf("got a refund 20", "a bonus 200", "got a tip 5").forEach { assertEquals(it, Kind.INCOME, one(it).kind) }
        listOf("karaoke 48 split 50/50 with Kemi", "dinner 48, split it fifty fifty with Kemi", "48 taxi split evenly with Kemi").forEach { assertEquals(it, listOf(2400L, 2400L), all(it, parser(people = listOf("Kemi"))).map { e -> e.amount }) }
        assertEquals(Kind.INCOME, one("customer paid 14 for two cakes").kind)
        assertEquals(1599L, one("ordered 3 pairs of boxers, 15.99").amount)
    }

    @Test fun addingUpOnTheNumberPad() {
        val m = Money("USD", Locale.US)
        val typed = "12.50+8+5".fold("") { t, c -> m.press(t, c) }
        assertEquals("12.50+8+5", typed); assertEquals(2550L, m.parse(typed)); assertEquals("25.50", m.typed(typed)); assertEquals("12.50 + 8 + 5", m.parts(typed))
        assertEquals("12+", m.press(m.press("12", '+'), '+')); assertEquals(1200L, m.parse("12+")); assertEquals("", m.press("", '+'))
        assertEquals(null, m.parts("12")); assertEquals("1.255+0.5", "1.255+.5".fold("") { t, c -> Money("KWD", Locale.US).press(t, c) })
    }

    /** Learned from the tenth sealed exam. */
    @Test fun moreWaysPeopleSayIt() {
        val kofi = parser(people = listOf("Kofi"))
        assertEquals("Kofi", all("lent Kofi 50", kofi).single().person); assertEquals(Kind.LEND, all("Kofi borrowed 40 from me", kofi).single().kind)
        assertEquals(200_000L, one("a couple of thousand came in from the harvest").amount)
        assertEquals(240L, one("half a dozen eggs, two pound forty").amount)
        assertEquals(3800L, one("the meal was 34 and with tip I paid 38").amount)
        assertEquals(Kind.EXPENSE, one("tuk tuk to the old town 3").kind)
        assertEquals(Category.TRANSPORT, one("paid 8 for parking outside the clinic").category)
        assertEquals(Category.FOOD, one("two empanadas from the van, 5").category)
        assertEquals(Category.SHOPPING, one("flip flops 3.50").category)
        one("Maya paid for my cinema ticket, 9, so I owe her").let { assertEquals("Maya", it.person); assertEquals(900L, it.amount) }
        one("petrol 40, my share is 10, Tunde paid it all").let { assertEquals("Tunde", it.person); assertEquals(1000L, it.amount) }
        assertEquals(listOf(1500L, 1500L, 1500L, 1500L), all("four of us, me, Ben, Dana and Ali, had a 60 lunch and I covered it", parser(people = listOf("Ben", "Dana", "Ali"))).map { it.amount })
    }

    @Test fun learnsAWayOfSayingThings() {
        // Nobody else says it like this, so the first guess may be wrong. After one correction it is right for anyone and any sum.
        val key = parser().shapeToLearn("flexed Kofi 40", Kind.LEND)!!
        val taught = parser(learned = mapOf(key to Learned()))
        for ((line, who, sum) in listOf(Triple("flexed Ada 25", "Ada", 2500L), Triple("flexed Rahim 7.50", "Rahim", 750L))) {
            val e = all(line, taught).single()
            assertEquals(line, Kind.LEND, e.kind); assertEquals(line, who, e.person); assertEquals(line, sum, e.amount)
        }
        // What has nothing to do with it stays the same, and a bare thing teaches nothing.
        assertEquals(Kind.EXPENSE, all("coffee 5", taught).single().kind)
        assertEquals(null, parser().shapeToLearn("coffee 5", Kind.INCOME))
        // Changing one's mind replaces it.
        assertTrue(key in parser().shapeKeys(parser().shapeToLearn("flexed Kofi 40", Kind.EXPENSE)!!))
    }

    @Test fun aPlaceThatIsNotThereYet() {
        for ((line, name) in listOf("lunch 9 with nagad" to "Nagad", "paid by gcash, bread 3" to "GCash", "taxi 12 via venmo yesterday" to "Venmo")) {
            val r = parser().parse(line) as ParseResult.Ok
            assertEquals(line, name, r.missing?.name); assertFalse(line, name.lowercase() in r.entries.single().note.lowercase())
        }
        // Theirs is theirs, and a shop is a shop.
        assertEquals(null, (parser().parse("lunch 9 with paypal") as ParseResult.Ok).missing)
        assertEquals(null, (parser().parse("coffee 5") as ParseResult.Ok).missing)
    }

    /** The wallet everyone is offered at the start, before it has a name of its own. "My wallet" stays the one in the pocket. */
    @Test fun aPlainMobileWallet() {
        val p = Parser(Book(Money("USD", Locale.US), accounts.take(3) + Account(9, PLAIN_WALLET, AccountType.WALLET)), emptyList(), emptyMap())
        for (line in listOf("savings to mobile wallet 200", "move 200 from savings to mobile wallet", "transfer 200 from savings to my mobile wallet", "put 200 from savings in the mobile wallet"))
            assertEquals(line, listOf(Entry(Kind.TRANSFER, 20_000, savings, toAccount = 9)), all(line, p).map { it.copy(note = "") })
        for (line in listOf("lunch 9 with mobile wallet", "lunch 9 from my mobile wallet", "paid 9 for lunch by mobile money"))
            assertEquals(line, 9L to Category.FOOD, all(line, p).single().let { it.account to it.category })
        assertEquals(cash, all("lunch 9 from my wallet", p).single().account)
        assertEquals("GCash", (p.parse("lunch 9 with gcash") as ParseResult.Ok).missing?.name)
        assertEquals(Category.BILLS, all("mobile bill 20", p).single().category)
    }
}
