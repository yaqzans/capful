package app.hishab

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hishab.core.AccountType
import app.hishab.core.Block
import app.hishab.core.Currencies
import app.hishab.core.Entry
import app.hishab.core.Habits
import app.hishab.core.Insight
import app.hishab.core.Category
import app.hishab.core.Kind
import app.hishab.core.Parser
import kotlin.math.abs

/** What you have, what just happened, and the text box. */
@Composable
internal fun HomeTab(state: HomeState, reply: Reply?, actions: Actions, typed: String?, onTyped: () -> Unit, folded: Boolean, open: (Over) -> Unit, look: (Looking) -> Unit, go: (Tab) -> Unit) {
    var example by remember { mutableStateOf<String?>(null) }
    val voice = rememberVoice(state, actions::peek) { actions.say(it, spoken = true) }
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
            val on = state.settings.layout.filter { it.on }.map { it.block }
            item("top") { MonthTop(state, Block.LINE in on, { actions.set(Settings.HIDDEN, if (state.settings.hidden) "no" else "yes") }) { open(Over.Settings) } }
            if (state.entries.any { it.spending > 0 }) item("glance") { Glance(state) { open(Over.Payday) } }
            if (state.entries.any { it.spending > 0 }) item("tip") { Tip(state, actions, "home", "Drag the handle on the graph to see any day, back or ahead.") }
            // Later, when there is something to ask about.
            item("tip.ask") { if ("tip.home" in state.settings.no && state.entries.size > 14) Tip(state, actions, "ask", "You can ask, too: “how much on food last week?” Just type it.", R.drawable.ic_ask) }
            item("notice") { TheOneNotice(state, actions, open, go, voice?.let { v -> { v.listenLong() } }) }
            val used = state.entries.any { it.kind != Kind.OPENING && it.kind != Kind.OLD_LOAN && it.kind != Kind.OLD_DEBT }
            if (!used) item("start") { Start(state) { example = it } }
            on.forEach { block ->
                when (block) {
                    Block.LINE -> Unit
                    Block.BUDGET -> item(block) { BudgetCard(state, actions, open) }
                    Block.PLACES -> item(block) { Places(state, open) }
                    Block.DAYS -> if (used) item(block) { Latest(state, open) { look(Looking()) } }
                    Block.RING -> if (state.summary.monthSpending > 0) item(block) { SpentThisMonth(state) { go(Tab.INSIGHTS) } }
                    Block.DAILY -> if (state.summary.monthSpending > 0) item(block) { EachDay(state) }
                    Block.BILLS -> if (state.bills.isNotEmpty()) item(block) { Coming(state) { open(Over.Bills) } }
                    Block.OWED -> if (state.summary.owed.isNotEmpty() || state.summary.owes.isNotEmpty()) item(block) { Owed(state, open) }
                    Block.HELD -> if (state.book.pots.isNotEmpty()) item(block) { Held(state, open) }
                    Block.PEOPLE -> if (state.people.isNotEmpty()) item(block) { OftenPaid(state) { open(Over.Give(it)) } }
                }
            }
            item("arrange") {
                Box(Modifier.fillMaxWidth().padding(top = 18.dp), Alignment.Center) { TextLink("Change this screen", color = colors.dim) { open(Over.Arrange) } }
            }
        }
        Composer(state, reply, actions, typed ?: example, { example = null; onTyped() }, voice, folded, { open(Over.New()) }, { open(Over.Fix(it.id, amount = true)) }) { open(Over.Fix(it.id, back = it.kind == Kind.LEND && it.person == "")) }
    }
}

