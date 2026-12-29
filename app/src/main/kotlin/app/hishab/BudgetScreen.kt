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
import app.hishab.core.Budget
import kotlin.math.abs

private fun HomeState.sum(minor: Long) = if (settings.hidden) HIDDEN else (if (minor < 0) "−" else "") + book.money.format(abs(minor).let { if (it >= 10 * book.money.one) it / book.money.one * book.money.one else it })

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

/** On the home screen: how it stands, or, for somebody who has none yet, what it would do for them. */
@Composable
internal fun BudgetCard(state: HomeState, actions: Actions, open: (Over) -> Unit) {
    val b = state.budget
    if (!b.ready) {
        // Not enough to go by yet, but what is being saved for is there.
        if (state.goals.isEmpty()) return
        return Section("Saving for", action = "Open" to { open(Over.Budget) }) { state.goals.take(2).forEach { g -> GoalRow(state, g, actions, open) } }
    }
    if (b.keep == null) {
        if (!b.ready || b.most <= 0 || "budget" in state.settings.no) return
        return Section("Want to keep some money?") {
            Text("You say how much to keep each month. The rest is worked out from how you already spend.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small)
            Chips(Modifier.padding(start = Side, end = Side, top = 12.dp, bottom = 4.dp)) { Small("Show me", true) { open(Over.Budget) }; Small("Not now") { actions.turnDown("budget") } }
        }
    }
    Section("Your budget", action = "Open" to { open(Over.Budget) }) {
        Column(Modifier.tap(give = 0.01f, label = "Open your budget") { open(Over.Budget) }.padding(start = Side, end = Side, bottom = 4.dp)) { Standing(state, b) }
        state.goals.firstOrNull { it.saved(state.entries, state.shelves) < it.amount }?.let { GoalRow(state, it, actions, open) }
    }
}

@Composable
private fun ColumnScope.Standing(state: HomeState, b: Budget) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(state.sum(maxOf(b.left, 0)), style = Type.glance)
        Text("left this month", Modifier.padding(start = 8.dp, bottom = 3.dp), colors.dim, style = Type.small)
    }
    val spent = b.parts.sumOf { it.spent }
    Used(spent, b.toSpend, b.parts.sumOf { it.byNow }, !b.good, Modifier.padding(top = 8.dp, bottom = 6.dp))
    Text(if (state.settings.hidden) (if (b.good) "On budget" else "A bit fast so far") else b.verdict, color = if (b.good) colors.text else colors.bad, style = Type.small.copy(fontWeight = Type.strong.fontWeight))
}

/** One number to choose, and everything else follows. */
@Composable
internal fun BudgetScreen(state: HomeState, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val b = state.budget
    var choosing by rememberSaveable { mutableStateOf(b.keep == null) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    if (asking) return AskAmount(
        "What comes in each month?", state.book.money, text, { text = it }, "Save", { state.book.money.parse(text)?.takeIf { it > 0 }?.let { actions.set(Settings.INCOME, it.toString()) }; asking = false }, { asking = false },
        hint = "About is fine: your pay, and anything else you can count on.", enabled = (state.book.money.parse(text) ?: 0) > 0,
    )
    val ask = { text = b.income?.let(state.book.money::toTyped).orEmpty(); asking = true }
    if (!b.ready) return Page("Budget", if (b.wait > 0) "Ready in ${if (b.wait == 1) "1 day" else "${b.wait} days"}. Until then, just write down what you spend." else "It starts with the first thing you write down.", onClose) { Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SavingFor(state, actions, open)
        Section("What it does") {
            Item({ Tile(R.drawable.ic_bars) }, "It learns what you usually spend", "Two weeks are enough. Nothing to fill in.")
            Item({ Tile(R.drawable.ic_savings) }, "You pick how much to keep", "With one slider. That's all there is to do.")
            Item({ Tile(R.drawable.ic_check) }, "It tells you what's left", "For the day and for each section, and what to skip when it goes too fast.", last = true)
        }
        Section("What comes in") { Item({ Tile(R.drawable.ic_money_in) }, b.income?.let(state::sum) ?: "Not known yet", "Each month, about", arrow = true, last = true, onClick = ask) }
    } }
    if (choosing) Choosing(state, b, actions, ask, { choosing = false }, if (b.keep == null) onClose else ({ choosing = false })) else Running(state, b, actions, open, { choosing = true }, onClose)
}

