package app.hishab

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hishab.core.Category
import app.hishab.core.Kind
import app.hishab.core.Parser
import app.hishab.core.Ready

/** What spending is sorted into. None of it is fixed: rename one, throw one out, open your own. */
@Composable
internal fun SectionsScreen(state: HomeState, actions: Actions, onClose: () -> Unit) {
    val money = state.book.money
    // The one that is open, by its name, so that it stays open while it is being made.
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var making by rememberSaveable { mutableStateOf(false) }
    val kind = state.book.kinds.find { it.label.equals(open, true) }
    if (making) return Making(state, { making = false }) { label, sign, words -> actions.addSection(label, sign, words); open = label.trim(); making = false }
    if (kind != null) return OneSection(state, kind, actions, { open = it }) { open = null }

    val month = remember(state.months) { state.months.lastOrNull()?.kinds.orEmpty().toMap() }
    // The ones that would have the most in them already come first.
    val offers = remember(state.entries, state.book.kinds) {
        val notes = state.entries.takeLast(400).filter { it.kind == Kind.EXPENSE }.map { " ${Parser.keyOf(it.note)} " }
        Ready.all.filter { r -> state.book.kinds.none { it.label.equals(r.name, true) } }.sortedByDescending { r -> notes.count { n -> r.words.any { " $it " in n } } }.take(9)
    }
    Page("Sections", "What you spend is sorted into these. Rename them, throw them out, or open your own.", onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Section("Open one") {
                Chips(Modifier.padding(horizontal = Side)) {
                    offers.forEach { r -> Chip(r.name, SIGNS[r.sign] ?: R.drawable.ic_own_tag) { actions.addSection(r.name, r.sign); open = r.name } }
                    Chip("Something else", R.drawable.ic_plus) { making = true }
                }
            }
            Section("Yours") {
                state.book.kinds.forEach { k ->
                    val spent = month[k] ?: 0
                    Item(
                        { Tile(k.icon) }, k.label, if (spent > 0) "This month" else "Nothing this month", if (spent <= 0) "" else if (state.settings.hidden) HIDDEN else money.format(spent),
                        arrow = true, last = k == state.book.kinds.last(), onClick = { open = k.label },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Signs(picked: String, onPick: (String) -> Unit) = FlowRow(Modifier.padding(horizontal = Side), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
    SIGNS.forEach { (sign, icon) ->
        val on = sign == picked
        Box(Modifier.size(48.dp).semantics { selected = on; contentDescription = sign }.tap(give = 0.08f) { onPick(sign) }.background(if (on) colors.accent else colors.soft, ControlShape), Alignment.Center) { Picture(icon, if (on) colors.onAccent else colors.text) }
    }
}

/** One nobody thought of: what it is called and a few things that belong in it. */
@Composable
private fun Making(state: HomeState, onClose: () -> Unit, onDone: (String, String, List<String>) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var words by rememberSaveable { mutableStateOf("") }
    var sign by rememberSaveable { mutableStateOf<String?>(null) }
    val guess = remember(name) { if (name.isBlank()) "tag" else Ready.signFor(name) }
    val ready = remember(name) { Ready.find(name) }
    val taken = state.book.kinds.any { it.label.equals(name.trim(), true) }
    BackHandler(onBack = onClose)
    Page("A new section", null, onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            NameField(name, "What is it called?", Modifier.padding(start = Side, end = Side, top = 12.dp)) { name = it }
            if (ready != null) Text("Knows ${ready.words.take(4).joinToString(", ")} and ${ready.words.size - 4} more already.", Modifier.padding(start = Side, end = Side, top = 10.dp), colors.dim, style = Type.small)
            Section("What belongs in it?") {
                NameField(words, "Two or three things, like mooring, sails", Modifier.padding(horizontal = Side), long = 120) { words = it }
                Text("What is like them comes along by itself. You can also skip this: it learns from what you put here.", Modifier.padding(start = Side, end = Side, top = 8.dp), colors.dim, style = Type.small)
            }
            Section("Its picture") { Signs(sign ?: guess) { sign = it } }
        }
        BigButton(if (taken) "That one is there already" else "Open it", Modifier.padding(start = Side, end = Side, top = 10.dp, bottom = 12.dp).imePadding(), name.isNotBlank() && !taken) { onDone(name, sign ?: guess, listed(words)) }
    }
}

private fun listed(words: String) = words.split(",", "\n", " and ").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()

/** Everything about one section: its name, its picture, what belongs in it, and what is in it. */
@Composable
private fun OneSection(state: HomeState, kind: Category, actions: Actions, onName: (String) -> Unit, onClose: () -> Unit) {
    val own = state.book.sections.find { it.kind == kind }
    val given = own?.words.orEmpty()
    var name by rememberSaveable(kind.name) { mutableStateOf(kind.label) }
    var word by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf(false) }
    val inside = remember(state.entries, kind) { state.entries.filter { it.category == kind && it.kind == Kind.EXPENSE }.sortedByDescending { it.at } }
    // What was put here by hand teaches the same as what was typed in.
    val taught = remember(state.learned, kind) { state.learned.filter { (k, l) -> l.category == kind && !k.startsWith("#") }.keys.toList() }
    val ready = remember(kind) { if (kind.base == kind && kind.own) Ready.find(kind.label) else null }
    // Written down before this section was there.
    val fits = remember(state.entries, state.book, kind) { if (!kind.own) emptyList() else state.entries.filter { it.kind == Kind.EXPENSE && it.category != kind && it.note.isNotBlank() && state.parser.guess(it.note) == kind } }
    fun save(label: String = kind.label, sign: String = kind.sign ?: "", words: List<String> = given) { actions.changeSection(kind, label, sign, words); onName(label.trim()) }
    BackHandler(onBack = onClose)
    val taken = !name.trim().equals(kind.label, true) && state.book.kinds.any { it.label.equals(name.trim(), true) }
    Page(kind.label, null, onClose, { if (kind.base != Category.OTHER) IconButton(R.drawable.ic_trash, "Throw it out", color = colors.bad) { removing = true } }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().padding(top = 8.dp, bottom = 24.dp)) {
            if (removing) Notice(R.drawable.ic_trash, "Throw ${kind.label} out?", detail = if (inside.isEmpty()) "Nothing is in it." else "The ${inside.size} ${if (inside.size == 1) "thing" else "things"} in it stay, and go to where they fit best.") {
                Row(Modifier.padding(start = 34.dp, top = 10.dp), Arrangement.spacedBy(8.dp)) { Small("Throw it out", true) { actions.removeSection(kind); onClose() }; Small("Keep it") { removing = false } }
            }
            if (fits.isNotEmpty()) Notice(kind.icon, if (fits.size == 1) "Something from before fits here" else "${fits.size} things from before fit here", detail = fits.map { it.title(state.book) }.distinct().take(3).joinToString(", ")) {
                Row(Modifier.padding(start = 34.dp, top = 10.dp), Arrangement.spacedBy(8.dp)) { Small("Move them here", true) { actions.moveInto(kind, fits) } }
            }
            Row(Modifier.padding(start = Side, end = Side, top = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                NameField(name, "Its name", Modifier.weight(1f)) { name = it }
                if (name.isNotBlank() && name.trim() != kind.label) Box(Modifier.background(if (taken) colors.soft else colors.accent, ControlShape).tap(!taken) { save(label = name) }.padding(18.dp, 14.dp)) { Text(if (taken) "Taken" else "Rename", color = if (taken) colors.dim else colors.onAccent, style = Type.strong) }
            }
            Section("What belongs here") {
                val all = given.filter { !it.startsWith("-") }.map { it to true } + taught.filter { it !in given }.map { it to false }
                if (ready != null) Text("Knows ${ready.words.filter { "-$it" !in given }.take(5).joinToString(", ")} and ${ready.words.size - 5} more by itself.", Modifier.padding(start = Side, end = Side, bottom = 10.dp), colors.dim, style = Type.small)
                else if (all.isEmpty()) Text(if (kind.own && kind.base == kind) "Add a few things, or just put something here once. It learns from that." else "It knows this one well. When you move something here, it learns that too.", Modifier.padding(start = Side, end = Side, bottom = 10.dp), colors.dim, style = Type.small)
                if (all.isNotEmpty()) Chips(Modifier.padding(start = Side, end = Side, bottom = 10.dp)) {
                    all.takeLast(40).forEach { (w, typed) -> Chip("$w  ✕") { if (typed) save(words = given - w) else actions.forget(w) } }
                }
                if (kind.own) Row(Modifier.padding(horizontal = Side), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    NameField(word, "Add something", Modifier.weight(1f), long = 60, onDone = { if (word.isNotBlank()) { save(words = given + listed(word).filter { it !in given }); word = "" } }) { word = it }
                    if (word.isNotBlank()) Box(Modifier.background(colors.accent, ControlShape).tap { save(words = given + listed(word).filter { it !in given }); word = "" }.padding(18.dp, 14.dp)) { Text("Add", color = colors.onAccent, style = Type.strong) }
                }
            }
            Section("In it", side = if (inside.isEmpty()) null else if (inside.size == 1) "1 thing" else "${inside.size} things") {
                if (inside.isEmpty()) Item({ Tile(kind.icon) }, "Say “${(given.firstOrNull { !it.startsWith("-") } ?: ready?.words?.first() ?: kind.label.lowercase())} 20”", "Then it shows up here", last = true)
                inside.take(12).forEach { e -> Item({ Mark(e) }, e.title(state.book), state.sayDay(state.day(e)), if (state.settings.hidden) HIDDEN else state.book.money.format(e.spending), last = e === inside.take(12).last()) }
            }
            if (kind.base == kind && kind.own) Section("Its picture") { Signs(kind.sign ?: "tag") { save(sign = it) } }
        }
    }
}
