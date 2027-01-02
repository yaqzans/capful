package app.hishab

import app.hishab.core.AccountType
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hishab.core.Habits
import app.hishab.core.Account
import app.hishab.core.Category
import app.hishab.core.Entry
import app.hishab.core.Currencies
import app.hishab.core.Kind
import app.hishab.core.Ledger
import app.hishab.core.Parser

/** Ways money moves between two people. */
internal enum class Deal(val title: (String) -> String, val button: String, val into: Boolean) {
    GIVE({ "Give $it money" }, "To keep", false),
    LEND({ "Lend to $it" }, "Lend", false),
    REPAID({ "$it paid you back" }, "Save", true),
    BORROW({ "Borrow from $it" }, "Borrow", true),
    PAY_BACK({ "Pay $it back" }, "Save", false),
    OWE({ "You owe $it" }, "Save", false),
}

/** What is between you and people, and other people's money you look after. Part of the Money section. */
internal fun LazyListScope.people(state: HomeState, open: (Over) -> Unit) {
    val s = state.summary
    val busy = (s.owed + s.owes).map { it.first.lowercase() }.toSet()
    val others = state.entries.filter { it.person != null && it.person != Parser.FRIENDS && it.heldMoves.isEmpty() }.map { it.person!! }.plus(state.settings.added).distinctBy { it.lowercase() }.filter { it.lowercase() !in busy }
    item("give") {
        Section("Between you and people") {
            if (busy.isEmpty() && others.isEmpty()) Text("Lent someone money, or owe some? It stays here until it's paid back, bit by bit if you like.", Modifier.padding(start = Side, end = Side, bottom = 10.dp), colors.dim, style = Type.small)
            Row(Modifier.padding(horizontal = Side), Arrangement.spacedBy(8.dp)) {
                listOf("Give" to null, "Lend" to Deal.LEND, "Borrow" to Deal.BORROW).forEachIndexed { i, (label, how) -> BigButton(label, Modifier.weight(1f), paint = colors.calm[i % colors.calm.size]) { open(Over.Give(null, how)) } }
            }
        }
    }
    if (others.isEmpty()) item("add") { TextLink("Add someone", Modifier.padding(start = 8.dp, top = 4.dp)) { open(Over.NewPerson) } }
    item("owed") { Owed(state, open) }
    if (others.isNotEmpty()) item("others") {
        Section("All settled", action = "Add someone" to { open(Over.NewPerson) }) { others.forEach { who -> Item({ Initial(who) }, who, last(state, who), last = who == others.last(), arrow = true, onClick = { open(Over.Person(who)) }) } }
    }
}

private fun last(state: HomeState, who: String): String = state.entries.firstOrNull { it.person.equals(who, ignoreCase = true) }?.let { "${it.title(state.book)}, ${state.sayDay(state.day(it)).replaceFirstChar(Char::lowercase)}" }.orEmpty()

