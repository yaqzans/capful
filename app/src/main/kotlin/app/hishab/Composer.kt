package app.hishab

import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hishab.core.Namesakes
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Habits
import app.hishab.core.Kind
import app.hishab.core.Parser
import app.hishab.core.Talk
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Where sentences are read while typing. Tests do it on the spot. */
val LocalThinking = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.Default }

/** The microphone. */
interface Voice {
    val listening: Boolean

    /** The words so far. */
    val words: String

    /** How loud, from 0 to 1. */
    val level: Float

    /** Whether speaking now is heard. */
    val ready: Boolean get() = true
    fun toggle()

    /** Listens through every pause until it is told to stop, for a whole day in one go. */
    val long: Boolean get() = false
    fun listenLong() = toggle()
}

/** The text box, the microphone, and what the app says back. This is how most things are written down. */
@Composable
internal fun Composer(state: HomeState, reply: Reply?, actions: Actions, typed: String?, onTyped: () -> Unit, voice: Voice?, folded: Boolean = false, onPad: () -> Unit, onAmount: (Entry) -> Unit = {}, onFix: (Entry) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    LaunchedEffect(typed) { if (typed != null) { text = typed; onTyped() } }
    // Something it didn't get comes back, so that one word can be changed instead of typing it all again.
    LaunchedEffect(reply?.at) { if (reply?.tone == Reply.Tone.LOST && reply.ask == null && text.isEmpty()) text = reply.said }
    val thinking = LocalThinking.current
    // While someone is speaking, what is understood so far shows up line by line.
    val saying = if (voice?.listening == true) voice.words else text
    val heard by produceState<Talk.Heard?>(null, saying, state, reply?.at) {
        if (saying.isBlank()) { value = null; return@produceState }
        delay(if (voice?.listening == true) 120 else 30)
        value = withContext(thinking) { actions.peek(state, saying) }
    }
    val feel = LocalFeel.current
    // A tick when it is time to talk, so nobody has to look, and an answer when it stops.
    val hears = voice?.listening == true && voice.ready
    var talked by remember { mutableStateOf(false) }
    LaunchedEffect(hears) {
        if (hears) { talked = true; feel.tick() } else if (talked) { talked = false; if (voice?.words.isNullOrBlank()) feel.no() else feel.heard() }
    }
    val accent = colors.accent
    val marks = remember(heard, state.book, accent) { Understood(heard, state, accent) }
    val answer = remember(text, state) { if (text.isBlank()) null else state.answer(text) }
    fun send() {
        if (text.isBlank()) return
        actions.say(text)
        text = ""
        focus.clearFocus()
    }
    BackHandler(text.isNotEmpty() || reply != null) { if (text.isNotEmpty()) { text = ""; focus.clearFocus() } else actions.closeReply() }

    val line = colors.line
    Column(Modifier.background(colors.ground).lineAbove(line).animateContentSize(tween(180, easing = Settle), Alignment.BottomStart)) {
        val listening = voice?.listening == true
        when {
            text.isNotBlank() -> {
                reply?.ask?.let { Question(it, actions, quiet = true) }
                when {
                    answer != null && reply?.ask == null -> Told(answer)
                    reply?.tone == Reply.Tone.LOST && reply.said == text && reply.line != null -> Told("Nothing written down. ${reply.line}", R.drawable.ic_bulb)
                    else -> Preview(state, heard)
                }
            }
            listening -> if (voice!!.words.isNotBlank() && heard !is Talk.Heard.Lost) Preview(state, heard)
                else if (voice.long) Text("Tell me your whole day. Take your time, and tap when you're done.", Modifier.padding(start = Side, end = Side, top = 14.dp), colors.dim, style = Type.small)
            reply != null -> Answer(state, reply, actions, onFix, onAmount)
        }
        Column(Modifier.fillMaxWidth().padding(top = if (reply != null || text.isNotBlank() || listening) 10.dp else 0.dp).padding(bottom = 10.dp)) {
        // What usually fits this hour, or what was typed before that starts the same way.
        val offers = remember(text, state, reply == null) {
            when {
                text.isNotBlank() -> Habits.startingWith(text, state.entries)
                reply != null -> emptyList()
                else -> state.suggestions.filter { s -> state.missed.none { it.daysAgo == 0 && it.entry.note.equals(s.note, ignoreCase = true) } }
            }
        }
        // Out of the way while reading, and for good when someone put them down. What fits the words being typed always shows.
        val down = state.settings.offersDown
        if (offers.isNotEmpty() && !listening && (text.isNotBlank() || !folded && !down)) {
            LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(offers) { e -> Chip("${e.title(state.book)} ${state.book.money.plain(e.amount)}", e.icon) { actions.add(listOf(e)); if (text.isNotEmpty()) { text = ""; focus.clearFocus() } } }
            }
        }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            BasicTextField(
                if (listening) voice!!.words else text, { text = it }, Modifier.weight(1f), readOnly = listening, maxLines = 4, visualTransformation = marks,
                textStyle = Type.body.copy(color = colors.text), cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                decorationBox = { field ->
                    Row(Modifier.background(colors.field, ControlShape).border(1.5.dp, if (text.isEmpty()) colors.line else colors.accent, ControlShape).heightIn(min = 50.dp).padding(start = 16.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).padding(vertical = 8.dp), Alignment.CenterStart) {
                            if (listening && voice!!.words.isEmpty()) Text(if (voice.ready) "Listening…" else "One moment…", color = colors.dim)
                            else if (!listening && text.isEmpty()) Text(if (reply?.ask != null) "Answer here" else "Say or type it", color = colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            field()
                        }
                        if (text.isEmpty() && !listening && offers.isNotEmpty() && !folded) {
                            val turn by animateFloatAsState(if (down) 180f else 0f, tween(200, easing = Settle), label = "arrow")
                            Box(Modifier.size(40.dp, 44.dp).tap(give = 0.08f) { actions.set(Settings.OFFERS, if (down) "up" else "down") }.semantics { contentDescription = if (down) "Show suggestions" else "Hide suggestions" }, Alignment.Center) { Picture(R.drawable.ic_down, colors.dim, Modifier.rotate(turn), size = 20.dp) }
                        }
                        if (text.isEmpty() && !listening) IconButton(R.drawable.ic_keypad, "Number pad", color = colors.dim) { focus.clearFocus(); onPad() }
                        if (text.isNotEmpty() && !listening) Box(Modifier.size(44.dp).tap { text = "" }.semantics { contentDescription = "Clear" }, Alignment.Center) { Picture(R.drawable.ic_close, colors.dim, size = 20.dp) }
                    }
                },
            )
            val send = text.isNotBlank() && !listening
            if (send || voice == null) Round(R.drawable.ic_send, "Save", enabled = send) { send() }
            else Round(if (listening) R.drawable.ic_check else R.drawable.ic_mic, if (listening) "Done" else "Say it", level = if (listening) voice.level else null, onLong = if (listening) null else { { focus.clearFocus(); voice.listenLong() } }) { focus.clearFocus(); voice.toggle() }
        }
        }
    }
}

