package app.hishab

import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Kind
import kotlin.math.abs

private enum class Doing { COUNT, WHY, NAME, KIND, REMOVE }

/** One place money is kept: what is in it, what happened there, and everything that can be changed about it. */
@Composable
internal fun PlaceScreen(state: HomeState, place: Account, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    val card = place.type == AccountType.CREDIT
    val balance = state.summary.accounts[place.id] ?: 0
    var doing by rememberSaveable { mutableStateOf<Doing?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf(place.name) }
    val counted = (money.parse(text) ?: 0).let { if (card) -it else it }
    BackHandler { if (doing != null) doing = null else onClose() }
    when (doing) {
        Doing.COUNT -> return AskAmount(
            if (card) "How much do you owe on ${place.name}?" else "How much is really in ${place.name}?", money, text, { text = it }, "That's right",
            { if (counted == balance) { actions.count(place.id, counted); doing = null } else doing = Doing.WHY }, { doing = null },
            hint = "It says ${money.format(abs(balance))} now." + state.summary.held.values.sum().let { if (it > 0 && place.type == AccountType.CASH) " Leave out the ${money.format(it)} you hold for others." else "" },
            enabled = text.isNotEmpty(),
        )
        Doing.WHY -> {
            val gap = counted - balance
            // Every guess was right and nothing is missing any more.
            if (gap == 0L) { LaunchedEffect(Unit) { actions.count(place.id, counted); doing = null; text = "" }; return }
            Page("${money.format(abs(gap))} ${if (gap < 0) "less" else "more"} than it said", if (gap < 0) "What happened to it?" else "Where did it come from?", { doing = Doing.COUNT }) {
                fun done(quietly: Boolean) { actions.count(place.id, counted, quietly); doing = null; text = "" }
                Column(Modifier.padding(top = 14.dp)) {
                    // Usual things that nobody wrote down are the likeliest answer. Touching one writes it down and makes the gap smaller.
                    val maybe = if (gap < 0) state.missed.filter { it.entry.account == place.id && it.entry.amount in 1..-gap } else emptyList()
                    maybe.forEach { m -> Item({ Tile(m.entry.icon) }, "${m.entry.title(state.book)}, maybe?", if (m.daysAgo == 0) "You usually have it, and today it isn't here" else "You usually have it, and yesterday it isn't here", money.format(m.entry.amount), onClick = { actions.add(listOf(m.entry), m.daysAgo) }) }
                    if (gap < 0) Item({ Tile(R.drawable.ic_pencil) }, "I spent it and forgot to write it down", "Counts as spent. You can say on what later.", arrow = true, onClick = { done(false) })
                    else Item({ Tile(R.drawable.ic_money_in) }, "Money I forgot to write down", "Counts as money that came in.", arrow = true, onClick = { done(false) })
                    Item({ Tile(R.drawable.ic_check) }, "The number was just wrong", "Fixes it without changing what you spent or got.", arrow = true, last = true, onClick = { done(true) })
                }
            }
            return
        }
        Doing.NAME -> {
            val taken = (state.book.accounts + state.book.pots).any { it.id != place.id && it.name.equals(name.trim(), ignoreCase = true) }
            return AskName(if (taken) "You already have that one" else "What do you call this place?", name, { name = it }, "Save", { doing = null }, !taken, "Its name") { actions.rename(place, name.trim()); doing = null }
        }
        Doing.KIND -> {
            Page("What is ${place.name}?", "It gets the right picture, and I know better what is paid from it.", { doing = null }) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 14.dp)) {
                    val kinds = AccountType.entries - AccountType.HELD
                    kinds.forEach { t ->
                        val on = t == place.type
                        Item({ Tile(t.icon, ground = if (on) colors.accent else colors.soft, color = if (on) colors.onAccent else colors.dim) }, t.words, if (on) "This is what it is now" else "", last = t == kinds.last(), onClick = { if (!on) actions.retype(place, t); doing = null })
                    }
                }
            }
            return
        }
        Doing.REMOVE -> {
            val others = state.book.accounts.filter { it.id != place.id }
            Page("Remove ${place.name}?", if (balance == 0L) "What happened there stays in your history." else "There's still ${money.format(abs(balance))} ${if (balance < 0) "missing" else "in it"}. Where does it go?", { doing = null }) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 14.dp)) {
                    if (balance != 0L) others.forEach { o -> Item({ Tile(o.type.icon) }, if (balance > 0) "Move it to ${o.name}" else "It came from ${o.name}", arrow = true, onClick = { actions.removeAccount(place, o.id); onClose() }) }
                    Item({ Tile(R.drawable.ic_trash) }, if (balance == 0L) "Remove it" else "Just remove it", if (balance == 0L) "" else "Your total changes, what you spent doesn't.", arrow = true, last = true, onClick = { actions.removeAccount(place, null); onClose() })
                }
            }
            return
        }
        null -> Unit
    }

    val history = remember(state.entries, place.id) { state.entries.filter { Looking(account = place.id).fits(it, state) } }
    // What was in it at the end of each of the last 30 days.
    val line = remember(state.entries, place.id, state.today) {
        val by = state.entries.filter { it.kind != Kind.OPENING }.groupBy(state::day).mapValues { (_, all) -> all.sumOf { it.movements[place.id] ?: 0 } }
        val first = state.entries.minOfOrNull(state::day) ?: state.today
        var at = balance
        generateSequence(state.today) { it.minusDays(1) }.takeWhile { it >= first && it > state.today.minusDays(30) }.map { d -> at.also { at -= by[d] ?: 0 } }.toList().reversed()
    }
    val main = state.book.usual == place.id
    val several = state.book.accounts.size > 1
    Page(place.name, onClose = onClose) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = Side)) {
                    val shown = rolling(if (card) abs(balance) else balance, money.one)
                    if (card) Text(if (balance < 0) "You owe" else "Nothing owed", color = colors.dim)
                    if (state.settings.hidden) Text(HIDDEN, Modifier.padding(top = 8.dp), style = Type.number)
                    else Amount((if (shown < 0) "−" else "") + money.plain(shown), money, Modifier.padding(top = 8.dp), color = if (shown < 0) colors.bad else colors.text)
                    if (line.distinct().size > 1) LineGraph(line, colors.accent, Modifier.padding(top = 14.dp).fillMaxWidth().height(64.dp))
                    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                        BigButton("Fix the amount", Modifier.weight(1f)) { text = ""; doing = Doing.COUNT }
                        if (several) BigButton(if (card) "Pay it" else "Move money", Modifier.weight(1f), quiet = true) { open(if (card) Over.New(Mode.MOVE, state.book.accounts.first { it.id != place.id && it.type != AccountType.CREDIT }.id) else Over.New(Mode.MOVE, place.id)) }
                    }
                }
                Column(Modifier.padding(top = 14.dp)) {
                    if (several) Item(
                        { Tile(R.drawable.ic_check, ground = if (main) colors.accent else colors.soft, color = if (main) colors.onAccent else colors.dim) }, if (main) "You usually pay with this" else "Make this what you usually pay with",
                        "Used when you don't say which one", onClick = if (main) null else ({ actions.always(null, place.id) }),
                    )
                    Item({ Tile(place.type.icon) }, place.type.words, "Change what it is", arrow = true, onClick = { doing = Doing.KIND })
                    Item({ Tile(R.drawable.ic_pencil) }, if (place.name == WALLET) "Give it its own name" else "Rename", if (place.name == WALLET) "Then you can use that name when you type" else "", arrow = true, onClick = { name = if (place.name == WALLET) "" else place.name; doing = Doing.NAME })
                    if (several) Item({ Tile(R.drawable.ic_trash) }, "Remove", arrow = true, last = true, onClick = { doing = Doing.REMOVE })
                }
            }
            if (history.isNotEmpty()) item { DayHead("What happened here") }
            // A new place says how to use it, instead of leaving half a page empty.
            else item {
                DayHead("Nothing here yet")
                if (several && !card) Item({ Tile(R.drawable.ic_bulb) }, "Try saying “put 20 in ${place.name}”", "Or hold another block on the Money page and drag it onto this one.")
                if (card || balance > 0 || !several) Item({ Tile(R.drawable.ic_pencil) }, if (card) "Say “shoes 40 with ${place.name}”" else "Say “lunch 9 from ${place.name}”", "Then it shows up here, and in this amount.", last = true)
            }
            items(history.take(60), key = { it.id }) { e -> EntryRow(state, e, e == history.last(), day = true) { open(Over.Fix(e.id)) } }
        }
    }
}

