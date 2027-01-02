package app.hishab

import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.TextAutoSize
import app.hishab.core.Habits
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Kind
import app.hishab.core.Parser
import java.time.LocalDate
import kotlin.math.abs

internal enum class Mode(val label: String, val hint: String) {
    SPENT("Spent", "What was it for?"),
    GOT("Got", "Where did it come from?"),
    MOVE("Move", ""),
    LENT("Lent", "Who has it?"),
}

/** Something to choose. [now] is for the ones that ask for a name first; the others only light up, and Save writes it down. */
private class Choice(val label: String, val icon: Int? = null, val now: Boolean = false, val pick: () -> Unit)
private enum class Open { PLACE, SHARE, BACK, PART, WHOSE, TO, PLACES }

/** Type an amount, touch a picture, done. For when tapping is easier than talking. */
@Composable
internal fun EntryScreen(state: HomeState, mode: Mode = Mode.SPENT, from: Long? = null, onSave: (List<Entry>, Int) -> Unit, onPerson: (Deal) -> Unit = {}, onSections: () -> Unit = {}, onClose: () -> Unit) {
    val money = state.book.money
    val accounts = state.book.accounts
    var mode by rememberSaveable { mutableStateOf(mode) }
    var text by rememberSaveable { mutableStateOf("") }
    // Null until somebody picks one: then the usual place for that kind of thing is used.
    var picked by rememberSaveable { mutableStateOf(from) }
    var to by rememberSaveable { mutableStateOf<Long?>(null) }
    var fee by rememberSaveable { mutableStateOf("") }
    var typingFee by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<Open?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var noting by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableIntStateOf(1) }
    var day by rememberSaveable { mutableLongStateOf(state.today.toEpochDay()) }
    var choosingDay by rememberSaveable { mutableStateOf(false) }
    var nudge by rememberSaveable { mutableStateOf(false) }
    // Paid from, or put in, several places at once: how much each.
    val parts = remember { mutableStateMapOf<Long, String>() }
    var part by remember { mutableStateOf<Long?>(null) }

    // Paid with one's own money, but somebody pays it back later.
    var backer by rememberSaveable { mutableStateOf<String?>(null) }
    // What was touched. Nothing is written down before Save.
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var newBacker by rememberSaveable { mutableStateOf(false) }
    // How much of it comes back. Empty is all of it.
    var back by rememberSaveable { mutableStateOf("") }
    // Whose money it is, when it isn't the owner's, and whether it was kept apart from the own places.
    var pot by rememberSaveable { mutableStateOf<Long?>(null) }
    var apart by rememberSaveable { mutableStateOf(false) }

    val amount = money.parse(text) ?: 0
    val account = picked ?: state.book.usual
    BackHandler { if (newBacker) newBacker = false else if (naming) naming = false else if (open == Open.PLACES) { open = null; parts.clear(); part = null } else onClose() }
    val share = if (mode == Mode.SPENT) amount / sharing * (sharing - 1) else 0
    val placed = parts.values.sumOf { money.parse(it) ?: 0 }
    val sorted = open == Open.PLACES
    val whose = state.book.pots.find { it.id == pot }?.takeIf { mode == Mode.SPENT || mode == Mode.GOT }
    val backPart = (money.parse(back) ?: 0).takeIf { backer != null && share == 0L && it in 1 until amount }
    fun save(entry: Entry) {
        if (amount <= 0) { nudge = true; return }
        val e = entry.copy(note = note.trim().ifEmpty { entry.note })
        val all = when {
            // What isn't said stays in the first place.
            sorted && placed in 1..amount -> {
                val left = amount - placed
                parts.mapNotNull { (id, t) -> ((money.parse(t) ?: 0) + if (id == account) left else 0).takeIf { it > 0 }?.let { e.copy(amount = it, account = id, picked = true) } }
                    .let { some -> if (left > 0 && account !in parts) some + e.copy(amount = left, picked = true) else some }
            }
            whose != null -> listOf(Entry(if (mode == Mode.SPENT) Kind.HELD_OUT else Kind.HELD_IN, amount, whose.id, person = note.trim().ifEmpty { chosen.orEmpty() }.ifEmpty { null }, paidBackAccount = account.takeIf { !apart }, picked = true))
            backPart != null -> Parser.shared(e, backPart, listOf(backer!!))
            share > 0 -> Parser.shared(e, share).map { if (it.kind == Kind.LEND && backer != null) it.copy(person = backer) else it }
            mode == Mode.SPENT && backer != null -> listOf(e.owedBy(backer!!))
            else -> listOf(e)
        }
        onSave(all, (state.today.toEpochDay() - day).toInt())
    }
    val byHand = picked != null
    val choices = when (mode) {
        Mode.SPENT -> state.book.kinds.map { c ->
            Choice(c.label, c.icon) { save(Entry(Kind.EXPENSE, amount, if (byHand) account else state.parser.payFor(note, c, amount), category = c, picked = byHand)) }
        }
        Mode.GOT ->
            listOf("Salary" to R.drawable.ic_cash, "Gift" to R.drawable.ic_giving, "Refund" to R.drawable.ic_shopping, "Other" to R.drawable.ic_other)
                .map { (what, icon) -> Choice(what, icon) { save(Entry(Kind.INCOME, amount, account, note = if (what == "Other") "" else what.lowercase(), picked = byHand)) } } +
                state.summary.owed.filter { it.first != Parser.FRIENDS }.take(3).map { (who, _) -> Choice(who) { save(Entry(Kind.REPAY, amount, account, person = who, picked = byHand)) } } +
                Choice("Borrowed", R.drawable.ic_person_add, now = true) { if (amount > 0) naming = true else nudge = true }
        Mode.LENT ->
            listOf(Choice("New", R.drawable.ic_person_add, now = true) { if (amount > 0) naming = true else nudge = true }) +
                (state.summary.owed.map { it.first } + state.people).distinctBy { it.lowercase() }.filter { it != Parser.FRIENDS }.take(7).map { who -> Choice(who) { save(Entry(Kind.LEND, amount, account, person = who, picked = byHand)) } }
        Mode.MOVE -> emptyList()
    }

    if (naming) {
        val lending = mode == Mode.LENT
        AskName(if (lending) "Who are you lending to?" else "Who lent it to you?", name, { name = it }, "${if (lending) "Lend" else "Borrow"} ${money.format(amount)}", { naming = false }) {
            save(Entry(if (lending) Kind.LEND else Kind.BORROW, amount, account, person = name.trim(), picked = byHand))
        }
        return
    }

    if (newBacker) {
        AskName("Who pays you back?", name, { name = it }, "That's who", { newBacker = false }) { backer = name.trim(); name = ""; newBacker = false; open = Open.PART }
        return
    }

    val short = short()
    Column(Modifier.fillMaxSize().background(colors.ground).navigationBarsPadding().imePadding().padding(bottom = 12.dp)) {
        OnTop { Column(Modifier.weight(1f).fillMaxWidth().background(colors.ground).statusBarsPadding().padding(start = Side, end = Side, top = 6.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val modes = if (accounts.size > 1) Mode.entries else Mode.entries - Mode.MOVE
            Segments(modes.map { it.label }, modes.indexOf(mode), Modifier.weight(1f)) { mode = modes[it]; nudge = false; chosen = null; open = null; parts.clear(); part = null }
            IconButton(R.drawable.ic_close, "Close", Modifier.offset(x = 10.dp), onClick = onClose)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.Center, Alignment.CenterHorizontally) {
            TypedAmount(text, money, Modifier.padding(bottom = if (short) 2.dp else 8.dp))
            when {
                mode == Mode.MOVE -> MoveBetween(state, account, to ?: accounts.firstOrNull { it.id != account }?.id, open, { open = it }, { picked = it; if (to == it) to = null }, { to = it }, fee, typingFee) { typingFee = !typingFee }
                sorted -> Sorting(state, amount, placed, parts, part ?: account) { part = it }
                open == Open.PLACE && whose != null -> Through(state, mode == Mode.SPENT, account.takeIf { !apart }) { apart = it == null; if (it != null) picked = it; open = null }
                open == Open.PLACE -> PlaceChips(accounts, account, center = true) { picked = it.id; open = null }
                open == Open.SHARE -> Chips(center = true) { (1..6).forEach { n -> Chip(if (n == 1) "Just me" else "$n of us", on = n == sharing) { sharing = n; open = null } } }
                open == Open.BACK -> Backers(state, backer, center = true, onNew = { newBacker = true }) { backer = it; back = ""; open = if (it == null) null else Open.PART }
                open == Open.PART && backer != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("How much does $backer pay back?", Modifier.padding(bottom = 8.dp), colors.dim, style = Type.small)
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        @Composable fun half(label: String, sum: Long, at: Int) = Column(Modifier.weight(1f).background(colors.calm[at % colors.calm.size].first, BlockShape).padding(13.dp, 9.dp).semantics(mergeDescendants = true) {}) { Text(label, color = colors.calm[at % colors.calm.size].second, style = Type.small, maxLines = 1); Text(money.format(sum), color = colors.calm[at % colors.calm.size].second, style = Type.glance, maxLines = 1) }
                        half(backer!!, backPart ?: amount, 0); half("You", amount - (backPart ?: amount), 1)
                    }
                    Chips(Modifier.padding(top = 8.dp), center = true) { Chip("All of it", on = backPart == null) { back = "" }; if (amount > 1) Chip("Half") { back = money.toTyped(amount / 2) }; Chip("Done", R.drawable.ic_check) { open = null } }
                }
                open == Open.WHOSE -> Chips(center = true) {
                    Chip("Mine", on = pot == null) { pot = null; open = null }
                    state.book.pots.forEach { p -> Chip(p.name, p.type.icon, on = pot == p.id) { pot = p.id; backer = null; sharing = 1; if (!byHand) state.where(p.id)?.let { picked = it }; open = null } }
                }
                else -> Chips(center = true) {
                    accounts.find { it.id == account }?.let { a -> if (whose != null && apart) Chip("Kept apart", whose.type.icon, more = true) { open = Open.PLACE } else Chip("${if (mode == Mode.GOT) "Into" else "From"} ${a.name}", a.type.icon, more = accounts.size > 1) { if (accounts.size > 1 || whose != null) open = Open.PLACE } }
                    if (state.book.pots.isNotEmpty() && (mode == Mode.SPENT || mode == Mode.GOT)) Chip(whose?.name ?: "My money", AccountType.HELD.icon, on = whose != null, more = true) { open = Open.WHOSE }
                    Chip(state.sayDay(LocalDate.ofEpochDay(day)), R.drawable.ic_day, more = true) { choosingDay = true }
                    if (mode == Mode.SPENT && whose == null) Chip(if (sharing == 1) "With friends" else "$sharing of us", R.drawable.ic_people, on = sharing > 1) { open = Open.SHARE }
                    if (mode == Mode.SPENT && whose == null) Chip(backer?.let { b -> "$b pays " + (backPart?.let(money::format) ?: "me") + " back" } ?: "I get it back", R.drawable.ic_restore, on = backer != null) { open = Open.BACK }
                    if ((mode == Mode.SPENT || mode == Mode.GOT) && accounts.size > 1 && amount > 0 && sharing == 1 && whose == null && backer == null) Chip("Several places", R.drawable.ic_split) { open = Open.PLACES; part = account }
                    if (mode != Mode.LENT && !noting) Chip("Note", R.drawable.ic_note) { noting = true }
                }
            }
            if (noting && !sorted) NameField(note, "What was it?", Modifier.padding(top = 10.dp), long = 60) { note = it }
            if (share > 0) Text("Your part ${money.format(amount - share)}, ${backer?.let { "$it owes" } ?: "friends owe"} ${money.format(share)}", Modifier.padding(top = 10.dp), colors.dim, style = Type.small)
        }
        } }
        Column(Modifier.padding(start = Side, end = Side, top = 10.dp)) {
        if (choices.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(bottom = if (short) 2.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val much = sorted && placed > amount
                Text(if (much) "That's ${money.format(placed - amount)} too much" else if (whose != null) "What was it? You can skip this" else mode.hint, Modifier.weight(1f), if (much) colors.bad else colors.dim, style = Type.small)
                if (mode == Mode.SPENT) TextLink("Add or change", Modifier.offset(x = 12.dp), onClick = onSections)
            }
            LazyVerticalGrid(
                GridCells.Fixed(4), Modifier.height(if (short) 124.dp else 168.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) { items(choices) { c -> Kind(c, c.label == chosen, short) { if (c.now) c.pick() else chosen = if (chosen == c.label) null else c.label } } }
        }
        Pad(if (open == Open.PART) back else if (typingFee) fee else if (sorted) parts[part ?: account].orEmpty() else text, money, Modifier.padding(top = if (short) 4.dp else 8.dp).height(if (short) 160.dp else 216.dp)) {
            if (open == Open.PART) back = it else if (typingFee) fee = it else if (sorted) parts[part ?: account] = it else text = it
            nudge = false
        }
        if (mode != Mode.MOVE) {
            val pick = choices.find { it.label == chosen && !it.now }
            // The button says what is missing, and then exactly what it is going to do.
            val sum = money.format(amount)
            val says = when {
                amount <= 0 -> "Type how much"
                sorted && placed > amount -> "Too much is placed"
                whose != null -> if (mode == Mode.SPENT) "Save: ${whose.name} pays $sum" else "Save $sum for ${whose.name}"
                pick == null -> when (mode) { Mode.LENT -> "Pick who has it"; Mode.GOT -> "Pick where it came from"; else -> "Pick what it was for" }
                mode == Mode.LENT -> "Save: ${pick.label} owes you $sum"
                mode == Mode.GOT && state.summary.owed.any { it.first == pick.label } -> "Save: ${pick.label} paid back $sum"
                mode == Mode.GOT -> if (pick.label == "Other") "Save $sum that came in" else "Save $sum, ${pick.label.lowercase()}"
                backPart != null -> "Save: $backer owes ${money.format(backPart)}, ${money.format(amount - backPart)} is yours"
                backer != null && share == 0L -> "Save: $backer owes you $sum"
                else -> "Save $sum for ${pick.label}"
            }
            BigButton(says, Modifier.padding(top = if (short) 6.dp else 10.dp), amount > 0 && (pick != null || whose != null) && !(sorted && placed > amount)) { if (whose != null) save(Entry(Kind.EXPENSE, amount, account)) else pick?.pick?.invoke() }
        }
        if (mode == Mode.MOVE) {
            val target = to ?: accounts.firstOrNull { it.id != account }?.id
            BigButton(when { amount <= 0 -> "Type how much"; target == null -> "Pick where it goes"; else -> "Move ${money.format(amount)} to ${state.book.name(target)}" }, Modifier.padding(top = 12.dp), amount > 0 && target != null) { save(Entry(Kind.TRANSFER, amount, account, toAccount = target, fee = money.parse(fee) ?: 0, picked = true)) }
        }
        }
    }
    if (choosingDay) PickDay(LocalDate.ofEpochDay(day), { it <= state.today }, { choosingDay = false }) { day = it.toEpochDay(); choosingDay = false }
}