/** Lights up what was understood, in the sentence itself: sums are bold, the thing is strong, and the place is in the colour of places. */
private class Understood(heard: Talk.Heard?, state: HomeState, private val accent: Color) : VisualTransformation {
    private val entries = when (heard) { is Talk.Heard.Save -> heard.result.entries; is Talk.Heard.Day -> heard.told.items.map { it.entry }; else -> emptyList() }
    private val things = words(entries.flatMap { listOfNotNull(it.note, it.person) })
    // Only a place that was really said. A guess is shown in the line above, not here.
    private val places = words(entries.filter { it.picked }.flatMap { listOfNotNull(it.account, it.toAccount) }.distinct().map { state.book.name(it) })

    private fun words(of: List<String>) = of.flatMap { it.lowercase().split(" ") }.filter { it.length > 1 }.toSet()

    override fun filter(text: AnnotatedString) = TransformedText(buildAnnotatedString {
        append(text)
        Regex("\\p{Sc}?\\d[\\d.,]*|[\\p{L}'-]+").findAll(text.text).forEach { m ->
            val w = m.value.lowercase()
            when {
                m.value.any(Char::isDigit) -> SpanStyle(fontWeight = FontWeight.Bold)
                w in places -> SpanStyle(fontWeight = FontWeight.SemiBold, color = accent)
                w in things -> SpanStyle(fontWeight = FontWeight.SemiBold)
                else -> null
            }?.let { addStyle(it, m.range.first, m.range.last + 1) }
        }
    }, OffsetMapping.Identity)
}