/** What is between you and one person, and everything that got it there. */
@Composable
internal fun PersonScreen(state: HomeState, person: String, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    var who by rememberSaveable(person) { mutableStateOf(person) }
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    val money = state.book.money
    val theirs = state.summary.owed.find { it.first.equals(who, ignoreCase = true) }?.second ?: 0
    val mine = state.summary.owes.find { it.first.equals(who, ignoreCase = true) }?.second ?: 0
    val history = remember(state.entries, who) { state.entries.filter { it.person.equals(who, ignoreCase = true) } }
    var choosing by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    val due = state.settings.due(who)
    val context = LocalContext.current
    Page(null, onClose = onClose, corner = { IconButton(R.drawable.ic_pencil, "Change the name", color = colors.onHero) { naming = if (naming == null) who else null } }) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = Side)) {
                    naming?.let { new ->
                        val taken = !new.trim().equals(who, true) && state.everybody.any { it.equals(new.trim(), true) }
                        Row(Modifier.padding(bottom = if (taken) 4.dp else 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            NameField(new, "Their name", Modifier.weight(1f)) { naming = it }
                            Small("Save", new.isNotBlank() && !taken) { if (new.isNotBlank() && !taken) { actions.renamePerson(who, new.trim()); who = new.trim(); naming = null } }
                        }
                        if (taken) Text("You already have somebody called that.", Modifier.padding(bottom = 12.dp), colors.dim, style = Type.small)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Initial(who, size = 52.dp)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(who, Modifier.semantics { heading() }, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val since = remember(history) { Habits.since(history) }?.let { java.time.Instant.ofEpochMilli(it).atZone(state.zone).toLocalDate() }?.takeIf { it < state.today }
                            val from = if (since == null) "" else " since ${state.sayDay(since).replaceFirstChar { c -> if (state.sayDay(since) == "Yesterday") c.lowercase() else c.toString() }}"
                            Text(if (theirs > 0) "Owes you$from" else if (mine > 0) "You owe them$from" else "Nothing between you", color = colors.dim)
                            val usually = remember(history) { Habits.paysBackIn(history) }
                            if (theirs > 0 && usually != null) Text("Usually pays back within ${if (usually == 1) "a day" else "$usually days"}", color = colors.dim, style = Type.small)
                        }
                    }
                    if (theirs > 0 || mine > 0) {
                        if (state.settings.hidden) Text(HIDDEN, Modifier.padding(top = 14.dp), style = Type.number)
                        else Amount(money.plain(maxOf(theirs, mine)), money, Modifier.padding(top = 14.dp))
                        // Paid back bit by bit: how far along it is.
                        val back = history.filter { it.kind == if (theirs > 0) Kind.REPAY else Kind.PAY_BACK }.sumOf { it.amount }
                        val whole = back + maxOf(theirs, mine)
                        if (!state.settings.hidden) {
                            val full by animateFloatAsState(back.toFloat() / whole, tween(700, easing = Settle), label = "back")
                            val (track, fill) = colors.soft to colors.accent
                            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(8.dp).drawBehind {
                                val r = CornerRadius(size.height / 2)
                                drawRoundRect(track, cornerRadius = r); if (back > 0) drawRoundRect(fill, size = Size(maxOf(size.width * full, size.height), size.height), cornerRadius = r)
                            })
                            Text(if (back == 0L) "Nothing back yet" else "${money.format(back)} of ${money.format(whole)} is back", Modifier.padding(top = 6.dp), colors.dim, style = Type.small)
                        }
                    }
                    if (history.isEmpty()) TextLink("Remove $who", Modifier.offset(x = (-12).dp), colors.bad) { actions.set(Settings.PEOPLE, state.settings.added.filterNot { it.equals(who, true) }.joinToString("\n")); onClose() }
                    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(8.dp)) {
                        when {
                            theirs > 0 -> {
                                BigButton("Paid you back", Modifier.weight(1f)) { open(Over.Give(who, Deal.REPAID)) }
                                BigButton("Lend more", Modifier.weight(1f), quiet = true) { open(Over.Give(who, Deal.LEND)) }
                            }
                            mine > 0 -> {
                                BigButton("Pay back", Modifier.weight(1f)) { open(Over.Give(who, Deal.PAY_BACK)) }
                                BigButton("Borrow more", Modifier.weight(1f), quiet = true) { open(Over.Give(who, Deal.BORROW)) }
                            }
                            else -> {
                                BigButton("Give", Modifier.weight(1f)) { open(Over.Give(who)) }
                                BigButton("Borrow", Modifier.weight(1f), quiet = true) { open(Over.Give(who, Deal.BORROW)) }
                            }
                        }
                    }
                    if (theirs > 0 || mine > 0) Chips(Modifier.padding(top = 10.dp)) {
                        Chip(if (due == null) "Set a day for it" else "By ${state.sayDay(due)}", R.drawable.ic_day, more = due != null) { choosing = true }
                        if (due != null) Chip("No day") { actions.set(Settings.dueKey(who), null) }
                        if (theirs > 0) {
                            // Opens the phone's own share list. Nothing is sent until the owner picks someone and presses send.
                            Chip("Remind them", R.drawable.ic_message) {
                                val text = "Hey! A little reminder about the ${money.format(theirs)} from before. Whenever it suits you :)"
                                runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
                            }
                            Chip("They won't pay") { sure = true }
                        }
                    }
                }
                if (sure) Notice(R.drawable.ic_ask, "Stop waiting for ${money.format(theirs)}?", detail = "What you lent since you started counts as spent then.") {
                    Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                        Small("Yes, let it go", true) { actions.giveUp(who); sure = false }
                        Small("Keep waiting") { sure = false }
                    }
                }
            }
            if (history.isNotEmpty()) item {
                Section("What happened") {
                    history.forEach { e -> EntryRow(state, e, e == history.last(), day = true) { if (e.aside) open(Over.Pot(e.account)) else open(Over.Fix(e.id)) } }
                }
            }
            // With little to show there is room to say that all of this also works by just telling it.
            if (history.size < 4) item {
                val some = Currencies.example(money.code)
                Section("You can also just say") {
                    if (theirs > 0) Item({ Tile(R.drawable.ic_money_in) }, "“$who gave me $some back”", "Part of it is fine too")
                    if (mine > 0) Item({ Tile(R.drawable.ic_lend) }, "“paid $who back $some”", "Part of it is fine too")
                    Item({ Tile(R.drawable.ic_food) }, "“lunch 24 split with $who”", "Their half is waited for")
                    Item({ Tile(R.drawable.ic_people) }, "“$who paid 18 for my ticket”", "Then you owe it back", last = true)
                }
            }
        }
    }
    if (choosing) PickDay(due ?: state.today.plusDays(7), { it >= state.today }, { choosing = false }) { actions.set(Settings.dueKey(who), it.toEpochDay().toString()); choosing = false }
}