@Composable
private fun MoveBetween(state: HomeState, from: Long, to: Long?, open: Open?, onOpen: (Open?) -> Unit, onFrom: (Long) -> Unit, onTo: (Long) -> Unit, fee: String, typingFee: Boolean, onFee: () -> Unit) {
    val accounts = state.book.accounts
    val money = state.book.money
    fun named(id: Long?) = accounts.find { it.id == id }
    when (open) {
        Open.PLACE -> PlaceChips(accounts, from, center = true) { onFrom(it.id); onOpen(null) }
        Open.TO -> PlaceChips(accounts.filter { it.id != from }, to, center = true) { onTo(it.id); onOpen(null) }
        else -> Chips(center = true) {
            named(from)?.let { Chip("From ${it.name}", it.type.icon, more = true) { onOpen(Open.PLACE) } }
            named(to)?.let { Chip("To ${it.name}", it.type.icon, more = true) { onOpen(Open.TO) } }
            val cost = money.parse(fee) ?: 0
            Chip(if (typingFee) "Fee ${money.format(cost)}. Done?" else if (cost > 0) "Fee ${money.format(cost)}" else "Add a fee", R.drawable.ic_bills, on = typingFee, onClick = onFee)
        }
    }
}

/** One sum over several places. Touch a place, type its part; the rest goes to the usual one. */
@Composable
private fun Sorting(state: HomeState, amount: Long, placed: Long, parts: Map<Long, String>, active: Long, onPick: (Long) -> Unit) {
    val money = state.book.money
    Column(Modifier.fillMaxWidth()) {
        state.book.accounts.filter { it.type != AccountType.CREDIT }.forEach { a ->
            val on = a.id == active
            Row(
                Modifier.fillMaxWidth().tap(give = 0.01f) { onPick(a.id) }.background(if (on) colors.soft else colors.ground, ControlShape).heightIn(min = 44.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Picture(a.type.icon, colors.accent, size = 20.dp)
                Text(a.name, Modifier.weight(1f).padding(start = 12.dp), style = Type.strong)
                val typed = parts[a.id].orEmpty()
                Text(if (typed.isEmpty()) "0" else money.typed(typed), color = if (typed.isEmpty()) colors.dim else colors.text, style = Type.strong)
            }
        }
        val left = amount - placed
        if (left > 0) Text("${money.format(left)} left. It goes to ${state.book.name(state.book.usual)} if you leave it.", Modifier.padding(top = 6.dp, start = 12.dp), colors.dim, style = Type.small)
    }
}

/** One thing to choose. The chosen one stands out by its edge and a check, not by its colour alone. */
@Composable
private fun Kind(choice: Choice, on: Boolean, short: Boolean, onClick: () -> Unit) {
    val (ground, ink) = ownColor(choice.icon ?: choice.label.lowercase().hashCode())
    val edge by animateDpAsState(if (on) 3.dp else 0.dp, tween(140), label = "chosen")
    Box(Modifier.semantics { selected = on }.tap(give = 0.05f, onClick = onClick).fillMaxWidth().height(if (short) 58.dp else 80.dp).background(if (on) colors.text else ground, ControlShape).padding(edge).background(ground, RoundedCornerShape(12.dp))) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            if (choice.icon != null) Picture(choice.icon, ink, size = if (short) 22.dp else 27.dp)
            else Text(choice.label.take(1).uppercase(), color = ink, style = Type.card)
            // The one long name of the usual ones, where a small phone with large letters has no room for it.
            Text(if (choice.label == "Transportation" && !roomy()) "Transport" else choice.label, Modifier.padding(top = if (short) 2.dp else 7.dp, start = 3.dp, end = 3.dp), ink, style = Type.small.copy(fontSize = 13.sp), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(9.sp, 13.sp, 0.5.sp))
        }
        if (on) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp).background(ink, CircleShape), Alignment.Center) { Picture(R.drawable.ic_check, ground, size = 12.dp) }
    }
}

