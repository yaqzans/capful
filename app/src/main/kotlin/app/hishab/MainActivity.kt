package app.hishab

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.icu.util.TimeZone
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telephony.TelephonyManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.core.content.getSystemService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Ahead
import app.hishab.core.Ask
import app.hishab.core.Bill
import app.hishab.core.Bills
import app.hishab.core.Book
import app.hishab.core.Every
import app.hishab.core.Habits
import app.hishab.core.MessageReader
import app.hishab.core.Currencies
import app.hishab.core.Entry
import app.hishab.core.Kind
import app.hishab.core.Learned
import app.hishab.core.Ledger
import app.hishab.core.Insight
import app.hishab.core.Insights
import app.hishab.core.MonthView
import app.hishab.core.Months
import app.hishab.core.Payer
import app.hishab.core.Parser
import app.hishab.core.Shown
import app.hishab.core.Summary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeState(
    val book: Book,
    val entries: List<Entry>,
    val learned: Map<String, Learned>,
    val summary: Summary,
    val suggestions: List<Entry>,
    val today: LocalDate,
    val zone: ZoneId,
    val settings: Settings = Settings(),
    val bills: List<Bill> = emptyList(),
    /** Names to offer as buttons, the ones paid most often first. */
    val people: List<String> = emptyList(),
    /** Usual things that were not written down. */
    val missed: List<Habits.Missed> = emptyList(),
    /** Something that looks like a monthly bill but is not on the list. */
    val spotted: Bill? = null,
    val now: Long = 0,
) {
    /** Everybody there ever was something with, whoever it was last with first. [people] is only a few of them, to offer. */
    val everybody: List<String> by lazy { (entries.sortedByDescending { it.at }.mapNotNull { it.person } + (summary.owed + summary.owes).map { it.first } + settings.added).filter { it != Parser.FRIENDS }.distinctBy { it.lowercase() } }

    val parser by lazy {
        Parser(
            book, entries.filter { it.kind != Kind.HELD_OUT }.mapNotNull { it.person }.filter { it != Parser.FRIENDS }.plus(settings.added).distinctBy { it.lowercase() }, learned, Ledger.giftsTo(entries),
            creditors = summary.owes.map { it.first.lowercase() }.toSet(), prices = Habits.prices(entries), debtors = summary.owed.map { it.first.lowercase() }.toSet(),
            payer = Payer(book, entries, rules, summary.accounts, now),
        )
    }
    val reader by lazy { MessageReader(book, parser, summary.owed.map { it.first }) }
    private val ask by lazy { Ask(book, entries, summary, today, zone, bills, budget.takeIf { it.keep != null }, goals, plan) }

    /** What the owner said to always pay with: a note or "#FOOD", and the account. */
    val rules: Map<String, Long> = learned.mapNotNull { (key, l) -> l.account?.let { key to it } }.toMap()

    /** What stands out, the most useful first, without what was turned down. */
    val insights: List<Insight> by lazy { insight.all(settings.no) }
    val insight by lazy { Insights(book, entries, summary, bills, today, zone) }
    /** The days behind and ahead, for the graph that can be dragged. */
    /** What each place went through lately. */
    val placeMonths by lazy { app.hishab.core.PlaceMonth.of(entries, book.accounts, summary.accounts, today, zone) }
    val ahead by lazy { Ahead(book, entries, summary, bills, today, zone, settings.paid, settings.income) }
    private fun budget(keep: Long?) = app.hishab.core.Budget(book, entries, bills, months, today, zone, keep, settings.income, settings::limit)
    /** What was chosen, and everything that follows from it. */
    val plan by lazy { app.hishab.core.Plan(book, entries, summary, bills, ahead, budget(null), settings.choice, settings::limit, today, zone) }
    /** What is usual for each section, and what could be less. */
    val budget by lazy { budget(if (settings.choice == null) null else plan.save) }

    /** Advice, orders and things to remember. */
    val wise by lazy { app.hishab.core.Wise(book, entries, summary, today, zone, bills, ahead, budget, settings.goals, settings.memos, plan) }

    val goals get() = settings.goals

    /** A section they might want: things that keep coming and have no better place than "shopping". With what would go in it. */
    val sectionIdea: Pair<app.hishab.core.Ready, List<Entry>>? by lazy {
        val from = today.minusDays(60)
        val some = entries.filter { it.kind == Kind.EXPENSE && it.note.isNotBlank() && it.category?.own != true && it.category?.base in LOOSE && day(it) >= from }
        if (some.size < 4) null else app.hishab.core.Ready.ideas(some.map { it.note }).firstOrNull { (r, at) -> at.size >= 4 && book.kindNamed(r.name) == null && "idea ${r.name}" !in settings.no }?.let { (r, at) -> r to at.map(some::get) }
    }
    val trials get() = settings.trials
    /** Where money is put away. */
    val shelves: Set<Long> = book.accounts.filter { it.type == AccountType.SAVINGS }.map { it.id }.toSet()

    /** Pay that just came in, when some of it should be put aside and hasn't been. */
    val payday: Entry? by lazy {
        if (plan.save <= 0 && goals.isEmpty()) null
        else app.hishab.core.Aside.payday(entries, today, zone, plan.comes, shelves, plan.toSave)?.takeIf { "pay ${it.id}" !in settings.no && toPutAside(it.amount).isNotEmpty() }
    }

    /** What goes away and for what: what each goal takes, and the rest for the first one without a day. */
    fun toPutAside(most: Long): List<Pair<String?, Long>> {
        val left = goals.associate { it.name to it.amount - it.saved(entries, shelves) }.filterValues { it > 0 }
        val needs = goals.mapNotNull { g -> left[g.name]?.let { l -> g.monthly(l, today)?.let { g.name to it } } }
        val open = goals.firstOrNull { it.by == null && it.name in left }
        return app.hishab.core.Goal.split(minOf(maxOf(if (plan.comes == null) plan.toSave else plan.save, needs.sumOf { it.second }), most), needs).flatMap { (name, sum) ->
            if (name != null || open == null) listOf(name to sum) else minOf(sum, left.getValue(open.name)).let { some -> listOf(open.name as String? to some, null to sum - some) }
        }.filter { it.second > 0 }.let { parts ->
            // A few left over are not worth a line of their own: they go to the first one.
            val loose = parts.filter { it.first == null }.sumOf { it.second }; val first = parts.firstOrNull { it.first != null }
            if (first == null || loose == 0L || loose * 5 >= parts.sumOf { it.second } || first.second + loose > left.getValue(first.first!!)) parts
            else parts.filter { it.first != null }.map { if (it === first) it.first to it.second + loose else it }
        }
    }

    /** What can be spent: still today, once something was chosen, and otherwise on any day. */
    val safe: Long by lazy { if (settings.choice != null) maxOf(plan.left, 0) else if (ahead.by == (if (plan.comes != null) Ahead.By.INCOME else Ahead.By.MONTH)) plan.even else ahead.aDay }
    val safeWhen: String get() = if (settings.choice != null) "today" else "a day"
    val months: List<MonthView> by lazy { Months.view(entries, today, zone) }

    /** The answer, when what is typed is a question. */
    fun answer(text: String): String? = ask.answer(text)

    fun day(e: Entry): LocalDate = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()

    companion object {
        private val LOOSE = setOf(null, app.hishab.core.Category.SHOPPING, app.hishab.core.Category.OTHER, app.hishab.core.Category.FUN, app.hishab.core.Category.HEALTH)
        fun of(book: Book, entries: List<Entry>, learned: Map<String, Learned>, now: Instant, zone: ZoneId, settings: Settings = Settings(), bills: List<Bill> = emptyList()): HomeState {
            val today = now.atZone(zone).toLocalDate()
            // Whose money it is, worked out once for every page.
            val (entries, _) = Ledger.settle(entries)
            return HomeState(
                book, entries, learned, Ledger.summarize(entries, today, zone),
                Ledger.suggestions(entries, now.toEpochMilli(), zone), today, zone,
                settings, bills, (Ledger.people(entries, now.toEpochMilli()) + settings.added).distinctBy { it.lowercase() },
                Habits.missed(entries, now.toEpochMilli(), zone, settings.no), Bills.spot(entries, bills, settings.no, today, zone), now.toEpochMilli(),
            )
        }
    }
}

