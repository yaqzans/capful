package app.hishab

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.delay
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Kind
import app.hishab.core.Months
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal enum class Show(val label: String) { ALL("Everything"), SPENT("Spent"), IN("Came in"), MOVED("Moved"), PEOPLE("With people") }

/** What someone is looking for in the history. */
internal data class Looking(
    val text: String = "", val show: Show = Show.ALL, val month: YearMonth? = null, val account: Long? = null,
    /** A kind of spending, and true for "no kind yet". */
    val kind: Category? = null, val unsorted: Boolean = false,
) {
    private var read: Pair<java.time.LocalDate, Pair<String, ClosedRange<java.time.LocalDate>?>>? = null

    /** "coffee last week" is about coffee, and about a week. Read once, not for every line. */
    private fun asked(state: HomeState) = (read?.takeIf { it.first == state.today } ?: (state.today to app.hishab.core.Ask.search(text, state.today)).also { read = it }).second

    val any get() = text.isNotBlank() || show != Show.ALL || month != null || account != null || kind != null || unsorted

    fun fits(e: Entry, state: HomeState): Boolean {
        if (e.kind == Kind.OLD_LOAN || e.kind == Kind.OLD_DEBT || e.aside) return false
        if (e.kind == Kind.OPENING && (account == null || e.amount == 0L)) return false
        if (month != null && YearMonth.from(state.day(e)) != month) return false
        if (account != null && e.account != account && e.toAccount != account && e.paidBackAccount != account) return false
        if ((kind != null || unsorted) && (e.spending <= 0 || Months.kindOf(e) != kind)) return false
        val shown = when (show) {
            Show.ALL -> true
            Show.SPENT -> e.spending > 0
            Show.IN -> e.kind == Kind.INCOME || e.kind == Kind.REPAY || e.kind == Kind.BORROW
            Show.MOVED -> e.kind == Kind.TRANSFER || e.heldMoves.isNotEmpty()
            Show.PEOPLE -> e.person != null
        }
        if (!shown) return false
        if (text.isBlank()) return true
        val (words, days) = asked(state)
        if (days != null && state.day(e) !in days) return false
        if (words.isEmpty()) return true
        val all = "${e.title(state.book)} ${e.how(state)} ${e.note} ${e.person.orEmpty()} ${state.book.money.plain(e.amount)} ${state.book.name(e.account)}".lowercase()
        return words.lowercase().split(" ").all { it.replace(",", "") in all.replace(",", "") }
    }
}

