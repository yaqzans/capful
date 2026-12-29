package app.hishab

import androidx.compose.ui.geometry.Size
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.scale
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Blocks
import app.hishab.core.Entry
import app.hishab.core.Kind
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where the money is, what is between you and people, and what is coming. */
@Composable
internal fun MoneyTab(state: HomeState, actions: Actions, open: (Over) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("blocks") { BlocksTop(state, open) }
        if (state.book.accounts.size > 1) item("tip") { Tip(state, actions, "money", "Hold a block and drag it onto another one to move money. Touch it to see what happened there.") }
        people(state, open)
        item("bills") {
            if (state.bills.isNotEmpty()) Coming(state) { open(Over.Bills) }
            else Section("Bills and subscriptions") { Another("Rent, Netflix, phone: add one and it writes itself down") { open(Over.Bills) } }
        }
        item("held") { Held(state, open, add = true) }
    }
}

/** The biggest usual places get the calmest colours, and each place keeps its own whatever is in it. */
private fun hues(accounts: List<Account>): Map<Long, Int> {
    val free = mutableListOf(0, 1, 2, 3)
    fun wish(a: Account) = when (a.type) { AccountType.SAVINGS -> 0; AccountType.BANK -> 1; AccountType.WALLET, AccountType.CREDIT, AccountType.THING -> 2; else -> 3 }
    return accounts.withIndex().associate { (i, a) -> a.id to if (free.remove(wish(a))) wish(a) else -1 - i }
        .mapValues { (_, n) -> if (n >= 0) n else if (free.isNotEmpty()) free.removeAt(0) else -1 - n }
}

/** With more places than colours the same ones come around again, a shade further from their ink, so two alike are never quite alike. */
private fun shade(n: Int, all: List<Pair<Color, Color>>): Pair<Color, Color> {
    val (ground, ink) = all[n % all.size]
    val away = if (ink.luminance() > ground.luminance()) Color.Black else Color.White
    return lerp(ground, away, (0.17f * (n / all.size)).coerceAtMost(0.4f)) to ink
}

private class Pull(val from: Long, val at: Offset, val over: Long?)

/**
 * Every place as a block, as big as what is in it. Hold one and drag it onto another to move money.
 * [shown] is a move that nobody's finger makes: from the first place to the second, from 0 to 1.
 */