/** The same purchase, but it was for somebody who pays it back. It leaves the place it was paid from and is not spending. */
internal fun Entry.owedBy(who: String) = copy(kind = Kind.LEND, person = who, paidBack = 0, paidBackAccount = null)

/** The same, but it was other people's money. The place it came into or was paid from stays, and it is neither earned nor spent. */
internal fun Entry.heldBy(pot: Long) = Entry(if (kind == Kind.INCOME) Kind.HELD_IN else Kind.HELD_OUT, amount, pot, person = note.ifEmpty { null }, paidBackAccount = account, at = at, id = id, picked = true)

/** Who pays it back: the people that are known, work, or somebody new. Null is nobody. */
@Composable
internal fun Backers(state: HomeState, current: String?, center: Boolean = false, nobody: Boolean = true, onNew: () -> Unit, onPick: (String?) -> Unit) {
    val known = remember(state.entries) { (state.summary.owed.map { it.first } + state.people + "Work").distinctBy { it.lowercase() }.filter { it != Parser.FRIENDS } }
    Text("Who pays you back?", if (center) Modifier.fillMaxWidth().padding(bottom = 8.dp) else Modifier.padding(bottom = 8.dp), colors.dim, style = Type.small, textAlign = if (center) TextAlign.Center else TextAlign.Start)
    Chips(center = center) {
        if (nobody && current != null) Chip("Nobody", R.drawable.ic_close) { onPick(null) }
        (known.filter { it != "Work" }.take(6) + known.filter { it == "Work" }).forEach { who -> Chip(who, if (who == "Work") R.drawable.ic_own_briefcase else null, on = who == current) { onPick(who) } }
        Chip("Someone else", R.drawable.ic_person_add, onClick = onNew)
    }
}