/** At most one thing asks for attention, the most useful first. */
@Composable
private fun TheOneNotice(state: HomeState, actions: Actions, open: (Over) -> Unit, go: (Tab) -> Unit, tell: (() -> Unit)?) {
    val money = state.book.money
    val spotted = state.spotted
    val cash = state.book.accounts.firstOrNull { it.type == AccountType.CASH }
    val counted = cash?.let { Habits.daysSinceCount(state.entries, it.id, state.now) }
    val due = (state.summary.owed.map { it to true } + state.summary.owes.map { it to false }).firstOrNull { (who, _) -> state.settings.due(who.first)?.let { it <= state.today } == true }
    // Days nobody wrote anything down. Bills write themselves, so they don't count.
    val quiet = remember(state.entries, state.today) {
        state.entries.filter { it.kind != Kind.OPENING && it.category?.base != Category.BILLS }.maxOfOrNull { it.at }?.let { (state.today.toEpochDay() - java.time.Instant.ofEpochMilli(it).atZone(state.zone).toLocalDate().toEpochDay()).toInt() } ?: 0
    }
    // What went on by itself in those days: "Meanwhile Rent and Netflix were paid, 515."
    val meanwhile = remember(state.entries, state.today, quiet) {
        val names = state.bills.map { Parser.keyOf(it.name) }.toSet()
        state.entries.filter { it.kind == Kind.EXPENSE && it.category?.base == Category.BILLS && state.day(it) > state.today.minusDays(quiet.toLong()) && Parser.keyOf(it.note) in names }.takeIf { it.isNotEmpty() }?.let { paid ->
            val who = paid.map { it.note.replaceFirstChar(Char::uppercase) }.distinct()
            val list = when { who.size == 1 -> who[0]; who.size <= 3 -> who.dropLast(1).joinToString(", ") + " and " + who.last(); else -> "${who.size} bills" }
            "Meanwhile $list ${if (who.size == 1) "was" else "were"} paid" + (if (state.settings.hidden) "" else ", ${money.format(paid.sumOf { it.amount })}") + "."
        }
    }
    val months = state.months
    val gone = months.getOrNull(months.lastIndex - 1)?.takeIf { state.today.dayOfMonth <= 4 && it.spent > 0 && "month ${it.month}" !in state.settings.no }
    // Somebody who always pays back within days, and this time hasn't.
    val slow = remember(state.entries, state.settings.no) {
        state.summary.owed.firstOrNull { (who, sum) ->
            val between = state.entries.filter { it.person.equals(who, true) }
            val usual = Habits.paysBackIn(between); val since = Habits.since(between)
            who != Parser.FRIENDS && usual != null && since != null && (state.now - since) / DAY > usual * 3 / 2 + 2 && "slow $who $sum" !in state.settings.no && state.settings.due(who) == null
        }
    }
    val tip = state.insights.firstOrNull { it.weight >= 1.5 && it.mood == Insight.Mood.WATCH }
    when {
        state.settings.driveOther != null -> WhichPhone(state, actions)
        state.settings.driveAsks -> Notice(R.drawable.ic_cloud, "Google wants you to sign in again", detail = "Then the backup carries on.", onClick = { actions.signIn() })
        state.settings.failingSince?.let { state.now - it > 3L * DAY } == true -> Notice(R.drawable.ic_cloud, "Backup isn't working", detail = "Have a look", onClick = { open(Over.Backup) })
        due != null -> {
            val (who, theirs) = due
            Notice(
                R.drawable.ic_day, if (theirs) "${who.first} said they'd pay you back by now" else "Time to pay ${who.first} back", detail = money.format(who.second), onClick = { open(Over.Person(who.first)) },
            )
        }
        state.trials.any { it.ends <= state.today.plusDays(1) } -> TrialNotice(state, state.trials.first(), actions, open)
        state.payday != null -> PaydayNotice(state, actions)
        // Asked once. Everything that says how long the money lasts goes by it.
        state.settings.paid == null && state.ahead.payday == null && "paid" !in state.settings.no && state.entries.any { it.kind == Kind.EXPENSE } ->
            Notice(R.drawable.ic_day, "When do you get paid?", detail = "Then I can say how much you can spend a day until it comes.") {
                Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                    Small("Pick the day", true) { open(Over.Payday) }
                    Small("It varies") { actions.set(Settings.PAID, app.hishab.core.Payday.Never.write()) }
                }
            }
        slow != null -> Notice(R.drawable.ic_people, "${slow.first} usually pays back sooner", detail = if (state.settings.hidden) "It has been longer than usual." else "${money.format(slow.second)} is still open, longer than usual.") {
            Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                Small("Have a look", true) { open(Over.Person(slow.first)) }
                Small("Okay") { actions.turnDown("slow ${slow.first} ${slow.second}") }
            }
        }
        quiet >= 2 && state.entries.count { it.kind == Kind.EXPENSE } > 3 && "quiet ${state.today}" !in state.settings.no ->
            Notice(R.drawable.ic_day, "Nothing for $quiet days", detail = listOfNotNull(meanwhile, "Tell what you remember, all in one go. A rough guess is fine.").joinToString(" ")) {
                Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                    if (tell != null) Small("Say it", true) { tell() }
                    Small("I spent nothing") { actions.turnDown("quiet ${state.today}") }
                }
            }
        gone != null -> {
            val name = gone.month.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
            val before = months.getOrNull(months.lastIndex - 2)?.takeIf { it.spent > 0 }
            val than = before?.let { b -> (gone.spent - b.spent).let { d -> if (d == 0L) null else "${money.format(abs(d))} ${if (d < 0) "less" else "more"} than ${b.month.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)}" } }
            Notice(R.drawable.ic_bars, "$name in short", detail = if (state.settings.hidden) "Have a look back" else listOfNotNull("${money.format(gone.spent)} spent", than).joinToString(", ") + ".") {
                Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                    Small("Look back", true) { open(Over.Back(gone.month)) }
                    // What was kept and is still lying around.
                    val over = if (state.settings.hidden) 0 else minOf(app.hishab.core.Aside.leftover(state.entries, gone, state.zone, state.shelves), state.ahead.spendable - state.ahead.due) / money.one * money.one
                    if (over >= 10 * money.one && state.settings.keep != null) Small("Put the ${money.format(over)} you kept aside") { actions.aside(state.toPutAside(over).let { p -> val rest = over - p.sumOf { it.second }; if (rest > 0) p + (null to rest) else p }); actions.turnDown("month ${gone.month}") }
                    Small("Okay") { actions.turnDown("month ${gone.month}") }
                }
            }
        }
        state.missed.isNotEmpty() -> Notice(R.drawable.ic_repeat, if (state.missed[0].daysAgo == 0) "Did you also have this today?" else "Did you also have this yesterday?") {
            state.missed.forEach { m ->
                val e = m.entry
                Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text("${e.title(state.book)} ${money.format(e.amount)}", Modifier.weight(1f).padding(start = 34.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Small("No") { actions.turnDown("${Parser.keyOf(e.note)}@${state.today.minusDays(m.daysAgo.toLong())}") }
                    Small("Yes", true) { actions.add(listOf(e), m.daysAgo) }
                }
            }
        }
        spotted != null -> Notice(R.drawable.ic_repeat, "Is ${spotted.name} a monthly bill?", detail = "Then it writes itself down, next on ${state.sayDay(spotted.next)}.") {
            Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                Small("Yes", true) { actions.setBill(spotted) }
                Small("No") { actions.turnDown(Parser.keyOf(spotted.name)) }
            }
        }
        // Asked once, after the first few things, when someone has seen how it works.
        state.summary.owed.isEmpty() && state.summary.owes.isEmpty() && "owes" !in state.settings.no && state.entries.count { it.kind == Kind.EXPENSE } in 1..12 && state.entries.none { it.person != null } ->
            Notice(R.drawable.ic_people, "Does anyone owe you, or do you owe someone?", detail = "Write it down once and you'll never have to remember it.") {
                Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                    Small("Add it", true) { go(Tab.MONEY) }
                    Small("No") { actions.turnDown("owes") }
                }
            }
        // Once there is something to lose, and only until it is answered.
        state.settings.driveAccount == null && state.entries.count { it.kind == Kind.EXPENSE } >= 5 && "drive" !in state.settings.no -> Notice(R.drawable.ic_cloud, "Keep this safe?", detail = "Sign in once, and it saves itself to your own Google Drive. A new phone carries on from there.") {
            Chips(Modifier.padding(start = 34.dp, top = 10.dp)) { Small("Sign in with Google", true) { actions.signIn() }; Small("Not now") { actions.turnDown("drive") } }
        }
        // Asked once for each, when there is enough of it to be worth a place of its own.
        state.sectionIdea != null -> state.sectionIdea!!.let { (r, some) ->
            Notice(r.sign.let { s -> state.book.kinds.firstOrNull { it.sign == s }?.icon ?: Category.own(r.name, s).icon }, "A section for ${r.name.lowercase()}?", detail = "${some.map { it.title(state.book) }.distinctBy { it.lowercase() }.take(3).joinToString(", ")}: ${some.size} things in two months.") {
                Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                    Small("Yes", true) { actions.openSection(r.name, r.sign, some) }
                    Small("No") { actions.turnDown("idea ${r.name}") }
                }
            }
        }
        tip != null -> Notice(R.drawable.ic_bulb, tip.title, detail = tip.tip ?: tip.detail, onClick = { go(Tab.INSIGHTS) })
        cash != null && counted != null && counted >= 14 && "count ${state.today.minusDays(state.today.dayOfWeek.value - 1L)}" !in state.settings.no ->
            Notice(R.drawable.ic_cash, "Does your cash still match?", detail = "Last counted $counted days ago.") {
                Chips(Modifier.padding(start = 34.dp, top = 10.dp)) {
                    Small("Count it", true) { open(Over.Place(cash.id)) }
                    Small("Not now") { actions.turnDown("count ${state.today.minusDays(state.today.dayOfWeek.value - 1L)}") }
                }
            }
    }
}