/** Kinds of places, in words anyone uses. */
internal val AccountType.words: String
    get() = when (this) {
        AccountType.CASH -> "Cash"
        AccountType.BANK -> "Bank account"
        AccountType.SAVINGS -> "Savings"
        AccountType.WALLET -> WALLET
        AccountType.CREDIT -> "Credit card"
        AccountType.HELD -> "Held for others"
        AccountType.THING -> "Gold or something else"
    }

@Composable
internal fun NewPlaceScreen(state: HomeState, onDone: (String, AccountType, Long) -> Unit, onClose: () -> Unit) {
    var type by rememberSaveable { mutableStateOf<AccountType?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    BackHandler { if (type != null) type = null else onClose() }
    val picked = type
    if (picked == null) {
        Page("Where else do you keep money?", onClose = onClose) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = 20.dp)) {
                val kinds = AccountType.entries - AccountType.HELD
                kinds.forEach { t ->
                    Item(
                        { Tile(t.icon) }, t.words, when (t) { AccountType.CASH -> "Another purse, a drawer, the car"; AccountType.BANK -> "An account or a debit card"; AccountType.SAVINGS -> "Put away, not for every day"; AccountType.WALLET -> "An app or a card you load money on"; AccountType.THING -> "Gold, a coin collection, whatever is worth money"; else -> "You pay it off later" },
                        arrow = true, last = t == kinds.last(), onClick = { type = t; name = "" },
                    )
                }
            }
        }
        return
    }
    val taken = (state.book.accounts + state.book.pots).any { it.name.equals(name.trim(), ignoreCase = true) }
    AskAmount(
        if (picked == AccountType.CREDIT) "How much do you owe on it?" else if (picked == AccountType.THING) "What is it worth?" else "How much is in it?", state.book.money, text, { text = it }, "Add it",
        { onDone(name.trim(), picked, state.book.money.parse(text) ?: 0) }, { type = null },
        hint = if (taken) "You already have one with that name" else "It counts as money you already had.", enabled = name.isNotBlank() && !taken,
    ) { NameField(name, "Give it a name", Modifier.padding(bottom = 12.dp)) { name = it } }
}