/** Hand money to someone or get it from them: who, how much, done. */
@Composable
internal fun GiveScreen(state: HomeState, person: String?, how: Deal?, onSave: (List<Entry>, Int) -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    val deal = how ?: Deal.GIVE
    var name by rememberSaveable { mutableStateOf(person.orEmpty()) }
    var named by rememberSaveable { mutableStateOf(person != null) }
    var text by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableStateOf(state.book.usual) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    // Lent or borrowed before the app was there, so no money moves now.
    var before by rememberSaveable { mutableStateOf(false) }
    BackHandler { if (named && person == null) named = false else onClose() }
    if (!named) {
        val known = remember(state.entries) { (state.people + (state.summary.owed + state.summary.owes).map { it.first }).distinctBy { it.lowercase() }.filter { it != Parser.FRIENDS } }
        AskName(
            when (deal) { Deal.LEND -> "Who are you lending to?"; Deal.BORROW -> "Who lent it to you?"; Deal.OWE -> "Who do you owe?"; else -> "Who gets it?" },
            name, { name = it }, "Next", onClose, under = { if (known.isNotEmpty()) Chips(Modifier.padding(top = 14.dp)) { known.take(10).forEach { who -> Chip(who) { name = who; named = true } } } },
        ) { named = true }
        return
    }

    val who = name.trim()
    val amount = money.parse(text) ?: 0
    val pot = state.book.pots.find { it.id == from }
    val owed = state.summary.owed.find { it.first.equals(who, ignoreCase = true) }?.second ?: 0
    val owes = state.summary.owes.find { it.first.equals(who, ignoreCase = true) }?.second ?: 0
    val all = if (deal == Deal.REPAID) owed else if (deal == Deal.PAY_BACK) owes else 0
    val usual = remember(state.entries, who) { if (deal == Deal.GIVE || deal == Deal.LEND) Ledger.usualAmounts(state.entries, who) else emptyList() }
    fun save(kind: Kind) = onSave(listOf(Entry(kind, amount, from, category = if (kind == Kind.EXPENSE) Category.GIVING else null, person = who, picked = true)), 0)
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(start = Side, end = Side, top = 6.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Initial(who, size = 44.dp)
            Text(deal.title(who), Modifier.weight(1f).semantics { heading() }, style = Type.title.copy(fontSize = Type.title.fontSize * 0.88f), maxLines = 1, autoSize = TextAutoSize.StepBased(14.sp, Type.title.fontSize * 0.88f, 1.sp))
            IconButton(R.drawable.ic_close, "Close", onClick = onClose)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.Center, Alignment.CenterHorizontally) {
            TypedAmount(text, money, Modifier.padding(bottom = 10.dp))
            if (before) Text("Nothing moves now. It's only remembered.", Modifier.padding(bottom = 10.dp), colors.dim, style = Type.small)
            if (deal != Deal.OWE && !before) {
                val places = state.book.accounts + if (deal == Deal.GIVE) state.book.pots else emptyList()
                if (choosing) PlaceChips(places, from, center = true) { from = it.id; choosing = false }
                else places.find { it.id == from }?.let { a -> Chip("${if (deal.into) "Into" else "From"} ${a.name}", a.type.icon, more = places.size > 1) { if (places.size > 1) choosing = true } }
            } else if (deal == Deal.OWE) Text("Nothing leaves your places until you pay it back.", color = colors.dim, style = Type.small)
            if (deal == Deal.LEND || deal == Deal.BORROW) Box(Modifier.padding(top = if (before) 0.dp else 10.dp)) { Chip("This was before", R.drawable.ic_day, on = before) { before = !before } }
            if (all > 0 || usual.isNotEmpty()) Chips(Modifier.padding(top = 10.dp), center = true) {
                if (all > 0) Chip("All of it, ${money.format(all)}") { text = money.toTyped(all) }
                usual.forEach { a -> Chip(money.format(a)) { text = money.toTyped(a) } }
            }
            if (deal == Deal.REPAID && amount in 1 until owed) Text("${money.format(owed - amount)} left after this", Modifier.padding(top = 10.dp), colors.dim, style = Type.small)
            if (deal == Deal.PAY_BACK && amount in 1 until owes) Text("${money.format(owes - amount)} left after this", Modifier.padding(top = 10.dp), colors.dim, style = Type.small)
        }
        Pad(text, money, Modifier.padding(top = 8.dp).height(if (short()) 192.dp else 256.dp)) { text = it }
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
            when {
                pot != null -> BigButton("Pay from ${pot.name}", enabled = amount > 0) { onSave(listOf(Entry(Kind.HELD_OUT, amount, pot.id, person = who)), 0) }
                how == null || how == Deal.GIVE -> {
                    BigButton("To keep", Modifier.weight(1f), amount > 0) { save(Kind.EXPENSE) }
                    BigButton("They'll pay back", Modifier.weight(1f), amount > 0, quiet = true) { save(Kind.LEND) }
                }
                else -> BigButton(deal.button, enabled = amount > 0) {
                    save(if (before) (if (deal == Deal.LEND) Kind.OLD_LOAN else Kind.OLD_DEBT) else when (deal) { Deal.LEND -> Kind.LEND; Deal.REPAID -> Kind.REPAY; Deal.BORROW -> Kind.BORROW; Deal.PAY_BACK -> Kind.PAY_BACK; else -> Kind.OLD_DEBT })
                }
            }
        }
    }
}

