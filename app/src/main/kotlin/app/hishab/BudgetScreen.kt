package app.hishab

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hishab.core.Category
import app.hishab.core.Plan
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.BackHandler
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

internal fun HomeState.sum(minor: Long) = if (settings.hidden) HIDDEN else (if (minor < 0) "−" else "") + book.money.format(abs(minor).let { if (it >= 10 * book.money.one) it / book.money.one * book.money.one else it })

/** How much of something is used, and with a thin mark how much of it would be by today. */
@Composable
internal fun Used(spent: Long, plan: Long, byNow: Long?, over: Boolean, modifier: Modifier = Modifier) {
    val full by animateFloatAsState((spent.toFloat() / plan.coerceAtLeast(1)).coerceIn(0f, 1f), tween(420, easing = Settle), label = "used")
    val track = colors.soft; val fill = if (over) colors.bad else colors.touch; val mark = colors.text
    Canvas(modifier.fillMaxWidth().height(16.dp)) {
        val high = 9.dp.toPx(); val top = (size.height - high) / 2; val round = CornerRadius(high / 2)
        drawRoundRect(track, Offset(0f, top), Size(size.width, high), round)
        if (spent > 0) drawRoundRect(fill, Offset(0f, top), Size(maxOf(size.width * full, high), high), round)
        if (byNow != null && plan > 0) drawRoundRect(mark, Offset((size.width * (byNow.toFloat() / plan).coerceIn(0f, 1f)).coerceIn(1.5.dp.toPx(), size.width - 1.5.dp.toPx()) - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), size.height), CornerRadius(1.5.dp.toPx()))
    }
}

/** The choice in a few words, for a row. Null when there is none. */
internal fun HomeState.chosen(): String? = settings.choice?.let { c ->
    if (settings.hidden) "On" else listOfNotNull(c.save?.let { "Saving ${sum(it)}" }, c.spend?.let { if (c.save == null) "Spending at most ${sum(it)}" else "spending at most ${sum(it)}" }).joinToString(", ") + " a month"
}

/** What follows from what was chosen, in a sentence or two. */
internal fun chose(state: HomeState, p: Plan): String {
    val c = p.choice ?: return ""; val f = { x: Long -> state.book.money.format(x.let { if (it >= 10 * state.book.money.one) it / state.book.money.one * state.book.money.one else it }) }
    val what = listOfNotNull(c.save?.let { "saving ${f(it)}" }, c.spend?.let { "spending at most ${f(it)}" }).joinToString(" and ")
    val fit = if (p.short > 0) p.verdict + "." else if (c.both) "Both fit" + (if (p.extra > 0) ", and ${f(p.extra)} more stays with you." else ".") else if (c.save == null && p.save > 0) "${f(p.save)} stays over to save." else ""
    val today = if (p.left > 0) "You can spend ${f(p.left)} today." else if (p.next > 0) "Today is used up. From tomorrow you can spend ${f(p.next)} a day." else "Nothing is left to spend this month."
    return listOf("Okay, you're $what a month.", fit, today).filter { it.isNotEmpty() }.joinToString(" ")
}

private fun Actions.choose(c: Plan.Choice?) { set(Settings.KEEP, c?.save?.toString()); set(Settings.SPEND, c?.spend?.toString()) }

/** Whole, round steps that a finger can hit. */
private fun step(most: Long, one: Long) = listOf(1L, 5L, 10L, 50L, 100L, 500L, 1_000L, 5_000L, 10_000L).map { it * one }.firstOrNull { most / it <= 60 } ?: (50_000L * one)

