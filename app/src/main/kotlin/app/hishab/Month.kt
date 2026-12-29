package app.hishab

import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.selected
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.hishab.core.Currencies
import app.hishab.core.Ahead
import app.hishab.core.Kind
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Everything you have, on any day: drag back to see what was, or ahead to see what will be left after the bills. */
@Composable
internal fun MonthTop(state: HomeState, graph: Boolean, onHide: () -> Unit, onSettings: () -> Unit) {
    val money = state.book.money
    val hidden = state.settings.hidden
    // Four weeks further back for every step past the left edge.
    var back by remember(state.today) { mutableIntStateOf(0) }
    val days = remember(state.ahead, back) { if (back == 0) state.ahead.days else state.ahead.before(back).ifEmpty { state.ahead.days } }
    val now = days.indexOfFirst { it.date == state.today }.let { if (it < 0) days.lastIndex else it }
    val older = remember(state.ahead, back) { state.ahead.before(back + 1).isNotEmpty() }
    var held by remember { mutableStateOf(false) }
    // Counted from today, so a new day or a new entry doesn't move it somewhere else.
    var from by remember(state.today) { mutableIntStateOf(0) }
    val at = (now + from).coerceIn(0, days.lastIndex)
    val scope = rememberCoroutineScope()
    val day = days[at]
    val today = back == 0 && at == now
    val earlier = { back += 1; from = 0 }
    // Staying at the edge goes on to the weeks before, and at the other edge back again.
    LaunchedEffect(at, back, held) {
        if (held && at == 0 && older) { delay(650); earlier() }
        else if (held && back > 0 && at == days.lastIndex) { delay(900); back -= 1; from = if (back == 0) -state.ahead.days.indexOfFirst { it.date == state.today } else -27 }
    }
    Column(Modifier.fillMaxWidth().background(colors.hero).statusBarsPadding()) {
        Row(Modifier.padding(start = Side, end = 6.dp, top = 6.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (today) "Today" else state.sayDay(day.date), Modifier.weight(1f).semantics { heading() }, colors.onHero, style = Type.strong)
            if (at == 0 && older && !today) IconButton(R.drawable.ic_back, "Earlier weeks", color = colors.heroDim, onClick = earlier)
            if (!today) Box(Modifier.tap { if (back > 0) { back = 0; from = 0 } else scope.launch { animate(from.toFloat(), 0f, animationSpec = tween(260, easing = Settle)) { v, _ -> from = v.roundToInt() } } }.background(colors.heroDeep, ControlShape).heightIn(min = 44.dp).padding(horizontal = 16.dp), Alignment.Center) { Text("Back to today", color = colors.onHero, style = Type.small.copy(fontWeight = Type.strong.fontWeight)) }
            else {
                IconButton(if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye, if (hidden) "Show my money" else "Hide my money", color = colors.heroDim, onClick = onHide)
                IconButton(R.drawable.ic_tune, "Settings", color = colors.heroDim, onClick = onSettings)
            }
        }
        Column(Modifier.padding(start = Side, end = Side, top = 2.dp)) {
            // While the finger is on it, last month is there to hold it against.
            val month = if (held && !hidden && back == 0) state.ahead.then(day.date.minusMonths(1)) else null
            Text((if (today) "You have" else if (back > 0 || at < now) "You had" else "You'd have") + (month?.let { ". A month before: ${(if (it < 0) "−" else "") + money.plain(abs(it) / money.one * money.one)}" } ?: ""), color = colors.heroDim, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // One size for every day, so nothing jumps while dragging.
            val longest = remember(days) { days.maxOf { money.plain(it.total).length + if (it.total < 0) 1 else 0 } }
            AnimatedContent(hidden, transitionSpec = { (fadeIn(tween(260, 60)) + scaleIn(tween(260, 60), 0.94f, TransformOrigin(0f, 0.5f))) togetherWith (fadeOut(tween(150)) + scaleOut(tween(150), 0.97f, TransformOrigin(0f, 0.5f))) using null }, label = "hide") { dots -> if (dots) Text(HIDDEN, color = colors.onHero, style = Type.total)
            else {
                // Rolls when money moves, but follows the finger at once.
                val total = if (today) rolling(day.total, money.one) else day.total / money.one * money.one
                Amount((if (total < 0) "−" else "") + money.plain(total), money, style = Type.total, room = longest, color = colors.onHero, symbol = colors.heroDim)
            } }
            Text(under(state, day, if (back > 0) -1 else at - now), Modifier.padding(top = 3.dp), colors.heroDim, style = Type.small, maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, Type.small.fontSize, 0.5.sp), overflow = TextOverflow.Ellipsis)
        }
        if (graph && days.size > 1) {
            MonthGraph(state, days, now, at, { held = it }, before = held && !hidden && back == 0) { from = it - now }
            // What was spent today is one touch away on "Spent". For another day this is the only place to see it.
            Box(Modifier.animateContentSize(tween(180, easing = Settle))) { if (!today) Strip(state, day) else Box(Modifier.fillMaxWidth().height(10.dp)) }
        } else Box(Modifier.height(20.dp))
    }
}