/** One pot of other people's money: what is left, and everything that came in or went out. */
@Composable
internal fun PotScreen(state: HomeState, pot: Account, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    val left = state.summary.held[pot.id] ?: 0
    val history = remember(state.entries, pot.id) { state.entries.filter { pot.id in it.heldMoves } }
    fun Entry.here() = heldMoves[pot.id] ?: 0
    var asking by remember { mutableStateOf<Entry?>(null) }
    var removing by remember { mutableStateOf(false) }

    asking?.let { entry ->
        PotAmount(
            state, entry,
            onSave = { if (entry.id == 0L) actions.add(listOf(it)) else actions.fix(entry, it); asking = null },
            onDelete = { actions.delete(entry); asking = null }, onClose = { asking = null },
        )
        return
    }
    // Only an empty pot can go, so nobody's money disappears by accident.
    Page(pot.name, if (left < 0) "You've paid out more than came in" else "Left to hand out. Never counted as yours.", onClose, { if (left == 0L) IconButton(R.drawable.ic_trash, "Remove", color = colors.onHero) { removing = true } }) {
        val total = rolling(left, money.one)
        if (state.settings.hidden) Text(HIDDEN, Modifier.padding(start = Side, top = 14.dp), style = Type.number)
        else Amount((if (total < 0) "−" else "") + money.plain(total), money, Modifier.padding(start = Side, top = 14.dp))
        if (removing) Notice(R.drawable.ic_trash, "Remove ${pot.name} and its list?", detail = "You can't get it back.") {
            Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                Small("Keep it", true) { removing = false }
                Small("Remove") { actions.removePot(pot.id); onClose() }
            }
        } else Row(Modifier.padding(start = Side, end = Side, top = 16.dp), Arrangement.spacedBy(8.dp)) {
            BigButton("Pay someone", Modifier.weight(1f)) { asking = Entry(Kind.HELD_OUT, 0, pot.id, paidBackAccount = state.where(pot.id)) }
            BigButton("Money came in", Modifier.weight(1f), quiet = true) { asking = Entry(Kind.HELD_IN, 0, pot.id) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 18.dp, bottom = 16.dp)) {
            val places = state.summary.inside[pot.id].orEmpty().toList().sortedByDescending { it.second }
            if (places.isNotEmpty() && !state.settings.hidden) item { Section("Where it is") {
                val apart = left - places.sumOf { it.second }
                places.forEach { (id, n) -> Item({ Tile((state.book.accounts.find { it.id == id }?.type ?: AccountType.CASH).icon) }, "In ${state.book.name(id)}", "", money.format(n), last = apart <= 0 && id == places.last().first) }
                if (apart > 0) Item({ Tile(pot.type.icon) }, "Kept apart", "", money.format(apart), last = true)
            } }
            val came = history.filter { it.here() > 0 }; val went = history.filter { it.here() < 0 }
            if (history.isEmpty()) item {
                Section("How it works") {
                    Item({ Tile(R.drawable.ic_money_in) }, "Write down who paid in", "Press “Money came in” each time somebody gives you some")
                    Item({ Tile(R.drawable.ic_lend) }, "Hand it out", "Say who got it, and what is left is always right")
                    Item({ Tile(R.drawable.ic_message) }, "Show everybody", "Send the list to the group when you like", last = true)
                }
            } else item {
                Column(Modifier.padding(start = Side, end = Side, top = if (places.isEmpty()) 0.dp else 18.dp, bottom = 10.dp)) {
                    if (!state.settings.hidden) {
                        PartsBar(listOf(left.coerceAtLeast(0), went.sumOf { it.amount }))
                        Text("${money.format(came.sumOf { it.here() })} came in" + (came.mapNotNull { it.person?.lowercase() }.distinct().size.takeIf { it > 0 }?.let { " from $it" } ?: "") + ", ${money.format(went.sumOf { it.amount })} ${if (went.any { it.toAccount != null }) "went out" else "handed out"}", Modifier.padding(top = 8.dp), colors.dim, style = Type.small)
                    }
                    val context = LocalContext.current
                    // Opens the phone's own share list. Nothing is sent until the owner picks someone and presses send.
                    Chips(Modifier.padding(top = 10.dp)) {
                        if (left > 0) Chip("Move money", R.drawable.ic_swap) { open(Over.Move(from = pot.id)) }
                        Chip("Share the list", R.drawable.ic_message) {
                            val lines = history.sortedBy { it.at }.joinToString("\n") { e -> "${state.sayDay(state.day(e))}: ${e.person ?: if (e.toAccount != null) e.title(state.book) else if (e.here() > 0) "Came in" else "Paid"} ${if (e.here() > 0) "+" else "−"}${money.format(e.amount)}" }
                            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${pot.name}\n$lines\nLeft: ${money.format(left)}"), null)) }
                        }
                    }
                }
            }
            items(history, key = { it.id }) { e ->
                Item(
                    { Mark(e) }, if (e.here() > 0 && e.person != null) "${e.person} paid in" else e.title(state.book), state.sayDay(state.day(e)) + (e.through?.let { " · " + state.book.name(it) } ?: ""), if (state.settings.hidden) HIDDEN else if (e.here() > 0) money.formatSigned(e.here()) else money.format(e.amount),
                    color = if (e.here() > 0) colors.good else colors.text, last = e == history.last(), label = "Change", onClick = { asking = e },
                )
            }
        }
    }
}