@Composable
internal fun HistoryScreen(state: HomeState, looking: Looking, onLook: (Looking) -> Unit, onClose: () -> Unit, actions: Actions? = null, onPick: (Entry) -> Unit) {
    // What was slid away or repeated a moment ago, so it can be taken back right here.
    var done by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(done) { if (done != null) { delay(6_000); done = null } }
    val money = state.book.money
    val found = remember(state.entries, looking) { state.entries.filter { looking.fits(it, state) } }
    val days = remember(found) { found.groupBy(state::day) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val daily = state.summary.daily
    var touched by remember(state.today) { mutableIntStateOf(daily.lastIndex) }
    Page("History", onClose = onClose, top = {
        val day = state.today.withDayOfMonth(touched + 1)
        if (daily.any { it > 0 } && !looking.any) {
            Text("${state.sayDay(day)}, ${if (state.settings.hidden) HIDDEN else money.format(daily[touched])}", Modifier.padding(start = Side, end = Side, top = 2.dp), colors.heroDim, style = Type.small)
            // Touch a day to go there.
            Bars(daily, touched, "What you spent each day", Modifier.padding(start = Side, end = Side, top = 10.dp).height(64.dp), slots = state.today.lengthOfMonth(), onTop = true) { d ->
                touched = d
                val to = state.today.withDayOfMonth(d + 1)
                val at = days.keys.toList().let { all -> all.indexOfFirst { it <= to } }
                if (at >= 0) scope.launch { list.animateScrollToItem(days.entries.take(at).sumOf { it.value.size + 1 }) }
            }
        }
    }) {
        NameField(looking.text, if (roomy()) "Search: coffee, Sam, 250" else "Search", Modifier.padding(horizontal = Side), R.drawable.ic_search, 40) { onLook(looking.copy(text = it)) }
        Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = Side), Arrangement.spacedBy(8.dp)) {
            looking.month?.let { m -> Chip("${m.format(DateTimeFormatter.ofPattern(if (m.year == state.today.year) "MMMM" else "MMMM yyyy"))}  ✕", on = true) { onLook(looking.copy(month = null)) } }
            if (looking.kind != null || looking.unsorted) Chip("${looking.kind?.label ?: "No kind yet"}  ✕", on = true) { onLook(looking.copy(kind = null, unsorted = false)) }
            looking.account?.let { Chip("${state.book.name(it)}  ✕", on = true) { onLook(looking.copy(account = null)) } }
            Show.entries.forEach { s ->
                // The chosen one slides fully into view when it was half off the edge.
                val whole = remember { BringIntoViewRequester() }
                LaunchedEffect(looking.show) { if (s == looking.show && s != Show.ALL) whole.bringIntoView() }
                Box(Modifier.bringIntoViewRequester(whole)) { Chip(s.label, on = s == looking.show) { onLook(looking.copy(show = s)) } }
            }
        }
        if (!looking.any && actions != null && state.entries.size in 1..40) Text("Slide a line left to remove it, right to do it again.", Modifier.padding(start = Side, end = Side, top = 14.dp), colors.dim, style = Type.small)
        if (looking.any && found.isNotEmpty()) {
            val spent = found.sumOf { it.spending }
            val into = found.sumOf { if (it.kind == Kind.INCOME || it.kind == Kind.REPAY) it.amount else 0 }
            Text(
                listOfNotNull(if (found.size == 1) "1 thing" else "${found.size} things", if (spent > 0) "${money.format(spent)} spent" else null, if (into > 0) "${money.format(into)} came in" else null).joinToString(" · "),
                Modifier.padding(start = Side, top = 14.dp), colors.dim, style = Type.small,
            )
        }
        LazyColumn(Modifier.weight(1f).imePadding(), list, contentPadding = PaddingValues(bottom = 20.dp)) {
            if (found.isEmpty()) item {
                Text(if (looking.any) "Nothing like that" else "Everything you write down shows up here, day by day.", Modifier.padding(start = Side, end = Side, top = 26.dp, bottom = 10.dp), colors.dim)
                // What it will look like, so that an empty page explains itself.
                val some = app.hishab.core.Currencies.example(money.code)
                if (!looking.any) Section("Try saying") {
                    Item({ Tile(R.drawable.ic_food) }, "“coffee $some and a bus $some”", "Two lines, sorted by themselves")
                    Item({ Tile(R.drawable.ic_day) }, "“yesterday groceries $some”", "Lands on the right day")
                    Item({ Tile(R.drawable.ic_people) }, "“lent Sam $some”", "Waits until it comes back", last = true)
                } else Section("You can look for") {
                    Item({ Tile(R.drawable.ic_food) }, "A thing", "coffee, rent, shoes")
                    Item({ Tile(R.drawable.ic_people) }, "Someone", "everything between you and them")
                    Item({ Tile(R.drawable.ic_day) }, "A time", "coffee last week, food in May", last = true)
                }
            }
            days.forEach { (day, entries) ->
                stickyHeader(day.toString()) { DayHead(state.sayDay(day), today = day == state.today, side = entries.sumOf { it.spending }.takeIf { it > 0 }?.let { "${money.format(it)} spent" }) }
                items(entries, key = { it.id }) { e ->
                    if (actions == null) EntryRow(state, e, e == entries.last(), modifier = Modifier.animateItem()) { onPick(e) }
                    else Slide(
                        Modifier.animateItem(), { actions.delete(e); done = "${e.title(state.book)} is gone" },
                        if (e.kind == Kind.EXPENSE || e.kind == Kind.INCOME || e.kind == Kind.TRANSFER) { { actions.add(listOf(e.again())); done = "${e.title(state.book)}, once more today" } } else null,
                    ) { EntryRow(state, e, e == entries.last()) { onPick(e) } }
                }
            }
        }
        AnimatedVisibility(done != null, enter = slideInVertically(tween(200, easing = Settle)) { it } + fadeIn(), exit = slideOutVertically(tween(160)) { it } + fadeOut()) {
            Row(Modifier.fillMaxWidth().background(colors.accent).padding(start = Side, end = 8.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(done.orEmpty(), Modifier.weight(1f), colors.onAccent, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextLink("Undo", color = colors.onAccent) { actions?.undo(); done = null }
            }
        }
    }
}

/** The name of a day, and what it cost. */
@Composable
internal fun DayHead(day: String, today: Boolean = false, side: String? = null) {
    Row(Modifier.fillMaxWidth().background(colors.ground).padding(start = Side, end = Side, top = 16.dp, bottom = 6.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        Box(Modifier.size(5.dp, 18.dp).background(colors.touch, CircleShape))
        Text(day, Modifier.weight(1f), style = Type.card)
        if (side != null) Text(side, color = colors.dim, style = Type.small)
    }
}
