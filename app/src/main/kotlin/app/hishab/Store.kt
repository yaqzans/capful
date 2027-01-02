package app.hishab

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Bill
import app.hishab.core.Bills
import app.hishab.core.Book
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Every
import app.hishab.core.Layout
import app.hishab.core.Shown
import app.hishab.core.Kind
import app.hishab.core.Learned
import app.hishab.core.Ledger
import app.hishab.core.MessageReader
import app.hishab.core.Money
import app.hishab.core.Telling
import app.hishab.core.Twice
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

@Entity(tableName = "entries")
data class EntryRow(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val at: Long,
    val kind: Kind,
    val amount: Long,
    val account: Long,
    val toAccount: Long?,
    val fee: Long,
    val paidBack: Long,
    val paidBackAccount: Long?,
    val category: Category?,
    val person: String?,
    val note: String,
    /** The owner said which account it was. */
    @ColumnInfo(defaultValue = "0") val picked: Boolean = false,
) {
    fun toEntry() = Entry(kind, amount, account, toAccount, fee, paidBack, paidBackAccount, category, person, note, at, id, picked)
}

private fun Entry.toRow() =
    EntryRow(id, at, kind, amount, account, toAccount, fee, paidBack, paidBackAccount, category, person, note, picked)

@Entity(tableName = "accounts")
data class AccountRow(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val name: String,
    val type: AccountType,
    /** No longer used, but older entries still need its name. */
    @ColumnInfo(defaultValue = "0") val closed: Boolean = false,
)

@Entity(tableName = "learned")
data class LearnedRow(@PrimaryKey val word: String, val category: Category?, val account: Long?)

@Entity(tableName = "bills")
data class BillRow(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val name: String,
    val amount: Long,
    val account: Long,
    val category: Category?,
    val every: Every,
    /** Days since 1970, so that time zones cannot move a bill. */
    val next: Long,
    val day: Int,
) {
    fun toBill() = Bill(name, amount, account, category, every, LocalDate.ofEpochDay(next), day, id)
}

private fun Bill.toRow() = BillRow(id, name, amount, account, category, every, next.toEpochDay(), day)

@Entity(tableName = "settings")
data class SettingRow(@PrimaryKey val name: String, val value: String)

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries ORDER BY at DESC, id DESC")
    fun entries(): Flow<List<EntryRow>>

    @Query("SELECT * FROM accounts ORDER BY id")
    fun accounts(): Flow<List<AccountRow>>

    @Query("SELECT * FROM learned")
    fun learned(): Flow<List<LearnedRow>>

    @Query("SELECT * FROM settings")
    fun settings(): Flow<List<SettingRow>>

    @Query("SELECT * FROM bills ORDER BY next, id")
    fun bills(): Flow<List<BillRow>>

    @Upsert
    suspend fun setBill(row: BillRow)

    @Query("DELETE FROM bills WHERE id = :id")
    suspend fun deleteBill(id: Long)

    @Query("UPDATE bills SET amount = amount * :by")
    suspend fun multiplyBills(by: Long)

    @Update
    suspend fun updateAccount(row: AccountRow)

    @Insert
    suspend fun insertAccounts(rows: List<AccountRow>)

    @Insert
    suspend fun insertLearned(rows: List<LearnedRow>)

    @Insert
    suspend fun insertBills(rows: List<BillRow>)

    @Insert
    suspend fun insertSettings(rows: List<SettingRow>)

    @Query("SELECT * FROM learned WHERE word = :word")
    suspend fun learned(word: String): LearnedRow?

    @Insert
    suspend fun insert(rows: List<EntryRow>): List<Long>

    @Insert
    suspend fun insertAccount(row: AccountRow): Long

    @Upsert
    suspend fun put(rows: List<EntryRow>)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteAccount(id: Long)

    @Query("DELETE FROM learned WHERE word = :word")
    suspend fun forget(word: String)

    @Query("DELETE FROM settings WHERE name = :name")
    suspend fun unset(name: String)

    @Query("DELETE FROM entries WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("DELETE FROM entries WHERE account = :pot AND kind IN ('HELD_IN', 'HELD_OUT')")
    suspend fun deletePotEntries(pot: Long)

    @Query("DELETE FROM accounts WHERE id = :pot AND type = 'HELD'")
    suspend fun deletePot(pot: Long)

    @Query("UPDATE entries SET amount = amount * :by, fee = fee * :by, paidBack = paidBack * :by")
    suspend fun multiply(by: Long)

    @Upsert
    suspend fun learn(row: LearnedRow)

    @Upsert
    suspend fun set(row: SettingRow)
}

/** A section is kept by its name, also one the owner opened themselves. */
class SectionNames {
    @androidx.room.TypeConverter fun write(of: Category?): String? = of?.name
    @androidx.room.TypeConverter fun read(name: String?): Category? = name?.let(Category::valueOf)
}