sealed interface Screen {
    data object Loading : Screen
    data object Welcome : Screen
    data class Ready(val state: HomeState) : Screen
}

class HomeViewModel(app: Application) : AndroidViewModel(app), Actions {
    private val store = Store.get(app)
    private val opened = MutableStateFlow(0)
    private var putAway: Job? = null

    // Read again each time the app opens: it may be a new day, or a new month.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val screen: StateFlow<Screen> = opened.flatMapLatest { store.state }
        .map { if (it == null) Screen.Welcome else Screen.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Screen.Loading)

    /** What the text box says back. */
    val reply: StateFlow<Reply?> = store.chat.reply

    init {
        // The word lists take a moment to read, so that is over before the first word is typed.
        viewModelScope.launch(Dispatchers.Default) { Parser.warmUp() }
    }

    /** Bills that came due while the app was closed are written down first. */
    fun refresh() = change {
        store.settleBills()
        opened.value++
    }

    /** Something to put in the text box: shared from another app. */
    val typed = MutableStateFlow<String?>(null)

    /** Set when the app was opened from a button that means "add something". */
    val adding = MutableStateFlow(false)

    /** Opened from the notification with the weekly report. */
    val week = MutableStateFlow(false)

    fun shared(text: String) = change {
        val heard = store.hear(text, source = "shared")
        if (heard == null) typed.value = text.take(200) else told(listOf(heard.entry), if (heard.added) null else "This one was written down already.")
    }