/** The one bright thing down here: say it, or send it. While listening it breathes with the voice. */
@Composable
private fun Round(icon: Int, label: String, enabled: Boolean = true, level: Float? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val ring by animateFloatAsState(level ?: 0f, tween(90), label = "level")
    val touch = colors.touch
    Box(
        Modifier.size(50.dp).drawBehind { if (level != null) drawCircle(touch, size.minDimension / 2 * (1.2f + 0.35f * ring), alpha = 0.28f) }
            .tap(enabled, give = 0.08f, onLong = onLong, longLabel = "Tell your whole day", onClick = onClick).background(if (enabled) touch else colors.soft, ControlShape).semantics { contentDescription = label },
        Alignment.Center,
    ) { Picture(icon, if (enabled) colors.onTouch else colors.dim, size = 24.dp) }
}

/** What will be written down, while it is still being typed. */
@Composable
private fun Preview(state: HomeState, heard: Talk.Heard?) {
    val book = state.book
    @Composable fun hint(text: String) = Text(text, Modifier.padding(start = Side, end = Side, top = 12.dp), colors.dim, style = Type.small)
    when (heard) {
        is Talk.Heard.Save -> {
            heard.result.entries.take(4).forEach { Seen(state, it, heard.result.daysAgo, heard.result.every?.label) }
            heard.ask?.let { hint(it.question) } ?: run {
                // What it leaves in that place, before it is written down.
                val e = heard.result.entries.singleOrNull()
                val left = e?.takeIf { it.totalChange < 0 && !state.settings.hidden }?.let { (state.summary.accounts[it.account] ?: 0) + (it.movements[it.account] ?: 0) }
                val leaves = left?.let { "Leaves ${book.money.format(it)} in ${book.name(e.account)}" }
                listOfNotNull(heard.result.missing?.let { "No ${it.name} here yet" }, heard.result.why, leaves).takeIf { it.isNotEmpty() }?.let { hint(it.joinToString(". ")) }
            }
        }
        is Talk.Heard.Day -> {
            val all = heard.told.items
            hint(if (all.size == 1) "One thing" else "${all.size} things")
            // The newest ones matter most while someone is still talking.
            all.takeLast(5).forEach { (e, ago) -> Seen(state, e, ago, null) }
            heard.told.ask?.let { hint(it.question) }
        }
        is Talk.Heard.Change -> {
            hint("Changes it to")
            heard.new.take(4).forEach { Seen(state, it, heard.daysAgo ?: 0, null) }
        }
        is Talk.Heard.Count -> hint(heard.places.joinToString(". ") { (a, minor) -> "Sets ${book.name(a)} to ${book.money.format(minor)}" })
        is Talk.Heard.Rule -> hint("${heard.label.replaceFirstChar { it.uppercase() }} will always come from ${book.name(heard.account)}")
        is Talk.Heard.Asks -> hint(heard.ask.question)
        Talk.Heard.Undo, Talk.Heard.Back -> hint("Takes back the last one")
        // Half a sentence is not a mistake, so it says nothing while someone is still typing.
        is Talk.Heard.Lost, Talk.Heard.Dropped, null -> Unit
    }
}