@Composable
private fun Choosing(state: HomeState, b: Budget, actions: Actions, onIncome: () -> Unit, onDone: () -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    val feel = LocalFeel.current
    // Whole, round steps.
    val step = remember(b.most) { listOf(1L, 5L, 10L, 50L, 100L, 500L, 1_000L, 5_000L, 10_000L).map { it * money.one }.firstOrNull { b.most / it <= 60 } ?: (50_000L * money.one) }
    var keep by rememberSaveable(b.most) { mutableStateOf((b.keep ?: b.easy).coerceIn(0, b.most) / step * step) }
    val parts = remember(b, keep) { b.parts(keep) }
    Page("How much do you want to keep?", "Each month. Slide it, and see what changes.", onClose) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Column(Modifier.padding(horizontal = Side)) {
                    if (b.most <= 0) Text("Right now everything that comes in is needed. Check what comes in each month below. If it's right, this budget helps you stay within it.", Modifier.padding(top = 12.dp), colors.dim)
                    else {
                        Amount(if (state.settings.hidden) "•••" else money.plain(keep), money, Modifier.padding(top = 8.dp), Type.total, room = money.plain(b.most).length)
                        Handle(keep.toFloat() / b.most, { p -> val to = (b.most * p.toDouble() / step + 0.5).toLong() * step; if (to != keep) { keep = to.coerceIn(0, b.most / step * step); feel.tick() } }, Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = "How much to keep each month" })
                    }
                    val rest = (b.coming - keep).coerceAtLeast(0)
                    Text("That leaves ${state.sum(rest)} a month to spend, bills included.", Modifier.padding(top = 2.dp))
                    Text(if (b.keptNow > 0) "As it is now you keep about ${state.sum(b.keptNow)}." else "As it is now nothing is left at the end of the month.", Modifier.padding(top = 2.dp), colors.dim, style = Type.small)
                    if (keep > 0) Text("In a year that's ${state.sum(keep * 12)}.", Modifier.padding(top = 2.dp), colors.dim, style = Type.small)
                }
            }
            val less = parts.filter { it.plan < it.usual * 98 / 100 }
            val same = parts.filter { it.usual > 0 && it !in less }
            if (less.isNotEmpty()) item { Section("A bit less on") { less.forEach { p ->
                Column(Modifier.padding(horizontal = Side, vertical = 7.dp).semantics(mergeDescendants = true) {}) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tile(p.kind.icon, size = 36.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(p.kind.label, style = Type.strong); Text("Usually ${state.sum(p.usual)}", color = colors.dim, style = Type.small) }
                        Column(horizontalAlignment = Alignment.End) { Text(state.sum(p.plan), style = Type.strong); Text("${state.sum(p.usual - p.plan)} less", color = colors.dim, style = Type.small) }
                    }
                }
            } } }
            if (same.isNotEmpty()) item { Section(if (less.isEmpty()) "Everything as you do now" else "The same as now") { Text(same.joinToString(", ") { "${it.kind.label} ${state.sum(it.plan)}" }, Modifier.padding(horizontal = Side), colors.dim, style = Type.small) } }
            item { Section("What comes in") { Item({ Tile(R.drawable.ic_money_in) }, state.sum(b.coming), if (b.income == null) "What you usually spend, because no income is written down. Touch to say what comes in." else "Each month, about. Touch to change it.", arrow = true, last = true, onClick = onIncome) } }
        }
        BigButton(if (b.keep == null) "Use this budget" else "Save", Modifier.padding(Side, 12.dp)) {
            // Without an income the measure has to stay the same, or next month would ask for less again.
            if (b.income == null) actions.set(Settings.INCOME, b.coming.toString())
            actions.set(Settings.KEEP, keep.toString()); onDone()
        }
    }
}

