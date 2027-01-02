package app.hishab

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import androidx.core.app.RemoteInput
import androidx.core.content.getSystemService
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.hishab.core.AccountType
import app.hishab.core.Bill
import app.hishab.core.Block
import app.hishab.core.Entry
import app.hishab.core.Every
import app.hishab.core.Layout
import app.hishab.core.Category
import app.hishab.core.Kind
import app.hishab.core.Trial
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoreTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val database = Room.inMemoryDatabaseBuilder(app, HishabDatabase::class.java).build()
    private val store = Store(database)

    private fun ready(test: suspend () -> Unit) = runBlocking {
        store.setUp(
            Setup(
                "USD",
                listOf(NewAccount("Cash", AccountType.CASH, 10_000), NewAccount("Bank", AccountType.BANK, 0), NewAccount("PayPal", AccountType.WALLET, 20_000)),
                listOf("Sam" to 5_000L),
            ),
        )
        test()
    }

    @After fun close() = database.close()

    /** Says it to the app, like in the text box. */
    private suspend fun save(text: String): List<Entry> = store.chat.say(text)!!.let { r -> if (r.tone == Reply.Tone.LOST) throw AssertionError("“$text” wasn't understood: ${r.line}") else r.entries }
    private suspend fun state() = store.state.first()!!
    private suspend fun balance(name: String) = state().let { s -> s.summary.accounts[s.book.accounts.single { it.name == name }.id] }

    /** A brother puts 5,000 on the wallet for somebody else. It asks whose it is, and one touch on the notification puts it right. */
    @Test fun whoseMoneyCameIn() = ready {
        val pot = store.addPot("Game night", 900_00); val wallet = state().book.accounts.single { it.name == "PayPal" }.id; val total = state().summary.total; val cash = balance("Cash")
        suspend fun came(n: Int): Entry { store.hear("PayPal: Cash In USD $n.00 from 01700000000 successful. Fee USD 0.00. Ref A$n", "PayPal", "sms:paypal"); return state().entries.maxBy { it.id } }
        fun press(e: Entry, who: String) = Intent(QuickEntry.WHOSE).putExtra("said", "${e.id}\t$who")
        val e = came(50); assertEquals("not moved from their own cash", listOf<Any?>(Kind.INCOME, 5_000L, wallet), listOf(e.kind, e.amount, e.account)); assertEquals(cash, balance("Cash"))
        QuickEntry.handle(app, store, press(e, "pot $pot"))
        assertEquals("the wallet has it", 25_000L, balance("PayPal")); assertEquals("and it isn't theirs", total, state().summary.total); assertEquals(90_000L + 5_000, state().summary.held[pot]); assertEquals(0L, state().summary.monthIncome)
        // Paid out without saying from where: from the wallet it is in.
        store.add(listOf(Entry(Kind.HELD_OUT, 5_000, pot, person = "Salary"))); assertEquals(20_000L, balance("PayPal")); assertEquals(total, state().summary.total)
        val own = came(70); QuickEntry.handle(app, store, press(own, "cash")); assertEquals("their own cash after all", cash!! - 7_000, balance("Cash")); assertEquals(total, state().summary.total)
        val sam = came(20); QuickEntry.handle(app, store, press(sam, "back Sam")); assertEquals(3_000L, state().summary.owed.single { it.first == "Sam" }.second)
        // Everything is still there after a backup.
        val text = store.export()!!; val before = state().summary; store.import(text); assertEquals(before.total, state().summary.total); assertEquals(before.held, state().summary.held)
    }

    @Test fun nothingWorksBeforeSetup() = runBlocking {
        assertNull(store.state.first())
        assertEquals(Reply.Tone.LOST, store.chat.say("coffee 5")?.tone)
    }

    @Test fun oldLoanComesBack() = ready {
        assertEquals(30_000L, state().summary.total)
        save("sam +20")
        assertEquals(32_000L, state().summary.total)
        assertEquals(2_000L, state().summary.monthIncome)
        assertEquals(listOf("Sam" to 3_000L), state().summary.owed)
    }

    @Test fun aWayOfSayingThingsIsLearned() = ready {
        val first = save("flexed Kofi 40").single()
        val right = first.copy(kind = Kind.LEND, person = "Kofi", category = null, note = "")
        store.chat.learnFrom(first, right); store.fix(first, right); store.chat.fixed(right)
        store.chat.close()
        val next = save("flexed Ada 25").single()
        assertEquals(Kind.LEND to "Ada", next.kind to next.person)
    }

    @Test fun correctionsAreRemembered() = ready {
        val first = save("50 zumba").single()
        assertNull(first.category)
        store.fix(first, first.copy(category = Category.HEALTH))
        val sorted = state().entries.single { it.id == first.id }
        val paypal = state().book.accounts.single { it.name == "PayPal" }.id
        store.fix(sorted, sorted.copy(account = paypal))
        val second = save("60 zumba").single()
        assertEquals(Category.HEALTH, second.category)
        assertEquals(paypal, second.account)
    }

    @Test fun countingFixesTheBalance() = ready {
        save("coffee 3")
        store.count(state().book.accounts.first().id, 9_000)
        assertEquals(9_000L, balance("Cash"))
        assertEquals(1_000L, state().summary.monthSpending)
    }

    @Test fun changingCurrencyKeepsTheNumbers() = ready {
        val before = store.state.first()!!
        fun shown(state: HomeState) = state.book.money.plain(state.summary.total)
        store.setCurrency("JPY")
        store.setCurrency("KWD") // three decimals
        val dinar = store.state.first()!!
        assertEquals("KWD", dinar.book.money.code)
        assertEquals(shown(before), shown(dinar))
        store.setCurrency("CAPS")
        assertEquals(shown(before), shown(store.state.first()!!))
        save("coffee 4.5")
        assertEquals("4.50", store.state.first()!!.book.money.plain(store.state.first()!!.summary.todaySpending))
    }

    @Test fun aNewWalletIsNotIncome() = ready {
        store.addAccount("GCash", AccountType.WALLET, 7_000)
        assertEquals(37_000L, state().summary.total)
        assertEquals(0L, state().summary.monthChange)
        save("lunch 10 gcash")
        assertEquals(6_000L, balance("GCash"))
    }

    @Test fun yesterdayIsSavedAsYesterday() = ready {
        save("lunch 12 yesterday")
        assertEquals(0L, state().summary.todaySpending)
        val at = java.time.Instant.ofEpochMilli(state().entries.single { it.kind == Kind.EXPENSE }.at).atZone(state().zone).toLocalDate()
        assertEquals(state().today.minusDays(1), at)
    }

    @Test fun moneyFromVersionOneIsKept() = runBlocking {
        val file = app.getDatabasePath("old.db").also { it.parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE entries (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `kind` TEXT NOT NULL, `amount` INTEGER NOT NULL, `place` TEXT NOT NULL, `toPlace` TEXT, `fee` INTEGER NOT NULL, `paidBack` INTEGER NOT NULL, `paidBackPlace` TEXT, `category` TEXT, `person` TEXT, `note` TEXT NOT NULL)")
            db.execSQL("CREATE TABLE learned (`word` TEXT NOT NULL, `category` TEXT, `place` TEXT, PRIMARY KEY(`word`))")
            db.execSQL("INSERT INTO entries VALUES (1, 1000, 'OPENING', 100000, 'POCKET', NULL, 0, 0, NULL, NULL, NULL, '')")
            db.execSQL("INSERT INTO entries VALUES (2, 1000, 'OPENING', 200000, 'BKASH', NULL, 0, 0, NULL, NULL, NULL, '')")
            db.execSQL("INSERT INTO entries VALUES (3, 2000, 'EXPENSE', 120000, 'BKASH', NULL, 0, 80000, 'POCKET', 'FOOD', NULL, 'dinner')")
            db.execSQL("INSERT INTO learned VALUES ('zumba', 'HEALTH', 'BKASH')")
            db.version = 1
        }
        val upgraded = Room.databaseBuilder(app, HishabDatabase::class.java, "old.db").addMigrations(FROM_1_TO_2, FROM_2_TO_3, FROM_3_TO_4).build()
        val state = Store(upgraded).state.first()!!
        assertEquals("BDT", state.book.money.code)
        assertEquals(mapOf(1L to 180_000L, 4L to 80_000L), state.summary.accounts)
        assertEquals("bKash", state.book.name(4))
        assertEquals(4L, state.learned["zumba"]?.account)
        upgraded.close()
    }

    @Test fun theNotificationSaysWhatWasWrittenDown() = ready {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(app.getSystemService<NotificationManager>())
        suspend fun typed(text: String): Pair<String?, String> {
            val input = RemoteInput.Builder(QuickEntry.TEXT).build()
            QuickEntry.handle(app, store, Intent(QuickEntry.SAVE).also { RemoteInput.addResultsToIntent(arrayOf(input), it, Bundle().apply { putCharSequence(QuickEntry.TEXT, text) }) })
            return notifications.allNotifications.single().extras.let { it.getString("android.title") to it.getCharSequence("android.text").toString() }
        }
        assertEquals("Lunch, $9" to "Food, Cash. $9 spent today", typed("lunch 9"))
        store.set(Settings.HIDDEN, "yes")
        assertEquals("Tea" to "Food, Cash", typed("tea 3"))
    }

    @Test fun typingIntoTheNotification() = ready {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(app.getSystemService<NotificationManager>())
        QuickEntry.showIdle(app, store)
        val pinned = notifications.allNotifications.single()
        assertEquals(listOf("Write"), pinned.actions.map { it.title.toString() })
        @Suppress("DEPRECATION") pinned.bigContentView.apply(app, android.widget.FrameLayout(app)).findViewById<android.view.View>(R.id.speak).performClick(); shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(QuickSheet::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)

        fun typed(text: String) = Intent(QuickEntry.SAVE).also {
            val input = RemoteInput.Builder(QuickEntry.TEXT).build()
            RemoteInput.addResultsToIntent(arrayOf(input), it, Bundle().apply { putCharSequence(QuickEntry.TEXT, text) })
        }
        QuickEntry.handle(app, store, typed("coffee 5, bus 2"))
        assertEquals(700L, state().summary.todaySpending)
        val after = notifications.allNotifications.single()
        assertEquals("2 things written down" to "Coffee, $5\nBus, $2", after.extras.getString("android.title") to after.extras.getCharSequence("android.text").toString())
        assertEquals(0xFFFB8351.toInt(), after.color)

        val undo = shadowOf(after.actions.single { it.title == "Undo" }.actionIntent).savedIntent
        QuickEntry.handle(app, store, undo)
        assertEquals(0L, state().summary.todaySpending)

        // It asks for what is missing, and takes the answer from the same place.
        fun title() = notifications.allNotifications.single().extras.getString("android.title")
        QuickEntry.handle(app, store, typed("burger"))
        assertEquals("Burger. How much was it?", title())
        assertEquals(0, state().entries.count { it.kind == Kind.EXPENSE })
        QuickEntry.handle(app, store, typed("8"))
        assertEquals(800L, state().summary.todaySpending)

        // Answers that can be touched.
        QuickEntry.handle(app, store, typed("got my salary 3000"))
        val asked = notifications.allNotifications.single()
        QuickEntry.handle(app, store, press(asked, "Bank"))
        assertEquals(300_000L, balance("Bank"))
        QuickEntry.handle(app, store, typed("good morning"))
        assertTrue(title()!!, title()!!.startsWith("Nothing written down"))
    }

    /** The buttons in the opened notification: what they say, and what pressing one sends. */
    @Suppress("DEPRECATION")
    private fun chips(n: android.app.Notification): List<android.widget.TextView> = n.bigContentView.apply(app, android.widget.FrameLayout(app)).let { v -> listOf(R.id.one, R.id.two, R.id.three).map { v.findViewById<android.widget.TextView>(it) }.filter { it.visibility == android.view.View.VISIBLE } }
    private fun press(n: android.app.Notification, name: String): Intent {
        val before = shadowOf(app).broadcastIntents.size
        chips(n).single { it.text.toString() == name }.performClick(); shadowOf(android.os.Looper.getMainLooper()).idle()
        return shadowOf(app).broadcastIntents.drop(before).single()
    }

    /** One correction is followed at once. Against a habit one is an exception, and two are a new habit. */
    @Test fun whatTheyUsuallyPick() = ready {
        suspend fun put(to: Category) { save("zorbas 5"); val e = state().entries.maxBy { it.id }; if (e.category != to) store.fix(e, e.copy(category = to)) }
        suspend fun guess() = state().parser.guess("zorbas")
        put(Category.FUN); assertEquals(Category.FUN, guess()); repeat(3) { put(Category.FUN) }
        put(Category.GIVING); assertEquals("once is an exception", Category.FUN, guess()); put(Category.GIVING); assertEquals("twice is not", Category.GIVING, guess())
    }

    /** Payday and the end of a trial come as notifications, once, and can be answered right there. */
    @Test fun remindersWithButtons() = ready {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(app.getSystemService<NotificationManager>())
        fun find(title: String) = notifications.allNotifications.singleOrNull { it.extras.getString("android.title") == title }
        suspend fun answer(title: String, label: String) = QuickEntry.handle(app, store, shadowOf(find(title)!!.actions.single { it.title == label }.actionIntent).savedIntent)
        store.set(Settings.KEEP, "30000"); store.set(Settings.INCOME, "300000")
        store.set(Settings.TRIALS, Trial.write(listOf(Trial("Netflix", state().today.plusDays(1), 1_500), Trial("Gym", state().today, 3_000), Trial("Later", state().today.plusDays(9)))))
        save("+3000 salary bank"); DailyJob.run(app, store, state().let { it.today.atTime(12, 0).atZone(it.zone).toInstant().toEpochMilli() })
        assertEquals("Put $300 aside before it gets spent?", find("Payday")!!.extras.getCharSequence("android.text").toString())
        assertNull(find("Later is free until tomorrow"))
        answer("Netflix is free until tomorrow", "I stopped it"); assertNull(find("Netflix is free until tomorrow")); assertEquals(listOf("Gym", "Later"), state().trials.map { it.name })
        answer("Gym is free until today", "I'll keep it"); assertEquals(3_000L, state().bills.single { it.name == "Gym" }.amount); assertEquals(listOf("Later"), state().trials.map { it.name })
        val again = shadowOf(find("Payday")!!.actions.single { it.title == "Put it aside" }.actionIntent).savedIntent
        QuickEntry.handle(app, store, again); assertEquals(30_000L, state().entries.filter { it.kind == Kind.TRANSFER }.sumOf { it.amount }); assertTrue(find("$300 put aside") != null)
        // Pressed twice it still only happens once.
        QuickEntry.handle(app, store, again); assertEquals(30_000L, state().entries.filter { it.kind == Kind.TRANSFER }.sumOf { it.amount })
        // And it isn't asked again for the same pay.
        DailyJob.run(app, store, state().let { it.today.atTime(12, 0).atZone(it.zone).toInstant().toEpochMilli() }); assertNull(find("Payday"))
    }

    /** What went from held money to a place of one's own stays there when the empty one is removed, and it can be taken back. */
    @Test fun heldMoneyThatMoved() = ready {
        val a = store.addPot("Company A", 50_000); val b = store.addPot("Company B", 0); val before = state().summary.total
        save("move 200 from company a to company b"); save("move 300 from company a to my bank")
        assertEquals(mapOf(a to 0L, b to 20_000L), state().summary.held); assertEquals(before + 30_000, state().summary.total)
        store.removePot(a)
        assertEquals(listOf("Company B"), state().book.pots.map { it.name })
        assertEquals(20_000L, state().summary.held[b]); assertEquals(before + 30_000, state().summary.total)
        assertEquals("Company A to Bank", state().entries.first { it.kind == Kind.HELD_OUT }.title(state().book))
        store.delete(listOf(state().entries.first { it.kind == Kind.HELD_OUT })); assertEquals(before, state().summary.total)
    }

    @Test fun othersMoneyStaysApart() = ready {
        val before = state().summary
        val pot = store.addPot("Prize money", 500_000)
        save("prize money ali 1500")
        val after = state()
        assertEquals(mapOf(pot to 350_000L), after.summary.held)
        assertEquals(listOf("Cash", "Bank", "PayPal"), after.book.accounts.map { it.name })
        assertEquals(listOf(before.total, 0L, 0L), after.summary.let { listOf(it.total, it.monthIncome, it.monthSpending) })
        store.setCurrency("KWD") // finer steps, same numbers
        assertEquals(3_500_000L, state().summary.held[pot])
        store.removePot(pot)
        assertEquals(emptyList<Any>(), state().book.pots)
        assertEquals(0, state().entries.count { it.heldChange != 0L })
        assertEquals(before.total * 10, state().summary.total)
    }

    @Test fun theMainScreenIsRemembered() = ready {
        assertEquals(Layout.usual to Look.AUTO, state().settings.layout to state().settings.look)
        val mine = Layout.move(Layout.usual, Block.DAILY, -1).map { if (it.block == Block.PEOPLE) it.copy(on = false) else it }
        store.setLayout(mine)
        store.set(Store.LOOK, "DARK")
        assertEquals(mine to Look.DARK, state().settings.layout to state().settings.look)
    }

    // ---- bills ----

    private fun bill(name: String, amount: Long, next: java.time.LocalDate, id: Long = 0) = Bill(name, amount, 2, Category.BILLS, Every.MONTH, next, id = id)

    @Test fun billsWriteThemselvesDown() = ready {
        store.setBill(bill("Rent", 5_000, state().today))
        assertEquals(1, store.settleBills().size)
        assertEquals(0, store.settleBills().size) // only once
        assertEquals(5_000L, state().summary.todaySpending)
        assertTrue(state().bills.single().next > state().today)
        store.setBill(bill("Old", 100, state().today.minusMonths(2).withDayOfMonth(1)))
        assertTrue(store.settleBills().size in 2..3) // the app was not opened for a while
    }

    @Test fun payingABillByHandIsEnough() = ready {
        store.setBill(bill("Netflix", 1_500, state().today.plusDays(1)))
        val typed = save("netflix 18")
        assertEquals(1_800L, state().bills.single().amount) // the new price
        assertTrue(state().bills.single().next > state().today.plusDays(20))
        store.undo(typed.map { it.id })
        assertEquals(1_500L to state().today.plusDays(1), state().bills.single().let { it.amount to it.next })
        assertEquals(0L, state().summary.monthSpending)
    }

    @Test fun typingAMonthlyBill() = ready {
        val added = save("gym 30 monthly")
        assertEquals("Gym" to 3_000L, state().bills.single().let { it.name to it.amount })
        store.undo(added.map { it.id })
        assertEquals(0, state().bills.size)
    }

    // ---- backup ----

    @Test fun aBackupBringsEverythingBack() = ready {
        save("coffee 5, bus 2")
        save("lent maya 20")
        save("120 dinner paypal split 3")
        store.addPot("Prize money", 9_000)
        store.setBill(bill("Rent", 5_000, state().today.plusDays(3)))
        store.turnDown("tea@2027-01-01")
        store.set(Settings.BACKUP_TO, "content://old-phone")
        val before = state()
        val file = store.export()!!
        val other = Room.inMemoryDatabaseBuilder(app, HishabDatabase::class.java).build()
        val phone = Store(other)
        assertNull(phone.export()) // nothing to back up yet
        phone.import(file)
        val after = phone.state.first()!!
        assertEquals(before.entries, after.entries)
        assertEquals(before.book.accounts to before.book.pots, after.book.accounts to after.book.pots)
        assertEquals(before.summary, after.summary)
        assertEquals(before.bills, after.bills)
        assertEquals(before.settings.no, after.settings.no)
        assertNull(after.settings.backupTo) // that file belongs to the old phone
        phone.chat.say("tea 1") // new entries don't bump into the old ones
        assertEquals(before.entries.size + 1, phone.state.first()!!.entries.size)
        other.close()
    }

    /** A new phone, start to finish: everything the app can hold goes into a file, and comes out the same on an empty one. */
    @Test fun aNewPhoneStartsWhereTheOldOneStopped() = ready {
        val day = 24L * 60 * 60 * 1000
        val r = kotlin.random.Random(3)
        val places = state().book.accounts.map { it.id }
        // Every kind of thing there is, a year long.
        for ((i, kind) in Kind.entries.filter { it != Kind.HELD_IN && it != Kind.HELD_OUT && it != Kind.HELD_MOVE }.let { k -> List(400) { k[it % k.size] } }.withIndex()) {
            val e = Entry(kind, r.nextLong(1, 90_000), places[i % places.size], toAccount = if (kind == Kind.TRANSFER) places[(i + 1) % places.size] else null, fee = if (kind == Kind.TRANSFER) 25 else 0, category = if (kind == Kind.EXPENSE) Category.entries[i % Category.entries.size] else null,
                person = if (kind in setOf(Kind.LEND, Kind.REPAY, Kind.BORROW, Kind.PAY_BACK, Kind.OLD_LOAN, Kind.OLD_DEBT, Kind.GIVE_UP)) "Zoë \"Z\" $i" else null, note = "caf\u00e9, \uD83C\uDF5C #$i", picked = i % 2 == 0)
            store.add(listOf(e), daysAgo = i % 365)
        }
        val pot = store.addPot("Prize money", 9_000); store.add(listOf(Entry(Kind.HELD_OUT, 500, pot, person = "Winner"), Entry(Kind.HELD_OUT, 300, pot, toAccount = places[0])))
        val trip = store.addPot("Trip", 100); store.add(listOf(Entry(Kind.HELD_MOVE, 200, pot, toAccount = trip)))
        store.setBill(bill("Rent", 5_000, state().today.plusDays(3))); store.always("foodpanda", places[1]); store.always("#FOOD", places[0]); store.always(null, places[1])
        val gone = store.addAccount("Old wallet", AccountType.WALLET, 700); store.removeAccount(state().book.accounts.first { it.id == gone }, places[0])
        store.set("theme.evening", "OXBLOOD"); store.set(Settings.WEEKLY, "no")
        val file = java.io.File(app.cacheDir, "drive-2.json").apply { writeText("") }
        store.set(Settings.BACKUP_TO, android.net.Uri.fromFile(file).toString())
        assertTrue(Backup.run(app, store))
        val before = state()

        val other = Room.inMemoryDatabaseBuilder(app, HishabDatabase::class.java).build()
        val phone = Store(other)
        phone.import(Backup.get(app, android.net.Uri.fromFile(file)))
        val after = phone.state.first()!!
        assertEquals(before.entries, after.entries)
        assertEquals(before.summary, after.summary)
        assertEquals(listOf(before.book.accounts, before.book.pots, before.book.closed, before.book.main), listOf(after.book.accounts, after.book.pots, after.book.closed, after.book.main))
        assertEquals(before.rules to before.bills, after.rules to after.bills)
        assertEquals(before.settings.theme(22) to before.settings.weekly, after.settings.theme(22) to after.settings.weekly)
        // And again from that phone: nothing wears off.
        assertEquals(org.json.JSONObject(store.export()!!).getJSONArray("entries").toString(), org.json.JSONObject(phone.export()!!).getJSONArray("entries").toString())
        other.close()
    }

    /** The very first files had no "picked", no closed places, and said version 1. */
    @Test fun anOldBackupStillOpens() = ready {
        save("coffee 5")
        val old = org.json.JSONObject(store.export()!!).put("version", 1).apply { getJSONArray("entries").let { a -> for (i in 0 until a.length()) a.getJSONObject(i).remove("picked") } }
        val was = state().summary
        store.import(old.toString())
        assertEquals(was.total, state().summary.total)
    }

    @Test fun aBadBackupChangesNothing() = ready {
        save("coffee 5")
        val before = state().entries
        for (bad in listOf("", "hello", "{}", "{\"app\":\"other\",\"version\":1}", store.export()!!.dropLast(40), store.export()!!.replace("\"version\": 2", "\"version\": 99")))
            assertTrue(bad.take(30), runCatching { store.import(bad) }.isFailure)
        assertEquals(before, state().entries)
    }

    @Test fun backupsAreKeptForAWeek() = ready {
        val file = java.io.File(app.cacheDir, "drive.json")
        store.set(Settings.BACKUP_TO, android.net.Uri.fromFile(file).toString())
        val day = 24L * 60 * 60 * 1000
        file.writeText("x".repeat(100_000)) // a longer, older one
        for (i in 0L..9L) assertTrue(Backup.run(app, store, i * day + day))
        assertEquals(7, Backup.copies(app).size)
        Backup.read(file.readText())
        assertEquals(10 * day, state().settings.backedUp)
        store.set(Settings.BACKUP_TO, "content://nowhere/at/all")
        assertEquals(false, Backup.run(app, store, 20 * day))
        Backup.run(app, store, 22 * day)
        assertEquals(20 * day, state().settings.failingSince)
    }

    @Test fun theSpreadsheet() = ready {
        save("coffee 5.5")
        store.add(listOf(Entry(Kind.EXPENSE, 100, 1, note = "=cmd, \"x\"")))
        val rows = Backup.table(state()).split("\r\n")
        assertTrue(rows.any { it.endsWith("expense,5.50,5.50,Cash,,Food,,coffee") })
        assertTrue(rows.any { it.endsWith("\"=cmd, \"\"x\"\"\"") })
    }

    // ---- messages, summary, widget ----

    @Test fun paymentMessages() = ready {
        val text = "Payment of $35.00 to STARBUCKS successful. Balance $165.00"
        MessageReceiver.take(app, store, "PayPal", text)
        assertEquals(20_000L, balance("PayPal")) // not turned on
        store.set(Settings.MESSAGES, "yes")
        MessageReceiver.take(app, store, "+15550001234", text)
        assertEquals(20_000L, balance("PayPal")) // a person, not a business
        MessageReceiver.take(app, store, "PayPal", text)
        assertEquals(16_500L, balance("PayPal"))
        MessageReceiver.take(app, store, "PayPal", text)
        assertEquals(16_500L, balance("PayPal")) // the same one again
        save("bus 3 paypal")
        assertNull(store.addMessage("Paid $3.00 to METRO", "PayPal")) // already written down by hand
    }

    /** Both permissions given: the text, its notification and the app of the bank, all in the same second. */
    @Test fun oneMessageFromAllSides() = ready {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.RECEIVE_SMS)
        store.set(Settings.MESSAGES, "yes"); store.set(Settings.NOTES, "yes")
        val text = "Payment of $35.00 to STARBUCKS successful. Balance $165.00"; val before = state().entries.size
        val all = listOf<suspend () -> Unit>({ MessageReceiver.take(app, store, "PayPal", text) }, { PaymentNotes.take(app, store, "PayPal", text, "sms:paypal") }, { PaymentNotes.take(app, store, "PayPal Payment", "You paid $35.00 to STARBUCKS, payment successful", "app:com.paypal") })
        kotlinx.coroutines.coroutineScope { all.forEach { launch(kotlinx.coroutines.Dispatchers.IO) { it() } } }
        assertEquals(before + 1, state().entries.size); assertEquals(16_500L, balance("PayPal"))
        // It says that it was told twice, and one press makes it two after all.
        val note = shadowOf(app.getSystemService<NotificationManager>()).allNotifications.single { it.extras.getString("android.title") == "Counted once" }
        assertEquals("It was two", note.actions.single().title.toString())
        QuickEntry.handle(app, store, shadowOf(note.actions.single().actionIntent).savedIntent); assertEquals(before + 2, state().entries.size); assertEquals(13_000L, balance("PayPal"))
        // Not a word of any message is kept.
        assertTrue(store.setting(Settings.SEEN)!!.let { "STARBUCKS" !in it && it.isNotEmpty() }); assertTrue("STARBUCKS" !in store.setting(Settings.SEEN)!!.uppercase()); assertTrue(Settings.SEEN !in store.export()!!)
    }

    /** Told by the bank, and then typed as well. */
    @Test fun typedAfterTheMessage() = ready {
        store.set(Settings.MESSAGES, "yes"); MessageReceiver.take(app, store, "PayPal", "Payment of $12.00 to STARBUCKS successful. Balance $188.00"); val before = state().entries.size
        val asked = store.chat.say("lunch 12")!!; assertEquals("Starbucks", asked.twin!!.note)
        val one = store.chat.say("count it once")!!; assertEquals(before, state().entries.size); assertEquals("lunch", one.entries.single().note); assertEquals(18_800L, balance("PayPal"))
        assertEquals(null, store.chat.say("lunch 13")!!.twin)
    }

    @Test fun oneTapButtons() = ready {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(app.getSystemService<NotificationManager>())
        repeat(2) { save("coffee 5") }
        repeat(2) { save("bus 2") }
        QuickEntry.showIdle(app, store)
        assertEquals(setOf("Coffee 5", "Bus 2"), chips(notifications.allNotifications.single()).map { it.text.toString() }.toSet())
        for (name in listOf("Coffee 5", "Bus 2")) { // each button does its own thing
            QuickEntry.showIdle(app, store)
            val before = state().summary.todaySpending
            val press = press(notifications.allNotifications.single(), name)
            QuickEntry.handle(app, store, press)
            assertEquals(name.takeLast(1).toLong() * 100, state().summary.todaySpending - before)
        }
        assertTrue(HomeWidget.views(app, state()).apply(app, android.widget.FrameLayout(app)) != null)
        assertTrue(HomeWidget.views(app, null).apply(app, android.widget.FrameLayout(app)) != null)
        val question = Intent(QuickEntry.SAVE).also {
            RemoteInput.addResultsToIntent(arrayOf(RemoteInput.Builder(QuickEntry.TEXT).build()), it, Bundle().apply { putCharSequence(QuickEntry.TEXT, "how much on coffee?") })
        }
        QuickEntry.handle(app, store, question)
        assertEquals("$15 on coffee this month, 3 times", notifications.allNotifications.single().extras.getString("android.title"))
    }

    @Test fun theWeekInOneLine() = ready {
        assertNull(Reminders.week(state()))
        save("coffee 5")
        assertEquals("Most went on food.", Reminders.week(state()))
        DailyJob.run(app, store)
        assertEquals(1, Backup.copies(app).size)
    }

    @Test fun manyYearsOfEntriesStayQuick() = ready {
        val day = 24L * 60 * 60 * 1000
        val now = System.currentTimeMillis()
        val notes = listOf("coffee", "bus", "lunch", "tea", "rickshaw")
        database.dao().insert(List(9_000) { EntryRow(0, now - it / 5 * day - it % 5 * 3_600_000, Kind.EXPENSE, 100L + it % 7, 1, null, 0, 0, null, Category.FOOD, null, notes[it % 5]) })
        state()
        val started = System.nanoTime()
        repeat(3) { state().parser.parse("coffee"); state().answer("how much on coffee this year?") }
        val each = (System.nanoTime() - started) / 3_000_000
        println("9000 entries: $each ms")
        assertTrue("$each ms", each < 1_500)
    }

    @Test fun undoAlwaysPutsEverythingBack() = ready {
        store.addPot("Prize money", 9_000)
        store.setBill(bill("Netflix", 1_500, state().today.plusDays(2)))
        save("borrowed 40 from leo")
        save("lent sam 30")
        val typed = listOf(
            "coffee 5", "netflix 15", "netflix 18", "gym 30 monthly", "water 2 every week", "lent maya 20", "sam +10", "paid leo back 15", "120 dinner paypal split 3", "90 lunch split with sam and maya",
            "atm 50", "+500 salary", "prize money sam 20", "got 50 for prize money", "bus 3, tea 1", "lunch 12 yesterday", "120 dinner paypal, got 80 cash", "borrowed 10 from zed",
        )
        val random = kotlin.random.Random(3)
        repeat(60) {
            val before = state()
            val text = typed.random(random)
            val added = save(text)
            assertEquals(text, before.entries.size + added.size, state().entries.size)
            if (random.nextInt(4) != 0) { // the rest stays, so that every round starts somewhere new
                store.undo(added.map { it.id })
                assertEquals(text, before.entries, state().entries)
                assertEquals(text, before.bills, state().bills)
                assertEquals(text, before.summary, state().summary)
            }
        }
        // And whatever is there now goes through a backup unchanged.
        val last = state()
        store.import(store.export()!!)
        assertEquals(last.entries to last.bills, state().entries to state().bills)
    }

    /** Found by random touching on the phone: the bank was gone and its money was still in the total. */
    @Test fun aRemovedPlaceComesBackWithItsMoney() = ready {
        val id = store.addAccount("Old bank", AccountType.BANK, 700)
        store.add(listOf(Entry(Kind.EXPENSE, 100, id)))
        fun ok(s: HomeState) = assertEquals(s.summary.total, s.book.accounts.sumOf { s.summary.accounts[it.id] ?: 0 })
        store.removeAccount(state().book.accounts.first { it.id == id }, null)
        assertTrue(state().book.accounts.none { it.id == id }); ok(state())
        // The line that emptied it is slid away in History.
        store.delete(listOf(state().entries.first { it.kind == Kind.OPENING && it.amount < 0 }))
        assertEquals(600L, state().summary.accounts[id]); assertTrue(state().book.accounts.any { it.id == id }); ok(state())
        store.undo()
        assertTrue(state().book.accounts.none { it.id == id }); ok(state())
        // Something old that was paid from it turns out to have cost less.
        val old = state().entries.first { it.kind == Kind.EXPENSE && it.account == id }
        store.fix(old, old.copy(amount = 60)); ok(state())
    }
}