    fun setUp(setup: Setup) = change { store.setUp(setup) }

    /** Shows the receipt. It goes away by itself, unless it asks something. */
    private suspend fun told(entries: List<Entry>, line: String? = null, byHand: Boolean = false) {
        store.chat.show(entries, line, byHand)
        putAwayLater()
    }

    private fun putAwayLater() {
        putAway?.cancel()
        val shown = store.chat.reply.value ?: return
        if (shown.ask != null || shown.who?.settled == false || shown.who?.new == true || shown.twin != null || shown.choices.isNotEmpty()) return
        putAway = viewModelScope.launch {
            delay(if (shown.byHand) 7_000 else if (shown.tone == Reply.Tone.DONE) 20_000 else 12_000)
            if (store.chat.reply.value == shown) store.chat.close()
        }
    }

    override fun peek(state: HomeState, text: String) = store.chat.peek(state, text)
    override fun say(text: String, spoken: Boolean) = change { store.chat.say(text, spoken); putAwayLater() }
    override fun closeReply() { putAway?.cancel(); store.chat.close() }
    override fun add(entries: List<Entry>, daysAgo: Int, every: Every?) = change { told(store.add(entries, daysAgo, every), byHand = true) }
    override fun undo() = change { store.chat.undo() }
    override fun split(old: Entry, parts: List<Entry>) = change { told(store.replace(listOf(old), parts), byHand = true) }
    override fun fix(old: Entry, new: Entry) = change { store.chat.learnFrom(old, new); store.fix(old, new); store.chat.fixed(new); putAwayLater() }
    override fun delete(entry: Entry) = change { store.delete(listOf(entry)); store.chat.gone(entry.id) }
    override fun always(key: String?, account: Long?) = change { store.always(key, account) }
    override fun count(account: Long, amount: Long, quietly: Boolean) = change { store.count(account, amount, quietly) }
    override fun addAccount(name: String, type: AccountType, amount: Long) = change { store.addAccount(name, type, amount) }
    override fun addPlaceFor(entries: List<Entry>, place: app.hishab.core.ParseResult.NewPlace) = change {
        val id = store.addAccount(place.name, place.type, 0)
        entries.forEach { e -> val new = e.copy(account = id, picked = true); store.fix(e, new); store.chat.fixed(new) }
    }
    override fun namePlaceFor(entries: List<Entry>, account: Account, name: String) = change {
        store.rename(account, name)
        entries.forEach { e -> val new = e.copy(account = account.id, picked = true); store.fix(e, new); store.chat.fixed(new) }
    }
    override fun removeAccount(account: Account, to: Long?) = change { store.removeAccount(account, to) }

