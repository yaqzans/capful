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
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val fit = if (p.short > 0) p.verdict + "." else if (c.both) "Both fit" + (if (p.extra > 0) ", and ${f(p.extra)} is left over." else ".") else if (c.save == null && p.save > 0) "${f(p.save)} stays over to save." else ""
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
        Text("left until ${p.end.dayOfMonth} ${p.end.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)}", Modifier.padding(start = 8.dp, bottom = 3.dp), colors.dim, style = Type.small)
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

/** Comes in, less bills, is what there is to split. Touch one to change it. */
@Composable
private fun Equation(state: HomeState, p: Plan, onIncome: () -> Unit, onBills: () -> Unit) {
    val f = { n: Long -> if (state.settings.hidden) "•••" else state.book.money.plain(n.let { if (it >= 10 * state.book.money.one) it / state.book.money.one * state.book.money.one else it }) }
    @Composable fun cell(label: String, amount: Long, modifier: Modifier, strong: Boolean = false, onClick: (() -> Unit)? = null) = Column(modifier.then(if (onClick != null) Modifier.tap(label = "Change it", onClick = onClick) else Modifier).padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text(label, color = colors.dim, style = Type.small, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(10.sp, Type.small.fontSize, 0.5.sp)); if (onClick != null && roomy()) Picture(R.drawable.ic_pencil, colors.dim, Modifier.padding(start = 4.dp), 12.dp) }
        Text(f(amount), style = if (strong) Type.glance else Type.card, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(12.sp, (if (strong) Type.glance else Type.card).fontSize, 1.sp))
    }
    val bills = if (p.comes != null) p.fixed else p.toCarry
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        cell(if (p.comes != null) "Comes in" else "You have", p.comes ?: (p.rest + bills), Modifier.weight(1f), onClick = onIncome); Text("−", color = colors.dim, style = Type.glance)
        cell("Bills", bills, Modifier.weight(0.85f), onClick = onBills); Text("=", color = colors.dim, style = Type.glance)
        cell("To split", p.rest, Modifier.weight(1.1f), true)
    }
}

/** One slider for everything there is to split: this side is saved, that side is spent, and what each comes to is right under it. */
@Composable
private fun Split(state: HomeState, p: Plan, high: androidx.compose.ui.unit.Dp = 118.dp, onType: ((Boolean) -> Unit)? = null, onChange: (Plan.Choice) -> Unit) {
    val most = maxOf(p.rest, 1); val step = remember(most) { step(most, state.book.money.one) }; val feel = LocalFeel.current
    val now by rememberUpdatedState(p); val change by rememberUpdatedState(onChange); val c = colors
    // Spending has the colour of "You can spend" on the first page. Saving has the most colourful one that still stands out from that, from the page and from the handle.
    val (spendGround, spendInk) = c.calm[0]
    val (saveGround, saveInk) = remember(c) { (c.shades + c.calm).filter { (g, _) -> minOf(away(g, spendGround), away(g, c.touch), away(g, c.ground)) > 0.12f }.maxByOrNull { colour(it.first) } ?: c.calm[1 % c.calm.size] }
    fun to(part: Float) { val n = ((most * part.toDouble() / step + 0.5).toLong() * step).coerceIn(0, most); if (n != now.save || now.extra > 0) { if (n != now.save) feel.tick(); change(Plan.Choice(save = n)) } }
    val saved = (p.save * 100 / most).toInt(); val spent = (p.yours * 100 / most).toInt().let { if (p.extra == 0L) 100 - saved else it }
    @Composable fun side(ground: Color, ink: Color, icon: Int, percent: Int, wide: androidx.compose.ui.unit.Dp, modifier: Modifier) = Box(modifier.width(wide + 17.dp).height(high - 14.dp).background(ground, RoundedCornerShape(20.dp)), Alignment.Center) {
        if (wide > 66.dp) Column(horizontalAlignment = Alignment.CenterHorizontally) { Picture(icon, ink, size = 30.dp); Text("$percent%", Modifier.padding(top = 4.dp), ink, style = Type.strong, maxLines = 1) }
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(high).semantics { contentDescription = "How much to save each month"; progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(p.save.toFloat() / most, 0f..1f); setProgress { to(it.coerceIn(0f, 1f)); true } }
            .pointerInput(most) { detectTapGestures { to(((it.x - 17.dp.toPx()) / (size.width - 34.dp.toPx())).coerceIn(0f, 1f)) } }
            .pointerInput(most) { detectHorizontalDragGestures { e, _ -> e.consume(); to(((e.position.x - 17.dp.toPx()) / (size.width - 34.dp.toPx())).coerceIn(0f, 1f)) } },
        Alignment.CenterStart,
    ) {
        val room = maxWidth - 34.dp; val at = room * (p.save.toFloat() / most)
        Box(Modifier.fillMaxWidth().height(high - 14.dp).background(c.soft, RoundedCornerShape(20.dp)))
        side(spendGround, spendInk, R.drawable.ic_shopping, spent, room * (p.yours.toFloat() / most), Modifier.align(Alignment.CenterEnd))
        side(saveGround, saveInk, R.drawable.ic_savings, saved, at, Modifier)
        Row(Modifier.offset(x = at).size(34.dp, high).background(c.edge, RoundedCornerShape(15.dp)).padding(1.5.dp).background(c.touch, RoundedCornerShape(13.5.dp)), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            repeat(2) { Box(Modifier.size(2.dp, 26.dp).background(c.onTouch, CircleShape)) }
        }
    }
    // What each side is, in the same colour: a month, and what that means.
    @Composable fun box(label: String, amount: Long, small: Long, per: String, ground: Color, ink: Color, saving: Boolean, modifier: Modifier) = Column(
        modifier.then(if (onType != null) Modifier.tap(label = "Type it", give = 0.02f) { onType(saving) } else Modifier).background(ground, BlockShape).padding(14.dp, 12.dp).semantics(mergeDescendants = true) {},
    ) {
        Text(label, color = ink, style = Type.strong)
        Text(state.sum(amount), Modifier.padding(top = 2.dp), ink, style = Type.glance, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(13.sp, Type.glance.fontSize, 1.sp))
        Text("a month", color = ink, style = Type.small)
        Box(Modifier.padding(vertical = 9.dp).fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.25f)))
        Text(state.sum(small), color = ink, style = Type.card, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(12.sp, Type.card.fontSize, 1.sp))
        Text(per, color = ink, style = Type.small)
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
        box("You save", p.save, p.save * 12, "a year", saveGround, saveInk, true, Modifier.weight(1f)); box("You spend", p.yours, p.even, "a day", spendGround, spendInk, false, Modifier.weight(1f))
    }
    if (p.extra > 0) Row(Modifier.fillMaxWidth().padding(top = 8.dp).background(c.soft, BlockShape).padding(14.dp, 11.dp), Arrangement.SpaceBetween) { Text("Left over", style = Type.strong); Text(state.sum(p.extra), style = Type.strong) }
}

