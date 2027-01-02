package app.hishab

import androidx.compose.runtime.CompositionLocalProvider
import kotlin.math.roundToInt
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Spacer
import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Bill
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Every
import app.hishab.core.Shown
import app.hishab.core.Talk

/** Everything the screens can ask for. */
interface Actions {
    /** What saying this would do. Called off the main thread. */
    fun peek(state: HomeState, text: String): Talk.Heard?
    fun say(text: String, spoken: Boolean = false)
    fun closeReply()
    fun undo()
    fun add(entries: List<Entry>, daysAgo: Int = 0, every: Every? = null)
    fun fix(old: Entry, new: Entry)
    fun split(old: Entry, parts: List<Entry>)
    fun delete(entry: Entry)
    fun always(key: String?, account: Long?)
    fun count(account: Long, amount: Long, quietly: Boolean = false)
    fun addAccount(name: String, type: AccountType, amount: Long)
    /** Adds a place that was named, and takes what was just written down from there. */
    fun addPlaceFor(entries: List<Entry>, place: app.hishab.core.ParseResult.NewPlace)
    /** The wallet that had no name of its own turns out to be this one. */
    fun namePlaceFor(entries: List<Entry>, account: app.hishab.core.Account, name: String)
    fun removeAccount(account: Account, to: Long?)
    fun rename(account: Account, name: String)
    fun retype(account: Account, type: app.hishab.core.AccountType)
    fun setCurrency(code: String)
    fun addPot(name: String, amount: Long)
    fun removePot(id: Long)
    /** Puts money into savings, with what it is for on it. */
    fun aside(parts: List<Pair<String?, Long>>, from: Long? = null)
    fun setGoal(goal: app.hishab.core.Goal?, old: String?)
    fun setLayout(layout: List<Shown>)
    /** Null forgets it. */
    fun set(name: String, value: String?)
    fun setBill(bill: Bill)
    fun deleteBill(id: Long)
    fun turnDown(what: String)
    fun addSection(label: String, sign: String, words: List<String> = emptyList())
    fun changeSection(old: app.hishab.core.Category, label: String, sign: String, words: List<String>)
    fun removeSection(old: app.hishab.core.Category, to: app.hishab.core.Category? = null)
    /** Something it learned that was wrong. */
    fun forget(word: String)
    fun moveInto(kind: app.hishab.core.Category, entries: List<Entry>)
    /** Opens a section and puts what belongs in it there. */
    fun openSection(label: String, sign: String, entries: List<Entry>)
    fun giveUp(person: String)
    fun renamePerson(old: String, new: String)
    fun backUpTo(uri: Uri)
    /** Google's own screen comes up, once. From then on the backup looks after itself. */
    fun signIn()
    fun leaveDrive()

    /** Takes every backup out of Drive and signs out, so that it doesn't come back by itself. */
    fun wipeDrive()
    /** What is in Drive counts, or what is on this phone. */
    fun choose(theirs: Boolean)
    /** One copy, wherever the owner wants it. */
    fun saveCopy(uri: Uri)
    fun backUpNow()
    fun restore(uri: Uri)
    fun exportTable(uri: Uri)
}

enum class Tab(val label: String, val icon: Int) {
    HOME("Home", R.drawable.ic_home), MONEY("Money", R.drawable.ic_cash), INSIGHTS("Insights", R.drawable.ic_bars),
}

/** A screen on top of the three sections. */
internal sealed interface Over {
    data class New(val mode: Mode = Mode.SPENT, val from: Long? = null) : Over
    data class Fix(val id: Long, /** Straight to the number. */ val amount: Boolean = false, /** Straight to who pays it back. */ val back: Boolean = false) : Over

    /** Null picks for you. */
    data class Move(val from: Long? = null, val to: Long? = null) : Over
    data object History : Over
    data class Place(val id: Long) : Over
    data object NewPlace : Over
    data class Person(val name: String) : Over
    data object NewPerson : Over
    data object Week : Over
    data object Budget : Over
    /** The most for a section. */
    data object Limits : Over