    override fun addPot(name: String, amount: Long) = change { store.addPot(name, amount) }
    override fun aside(parts: List<Pair<String?, Long>>, from: Long?) = change { told(store.aside(parts, from), byHand = true) }
    override fun setGoal(goal: app.hishab.core.Goal?, old: String?) = change { store.setGoal(goal, old) }
    override fun removePot(id: Long) = change { store.removePot(id) }
    override fun setLayout(layout: List<Shown>) = change { store.setLayout(layout) }
    override fun set(name: String, value: String?) = change { if (value == null) store.unset(name) else store.set(name, value) }
    override fun setBill(bill: Bill) = change { store.setBill(bill) }
    override fun deleteBill(id: Long) = change { store.deleteBill(id) }
    override fun turnDown(what: String) = change { store.turnDown(what) }
    override fun addSection(label: String, sign: String, words: List<String>) = change { store.addSection(label, sign, words) }
    override fun changeSection(old: app.hishab.core.Category, label: String, sign: String, words: List<String>) = change { store.changeSection(old, label, sign, words) }
    override fun removeSection(old: app.hishab.core.Category, to: app.hishab.core.Category?) = change { store.removeSection(old, to) }
    override fun forget(word: String) = change { store.unlearn(word) }
    override fun moveInto(kind: app.hishab.core.Category, entries: List<Entry>) = change { store.moveInto(kind, entries) }
    override fun openSection(label: String, sign: String, entries: List<Entry>) = change { store.addSection(label, sign)?.let { store.moveInto(it, entries) } }
    override fun renamePerson(old: String, new: String) = change { store.renamePerson(old, new) }
    override fun giveUp(person: String) = change { store.giveUp(person) }
    override fun rename(account: Account, name: String) = change { store.rename(account, name) }
    override fun retype(account: Account, type: app.hishab.core.AccountType) = change { store.retype(account, type) }

    override fun backUpTo(uri: Uri) = change {
        runCatching { Backup.remember(getApplication(), uri) }
        store.set(Settings.BACKUP_TO, uri.toString())
        backUp()
    }

    override fun backUpNow() = change { backUp() }

    /** Google's own screen, when it wants to be seen. */
    val google = MutableStateFlow<android.app.PendingIntent?>(null)

    override fun signIn() = drive { connect(Google.key(getApplication(), store.setting(Settings.DRIVE_ACCOUNT)?.takeIf { "@" in it })) }

    fun googleAnswered(data: Intent?) = drive { connect(Google.answer(getApplication(), data)) }

    private suspend fun connect(key: Google.Key) {
        say.value = "Looking in your Google Drive…"
        store.set(Settings.DRIVE_ACCOUNT, key.email ?: store.setting(Settings.DRIVE_ACCOUNT)?.ifBlank { null } ?: "Google"); store.unset(Settings.DRIVE_ASKS)
        // Something is here and something else is there: what is here is kept aside on the phone before anything happens.
        store.export()?.let { Backup.keep(getApplication(), it) }
        told(Safe.with(getApplication(), store, key) { it.run() })
    }

    override fun choose(theirs: Boolean) = drive {
        store.export()?.let { Backup.keep(getApplication(), it) }
        told(Safe.with(getApplication(), store) { if (theirs) it.takeTheirs() else it.keepMine() })
    }

    override fun leaveDrive() = drive { signOut(); say.value = "Signed out. What is in your Drive stays there." }

    override fun wipeDrive() = drive {
        BackupJob.cancel(getApplication())
        say.value = "Deleting it from your Drive…"
        Safe.with(getApplication(), store) { it.wipe() }
        signOut()
        say.value = "Your backup is gone from Drive, and this phone is signed out"
    }

