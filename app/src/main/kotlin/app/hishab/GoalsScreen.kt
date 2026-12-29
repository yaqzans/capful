package app.hishab

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hishab.core.AccountType
import app.hishab.core.Bill
import app.hishab.core.Category
import app.hishab.core.Every
import app.hishab.core.Goal
import app.hishab.core.Trial
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

private fun HomeState.f(minor: Long) = if (settings.hidden) HIDDEN else book.money.format(minor)
internal fun HomeState.said(m: YearMonth) = m.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + if (m.year != today.year) " ${m.year}" else ""

/** What is being saved for, how far it is, and what it takes. On the budget page, because it is the reason to have one. */
@Composable
internal fun SavingFor(state: HomeState, actions: Actions, open: (Over) -> Unit) = Section("Saving for") {
    if (state.goals.isEmpty()) Text("A laptop, a trip, a rainy day. Say what it costs and when, and your plan makes room for it.", Modifier.padding(start = Side, end = Side, bottom = 2.dp), colors.dim, style = Type.small)
    state.goals.forEach { g -> GoalRow(state, g, actions, open) }
    Another(if (state.goals.isEmpty()) "Save for something" else "Something else") { open(Over.SaveFor()) }
}

@Composable
internal fun ColumnScope.GoalRow(state: HomeState, g: Goal, actions: Actions, open: (Over) -> Unit) {
    val saved = g.saved(state.entries, state.shelves); val left = g.amount - saved
    val there = left <= 0
    Column(Modifier.tap(give = 0.01f, label = "Change it") { open(Over.SaveFor(g.name)) }.padding(horizontal = Side, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tile(R.drawable.ic_own_star)
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 10.dp).semantics(mergeDescendants = true) {}) {
                Text(g.name, style = Type.strong)
                Text(if (there) "It's there: ${state.f(saved)}" else "${state.f(maxOf(saved, 0))} of ${state.f(g.amount)}" + (g.by?.let { ", by ${state.sayDay(it)}" } ?: ""), color = colors.dim, style = Type.small)
            }
            if (there) Small("I got it", true) { actions.setGoal(null, g.name) } else Small("Put aside") { open(Over.PutAside(g.name)) }
        }
        Used(maxOf(saved, 0), g.amount, null, false, Modifier.padding(top = 4.dp))
        val each = g.monthly(left, state.today)
        if (!there) Text(when {
            each != null && g.by!! <= state.today -> "The day has come. ${state.f(left)} to go."
            each != null -> "${state.f(each)} a month to be there in time"
            else -> state.plan.save.takeIf { it > 0 }?.let { k -> Goal.ready(left, k, state.today)?.let { "Saving ${state.f(k)} a month, it's there in ${state.said(it)}" } } ?: "${state.f(left)} to go"
        }, color = colors.dim, style = Type.small)
    }
}