    /** These come up from below, over what is there. */
    sealed interface Low : Over
    data object Spend : Low
    data object End : Low
    data object Spent : Low
    data class Cap(val kind: String) : Low
    /** Something to save for. Null is a new one. */
    data class SaveFor(val name: String? = null) : Over
    /** Null is for nothing in particular. */
    data class PutAside(val name: String? = null) : Over
    data class Free(val name: String? = null, val keep: Boolean = false) : Over

    /** What can be done here, and where. */
    data object Guide : Over

    /** The first look around. */
    data object Tour : Over

    /** The history, looking for something: words, or a section by its name. */
    data class Found(val text: String = "", val kind: String? = null) : Over

    /** Null is someone new. */
    data class Give(val person: String?, val how: Deal? = null) : Over
    data class Pot(val id: Long) : Over
    data object NewPot : Over
    data object Bills : Over
    data object Currency : Over
    data object Arrange : Over
    data object Settings : Over
    data object Backup : Over
    data object Rules : Over
    data object Lock : Over
    data object Payday : Over
    data object Memos : Over

    /** The sections spending is sorted into. */
    data object Sections : Over

    /** A month that is over, in a few cards. */
    data class Back(val month: java.time.YearMonth) : Over
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppScreen(
    state: HomeState, reply: Reply?, actions: Actions, local: String? = null,
    typed: String? = null, onTyped: () -> Unit = {}, start: Tab = Tab.HOME, adding: Boolean = false, week: Boolean = false, onWeek: () -> Unit = {}, onAdding: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(start) }
    // The last one is on top. Going back takes it off.
    // Somebody new sees the tour at once, and not the home screen for a moment first.
    var overs by remember { mutableStateOf(if ("tour" !in state.settings.no) listOf<Over>(Over.Tour) else emptyList()) }
    // Kept while the screen slides away, so it does not go blank.
    var last by remember { mutableStateOf(overs.lastOrNull()) }
    var depth by remember { mutableIntStateOf(overs.size) }
    var low by remember { mutableStateOf<Over.Low?>(null) }
    fun open(what: Over) { if (what is Over.Low) { low = what; return }; low = null; last = what; overs = overs + what; depth = overs.size }
    val close: () -> Unit = { overs = overs.dropLast(1); overs.lastOrNull()?.let { last = it; depth = overs.size } }
    var looking by remember { mutableStateOf(Looking()) }
    fun look(at: Looking) { looking = at; open(Over.History) }
    val feel = LocalFeel.current
    // Only the pages for writing something down have no coloured top.
    StatusIcons(if (overs.lastOrNull().let { it is Over.Give || it is Over.NewPerson || it is Over.NewPot || it is Over.SaveFor || it is Over.PutAside || it is Over.Free }) colors.ground else colors.hero)

    // The receipt is on the home screen, so that is where to look after something was written down.
    LaunchedEffect(reply?.at, reply?.line, reply?.entries?.map { it.id }) {
        val r = reply ?: return@LaunchedEffect
        // "Open my budget": there it is, and the answer has done its work.
        low = null
        if (r.go != null || r.tab != null) { overs = emptyList(); r.tab?.let { tab = it }; (r.go as? Over)?.let(::open); actions.closeReply(); return@LaunchedEffect }
        when (r.tone) {
            Reply.Tone.DONE -> if (r.entries.sumOf { it.totalChange } > 0) feel.moneyIn() else feel.saved()
            Reply.Tone.LOST -> feel.no()
            else -> Unit
        }
    }
    LaunchedEffect(typed) { if (typed != null) { overs = emptyList(); tab = Tab.HOME } }
    LaunchedEffect(week) { if (week) { overs = emptyList(); open(Over.Week); onWeek() } }
    LaunchedEffect(adding) { if (adding) { overs = emptyList(); open(Over.New()); onAdding() } }
    BackHandler(tab != Tab.HOME && overs.isEmpty()) { tab = Tab.HOME }
    val density = LocalDensity.current
    val view = LocalView.current
    // Someone who has the screen read aloud would not know where the tabs went.
    val fold = remember(density) { Fold(with(density) { 24.dp.toPx() }) { view.context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled != true } }
    LaunchedEffect(tab) { fold.away = false }

