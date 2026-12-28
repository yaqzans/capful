package app.hishab

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Kind
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.time.Instant

/** A Google Drive of our own that can also behave badly. */
private class PretendDrive {
    class F(val id: String, val about: JSONObject, var bytes: ByteArray, val at: Long)

    val files = mutableListOf<F>()
    /** How many of the next uploads arrive damaged, and what every call answers when something is wrong. */
    var damage = 0; var error = 0
    private var n = 0
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val path = x.requestURI.path; val query = java.net.URLDecoder.decode(x.requestURI.rawQuery.orEmpty(), "UTF-8")
            val body = x.requestBody.readBytes()
            var code = 200
            val out: ByteArray = when {
                error != 0 -> { code = error; "{}".toByteArray() }
                x.requestHeaders.getFirst("Authorization") != "Bearer key" -> { code = 401; "{}".toByteArray() }
                path == "/drive/v3/about" -> JSONObject().put("user", JSONObject().put("emailAddress", "someone@example.com")).toString().toByteArray()
                path == "/upload/drive/v3/files" -> {
                    // As bytes, so that nothing is changed on the way.
                    val s = String(body, Charsets.ISO_8859_1); val edge = "--" + x.requestHeaders.getFirst("Content-Type").substringAfter("boundary=")
                    val (about, text) = s.split(edge).drop(1).take(2).map { it.substringAfter("\r\n\r\n").removeSuffix("\r\n") }
                    val sent = text.toByteArray(Charsets.ISO_8859_1).let { if (damage > 0) { damage--; it.copyOf(it.size / 2) } else it }
                    F("f${n++}", JSONObject(String(about.toByteArray(Charsets.ISO_8859_1))), sent, System.nanoTime()).also { files += it }.json().toString().toByteArray()
                }
                path == "/drive/v3/files" && x.requestMethod == "POST" -> F("f${n++}", JSONObject(body.decodeToString()), ByteArray(0), System.nanoTime()).also { files += it }.json().toString().toByteArray()
                path == "/drive/v3/files" -> {
                    val what = query.substringAfter("value='").substringBefore("'")
                    JSONObject().put("files", JSONArray().also { a -> files.filter { it.about.getJSONObject("appProperties").getString("capful") == what }.sortedByDescending { it.at }.forEach { a.put(it.json()) } }).toString().toByteArray()
                }
                x.requestMethod == "DELETE" -> { files.removeAll { path.endsWith("/${it.id}") }; code = 204; ByteArray(0) }
                else -> files.find { path.endsWith("/${it.id}") }?.bytes ?: ByteArray(0).also { code = 404 }
            }
            x.sendResponseHeaders(code, if (code == 204) -1 else out.size.toLong()); if (code != 204) x.responseBody.use { it.write(out) }; x.close()
        }
        start()
    }

    private fun F.json() = JSONObject(about.toString()).put("id", id).put("md5Checksum", Safe.md5(bytes)).put("createdTime", Instant.now().toString())
    val address get() = "http://127.0.0.1:${server.address.port}"
    val copies get() = files.filter { it.about.getJSONObject("appProperties").getString("capful") == "backup" }
    fun stop() = server.stop(0)
}