@Composable
private fun Running(state: HomeState, b: Budget, actions: Actions, open: (Over) -> Unit, onChange: () -> Unit, onClose: () -> Unit) {
    val month = state.today.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
    val wish = b.keep ?: 0
    var changing by rememberSaveable { mutableStateOf<String?>(null) }
    Page("Your budget", "$month, ${if (b.daysLeft == 1) "the last day" else "${b.daysLeft} days to go"}", onClose) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = Side)) {
                    Standing(state, b)
                    Text(if (b.aDay > 0) "That's ${state.sum(b.aDay)} a day, bills already taken off." else "Bills are already taken off.", Modifier.padding(top = 4.dp), colors.dim, style = Type.small)
                    Text(if (wish > 0) "You want to keep ${state.sum(wish)}. " + (if (b.keeping >= wish) "It looks like you will." else "Like this it will be about ${state.sum(maxOf(b.keeping, 0))}.") else "You want to stay within what comes in.", Modifier.padding(top = 2.dp), colors.dim, style = Type.small)
                    Chips(Modifier.padding(top = 12.dp)) { Small("Change it", true, onClick = onChange); Small("Stop using it") { actions.set(Settings.KEEP, null); actions.turnDown("budget"); onClose() } }
                }
            }
            item { Section("What to do") {
                if (b.advice.isEmpty() || state.settings.hidden) Item({ Tile(R.drawable.ic_check) }, if (b.good) "Nothing. It fits." else "Go a little slower for a few days", if (b.good) "Carry on like this." else "Then it evens out by itself.", last = true)
                else b.advice.forEach { a -> Item({ Tile(a.kind.icon) }, a.title, a.what, last = a == b.advice.last()) }
            } }
            item { SavingFor(state, actions, open) }
            item { Section("Section by section") {
                Text("The thin line is where today is.", Modifier.padding(start = Side, end = Side, bottom = 4.dp), colors.dim, style = Type.small)
                b.parts.forEach { p ->
                    val steady = Budget.steady(p.kind)
                    val on = changing == p.kind.name
                    Column(Modifier.animateContentSize(tween(200, easing = Settle))) {
                        Row(Modifier.fillMaxWidth().tap(give = 0.01f, label = "Change how much") { changing = if (on) null else p.kind.name }.padding(horizontal = Side, vertical = 8.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                            Tile(p.kind.icon)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Row {
                                    Text(p.kind.label, Modifier.weight(1f), style = Type.strong)
                                    Text(if (p.plan == 0L) state.sum(p.spent) else if (p.left >= 0) "${state.sum(p.left)} left" else if (p.state != Budget.State.OVER) "all of it" else "${state.sum(-p.left)} over", color = if (p.state == Budget.State.OVER) colors.bad else colors.text, style = Type.strong)
                                }
                                if (p.plan > 0) Used(p.spent, p.plan, if (steady && p.plan > 0) p.byNow else null, p.state == Budget.State.OVER, Modifier.padding(vertical = 2.dp))
                                Text((if (p.plan == 0L) "Not something you usually have" else "${state.sum(p.spent)} of ${state.sum(p.plan)}") + if (p.own) ", set by you" else if (p.state == Budget.State.FAST) ", a bit fast" else "", color = colors.dim, style = Type.small)
                            }
                        }
                        if (on) Own(state, p, actions) { changing = null }
                    }
                }
            } }
            // Things that come back again and again are the easiest to skip.
            val habits = state.insights.filter { it.key.startsWith("small ") || it.key.startsWith("subs ") }.take(3)
            if (habits.isNotEmpty() && !state.settings.hidden) item { Section("Easy to save on") {
                habits.forEach { h -> Item({ Tile(h.category?.icon ?: R.drawable.ic_bulb) }, h.title, listOfNotNull(h.detail, h.tip).joinToString(" "), last = h == habits.last()) }
            } }
            item { Section("How it works") { Text("What comes in, less what you want to keep, is what you can spend. Bills, health and giving stay as they are. The rest is shared out the way you usually spend, a bit less on what you can skip. It starts fresh on the first of each month.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small) } }
        }
    }
}

/** One section by hand. The others make room for it. */
@Composable
private fun Own(state: HomeState, p: Budget.Part, actions: Actions, onDone: () -> Unit) {
    val money = state.book.money
    val feel = LocalFeel.current
    val most = maxOf(p.usual * 3 / 2, p.plan, 10 * money.one)
    val step = remember(most) { listOf(1L, 5L, 10L, 50L, 100L, 500L, 1_000L, 5_000L, 10_000L).map { it * money.one }.firstOrNull { most / it <= 60 } ?: (50_000L * money.one) }
    var to by remember(p) { mutableStateOf(p.plan) }
    Column(Modifier.padding(start = Side, end = Side, bottom = 12.dp)) {
        Text("${state.sum(to)} a month. Usually it's ${state.sum(p.usual)}.", style = Type.small)
        Handle(to.toFloat() / most, { v -> val n = ((most * v.toDouble() / step + 0.5).toLong() * step).coerceAtLeast(step); if (n != to) { to = n; feel.tick() } }, Modifier.fillMaxWidth().height(52.dp).semantics { contentDescription = "How much for ${p.kind.label}" })
        Chips { Small("Save", true) { actions.set(Settings.limitKey(p.kind), to.toString()); onDone() }; if (p.own) Small("Work it out for me") { actions.set(Settings.limitKey(p.kind), null); onDone() } }
    }
}