    // What was typed on a page is still there after going to another one and back.
    val pages = rememberSaveableStateHolder()
    val icons = remember(state.book) { state.book.kinds.map { it.icon } }
    CompositionLocalProvider(LocalSectionIcons provides icons) { Box(Modifier.fillMaxSize().background(colors.ground)) {
        // While something covers them, the sections can't be touched or read aloud.
        Column(if (overs.isNotEmpty() || low != null) Modifier.clearAndSetSemantics {} else Modifier) {
            val places = rememberSaveableStateHolder()
            // Whatever scrolls up goes under this strip, not through the clock and the battery.
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(colors.hero).zIndex(1f))
            // The sections lie side by side: going to one on the right comes from the right.
            AnimatedContent(tab, Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars).nestedScroll(fold), transitionSpec = {
                val side = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(tween(260, easing = Settle)) { side * it / 7 } + fadeIn(tween(170, 40))) togetherWith (slideOutHorizontally(tween(200, easing = Settle)) { -side * it / 10 } + fadeOut(tween(90))) using null
            }, label = "tab") { t ->
                places.SaveableStateProvider(t.name) {
                    when (t) {
                        Tab.HOME -> HomeTab(state, reply, actions, typed, onTyped, fold.away, ::open, ::look) { tab = it }
                        Tab.MONEY -> MoneyTab(state, actions, ::open)
                        Tab.INSIGHTS -> InsightsTab(state, actions, ::open, ::look)
                    }
                }
            }
            // The keyboard needs the room.
            if (!WindowInsets.isImeVisible) {
                // By hand and not with AnimatedVisibility: inside that, screen readers were told the tabs have no size.
                val shown by animateFloatAsState(if (fold.away) 0f else 1f, tween(200, easing = Settle), label = "tabs")
                if (shown > 0f) Box((if (shown < 1f) Modifier.clipToBounds() else Modifier).layout { m, c -> val p = m.measure(c); layout(p.width, (p.height * shown).roundToInt()) { p.place(0, 0) } }) { NavBar(tab) { tab = it } }
                Spacer(Modifier.fillMaxWidth().background(colors.ground).windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
        if (tab == Tab.HOME && overs.isEmpty() && "tour" in state.settings.no && PEEK !in state.settings.no) SettingsPeek(state, ::open) { actions.turnDown(PEEK) }
        AnimatedVisibility(
            // Neither can what is behind something that came up from below.
            overs.isNotEmpty(), Modifier.pointerInput(Unit) {}.then(if (low != null) Modifier.clearAndSetSemantics {} else Modifier),
            enter = slideInVertically(tween(260, easing = Settle)) { it / 8 } + fadeIn(tween(140)),
            exit = slideOutVertically(tween(180)) { it / 8 } + fadeOut(tween(140)),
        ) {
            // A page deeper comes from the right, and going back it leaves the way it came.
            AnimatedContent(last?.let { it to depth }, Modifier.fillMaxSize().background(colors.ground), transitionSpec = {
                val side = if ((targetState?.second ?: 0) >= (initialState?.second ?: 0)) 1 else -1
                (slideInHorizontally(tween(260, easing = Settle)) { side * it / 6 } + fadeIn(tween(170, 40))) togetherWith (slideOutHorizontally(tween(200, easing = Settle)) { -side * it / 9 } + fadeOut(tween(90))) using null
            }, label = "page") { page ->
                Box(Modifier.fillMaxSize().background(colors.ground)) { page?.let { (over, deep) ->
                    val key = "$deep $over"
                    // Gone for good once it is closed, so the next one starts empty.
                    LaunchedEffect(overs) { if (over !in overs) pages.removeState(key) }
                    pages.SaveableStateProvider(key) { OverScreen(over, state, actions, local, looking, { looking = it }, ::open, close) { overs = emptyList(); tab = Tab.HOME } }
                } }
            }
        }
        low?.let { l ->
            Sheet(l, { if (low == l) low = null }) { leave ->
                when (l) {
                    Over.Spend -> SpendSheet(state, actions, ::open, leave)
                    Over.End -> EndSheet(state, ::open, leave)
                    Over.Spent -> SpentSheet(state, ::open) { low = null; look(Looking()) }
                    is Over.Cap -> state.book.kinds.find { it.name == l.kind }?.let { CapSheet(state, it, actions, leave) }
                }
            }
        }
    } }
}