@androidx.room.TypeConverters(SectionNames::class)
@Database(entities = [EntryRow::class, AccountRow::class, LearnedRow::class, SettingRow::class, BillRow::class], version = 4)
abstract class HishabDatabase : RoomDatabase() {
    abstract fun dao(): EntryDao
}

/** Version 0.1 only knew taka and four fixed places. */
val FROM_1_TO_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        fun id(column: String) = "CASE $column WHEN 'POCKET' THEN 1 WHEN 'BANK' THEN 2 WHEN 'SAVINGS' THEN 3 WHEN 'BKASH' THEN 4 END"
        listOf(
            "CREATE TABLE `accounts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL)",
            "CREATE TABLE `settings` (`name` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`name`))",
            "INSERT INTO accounts SELECT 1, 'Cash', 'CASH' FROM (SELECT 1) WHERE EXISTS (SELECT * FROM entries)",
            "INSERT INTO accounts SELECT 2, 'Bank', 'BANK' FROM (SELECT 1) WHERE EXISTS (SELECT * FROM entries)",
            "INSERT INTO accounts SELECT 3, 'Savings', 'SAVINGS' FROM (SELECT 1) WHERE EXISTS (SELECT * FROM entries)",
            "INSERT INTO accounts SELECT 4, 'bKash', 'WALLET' FROM (SELECT 1) WHERE EXISTS (SELECT * FROM entries)",
            "INSERT INTO settings SELECT 'currency', 'BDT' FROM (SELECT 1) WHERE EXISTS (SELECT * FROM entries)",
            "ALTER TABLE entries RENAME TO old_entries",
            "CREATE TABLE `entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `kind` TEXT NOT NULL, " +
                "`amount` INTEGER NOT NULL, `account` INTEGER NOT NULL, `toAccount` INTEGER, `fee` INTEGER NOT NULL, " +
                "`paidBack` INTEGER NOT NULL, `paidBackAccount` INTEGER, `category` TEXT, `person` TEXT, `note` TEXT NOT NULL)",
            "INSERT INTO entries SELECT id, at, kind, amount, ${id("place")}, ${id("toPlace")}, fee, paidBack, ${id("paidBackPlace")}, " +
                "category, person, note FROM old_entries",
            "DROP TABLE old_entries",
            "ALTER TABLE learned RENAME TO old_learned",
            "CREATE TABLE `learned` (`word` TEXT NOT NULL, `category` TEXT, `account` INTEGER, PRIMARY KEY(`word`))",
            "INSERT INTO learned SELECT word, category, ${id("place")} FROM old_learned",
            "DROP TABLE old_learned",
        ).forEach(db::execSQL)
    }
}

val FROM_2_TO_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL(
        "CREATE TABLE `bills` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `amount` INTEGER NOT NULL, `account` INTEGER NOT NULL, " +
            "`category` TEXT, `every` TEXT NOT NULL, `next` INTEGER NOT NULL, `day` INTEGER NOT NULL)",
    )
}

/** Which account the owner named, and places that are no longer used. */
val FROM_3_TO_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `entries` ADD COLUMN `picked` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `accounts` ADD COLUMN `closed` INTEGER NOT NULL DEFAULT 0")
    }
}

/** What has to happen to take back the last thing that was done. */
data class Step(
    /** Entries to take out again. */
    val added: List<Long>,
    /** Entries to put back the way they were. */
    val old: List<Entry> = emptyList(),
    /** The bills as they were, when those changed too. */
    val bills: List<Bill>? = null,
)

/** The one place that reads and writes money. The app and the notification both use it. */
class Store(private val database: HishabDatabase, private val now: () -> Long = System::currentTimeMillis) {
    private val dao = database.dao()

    /** The conversation of the text box, the microphone and the notification. */
    val chat = Chat(this, now)

    private var made: Triple<List<Any>, Long, HomeState>? = null