    private suspend fun signOut() {
        store.setting(Settings.DRIVE_ACCOUNT)?.let { Google.leave(getApplication(), it) }
        listOf(Settings.DRIVE_ACCOUNT, Settings.DRIVE_ASKS, Settings.DRIVE_OTHER, Settings.DRIVE_SEEN, Settings.DRIVE_SUM, Settings.BACKED_UP, Settings.FAILING_SINCE).forEach { store.unset(it) }
    }

    private fun told(o: Safe.Outcome) {
        say.value = when (o) {
            Safe.Outcome.Saved -> "Saved in your Google Drive"
            is Safe.Outcome.Back -> "Everything is back"
            is Safe.Outcome.Choose -> null
            Safe.Outcome.Empty -> "No backup in this Google account. Start fresh, and it saves itself."
        }
    }

    private fun drive(work: suspend () -> Unit) = change {
        try {
            withContext(Dispatchers.IO) { work() }
        } catch (e: AskGoogle) {
            if (e.screen != null) google.value = e.screen else say.value = "Google needs the box about Drive files to be ticked"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: com.google.android.gms.common.api.ApiException) {
            // 12501 and 16: the owner closed Google's screen, which is an answer too.
            say.value = when (e.statusCode) {
                16, 12501 -> null
                // Seen on a phone whose Google account had to be signed in again: Gmail and the Play Store were refused as well.
                4, 5, 8 -> "Google didn't accept this phone's account. Sign in to it again in the phone's settings, then try here."
                7, 15 -> "No connection to Google. Try again in a moment."
                10 -> "Google sign-in isn't switched on for this version yet"
                else -> "Google sign-in didn't work (${e.statusCode})"
            }
        } catch (e: Exception) {
            say.value = if (e.message?.contains("(10)") == true) "Google sign-in isn't switched on for this version yet" else "That didn't work. Is there a connection?"
        }
    }

    override fun saveCopy(uri: Uri) = change {
        val text = store.export() ?: return@change
        say.value = runCatching { withContext(Dispatchers.IO) { Backup.put(getApplication(), uri, text); check(Backup.get(getApplication(), uri) == text) } }.fold({ "Saved" }, { "That didn't work" })
    }

    private suspend fun backUp() {
        if (store.setting(Settings.DRIVE_ACCOUNT) != null) return drive { told(Safe.with(getApplication(), store) { it.run() }) }
        val fine = withContext(Dispatchers.IO) { Backup.run(getApplication(), store) }
        say.value = if (fine) "Backed up" else "That didn't work. Is there a connection?"
    }

    override fun restore(uri: Uri) = change {
        say.value = try {
            val text = withContext(Dispatchers.IO) { Backup.get(getApplication(), uri) }
            // What is here now is kept on the phone first, in case the wrong file was picked.
            withContext(Dispatchers.IO) { store.export()?.let { Backup.keep(getApplication(), it) } }
            store.import(text)
            "Everything is back"
        } catch (e: Exception) {
            "That isn't a Capful backup"
        }
    }

    override fun exportTable(uri: Uri) = change {
        val state = store.state.first() ?: return@change
        say.value = runCatching { withContext(Dispatchers.IO) { Backup.put(getApplication(), uri, "\uFEFF" + Backup.table(state)) } }
            .fold({ "Saved" }, { "That didn't work" })
    }

    /** One short line to show for a moment. */
    val say = MutableStateFlow<String?>(null)

    override fun setCurrency(code: String) = change { store.setCurrency(code) }

    private fun change(work: suspend () -> Unit) {
        viewModelScope.launch {
            work()
            QuickEntry.showIdle(getApplication(), store)
            HomeWidget.refresh(getApplication(), store)
        }
    }
}

class MainActivity : ComponentActivity() {
    private val home: HomeViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** Opened from the tile, the widget, the icon's menu, or by sharing a message. */
    private fun take(intent: Intent) {
        if (intent.action == ADD) home.adding.value = true
        if (intent.action == WEEK) home.week.value = true
        if (intent.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT)?.let(home::shared)
        intent.action = Intent.ACTION_MAIN // Handled, so turning the phone does not do it again.
    }