/** [home] closes everything, for after something was written down. */
@Composable
private fun OverScreen(over: Over, state: HomeState, actions: Actions, local: String?, looking: Looking, onLook: (Looking) -> Unit, open: (Over) -> Unit, close: () -> Unit, home: () -> Unit) {
    fun save(entries: List<Entry>, daysAgo: Int = 0) { actions.add(entries, daysAgo); home() }
    when (over) {
        is Over.New -> EntryScreen(state, mode = over.mode, from = over.from, onSave = ::save, onPerson = { open(Over.Give(null, it)) }, onSections = { open(Over.Sections) }, onClose = close)
        is Over.Fix -> state.entries.find { it.id == over.id }?.let { entry ->
            if (entry.heldMoves.isNotEmpty()) PotAmount(state, entry, { actions.fix(entry, it); close() }, { actions.delete(entry); close() }, close)
            else FixScreen(state, entry, { actions.fix(entry, it); close() }, { actions.delete(entry); close() }, { actions.add(listOf(entry.again())); home() }, over.amount, over.back, { actions.split(entry, it); close() }, close)
        }
        is Over.Move -> MoveScreen(state, over, { save(it) }, { open(Over.New(Mode.MOVE, it)) }, close)
        Over.History -> HistoryScreen(state, looking, onLook, close, actions) { open(Over.Fix(it.id)) }
        is Over.Place -> state.book.accounts.find { it.id == over.id }?.let { PlaceScreen(state, it, actions, open, close) }
        Over.NewPlace -> NewPlaceScreen(state, { name, type, amount -> actions.addAccount(name, type, amount); close() }, close)
        is Over.Person -> PersonScreen(state, over.name, actions, open, close)
        Over.Budget -> BudgetScreen(state, actions, open, close)
        Over.Limits -> LimitsScreen(state, actions, open, close)
        is Over.Low -> Unit
        Over.Lock -> LockPage(state, actions, close)
        Over.Payday -> PaydayPage(state, actions, close)
        Over.Memos -> MemosPage(state, actions, close)
        is Over.SaveFor -> SaveForScreen(state, state.goals.find { it.name == over.name }, actions, close)
        is Over.PutAside -> { val goal = state.goals.find { it.name == over.name }; if (goal != null || over.name == null) PutAsideScreen(state, goal, actions, home, close) }
        is Over.Free -> TrialScreen(state, state.trials.find { it.name == over.name }, over.keep, actions, close)
        is Over.Found -> {
            var at by remember { mutableStateOf(Looking(text = over.text, kind = over.kind?.let(state.book::kindNamed))) }
            HistoryScreen(state, at, { at = it }, close, actions) { open(Over.Fix(it.id)) }
        }
        Over.Week -> WeekScreen(state, open, close)
        Over.Guide -> GuideScreen(open, close)
        Over.Tour -> TourScreen(state) { actions.turnDown("tour"); close() }
        Over.NewPerson -> {
            var name by rememberSaveable { mutableStateOf("") }
            // Straight to their page: lending, borrowing and giving are there.
            AskName("Who is it?", name, { name = it }, "Add them", close) {
                val who = name.trim(); close(); actions.set(Settings.PEOPLE, (state.settings.added + who).distinctBy { it.lowercase() }.joinToString("\n")); open(Over.Person(who))
            }
        }
        is Over.Give -> GiveScreen(state, over.person, over.how, ::save, close)
        is Over.Pot -> state.book.pots.find { it.id == over.id }?.let { PotScreen(state, it, actions, open, close) }
        Over.NewPot -> NewPotScreen(state, { name, amount -> actions.addPot(name, amount); close() }, close)
        Over.Bills -> BillsScreen(state, actions, open, close)
        Over.Currency -> CurrencyScreen(
            state.book.money.code, local, note = "Your numbers stay the same. Only the currency changes.", onPick = { actions.setCurrency(it); close() }, onClose = close,
        )
        Over.Arrange -> ArrangeScreen(state, actions, close)
        Over.Settings -> SettingsScreen(state, actions, open, close)
        Over.Backup -> BackupScreen(state, actions, close)
        Over.Rules -> RulesScreen(state, actions, close)
        Over.Sections -> SectionsScreen(state, actions, close)
        is Over.Back -> LookBackScreen(state, over.month, close)
    }
}

