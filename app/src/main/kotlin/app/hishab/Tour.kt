package app.hishab

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hishab.core.Category
import app.hishab.core.Currencies
import app.hishab.core.Entry
import app.hishab.core.Kind
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private class Stop(val title: String, val text: String, /** What is shown, and whether it is this page that is being looked at. */ val show: @Composable (HomeState, Boolean, Dp) -> Unit)

/**
 * Seven short pages for somebody who has never seen this. What is on them is not a picture: these are the real parts of the app,
 * on a made-up month in the owner's own money. They play by themselves until a finger takes over.
 * Shown once after setting up, and again from Settings.
 */
@Composable
internal fun TourScreen(state: HomeState, onDone: () -> Unit) {
    val stops = remember {
        listOf(
            Stop("Say what you spent", "Type it or say it, the way you would tell a friend. It works out what, how much and who.") { s, on, _ -> Said(s, on) },
            Stop("Or tap it in", "Type how much, pick what it was for, press Save. The button always says what it is going to do.") { s, on, high -> Tapped(s, on, high) },
            Stop("Every day of the month", "Drag the handle back to see a day that is gone, or ahead to see what will be left after your bills.") { s, on, _ -> Days(s, on) },
            Stop("How far your money goes", "What is fine to spend, what will be left at the end of the month at this pace, and what went today. Touch a number to see the sum.") { s, on, _ -> Goes(s, on) },
            Stop("Where it went", "Give the wheel a flick, or touch a part of it. Every section has its own colour. Try it here.") { s, on, _ -> Went(s, on) },
            Stop("Where it is, and who has it", "Each block is a place you keep money. Hold one and drag it onto another to move some. Try it here.") { s, on, high -> Places(s, on, high) },
            Stop("It looks after itself", "Payments from your bank's messages if you turn that on, a report on the day you pick, a backup in your own Google Drive, and “How it works” in Settings.") { _, on, _ -> Itself(on) },
        )
    }
    val money = state.book.money
    val sample = remember(money) { Sample.state(money) }
    val pages = rememberPagerState { stops.size }
    val scope = rememberCoroutineScope()
    BackHandler { if (pages.currentPage > 0) scope.launch { pages.animateScrollToPage(pages.currentPage - 1) } else onDone() }
    Column(Modifier.fillMaxSize().background(colors.ground).navigationBarsPadding()) {
        // The wheel and the graph are dragged sideways as well, so the pages turn by the words and the button.
        HorizontalPager(pages, Modifier.weight(1f), beyondViewportPageCount = 1) { n ->
            val stop = stops[n]
            Column(Modifier.fillMaxSize()) {
                OnTop { Column(Modifier.fillMaxWidth().weight(1f).background(colors.ground).statusBarsPadding().padding(vertical = 10.dp)) { Stage { high -> stop.show(sample, pages.settledPage == n, high) } } }
                Column(Modifier.fillMaxWidth().heightIn(min = if (short()) 128.dp else 158.dp).padding(start = Side, end = Side, top = 20.dp)) {
                    Text(stop.title, Modifier.semantics { heading() }, style = Type.title)
                    Text(stop.text, Modifier.padding(top = 6.dp), colors.dim)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 10.dp, bottom = 14.dp).semantics { contentDescription = "Page ${pages.currentPage + 1} of ${stops.size}" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            stops.indices.forEach { i ->
                val wide by animateDpAsState(if (i == pages.currentPage) 22.dp else 8.dp, tween(220, easing = Settle), label = "dot")
                Box(Modifier.size(wide, 8.dp).background(if (i == pages.currentPage) colors.touch else colors.line, CircleShape))
            }
            Box(Modifier.weight(1f))
            val last = pages.currentPage == stops.lastIndex
            if (!last) TextLink("Skip", onClick = onDone)
            BigButton(if (last) "Start" else "Next", Modifier.width(if (last) 150.dp else 116.dp)) { if (last) onDone() else scope.launch { pages.animateScrollToPage(pages.currentPage + 1) } }
        }
    }
}

/** Everything in it is laid out as on an ordinary phone, and then fitted into the room there is. So no screen, however small or wide, cuts anything off. */
@Composable
private fun Stage(content: @Composable ColumnScope.(Dp) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val real = LocalDensity.current; val config = LocalConfiguration.current
    val fit = minOf(constraints.maxWidth / (WIDE * real.density), constraints.maxHeight / (TALL * real.density)).coerceIn(0.3f, 1.35f)
    CompositionLocalProvider(
        LocalDensity provides Density(real.density * fit, 1f),
        LocalConfiguration provides remember(config) { Configuration(config).apply { screenWidthDp = WIDE; screenHeightDp = 852; fontScale = 1f } },
    ) {
        // A long screen gives the parts that can grow more room.
        val high = maxOf(TALL.dp, (constraints.maxHeight / (real.density * fit)).dp)
        Column(Modifier.requiredSize(WIDE.dp, high), Arrangement.Center) { content(high) }
    }
}
private const val WIDE = 430
private const val TALL = 560

/** One line of the made-up list on the first page. */
private class Noted(val id: Int, val icon: Int, val title: String, val under: String, val amount: Long)

/** Sentences write themselves, and what was understood drops into the list under them. */
@Composable
private fun Said(state: HomeState, on: Boolean) {
    val money = state.book.money
    fun of(n: Number) = Sample.of(money, n)
    fun say(n: Number) = money.plain(of(n))
    val talks = remember(money) {
        listOf(
            "Lunch ${say(12)} and the bus ${say(2)}" to listOf(Noted(0, R.drawable.ic_food, "Lunch", "Food", -of(12)), Noted(0, R.drawable.ic_transport, "Bus", "Transportation", -of(2))),
            "Lent Sam ${say(20)}" to listOf(Noted(0, R.drawable.ic_people, "Sam owes you", "Not your spending", -of(20))),
            "Borrowed ${say(30)} from Leo for a cake" to listOf(Noted(0, R.drawable.ic_food, "Cake", "Food", -of(30)), Noted(0, R.drawable.ic_lend, "You owe Leo", "Until you pay it back", of(30))),
            "Dinner ${say(40)}, split with Maya" to listOf(Noted(0, R.drawable.ic_food, "Dinner", "Your half", -of(20)), Noted(0, R.drawable.ic_people, "Maya owes you", "The other half", -of(20))),
            "Got paid ${say(900)}" to listOf(Noted(0, R.drawable.ic_money_in, "Salary", "Came in", of(900))),
            "Meds ${say(9)} yesterday" to listOf(Noted(0, R.drawable.ic_health, "Medicine", "Health, yesterday", -of(9))),
        )
    }
    val list = remember(money) {
        mutableStateListOf(
            Noted(1, R.drawable.ic_shopping, "Sneakers", "Shopping", -of(62)), Noted(2, R.drawable.ic_food, "Coffee", "Food", -of(4)),
            Noted(3, R.drawable.ic_fun, "Cinema", "Fun", -of(24)), Noted(4, R.drawable.ic_food, "Groceries", "Food", -of(52)), Noted(5, R.drawable.ic_bills, "Internet", "Bills", -of(35)),
            Noted(6, R.drawable.ic_giving, "Birthday gift", "Giving", -of(30)), Noted(7, R.drawable.ic_transport, "Taxi", "Transportation", -of(14)), Noted(8, R.drawable.ic_food, "Pizza", "Food", -of(19)),
        )
    }
    val top = rememberLazyListState()
    var total by remember(money) { mutableLongStateOf(of(1894)) }
    var turn by remember { mutableIntStateOf(0) }
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(on) {
        if (!on) return@LaunchedEffect
        var id = 100 + turn * 10
        while (true) {
            val (text, all) = talks[turn % talks.size]
            shown = 0; delay(500)
            while (shown < text.length) { shown++; delay(46) }
            delay(420)
            for (n in all) { top.requestScrollToItem(0); list.add(0, Noted(id++, n.icon, n.title, n.under, n.amount)); total += n.amount; if (list.size > 9) list.removeAt(list.lastIndex); delay(330) }
            delay(1500)
            turn++
        }
    }
    val text = talks[turn % talks.size].first
    Column(Modifier.padding(horizontal = 18.dp)) {
        Text("You have", color = colors.dim)
        Amount(money.plain(rolling(total, money.one)), money, style = Type.total, room = 5)
        OnCard {
            Row(Modifier.padding(top = 16.dp).fillMaxWidth().background(colors.ground, ControlShape).border(2.dp, colors.touch, ControlShape).height(60.dp).padding(start = 16.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                // The whole sentence is always there: what is still to come is only fainter.
                Text(buildAnnotatedString { append(text.take(shown)); withStyle(SpanStyle(colors.dim.copy(alpha = 0.5f))) { append(text.drop(shown)) } }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.size(42.dp).background(colors.touch, ControlShape), Alignment.Center) { Picture(R.drawable.ic_mic, colors.onTouch, size = 22.dp) }
            }
        }
        LazyColumn(Modifier.padding(top = 10.dp).fillMaxWidth().weight(1f), top, userScrollEnabled = false, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(list, key = { it.id }) { n ->
                OnCard {
                    Row(Modifier.animateItem(fadeInSpec = tween(200), placementSpec = spring(0.75f, Spring.StiffnessMediumLow)).fillMaxWidth().background(colors.ground, ControlShape).padding(11.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tile(n.icon, size = 40.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) { Text(n.title, style = Type.strong); Text(n.under, color = colors.dim, style = Type.small) }
                        Text((if (n.amount > 0) "+" else "") + money.plain(abs(n.amount)), color = if (n.amount > 0) colors.good else colors.text, style = Type.strong)
                    }
                }
            }
        }
    }
}

/** The real keys. They press themselves, until somebody else does. */
@Composable
private fun Tapped(state: HomeState, on: Boolean, high: Dp) {
    val money = state.book.money
    val kinds = state.book.kinds.take(8)
    var text by remember { mutableStateOf((12L * Currencies.everyday(money.code)).toString()) }
    var chosen by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf<String?>(null) }
    var lit by remember { mutableStateOf<Char?>(null) }
    var mine by remember { mutableStateOf(false) }
    LaunchedEffect(on, mine) {
        if (!on || mine) { lit = null; return@LaunchedEffect }
        val shows = listOf(12 to 0, 35 to 2, 6 to 1, 48 to 5)
        var n = 0
        delay(1500)
        while (true) {
            val (sum, kind) = shows[n++ % shows.size]
            saved = null; chosen = -1; text = ""; delay(500)
            for (key in (sum.toLong() * Currencies.everyday(money.code)).toString()) { lit = key; text += key; delay(150); lit = null; delay(170) }
            delay(420); chosen = kind.coerceAtMost(kinds.lastIndex); delay(1100)
            saved = "${kinds[chosen].label}, ${money.format(money.parse(text) ?: 0)}"; delay(1700)
        }
    }
    val pick = kinds.getOrNull(chosen)
    val amount = money.parse(text) ?: 0
    Column(Modifier.padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TypedAmount(text, money, Modifier.height(78.dp))
        kinds.chunked(4).forEachIndexed { row, some ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                some.forEachIndexed { i, k ->
                    val n = row * 4 + i
                    val (ground, ink) = ownColor(k.icon)
                    val ring by animateDpAsState(if (chosen == n) 3.dp else 0.dp, tween(140), label = "ring")
                    Column(Modifier.weight(1f).tap(give = 0.05f) { mine = true; saved = null; chosen = n }.height(74.dp).background(if (chosen == n) colors.text else ground, ControlShape).padding(ring).background(ground, RoundedCornerShape(11.dp)), Arrangement.Center, Alignment.CenterHorizontally) {
                        Picture(k.icon, ink, size = 26.dp); Text(k.label, Modifier.padding(start = 3.dp, end = 3.dp, top = 5.dp), ink, style = Type.small, maxLines = 1, softWrap = false, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(9.sp, Type.small.fontSize, 0.5.sp))
                    }
                }
            }
        }
        // On the lighter page, as in the app, so that every key stands out.
        CompositionLocalProvider(LocalLit provides lit, LocalColors provides LocalBase.current.page()) { Column(Modifier.padding(top = 12.dp).fillMaxWidth().background(colors.ground, BlockShape).padding(8.dp)) {
        Pad(text, money, Modifier.height((high - 356.dp).coerceIn(204.dp, 300.dp))) { mine = true; saved = null; text = it }
        Crossfade(saved, Modifier.padding(top = 8.dp), tween(180), label = "saved") { done ->
            if (done == null) BigButton(if (amount == 0L) "Type how much" else if (pick == null) "Pick what it was for" else "Save ${money.format(amount)} for ${pick.label}", enabled = pick != null && amount > 0) { mine = true; saved = "${pick?.label}, ${money.format(amount)}" }
            else OnCard {
                Row(Modifier.fillMaxWidth().height(54.dp).background(colors.ground, ControlShape).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(30.dp).background(colors.touch, CircleShape), Alignment.Center) { Picture(R.drawable.ic_check, colors.onTouch, size = 18.dp) }
                    Text("Saved", Modifier.padding(start = 12.dp), style = Type.strong); Text(done, Modifier.weight(1f), colors.dim, style = Type.small, textAlign = TextAlign.End, maxLines = 1)
                }
            }
        }
        } }
    }
}

/** The graph of the first page of the app, with a month in it. The handle goes for a walk until it is held. */
@Composable
private fun Days(state: HomeState, on: Boolean) {
    val money = state.book.money
    val days = state.ahead.days
    val now = days.indexOfFirst { it.date == state.today }.coerceAtLeast(0)
    var from by remember { mutableIntStateOf(0) }
    var mine by remember { mutableStateOf(false) }
    LaunchedEffect(on, mine) {
        if (!on || mine) return@LaunchedEffect
        val walk = Animatable(from.toFloat())
        suspend fun to(n: Int, time: Int) { walk.animateTo(n.toFloat(), tween(time, easing = Settle)) { from = value.roundToInt() }; delay(1100) }
        delay(700)
        while (true) { to(-now * 6 / 10, 1700); to((days.lastIndex - now) * 7 / 10, 2300); to(-now / 5, 1700); to(0, 900) }
    }
    val at = (now + from).coerceIn(0, days.lastIndex); val day = days[at]
    Column {
        Column(Modifier.padding(horizontal = Side)) {
            Text(if (from == 0) "Today you have" else "${state.sayDay(day.date)} you${if (from < 0) " had" else "'d have"}", color = colors.dim)
            Amount((if (day.total < 0) "−" else "") + money.plain(abs(day.total) / money.one * money.one), money, style = Type.total, room = 5)
            Text(under(state, day, from), Modifier.padding(top = 3.dp), colors.dim, style = Type.small, maxLines = 1)
        }
        MonthGraph(state, days, now, at, { mine = true }) { mine = true; from = it - now }
        // Today needs no list under the graph. The room stays, so nothing jumps.
        if (from != 0) Strip(state, day) else Box(Modifier.height(48.dp))
        Glance(state)
    }
}

/** The three numbers, one after the other with the sum behind it, and how to ask for some to be saved. */
@Composable
private fun Goes(sample: HomeState, on: Boolean) {
    // Somebody who has said when they get paid, and how much.
    val state = remember(sample) { sample.copy(settings = Settings(mapOf(Settings.PAID to "m25", Settings.INCOME to "${Sample.of(sample.book.money, 2400)}"))) }
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(on) { if (on) while (true) { delay(3600); n = (n + 1) % 3 } }
    val money = state.book.money
    Column {
        Column(Modifier.padding(horizontal = Side)) {
            Text("You have", color = colors.dim)
            Amount(money.plain(state.summary.total / money.one * money.one), money, style = Type.total, room = 5)
        }
        Box(Modifier.padding(top = 6.dp).heightIn(min = 232.dp)) { Glance(state, shown = n) }
        OnCard {
            Row(Modifier.padding(horizontal = Side).fillMaxWidth().background(colors.ground, ControlShape).padding(13.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Tile(R.drawable.ic_day, size = 40.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) { Text("“Save ${money.plain(Sample.of(money, 200))} a month”", style = Type.strong); Text("Want to save some? Say it once.", color = colors.dim, style = Type.small) }
            }
        }
    }
}

@Composable
private fun Went(state: HomeState, on: Boolean) {
    val money = state.book.money
    val parts = remember(money) { listOf(Category.FOOD to 310, Category.SHOPPING to 190, Category.TRANSPORT to 120, Category.FUN to 140, Category.HEALTH to 80).map { (k, n) -> state.book.now(k) to Sample.of(money, n) } }
    val all = parts.sumOf { it.second }
    var picked by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        key(on) { Wheel(parts, picked, 350.dp, { i -> money.plain(parts[i].second) to "${parts[i].second * 100 / all}% of it" }, eager = on) { picked = it } }
        // The same, one under the other.
        Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 22.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            parts.forEachIndexed { i, (k, sum) ->
                val (ground, ink) = ownColor(k!!.icon)
                val lift by animateDpAsState(if (i == picked) 96.dp else 78.dp, spring(0.6f, Spring.StiffnessMedium), label = "lift")
                Column(Modifier.weight(1f).tap(give = 0.04f) { picked = i }.height(lift).background(ground, ControlShape), Arrangement.Center, Alignment.CenterHorizontally) {
                    Picture(k.icon, ink, size = 22.dp); Text(money.plain(sum), Modifier.padding(top = 5.dp), ink, style = Type.strong, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(9.sp, Type.strong.fontSize, 0.5.sp))
                }
            }
        }
    }
}

/** The real blocks. One after the other gives something to another one, and they can be dragged as in the app. */
@Composable
private fun Places(state: HomeState, on: Boolean, high: Dp) {
    val money = state.book.money
    val more = remember { mutableStateListOf<Entry>() }
    val now = remember(more.toList()) { if (more.isEmpty()) state else Sample.state(money, state.zone, java.time.Instant.ofEpochMilli(state.now), more.toList()) }
    val go = remember { Animatable(0f) }
    var way by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var mine by remember { mutableStateOf(false) }
    fun give(from: Long, to: Long, n: Int) { more += Entry(Kind.TRANSFER, Sample.of(money, n), from, toAccount = to, picked = true) }
    LaunchedEffect(on, mine) {
        if (!on || mine) { way = null; return@LaunchedEffect }
        delay(900)
        var n = 0
        val ways = listOf(Triple(Sample.BANK, Sample.CASH, 250), Triple(Sample.CASH, Sample.SAVINGS, 200), Triple(Sample.SAVINGS, Sample.WALLET, 300), Triple(Sample.WALLET, Sample.BANK, 250))
        while (true) {
            val (from, to, sum) = ways[n++ % ways.size]
            go.snapTo(0f); way = from to to; delay(420)
            go.animateTo(1f, tween(1000, easing = Settle)); delay(260)
            way = null; give(from, to, sum); delay(1900)
            // All the way round it is as it was.
            if (n % ways.size == 0) more.clear()
        }
    }
    Column(Modifier.padding(horizontal = 14.dp)) {
        BlockMap(now, high - 110.dp, shown = way?.let { Triple(it.first, it.second, go.value) }, onOpen = {}) { from, to -> mine = true; give(from, to, 100) }
        Row(Modifier.padding(top = 10.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            listOf(Triple("Sam", "owes you", 40), Triple("Maya", "owes you", 25), Triple("Leo", "you owe", 60)).forEachIndexed { i, (who, what, n) ->
                val (ground, ink) = LocalBase.current.shades.let { it[(i * 2 + 1) % it.size] }
                OnCard {
                    Row(Modifier.weight(1f).height(70.dp).background(colors.ground, ControlShape).padding(horizontal = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(34.dp).background(ground, CircleShape), Alignment.Center) { Text(who.take(1), color = ink, style = Type.strong) }
                        Column { Text(what, color = colors.dim, style = Type.small.copy(fontSize = 12.sp), maxLines = 1); Text(money.plain(Sample.of(money, n)), style = Type.strong, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(9.sp, Type.strong.fontSize, 0.5.sp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Itself(on: Boolean) = Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp)) {
    // They come in one after the other the first time.
    val came = remember { Animatable(0f) }
    LaunchedEffect(on) { if (on) came.animateTo(1f, tween(1100, easing = LinearEasing)) }
    @Composable fun line(n: Int, icon: Int, title: String, text: String) = OnCard {
        val part = Settle.transform(((came.value - n * 0.14f) / 0.3f).coerceIn(0f, 1f))
        Row(Modifier.graphicsLayer { alpha = 0.25f + 0.75f * part; translationX = (1 - part) * 60.dp.toPx() }.fillMaxWidth().background(colors.ground, ControlShape).padding(13.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Tile(icon, nth = n); Column(Modifier.padding(start = 13.dp)) { Text(title, style = Type.strong); Text(text, color = colors.dim, style = Type.small) }
        }
    }
    line(0, R.drawable.ic_day, "Your week", "What you spent, next to the week before")
    line(1, R.drawable.ic_repeat, "Monthly bills", "They write themselves down")
    line(2, R.drawable.ic_people, "Who owes whom", "It reminds you, and writes the message")
    line(3, R.drawable.ic_cloud, "Backup", "A new phone carries on where the old one stopped")
    line(4, R.drawable.ic_eye_off, "Private", "No account, no ads, and nobody looks along")
}