/** What it is, what it costs, and by when. Only the name and the sum are needed. */
@Composable
internal fun SaveForScreen(state: HomeState, old: Goal?, actions: Actions, onClose: () -> Unit) {
    val money = state.book.money
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(old?.let { money.toTyped(it.amount) }.orEmpty()) }
    var had by rememberSaveable { mutableStateOf(old?.takeIf { it.had > 0 }?.let { money.toTyped(it.had) }.orEmpty()) }
    var by by rememberSaveable { mutableLongStateOf(old?.by?.toEpochDay() ?: 0) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    BackHandler { if (asking) asking = false else onClose() }
    if (asking) return AskAmount("How much is there already?", money, had, { had = it }, "Okay", { asking = false }, { asking = false }, hint = "What you put away for it before. Nothing moves.")
    val amount = money.parse(text) ?: 0; val before = money.parse(had) ?: 0
    val day = if (by == 0L) null else LocalDate.ofEpochDay(by)
    val new = Goal(name.trim(), amount, day, before)
    val left = amount - (old?.copy(had = before) ?: new).saved(state.entries, state.shelves)
    val each = new.monthly(left, state.today) ?: 0
    // The other ones need their part as well.
    val others = state.goals.filter { it.name != old?.name }.sumOf { g -> g.monthly(g.amount - g.saved(state.entries, state.shelves), state.today) ?: 0 }
    val spare = if (state.plan.comes == null) null else maxOf((if (state.budget.ready) minOf(state.budget.most, state.plan.rest) else state.plan.rest) - others, 0)
    val taken = state.goals.any { it.name != old?.name && it.name.equals(name.trim(), true) }
    AskAmount(
        if (old == null) "What are you saving for?" else "Change ${old.name}", money, text, { text = it }, "Save", { actions.setGoal(new, old?.name); onClose() }, onClose,
        hint = when {
            taken -> "You already have that one"
            amount <= 0 -> "Type what it costs. A rough guess is fine."
            left <= 0 -> "That's there already."
            day == null -> "Pick a day, and it works out how much a month."
            spare != null && each > spare -> Goal.ready(left, spare, state.today)?.let { "That's ${money.format(each)} a month, more than you can spare. With ${money.format(spare)} a month it's there in ${state.said(it)}." } ?: "That's ${money.format(each)} a month, more than you can spare right now."
            else -> "That's ${money.format(each)} a month."
        },
        enabled = amount > 0 && name.isNotBlank() && !taken,
        corner = { if (old != null) IconButton(R.drawable.ic_trash, "Delete", color = colors.bad) { actions.setGoal(null, old.name); onClose() } },
    ) {
        NameField(name, "Laptop, trip, rainy day...", Modifier.padding(top = 4.dp, bottom = 10.dp)) { name = it }
        Chips(center = true) {
            Chip(day?.let { "By ${state.sayDay(it)}" } ?: "By when?", R.drawable.ic_day, on = false, more = true) { picking = true }
            Chip(if (before > 0) "${money.format(before)} is there" else "Some is there already", R.drawable.ic_savings) { asking = true }
        }
    }
    if (picking) PickDay(day ?: state.today.plusMonths(6), { it > state.today }, { picking = false }) { by = it.toEpochDay(); picking = false }
}

@Composable
internal fun PutAsideScreen(state: HomeState, /** Null is just for savings. */ goal: Goal?, actions: Actions, onDone: () -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    val left = goal?.let { (it.amount - it.saved(state.entries, state.shelves)).coerceAtLeast(0) } ?: 0
    val usual = if (goal == null) state.plan.toSave else (goal.monthly(left, state.today) ?: state.plan.save).coerceAtMost(left)
    var text by rememberSaveable { mutableStateOf(if (usual > 0) money.toTyped(usual) else "") }
    val from = state.book.accounts.filter { it.type.spendable && it.type != AccountType.CREDIT }
    var place by rememberSaveable { mutableLongStateOf(from.maxByOrNull { state.summary.accounts[it.id] ?: 0 }?.id ?: state.book.usual) }
    BackHandler(onBack = onClose)
    val amount = money.parse(text) ?: 0
    AskAmount(
        if (goal != null) "How much for ${goal.name}?" else "How much into savings?", money, text, { text = it }, if (amount > 0) "Put ${money.format(amount)} aside" else "Type how much", { actions.aside(listOf(goal?.name to amount), place); onDone() }, onClose,
        hint = "It moves to ${state.book.accounts.find { it.type == AccountType.SAVINGS }?.name ?: "a new place called Savings"}." + if (goal != null) " ${state.f(left)} to go." else if (usual > 0) " ${state.f(usual)} is what's still missing this month." else "", enabled = amount > 0,
    ) { if (from.size > 1) PlaceChips(from, place, center = true) { place = it.id } }
}