    /** Null until setup is finished. */
    val state: Flow<HomeState?> = combine(dao.entries(), dao.accounts(), dao.learned(), dao.settings(), dao.bills()) { entries, accounts, learned, rows, bills ->
        val settings = rows.associate { it.name to it.value }
        val currency = settings[CURRENCY]
        if (currency == null || accounts.isEmpty()) return@combine null
        // Nothing changed: then it is still the same state, with everything that was read and worked out in it. Without this every
        // message had to be understood from the very beginning, and the first one took a second and a half on a slow phone.
        val from = listOf(entries, accounts, learned, rows, bills); val time = now()
        synchronized(this@Store) { made }?.let { (of, at, made) -> if (of == from && time - at in 0..300_000 && made.today == Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()) return@combine made }
        val all = entries.map { it.toEntry() }
        // A removed place stays away only while it is empty. When the line that emptied it is taken back or changed, its money
        // is in the total again, so the place has to be there too.
        val (closed, open) = accounts.partition { a -> a.closed && all.sumOf { it.movements[a.id] ?: 0 } == 0L }
        val (pots, own) = open.map { Account(it.id, it.name, it.type) }.partition { it.type == AccountType.HELD }
        HomeState.of(
            Book(Money(currency, Locale.getDefault(), settings[SCALE]?.toInt() ?: 0), own, pots, settings[MAIN]?.toLongOrNull(), closed.map { Account(it.id, it.name, it.type) }, Settings.sections(settings[SECTIONS]), Settings.without(settings[WITHOUT])),
            all,
            learned.associate { it.word to Learned(it.category, it.account) },
            Instant.ofEpochMilli(now()), ZoneId.systemDefault(),
            Settings(settings), bills.map { it.toBill() },
        ).also { new -> synchronized(this@Store) { made = Triple(from, time, new) } }
    }.flowOn(Dispatchers.Default)

    suspend fun setting(name: String): String? = dao.settings().first().find { it.name == name }?.value
    suspend fun set(name: String, value: String) = dao.set(SettingRow(name, value))
    suspend fun unset(name: String) = dao.unset(name)

    private val zone get() = ZoneId.systemDefault()
    private fun today() = Instant.ofEpochMilli(now()).atZone(zone).toLocalDate()

    /** The moment something happened: [daysAgo], at [time] minutes after midnight when that was said, and never later than now. */
    private fun moment(daysAgo: Int, time: Int?): Long {
        val day = Instant.ofEpochMilli(now()).atZone(zone).minusDays(daysAgo.toLong())
        val at = if (time == null) day else day.toLocalDate().atTime(time / 60, time % 60).atZone(zone)
        return minOf(at.toInstant().toEpochMilli(), now())
    }

    /** With [every] it also goes on the list of bills, for the next time. */
    suspend fun add(new: List<Entry>, daysAgo: Int = 0, every: Every? = null, time: Int? = null): List<Entry> = database.withTransaction {
        val at = moment(daysAgo, time)
        // Paid out of what is held, and nobody said from where: from the place where it is.
        val inside = if (new.any { it.kind == Kind.HELD_OUT && !it.picked }) state.first()?.summary?.inside.orEmpty() else emptyMap()
        val stamped = new.map { e -> e.copy(id = 0, at = at, paidBackAccount = if (e.kind == Kind.HELD_OUT && !e.picked && e.toAccount == null && e.paidBackAccount == null) inside[e.account]?.maxByOrNull { it.value }?.key else e.paidBackAccount) }
        val day = today().minusDays(daysAgo.toLong())
        val bills = dao.bills().first().map { it.toBill() }
        for (e in stamped) {
            // Written down by hand, so it must not be added again on the day itself. A new price counts from now on.
            val bill = Bills.paidBy(e, bills, day)
            if (bill != null) dao.setBill(bill.paid().copy(amount = e.amount).toRow())
            else if (every != null && e.kind == Kind.EXPENSE) {
                dao.setBill(Bill(e.note.replaceFirstChar { it.uppercase() }, e.amount, e.account, e.category, every, day).paid().toRow())
            }
        }
        dao.insert(stamped.map { it.toRow() }).zip(stamped) { id, e -> e.copy(id = id) }.also { added -> last = Step(added.map { it.id }, bills = bills) }
    }

    /** Writes down a whole day, or several, as one step: one Undo takes all of it back. */
    suspend fun addDays(items: List<Telling.Item>): List<Entry> = database.withTransaction {
        val bills = dao.bills().first().map { it.toBill() }
        val saved = items.map { (e, ago) -> add(listOf(e), ago).single() }
        last = Step(saved.map { it.id }, bills = bills)
        saved
    }

    /** Puts [new] in the place of [old]: "no, it was 6", or an income sorted over two accounts. */
    suspend fun replace(old: List<Entry>, new: List<Entry>, daysAgo: Int? = null): List<Entry> = database.withTransaction {
        val at = if (daysAgo != null) moment(daysAgo, null) else null
        val stamped = new.mapIndexed { i, e -> e.copy(id = old.getOrNull(i)?.id ?: 0, at = at ?: old.getOrNull(i)?.at ?: old.firstOrNull()?.at ?: now()) }
        dao.delete(old.drop(new.size).map { it.id })
        val (known, fresh) = stamped.partition { it.id != 0L }
        dao.put(known.map { it.toRow() })
        val added = dao.insert(fresh.map { it.toRow() }).zip(fresh) { id, e -> e.copy(id = id) }
        last = Step(added.map { it.id }, old)
        old.zip(stamped).filter { (a, b) -> a.kind == b.kind && a != b }.distinctBy { (a, b) -> listOf(a.note, a.person, a.category, b.note, b.person, b.category) }.forEach { (a, b) -> learn(a, b) }
        known + added
    }