private const val DAY = 24L * 60 * 60 * 1000

/** The first time, with nothing written down yet. Touching one puts it in the text box. */
@Composable
private fun Start(state: HomeState, onExample: (String) -> Unit) {
    val small = Currencies.example(state.book.money.code)
    val big = (small.filter(Char::isDigit).toLongOrNull() ?: 5) * 600
    Section("Say it like you'd tell a friend") {
        listOf("coffee $small" to R.drawable.ic_food, "got my salary $big" to R.drawable.ic_money_in, "lent Sam $small" to R.drawable.ic_people).let { all ->
            all.forEach { (text, icon) -> Item({ Tile(icon) }, "“$text”", modifier = Modifier, last = text == all.last().first, arrow = true, onClick = { onExample(text) }) }
        }
    }
}

@Composable
private fun Places(state: HomeState, open: (Over) -> Unit) {
    val money = state.book.money
    Section("Where it is", action = if (state.book.accounts.size > 1) "Move money" to { open(Over.Move()) } else null) {
        state.book.accounts.forEach { a ->
            val amount = state.summary.accounts[a.id] ?: 0
            Item({ Tile(a.type.icon) }, a.name, "", if (state.settings.hidden) HIDDEN else money.format(amount), color = if (amount < 0 && a.type != AccountType.CREDIT) colors.bad else colors.text, last = a == state.book.accounts.last(), label = "Open", onClick = { open(Over.Place(a.id)) })
        }
    }
}