internal fun under(state: HomeState, day: Ahead.Day, from: Int): String {
    if (state.settings.hidden) return " "
    val money = state.book.money
    return when {
        from < 0 -> if (day.spent > 0) "${money.format(day.spent)} spent that day" + state.ahead.times(day).let { if (it >= 2) ", $it times an ordinary one" else "" } else "Nothing spent that day"
        from > 0 -> if (state.ahead.everyday > 0) {
            // With a budget: what keeping to it would leave on that day.
            val more = if (state.settings.choice != null) (state.ahead.everyday - state.plan.day) * from / money.one * money.one else 0
            if (more > 0) "Keeping to your plan you'd have ${money.format(more)} more by then" else "After bills, and about ${money.format(state.ahead.everyday / money.one * money.one)} a day"
        } else "After the bills on your list"
        state.ahead.empty != null -> "At this pace it runs out ${state.sayDay(state.ahead.empty!!).let { if (it == "Tomorrow") "tomorrow" else "around $it" }}"
        state.settings.choice != null -> state.plan.verdict
        else -> {
            val change = state.summary.monthIncome - state.summary.monthSpending
            // Loans and held money change the total without being earned or spent.
            if (change == 0L) (if (state.summary.monthChange == 0L) "The same as at the start of the month" else if (state.summary.monthSpending == 0L) "Nothing spent this month" else "As much came in as you spent this month") else "${if (change > 0) "Up" else "Down"} ${money.format(abs(change))} this month"
        }
    }
}

@Composable
internal fun MonthGraph(state: HomeState, days: List<Ahead.Day>, now: Int, at: Int, onHold: (Boolean) -> Unit, before: Boolean = false, onPick: (Int) -> Unit) {
    val feel = LocalFeel.current
    val c = colors
    // A new owner has little to look back on, so there is only a week of room for it instead of a big empty space.
    val empty = maxOf(0, 6 - now)
    val slots = days.size + empty
    val shown by rememberUpdatedState(at)
    val pick by rememberUpdatedState(onPick)
    fun choose(x: Float, width: Int) {
        val to = ((x / width * slots).toInt() - empty).coerceIn(0, days.lastIndex)
        if (to != shown) { if (to == now || to == 0 || to == days.lastIndex || days[to].coming.any { it.amount > 0 }) feel.stop() else feel.tick(); pick(to) }
    }
    val plan = remember(days, empty) { Plan(days, empty) }
    Box(
        Modifier.padding(top = 10.dp).fillMaxWidth().height(186.dp)
            .semantics {
                contentDescription = "Any day of the month"
                stateDescription = state.sayDay(days[at].date)
                progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..days.lastIndex.toFloat(), days.size - 2)
                setProgress { pick(it.roundToInt().coerceIn(0, days.lastIndex)); true }
            }
            .pointerInput(slots) { detectTapGestures { choose(it.x, size.width) } }
            .pointerInput(slots) { detectHorizontalDragGestures({ onHold(true); choose(it.x, size.width) }, { onHold(false) }, { onHold(false) }) { change, _ -> change.consume(); choose(change.position.x, size.width) } },
    ) {
        // Everything that stays the same while dragging is drawn once and kept. Only the handle moves.
        Lines(days, now, empty, state.ahead.dear)
        // The first days there is hardly a line yet. It says what is going to be here instead of leaving a hole.
        if (now < 2 && at == now && roomy()) Text("Your line starts here and grows with every day.", Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = Side).width(176.dp), colors.heroDim, style = Type.small, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        // Last month's line comes up while dragging, and only when it fits on the same scale.
        val then = remember(days, state.ahead) { days.map { state.ahead.then(it.date.minusMonths(1)) } }
        val faint by animateFloatAsState(if (before && plan.fits(then)) 1f else 0f, tween(220), label = "before")
        if (faint > 0f) Canvas(Modifier.fillMaxSize()) {
            val path = Path(); var on = false
            then.forEachIndexed { i, t -> if (t == null) on = false else { val x = plan.x(i, size.width); val y = plan.at(t, this); if (on) path.lineTo(x, y) else path.moveTo(x, y); on = true } }
            clipRect(top = 2.dp.toPx(), bottom = size.height - 30.dp.toPx()) { drawPath(path, c.heroDim, alpha = faint, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Butt, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 4.dp.toPx())))) }
        }
        Canvas(Modifier.fillMaxSize()) {
            val here = plan.x(at, size.width)
            val up = plan.y(at, this)
            val wide = 3.dp.toPx()
            val light = c.edge
            plan.bar(this, at, c.touch)
            drawRect(c.touch, Offset(here - wide / 2, 4.dp.toPx()), Size(wide, size.height - 4.dp.toPx()))
            // The money line and the handle meet in a ring.
            drawCircle(light, 7.dp.toPx(), Offset(here, up))
            drawCircle(c.touch, 5.5.dp.toPx(), Offset(here, up))
            val knob = Size(30.dp.toPx(), 46.dp.toPx())
            val corner = Offset((here - knob.width / 2).coerceIn(3.dp.toPx(), size.width - knob.width - 3.dp.toPx()), size.height - 78.dp.toPx())
            val round = CornerRadius(14.dp.toPx())
            val edge = 1.5.dp.toPx()
            drawRoundRect(light, corner - Offset(edge, edge), Size(knob.width + 2 * edge, knob.height + 2 * edge), CornerRadius(14.dp.toPx() + edge))
            drawRoundRect(c.touch, corner, knob, round)
            for (side in listOf(-3, 3)) drawRoundRect(c.onTouch, Offset(corner.x + knob.width / 2 + side.dp.toPx() - 1.dp.toPx(), corner.y + 15.dp.toPx()), Size(2.dp.toPx(), 16.dp.toPx()), CornerRadius(1.dp.toPx()))
        }
    }
}