    suspend fun delete(all: List<Entry>) {
        dao.delete(all.map { it.id })
        last = Step(emptyList(), all)
    }

    /** What Undo takes back. */
    private var last: Step? = null

    /** Takes back the last thing that was done, and with it any bill that it paid or started. */
    suspend fun undo() = database.withTransaction {
        val step = last ?: return@withTransaction
        last = null
        dao.delete(step.added)
        if (step.old.isNotEmpty()) dao.put(step.old.map { it.toRow() })
        val before = step.bills ?: return@withTransaction
        val now = dao.bills().first().map { it.toBill() }
        now.filter { b -> before.none { it.id == b.id } }.forEach { dao.deleteBill(it.id) }
        before.filter { it !in now }.forEach { dao.setBill(it.toRow()) }
    }

    /** Takes back a change, when that change is still the last thing that happened. Gives back whether it was. */
    suspend fun unchange(old: List<Entry>): Boolean = (old.isNotEmpty() && last?.old?.map { it.id } == old.map { it.id }).also { if (it) undo() }

    /** From a notification that may be hours old. */
    suspend fun undo(ids: List<Long>) = if (last?.added?.toSet() == ids.toSet() && last?.old?.isEmpty() == true) undo() else dao.delete(ids)

    /** Writes down every bill that has come due since last time. */
    suspend fun settleBills(): List<Entry> = database.withTransaction {
        val (due, after) = Bills.settle(dao.bills().first().map { it.toBill() }, today())
        if (due.isEmpty()) return@withTransaction emptyList()
        after.forEach { dao.setBill(it.toRow()) }
        val stamped = due.map { (bill, day) ->
            // Nine in the morning, but never later than now.
            val at = minOf(now(), day.atTime(9, 0).atZone(zone).toInstant().toEpochMilli())
            Entry(Kind.EXPENSE, bill.amount, bill.account, category = bill.category, note = bill.name, at = at, picked = true)
        }
        dao.insert(stamped.map { it.toRow() }).zip(stamped) { id, e -> e.copy(id = id) }
    }

    suspend fun setBill(bill: Bill) = dao.setBill(bill.toRow())
    suspend fun deleteBill(id: Long) = dao.deleteBill(id)

    /** "Not today" and "that's not a bill" are remembered, but not for ever. */
    suspend fun turnDown(what: String) = set(NO, (setting(NO).orEmpty().split("|") + what).filter { it.isNotEmpty() }.distinct().takeLast(150).joinToString("|"))

    /** These are about somebody else after all. What Undo takes back stays what it was. */
    suspend fun about(entries: List<Entry>, was: String, who: String): List<Entry> = entries.map { if (it.person.equals(was, true)) it.copy(person = who) else it }.also { all -> dao.put(all.map { it.toRow() }) }

    /** Another name for somebody, everywhere. False when there is somebody with that name. */
    suspend fun renamePerson(old: String, new: String): Boolean = database.withTransaction {
        val now = state.first() ?: return@withTransaction false; val name = new.trim().take(24)
        if (name.isEmpty() || !name.equals(old, true) && now.everybody.any { it.equals(name, true) }) return@withTransaction false
        dao.put(dao.entries().first().filter { it.person.equals(old, true) }.map { it.copy(person = name) })
        dao.settings().first().forEach { s ->
            if (s.name == Settings.dueKey(old)) { unset(s.name); set(Settings.dueKey(name), s.value) }
            if (s.name.startsWith("always.") && s.value.equals(old, true)) set(s.name, name)
            if (s.name == Settings.PEOPLE) set(s.name, s.value.lines().joinToString("\n") { if (it.equals(old, true)) name else it })
        }
        true
    }

    suspend fun giveUp(person: String) {
        Ledger.giveUp(state.first()?.entries.orEmpty(), person)?.let { add(listOf(it)) }
    }

    /** What came of a message: written down, or the same payment as [entry] and then [added] is false. [was] is how that looked before, [new] what the message said. */
    class Heard(val entry: Entry, val added: Boolean, val certain: Boolean, val was: Entry, val new: Entry)

    // A text and its notification come in the same second. One after the other, or neither would know of the other one.
    private val listening = kotlinx.coroutines.sync.Mutex()