@Composable
private fun Seen(state: HomeState, e: Entry, daysAgo: Int, every: String?) {
    val day = if (daysAgo > 0) state.sayDay(state.today.minusDays(daysAgo.toLong())) else null
    Row(Modifier.padding(start = Side, end = Side, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Mark(e, 38.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(e.title(state.book), style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(e.how(state), day, every?.let { "every $it" }).joinToString(" · "), color = colors.dim, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Sum(state, e)
    }
}

/** Spending is plain. Money coming in is green, with a plus. */
@Composable
internal fun Sum(state: HomeState, e: Entry) {
    val (text, plus) = e.sum(state)
    Text(text, color = if (plus) colors.good else colors.text, style = Type.strong, maxLines = 1)
}

internal fun Entry.sum(state: HomeState): Pair<String, Boolean> {
    val money = state.book.money
    val change = if (aside) heldChange else totalChange
    return when {
        kind == Kind.HELD_IN && through != null -> money.formatSigned(amount) to true
        kind == Kind.HELD_OUT && through != null -> money.format(amount) to false
        change > 0 && kind != Kind.TRANSFER -> money.formatSigned(change) to true
        kind == Kind.EXPENSE && paidBack > 0 -> money.format(spending) to false
        kind == Kind.OPENING || kind == Kind.CORRECTION -> money.format(change) to false
        else -> money.format(abs(amount)) to false
    }
}

/** The place and the kind, which are what people want to see at a glance. */
internal fun Entry.how(state: HomeState): String {
    val place = state.book.name(account)
    return when (kind) {
        // Without a note the kind is already the title.
        Kind.EXPENSE -> listOfNotNull((category?.label ?: "No kind yet").takeIf { it != title(state.book) }, place, if (paidBack > 0) "${state.book.money.format(paidBack)} came back" else null).joinToString(" · ")
        Kind.TRANSFER -> if (fee > 0) "Moved, ${state.book.money.format(fee)} fee" else if (state.goals.any { it.name.equals(note, true) }) "For ${note.lowercase()}" else "Moved"
        Kind.INCOME, Kind.REPAY, Kind.BORROW -> "Into $place"
        Kind.LEND, Kind.PAY_BACK -> if (kind == Kind.LEND && note.isNotEmpty()) "For ${note.lowercase()}" else "From $place"
        Kind.OLD_LOAN, Kind.OLD_DEBT -> "From before"
        Kind.GIVE_UP -> if (fee > 0) "Counted as spent" else "It was never in your total"
        Kind.HELD_MOVE -> "Moved"
        Kind.HELD_IN, Kind.HELD_OUT -> if (toAccount != null) "Moved, held for others" else place + (through?.let { " · " + state.book.name(it) } ?: "")
        Kind.CORRECTION, Kind.OPENING -> place
    }
}

@Composable
private fun Told(text: String, icon: Int = R.drawable.ic_check) {
    Row(Modifier.padding(start = Side, end = Side, top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Tile(icon, size = 32.dp)
        Text(text, Modifier.padding(start = 12.dp), style = Type.strong)
    }
}

/** The same thing was already moved to this place before. Once can be chance, twice is a habit. */
private fun twice(state: HomeState, e: Entry, place: Long) = state.entries.any { it.id != e.id && it.picked && it.account == place && Parser.keyOf(it.note) == Parser.keyOf(e.note) }

/** After pressing Save: that it worked, what it was, and a way back. It goes by itself. */
@Composable
private fun Saved(state: HomeState, reply: Reply, actions: Actions, onFix: (Entry) -> Unit) {
    val all = reply.entries.map { e -> state.entries.find { it.id == e.id } ?: e }
    val e = all.first()
    val pop = remember(reply.at) { Animatable(0.4f) }
    LaunchedEffect(reply.at) { pop.animateTo(1f, spring(0.5f, Spring.StiffnessMedium)) }
    OnCard {
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp).fillMaxWidth().background(colors.ground, BlockShape).padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).scale(pop.value).background(colors.touch, CircleShape), Alignment.Center) { Picture(R.drawable.ic_check, colors.onTouch, size = 21.dp) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("Saved", style = Type.strong)
                Text(
                    if (all.size > 1) "${all.size} things" else "${e.title(state.book)}, ${if (state.settings.hidden) HIDDEN else e.sum(state).first}",
                    color = colors.dim, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (all.size == 1) TextLink("Change") { onFix(e) }
            TextLink("Undo", onClick = actions::undo)
        }
    }
}

private enum class Picking { PLACE, KIND, DAY, BACK }

/** What was written down, open to be put right with one touch, and anything it still has to ask. */
@Composable
private fun Answer(state: HomeState, reply: Reply, actions: Actions, onFix: (Entry) -> Unit, onAmount: (Entry) -> Unit) {
    var picking by remember(reply.at, reply.entries) { mutableStateOf<Pair<Long, Picking>?>(null) }
    // Set after another place was picked by hand, to offer it for next time.
    var moved by remember(reply.at) { mutableStateOf<Entry?>(null) }
    val money = state.book.money
    Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }) {
        when (reply.tone) {
            Reply.Tone.TOLD -> Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Told(reply.line.orEmpty()) }
                // Whatever typing changed, one touch puts it back.
                if (reply.back) TextLink("Undo", Modifier.padding(top = 8.dp), onClick = actions::undo)
                IconButton(R.drawable.ic_close, "Close", Modifier.padding(top = 8.dp, end = 4.dp), colors.dim, actions::closeReply)
            }.also { if (reply.choices.isNotEmpty()) Chips(Modifier.padding(start = Side, end = Side, top = 10.dp)) { reply.choices.forEachIndexed { i, (label, say) -> Small(label, i == 0) { actions.say(say) } } } }
            Reply.Tone.LOST -> Row(Modifier.padding(start = Side, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(reply.line.orEmpty(), Modifier.weight(1f), style = Type.strong)
                IconButton(R.drawable.ic_close, "Close", color = colors.dim, onClick = actions::closeReply)
            }
            Reply.Tone.ASKED -> Unit
            Reply.Tone.DONE -> if (reply.byHand && reply.entries.isNotEmpty()) Saved(state, reply, actions, onFix) else {
                Row(Modifier.padding(start = Side, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp).background(colors.touch, CircleShape), Alignment.Center) { Picture(R.drawable.ic_check, colors.onTouch, size = 14.dp) }
                    Text(reply.line?.takeIf { it == "Changed" } ?: if (reply.entries.size > 2) "Saved, ${reply.entries.size} things" else "Saved", Modifier.weight(1f).padding(start = 10.dp), colors.dim, style = Type.small)
                    TextLink("Undo", onClick = actions::undo)
                    Small("Done", true, Modifier.semantics { contentDescription = "Done" }, onClick = actions::closeReply)
                    Box(Modifier.width(12.dp))
                }
                val many = reply.entries.size > 2
                // It is safe already. This is only for when something was understood wrongly.
                if (!many && reply.ask == null && reply.who?.settled != false && reply.twin == null) Text("Not right? Touch what should change.", Modifier.padding(start = Side, bottom = 6.dp), colors.dim, style = Type.small)
                reply.entries.forEach { e ->
                    // The list itself is the truth: it may have been changed on another screen.
                    val now = state.entries.find { it.id == e.id } ?: e
                    if (many) {
                        Item({ Mark(now) }, now.title(state.book), listOfNotNull(now.how(state).ifEmpty { null }, state.day(now).takeIf { it != state.today }?.let(state::sayDay)).joinToString(" · "), now.sum(state).first, color = if (now.sum(state).second) colors.good else colors.text, last = now.id == reply.entries.last().id, label = "Change", onClick = { onFix(now) })
                    } else Column(Modifier.padding(start = Side, end = Side, bottom = 6.dp)) {
                        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(now.title(state.book), Modifier.weight(1f).tap(label = "Change") { onFix(now) }, style = Type.card, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val (sum, plus) = now.sum(state)
                            Text(sum, Modifier.tap(label = "Change the amount") { onAmount(now) }, if (plus) colors.good else colors.text, style = Type.card, maxLines = 1)
                        }
                        fun change(new: Entry) { actions.fix(now, new); picking = null }
                        val day = state.day(now)
                        when (picking?.takeIf { it.first == now.id }?.second) {
                            Picking.PLACE -> PlaceChips(state.book.accounts, now.account) { a -> if (a.id != now.account && now.kind == Kind.EXPENSE && now.note.isNotBlank() && twice(state, now, a.id)) moved = now.copy(account = a.id); change(now.copy(account = a.id, picked = true)) }
                            Picking.KIND -> KindChips(state, now.category) { change(now.copy(category = it)) }
                            Picking.BACK -> Backers(state, null, onNew = { onFix(now.owedBy("")) }) { who -> if (who != null) change(now.owedBy(who)) else picking = null }
                            Picking.DAY -> PickDay(day, { it <= state.today }, { picking = null }) { change(now.on(it, state)) }
                            null -> Chips {
                                if (now.kind == Kind.TRANSFER) Chip(now.how(state)) { onFix(now) }
                                else state.book.accounts.find { it.id == now.account }?.let { a ->
                                    val left = state.summary.accounts[a.id] ?: 0
                                    Chip(if (state.settings.hidden) a.name else "${a.name}, ${money.format(left)} ${if (now.totalChange > 0) "now" else "left"}", a.type.icon, more = true) { picking = now.id to Picking.PLACE }
                                }
                                if (now.kind == Kind.EXPENSE) Chip(now.category?.label ?: "What kind?", now.category.icon, more = true) { picking = now.id to Picking.KIND }
                                if (day != state.today) Chip(state.sayDay(day), R.drawable.ic_day, more = true) { picking = now.id to Picking.DAY }
                                if (now.kind == Kind.EXPENSE && now.paidBack == 0L && reply.entries.size == 1) Chip("I get it back", R.drawable.ic_restore) { picking = now.id to Picking.BACK }
                                // Ammu pays most of it: how much is one touch further.
                                if (now.kind == Kind.LEND && now.category != null && reply.entries.size == 1) Chip("Only a part", R.drawable.ic_split) { onFix(now) }
                                if (reply.borrowedFor()?.second?.id == now.id) Chip("Not spent yet", R.drawable.ic_restore) { actions.say("not spent yet") }
                            }
                        }
                    }
                }
                val short = reply.entries.map { it.account }.distinct().filter { id -> (state.summary.accounts[id] ?: 0) < 0 && state.book.accounts.any { it.id == id && it.type != app.hishab.core.AccountType.CREDIT } }
                val offer = moved
                val place = reply.missing?.takeIf { m -> state.book.accounts.none { it.name.equals(m.name, true) } }
                when {
                    place != null -> Column(Modifier.padding(start = Side, end = Side, top = 2.dp)) {
                        Text("You have no ${place.name} here yet.", color = colors.dim, style = Type.small)
                        // Someone who ticked "Mobile wallet" at the start most likely means that one.
                        state.book.accounts.find { it.name == WALLET && it.type == place.type }?.let { plain ->
                            TextLink("${place.name} is my mobile wallet", Modifier.offset(x = (-12).dp)) { actions.namePlaceFor(state.entries.filter { e -> reply.entries.any { it.id == e.id } }, plain, place.name) }
                        }
                        TextLink("Add ${place.name} and take it from there", Modifier.offset(x = (-12).dp)) { actions.addPlaceFor(state.entries.filter { e -> reply.entries.any { it.id == e.id } }, place) }
                    }
                    offer != null -> TextLink("Always pay ${offer.note.lowercase()} with ${state.book.name(offer.account)}", Modifier.padding(start = 8.dp)) {
                        actions.always(Parser.keyOf(offer.note), offer.account)
                        moved = null
                    }
                    short.isNotEmpty() -> Text("${state.book.name(short[0])} is below zero now. Say “I have 200 in ${state.book.name(short[0])}” to set what is in it.", Modifier.padding(start = Side, end = Side, top = 2.dp), colors.dim, style = Type.small)
                    reply.line != null && reply.line != "Changed" -> Text(reply.line, Modifier.padding(start = Side, end = Side, top = 2.dp), colors.dim, style = Type.small)
                }
            }
        }
        reply.ask?.let { Question(it, actions, saved = reply.entries.isNotEmpty()) }
        reply.who?.let { SameOne(state, it, reply.entries, actions) }
        reply.twin?.let { t ->
            Asking(t.id) {
                Text("Is it the same payment?", color = colors.onTouch, style = Type.strong)
                Text("A message told about ${t.title(state.book)}, ${money.format(t.amount)} from ${state.book.name(t.account)}.", Modifier.padding(top = 2.dp), colors.onTouch, style = Type.small)
                Chips(Modifier.padding(top = 11.dp)) {
                    Chip("Yes, count it once", ground = colors.field) { actions.say("count it once") }
                    Chip("No, two payments", ground = colors.field) { actions.say("two payments") }
                }
            }
        }
    }
}