/** What helps to choose: what they do now, and when the thing they save for is there. */
@Composable
private fun Helps(state: HomeState, p: Plan) {
    val b = state.budget; val now = if (b.ready) b.parts.filter { it.kind.base != Category.BILLS }.sumOf { it.usual } else 0
    val goal = state.goals.firstOrNull { it.saved(state.entries, state.shelves) < it.amount }
    val there = goal?.takeIf { p.save > 0 }?.let { app.hishab.core.Goal.ready(it.amount - it.saved(state.entries, state.shelves), p.save, state.today) }
    if (now <= 0 && goal == null) return
    Card(Modifier.padding(top = 12.dp)) {
        if (now > 0) Item({ colors.calm[0].let { (g, i) -> Tile(R.drawable.ic_shopping, ground = g, color = i) } }, "You spend now", "", "${state.sum(now / 30)} a day", last = goal == null)
        if (goal != null) Item({ Tile(R.drawable.ic_own_star) }, goal.name, "", there?.let { "there ${state.said(it)}" } ?: "nothing saved", last = true)
    }
}

/** What to begin with when nothing was chosen: about what they could do anyway. */
private fun HomeState.start(): Plan.Choice {
    val r = plan.rest; val st = step(maxOf(r, 10 * book.money.one), book.money.one); val want = if (budget.ready && budget.easy in 1..r) budget.easy else r / 10
    return Plan.Choice(save = want / st * st)
}

/** Touched "You can spend": what today has, and the bar it hangs on. */
@Composable
internal fun ColumnScope.SpendSheet(state: HomeState, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val had = state.settings.choice
    var save by rememberSaveable(had) { mutableStateOf(had?.save) }; var spend by rememberSaveable(had) { mutableStateOf(had?.spend) }
    val now = if (save == null && spend == null) Plan.Choice(save = 0) else Plan.Choice(save, spend); val changed = now != had && (had != null || save != null)
    val p = remember(state, now) { state.plan.having(now) }
    if (had != null) {
        Text("Left today", color = colors.dim, style = Type.small)
        Text(state.sum(maxOf(p.left, 0)), Modifier.padding(bottom = 14.dp), style = Type.total, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(20.sp, Type.total.fontSize, 2.sp))
    }
    Split(state, p, 92.dp) { save = it.save; spend = it.spend }
    if (changed) BigButton("Keep it like this", Modifier.padding(top = 16.dp)) { actions.choose(now); onClose() }
    else TextLink("Open my plan", Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)) { onClose(); open(Over.Budget) }
}

