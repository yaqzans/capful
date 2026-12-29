package app.hishab

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Every
import app.hishab.core.Kind
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

/** Turns everything into one readable file and back. */
object Backup {
    class Contents(val entries: List<EntryRow>, val accounts: List<AccountRow>, val learned: List<LearnedRow>, val bills: List<BillRow>, val settings: List<SettingRow>)

    private const val VERSION = 2
    private const val KEPT = 7

    /** Photos and films stay out of the list. Some places call a backup plain text, or nothing in particular. */
    val KINDS = arrayOf("application/json", "application/octet-stream", "text/plain")

    private fun <T> List<T>.json(fields: (T) -> Map<String, Any?>) = JSONArray().also { all -> forEach { all.put(JSONObject(fields(it).filterValues { v -> v != null })) } }

    fun write(entries: List<EntryRow>, accounts: List<AccountRow>, learned: List<LearnedRow>, bills: List<BillRow>, settings: List<SettingRow>): String =
        JSONObject()
            .put("app", "hishab").put("version", VERSION)
            .put("settings", settings.json { mapOf("name" to it.name, "value" to it.value) })
            .put("accounts", accounts.json { mapOf("id" to it.id, "name" to it.name, "type" to it.type.name, "closed" to it.closed.takeIf { c -> c }) })
            .put("entries", entries.json {
                mapOf(
                    "id" to it.id, "at" to it.at, "kind" to it.kind.name, "amount" to it.amount, "account" to it.account, "toAccount" to it.toAccount, "fee" to it.fee,
                    "paidBack" to it.paidBack, "paidBackAccount" to it.paidBackAccount, "category" to it.category?.name, "person" to it.person, "note" to it.note, "picked" to it.picked.takeIf { p -> p },
                )
            })
            .put("learned", learned.json { mapOf("word" to it.word, "category" to it.category?.name, "account" to it.account) })
            .put("bills", bills.json {
                mapOf("id" to it.id, "name" to it.name, "amount" to it.amount, "account" to it.account, "category" to it.category?.name, "every" to it.every.name, "next" to it.next, "day" to it.day)
            })
            .toString(1)

    fun read(text: String): Contents {
        val all = JSONObject(text)
        require(all.optString("app") == "hishab") { "Not a Capful backup" }
        require(all.getInt("version") <= VERSION) { "Made by a newer version of the app" }
        fun <T> list(name: String, row: (JSONObject) -> T): List<T> = all.getJSONArray(name).let { a -> List(a.length()) { row(a.getJSONObject(it)) } }
        fun JSONObject.long(name: String) = if (has(name)) getLong(name) else null
        fun JSONObject.text(name: String) = if (has(name)) getString(name) else null
        fun JSONObject.category() = text("category")?.let(Category::valueOf)
        val contents = Contents(
            list("entries") {
                EntryRow(
                    it.getLong("id"), it.getLong("at"), Kind.valueOf(it.getString("kind")), it.getLong("amount"), it.getLong("account"), it.long("toAccount"), it.getLong("fee"),
                    it.getLong("paidBack"), it.long("paidBackAccount"), it.category(), it.text("person"), it.getString("note"), it.optBoolean("picked"),
                )
            },
            list("accounts") { AccountRow(it.getLong("id"), it.getString("name"), AccountType.valueOf(it.getString("type")), it.optBoolean("closed")) },
            list("learned") { LearnedRow(it.getString("word"), it.category(), it.long("account")) },
            list("bills") { BillRow(it.getLong("id"), it.getString("name"), it.getLong("amount"), it.getLong("account"), it.category(), Every.valueOf(it.getString("every")), it.getLong("next"), it.getInt("day")) },
            list("settings") { SettingRow(it.getString("name"), it.getString("value")) },
        )
        require(contents.accounts.isNotEmpty() && contents.settings.any { it.name == Store.CURRENCY }) { "The backup is empty" }
        return contents
    }

    /** For a spreadsheet. */
    fun table(state: HomeState): String {
        fun cell(text: String) = if (text.any { it in ",\"\n" } || text.firstOrNull() in listOf('=', '+', '@')) "\"" + text.replace("\"", "\"\"") + "\"" else text
        fun number(minor: Long) = state.book.money.run { java.math.BigDecimal(minor).movePointLeft(scale).setScale(digits, java.math.RoundingMode.HALF_UP).toPlainString() }
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val rows = state.entries.sortedBy { it.at }.map { e ->
            listOf(
                Instant.ofEpochMilli(e.at).atZone(state.zone).format(time), e.kind.name.lowercase().replace('_', ' '), number(e.amount), number(e.spending), state.book.name(state.book.ends(e)?.first ?: e.account),
                state.book.ends(e)?.second?.let(state.book::name).orEmpty(), e.category?.label.orEmpty(), e.person.orEmpty(), e.note,
            )
        }
        return (listOf(listOf("Date", "What happened", "Amount", "Counts as spent", "Place", "Moved to", "Kind", "Person", "Note")) + rows).joinToString("\r\n") { it.joinToString(",", transform = ::cell) }
    }

    private fun folder(context: Context) = File(context.filesDir, "backups").apply { mkdirs() }

    /** Copies kept on the phone itself, newest first. They help after a mistake, not after losing the phone. */
    fun copies(context: Context): List<File> = folder(context).listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.name }

    /** Remembers the file the owner picked, for the days to come. */
    fun remember(context: Context, uri: Uri) = context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)

    fun put(context: Context, uri: Uri, text: String) {
        // Shortens the file first, or the end of a longer older backup would stay behind.
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
    }

    /** Writes the backup, reads it again, and only then says it is safe: a file that got cut off halfway is no backup. */
    private fun putAndCheck(context: Context, uri: Uri, text: String) {
        repeat(2) { put(context, uri, text); if (runCatching { get(context, uri) == text }.getOrDefault(false)) return }
        error("What arrived is not what was sent")
    }

    fun get(context: Context, uri: Uri): String = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }

    /** Puts a copy aside on the phone. One a day is enough, except for the one made just before a restore. */
    fun keep(context: Context, text: String, name: String = "before-restore") {
        // Under another name first: if the phone dies halfway, the copy from before is still whole.
        val half = File(folder(context), "$name.half").apply { writeText(text) }
        if (!half.renameTo(File(folder(context), "$name.json"))) { File(folder(context), "$name.json").writeText(text); half.delete() }
    }

    /** Saves a copy on the phone, and one in the file the owner picked. Returns false when that last one failed. */
    suspend fun run(context: Context, store: Store, now: Long = System.currentTimeMillis()): Boolean {
        val text = store.export() ?: return true
        val day = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        keep(context, text, day.toString())
        copies(context).filter { it.name.first().isDigit() }.drop(KEPT).forEach { it.delete() }
        val to = store.setting(Settings.BACKUP_TO)?.ifEmpty { null } ?: return true
        return try {
            putAndCheck(context, Uri.parse(to), text)
            store.set(Settings.BACKED_UP, now.toString())
            store.set(Settings.FAILING_SINCE, "")
            true
        } catch (e: Exception) {
            // No connection, or the file was moved. The home screen speaks up only when this lasts for days.
            if (store.setting(Settings.FAILING_SINCE).isNullOrEmpty()) store.set(Settings.FAILING_SINCE, now.toString())
            false
        }
    }
}