@Composable
internal fun BlockMap(state: HomeState, tall: Dp, modifier: Modifier = Modifier, shown: Triple<Long, Long, Float>? = null, onOpen: (Long) -> Unit, onDrop: (Long, Long) -> Unit) {
    val accounts = state.book.accounts
    val money = state.book.money
    val feel = LocalFeel.current
    // With only two places the smaller one still gets the strong colour, so the page is never all grey.
    val paint = colors
    val hue = remember(accounts, paint) {
        hues(accounts).let { h ->
            if (accounts.size != 2) return@let h
            fun far(c: Color) = abs(c.red - paint.touch.red) + abs(c.green - paint.touch.green) + abs(c.blue - paint.touch.blue)
            val strong = paint.blocks.indices.minBy { far(paint.blocks[it].first) }
            val small = accounts.minBy { state.summary.accounts[it.id] ?: 0 }.id
            h.mapValues { (id, n) -> if (id == small) strong else if (n % paint.blocks.size == strong) (strong + 1) % paint.blocks.size else n }
        }
    }
    var pull by remember { mutableStateOf<Pull?>(null) }
    BoxWithConstraints(modifier.fillMaxWidth().height(tall)) {
        val wide = maxWidth
        val pixels = LocalDensity.current.density
        val boxes = remember(state.summary.accounts, accounts, wide, tall) { Blocks.lay(accounts.map { state.summary.accounts[it.id] ?: 0 }, wide.value, tall.value, 6f) }
        val look by rememberUpdatedState(boxes)
        accounts.forEachIndexed { i, a ->
            key(a.id) {
                @Composable fun moving(to: Float) = animateFloatAsState(to, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow), label = "block").value
                val box = boxes[i]
                val (x, y, w, h) = listOf(moving(box.x), moving(box.y), moving(box.width), moving(box.height))
                val amount = state.summary.accounts[a.id] ?: 0
                val byItself = shown?.takeIf { pull == null }
                val target = pull?.let { it.over == a.id && it.from != a.id } ?: (byItself != null && byItself.second == a.id && byItself.third > 0.6f)
                val taken = pull?.from ?: byItself?.first
                // The one in the hand gets lighter, the one under it opens up.
                val lift by animateFloatAsState(if (target) 1.03f else if (taken == a.id) 0.95f else 1f, tween(160, easing = Settle), label = "lift")
                val (ground, ink) = shade(hue.getValue(a.id), colors.places)
                val mark = colors.touch
                val sum = if (state.settings.hidden) HIDDEN else (if (amount < 0) "−" else "") + money.plain(if (a.type == AccountType.CREDIT) abs(amount) else amount)
                // A flat one says it all on one line.
                val flat = h < 88
                val letters = LocalDensity.current.fontScale
                Box(
                    Modifier.offset(x.dp, y.dp).size(w.dp, h.dp).scale(lift).alpha(if (taken == a.id) 0.55f else 1f)
                        .pointerInput(a.id, accounts.size) {
                            if (accounts.size < 2) return@pointerInput
                            var at = Offset.Zero
                            fun under(): Long? = look.indexOfFirst { b -> at.x / density in b.x..b.x + b.width && at.y / density in b.y..b.y + b.height }.let { n -> accounts.getOrNull(n)?.id }
                            detectDragGesturesAfterLongPress(
                                onDragStart = { at = Offset(look[i].x * density, look[i].y * density) + it; feel.tick(); pull = Pull(a.id, at, a.id) },
                                onDragCancel = { pull = null },
                                onDragEnd = { pull?.let { p -> if (p.over != null && p.over != p.from) onDrop(p.from, p.over) }; pull = null },
                            ) { change, by ->
                                change.consume(); at += by
                                val now = under()
                                if (now != pull?.over) feel.tick()
                                pull = Pull(a.id, at, now)
                            }
                        }
                        .tap(label = "Open", give = 0.02f) { onOpen(a.id) }.background(ground, BlockShape).clip(BlockShape).drawBehind {
                            val line = state.placeMonths.getValue(a.id).line
                            // The picture stays under the words, however low the block is.
                            val words = 13 + (27 + 21) * letters + if (w > 170 && h > 190) 46 else if (h > 104) 38 else 30
                            // What it started with is no movement.
                            if (flat || line.distinct().size > 1 && state.placeMonths.getValue(a.id).lately.isNotEmpty()) months(line, ground, ink, if (flat) 0.16f else (0.2f + 0.12f * ((h - 100) / 200f).coerceIn(0f, 1f)).coerceAtMost((h - words) / h).coerceAtLeast(0.08f), !flat)
                            else tenths(if (state.settings.hidden) 0 else tenth(state, a), ink, words + 21 * letters)
                        }.then(if (target) Modifier.border(5.dp, if (ground == mark) colors.onHero else mark, BlockShape) else Modifier).padding(15.dp, if (flat) 6.dp else 13.dp),
                ) {
                    // Where there is no graph, the picture of the place fills the room under the words, large and quiet.
                    val quiet = state.placeMonths.getValue(a.id).let { m -> m.line.distinct().size <= 1 || m.lately.isEmpty() }
                    if (quiet && !flat && h > 150) Picture(a.type.icon, ink.copy(alpha = 0.16f), Modifier.align(Alignment.BottomEnd).offset(x = 10.dp, y = (-14).dp), (minOf(w * 0.72f, h - 118f)).coerceIn(48f, 170f).dp)
                    Inside(state, a, w, h, ink, sum, flat)
                }
            }
        }
        // The same bubble, going from one block to the other by itself.
        val auto = shown?.let { (from, to, part) ->
            val a = boxes[accounts.indexOfFirst { it.id == from }]; val b = boxes[accounts.indexOfFirst { it.id == to }]
            fun between(x: Float, y: Float) = (x + (y - x) * part) * pixels
            Pull(from, Offset(between(a.x + a.width / 2, b.x + b.width / 2), between(a.y + a.height * 0.7f, b.y + b.height * 0.6f) + 46 * pixels), if (part > 0.6f) to else from)
        }
        LaunchedEffect(auto?.over, shown == null) { if (auto != null) pull = null }
        (pull ?: auto)?.let { p ->
            var size by remember { mutableStateOf(IntSize.Zero) }
            val name = accounts.find { it.id == p.over }?.name
            Box(
                Modifier.offset { IntOffset((p.at.x - size.width / 2).roundToInt(), (p.at.y - size.height - 46.dp.toPx()).roundToInt()) }.onSizeChanged { size = it }
                    .background(colors.touch, CircleShape).padding(18.dp, 11.dp),
            ) { Text(if (p.over != null && p.over != p.from) "Move to $name" else "From ${state.book.name(p.from)}", color = colors.onTouch, style = Type.strong, maxLines = 1) }
        }
    }
}