    override fun onStart() { super.onStart(); Lock.returns() }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) Lock.leaves()
        BackupJob.now(this)
    }

    companion object { const val ADD = "app.hishab.ADD"; const val WEEK = "app.hishab.WEEK" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DailyJob.schedule(this)
        BackupJob.now(this)
        if (savedInstanceState == null) take(intent)
        val local = localCurrency(this)
        // The icon stays until there is something to show, so there is never an empty flash in between.
        val content = findViewById<android.view.View>(android.R.id.content)
        val from = android.os.SystemClock.uptimeMillis()
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val ready = home.screen.value != Screen.Loading || android.os.SystemClock.uptimeMillis() - from > 2_000
                if (ready) content.viewTreeObserver.removeOnPreDrawListener(this)
                return ready
            }
        })
        setContent {
            val model = home
            val screen by model.screen.collectAsStateWithLifecycle()
            val hour by produceState(LocalTime.now().hour) { while (true) { delay(60_000); value = LocalTime.now().hour } }
            val theme = ((screen as? Screen.Ready)?.state?.settings ?: Settings()).theme(hour)
            LaunchedEffect(theme) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { theme.night }
                enableEdgeToEdge(bars, bars)
                // Otherwise Android lays a pale strip behind its own buttons.
                if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
            }
            val sounds = remember { Sounds(applicationContext) }
            DisposableEffect(sounds) { onDispose(sounds::release) }
            val sound = (screen as? Screen.Ready)?.state?.settings?.sound ?: true
            val touch = LocalHapticFeedback.current
            HishabTheme(theme, remember(sound, touch) { sounds.with(touch, sound) }, (screen as? Screen.Ready)?.state?.settings?.sizing ?: Sizing.NORMAL) {
                LifecycleResumeEffect(model) {
                    model.refresh()
                    onPauseOrDispose {}
                }
                when (val s = screen) {
                    Screen.Loading -> Unit
                    Screen.Welcome -> SetupScreen(onRestore = model::restore, onGoogle = model::signIn, onDone = model::setUp)
                    is Screen.Ready -> Locked(s.state.settings, { model.set(Settings.LOCK, null); model.set(Settings.LOCK_KEY, null) }) {
                        AskForNotifications(model::refresh)
                        val typed by model.typed.collectAsStateWithLifecycle()
                        val adding by model.adding.collectAsStateWithLifecycle()
                        val week by model.week.collectAsStateWithLifecycle()
                        val reply by model.reply.collectAsStateWithLifecycle()
                        AppScreen(s.state, reply, model, local, typed, { model.typed.value = null }, adding = adding, week = week, onWeek = { model.week.value = false }) { model.adding.value = false }
                    }
                }
                val google by model.google.collectAsStateWithLifecycle()
                val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()) { model.googleAnswered(it.data) }
                LaunchedEffect(google) { google?.let { model.google.value = null; ask.launch(androidx.activity.result.IntentSenderRequest.Builder(it.intentSender).build()) } }
                val say by model.say.collectAsStateWithLifecycle()
                Say(say) { model.say.value = null }
            }
        }
    }
}

/** The money of the country the phone is in: its SIM knows best, then its clock, then its language. */
private fun localCurrency(context: Context): String? {
    val phone = context.getSystemService<TelephonyManager>()
    val clock = runCatching { TimeZone.getRegion(TimeZone.getDefault().id) }.getOrNull()
    return listOf(phone?.simCountryIso, phone?.networkCountryIso, clock, Locale.getDefault().country)
        .firstNotNullOfOrNull { country -> country?.takeIf { it.length == 2 }?.let(Currencies::of) }
}

@Composable
private fun AskForNotifications(onAnswer: () -> Unit) {
    if (Build.VERSION.SDK_INT < 33) return
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAnswer() }
    LaunchedEffect(Unit) { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
}