// ---- Changing something ----

private val CHANGES = listOf(
    Kind.EXPENSE to "Spent", Kind.INCOME to "Came in", Kind.TRANSFER to "Moved", Kind.LEND to "Lent", Kind.REPAY to "Paid me back", Kind.BORROW to "Borrowed", Kind.PAY_BACK to "I paid back",
)

/** Everything about one entry, each part open to change. */
@Composable
internal fun FixScreen(state: HomeState, entry: Entry, onSave: (Entry) -> Unit, onDelete: () -> Unit, onAgain: () -> Unit, straight: Boolean = false, back: Boolean = false, /** Made into two: what stays the owner's, and what comes back. */ onSplit: (List<Entry>) -> Unit = {}, onClose: () -> Unit) {
    val money = state.book.money
    var text by rememberSaveable { mutableStateOf(money.toTyped(abs(entry.amount))) }
    var typing by rememberSaveable { mutableStateOf(straight) }
    var note by rememberSaveable { mutableStateOf(entry.note) }
    var person by rememberSaveable { mutableStateOf(entry.person.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(if (back) Kind.LEND else entry.kind) }
    var e by remember { mutableStateOf(entry) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var fee by rememberSaveable { mutableStateOf(if (entry.fee > 0) money.toTyped(entry.fee) else "") }
    var part by rememberSaveable { mutableStateOf("") }
    BackHandler { if (typing || open != null) { typing = false; open = null } else onClose() }

    val amount = money.parse(text) ?: 0
    val day = state.day(e)
    val accounts = state.book.accounts
    // Forgotten money that turns out to be something stops being a mystery.
    val gap = entry.kind == Kind.CORRECTION
    val fixed = entry.kind == Kind.OPENING || entry.kind == Kind.GIVE_UP
    val needsPerson = kind == Kind.LEND || kind == Kind.REPAY || kind == Kind.BORROW || kind == Kind.PAY_BACK
    val new = run {
        val base = e.copy(kind = kind, note = note.trim(), person = person.trim().ifEmpty { null }, fee = if (kind == Kind.TRANSFER) money.parse(fee) ?: 0 else if (kind == entry.kind) entry.fee else 0)
        when {
            gap && kind == Kind.CORRECTION -> base.copy(amount = if (entry.amount < 0) -amount else amount)
            kind == Kind.EXPENSE -> base.copy(amount = amount, toAccount = null, note = if (gap && note == entry.note) "" else note.trim())
            kind == Kind.TRANSFER -> base.copy(amount = amount, category = null, person = null, paidBack = 0, toAccount = e.toAccount ?: accounts.firstOrNull { it.id != e.account }?.id)
            else -> base.copy(amount = if (entry.amount < 0) -amount else amount, category = if (kind == Kind.LEND) e.category else null, toAccount = null, paidBack = 0, paidBackAccount = null)
        }
    }
    val good = (amount > 0 || fixed) && (!needsPerson || person.isNotBlank()) && (kind != Kind.TRANSFER || new.toAccount != null)

    Column(Modifier.fillMaxSize().background(colors.ground).navigationBarsPadding().imePadding()) {
        OnTop { Column(Modifier.fillMaxWidth().background(colors.ground).statusBarsPadding().padding(bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(8.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(R.drawable.ic_back, "Back", onClick = onClose)
            Box(Modifier.weight(1f))
            if (entry.kind == Kind.EXPENSE || entry.kind == Kind.INCOME || entry.kind == Kind.TRANSFER) IconButton(R.drawable.ic_repeat, "Do it again now", onClick = onAgain)
            IconButton(R.drawable.ic_trash, "Delete", onClick = onDelete)
        }
            Column(Modifier.fillMaxWidth().tap(give = 0.01f, label = "Change the amount") { typing = !typing; open = null }.padding(Side, 4.dp)) {
                TypedAmount(text, money)
                val about = remember(state.entries, entry) { if (state.settings.hidden) null else Habits.about(entry, state.entries, money) }
                if (!typing) Text(about ?: "Touch the amount to change it", color = colors.dim, style = Type.small)
            }
        } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (kind != Kind.CORRECTION && kind != Kind.TRANSFER && !fixed && !needsPerson) NameField(note, "What was it?", Modifier.padding(start = Side, end = Side, top = 14.dp), long = 60) { note = it }
            if (needsPerson || kind == Kind.EXPENSE && entry.person != null) NameField(person, "Who?", Modifier.padding(start = Side, end = Side, top = 14.dp)) { person = it }
            if (needsPerson) NameField(note, "What for? You can skip this", Modifier.padding(start = Side, end = Side, top = 8.dp), long = 60) { note = it }
            Column(Modifier.padding(top = 10.dp)) {
                if (!fixed) Part("What happened", CHANGES.find { it.first == kind }?.second ?: entry.note, R.drawable.ic_swap, "kind", open, { open = it; typing = false }) {
                    Chips { CHANGES.filter { it.first != Kind.TRANSFER || accounts.size > 1 }.forEach { (k, label) -> Chip(label, on = k == kind) { kind = k; open = null } } }
                }
                if (kind == Kind.EXPENSE) Part("Kind", e.category?.label ?: "Not picked yet", e.category.icon, "category", open, { open = it; typing = false }) { KindChips(state, e.category) { e = e.copy(category = it); open = null } }
                Part(if (kind == Kind.INCOME || kind == Kind.REPAY || kind == Kind.BORROW) "Into" else "From", state.book.name(e.account), accounts.find { it.id == e.account }?.type?.icon ?: R.drawable.ic_wallet, "place", open, { open = it; typing = false }) {
                    PlaceChips(accounts, e.account) { e = e.copy(account = it.id, picked = true, toAccount = e.toAccount.takeIf { t -> t != it.id }); open = null }
                }
                if (kind == Kind.TRANSFER) {
                    Part("To", state.book.name(new.toAccount), accounts.find { it.id == new.toAccount }?.type?.icon ?: R.drawable.ic_wallet, "to", open, { open = it; typing = false }) {
                        PlaceChips(accounts.filter { it.id != e.account }, new.toAccount) { e = e.copy(toAccount = it.id); open = null }
                    }
                    Part("Fee", if ((money.parse(fee) ?: 0) > 0) money.format(money.parse(fee)!!) else "None", R.drawable.ic_bills, "fee", open, { open = it; typing = false }) { Pad(fee, money, Modifier.height(200.dp)) { fee = it } }
                }
                if (kind == Kind.EXPENSE && entry.paidBack == 0L) Part("Do you get it back?", "No, it's mine", R.drawable.ic_restore, "back", open, { open = it; typing = false }) {
                    Backers(state, null, onNew = { kind = Kind.LEND; person = ""; open = null }) { who -> if (who != null) { kind = Kind.LEND; person = who }; open = null }
                }
                if (kind == Kind.EXPENSE && entry.paidBack > 0) Item({ Tile(R.drawable.ic_people) }, "Others gave back", state.book.name(entry.paidBackAccount ?: entry.account), money.format(entry.paidBack))
                val some = (money.parse(part) ?: 0).takeIf { kind == Kind.LEND && it in 1 until amount }
                if (kind == Kind.LEND && person.isNotBlank()) Part("How much comes back?", if (some == null) "All of it" else "${money.format(some)}, ${money.format(amount - some)} is yours", R.drawable.ic_split, "part", open, { open = it; typing = false }) {
                    Chips(Modifier.padding(bottom = 8.dp)) { Chip("All of it", on = some == null) { part = "" }; Chip("Half") { part = money.toTyped(amount / 2) } }
                    Pad(part, money, Modifier.height(200.dp)) { part = it }
                }
                if ((kind == Kind.EXPENSE || kind == Kind.INCOME) && kind == entry.kind && entry.paidBack == 0L && state.book.pots.isNotEmpty()) Part("Whose money?", "Mine", AccountType.HELD.icon, "whose", open, { open = it; typing = false }) {
                    Chips { Chip("Mine", on = true) { open = null }; state.book.pots.forEach { p -> Chip(p.name, p.type.icon) { onSave(new.heldBy(p.id)) } } }
                }
                Part("Day", state.sayDay(day), R.drawable.ic_day, "day", open, { open = it; typing = false }, last = true) {}
            }
            // The same thing before, or else others of its kind: something to hold it against.
            if (!typing) {
                val before = remember(state.entries, entry) { state.entries.filter { it.id != entry.id && it.kind == entry.kind }.sortedByDescending { it.at } }
                val same = before.filter { entry.note.isNotBlank() && it.note.equals(entry.note, ignoreCase = true) || entry.person != null && it.person == entry.person }
                val others = same.ifEmpty { before.filter { entry.kind != Kind.EXPENSE || it.category == entry.category } }.take(4)
                if (others.isNotEmpty()) Section(if (same.isNotEmpty()) "Before this" else if (entry.kind == Kind.EXPENSE) "Other ${(entry.category?.label ?: "things").lowercase()}" else "Others like it") {
                    others.forEach { o -> Item({ Mark(o) }, o.title(state.book), state.sayDay(state.day(o)), if (state.settings.hidden) HIDDEN else o.sum(state).first, last = o === others.last()) }
                }
            }
        }
        if (typing) Pad(text, money, Modifier.padding(horizontal = Side).height(if (short()) 190.dp else 240.dp)) { text = it }
        BigButton("Save", Modifier.padding(start = Side, end = Side, top = 10.dp, bottom = 12.dp), good) {
            val some = (money.parse(part) ?: 0).takeIf { kind == Kind.LEND && it in 1 until amount }
            if (some != null) onSplit(Parser.shared(new.copy(kind = Kind.EXPENSE, person = null), some, listOf(person.trim())).map { it.copy(at = new.at) }) else onSave(new)
        }
    }
    if (open == "day") PickDay(day, { it <= state.today }, { open = null }) { e = e.on(it, state); open = null }
}

/** One thing about an entry. Touching it opens the choices right there. */
@Composable
private fun Part(name: String, value: String, icon: Int, key: String, open: String?, onOpen: (String?) -> Unit, last: Boolean = false, choices: @Composable ColumnScope.() -> Unit) {
    Item({ Tile(icon) }, value, name, last = last || open == key, arrow = open != key, onClick = { onOpen(if (open == key) null else key) }, label = "Change")
    if (open == key && key != "day") Column(Modifier.fillMaxWidth().padding(start = Side, end = Side, bottom = 14.dp), content = choices)
}

@Composable
internal fun AskName(question: String, name: String, onName: (String) -> Unit, button: String, onBack: () -> Unit, allowed: Boolean = true, placeholder: String = "Their name", under: @Composable () -> Unit = {}, onDone: () -> Unit) {
    // Typing a name is the only thing to do here, so the keyboard is already open.
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    Column(Modifier.fillMaxSize().background(colors.ground).systemBarsPadding().imePadding().padding(start = Side, end = Side, top = 6.dp)) {
        IconButton(R.drawable.ic_back, "Back", Modifier.offset(x = (-12).dp), onClick = onBack)
        Text(question, Modifier.padding(top = 6.dp, bottom = 16.dp).semantics { heading() }, style = Type.title)
        NameField(name, placeholder, Modifier.focusRequester(field).semantics { contentDescription = placeholder }, onDone = { if (allowed && name.isNotBlank()) onDone() }, onChange = onName)
        BigButton(button, Modifier.padding(top = 12.dp), allowed && name.isNotBlank(), onClick = onDone)
        under()
    }
}