/** Where the total and the bars are. The same for the graph and for the handle on it. */
private class Plan(private val days: List<Ahead.Day>, private val empty: Int) {
    private val low = days.minOf { it.total }
    private val span = (days.maxOf { it.total } - low).toFloat().coerceAtLeast(1f)
    // The bills can be a hundred times a coffee, and both should be visible.
    private val most = sqrt(days.maxOf { it.spent }.coerceAtLeast(1).toFloat())

    fun x(i: Int, width: Float) = (i + empty + 0.5f) * (width / (days.size + empty))
    fun y(i: Int, unit: Density) = with(unit) { 16.dp.toPx() + (1 - (days[i].total - low) / span) * 78.dp.toPx() }
    fun at(total: Long, unit: Density) = with(unit) { 16.dp.toPx() + (1 - (total - low) / span) * 78.dp.toPx() }
    /** Whether most of another line can be seen next to this one. */
    fun fits(other: List<Long?>) = other.count { it != null } >= 8 && other.filterNotNull().let { all -> all.count { it >= low - span * 0.6f && it <= low + span * 1.15f } * 10 >= all.size * 7 }
    /** Where zero is, when the line goes through it. */
    fun zero(unit: Density): Float? = with(unit) { if (low < 0 && low + span > 0) 16.dp.toPx() + (1 + low / span) * 78.dp.toPx() else null }
    fun bar(draw: DrawScope, i: Int, color: Color) = with(draw) {
        val spent = days[i].spent
        val tall = if (spent == 0L) 3.dp.toPx() else 6.dp.toPx() + sqrt(spent.toFloat()) / most * 56.dp.toPx()
        val wide = minOf(size.width / (days.size + empty) - 2.4.dp.toPx(), 14.dp.toPx())
        // Reaches below the edge, so only the top is round.
        drawRoundRect(color, Offset(x(i, size.width) - wide / 2, size.height - tall), Size(wide, tall + 6.dp.toPx()), CornerRadius(2.dp.toPx()))
    }
}