/** The blocks, with what else can be done about places around them. */
@Composable
private fun BlocksTop(state: HomeState, open: (Over) -> Unit) {
    val accounts = state.book.accounts
    Column(Modifier.fillMaxWidth().background(colors.hero).statusBarsPadding().padding(start = Side, end = Side, top = 14.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Where it is", Modifier.semantics { heading() }, colors.onHero, style = Type.title)
                if (accounts.size > 1 && roomy()) Text("Hold one and drag it", color = colors.heroDim, style = Type.small, maxLines = 1)
            }
            // Everything that can be dragged can also be done with a button.
            if (accounts.size > 1) Box(Modifier.tap { open(Over.Move()) }.background(colors.onHero, ControlShape).heightIn(min = 48.dp).padding(horizontal = 18.dp), Alignment.Center) { Text("Move money", color = colors.hero, style = Type.strong) }
        }
        val tall = when { accounts.size <= 1 -> 236.dp; accounts.size <= 2 -> 250.dp; accounts.size <= 4 -> 330.dp; else -> (330 + (accounts.size - 3) / 2 * 88).dp }
        BlockMap(state, tall, Modifier.padding(top = 16.dp), onOpen = { open(Over.Place(it)) }) { from, to -> open(Over.Move(from, to)) }
        TextLink("Add a place", Modifier.padding(top = 2.dp), colors.onHero) { open(Over.NewPlace) }
    }
}

/**
 * What a block says, by the room it has: from only a name and a sum up to the whole month and the last few things.
 * However many places there are, none of them is an empty patch of colour.
 */