/** Free until a day. It reminds in time to stop it, or it becomes a bill. */
@Composable
internal fun TrialScreen(state: HomeState, old: Trial?, keep: Boolean, actions: Actions, onClose: () -> Unit) {
    val money = state.book.money
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(old?.takeIf { it.amount > 0 }?.let { money.toTyped(it.amount) }.orEmpty()) }
    var ends by rememberSaveable { mutableLongStateOf((old?.ends ?: state.today.plusDays(7)).toEpochDay()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    val amount = money.parse(text) ?: 0
    val day = LocalDate.ofEpochDay(ends)
    fun others() = state.trials.filter { it.name != old?.name }
    AskAmount(
        if (keep) "What does ${old?.name} cost a month?" else if (old == null) "A free trial" else old.name, money, text, { text = it }, if (keep) "Make it a monthly bill" else "Remind me",
        {
            if (keep) { actions.setBill(old!!.asBill(state, amount)); actions.set(Settings.TRIALS, Trial.write(others())) }
            else actions.set(Settings.TRIALS, Trial.write(others() + Trial(name.trim(), day, amount)))
            onClose()
        }, onClose, hint = if (keep) "From then on it writes itself down." else "What it costs after that, if you know. You are told the day before it ends.", enabled = if (keep) amount > 0 else name.isNotBlank(),
        corner = { if (old != null && !keep) IconButton(R.drawable.ic_trash, "Delete", color = colors.bad) { actions.set(Settings.TRIALS, Trial.write(others())); onClose() } },
    ) {
        if (!keep) {
            NameField(name, "What is free for now?", Modifier.padding(top = 4.dp, bottom = 10.dp)) { name = it }
            Chips(center = true) { Chip("Ends ${state.sayDay(day)}", R.drawable.ic_day, more = true) { picking = true } }
        }
    }
    if (picking) PickDay(day, { it >= state.today }, { picking = false }) { ends = it.toEpochDay(); picking = false }
}

internal fun Trial.asBill(state: HomeState, sum: Long = amount) = Bill(
    name, sum, state.book.accounts.firstOrNull { it.type == AccountType.CREDIT }?.id ?: state.book.accounts.firstOrNull { it.type == AccountType.BANK }?.id ?: state.book.usual,
    state.book.now(Category.BILLS) ?: Category.OTHER, Every.MONTH, maxOf(ends, state.today), ends.dayOfMonth,
)

/** The day before, and until it is answered. */
@Composable
internal fun TrialNotice(state: HomeState, t: Trial, actions: Actions, open: (Over) -> Unit) = Notice(
    R.drawable.ic_repeat, "${t.name} is free until ${state.sayDay(t.ends).let { if (it == "Today" || it == "Tomorrow" || it == "Yesterday") it.lowercase() else it }}",
    detail = "Stop it in time if you don't want to pay${if (t.amount > 0 && !state.settings.hidden) " ${state.book.money.format(t.amount)}" else ""}.",
) {
    Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
        Small("I stopped it", true) { actions.set(Settings.TRIALS, Trial.write(state.trials - t)) }
        Small("I'll keep it") { if (t.amount > 0) { actions.setBill(t.asBill(state)); actions.set(Settings.TRIALS, Trial.write(state.trials - t)) } else open(Over.Free(t.name, true)) }
    }
}

/** On payday, before it is spent: one touch and it is away. */
@Composable
internal fun PaydayNotice(state: HomeState, actions: Actions) {
    val pay = state.payday ?: return
    val parts = remember(state.entries, state.goals) { state.toPutAside(pay.amount) }
    val sum = parts.sumOf { it.second }
    val names = parts.mapNotNull { it.first }
    Notice(R.drawable.ic_savings, (if (state.plan.comes == null) "Money came in. Put " else "Payday. Put ") + "${state.f(sum)} aside now?", detail = if (names.isEmpty()) "Then it can't get spent by accident." else "For ${if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()}, before it gets spent.") {
        Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
            Small("Put it aside", true) { actions.aside(parts, pay.account) }
            Small("Not this time") { actions.turnDown("pay ${pay.id}") }
        }
    }
}