@Composable
private fun Lines(days: List<Ahead.Day>, now: Int, empty: Int, dear: Long) {
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(800, easing = Settle)) }
    val c = colors
    val plan = remember(days, empty) { Plan(days, empty) }
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawWithCache {
            fun line(from: Int, to: Int) = Path().apply { for (i in from..to) if (i == from) moveTo(plan.x(i, size.width), plan.y(i, this@drawWithCache)) else lineTo(plan.x(i, size.width), plan.y(i, this@drawWithCache)) }
            val past = line(0, now)
            val area = Path().apply { addPath(past); lineTo(plan.x(now, size.width), size.height); lineTo(plan.x(0, size.width), size.height); close() }
            val next = if (now < days.lastIndex) line(now, days.lastIndex) else null
            val solid = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val dotted = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 6.dp.toPx())))
            // At most three: when everything stands out, nothing does.
            val out = if (dear <= 0) emptySet() else (0..now.coerceAtMost(days.lastIndex)).filter { days[it].spent >= dear }.sortedByDescending { days[it].spent }.take(3).toSet()
            onDrawBehind {
                clipRect(right = size.width * drawn.value) {
                    drawPath(area, c.heroArea)
                    for (i in days.indices) if (i <= now || days[i].spent > 0) plan.bar(this, i, if (i > now) c.heroSoon else if (i in out) c.heroLine else c.heroBar)
                    drawPath(past, c.heroLine, style = solid)
                    if (next != null) drawPath(next, c.heroLine, style = dotted)
                    // Where nothing is left: a line to see it by, and what is under it in red.
                    plan.zero(this)?.let { zero ->
                        drawRect(c.heroBar, Offset(0f, zero), Size(size.width, 1.dp.toPx()))
                        if (next != null) clipRect(top = zero) { drawPath(next, c.bad, style = dotted) }
                    }
                    // The day the money comes in again.
                    days.forEachIndexed { i, d -> if (i > now && d.coming.any { it.amount > 0 }) { drawCircle(c.heroLine, 5.dp.toPx(), Offset(plan.x(i, size.width), plan.y(i, this))); drawCircle(c.hero, 2.4.dp.toPx(), Offset(plan.x(i, size.width), plan.y(i, this))) } }
                }
            }
        },
    )
}