/** On the home screen: how it stands, or, for somebody who has none yet, what it would do for them. */
@Composable
internal fun BudgetCard(state: HomeState, actions: Actions, open: (Over) -> Unit) {
    if (state.settings.choice == null) {
        // First a few things written down, then something to choose.
        if (state.goals.isNotEmpty()) return Section("Saving for", action = "Open" to { open(Over.Budget) }) { state.goals.take(2).forEach { g -> GoalRow(state, g, actions, open) } }
        if (state.plan.limits.isNotEmpty()) return Section("Your limits", action = "Open" to { open(Over.Limits) }) { state.plan.limits.sortedBy { it.left }.take(3).forEach { LimitRow(state, it) { open(Over.Cap(it.kind.name)) } }; TakeIt(state, actions) }
        if ("budget" in state.settings.no || state.entries.count { it.spending > 0 } < 5) return
        return Section("Want to save some money?") {
            Text("Say how much to save each month, or how much you want to spend at most. I work out what that means for today.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small)
            Chips(Modifier.padding(start = Side, end = Side, top = 12.dp, bottom = 4.dp)) { Small("Show me", true) { open(Over.Budget) }; Small("Not now") { actions.turnDown("budget") } }
        }
    }
    Section("Your plan", action = "Open" to { open(Over.Budget) }) {
        Column(Modifier.tap(give = 0.01f, label = "Open your plan") { open(Over.Budget) }.padding(start = Side, end = Side, bottom = 4.dp)) { Standing(state) }
        TakeIt(state, actions)
        state.goals.firstOrNull { it.saved(state.entries, state.shelves) < it.amount }?.let { GoalRow(state, it, actions, open) }
    }
}

/** This month: what is left to spend, and whether it will do. */
@Composable
private fun ColumnScope.Standing(state: HomeState) {
    val p = state.plan
    Row(verticalAlignment = Alignment.Bottom) {
        Text(state.sum(maxOf(p.monthLeft, 0)), style = Type.glance)
        Text("left to spend this month", Modifier.padding(start = 8.dp, bottom = 3.dp), colors.dim, style = Type.small)
    }
    val all = p.monthLeft + p.spent; val bad = p.tight || p.monthLeft < 0 || p.short > 0
    Used(p.spent, all, if (all > 0) all - all * p.daysLeft / state.today.lengthOfMonth() else null, bad, Modifier.padding(top = 8.dp, bottom = 6.dp))
    Text(if (state.settings.hidden) (if (bad) "A bit fast so far" else "Going well") else p.verdict, color = if (bad) colors.bad else colors.text, style = Type.small.copy(fontWeight = Type.strong.fontWeight))
}

/** "Skincare is 150 over. Fun has 600 to spare." One touch moves it. */
@Composable
private fun TakeIt(state: HomeState, actions: Actions) {
    val (o, from) = state.plan.over ?: return; if (from == null || state.settings.hidden) return
    val by = -o.left
    Notice(R.drawable.ic_swap, "${o.kind.label} is ${state.sum(by)} over", detail = "${from.kind.label} has ${state.sum(from.left)} to spare. Take it from there?") {
        Chips(Modifier.padding(start = 48.dp, top = 10.dp)) { Small("Take ${state.sum(by)} from ${from.kind.label}", true) { actions.set(Settings.limitKey(from.kind), (from.most - by).toString()); actions.set(Settings.limitKey(o.kind), (o.most + by).toString()) } }
    }
}

@Composable
private fun LimitRow(state: HomeState, l: Plan.Limit, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().tap(give = 0.01f, label = "Change this limit", onClick = onClick).padding(horizontal = Side, vertical = 8.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
) {
    Tile(l.kind.icon)
    Column(Modifier.weight(1f).padding(start = 12.dp)) {
        Row { Text(l.kind.label, Modifier.weight(1f), style = Type.strong); Text(if (l.left >= 0) "${state.sum(l.left)} left" else "${state.sum(-l.left)} over", color = if (l.left < 0) colors.bad else colors.text, style = Type.strong) }
        Used(l.spent, l.most, null, l.left < 0, Modifier.padding(vertical = 2.dp))
        Text("${state.sum(l.spent)} of ${state.sum(l.most)}", color = colors.dim, style = Type.small)
    }
}

/** One line of a sum. */
@Composable
private fun Sum(what: String, amount: String, end: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween) {
    Text(what, Modifier.weight(1f).padding(end = 12.dp), if (end) colors.text else colors.dim, style = if (end) Type.strong else Type.small)
    Text(amount, color = colors.text, style = if (end) Type.strong else Type.small)
}

/** Save, spend, or both. One number and the other follows, or two numbers and whether they fit together. */
@Composable
private fun Chooser(state: HomeState, now: Plan.Choice, onType: ((Boolean) -> Unit)? = null, onChange: (Plan.Choice) -> Unit) {
    val base = state.plan; val money = state.book.money; val feel = LocalFeel.current; val most = maxOf(base.rest, now.save ?: 0, now.spend ?: 0, 10 * money.one); val step = remember(most) { step(most, money.one) }
    val at = if (now.both) 2 else if (now.spend != null) 1 else 0
    val p = remember(state, now) { base.having(now) }
    @Composable fun one(label: String, value: Long, says: String, saving: Boolean, onTo: (Long) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.Bottom) {
            Text(label, Modifier.weight(1f).padding(bottom = 3.dp), style = Type.strong)
            Text(state.sum(value), if (onType != null) Modifier.tap(label = "Type it") { onType(saving) } else Modifier, style = Type.glance)
        }
        Handle(value.toFloat() / most, { v -> val to = ((most * v.toDouble() / step + 0.5).toLong() * step).coerceIn(0, most); if (to != value) { onTo(to); feel.tick() } }, Modifier.fillMaxWidth().height(54.dp).semantics { contentDescription = says })
    }
    Segments(listOf("Save", "Spend", "Both"), at, Modifier.fillMaxWidth()) { n -> if (n != at) onChange(when (n) { 0 -> Plan.Choice(save = p.save); 1 -> Plan.Choice(spend = p.yours); else -> Plan.Choice(p.save, p.yours) }) }
    if (at != 1) one("Save every month", now.save ?: 0, "How much to save each month", true) { onChange(now.copy(save = it)) }
    if (at != 0) one("Spend at most, each month", now.spend ?: 0, "How much to spend at most each month", false) { onChange(now.copy(spend = it)) }
    if (onType != null) TextLink("Type the number", Modifier.offset(x = (-12).dp)) { onType(at != 1) }
    Text(
        when {
            p.short > 0 -> p.verdict + "."
            at == 0 -> "${state.sum(p.save)} more goes into your savings each month. That leaves ${state.sum(p.yours)} to spend, bills already paid."
            at == 1 -> "Bills come on top of that. ${state.sum(p.save)} stays over each month to save."
            else -> "Both fit." + if (p.extra > 0) " ${state.sum(p.extra)}${if (p.comes != null) " a month" else ""} stays with you on top." else " Nothing is left over, so it is just right."
        },
        color = if (p.short > 0) colors.bad else colors.dim, style = Type.small,
    )
}

/** What to begin with when nothing was chosen: about what they could do anyway. */
private fun HomeState.start(): Plan.Choice {
    val r = plan.rest; val st = step(maxOf(r, 10 * book.money.one), book.money.one); val want = if (budget.ready && budget.easy in 1..r) budget.easy else r / 10
    return Plan.Choice(save = want / st * st)
}

/** Touched "You can spend": the sum behind it, and the choice it hangs on. */
@Composable
internal fun ColumnScope.SpendSheet(state: HomeState, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val had = state.settings.choice
    var save by rememberSaveable(had) { mutableStateOf(had?.save) }; var spend by rememberSaveable(had) { mutableStateOf(had?.spend) }
    val now = if (save == null && spend == null) null else Plan.Choice(save, spend)
    val p = remember(state, now) { if (now == had) state.plan else state.plan.having(now) }
    Text(if (now != null) "Today you can spend" else "Each day you can spend", color = colors.dim, style = Type.small)
    Text(state.sum(if (now != null) maxOf(p.left, 0) else state.safe), Modifier.padding(bottom = 8.dp), style = Type.total)
    if (now == null) Why(state, 0) { open(Over.Payday) }
    else {
        if (p.comes != null) { Sum("Comes in each month", state.sum(p.comes!!)); if (p.fixed > 0) Sum("Bills", state.sum(-p.fixed)) } else Sum(if (p.saved > 0) "What you have and put aside, less bills" else "What you have, less bills", state.sum(p.rest))
        if (p.save > 0) Sum(if (now.save != null) "Into savings" else "Stays over to save", state.sum(-p.save))
        if (p.extra > 0) Sum("Stays with you", state.sum(-p.extra))
        Sum("Yours to spend each month", state.sum(p.yours), true)
        if (p.began) Text("You started this month, so it counts from the day you began.", color = colors.dim, style = Type.small)
        Sum("Left of it now, for ${if (p.daysLeft == 1L) "today" else "${p.daysLeft} days"}", state.sum(maxOf(p.monthLeft, 0)))
        if (p.spentToday > 0) Sum("Spent today", state.sum(p.spentToday))
        if (p.left < 0) Text("${state.sum(-p.left)} more than today had. " + if (p.next > 0) "From tomorrow it's ${state.sum(p.next)} a day." else "Nothing is left for this month.", Modifier.padding(top = 4.dp), colors.dim, style = Type.small)
    }
    Box(Modifier.padding(top = 14.dp))
    if (now == null) {
        Text("Want some of it to stay? Say how much to save, or how much to spend at most, and this number follows.", Modifier.padding(bottom = 10.dp), style = Type.small)
        BigButton("Choose") { state.start().let { save = it.save } }
    } else {
        Chooser(state, now) { save = it.save; spend = it.spend }
        if (now != had) BigButton("Keep it like this", Modifier.padding(top = 14.dp)) { actions.choose(now); onClose() }
        else TextLink("Open my plan", Modifier.offset(x = (-12).dp).padding(top = 4.dp)) { onClose(); open(Over.Budget) }
    }
}

/** Touched "At this pace": where the number at the end of the month comes from. */
@Composable
internal fun ColumnScope.EndSheet(state: HomeState, open: (Over) -> Unit, onClose: () -> Unit) {
    val p = state.plan; val end = p.atEnd; val day = state.sayDay(p.end).let { if (it == "Today") "tonight" else it }
    if (end == null) {
        Text("Still learning", style = Type.title)
        Text("${state.ahead.learned} of 7 days. After a week of writing things down I know what an ordinary day costs you. Then I can tell you what will be left at the end of the month.", Modifier.padding(top = 6.dp), colors.dim)
    } else {
        Text("Going on like this, on ${day.removePrefix("on ")} you'd have".replace("on tonight", "tonight"), color = colors.dim, style = Type.small)
        Text(state.sum(end), Modifier.padding(bottom = 8.dp), style = Type.total)
        Sum("You have now", state.sum(state.summary.total))
        if (p.pay > 0) Sum("Your pay", "+" + state.sum(p.pay))
        if (p.billsToCome > 0) Sum("Bills until then", state.sum(-p.billsToCome))
        val n = p.daysLeft - 1; if (n > 0) Sum("$n ordinary ${if (n == 1L) "day" else "days"}, about ${state.sum(p.usual ?: 0)} each", state.sum(-(p.ordinary ?: 0)))
        Sum("All you'd have", state.sum(end), true)
        if (p.putAway in 1..end) Sum("Of that in savings", state.sum(p.putAway))
        Text("An ordinary day is what you really spent lately, without bills and big one-offs. It learns by itself.", Modifier.padding(top = 6.dp), colors.dim, style = Type.small)
        if (p.choice != null && p.keeps != null && !state.settings.hidden) Text(p.verdict + ".", Modifier.padding(top = 10.dp), if (p.tight) colors.bad else colors.text, style = Type.strong)
        else if (p.choice == null) TextLink("I want more to stay", Modifier.offset(x = (-12).dp).padding(top = 4.dp)) { onClose(); open(Over.Budget) }
    }
}

/** One section, one slider. Any section, also one of their own, and never needed. */
@Composable
internal fun ColumnScope.CapSheet(state: HomeState, kind: Category, actions: Actions, onClose: () -> Unit) {
    val money = state.book.money; val feel = LocalFeel.current; val p = state.plan; val had = p.limits.find { it.kind == kind }; val usual = state.budget.part(kind)?.usual ?: 0
    val spent = had?.spent ?: state.months.lastOrNull()?.kinds?.find { it.first == kind }?.second ?: 0
    val most = maxOf(usual * 2, (had?.most ?: 0) * 3 / 2, spent * 3 / 2, if (p.yours > 0) p.yours / 2 else 0, 20 * money.one); val step = remember(most) { step(most, money.one) }
    var to by rememberSaveable(kind.name) { mutableLongStateOf(had?.most ?: (maxOf(usual, spent, most / 4) / step * step).coerceAtLeast(step)) }
    Row(verticalAlignment = Alignment.CenterVertically) { Tile(kind.icon); Text(kind.label, Modifier.padding(start = 12.dp).semantics { heading() }, style = Type.title) }
    Text("At most, each month", Modifier.padding(top = 14.dp), colors.dim, style = Type.small)
    Text(state.sum(to), style = Type.total)
    Handle(to.toFloat() / most, { v -> val n = ((most * v.toDouble() / step + 0.5).toLong() * step).coerceIn(step, most); if (n != to) { to = n; feel.tick() } }, Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = "The most for ${kind.label}" })
    if (usual > 0) Sum("You usually spend", state.sum(usual))
    Sum("Spent this month", state.sum(spent))
    Sum(if (to >= spent) "Then left this month" else "Then already over by", state.sum(kotlin.math.abs(to - spent)))
    if (p.yours > 0) { val rest = p.free + (had?.most ?: 0) - to; Sum(if (rest >= 0) "Left for everything else" else "More than you have to spend, by", state.sum(kotlin.math.abs(rest)), true) }
    BigButton(if (had == null) "Set this limit" else "Save", Modifier.padding(top = 14.dp)) { actions.set(Settings.limitKey(kind), to.toString()); onClose() }
    if (had != null) TextLink("No limit for ${kind.label.lowercase()}", Modifier.align(Alignment.CenterHorizontally)) { actions.set(Settings.limitKey(kind), null); onClose() }
}

