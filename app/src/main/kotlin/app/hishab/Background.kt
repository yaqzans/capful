package app.hishab

import app.hishab.core.Kind
import android.util.SizeF
import android.graphics.Path
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.Bitmap
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Telephony
import android.service.quicksettings.TileService
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import app.hishab.core.Bill
import app.hishab.core.Every
import app.hishab.core.describe
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Short messages that are not the pinned one. There are only a few kinds, and each is said once. */
object Reminders {
    private const val CHANNEL = "reminders"

    fun open(context: Context, action: String = Intent.ACTION_MAIN): PendingIntent =
        PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun show(context: Context, id: Int, title: String, text: String, undo: List<Long> = emptyList(), action: String = Intent.ACTION_MAIN, /** Buttons, each with what it does. */ answers: List<Pair<String, PendingIntent>> = emptyList()) {
        if (!QuickEntry.allowed(context)) return
        val manager = context.getSystemService<NotificationManager>()!!
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Bills, debts and weekly summary", NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.notify(
            id,
            NotificationCompat.Builder(context, CHANNEL).ours()
                .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open(context, action)).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                // Each for itself: some phones fold two into one and hide the buttons.
                .setOnlyAlertOnce(true).setGroup("capful.$id")
                .apply { answers.forEach { (label, does) -> addAction(0, label, does) } }
                .apply { if (undo.isNotEmpty()) addAction(0, "Undo", QuickEntry.undoing(context, undo, id)) }
                .build(),
        )
    }

    /** As soon as pay is in, wherever it was written down, and once for each. In the app itself there is a card for it. */
    suspend fun payday(context: Context, store: Store, now: Long = System.currentTimeMillis()) {
        val state = store.state.first() ?: return
        val pay = state.payday ?: return
        if (Instant.ofEpochMilli(now).atZone(state.zone).hour !in 8..21) return
        val told = store.setting(Settings.TOLD).orEmpty().split("|").filter { it.isNotEmpty() }
        if ("pay ${pay.id}" in told) return
        store.set(Settings.TOLD, (told + "pay ${pay.id}").takeLast(60).joinToString("|"))
        val sum = if (state.settings.quiet) "something" else state.book.money.format(state.toPutAside(pay.amount).sumOf { it.second })
        show(context, PAY, "Payday", "Put $sum aside before it gets spent?", answers = listOf("Put it aside" to QuickEntry.answering(context, QuickEntry.ASIDE, "${pay.id}", PAY), "Not this time" to QuickEntry.answering(context, QuickEntry.SKIP, "${pay.id}", PAY)))
    }
    private const val PAY = 3001

    /** "Netflix 15 tomorrow", for bills that are due today or tomorrow. */
    fun coming(bills: List<Bill>, today: LocalDate): List<Bill> = bills.filter { it.every != Every.WEEK && ChronoUnit.DAYS.between(today, it.next) in 0..1 }

    /** This week next to the one before, in one line. Null when there is nothing to tell. */
    fun week(state: HomeState): String? {
        val money = state.book.money
        // The seven days up to the day of the report.
        val monday = state.today.minusDays(6)
        fun during(from: LocalDate) = state.entries.filter { Instant.ofEpochMilli(it.at).atZone(state.zone).toLocalDate().let { d -> d >= from && d < from.plusWeeks(1) } }
        val now = during(monday)
        val spent = now.sumOf { it.spending }
        val before = during(monday.minusWeeks(1)).sumOf { it.spending }
        if (spent == 0L) return null
        val most = now.filter { it.spending > 0 && it.category != null }.groupBy { it.category }.maxByOrNull { (_, all) -> all.sumOf { it.spending } }?.key
        return listOfNotNull(
            when {
                before == 0L -> null
                spent > before -> "${money.format(spent - before)} more than last week."
                spent < before -> "${money.format(before - spent)} less than last week."
                else -> "The same as last week."
            },
            most?.let { "Most went on ${it.label.lowercase()}." },
        ).joinToString(" ").ifEmpty { "That's the first week written down." }
    }
}

/** The backup in Google Drive: a few minutes after the last change, as soon as there is a connection, with the app open or closed. */
class BackupJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch {
            // Without a connection or with a grumpy server, Android tries again later by itself.
            val again = runCatching { run(this@BackupJob, Store.get(this@BackupJob)) }.getOrDefault(false).not()
            jobFinished(params, again)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val ID = 2