/** What happened on that day, or what is going to. */
@Composable
internal fun Strip(state: HomeState, day: Ahead.Day) {
    val money = state.book.money
    val hidden = state.settings.hidden
    val byDay = remember(state.entries) { state.entries.groupBy(state::day) }
    val things = remember(byDay, day) {
        if (day.date > state.today) day.coming.map { it.name to (if (it.amount > 0) "+" else "") + money.plain(abs(it.amount)) }
        else byDay[day.date].orEmpty().filter { it.kind != Kind.OPENING && it.kind != Kind.OLD_LOAN && it.kind != Kind.OLD_DEBT && !it.aside }
            .sortedByDescending { abs(it.amount) }.map { it.title(state.book) to (if (it.sum(state).second) "+" else "") + money.plain(if (it.spending > 0) it.spending else abs(it.amount)) }
    }
    // How many letters fit beside each other here.
    val line = LocalConfiguration.current.let { (it.screenWidthDp - 44) / (7.4f * it.fontScale) }.toInt() - 11
    Row(Modifier.fillMaxWidth().background(colors.heroDeep).heightIn(min = 48.dp).padding(horizontal = Side), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        if (things.isEmpty()) Text(if (day.date > state.today) "No bills that day" else if (day.date == state.today) "Nothing written down today" else "Nothing that day", color = colors.onHero, style = Type.small)
        else Text(
            buildAnnotatedString {
                // As many as fit on one line, and at least one.
                val fit = things.indices.takeWhile { i -> things.take(i + 1).sumOf { (n, a) -> n.length + a.length + 5 } <= line }.size.coerceIn(1, 3)
                things.take(fit).forEachIndexed { i, (name, amount) ->
                    if (i > 0) append("     ")
                    append(name)
                    withStyle(SpanStyle(fontWeight = Type.strong.fontWeight)) { append("\u00A0\u00A0" + if (hidden) "••" else amount) }
                }
                if (things.size > fit) append("     and ${things.size - fit} more")
            },
            color = colors.onHero, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The three figures that answer most questions: can I spend, does it last, what did today cost. */
@Composable
internal fun Glance(state: HomeState, /** Opened by the tour, one after the other. */ shown: Int? = null, open: (Over) -> Unit = {}) {
    val a = state.ahead
    val money = state.book.money
    fun f(minor: Long) = if (state.settings.hidden) "•••" else (if (minor < 0) "−" else "") + money.plain(minor)
    val p = state.plan; val end = "left on ${p.end.dayOfMonth} ${p.end.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH)}"
    val line = colors.line
    // Touch a figure to see where it comes from. Nobody trusts a number that can't explain itself.
    val on = shown ?: -1; val low = listOf(Over.Spend, Over.End, Over.Spent)
    Column(Modifier.animateContentSize(tween(200, easing = Settle)).padding(horizontal = Side).lineBelow(line)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp), Arrangement.spacedBy(7.dp)) {
            // Each in a colour of its own, like the places on the Money page. Never the strong one: that is for what the finger holds.
            @Composable fun tile(n: Int) = colors.calm[n % colors.calm.size]
            @Composable fun figure(n: Int, label: String, amount: String, more: String, modifier: Modifier) = Column(
                modifier.semantics(mergeDescendants = true) { selected = on == n }.tap(label = "How it is worked out", give = 0.02f) { open(low[n]) }.background(tile(n).first, BlockShape).heightIn(min = 48.dp).padding(13.dp, 11.dp),
            ) {
                val ink = tile(n).second
                Text(label, color = ink, style = Type.small, maxLines = 1)
                // A long number gets a little smaller instead of losing its end.
                val letters = LocalDensity.current.fontScale
                BoxWithConstraints(Modifier.height(with(LocalDensity.current) { Type.glance.lineHeight.toDp() }), Alignment.CenterStart) { Text(amount, color = ink, style = Type.glance.let { g -> g.copy(fontSize = minOf(g.fontSize.value, maxWidth.value / (amount.length * 0.56f * letters)).coerceAtLeast(13f).sp) }, maxLines = 1) }
                Text(more, color = ink, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val safe = f(rolling(state.safe, money.one)); val perDay = if (state.settings.choice != null) (if (p.left < 0) "today, ${f(-p.left)} over" else "today") else if (a.by == app.hishab.core.Ahead.By.PAYDAY) "a day to payday" else "a day"
            val left = p.atEnd?.let { f(rolling(it / money.one * money.one, money.one)) }; val spent = f(rolling(state.summary.todaySpending, if (state.summary.todaySpending % money.one == 0L) money.one else 1))
            if (roomy()) {
                figure(0, "You can spend", safe, perDay, Modifier.weight(1.24f))
                // What an ordinary day costs takes a week to know. Until then a number would only be made up.
                if (left != null) figure(1, "At this pace", left, end, Modifier.weight(1.2f)) else figure(1, "Still learning", "${a.learned} of 7", "days", Modifier.weight(1.2f))
                figure(2, "Spent", spent, "today", Modifier.weight(0.84f))
            } else Column {
                // Big letters on a small phone: one under the other, so that every word is there.
                @Composable fun line(n: Int, label: String, amount: String, more: String) = Row(
                    Modifier.offset(x = (-8).dp).fillMaxWidth().semantics(mergeDescendants = true) { selected = on == n }.tap(label = "How it is worked out", give = 0.02f) { open(low[n]) }.background(if (on == n) colors.soft else colors.ground, ControlShape).heightIn(min = 48.dp).padding(8.dp, 6.dp),
                    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) { Text(label, color = colors.text, style = Type.small); Text(more, color = colors.dim, style = Type.small) }
                    Text(amount, style = Type.glance, maxLines = 1)
                }
                line(0, "You can spend", safe, perDay); if (left != null) line(1, "At this pace", left, end) else line(1, "Still learning", "${a.learned} of 7", "days"); line(2, "Spent", spent, "today")
            }
        }
        if (on >= 0) Column(Modifier.padding(bottom = 14.dp)) { Why(state, on) }
    }
}

/** Where one of the three figures comes from. Nobody trusts a number that can't explain itself. */
@Composable
internal fun Why(state: HomeState, which: Int, onPayday: (() -> Unit)? = null) = Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    val a = state.ahead; val p = state.plan; val money = state.book.money
    fun f(minor: Long) = if (state.settings.hidden) "•••" else (if (minor < 0) "−" else "") + money.plain(minor)
    @Composable fun sum(what: String, amount: String, end: Boolean = false) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween) {
        Text(what, Modifier.weight(1f), if (end) colors.text else colors.dim, style = if (end) Type.strong else Type.small)
        Text(amount, color = colors.text, style = if (end) Type.strong else Type.small)
    }
    val nights = if (a.nights == 1L) "1 day" else "${a.nights} days"
    when (which) {
        0 -> {
            val byIncome = a.by == app.hishab.core.Ahead.By.INCOME; val byPayday = a.by == app.hishab.core.Ahead.By.PAYDAY
            if (byIncome) {
                // Living from what comes in: the rest is what they have, and may keep.
                sum("Comes in each month", f(a.comes ?: 0)); state.bills.sumOf { it.perMonth }.takeIf { it > 0 }?.let { sum("Bills each month", "−" + f(it)) }
            } else {
                sum("In the places you pay from", f(a.spendable))
                if (a.due > 0) sum(if (a.payday != null) "Bills before payday" else "Bills in the next $nights", "−" + f(a.due))
            }
            sum(if (byIncome) "Shared over 30 days" else if (byPayday) "Shared over $nights, until payday" else "Shared over 30 days", f(a.aDay) + " a day", true)
            if (byIncome) Text("What you have on top of that can stay.", color = colors.dim, style = Type.small)
            if (a.payday != null && a.comes == null) Text("Tell me how much you get, like “my salary is ${Currencies.example(money.code)}00 a month”, and this gets better.", color = colors.dim, style = Type.small)
            if (a.payday == null && state.settings.paid == null) {
                Text("I don't know when you get paid, so it has to last a month.", color = colors.dim, style = Type.small)
                if (onPayday != null) TextLink("Tell me when you get paid", Modifier.offset(x = (-12).dp), onClick = onPayday)
            }
        }
        1 -> {
            val end = p.atEnd; val n = p.daysLeft - 1
            if (end == null) Text("After a week of writing things down I know what an ordinary day costs you. Then this says about how much will be left.", color = colors.dim, style = Type.small)
            else {
                sum("You have now", f(state.summary.total)); if (p.pay > 0) sum("Your pay", "+" + f(p.pay)); if (p.billsToCome > 0) sum("Bills until then", "−" + f(p.billsToCome))
                if (n > 0) sum("$n ordinary ${if (n == 1L) "day" else "days"}, about ${f(a.everyday / money.one * money.one)} each", "−" + f((p.ordinary ?: 0) / money.one * money.one))
                sum("Left at the end of the month", f(end / money.one * money.one), true)
            }
        }
        else -> {
            val kinds = remember(state.entries, state.today) { state.entries.filter { state.day(it) == state.today && it.spending > 0 }.groupBy { it.category }.map { (k, all) -> (k?.label ?: "Not sorted yet") to all.sumOf { it.spending } }.sortedByDescending { it.second } }
            if (kinds.isEmpty()) Text("Nothing yet today.", color = colors.dim, style = Type.small)
            kinds.forEach { (k, n) -> sum(k, f(n)) }
            if (a.everyday > 0) sum(if (state.summary.todaySpending <= a.everyday) "Less than an ordinary day" else "More than an ordinary day", "about " + f(a.everyday / money.one * money.one), true)
        }
    }
}