/** Comes up from below over whatever is open, and goes away with a touch beside it, a pull down or the back key. */
@Composable
internal fun BoxScope.Sheet(what: Any, onClose: () -> Unit, content: @Composable ColumnScope.(() -> Unit) -> Unit) {
    val up = remember(what) { Animatable(0f) }; val scope = rememberCoroutineScope(); var high by remember { mutableIntStateOf(1) }
    LaunchedEffect(what) { up.animateTo(1f, tween(240, easing = Settle)) }
    val leave: () -> Unit = { scope.launch { up.animateTo(0f, tween(170)); onClose() } }
    BackHandler(onBack = leave)
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = up.value }.background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { leave() } }.semantics { contentDescription = "Close" })
    // A card like any other, so that everything on it has its colours.
    OnCard {
    Box(Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.92f), Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().onSizeChanged { high = it.height }.graphicsLayer { translationY = (1 - up.value) * high }.background(colors.ground, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = "More about this" }.navigationBarsPadding(),
        ) {
            // The strip to pull it down with.
            Box(Modifier.fillMaxWidth().pointerInput(Unit) { var sum = 0f; detectVerticalDragGestures(onDragStart = { sum = 0f }) { _, by -> sum += by; if (sum > 40.dp.toPx()) leave() } }.padding(vertical = 11.dp), Alignment.Center) { Box(Modifier.size(38.dp, 4.dp).background(colors.line, CircleShape)) }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(start = Side, end = Side, bottom = 18.dp)) { content(leave) }
        }
    }
    }
}

