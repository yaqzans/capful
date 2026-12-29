package app.hishab

import app.hishab.core.Layout
import app.hishab.core.Shown

/** What the owner chose. Everything has a default, so an empty map is fine. */
class Settings(private val values: Map<String, String> = emptyMap()) {
    val layout: List<Shown> = Layout.read(values[Store.LAYOUT])
    val look: Look = Look.entries.find { it.name == values[Store.LOOK] } ?: Look.AUTO

    val sizing: Sizing = Sizing.entries.find { it.name == values[SIZE] } ?: Sizing.NORMAL

    /** One for the day and one for the evening. */
    val day: Theme = Theme.entries.find { it.name == values[DAY] && !it.night } ?: Theme.SADDLE
    val evening: Theme = Theme.entries.find { it.name == values[EVENING] && it.night } ?: Theme.HEARTH_NIGHT
    fun theme(hour: Int): Theme = if (look.night(hour)) evening else day

    /** Reminders and guesses that were turned down. */
    val no: Set<String> = values[Store.NO].orEmpty().split("|").filter { it.isNotEmpty() }.toSet()
    val hidden: Boolean = values[HIDDEN] == "yes"
    /** How it is locked, and what is left of the password if it has one of its own. */
    val lock: String? = values[LOCK]?.takeIf { it == Lock.PHONE || it == Lock.OWN && !values[LOCK_KEY].isNullOrEmpty() }
    val lockKey: String? = values[LOCK_KEY]?.ifEmpty { null }
    /** How many numbers the PIN has. Null for a password with letters in it. */
    val lockDigits: Int? = values[LOCK_DIGITS]?.toIntOrNull()
    /** Outside the app nothing says how much, when it is hidden or locked. */
    val quiet: Boolean get() = hidden || lock != null
    /** The day the week starts on: the usual one where the phone lives, until another is picked. And the day the report comes. */
    val weekStart: java.time.DayOfWeek = java.time.DayOfWeek.entries.find { it.name == values[WEEK_START] } ?: java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek
    val reportDay: java.time.DayOfWeek = java.time.DayOfWeek.entries.find { it.name == values[REPORT_DAY] } ?: java.time.DayOfWeek.SUNDAY
    val weekly: Boolean = values[WEEKLY] != "no"
    /** People that were added by hand, before any money went back and forth. */
    val added: List<String> = values[PEOPLE].orEmpty().lines().filter { it.isNotBlank() }

    /** The suggestions above the text box were put away with the arrow. */
    val offersDown: Boolean = values[OFFERS] == "down"
    val sound: Boolean = values[SOUND] != "no"
    val messages: Boolean = values[MESSAGES] == "yes"
    val notes: Boolean = values[NOTES] == "yes"

    /** The day someone said they would pay back, or the owner has to. */
    fun due(person: String): java.time.LocalDate? = values[dueKey(person)]?.toLongOrNull()?.let(java.time.LocalDate::ofEpochDay)

    /** Who is always meant by a name that more than one person could have. */
    fun always(name: String): String? = values[alwaysKey(name)]?.ifEmpty { null }

    /** The most someone wants to spend on one kind in a month, if they set that. */
    fun limit(kind: app.hishab.core.Category): Long? = values[limitKey(kind)]?.toLongOrNull()?.takeIf { it > 0 }

    /** The budget: how much to keep each month, and what comes in when they said so. */
    val keep: Long? = values[KEEP]?.toLongOrNull()
    /** The most to spend each month, when they would rather say that. Both can be there. */
    val spend: Long? = values[SPEND]?.toLongOrNull()
    val choice: app.hishab.core.Plan.Choice? = if (keep == null && spend == null) null else app.hishab.core.Plan.Choice(keep, spend)
    /** What is being saved for, and what is free until a day. */
    val goals: List<app.hishab.core.Goal> = app.hishab.core.Goal.read(values[GOALS])
    val trials: List<app.hishab.core.Trial> = app.hishab.core.Trial.read(values[TRIALS]).sortedBy { it.ends }
    /** What they asked to remember. */
    val memos: List<app.hishab.core.Memo> by lazy { app.hishab.core.Memo.read(values[MEMOS]) }
    /** When they get paid, once they said it. */
    val paid: app.hishab.core.Payday? = app.hishab.core.Payday.read(values[PAID])
    val income: Long? = values[INCOME]?.toLongOrNull()?.takeIf { it > 0 }