    /** Null when it is not about money moving. */
    suspend fun hear(text: String, sender: String = "", source: String = "sms:${sender.trim().lowercase()}"): Heard? = listening.withLock {
        val state = state.first() ?: return null
        val read = state.reader.read(text, sender) ?: return null
        val (ref, mark) = Twice.reference(text) to Twice.mark(text)
        val seen = Twice.read(setting(Settings.SEEN)); val at = now()
        fun own(words: String): Boolean = words.isBlank() || state.book.accounts.any { it.type != AccountType.CASH && words.contains(it.name, true) } || app.hishab.core.Parser.isMoneyPlace(words)
        suspend fun remember(entry: Long) = set(Settings.SEEN, Twice.write(seen + Twice.Seen(at, source, ref, mark, entry, read.moved, read.balance, read.sure), at))
        when (val v = Twice.judge(read, source, ref, mark, at, state.entries, seen, ::own)) {
            Twice.Verdict.New -> add(listOf(read.entry)).single().let { remember(it.id); Heard(it, true, true, it, it) }
            is Twice.Verdict.Same -> {
                val was = state.entries.find { it.id == v.entry } ?: return null
                v.better?.let { dao.put(listOf(it.toRow())) }
                remember(v.entry)
                Heard(v.better ?: was, false, v.certain, was, read.entry.copy(at = at))
            }
        }
    }

    /** It was two payments after all: the first as it was, and the other one next to it. */
    suspend fun two(was: Entry, new: Entry): List<Entry> {
        if (state.first()?.entries?.any { it.id == was.id } == true) dao.put(listOf(was.toRow()))
        return add(listOf(new))
    }

    /** A message told about this before it was typed. */
    suspend fun toldBefore(typed: Entry): Entry? = Twice.toldBefore(typed, state.first()?.entries.orEmpty(), Twice.read(setting(Settings.SEEN)), now())

    /** [typed] is the payment that was there already, and is now called [one]. */
    suspend fun once(typed: Entry, one: Entry) = database.withTransaction { dao.delete(listOf(typed.id)); dao.put(listOf(one.toRow())) }

    /** Null when it is not about money moving, or was already written down. */
    suspend fun addMessage(text: String, sender: String = ""): List<Entry>? = hear(text, sender, if (sender.isEmpty()) "shared" else "sms:${sender.trim().lowercase()}")?.takeIf { it.added }?.let { listOf(it.entry) }

    /** Changes an entry and remembers the correction for the next time these words are used. */
    suspend fun fix(old: Entry, new: Entry) {
        dao.put(listOf(new.copy(picked = new.picked || new.account != old.account).toRow()))
        last = Step(emptyList(), listOf(old))
        if (new.kind == Kind.EXPENSE && new.amount != old.amount && old.note.isNotBlank()) {
            dao.bills().first().find { it.name.equals(old.note, ignoreCase = true) && it.amount == old.amount }?.let { dao.setBill(it.copy(amount = new.amount)) }
        }
        learn(old, new)
    }

    /** The account isn't kept here: the entry itself remembers that it was picked, and the next guess looks at that. */
    private suspend fun learn(old: Entry, new: Entry) {
        // "Sammy" was put right to "Sam": that is who is meant next time.
        if (old.person != null && new.person != null && old.person != new.person) state.first()?.let { s ->
            if (s.entries.none { it.id != new.id && it.person.equals(old.person, true) }) s.parser.nameToLearn(old.person!!, new.person!!)?.let { dao.learn(LearnedRow(it, null, null)) }
        }
        if (new.kind != Kind.EXPENSE || new.category == old.category) return
        val category = new.category ?: return
        val now = state.first() ?: return
        for (word in now.parser.keysToLearn(new.note, category)) {
            val before = dao.learned(word)
            // What they usually pick counts, not one exception: coffee that always goes to Food and once to Work stays Food, until it is Work again.
            if (before?.category != null && before.category != category) {
                val lately = now.entries.filter { it.kind == Kind.EXPENSE && it.id != new.id && " $word " in " ${app.hishab.core.Parser.keyOf(it.note)} " }.sortedByDescending { it.at }.take(6)
                if (lately.count { it.category == before.category } >= 3 && lately.none { it.category == category }) continue
            }
            dao.learn(LearnedRow(word, category, before?.account))
        }
    }

    // ---- sections ----

    private suspend fun saveSections(all: List<app.hishab.core.OwnSection>) = dao.set(SettingRow(SECTIONS, Settings.write(all)))

    /** Opens a section. What belongs in it is known from its name, from [words], and from what is put there. */
    suspend fun addSection(label: String, sign: String, words: List<String> = emptyList()): Category? = database.withTransaction {
        val book = state.first()?.book ?: return@withTransaction null
        val kind = Category.own(label.trim().replaceFirstChar(Char::uppercase), sign)
        if (kind.label.isEmpty()) return@withTransaction null
        // One from the start that was thrown out comes back as itself.
        Category.entries.find { it.label.equals(kind.label, true) && it in book.without }?.let { was -> dao.set(SettingRow(WITHOUT, (book.without - was).joinToString("|") { it.name })); return@withTransaction was }
        book.kinds.find { it.label.equals(kind.label, true) }?.let { return@withTransaction it }
        saveSections(book.sections + app.hishab.core.OwnSection(kind, words))
        kind
    }