/** Touched "Spent": everything today went on. Touch one to change it. */
@Composable
internal fun ColumnScope.SpentSheet(state: HomeState, open: (Over) -> Unit, onAll: () -> Unit) {
    val today = remember(state.entries, state.today) { state.entries.filter { state.day(it) == state.today && it.spending > 0 }.sortedByDescending { it.spending } }
    val usual = state.ahead.everyday; val spent = state.summary.todaySpending
    Text("Spent today", color = colors.dim, style = Type.small)
    Text(state.sum(spent), style = Type.total, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(20.sp, Type.total.fontSize, 2.sp))
    Text(
        if (today.isEmpty()) "Nothing yet. What you write down today shows up here." else if (usual <= 0) "${today.size} ${if (today.size == 1) "thing" else "things"} so far." else (if (spent <= usual) "Less" else "More") + " than an ordinary day, which is about ${state.sum(usual)}.",
        Modifier.padding(top = 2.dp, bottom = 8.dp), colors.dim, style = Type.small,
    )
    // To the edges of the sheet, like every list.
    Column(Modifier.layout { m, c -> val more = Side.roundToPx(); val p = m.measure(c.copy(minWidth = c.maxWidth + 2 * more, maxWidth = c.maxWidth + 2 * more)); layout(p.width - 2 * more, p.height) { p.place(-more, 0) } }) {
        today.forEach { e -> EntryRow(state, e, e == today.last()) { open(Over.Fix(e.id)) } }
    }
    TextLink("Other days", Modifier.offset(x = (-12).dp).padding(top = 6.dp), onClick = onAll)
}