@Composable
internal fun PotAmount(state: HomeState, entry: Entry, onSave: (Entry) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    val out = entry.kind != Kind.HELD_IN
    val pot = entry.account
    // Between two places there is nobody to name.
    val ends = state.book.ends(entry)
    var text by rememberSaveable { mutableStateOf(if (entry.amount > 0) money.toTyped(entry.amount) else "") }
    var name by rememberSaveable { mutableStateOf(entry.person.orEmpty()) }
    var place by rememberSaveable { mutableStateOf(entry.paidBackAccount) }
    BackHandler(onBack = onClose)
    val amount = money.parse(text) ?: 0
    // While fixing an old entry, its own amount is still there to give.
    val left = (state.summary.held[pot] ?: 0) + (if (out) entry.amount else 0)
    AskAmount(
        if (ends != null) "How much was moved?" else if (out) "How much did they get?" else "How much came in?", money, text, { text = it }, "Save",
        { onSave(entry.copy(amount = amount, person = name.trim().ifEmpty { null }, paidBackAccount = if (ends == null) place else entry.paidBackAccount, picked = true)) }, onClose,
        hint = if (ends != null) "From ${state.book.name(ends.first)} to ${state.book.name(ends.second)}" else if (!out) "Into ${state.book.name(pot)}" else if (amount > left) "That's more than the ${money.format(left)} left" else "${money.format(left)} left in ${state.book.name(pot)}",
        enabled = amount > 0,
        corner = { if (entry.id != 0L) IconButton(R.drawable.ic_trash, "Delete", color = colors.bad, onClick = onDelete) },
    ) { if (ends == null) Through(state, out, place, Modifier.padding(bottom = 14.dp)) { place = it }; if (ends == null) NameField(name, if (out) "Who got it? You can skip this" else "Who paid it? You can skip this", Modifier.padding(bottom = 12.dp)) { name = it } }
}