    /** Another name, another picture or other words. Everything that was in it stays in it. */
    suspend fun changeSection(old: Category, label: String, sign: String, words: List<String>) = database.withTransaction {
        val book = state.first()?.book ?: return@withTransaction
        // Food that is called something else is still food to the app, and its picture says so.
        val new = Category.own(label.trim(), if (old.base.own) sign else old.base.name.lowercase())
        val back = old.base.takeIf { !it.own && it.label.equals(label.trim(), true) }
        val rest = book.sections.filter { it.kind != old }
        if (back != null) saveSections(rest)
        else if (label.isNotBlank()) { val at = book.sections.indexOfFirst { it.kind == old }; saveSections(rest.toMutableList().apply { add(if (at < 0) size else at, app.hishab.core.OwnSection(new, words)) }) }
        val to = back ?: new
        if (label.isNotBlank() && to != old) replaceSection(old) { to }
    }

    /** Throws a section out. What was in it goes where the app would put it now, or where [to] says. */
    suspend fun removeSection(old: Category, to: Category?) {
        database.withTransaction {
            val book = state.first()?.book ?: return@withTransaction
            saveSections(book.sections.filter { it.kind != old })
            if (!old.base.own) dao.set(SettingRow(WITHOUT, (book.without + old.base).joinToString("|") { it.name }))
        }
        val parser = state.first { it != null && old !in it.book.kinds }!!.parser
        database.withTransaction {
            dao.learned().first().filter { it.category == old }.forEach { if (it.account == null) dao.forget(it.word) else dao.learn(it.copy(category = null)) }
            replaceSection(old) { note -> to ?: parser.guess(note)?.takeIf { it != old } ?: Category.OTHER }
        }
    }

    private suspend fun replaceSection(old: Category, to: (String) -> Category) {
        dao.put(dao.entries().first().filter { it.category == old }.map { it.copy(category = to(it.note)) })
        dao.bills().first().filter { it.category == old }.forEach { dao.setBill(it.copy(category = to(it.name))) }
        dao.learned().first().filter { it.category == old }.forEach { dao.learn(it.copy(category = to(it.word))) }
        dao.learned().first().find { it.word == "#${old.name}" }?.let { dao.forget(it.word); dao.learn(it.copy(word = "#${to("").name}")) }
        setting(Settings.limitKey(old))?.let { unset(Settings.limitKey(old)); if (to("") != Category.OTHER) set(Settings.limitKey(to("")), it) }
        last = null
    }

    /** What it learned about a word and a section goes. What pays for it stays. */
    suspend fun unlearn(word: String) { dao.learned(word)?.let { if (it.account == null) dao.forget(word) else dao.learn(it.copy(category = null)) } }

    /** Things from before that belong in a section that was opened later. */
    suspend fun moveInto(kind: Category, entries: List<Entry>) = dao.put(entries.map { it.copy(category = kind).toRow() })

    /** The next sentence that is built like [text] is about the same [kind] of thing. */
    suspend fun learnShape(text: String, kind: Kind) {
        val parser = state.first()?.parser ?: return
        val key = parser.shapeToLearn(text, kind) ?: return
        parser.shapeKeys(key).forEach { dao.forget(it) }
        dao.learn(LearnedRow(key, null, null))
    }

    /** "Always pay foodpanda with bKash." Without a [key] it is about everything, without an [account] the rule goes. */
    suspend fun always(key: String?, account: Long?) {
        when {
            key == null -> if (account == null) unset(MAIN) else set(MAIN, account.toString())
            account == null -> if (dao.learned(key)?.category == null) dao.forget(key) else dao.learn(LearnedRow(key, dao.learned(key)?.category, null))
            else -> dao.learn(LearnedRow(key, dao.learned(key)?.category, account))
        }
    }