@Composable
private fun BoxScope.Inside(state: HomeState, a: Account, w: Float, h: Float, ink: Color, shown: String, flat: Boolean) {
    val money = state.book.money
    val letters = LocalDensity.current.fontScale
    val month = state.placeMonths.getValue(a.id)
    val amount = state.summary.accounts[a.id] ?: 0
    fun plain(minor: Long) = if (state.settings.hidden) "••" else money.plain(minor / money.one * money.one)
    val small = Type.small
    // One short line about it, whatever there is to say.
    val share = state.book.accounts.sumOf { (state.summary.accounts[it.id] ?: 0).coerceAtLeast(0) }.let { all -> if (all > 0 && amount > 0) (amount * 100 / all).toInt() else 0 }
    val line = when {
        a.type == AccountType.CREDIT -> if (amount < 0) "You owe" else "Nothing owed"
        // Better to know now than on the day the rent bounces.
        (state.ahead.dueFrom[a.id] ?: 0) > amount.coerceAtLeast(0) -> "${plain(state.ahead.dueFrom.getValue(a.id))} due soon"
        month.wentOut > 0 && month.wentOut >= month.cameIn -> "${plain(month.wentOut)} out"
        month.cameIn > 0 -> "${plain(month.cameIn)} in"
        amount == 0L -> if (a.type == AccountType.SAVINGS) "Put some aside" else "Drag some here"
        a.type == AccountType.THING -> "Worth today"
        share in 1..99 -> "$share% of it all"
        else -> "All you have"
    }
    @Composable fun Name() = Row(verticalAlignment = Alignment.CenterVertically) {
        if (w > 104 * letters) Picture(a.type.icon, ink, Modifier.padding(end = 7.dp), size = 19.dp)
        Text(a.name, color = ink, style = Type.strong.copy(fontSize = minOf(Type.strong.fontSize.value, ((if (flat) w * 0.52f else w - 30) / (a.name.length * 0.56f * letters)).coerceAtLeast(9f)).sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    @Composable fun Sum(room: Float, high: Float) = Text(shown, color = ink, style = Type.number.copy(fontSize = (room / (shown.length * 0.6f)).coerceIn(13f, high).let { with(LocalDensity.current) { it.dp.toSp() } }), maxLines = 1)
    @Composable fun Say(text: String, bold: Boolean = false) = Text(text, color = ink, style = if (bold) small.copy(fontWeight = Type.strong.fontWeight) else small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    @Composable fun Lately(n: Int, modifier: Modifier = Modifier) = Column(modifier) {
        Say("Lately")
        month.lately.take(n).forEach { e ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(e.title(state.book), Modifier.weight(1f), ink, style = small.copy(fontWeight = Type.strong.fontWeight), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (w > 150 * letters) Say(plain(abs(e.movements[a.id] ?: 0)))
            }
        }
        if (month.lately.isEmpty()) Say("Nothing yet", true)
    }
    val row = 21 * letters
    if (flat) {
        Column(Modifier.align(Alignment.CenterStart)) { Name(); if (h > 56 * letters && w > 150 * letters) Say(line) }
        Box(Modifier.align(Alignment.CenterEnd)) { Sum(w * 0.4f, 23f) }
        return
    }
    // What is left under the name and the sum, and above the picture of the month.
    val free = h * 0.8f - 13 - 27 * letters - 46
    val wide = w > 270 * letters
    Row(Modifier.align(Alignment.TopStart).fillMaxWidth(), Arrangement.spacedBy(18.dp)) {
        Column(Modifier.weight(1f)) {
            Name()
            Sum(if (wide) w / 2 - 30 else w - 30, if (w > 170 && h > 190) 38f else if (h > 104) 30f else 24f)
            if (month.cameIn > 0 && month.wentOut > 0 && free > row * 2.6f && w > 112 * letters) Column(Modifier.padding(top = 6.dp)) {
                Say("This month"); InOut("In", plain(month.cameIn), ink); InOut("Out", plain(month.wentOut), ink)
            } else if (free > row * 0.7f || h > 92 * letters) {
                Say(if (w > 168 * letters && (line.endsWith(" out") || line.endsWith(" in"))) "$line this month" else line)
                // A quiet place still says how much of everything it holds.
                if (month.lately.isEmpty() && share in 1..99 && "%" !in line && free > row * 1.6f) Say("$share% of it all")
            }
            if (!wide) (((free - row * 4.4f) / row).toInt() - 1).coerceAtMost(4).let { n -> if (n >= 1 && month.lately.isNotEmpty()) Lately(n, Modifier.padding(top = 10.dp)) }
        }
        if (wide) (((h * 0.72f - 13) / row).toInt() - 1).coerceIn(1, 4).let { n -> Lately(n, Modifier.weight(1f)) }
    }
}

@Composable
private fun InOut(what: String, sum: String, ink: Color) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(what, color = ink, style = Type.small, maxLines = 1)
    Text(sum, color = ink, style = Type.small.copy(fontWeight = Type.strong.fontWeight), maxLines = 1)
}

/** How many tenths of everything are in this place. A little is still one. */
private fun tenth(state: HomeState, a: Account): Int {
    val all = state.book.accounts.sumOf { (state.summary.accounts[it.id] ?: 0).coerceAtLeast(0) }
    val here = (state.summary.accounts[a.id] ?: 0).coerceAtLeast(0)
    return if (all <= 0 || here <= 0) 0 else (here * 10.0 / all).roundToInt().coerceIn(1, 10)
}

/** Where nothing moves there is no line to draw. A bar says how much of everything is here instead. */
private fun DrawScope.tenths(full: Int, ink: Color, below: Float) {
    val side = 15.dp.toPx(); val high = 12.dp.toPx(); val wide = size.width - 2 * side
    if (size.height - below.dp.toPx() < 34.dp.toPx()) return
    val at = Offset(side, size.height - side - high); val round = androidx.compose.ui.geometry.CornerRadius(high / 2)
    drawRoundRect(ink, at, Size(wide, high), round, alpha = 0.2f)
    if (full > 0) drawRoundRect(ink, at, Size(wide * full / 10, high), round, alpha = 0.85f)
}

/** The last four weeks along the bottom of a block, from edge to edge, in a flat tone of its own colour. */
private fun DrawScope.months(line: List<Long>, ground: Color, ink: Color, part: Float, edge: Boolean) {
    val low = line.min(); val span = (line.max() - low).toFloat()
    val high = size.height * part
    // A place where nothing moved is a calm, level line.
    fun y(i: Int) = size.height - high * (if (span <= 0f) 0.45f else 0.22f + 0.78f * (line[i] - low) / span)
    fun x(i: Int) = size.width * i / (line.size - 1)
    val top = Path().apply { for (i in line.indices) if (i == 0) moveTo(x(i), y(i)) else lineTo(x(i), y(i)) }
    drawPath(Path().apply { addPath(top); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, lerp(ground, ink, 0.13f))
    // Behind a name there is only the tone: a line through the words is hard to read.
    if (edge) drawPath(top, lerp(ground, ink, 0.42f), style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round))
}

/** How much goes from one place to another: slide it, or type it exactly. */
@Composable
internal fun MoveScreen(state: HomeState, start: Over.Move, onSave: (List<Entry>) -> Unit, onType: (Long) -> Unit, onClose: () -> Unit) {
    // Money held for others moves the same way: to another one that is held, or to a place of your own.
    val accounts = state.book.accounts + state.book.pots
    val money = state.book.money
    fun pot(id: Long) = state.book.pots.any { it.id == id }
    fun has(id: Long) = (state.summary.accounts[id] ?: state.summary.held[id] ?: 0).coerceAtLeast(0)
    val first = start.from ?: state.book.accounts.filter { it.id != start.to }.maxBy { has(it.id) }.id
    var from by rememberSaveable { mutableLongStateOf(first) }
    var to by rememberSaveable { mutableLongStateOf(start.to ?: ((if (pot(first)) state.book.pots else emptyList()) + accounts).first { it.id != first }.id) }
    val most = has(from)
    // Whole, round steps: nobody wants to move 1,287.35.
    val step = remember(from) { listOf(1L, 5L, 10L, 50L, 100L, 500L, 1_000L, 5_000L, 10_000L, 50_000L, 100_000L).map { it * money.one }.firstOrNull { most / it <= 120 } ?: (1_000_000L * money.one) }
    var part by rememberSaveable(from) { mutableFloatStateOf(0.1f) }
    val feel = LocalFeel.current
    fun amount(p: Float) = if (p >= 0.995f) most else ((most * p.toDouble()) / step).roundToInt() * step
    var exact by remember(from, to) { mutableStateOf<Long?>(null) }
    var typed by rememberSaveable(from, to) { mutableStateOf<String?>(null) }
    val sum = (exact ?: amount(part)).coerceIn(0, most)
    Page("Move money", onClose = onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Side)) {
            Text("From", Modifier.padding(top = 14.dp, bottom = 8.dp), colors.dim, style = Type.small)
            PlaceChips(accounts, from) { a -> if (a.id == to) to = from; from = a.id }
            Text("To", Modifier.padding(top = 18.dp, bottom = 8.dp), colors.dim, style = Type.small)
            PlaceChips(accounts, to) { a -> if (a.id == from) from = to; to = a.id }
            if (most <= 0) Text("There is nothing in ${state.book.name(from)} to move.", Modifier.padding(top = 30.dp), colors.dim)
            else {
                Amount(money.plain(sum), money, Modifier.padding(top = 30.dp), Type.total)
                // Both places, changing under the finger.
                val hue = remember(accounts) { hues(accounts) }
                Row(Modifier.padding(top = 14.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    @Composable fun side(id: Long, now: Long, room: Float) {
                        val (ground, ink) = shade(hue.getValue(id), colors.blocks)
                        val wide by animateFloatAsState(room, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium), label = "side")
                        Column(Modifier.weight(wide).background(ground, BlockShape).padding(14.dp, 11.dp).semantics(mergeDescendants = true) {}) {
                            Text(state.book.name(id), color = ink, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (state.settings.hidden) "•••" else money.plain(now), color = ink, style = Type.card, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    val into = state.summary.accounts[to] ?: state.summary.held[to] ?: 0
                    val all = (most + into.coerceAtLeast(0)).coerceAtLeast(1).toFloat()
                    side(from, most - sum, 0.7f + (most - sum) / all); side(to, into + sum, 0.7f + (into + sum).coerceAtLeast(0) / all)
                }
                typed?.let { t -> Pad(t, money, Modifier.padding(top = 12.dp).height(if (short()) 190.dp else 240.dp)) { typed = it; exact = money.parse(it) ?: 0 } } ?: Handle(
                    part, { val before = amount(part); part = it; exact = null; if (amount(it) != before) { if (it >= 0.995f || it <= 0.005f || it in 0.495f..0.505f) feel.stop() else feel.tick() } }, Modifier.padding(top = 10.dp).fillMaxWidth().height(56.dp).semantics { contentDescription = "How much" }
                )
                val usual = remember(state.entries, from, to) { state.entries.filter { state.book.ends(it) == from to to }.maxByOrNull { it.at }?.amount }
                if (usual != null && usual in 1..most && usual != sum && typed == null) Box(Modifier.padding(top = 4.dp, bottom = 6.dp)) { Chip("Like last time, ${money.format(usual)}", R.drawable.ic_repeat) { exact = usual; feel.stop() } }
                if (!pot(from) && !pot(to)) TextLink("Type it exactly, or add a fee", Modifier.offset(x = (-12).dp)) { onType(from) }
                else if (typed == null) TextLink("Type it exactly", Modifier.offset(x = (-12).dp)) { typed = ""; exact = 0 }
                if (pot(from) != pot(to)) Text(if (pot(from)) "It becomes yours and adds to your total. It doesn't count as income." else "It leaves your total. It doesn't count as spending.", Modifier.padding(top = 6.dp, bottom = 10.dp), colors.dim, style = Type.small)
            }
        }
        BigButton("Move ${money.format(sum)} to ${state.book.name(to)}", Modifier.padding(Side, 12.dp), enabled = sum > 0) { onSave(listOf(state.book.move(sum, from, to))) }
    }
}