/** Where most of what is held for them is, when it is in one of the owner's own places. */
internal fun HomeState.where(pot: Long): Long? = summary.inside[pot]?.maxByOrNull { it.value }?.key

/** Which of the owner's own places it goes through. That balance changes too, but it is never counted as spent or earned. */
@Composable
internal fun Through(state: HomeState, out: Boolean, current: Long?, modifier: Modifier = Modifier, onPick: (Long?) -> Unit) = Column(modifier.fillMaxWidth()) {
    Text(if (out) "Paid from" else "Came into", Modifier.fillMaxWidth().padding(bottom = 8.dp), colors.dim, style = Type.small, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Chips(center = true) {
        state.book.accounts.filter { it.type.spendable && it.type != AccountType.CREDIT }.forEach { a -> Chip(a.name, a.type.icon, on = current == a.id) { onPick(a.id) } }
        Chip("Kept apart", AccountType.HELD.icon, on = current == null) { onPick(null) }
    }
}

@Composable
internal fun NewPotScreen(state: HomeState, onDone: (String, Long) -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = onClose)
    val taken = (state.book.accounts + state.book.pots).any { it.name.equals(name.trim(), ignoreCase = true) }
    AskAmount(
        "What is this money for?", state.book.money, text, { text = it }, "Add it",
        { onDone(name.trim(), state.book.money.parse(text) ?: 0) }, onClose,
        hint = if (taken) "You already have that one" else "Then type how much you have of it now.", enabled = name.isNotBlank() && !taken,
    ) { NameField(name, "Prize money, trip fund...", Modifier.padding(bottom = 12.dp)) { name = it } }
}