/** Set up in three questions, one at a time. Afterwards the same page shows how it goes. */
@Composable
internal fun BudgetScreen(state: HomeState, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(if (state.settings.choice == null) 0 else 3) }
    val first = remember { state.settings.choice == null }
    var asking by rememberSaveable { mutableIntStateOf(0) }; var text by rememberSaveable { mutableStateOf("") }
    val begin = remember { state.settings.choice ?: state.start() }
    var save by rememberSaveable { mutableStateOf(begin.save) }; var spend by rememberSaveable { mutableStateOf(begin.spend) }
    var touched by rememberSaveable { mutableStateOf(!first) }
    val money = state.book.money
    // Until they touched it, it goes along with what they said comes in.
    LaunchedEffect(state.plan.rest) { if (!touched) state.start().let { save = it.save; spend = it.spend } }
    if (asking > 0) {
        val n = money.parse(text)
        return AskAmount(
            when (asking) { 1 -> "What comes in each month?"; 2 -> "How much do you want to save each month?"; else -> "How much do you want to spend at most?" }, money, text, { text = it }, "Save",
            { when (asking) { 1 -> { actions.set(Settings.INCOME, n?.takeIf { it > 0 }?.toString()); if (state.settings.paid == app.hishab.core.Payday.Never) actions.set(Settings.PAID, null) }; 2 -> { save = n; touched = true }; else -> { spend = n; touched = true } }; asking = 0 }, { asking = 0 },
            hint = when (asking) { 1 -> "About is fine: your pay, and anything else you can count on."; 2 -> "This much more goes into your savings every month."; else -> "In a month, without rent and other bills." }, enabled = (n ?: 0) > 0,
        )
    }
    fun ask(which: Int, now: Long?) { text = now?.takeIf { it > 0 }?.let(money::toTyped).orEmpty(); asking = which }
    val back: () -> Unit = { if (at in 1..2 && first) at -= 1 else if (at < 3 && !first) at = 3 else onClose() }
    when (at) {
        0 -> Page("What comes in?", "Question 1 of 3", back) {
            val varies = state.settings.paid == app.hishab.core.Payday.Never && state.settings.income == null
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text("Your pay in a month, about. It tells me how much there is to share out.", Modifier.padding(horizontal = Side, vertical = 8.dp))
                Card {
                    Item({ Tile(R.drawable.ic_money_in) }, if (state.plan.comes != null) "About ${state.sum(state.plan.comes!!)} a month" else "The same each month", if (state.plan.comes == null) "Touch to say how much" else if (state.settings.income == null) "Seen from what came in. Touch to change it." else "Touch to change it.", arrow = true, onClick = { ask(1, state.plan.comes) })
                    Item({ Tile(R.drawable.ic_repeat) }, "It's different every time", "Then I go by what you have, and never guess what comes.", tick = varies, onClick = { actions.set(Settings.INCOME, null); actions.set(Settings.PAID, app.hishab.core.Payday.Never.write()) })
                    if (!varies) Item({ Tile(R.drawable.ic_day) }, "Payday", state.settings.paid?.label?.replaceFirstChar(Char::uppercase) ?: "When does it come? You can skip this.", arrow = true, last = true, onClick = { open(Over.Payday) })
                }
            }
            BigButton("Next", Modifier.padding(Side, 12.dp)) { at = 1 }
        }
        1 -> Page("What do you always have to pay?", "Question 2 of 3", back) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text("Rent, internet, a phone plan. These are taken off first, so you never spend the rent by accident.", Modifier.padding(horizontal = Side, vertical = 8.dp))
                Card {
                    state.bills.take(6).forEach { b -> Item({ Tile((b.category ?: Category.BILLS).icon) }, b.name, "", state.sum(b.perMonth), last = false) }
                    if (state.bills.size > 6) Item({ Tile(R.drawable.ic_list) }, "${state.bills.size - 6} more", "", state.sum(state.bills.drop(6).sumOf { it.perMonth }))
                    Another(if (state.bills.isEmpty()) "Add one" else "Add or change one") { open(Over.Bills) }
                }
                Text(if (state.plan.fixed > 0) "Together about ${state.sum(state.plan.fixed)} a month." + (if (state.plan.comes != null) " That leaves ${state.sum(state.plan.rest)}." else "") else "Nothing? That's fine too. You can add them later.", Modifier.padding(horizontal = Side, vertical = 12.dp), colors.dim, style = Type.small)
            }
            BigButton("Next", Modifier.padding(Side, 12.dp)) { at = 2 }
        }
        2 -> {
            val now = Plan.Choice(save, spend); val p = remember(state, now) { state.plan.having(now) }
            Page("What do you want?", if (first) "Question 3 of 3" else "Change it whenever you like", back) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Side)) {
                    Text("Save a bit, spend no more than something, or both. Slide it, and see what it means for today.", Modifier.padding(vertical = 8.dp))
                    Chooser(state, now, { saving -> ask(if (saving) 2 else 3, if (saving) save else spend) }) { save = it.save; spend = it.spend; touched = true }
                    Column(Modifier.padding(top = 18.dp).fillMaxWidth().background(colors.field, BlockShape).padding(16.dp, 14.dp)) {
                        Text("Then you can spend", color = colors.dim, style = Type.small)
                        Row(verticalAlignment = Alignment.Bottom) { Text(state.sum(if (p.left > 0) p.left else p.next), style = Type.total); Text(if (p.left > 0) "today" else "a day, from tomorrow", Modifier.padding(start = 8.dp, bottom = 6.dp), colors.dim) }
                        if (p.save > 0) Text("In a year that's ${state.sum(p.save * 12)} saved.", color = colors.dim, style = Type.small)
                    }
                    if (!first) TextLink("What comes in and bills", Modifier.offset(x = (-12).dp).padding(top = 6.dp)) { at = 0 }
                }
                BigButton(if (first) "Use this" else "Save", Modifier.padding(Side, 12.dp)) { actions.choose(now); at = 3 }
            }
        }
        else -> Running(state, actions, open, { state.settings.choice?.let { save = it.save; spend = it.spend }; at = 2 }, onClose)
    }
}