    /** The numbers stay what they were: 5 caps become 5 euros. Only what is counted changes. */
    suspend fun setCurrency(code: String) = database.withTransaction {
        val old = state.first()?.book?.money ?: return@withTransaction
        val new = Money(code, scale = old.scale)
        // A currency with more decimals needs finer steps to store them.
        if (new.one > old.one) {
            dao.multiply(new.one / old.one)
            dao.multiplyBills(new.one / old.one)
            dao.settings().first().filter { it.name.startsWith(Settings.LIMIT) || it.name == Settings.KEEP || it.name == Settings.SPEND || it.name == Settings.INCOME }.forEach { s -> s.value.toLongOrNull()?.let { dao.set(SettingRow(s.name, (it * (new.one / old.one)).toString())) } }
        }
        if (new.one > old.one) {
            val by = new.one / old.one
            setting(Settings.GOALS)?.let { set(Settings.GOALS, app.hishab.core.Goal.write(app.hishab.core.Goal.read(it).map { g -> g.copy(amount = g.amount * by, had = g.had * by) })) }
            setting(Settings.TRIALS)?.let { set(Settings.TRIALS, app.hishab.core.Trial.write(app.hishab.core.Trial.read(it).map { t -> t.copy(amount = t.amount * by) })) }
        }
        dao.set(SettingRow(SCALE, new.scale.toString()))
        dao.set(SettingRow(CURRENCY, code))
    }

    suspend fun setUp(setup: Setup) = database.withTransaction {
        dao.set(SettingRow(CURRENCY, setup.currency))
        val ids = setup.accounts.map { addAccount(it.name, it.type, it.amount) }
        setup.accounts.indexOfFirst { it.main }.takeIf { it >= 0 }?.let { dao.set(SettingRow(MAIN, ids[it].toString())) }
        add(setup.owed.map { (person, amount) -> Entry(Kind.OLD_LOAN, amount, ids.first(), person = person) })
        add(setup.owes.map { (person, amount) -> Entry(Kind.OLD_DEBT, amount, ids.first(), person = person) })
        last = null
    }

    /** Money already in a new account is not income: it was there all along. On a card, [amount] is what is owed on it. */
    suspend fun addAccount(name: String, type: AccountType, amount: Long): Long = database.withTransaction {
        val id = dao.insertAccount(AccountRow(0, name, type))
        add(listOf(Entry(Kind.OPENING, if (type == AccountType.CREDIT) -amount else amount, id)))
        last = null
        id
    }

    /** A wallet that was added as a bank, or a bank that was added as a wallet. What is in it stays the same. */
    suspend fun retype(account: Account, type: AccountType) = dao.updateAccount(AccountRow(account.id, account.name, type))

    suspend fun rename(account: Account, name: String) = dao.updateAccount(AccountRow(account.id, name, account.type))

    /**
     * Takes a place off the list. What is still in it moves [to] another place, or was never there.
     * Its name stays with older entries, unless nothing ever happened in it.
     */
    suspend fun removeAccount(account: Account, to: Long?) = database.withTransaction {
        val left = state.first()?.summary?.accounts?.get(account.id) ?: 0
        val used = dao.entries().first().filter { it.account == account.id || it.toAccount == account.id || it.paidBackAccount == account.id }
        if (used.all { it.kind == Kind.OPENING } && to == null) {
            dao.delete(used.map { it.id })
            dao.deleteAccount(account.id)
        } else {
            if (left != 0L) add(listOf(if (to != null && left > 0) Entry(Kind.TRANSFER, left, account.id, toAccount = to) else if (to != null) Entry(Kind.TRANSFER, -left, to, toAccount = account.id) else Entry(Kind.OPENING, -left, account.id)))
            dao.updateAccount(AccountRow(account.id, account.name, account.type, closed = true))
        }
        if (setting(MAIN) == account.id.toString()) unset(MAIN)
        dao.learned().first().filter { it.account == account.id }.forEach { if (it.category == null) dao.forget(it.word) else dao.learn(it.copy(account = null)) }
        dao.bills().first().filter { it.account == account.id }.forEach { b -> (to ?: state.first()?.book?.accounts?.firstOrNull { it.id != account.id }?.id)?.let { dao.setBill(b.copy(account = it)) } }
        last = null
    }

    /** Puts money away: into savings, with the name of what it is for on it. Somebody without savings gets a place for it. */
    suspend fun aside(parts: List<Pair<String?, Long>>, from: Long?): List<Entry> = database.withTransaction {
        val now = state.first() ?: return@withTransaction emptyList()
        val to = now.book.accounts.find { it.type == AccountType.SAVINGS }?.id ?: addAccount("Savings", AccountType.SAVINGS, 0)
        val place = from ?: now.book.accounts.filter { it.type.spendable && it.type != AccountType.CREDIT }.maxByOrNull { now.summary.accounts[it.id] ?: 0 }?.id ?: now.book.usual
        add(parts.filter { it.second > 0 }.map { (name, amount) -> Entry(Kind.TRANSFER, amount, place, toAccount = to, note = name.orEmpty(), picked = true) })
    }