/** Touched "At this pace": where the number at the end of the month comes from. */
@Composable
internal fun ColumnScope.EndSheet(state: HomeState, open: (Over) -> Unit, onClose: () -> Unit) {
    val p = state.plan; val end = p.atEnd; val day = state.sayDay(p.end).let { if (it == "Today") "tonight" else it }
    if (end == null) {
        Text("Still learning", style = Type.title)
        Used(state.ahead.learned.toLong(), 7, null, false, Modifier.padding(top = 10.dp, bottom = 6.dp))
        Text((7 - state.ahead.learned).coerceAtLeast(1).let { "$it more ${if (it == 1) "day" else "days"}, then this shows what will be left." }, color = colors.dim, style = Type.small)
    } else {
        Text("Left on ${day.removePrefix("on ")}, at this pace".replace("on tonight", "tonight"), color = colors.dim, style = Type.small)
        Text(state.sum(end), Modifier.padding(bottom = 8.dp), style = Type.total, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(20.sp, Type.total.fontSize, 2.sp))
        Sum("You have now", state.sum(state.summary.total))
        if (p.pay > 0) Sum("Your pay", "+" + state.sum(p.pay))
        if (p.billsToCome > 0) Sum("Bills until then", state.sum(-p.billsToCome))
        val n = p.daysLeft - 1; if (n > 0) Sum("$n ordinary ${if (n == 1L) "day" else "days"}, about ${state.sum(p.usual ?: 0)} each", state.sum(-(p.ordinary ?: 0)))
        Sum("All you'd have", state.sum(end), true)
        if (p.putAway in 1..end) Sum("Of that in savings", state.sum(p.putAway))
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
    Text(state.sum(to), style = Type.total, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(20.sp, Type.total.fontSize, 2.sp))
    Handle(to.toFloat() / most, { v -> val n = ((most * v.toDouble() / step + 0.5).toLong() * step).coerceIn(step, most); if (n != to) { to = n; feel.tick() } }, Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = "The most for ${kind.label}" })
    if (usual > 0) Sum("You usually spend", state.sum(usual))
    Sum("Spent this month", state.sum(spent))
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
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = up.value }.background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f)).pointerInput(Unit) { detectTapGestures { leave() } })
    // For whoever has the screen read aloud: always above what came up, so it can be touched.
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(48.dp).tap(give = 0f, onClick = leave).semantics { contentDescription = "Close" })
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
            { when (asking) { 1 -> { actions.set(Settings.INCOME, n?.takeIf { it > 0 }?.toString()); if (state.settings.paid == app.hishab.core.Payday.Never) actions.set(Settings.PAID, null) }; else -> { val c = state.plan.having(Plan.Choice(save, spend)).let { p -> p.split(asking == 2, n ?: 0).let { c -> if (c.save!! + c.spend!! >= p.rest) Plan.Choice(save = c.save) else c } }; save = c.save; spend = c.spend; touched = true } }; asking = 0 }, { asking = 0 },
            hint = when (asking) { 1 -> "About is fine: your pay, and anything else you can count on."; 2 -> "This much more goes into your savings every month."; else -> "In a month, without rent and other bills." }, enabled = (n ?: 0) > 0,
        )
    }
    fun ask(which: Int, now: Long?) { text = now?.takeIf { it > 0 }?.let(money::toTyped).orEmpty(); asking = which }
    val back: () -> Unit = { if (at in 1..2 && first) at -= 1 else onClose() }
    when (at) {
        0 -> Page("What comes in?", "1 of 3", back) {
            val varies = state.settings.paid == app.hishab.core.Payday.Never && state.settings.income == null
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Card {
                Item({ Tile(R.drawable.ic_money_in) }, state.plan.comes?.let { "${state.sum(it)} a month" } ?: "The same each month", if (state.plan.comes == null) "How much?" else "", arrow = true, onClick = { ask(1, state.plan.comes) })
                Item({ Tile(R.drawable.ic_repeat) }, "It's different every time", tick = varies, onClick = { actions.set(Settings.INCOME, null); actions.set(Settings.PAID, app.hishab.core.Payday.Never.write()) })
                if (!varies) Item({ Tile(R.drawable.ic_day) }, "Payday", state.settings.paid?.label?.replaceFirstChar(Char::uppercase) ?: "Pick the day", arrow = true, last = true, onClick = { open(Over.Payday) })
            } }
            BigButton("Next", Modifier.padding(Side, 12.dp)) { at = 1 }
        }
        1 -> Page("What do you always pay?", "2 of 3", back) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Card {
                state.bills.take(6).forEach { b -> Item({ Tile((b.category ?: Category.BILLS).icon) }, b.name, "", state.sum(b.perMonth)) }
                if (state.bills.size > 6) Item({ Tile(R.drawable.ic_list) }, "${state.bills.size - 6} more", "", state.sum(state.bills.drop(6).sumOf { it.perMonth }))
                Another(if (state.bills.isEmpty()) "Rent, internet, phone" else "Add or change one") { open(Over.Bills) }
            } }
            BigButton(if (state.bills.isEmpty()) "Nothing" else "Next", Modifier.padding(Side, 12.dp)) { at = 2 }
        }
        2 -> {
            val now = Plan.Choice(save, spend); val p = remember(state, now) { state.plan.having(now) }
            Page("Save or spend?", "3 of 3", back) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Column(Modifier.padding(horizontal = Side)) {
                    Equation(state, p, { ask(1, state.plan.comes) }) { open(Over.Bills) }
                    Box(Modifier.height(12.dp))
                    Split(state, p, 132.dp, { saving -> ask(if (saving) 2 else 3, if (saving) p.save else p.yours) }) { save = it.save; spend = it.spend; touched = true }
                    }
                    Helps(state, p)
                }
                BigButton("Use this", Modifier.padding(Side, 12.dp)) { actions.choose(now); at = 3 }
            }
        }
        else -> Running(state, actions, open, { ask(1, state.plan.comes) }, onClose)
    }
}