/** Whether it is the same John. Once that is settled only a few quiet words are left, for when it is another one after all. */
@Composable
private fun SameOne(state: HomeState, who: Namesakes.Same, about: List<Entry>, actions: Actions) {
    val money = state.book.money
    fun between(name: String): String {
        // As it was before this: whose this is, is just what is being asked.
        val now = about.filter { it.person.equals(name, true) }.sumOf { when (it.kind) { Kind.LEND, Kind.PAY_BACK -> it.amount; Kind.BORROW, Kind.REPAY -> -it.amount; else -> 0L } }
        val net = (state.summary.owed.find { it.first.equals(name, true) }?.second ?: 0) - (state.summary.owes.find { it.first.equals(name, true) }?.second ?: 0) - now
        return if (state.settings.hidden || net == 0L) "" else if (net > 0) "owes you ${money.format(net)}" else "you owe ${money.format(-net)}"
    }
    if (!who.settled) Asking(who) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (who.all.size == 1) Initial(who.all[0], size = 36.dp)
            Column(Modifier.weight(1f).padding(start = if (who.all.size == 1) 11.dp else 0.dp)) {
                Text(if (who.all.size == 1) "The same ${who.all[0]} as before?" else "Which ${who.said} is it?", color = colors.onTouch, style = Type.strong)
                state.entries.filter { it.person.equals(who.now, true) }.drop(1).firstOrNull()?.takeIf { who.all.size == 1 }?.let { e -> Text("Last time: ${e.title(state.book).replaceFirstChar(Char::lowercase)}, ${state.sayDay(state.day(e)).replaceFirstChar(Char::lowercase)}", color = colors.onTouch, style = Type.small) }
            }
        }
        Chips(Modifier.padding(top = 11.dp)) {
            if (who.all.size == 1) {
                Chip("Always this ${who.said}", ground = colors.field) { actions.say("always ${who.all[0]}") }
                Chip("Yes, this time", ground = colors.field) { actions.say(who.all[0]) }
            } else who.all.take(6).forEach { name ->
                Row(Modifier.tap { actions.say(name) }.heightIn(min = 46.dp).background(colors.field, ControlShape).padding(start = 7.dp, end = 13.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Initial(name, size = 32.dp)
                    Column { Text(name, style = Type.small.copy(fontWeight = Type.strong.fontWeight), maxLines = 1); between(name).takeIf { it.isNotEmpty() }?.let { Text(it, color = colors.dim, style = Type.small, maxLines = 1) } }
                }
            }
            Chip("Another ${who.said}", R.drawable.ic_person_add, ground = colors.field) { actions.say("another ${who.said}") }
        }
    } else if (who.new) {
        var name by remember(who.now) { mutableStateOf("") }
        Column(Modifier.padding(start = Side, end = Side, top = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Initial(who.now, size = 36.dp)
                Text("This is a new ${who.said}, called ${who.now} for now. Is there a better name?", Modifier.padding(start = 11.dp), style = Type.small)
            }
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                val save = { if (name.isNotBlank()) actions.say("rename ${who.now} to ${name.trim()}") }
                NameField(name, "${who.said} from work", Modifier.weight(1f), onDone = save) { name = it }
                Small("Save", name.isNotBlank(), Modifier.semantics { contentDescription = "Save the name" }, onClick = save)
            }
        }
    } else Row(Modifier.padding(start = 8.dp)) {
        if (!who.always && who.all.size > 1) TextLink("Always ${who.now}") { actions.say("always ${who.now}") }
        TextLink("Another ${who.said}", color = colors.dim) { actions.say("another ${who.said}") }
    }
}