        /** Starts counting again with every change, so that ten in a row are one backup. */
        fun soon(context: Context, minutes: Long = 3) {
            runCatching {
                context.getSystemService<JobScheduler>()!!.schedule(
                    JobInfo.Builder(ID, ComponentName(context, BackupJob::class.java)).setMinimumLatency(minutes * 60_000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setBackoffCriteria(10L * 60 * 1000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).setPersisted(true).build(),
                )
            }
        }

        /**
         * On leaving the app and on opening it. Some phones throw away what was planned when the app is swiped away, so
         * whatever isn't in Drive yet goes right now instead of in three minutes.
         */
        fun now(context: Context) {
            val app = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch { runCatching { if (Safe.unsaved(Store.get(app))) soon(app, 0) } }
        }

        fun cancel(context: Context) { runCatching { context.getSystemService<JobScheduler>()!!.cancel(ID) } }

        /** True when there is nothing to try again. */
        suspend fun run(context: Context, store: Store, now: Long = System.currentTimeMillis()): Boolean {
            if (store.setting(Settings.DRIVE_ACCOUNT).isNullOrEmpty()) return true
            return try {
                Safe.with(context, store) { it.run() }
                store.unset(Settings.DRIVE_ASKS)
                true
            } catch (_: AskGoogle) {
                store.set(Settings.DRIVE_ASKS, "yes")
                true
            } catch (_: Exception) {
                if (store.setting(Settings.FAILING_SINCE).isNullOrEmpty()) store.set(Settings.FAILING_SINCE, now.toString())
                false
            }
        }
    }
}

/** The phone's own backup, which needs nobody's help. It only leaves a note of when it last came by. */
class PhoneBackup : android.app.backup.BackupAgent() {
    override fun onBackup(old: android.os.ParcelFileDescriptor?, data: android.app.backup.BackupDataOutput?, new: android.os.ParcelFileDescriptor?) = Unit
    override fun onRestore(data: android.app.backup.BackupDataInput?, version: Int, new: android.os.ParcelFileDescriptor?) = Unit

    override fun onFullBackup(data: android.app.backup.FullBackupDataOutput) {
        super.onFullBackup(data)
        runCatching { note(this).writeText(System.currentTimeMillis().toString()) }
    }

    companion object {
        private fun note(context: Context) = java.io.File(context.noBackupFilesDir, "phone-backup")
        fun last(context: Context): Long? = runCatching { note(context).readText().toLong() }.getOrNull()
    }
}