/** The month from top to bottom: what comes in, the bills, and the bar for the rest. */
@Composable
private fun Running(state: HomeState, actions: Actions, open: (Over) -> Unit, onIncome: () -> Unit, onClose: () -> Unit) {
    val had = state.settings.choice ?: Plan.Choice(save = 0)
    var save by rememberSaveable(had) { mutableStateOf(had.save) }; var spend by rememberSaveable(had) { mutableStateOf(had.spend) }
    val now = Plan.Choice(save, spend); val p = remember(state, now) { state.plan.having(now) }; val kept = state.plan
    Page("Your plan", state.today.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH), onClose) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Column(Modifier.padding(start = Side, end = Side, top = 10.dp, bottom = 4.dp)) { Standing(state) } }
            item { Section("Each month") {
                Column(Modifier.padding(horizontal = Side)) {
                    Equation(state, p, onIncome) { open(Over.Bills) }
                    Box(Modifier.height(10.dp))
                    Split(state, p) { save = it.save; spend = it.spend }
                    if (now != had) BigButton("Keep it like this", Modifier.padding(top = 14.dp)) { actions.choose(now) }
                }
            } }
            if (kept.save > 0) item { Section("Saved this month") {
                Column(Modifier.padding(horizontal = Side)) {
                    Text("${state.sum(maxOf(kept.saved, 0))} of ${state.sum(kept.saveNow)}", style = Type.strong)
                    Used(maxOf(kept.saved, 0), maxOf(kept.saveNow, 1), null, false, Modifier.padding(vertical = 4.dp))
                    Chips(Modifier.padding(top = 8.dp)) { Small("Move money to savings", kept.toSave > 0) { open(Over.PutAside()) } }
                }
            } }
            item { Section("Limits", action = (if (kept.limits.isEmpty()) "Set one" else "All") to { open(Over.Limits) }) { kept.limits.sortedBy { it.left }.take(3).forEach { l -> LimitRow(state, l) { open(Over.Cap(l.kind.name)) } } } }
            item { TakeIt(state, actions) }
            val advice = if (state.settings.hidden || kept.choice == null) emptyList() else state.budget.advice
            if (advice.isNotEmpty()) item { Section("Where to go slower") { advice.forEach { a -> Item({ Tile(a.kind.icon) }, a.title, a.what, last = a == advice.last()) } } }
            item { SavingFor(state, actions, open) }
            // Things that come back again and again are the easiest to skip.
            val habits = state.insights.filter { it.key.startsWith("small ") || it.key.startsWith("subs ") }.take(3)
            if (habits.isNotEmpty() && !state.settings.hidden) item { Section("Easy to save on") { habits.forEach { h -> Item({ Tile(h.category?.icon ?: R.drawable.ic_bulb) }, h.title, listOfNotNull(h.detail, h.tip).joinToString(" "), last = h == habits.last()) } } }
            item { Row(Modifier.fillMaxWidth().padding(horizontal = Side - 12.dp, vertical = 10.dp), Arrangement.SpaceBetween) { TextLink("How it works") { open(Over.Guide) }; TextLink("Stop using it", color = colors.dim) { actions.choose(null); actions.turnDown("budget"); onClose() } } }
        }
    }
}

/** The most for a section. Any of them, none of them. */
@Composable
internal fun LimitsScreen(state: HomeState, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val p = state.plan
    Page("Limits", "Only where you want one", onClose) {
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
        }
    }
}