/** One entry as a row, the same everywhere. */
@Composable
internal fun EntryRow(state: HomeState, e: Entry, last: Boolean = false, day: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val (sum, plus) = e.sum(state)
    val on = state.day(e)
    Item(
        { Mark(e) }, e.title(state.book), listOfNotNull(e.how(state), if (day && on != state.today) state.sayDay(on) else null).joinToString(" · "),
        if (state.settings.hidden) HIDDEN else sum, modifier, if (plus) colors.good else colors.text, last = last, label = "Change", onClick = onClick,
    )
}

@Composable
private fun Latest(state: HomeState, open: (Over) -> Unit, onAll: () -> Unit) {
    val some = remember(state.entries) { state.entries.filter { it.kind != Kind.OPENING && it.kind != Kind.OLD_LOAN && it.kind != Kind.OLD_DEBT && !it.aside }.take(5) }
    Section("Latest", action = "See all" to onAll) {
        // A new line rises out of the text box into its place, and one that is taken back folds away.
        val rows = remember { mutableListOf<Pair<Entry, MutableTransitionState<Boolean>>>() }
        remember(some) {
            val first = rows.isEmpty()
            rows.removeAll { (_, at) -> at.isIdle && !at.currentState }
            rows.forEach { (e, at) -> at.targetState = some.any { it.id == e.id } }
            some.forEachIndexed { i, e ->
                val had = rows.indexOfFirst { it.first.id == e.id }
                if (had >= 0) rows[had] = e to rows[had].second
                else rows.add((some.getOrNull(i - 1)?.let { b -> rows.indexOfFirst { it.first.id == b.id } + 1 } ?: 0).coerceAtMost(rows.size), e to MutableTransitionState(first).apply { targetState = true })
            }
            rows.toList()
        }.forEach { (e, at) ->
            androidx.compose.runtime.key(e.id) {
                AnimatedVisibility(
                    at, enter = expandVertically(tween(260, easing = Settle), Alignment.Top) + slideInVertically(tween(300, easing = Settle)) { it } + fadeIn(tween(200, 60)),
                    exit = shrinkVertically(tween(220, easing = Settle), Alignment.Top) + slideOutHorizontally(tween(220)) { -it / 3 } + fadeOut(tween(140)),
                ) { EntryRow(state, e, e.id == some.lastOrNull()?.id, day = true) { open(Over.Fix(e.id)) } }
            }
        }
    }
}