/** The backup that has to be right on the worst day: a lost phone, a bad connection, two phones at once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val cloud = PretendDrive()
    private val open = mutableListOf<HishabDatabase>()
    private var clock = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli()

    private inner class Phone(name: String) {
        val store = Store(Room.inMemoryDatabaseBuilder(app, HishabDatabase::class.java).build().also { open += it })
        val safe = Safe(store, Drive("key", cloud.address), name, name) { clock }
        suspend fun start() = apply { store.setUp(Setup("USD", listOf(NewAccount("Cash", AccountType.CASH, 10_000), NewAccount("Bank", AccountType.BANK, 90_000)))) }
        suspend fun say(text: String) = store.chat.say(text)!!
        suspend fun notes() = store.state.first()!!.entries.map { it.note }.filter { it.isNotEmpty() }.toSet()
    }

    private fun later(days: Int = 0, minutes: Int = 5) { clock += days * 86_400_000L + minutes * 60_000L }

    @After fun close() { open.forEach { it.close() }; cloud.stop() }

    @Test fun aNewPhoneCarriesOn() = runBlocking {
        val old = Phone("old").start(); old.say("coffee 5, bus 2"); old.say("lent maya 20"); old.store.addSection("Pets", "paw"); old.say("vet 40")
        assertEquals(Safe.Outcome.Saved, old.safe.run())
        // Installed on another phone, nothing set up, signed in.
        later(); val new = Phone("new")
        assertTrue(new.safe.run() is Safe.Outcome.Back)
        val (a, b) = old.store.state.first()!! to new.store.state.first()!!
        assertEquals(a.entries, b.entries); assertEquals(a.summary, b.summary); assertEquals(a.book.kinds, b.book.kinds)
        // It goes on from there, and saves by itself.
        later(); new.say("lunch 9"); assertEquals(Safe.Outcome.Saved, new.safe.run()); assertEquals("new", new.store.setting(Settings.DRIVE_SEEN)?.let { cloud.copies.last().about.getJSONObject("appProperties").getString("phone") })
        // The old one lay in a drawer with nothing new in it, so it simply gets what the new one wrote.
        later(); assertTrue(old.safe.run() is Safe.Outcome.Back); assertTrue("lunch" in old.notes())
    }

    /** An empty phone, or one that was just set up, can't wipe out what is there. */
    @Test fun aFreshPhoneNeverPushesAsideWhatIsThere() = runBlocking {
        val old = Phone("old").start(); old.say("coffee 5"); old.safe.run()
        later(); val new = Phone("new").start(); new.say("tea 3")
        val o = new.safe.run()
        assertTrue(o is Safe.Outcome.Choose); assertEquals(1, cloud.copies.size); assertEquals("old", new.store.state.first()!!.settings.driveOther?.third)
        // Asking again changes nothing until somebody has said it.
        later(); new.safe.run(); assertEquals(1, cloud.copies.size)
        assertTrue(new.safe.takeTheirs() is Safe.Outcome.Back); assertEquals(setOf("coffee"), new.notes()); assertNull(new.store.state.first()!!.settings.driveOther)
    }

    @Test fun itSaysWhoseDriveItIs() = assertEquals("someone@example.com", Drive("key", cloud.address).owner())

    /** Gone means gone: from every phone, and a new phone starts with nothing. What isn't a backup stays. */
    @Test fun deletingItFromDrive() = runBlocking {
        val old = Phone("old").start(); old.say("coffee 5"); old.safe.run(); later(days = 1); old.say("tea 3"); old.safe.run()
        later(); val new = Phone("new"); new.safe.run(); later(days = 1); new.say("lunch 9"); new.safe.run()
        val n = cloud.copies.size; assertTrue(n >= 3); val others = cloud.files.size - n; assertTrue(others > 0)
        assertEquals(n, new.safe.wipe())
        assertEquals(0, cloud.copies.size); assertEquals(others, cloud.files.size); assertTrue("lunch" in new.notes())
        later(); assertEquals(Safe.Outcome.Empty, Phone("clean").safe.run())
        // When Drive says no, it has to say so instead of pretending.
        later(); new.safe.run(); cloud.error = 500; assertTrue(runCatching { new.safe.wipe() }.isFailure); cloud.error = 0; assertEquals(1, cloud.copies.size)
    }

    /** The version for trying things out and the real one share a Google project, but never their backups. */
    @Test fun madeUpMoneyNeverReachesTheRealApp() = runBlocking {
        clock = Instant.parse("2027-02-01T12:00:00Z").toEpochMilli()
        val real = Phone("real").start(); real.say("rent 500"); real.safe.run()
        val trying = Phone("trying").start(); trying.say("coffee 5"); val test = Safe(trying.store, Drive("key", cloud.address, test = true), "trying", "trying") { clock }
        assertEquals(Safe.Outcome.Saved, test.run())
        later(); assertEquals(Safe.Outcome.Back::class, Phone("next").let { p -> p.safe.run().also { assertEquals(setOf("rent"), p.notes()) } }::class)
        assertEquals(1, test.wipe()); assertEquals(1, cloud.copies.size)
    }

    /** What was planned can get lost with the app, so it has to know by itself that something is still waiting. */
    @Test fun itKnowsWhatIsNotSavedYet() = runBlocking {
        val p = Phone("p").start(); p.say("coffee 5"); assertFalse("nobody is signed in", Safe.unsaved(p.store))
        p.store.set(Settings.DRIVE_ACCOUNT, "someone"); assertTrue(Safe.unsaved(p.store))
        p.safe.run(); assertFalse(Safe.unsaved(p.store))
        p.say("tea 3"); assertTrue(Safe.unsaved(p.store))
        later(); p.safe.run(); assertFalse(Safe.unsaved(p.store))
    }

    @Test fun orThisPhoneCounts() = runBlocking {
        val old = Phone("old").start(); old.say("coffee 5"); old.safe.run()
        later(days = 1); val new = Phone("new").start(); new.say("tea 3"); new.safe.run()
        assertEquals(Safe.Outcome.Saved, new.safe.keepMine()); assertEquals(setOf("tea"), new.notes())
        // The other one is still in Drive, for a week.
        assertEquals(2, cloud.copies.size)
        // And the old phone, which has something of its own since, asks as well.
        later(); old.say("bread 2"); assertTrue(old.safe.run() is Safe.Outcome.Choose); assertEquals(2, cloud.copies.size)
    }

    @Test fun aDamagedUploadNeverReplacesAGoodOne() = runBlocking {
        val p = Phone("p").start(); p.say("coffee 5"); p.safe.run(); val good = cloud.copies.single().id
        // Damaged once: it is sent again.
        later(days = 1); p.say("tea 3"); cloud.damage = 1; assertEquals(Safe.Outcome.Saved, p.safe.run()); assertEquals(2, cloud.copies.size)
        for (c in cloud.copies) Backup.read(c.bytes.decodeToString())
        // Damaged every time: it says so, and everything from before is still there and whole.
        later(days = 1); p.say("milk 2"); cloud.damage = 9; assertTrue(runCatching { p.safe.run() }.isFailure); cloud.damage = 0
        assertEquals(2, cloud.copies.size); assertTrue(cloud.copies.any { it.id == good })
        later(); assertEquals(Safe.Outcome.Saved, p.safe.run()); assertEquals(3, cloud.copies.size)
    }

    /** Something went wrong inside Drive itself: the day before is better than nothing. */
    @Test fun aBrokenFileIsPassedOver() = runBlocking {
        val p = Phone("p").start(); p.say("coffee 5"); p.safe.run(); later(days = 1); p.say("tea 3"); p.safe.run()
        cloud.copies.last().bytes = "{\"app\":\"hishab\",\"vers".toByteArray()
        val new = Phone("new"); assertTrue(new.safe.run() is Safe.Outcome.Back); assertEquals(setOf("coffee"), new.notes())
        cloud.copies.forEach { it.bytes = "gone".toByteArray() }
        val third = Phone("third"); assertTrue(runCatching { third.safe.run() }.isFailure); assertNull(third.store.state.first())
    }

    @Test fun sevenDaysAreKeptAndOneFileForEach() = runBlocking {
        val p = Phone("p").start()
        repeat(12) { d -> repeat(3) { p.say("coffee ${d + 1}"); later(minutes = 30); assertEquals(Safe.Outcome.Saved, p.safe.run()) }; later(days = 1, minutes = 0) }
        assertEquals(7, cloud.copies.size); assertEquals(7, cloud.copies.map { it.about.getString("name") }.distinct().size)
        assertEquals(1, cloud.files.count { it.about.getJSONObject("appProperties").getString("capful") == "folder" })
        // Nothing new on the same day is no new file.
        p.say("tea 1"); p.safe.run(); val before = cloud.copies.map { it.id }; later(); p.safe.run(); assertEquals(before, cloud.copies.map { it.id })
    }

    @Test fun withoutAConnectionNothingIsLost() = runBlocking {
        val p = Phone("p").start(); p.say("coffee 5"); p.safe.run()
        later(days = 1); p.say("tea 3"); cloud.error = 503
        assertTrue(runCatching { p.safe.run() }.isFailure); assertEquals(setOf("coffee", "tea"), p.notes()); assertEquals(1, cloud.copies.size)
        // An empty phone with a bad connection stays empty: it doesn't think there is nothing.
        val new = Phone("new"); assertTrue(runCatching { new.safe.run() }.isFailure)
        cloud.error = 0; assertEquals(Safe.Outcome.Saved, p.safe.run()); assertTrue(new.safe.run() is Safe.Outcome.Back)
        assertEquals(Safe.Outcome.Empty, Safe(Phone("x").store, Drive("key", cloud.also { it.files.clear() }.address), "x") { clock }.run())
    }

    @Test fun theBiggestLifeComesBackTheSame() = runBlocking {
        val p = Phone("p").start()
        p.store.add(List(6_000) { i -> Entry(Kind.EXPENSE, 100L + i, 1, category = Category.FOOD, note = "caf\u00e9 \uD83C\uDF5C \"$i\"\n") })
        assertEquals(Safe.Outcome.Saved, p.safe.run())
        val new = Phone("new"); new.safe.run(); assertEquals(p.store.state.first()!!.entries, new.store.state.first()!!.entries)
    }
}