/** Runs a few times a day, whenever it suits the phone: bills, backup, and the Sunday summary. */
class DailyJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch {
            try {
                run(this@DailyJob, Store.get(this@DailyJob))
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val ID = 1

        fun schedule(context: Context) {
            val jobs = context.getSystemService<JobScheduler>()!!
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(JobInfo.Builder(ID, ComponentName(context, DailyJob::class.java)).setPeriodic(6L * 60 * 60 * 1000).setPersisted(true).build())
        }

        suspend fun run(context: Context, store: Store, now: Long = System.currentTimeMillis()) {
            val paid = store.settleBills()
            val state = store.state.first() ?: return
            val money = state.book.money
            val hour = Instant.ofEpochMilli(now).atZone(state.zone).hour
            val told = store.setting(Settings.TOLD).orEmpty().split("|").filter { it.isNotEmpty() }.toMutableList()
            fun once(what: String): Boolean = (what !in told).also { if (it) told += what }

            paid.filter { state.today == Instant.ofEpochMilli(it.at).atZone(state.zone).toLocalDate() }.forEach { e ->
                Reminders.show(context, 100 + (e.id % 1000).toInt(), "${e.note} ${money.format(e.amount)}", "Written down as paid from ${state.book.name(e.account)}.", listOf(e.id))
            }
            if (hour in 8..21) {
                Reminders.coming(state.bills, state.today).filter { once("bill ${it.id} ${it.next}") }.forEach { b ->
                    val day = if (b.next == state.today) "today" else "tomorrow"
                    val short = b.amount - (state.summary.accounts[b.account] ?: 0)
                    val place = state.book.name(b.account)
                    Reminders.show(context, 2000 + (b.id % 1000).toInt(), "${b.name} ${money.format(b.amount)} $day", if (short > 0) "$place is ${money.format(short)} short." else "It comes from $place.")
                }
            }
            if (hour in 9..20) {
                // In time to stop it.
                state.settings.trials.filter { it.ends in state.today..state.today.plusDays(1) && once("free ${it.name.lowercase()} ${it.ends}") }.forEach { t ->
                    val id = 5000 + (t.name.lowercase().hashCode() and 0xFFF)
                    // Without a price it can only become a bill in the app, where that is asked.
                    val keep = if (t.amount > 0) QuickEntry.answering(context, QuickEntry.KEPT, t.name, id) else Reminders.open(context)
                    Reminders.show(context, id, "${t.name} is free until ${if (t.ends == state.today) "today" else "tomorrow"}", "Stop it in time if you don't want to pay${if (t.amount > 0 && !state.settings.quiet) " ${money.format(t.amount)}" else ""}.", answers = listOf("I stopped it" to QuickEntry.answering(context, QuickEntry.STOPPED, t.name, id), "I'll keep it" to keep))
                }
                // Said once, on the day that was picked for it.
                (state.summary.owed.map { it to true } + state.summary.owes.map { it to false }).forEach { (who, theirs) ->
                    val (name, amount) = who
                    val day = state.settings.due(name) ?: return@forEach
                    if (day <= state.today && once("due ${name.lowercase()} $day"))
                        Reminders.show(context, 4000 + (name.lowercase().hashCode() and 0xFFF), if (theirs) "$name said they'd pay you back today" else "Pay $name back today", money.format(amount))
                }
            }
            if (state.settings.weekly && state.today.dayOfWeek == state.settings.reportDay && hour >= 17 && once("week ${state.today}")) {
                Reminders.week(state)?.let { text ->
                    val monday = state.today.minusDays(6)
                    val spent = state.entries.filter { Instant.ofEpochMilli(it.at).atZone(state.zone).toLocalDate() >= monday }.sumOf { it.spending }
                    Reminders.show(context, 3000, "${money.format(spent)} spent this week", text, action = MainActivity.WEEK)
                }
            }
            store.set(Settings.TOLD, told.takeLast(60).joinToString("|"))
            Reminders.payday(context, store, now)
            val last = state.settings.backedUp ?: 0
            if (now - last > 20L * 60 * 60 * 1000 || state.settings.backupTo == null) Backup.run(context, store, now)
            // At least once a day, also when nothing was written down.
            if (state.settings.driveAccount != null && now - last > 20L * 60 * 60 * 1000) BackupJob.soon(context, 0)
            QuickEntry.showIdle(context, store)
            HomeWidget.refresh(context, store)
        }
    }
}

/** A button in the panel you pull down from the top of the phone. */
class AddTile : TileService() {
    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val open = Intent(this, MainActivity::class.java).setAction(MainActivity.ADD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(Reminders.open(this, MainActivity.ADD)) else startActivityAndCollapse(open)
    }
}

/** What you have, a plus, and the things you usually buy at this hour. */
class HomeWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refresh(context, Store.get(context))
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val places = listOf(R.id.one, R.id.two, R.id.three)

        suspend fun refresh(context: Context, store: Store) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val widgets = manager.getAppWidgetIds(ComponentName(context, HomeWidget::class.java))
            if (widgets.isEmpty()) return
            manager.updateAppWidget(widgets, views(context, store.state.first()))
        }

        /** As much as fits: only the button, then what you have, then what you often buy, then the line of the month. */
        fun views(context: Context, state: HomeState?): RemoteViews {
            if (Build.VERSION.SDK_INT < 31) return sized(context, state, chips = true, line = false)
            val small = RemoteViews(context.packageName, R.layout.widget_small).apply { setOnClickPendingIntent(R.id.add, Reminders.open(context, MainActivity.ADD)) }
            return RemoteViews(mapOf(
                SizeF(48f, 48f) to small, SizeF(170f, 56f) to sized(context, state, chips = false, line = false),
                SizeF(170f, 108f) to sized(context, state, chips = true, line = false), SizeF(170f, 184f) to sized(context, state, chips = true, line = true),
            ))
        }

        /** What was there at the end of each of the last thirty days. */
        private fun drawLine(context: Context, values: List<Long>): Bitmap {
            val (w, h) = 720 to 200; val pad = 12f
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
            val low = values.min(); val span = (values.max() - low).coerceAtLeast(1).toFloat()
            fun x(i: Int) = pad + (w - 2 * pad) * i / (values.size - 1)
            fun y(i: Int) = h - pad - (h - 2 * pad) * (values[i] - low) / span
            val path = Path().apply { moveTo(x(0), y(0)); for (i in 1 until values.size) { lineTo(x(i), y(i - 1)); lineTo(x(i), y(i)) } }
            val ink = context.getColor(R.color.widget_ink)
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; style = Paint.Style.STROKE; strokeWidth = 5f; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND })
            c.drawCircle(x(values.lastIndex), y(values.lastIndex), 11f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.widget_touch) })
            return b
        }

        internal fun sized(context: Context, state: HomeState?, chips: Boolean, line: Boolean): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget)
            val days = state?.summary?.history.orEmpty()
            val drawn = line && days.size > 2 && !state!!.settings.quiet
            v.setViewVisibility(R.id.line, if (drawn) View.VISIBLE else View.GONE)
            if (drawn) v.setImageViewBitmap(R.id.line, drawLine(context, days))
            v.setOnClickPendingIntent(R.id.widget, Reminders.open(context))
            v.setOnClickPendingIntent(R.id.add, Reminders.open(context, MainActivity.ADD))
            val money = state?.book?.money
            v.setTextViewText(R.id.total, if (state == null || money == null) "Tap to start" else if (state.settings.quiet) "•••" else money.format(state.summary.total))
            v.setTextViewText(R.id.today, if (state == null || money == null) "" else "${money.format(state.summary.todaySpending)} spent today")
            val quick = if (chips) state?.let(QuickEntry::quick).orEmpty() else emptyList()
            places.forEachIndexed { i, id ->
                val one = quick.getOrNull(i)
                v.setViewVisibility(id, if (one == null) View.GONE else View.VISIBLE)
                if (one != null) {
                    v.setTextViewText(id, one.first)
                    v.setOnClickPendingIntent(id, QuickEntry.adding(context, one.second, 20 + i))
                }
            }
            v.setViewVisibility(R.id.chips, if (quick.isEmpty()) View.GONE else View.VISIBLE)
            return v
        }
    }
}

