package app.hishab

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import app.hishab.core.Category
import app.hishab.core.Currencies
import app.hishab.core.Entry
import app.hishab.core.Kind
import app.hishab.core.Parser
import app.hishab.core.describe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The face of every notification: the three stacks, in the orange of the icon. */
internal fun NotificationCompat.Builder.ours(): NotificationCompat.Builder = setSmallIcon(R.drawable.ic_notification).setColor(0xFFFB8351.toInt())
    // Xiaomi puts the app's own icon there, small and in a ring, unless it is told that this one is meant for it.
    .addExtras(android.os.Bundle().apply { putBoolean("miui.isGrayscaleIcon", true) })

/** The pinned notification you can type an expense into. */
object QuickEntry {
    private const val CHANNEL = "quick_entry"
    private const val NOTIFICATION = 1
    const val TEXT = "text"
    const val IDS = "ids"
    private const val SAID = "said"
    private const val CLOSE = "close"
    const val SAVE = "app.hishab.SAVE"
    const val UNDO = "app.hishab.UNDO"
    const val SHOW = "app.hishab.SHOW"
    const val ONE = "app.hishab.ONE"

    fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun show(context: Context, title: String, text: String, undo: List<Long> = emptyList(), quick: List<Pair<String, Entry>> = emptyList(), say: List<Pair<String, String>> = emptyList()) {
        if (!allowed(context)) return
        val manager = context.getSystemService<NotificationManager>()!!
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Quick entry", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Stays pinned so you can type an expense without opening the app"
                setShowBadge(false)
            },
        )
        manager.notify(NOTIFICATION, build(context, title, text, undo, quick, say))
    }

    private fun build(context: Context, title: String, text: String, undo: List<Long>, quick: List<Pair<String, Entry>>, say: List<Pair<String, String>>): Notification {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val input = RemoteInput.Builder(TEXT).setLabel("coffee 5, got paid 300, lent Sam 20").build()
        val type = NotificationCompat.Action.Builder(
            R.drawable.ic_notification, "Add",
            // Android writes the typed text into this intent, so it has to be mutable.
            broadcast(context, SAVE, if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
        ).addRemoteInput(input).setAllowGeneratedReplies(false).build()

        return NotificationCompat.Builder(context, CHANNEL)
            .ours()
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            // Newer Android lets people swipe pinned notifications away, so put it back.
            .setDeleteIntent(broadcast(context, SHOW, PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            // It belongs to this phone, and means nothing on a watch.
            .setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(type)
            .apply {
                // Android shows three buttons at most.
                say.forEachIndexed { i, (label, said) -> addAction(NotificationCompat.Action.Builder(0, label, broadcast(context, SAVE, PendingIntent.FLAG_IMMUTABLE, 30 + i) { putExtra(SAID, said) }).build()) }
                if (say.isNotEmpty()) return@apply
                quick.take(if (undo.isEmpty()) 2 else 1).forEachIndexed { i, (label, e) ->
                    addAction(NotificationCompat.Action.Builder(0, label, adding(context, e, 10 + i)).build())
                }
                if (undo.isNotEmpty()) {
                    addAction(NotificationCompat.Action.Builder(0, "Undo", undoing(context, undo)).build())
                }
            }
            .build()
    }

    /** Adds this when pressed. Every button needs its own [code], or Android gives them all the same one. */
    fun adding(context: Context, e: Entry, code: Int): PendingIntent = broadcast(context, ONE, PendingIntent.FLAG_IMMUTABLE, code) {
        putExtra("amount", e.amount).putExtra("account", e.account).putExtra("category", e.category?.name).putExtra("note", e.note)
    }

    /** [notification] is the one to take away afterwards, when it is not the pinned one. */
    fun undoing(context: Context, ids: List<Long>, notification: Int = 0): PendingIntent =
        broadcast(context, UNDO, PendingIntent.FLAG_IMMUTABLE, notification) { putExtra(IDS, ids.toLongArray()).putExtra(CLOSE, notification) }

    private fun broadcast(context: Context, action: String, flag: Int, code: Int = 0, extras: Intent.() -> Unit = {}): PendingIntent =
        PendingIntent.getBroadcast(
            context, code, Intent(context, QuickEntryReceiver::class.java).setAction(action).apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or flag,
        )

    /** Nothing is pinned until the app has been set up. */
    suspend fun showIdle(context: Context, store: Store) {
        val state = store.state.first() ?: return
        show(context, spentToday(state), safe(state) ?: "Press Add and type, like “coffee ${Currencies.example(state.book.money.code)}”", quick = quick(state))
    }

    /** One-tap buttons: what is usually bought by now but isn't there yet, then the usual things for this hour. */
    fun quick(state: HomeState): List<Pair<String, Entry>> =
        (state.missed.filter { it.daysAgo == 0 }.map { it.entry } + state.suggestions).distinctBy { Parser.keyOf(it.note) }
            .map { "${it.note.replaceFirstChar { c -> c.uppercase() }} ${state.book.money.plain(it.amount)}" to it }

    /** The same conversation as in the app: it says what was written down, or asks, with the answers as buttons. */
    private suspend fun answer(context: Context, store: Store, reply: Reply) {
        val state = store.state.first()
        val ask = reply.ask
        when {
            ask != null -> show(
                context, ask.question, (if (reply.entries.isNotEmpty()) "Written down. " else "") + (if (ask.options.isEmpty()) "Press Add and type it" else "Pick one, or press Add and type"),
                say = ask.options.sortedBy { it.label.length > 14 }.take(2).map { it.label to it.say },
            )
            reply.tone == Reply.Tone.DONE && state != null -> added(context, store, reply.entries)
            reply.tone == Reply.Tone.LOST -> show(context, "Nothing written down", "“${reply.said}”. ${reply.line.orEmpty()}")
            else -> show(context, reply.line.orEmpty(), reply.said)
        }
    }

    private suspend fun added(context: Context, store: Store, entries: List<Entry>) {
        val state = store.state.first() ?: return
        // What was written down comes first: that is what somebody wants to see at a glance.
        val one = entries.singleOrNull(); val hidden = state.settings.hidden
        // Whoever hides their money doesn't want sums on the lock screen either.
        fun said(e: Entry) = if (hidden) e.title(state.book) else "${e.title(state.book)}, ${e.sum(state).first}"
        val title = if (one != null) said(one) else "${entries.size} things written down"
        val text = if (one == null) entries.joinToString("\n") { said(it) } else one.how(state).replace(" · ", ", ") + if (hidden) "" else ". ${spentToday(state)}"
        show(context, title, text, entries.map { it.id }, quick(state))
    }

    /** Whoever hides their money doesn't want it on the lock screen either. */
    private fun spentToday(state: HomeState) = if (state.settings.hidden) "Write something down" else "${state.book.money.format(state.summary.todaySpending)} spent today"

    /** What is left to spend, once there is a week to go by. Before that the hint is more useful. */
    private fun safe(state: HomeState): String? = state.ahead.takeIf { !state.settings.hidden && it.everyday > 0 && state.safe > 0 }?.let { "About ${state.book.money.format(state.safe)} a day is safe until ${if (it.payday != null) "payday" else "the month ends"}" }

    /** Does what a notification button asked for. */
    suspend fun handle(context: Context, store: Store, intent: Intent) {
        when (intent.action) {
            SAVE -> {
                val text = intent.getStringExtra(SAID) ?: RemoteInput.getResultsFromIntent(intent)?.getCharSequence(TEXT)?.toString().orEmpty()
                val reply = store.chat.say(text)
                if (reply == null) showIdle(context, store) else answer(context, store, reply)
            }
            ONE -> {
                val category = intent.getStringExtra("category")?.let(Category::valueOf)
                val entry = Entry(Kind.EXPENSE, intent.getLongExtra("amount", 0), intent.getLongExtra("account", 0), category = category, note = intent.getStringExtra("note").orEmpty())
                if (entry.amount > 0) added(context, store, store.add(listOf(entry)))
            }
            UNDO -> {
                store.undo(intent.getLongArrayExtra(IDS)?.toList().orEmpty())
                intent.getIntExtra(CLOSE, 0).let { if (it != 0) context.getSystemService<NotificationManager>()!!.cancel(it) }
                showIdle(context, store)
            }
            else -> showIdle(context, store)
        }
        HomeWidget.refresh(context, store)
    }
}

class QuickEntryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                QuickEntry.handle(context, Store.get(context), intent)
            } finally {
                pending.finish()
            }
        }
    }
}