/** The same thing once more, now. */
internal fun Entry.again() = copy(id = 0, at = 0, paidBack = 0, paidBackAccount = null)

/** The clock and battery have to be readable on whatever is behind them. */
@Composable
private fun StatusIcons(ground: Color) {
    val view = LocalView.current
    val dark = ground.luminance() > 0.35f
    LaunchedEffect(dark) { (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = dark } }
}

/** Reading further down puts the tabs and the suggestions away. Going back up, even a little, brings them back. */
private class Fold(private val enough: Float, private val allowed: () -> Boolean) : NestedScrollConnection {
    var away by mutableStateOf(false)
    private var gone = 0f

    // Up counts for the finger alone: when everything fits on the screen nothing moves, and the tabs still have to come back.
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y > 0) { gone = gone.coerceAtMost(0f) - available.y; if (gone < -enough / 2) away = false }
        return Offset.Zero
    }

    // Down only counts when something really moved.
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y < 0) { gone = gone.coerceAtLeast(0f) - consumed.y; if (gone > enough && allowed()) away = true }
        return Offset.Zero
    }
}

@Composable
private fun NavBar(current: Tab, onPick: (Tab) -> Unit) {
    val roomy = roomy()
    // One mark that slides from tab to tab, and stretches a little on the way.
    val spot by animateFloatAsState(current.ordinal.toFloat(), spring(0.78f, Spring.StiffnessMediumLow), label = "spot")
    val mark = colors.touch
    Row(Modifier.background(colors.ground).fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp).drawBehind {
        val gap = 4.dp.toPx(); val n = Tab.entries.size; val wide = (size.width - gap * (n - 1)) / n
        val stretch = abs(current.ordinal - spot).coerceAtMost(1f) * 14.dp.toPx()
        drawRoundRect(mark, Offset(spot * (wide + gap) - stretch / 2, 0f), Size(wide + stretch, size.height), CornerRadius(18.dp.toPx()))
    }, Arrangement.spacedBy(4.dp)) {
        Tab.entries.forEach { t ->
            val on = t == current
            Row(
                Modifier.weight(1f).semantics { selected = on }.tap(give = 0.04f) { onPick(t) }.heightIn(min = 46.dp),
                Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) {
                if (roomy) Picture(t.icon, if (on) colors.onTouch else colors.dim, size = 21.dp)
                Text(t.label, color = if (on) colors.onTouch else colors.dim, style = Type.small.copy(fontSize = 15.sp, fontWeight = Type.strong.fontWeight), maxLines = 1)
            }
        }
    }
}