@Composable
private fun Running(state: HomeState, actions: Actions, open: (Over) -> Unit, onChange: () -> Unit, onClose: () -> Unit) {
    val p = state.plan
    val month = state.today.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
    Page("Your plan", "$month, ${if (p.daysLeft == 1L) "the last day" else "${p.daysLeft} days to go"}", onClose) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if ("tip.plan" !in state.settings.no && p.choice != null) item {
                Notice(R.drawable.ic_check, "That's all there is to do", detail = "Just write down what you spend. “You can spend” on the first page changes by itself: a cheap day makes the next ones roomier, a dear one tighter." + if (p.save > 0) " When money comes in, I ask if I should put ${state.sum(p.save)} aside." else "") { Chips(Modifier.padding(start = 48.dp, top = 10.dp)) { Small("Okay", true) { actions.turnDown("tip.plan") } } }
            }
            item {
                Column(Modifier.padding(start = Side, end = Side, top = 10.dp)) {
                    Standing(state)
                    Text(if (p.left >= 0) "${state.sum(p.left)} of it is for today." else "Today is ${state.sum(-p.left)} over. " + if (p.next > 0) "From tomorrow it's ${state.sum(p.next)} a day." else "Nothing is left for this month.", Modifier.padding(top = 4.dp), colors.dim, style = Type.small)
                    Chips(Modifier.padding(top = 12.dp)) { Small("Change it", true, onClick = onChange); Small("Stop using it") { actions.choose(null); actions.turnDown("budget"); onClose() } }
                }
            }
            if (p.comes != null) item { Section("Where it goes each month") {
                val parts = listOf("Bills" to p.fixed, "Savings" to p.save, "Yours to spend" to p.yours, "Stays with you" to p.extra).filter { it.second > 0 }
                Column(Modifier.padding(horizontal = Side)) {
                    if (!state.settings.hidden) PartsBar(parts.map { it.second }, Modifier.padding(bottom = 8.dp))
                    val shades = colors.shades.map { it.first }
                    parts.forEachIndexed { i, (name, n) -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(12.dp).background(shades[minOf(i, shades.lastIndex)], CircleShape)); Text(name, Modifier.weight(1f).padding(start = 10.dp), style = Type.small); Text(state.sum(n), style = Type.small) } }
                }
            } }
            if (p.save > 0) item { Section("Savings") {
                Column(Modifier.padding(horizontal = Side)) {
                    Text(if (p.toSave == 0L) "${state.sum(p.saved)} added this month. Done!" else "${state.sum(maxOf(p.saved, 0))} of ${state.sum(p.saveNow)} added this month", style = Type.strong)
                    Used(maxOf(p.saved, 0), maxOf(p.saveNow, 1), null, false, Modifier.padding(vertical = 4.dp))
                    Text("Only what you add this month counts, not what was there before." + if (p.began) " You started this month, so it's a smaller part." else "", color = colors.dim, style = Type.small)
                    Chips(Modifier.padding(top = 10.dp)) { Small("Move money to savings", p.toSave > 0) { open(Over.PutAside()) } }
                }
            } }
            item { Section("Limits", action = (if (p.limits.isEmpty()) "Set one" else "All") to { open(Over.Limits) }) {
                if (p.limits.isEmpty()) Text("Only if you want: the most for food, fun or any other section.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small)
                else p.limits.sortedBy { it.left }.take(3).forEach { l -> LimitRow(state, l) { open(Over.Cap(l.kind.name)) } }
            } }
            item { TakeIt(state, actions) }
            val advice = if (state.settings.hidden || p.choice == null) emptyList() else state.budget.advice
            if (advice.isNotEmpty()) item { Section("Where to go slower") { advice.forEach { a -> Item({ Tile(a.kind.icon) }, a.title, a.what, last = a == advice.last()) } } }
            item { SavingFor(state, actions, open) }
            // Things that come back again and again are the easiest to skip.
            val habits = state.insights.filter { it.key.startsWith("small ") || it.key.startsWith("subs ") }.take(3)
            if (habits.isNotEmpty() && !state.settings.hidden) item { Section("Easy to save on") { habits.forEach { h -> Item({ Tile(h.category?.icon ?: R.drawable.ic_bulb) }, h.title, listOfNotNull(h.detail, h.tip).joinToString(" "), last = h == habits.last()) } } }
            item { Section("How it works") { Text("What comes in, less your bills, less what you save, is yours to spend. That is shared over the days that are left, so today's number changes with what you spend. It starts fresh on the first of each month.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small); TextLink("More about it", Modifier.padding(start = 6.dp)) { open(Over.Guide) } } }
        }
    }
}

/** The most for a section. Any of them, none of them. */
@Composable
internal fun LimitsScreen(state: HomeState, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val p = state.plan
    Page("Limits", "Only where you want one. Everything else stays free.", onClose) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (p.limits.isNotEmpty()) item { Section("This month") {
                p.limits.forEach { l -> LimitRow(state, l) { open(Over.Cap(l.kind.name)) } }
                if (p.choice != null || p.comes != null) Row(Modifier.fillMaxWidth().padding(horizontal = Side, vertical = 8.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    Tile(R.drawable.ic_other)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Row { Text("Everything else", Modifier.weight(1f), style = Type.strong); Text(if (p.free >= p.freeSpent) "${state.sum(p.free - p.freeSpent)} left" else "${state.sum(p.freeSpent - p.free)} over", color = if (p.free < p.freeSpent) colors.bad else colors.text, style = Type.strong) }
                        if (p.free > 0) Used(p.freeSpent, p.free, null, p.freeSpent > p.free, Modifier.padding(vertical = 2.dp))
                        Text(if (p.free < 0) "Your limits are ${state.sum(-p.free)} more than you have to spend" else "${state.sum(p.freeSpent)} of ${state.sum(p.free)}", color = colors.dim, style = Type.small)
                    }
                }
            } }
            item { TakeIt(state, actions) }
            val rest = state.book.kinds.filter { k -> k.base != Category.BILLS && p.limits.none { it.kind == k } }
            if (rest.isNotEmpty()) item { Section(if (p.limits.isEmpty()) "Pick a section" else "Add another") {
                rest.forEach { k -> val usual = state.budget.part(k)?.usual ?: 0; Item({ Tile(k.icon) }, k.label, if (usual > 0) "Usually about ${state.sum(usual)} a month" else "No limit", arrow = true, last = k == rest.last(), onClick = { open(Over.Cap(k.name)) }) }
            } }
            item { Text("You can also just type it: “limit food to ${app.hishab.core.Currencies.example(state.book.money.code)}00”.", Modifier.padding(horizontal = Side, vertical = 14.dp), colors.dim, style = Type.small) }
        }
    }
}