@Composable
internal fun KindChips(state: HomeState, current: Category?, onPick: (Category) -> Unit) = Chips { state.book.kinds.forEach { c -> Chip(c.label, c.icon, c == current) { onPick(c) } } }

/** The same time of day, on another day. */
internal fun Entry.on(day: LocalDate, state: HomeState): Entry =
    if (day == state.day(this)) this else copy(at = minOf(java.time.Instant.ofEpochMilli(at).atZone(state.zone).with(day).toInstant().toEpochMilli(), maxOf(state.now, at)))

@Composable
private fun Question(ask: Talk.Waiting, actions: Actions, quiet: Boolean = false, saved: Boolean = true) {
    Asking(ask.question) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ask.question, Modifier.weight(1f), colors.onTouch, style = Type.strong)
            // Without a receipt above it there is no other way out.
            if (!saved && !quiet) IconButton(R.drawable.ic_close, "Close", Modifier.offset(x = 10.dp), colors.onTouch, actions::closeReply)
        }
        if (!saved && !quiet) Text("Nothing is written down yet", Modifier.padding(top = 2.dp), colors.onTouch, style = Type.small)
        if (!quiet && ask.options.isNotEmpty()) Chips(Modifier.padding(top = 11.dp)) { ask.options.forEach { o -> Chip(o.label, ground = colors.field) { actions.say(o.say) } } }
    }
}

/** A question that waits. It rises out of the text box, because that is where the answer goes. */
@Composable
private fun Asking(what: Any, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val up = remember(what) { Animatable(0f) }
    LaunchedEffect(what) { up.animateTo(1f, tween(240, easing = Settle)) }
    Column(Modifier.graphicsLayer { translationY = (1 - up.value) * 28.dp.toPx(); alpha = up.value }.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth().background(colors.touch, ControlShape).padding(14.dp, 12.dp), content = content)
}