/** What was said to always pay with, so it can be taken back. */
@Composable
internal fun RulesScreen(state: HomeState, actions: Actions, onClose: () -> Unit) {
    Page("What you pay with", "You can also just say it: “always pay taxis with cash”.", onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Section("When you don't say") {
                Box(Modifier.padding(horizontal = Side)) { PlaceChips(state.book.accounts.filter { it.type.spendable }, state.book.usual) { actions.always(null, it.id) } }
            }
            Section("Always") {
                if (state.rules.isEmpty()) Text("Nothing yet. The app already follows what you did last time for the same thing.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small)
                state.rules.entries.forEach { (key, account) ->
                    val kind = state.book.kinds.find { "#${it.name}" == key }
                    Item(
                        { Tile(kind?.icon ?: state.parser.guess(key).icon) }, kind?.label ?: key.replaceFirstChar { it.uppercase() }, "Always from ${state.book.name(account)}", "Remove", last = key == state.rules.keys.last(),
                        color = colors.accent, onClick = { actions.always(key, null) },
                    )
                }
            }
            Section("A kind of spending") {
                var picking by remember { mutableStateOf<Category?>(null) }
                Column(Modifier.padding(horizontal = Side), Arrangement.spacedBy(12.dp)) {
                    KindChips(state, picking) { picking = if (picking == it) null else it }
                    picking?.let { c ->
                        Text("${c.label} always comes from", color = colors.dim, style = Type.small)
                        PlaceChips(state.book.accounts, state.rules["#${c.name}"]) { actions.always("#${c.name}", it.id); picking = null }
                    }
                }
            }
        }
    }
}

/** For the settings: how many rules there are. */
internal fun HomeState.usually(): String = listOfNotNull(book.name(book.usual), if (rules.isEmpty()) null else if (rules.size == 1) "and 1 rule" else "and ${rules.size} rules").joinToString(" ")