    /** Something to save for, new, changed or gone ([goal] is null then). The budget keeps at least what they take, as far as that is possible. */
    suspend fun setGoal(goal: app.hishab.core.Goal?, old: String?) = database.withTransaction {
        val now = state.first() ?: return@withTransaction
        val all = now.settings.goals.toMutableList()
        val at = all.indexOfFirst { it.name.equals(old, true) }
        if (at >= 0) all.removeAt(at)
        if (goal != null) all.add(if (at >= 0) at else all.size, goal)
        set(Settings.GOALS, app.hishab.core.Goal.write(all))
        // What was put aside under the old name is still for the same thing.
        if (goal != null && old != null && goal.name != old) dao.put(now.entries.filter { it.kind == Kind.TRANSFER && it.note.equals(old, true) }.map { it.copy(note = goal.name).toRow() })
        if (goal != null) {
            val need = all.sumOf { g -> g.monthly(g.amount - g.saved(now.entries, now.shelves), now.today) ?: 0 }
            val most = if (now.plan.comes != null) minOf(need, now.plan.rest) else need
            if (most > now.plan.save) set(Settings.KEEP, most.toString())
        }
    }

    /** Somewhere to keep other people's money apart from your own. */
    suspend fun addPot(name: String, amount: Long): Long = database.withTransaction {
        val id = dao.insertAccount(AccountRow(0, name, AccountType.HELD))
        if (amount > 0) add(listOf(Entry(Kind.HELD_IN, amount, id)))
        id
    }

    suspend fun removePot(id: Long) = database.withTransaction {
        val moved = dao.entries().first().filter { it.toEntry().heldMoves.isNotEmpty() && (it.toAccount != null || it.paidBackAccount != null) && (it.account == id || it.toAccount == id) }
        // Money that went from here to another place is still there, so that has to stay written down, and the name with it.
        val pot = dao.accounts().first().find { it.id == id }
        if (moved.isNotEmpty() && pot != null) dao.updateAccount(pot.copy(closed = true))
        else { dao.deletePotEntries(id); dao.deletePot(id) }
    }

    /** Everything there is, as text. Settings that only make sense on this phone stay out. */
    /** Called whenever something was written down, changed or taken away, whoever did it. */
    fun afterChange(what: () -> Unit) = database.invalidationTracker.addObserver(object : androidx.room.InvalidationTracker.Observer(arrayOf("entries", "accounts", "learned", "bills")) {
        override fun onInvalidated(tables: Set<String>) = what()
    })

    suspend fun export(): String? = database.withTransaction {
        if (dao.settings().first().none { it.name == CURRENCY }) return@withTransaction null
        Backup.write(
            dao.entries().first(), dao.accounts().first(), dao.learned().first(), dao.bills().first(),
            dao.settings().first().filter { !it.name.startsWith(PHONE_ONLY) },
        )
    }

    /** Replaces everything with a backup. Throws before touching anything when it is not one. */
    suspend fun import(text: String) {
        val all = Backup.read(text)
        database.withTransaction {
            val mine = dao.settings().first().filter { it.name.startsWith(PHONE_ONLY) }
            for (table in listOf("entries", "accounts", "learned", "bills", "settings")) database.openHelper.writableDatabase.execSQL("DELETE FROM $table")
            dao.insert(all.entries)
            dao.insertAccounts(all.accounts)
            dao.insertLearned(all.learned)
            dao.insertBills(all.bills)
            dao.insertSettings(all.settings + mine)
        }
        database.invalidationTracker.refreshVersionsAsync()
    }

    suspend fun setLayout(layout: List<Shown>) = dao.set(SettingRow(LAYOUT, Layout.write(layout)))

    /**
     * What is really in a place. The gap is spending that was forgotten, or money found, unless
     * [quietly]: then the amount was simply wrong, and no month should look worse for it.
     */
    suspend fun count(account: Long, counted: Long, quietly: Boolean = false): List<Entry> {
        val expected = state.first()?.summary?.accounts?.get(account) ?: 0
        val gap = Ledger.correction(account, expected, counted) ?: return emptyList()
        return add(listOf(if (quietly) gap.copy(kind = Kind.OPENING, note = "Balance fixed") else gap))
    }

    companion object {
        const val CURRENCY = "currency"
        const val SCALE = "scale"
        const val LAYOUT = "home3"
        const val SECTIONS = "sections"
        const val WITHOUT = "without"
        const val MAIN = "main"
        const val LOOK = "look2"
        const val NO = "no"

        /** Settings starting with this belong to this phone and are not backed up. */
        const val PHONE_ONLY = "phone."

        @Volatile private var instance: Store? = null

        /** For tests, which bring their own. */
        fun use(store: Store) { instance = store }

        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: Store(
                Room.databaseBuilder(context.applicationContext, HishabDatabase::class.java, "hishab.db").addMigrations(FROM_1_TO_2, FROM_2_TO_3, FROM_3_TO_4).build(),
            ).also { instance = it; it.afterChange { BackupJob.soon(context.applicationContext) } }
        }
    }
}