@Composable
private fun SpentThisMonth(state: HomeState, onMore: () -> Unit) {
    val s = state.summary
    val money = state.book.money
    Section("Spent this month", action = "Details" to onMore) {
        Column(Modifier.padding(start = Side, end = Side, top = 4.dp)) {
            val usual = s.usualByNow
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (state.settings.hidden) HIDDEN else money.format(s.monthSpending), style = Type.title)
                if (usual != null && usual > 0) {
                    val gap = s.monthSpending - usual
                    if (abs(gap) * 20 > usual) Text("${money.format(abs(gap))} ${if (gap > 0) "more" else "less"} than usual", Modifier.padding(start = 10.dp, bottom = 4.dp), colors.dim, style = Type.small)
                }
            }
            PartsBar(s.monthByCategory.map { it.second }, Modifier.padding(top = 12.dp, bottom = 6.dp))
            s.monthByCategory.take(4).forEachIndexed { i, (kind, amount) ->
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colors.shades[i % colors.shades.size].first, CircleShape))
                    Text(kind?.label ?: "No kind yet", Modifier.weight(1f).padding(start = 10.dp), style = Type.small)
                    Text(if (state.settings.hidden) HIDDEN else money.format(amount), style = Type.small.copy(fontWeight = Type.strong.fontWeight))
                }
            }
        }
    }
}

/** A bar for each day of the month. Touch one to see that day. */
@Composable
private fun EachDay(state: HomeState) {
    val daily = state.summary.daily
    var picked by remember(state.today) { mutableStateOf(daily.lastIndex) }
    Section("Each day", side = "${state.sayDay(state.today.withDayOfMonth(picked + 1))}, ${state.book.money.format(daily[picked])}") {
        Bars(daily, picked, "What you spent each day", Modifier.padding(start = Side, end = Side, top = 8.dp).height(92.dp), slots = state.today.lengthOfMonth()) { picked = it }
    }
}

/** The next few bills, and what they add up to in a month. */
@Composable
internal fun Coming(state: HomeState, onOpen: () -> Unit) {
    val money = state.book.money
    val some = state.bills.take(3)
    Section("Coming up", action = "${money.format(state.bills.sumOf { it.perMonth })} a month" to onOpen) {
        some.forEach { b -> Item({ Tile(b.category.icon) }, b.name, state.sayDay(b.next), money.format(b.amount), last = b == some.last(), onClick = onOpen, label = "All bills") }
    }
}

/** Both directions, because either way the money is not where it belongs yet. */
@Composable
internal fun Owed(state: HomeState, open: (Over) -> Unit) {
    val s = state.summary
    val money = state.book.money
    @Composable fun rows(people: List<Pair<String, Long>>, mine: Boolean) = people.forEach { (who, amount) ->
        val due = state.settings.due(who)
        Item(
            { if (who == Parser.FRIENDS) Tile(R.drawable.ic_people) else Initial(who) }, who, if (due != null) "By ${state.sayDay(due).replaceFirstChar { if (it == 'T' || it == 'Y') it.lowercaseChar() else it }}" else if (mine) "Owes you" else "You owe",
            if (state.settings.hidden) HIDDEN else money.format(amount), last = who == people.last().first, arrow = true, onClick = { open(Over.Person(who)) },
        )
    }
    if (s.owed.isNotEmpty()) Section("Owes you", side = "Not in your total") { rows(s.owed, true) }
    if (s.owes.isNotEmpty()) Section("You owe", side = "Still in your total") { rows(s.owes, false) }
}

/** Other people's money. Kept visibly apart, because none of it is in the total. */
@Composable
internal fun Held(state: HomeState, open: (Over) -> Unit, add: Boolean = false) {
    val money = state.book.money
    Section("Held for others", side = if (state.book.pots.isEmpty()) null else "Not in your total") {
        state.book.pots.forEach { pot ->
            val left = state.summary.held[pot.id] ?: 0
            Item(
                { Tile(pot.type.icon) }, pot.name, if (left < 0) "Paid out more than came in" else "", if (state.settings.hidden) HIDDEN else money.format(left),
                last = !add && pot == state.book.pots.last(), arrow = true, onClick = { open(Over.Pot(pot.id)) },
            )
        }
        if (add) {
            if (state.book.pots.isEmpty()) Text("Prize money, a trip fund, a club: money you look after that isn't yours. It never mixes with your total.", Modifier.padding(start = Side, end = Side, bottom = 6.dp), colors.dim, style = Type.small)
            Another("Add one") { open(Over.NewPot) }
        }
    }
}

/** The ones you give money to, one touch away. */
@Composable
internal fun OftenPaid(state: HomeState, onPick: (String) -> Unit) {
    Section("People you pay") {
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(state.people) { who ->
                Column(Modifier.width(72.dp).tap { onPick(who) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Initial(who, size = 52.dp)
                    Text(who, Modifier.padding(top = 6.dp), style = Type.small.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