    /** The file backups go to, the last time that worked, and since when it has not. */
    val backupTo: String? = values[BACKUP_TO]?.ifEmpty { null }

    /** The Google account the backup goes to, whether Google wants to see its owner again, and what another phone left there. */
    val driveAccount: String? = values[DRIVE_ACCOUNT]?.ifEmpty { null }
    val driveAsks: Boolean = values[DRIVE_ASKS] == "yes"
    val driveOther: Triple<Long, Int, String>? = values[DRIVE_OTHER]?.split("|")?.takeIf { it.size >= 3 }?.let { Triple(it[0].toLongOrNull() ?: 0, it[1].toIntOrNull() ?: 0, it[2]) }
    val backedUp: Long? = values[BACKED_UP]?.toLongOrNull()
    val failingSince: Long? = values[FAILING_SINCE]?.toLongOrNull()

    companion object {
        /** One on each line: how it is written down, and the words that were given for it. */
        fun sections(text: String?): List<app.hishab.core.OwnSection> = text.orEmpty().lines().filter { it.startsWith("+") }.map { l -> app.hishab.core.OwnSection(app.hishab.core.Category.valueOf(l.substringBefore('\t')), l.substringAfter('\t', "").split(",").filter { it.isNotBlank() }) }
        fun write(all: List<app.hishab.core.OwnSection>) = all.joinToString("\n") { "${it.kind.name}\t${it.words.joinToString(",") { w -> w.replace(Regex("[,\t\n]"), " ").trim() }}" }
        fun without(text: String?) = text.orEmpty().split("|").filter { it.isNotEmpty() }.map(app.hishab.core.Category::valueOf).toSet()

        fun dueKey(person: String) = "due." + person.trim().lowercase()
        fun alwaysKey(name: String) = "always." + name.trim().lowercase()
        fun limitKey(kind: app.hishab.core.Category) = LIMIT + kind.name
        const val LIMIT = "limit."
        const val KEEP = "budget.keep"
        const val SPEND = "budget.spend"
        const val INCOME = "budget.income"
        const val PAID = "payday"
        const val MEMOS = "memos"
        const val GOALS = "goals"
        const val TRIALS = "trials"
        const val DAY = "theme.day"
        const val EVENING = "theme.evening"
        const val HIDDEN = Store.PHONE_ONLY + "hidden"
        const val SIZE = Store.PHONE_ONLY + "size"
        const val LOCK = Store.PHONE_ONLY + "lock"
        const val LOCK_KEY = Store.PHONE_ONLY + "lockKey"
        const val LOCK_DIGITS = Store.PHONE_ONLY + "lockDigits"
        const val OFFERS = Store.PHONE_ONLY + "offers"
        const val SOUND = Store.PHONE_ONLY + "sound"
        const val PEOPLE = "people"
        const val WEEK_START = "week.start"
        const val REPORT_DAY = "week.report"
        const val WEEKLY = "weekly"
        const val MESSAGES = Store.PHONE_ONLY + "messages"
        const val NOTES = Store.PHONE_ONLY + "notes"

        /** Which payments were told about, and by whom. Never the words of a message. */
        const val SEEN = Store.PHONE_ONLY + "seen"
        const val BACKUP_TO = Store.PHONE_ONLY + "backup"
        const val DRIVE_ACCOUNT = Store.PHONE_ONLY + "drive"
        const val DRIVE_ASKS = Store.PHONE_ONLY + "driveAsks"
        const val DRIVE_OTHER = Store.PHONE_ONLY + "driveOther"
        const val DRIVE_SEEN = Store.PHONE_ONLY + "driveSeen"
        const val DRIVE_SUM = Store.PHONE_ONLY + "driveSum"
        const val BACKED_UP = Store.PHONE_ONLY + "backedUp"
        const val FAILING_SINCE = Store.PHONE_ONLY + "failingSince"

        /** The last bill or week a reminder was shown for, so nothing is said twice. */
        const val TOLD = Store.PHONE_ONLY + "told"
    }
}