/** Payment messages, only when the owner turned this on. Nothing leaves the phone, and nothing else is looked at. */
class MessageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent).orEmpty()
        val sender = parts.firstOrNull()?.displayOriginatingAddress.orEmpty()
        val text = parts.joinToString("") { it.displayMessageBody.orEmpty() }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                take(context, Store.get(context), sender, text)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** Banks and wallets write under a name or a short number. Friends have long ones, and are none of our business. */
        fun fromBusiness(sender: String) = sender.any { it.isLetter() } || sender.count { it.isDigit() } <= 6

        suspend fun take(context: Context, store: Store, sender: String, text: String) {
            val state = store.state.first() ?: return
            if (!state.settings.messages || !fromBusiness(sender)) return
            write(context, store, sender, text)
        }

        /** Writes it down and says so. When it was the same payment as one that is there, it says that too, unless nothing else is possible. */
        suspend fun write(context: Context, store: Store, sender: String, text: String, source: String = "sms:${sender.trim().lowercase()}") {
            val state = store.state.first() ?: return
            val h = store.hear(text, sender, source) ?: return
            val id = 4000 + (h.entry.id % 1000).toInt()
            val e = h.entry
            if (h.added && e.kind == Kind.INCOME) {
                // Somebody sent it. Only the owner knows whose it is, and that is one touch here.
                fun button(label: String, who: String, n: Int) = label to QuickEntry.answering(context, QuickEntry.WHOSE, "${e.id}\t$who", id, id * 10 + n)
                val back = state.summary.owed.firstOrNull { it.first != app.hishab.core.Parser.FRIENDS }?.first
                val buttons = listOfNotNull(button("Mine", "mine", 1), state.book.pots.firstOrNull()?.let { button(it.name, "pot ${it.id}", 2) },
                    if (Regex("\\bcash ?in\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) button("My own cash", "cash", 3) else back?.let { button("$it paid back", "back $it", 3) })
                Reminders.show(context, id, if (state.settings.quiet) "Money came in" else "${state.book.money.format(e.amount)} came into ${state.book.name(e.account)}", "Whose is it?", answers = buttons)
            } else if (h.added) Reminders.show(context, id, "Added from a message", h.entry.describe(state.book), listOf(h.entry.id))
            else if (!h.certain) Reminders.show(context, id, "Counted once", "${h.entry.describe(state.book)}. You were told about it twice.", answers = listOf("It was two" to QuickEntry.answering(context, QuickEntry.TWO, app.hishab.core.Twice.pack(h.was) + " " + app.hishab.core.Twice.pack(h.new), id)))
            else return
            Reminders.payday(context, store)
            QuickEntry.showIdle(context, store)
            HomeWidget.refresh(context, store)
        }
    }
}
