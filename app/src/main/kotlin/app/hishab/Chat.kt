package app.hishab

import app.hishab.core.Namesakes
import app.hishab.core.Habits
import app.hishab.core.Entry
import app.hishab.core.Kind
import app.hishab.core.MessageReader
import app.hishab.core.ParseResult
import app.hishab.core.Talk
import app.hishab.core.Telling
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** What the app says back. */
data class Reply(
    val said: String,
    val tone: Tone,
    /** What is written down now because of it. */
    val entries: List<Entry> = emptyList(),
    /** One short sentence: why it chose an account, an answer, or what it didn't get. */
    val line: String? = null,
    val ask: Talk.Waiting? = null,
    /** Named, but not one of their places yet. */
    val missing: app.hishab.core.ParseResult.NewPlace? = null,
    /** Chosen by hand and saved with a button, so there is nothing left to check. */
    val byHand: Boolean = false,
    /** Somewhere to go because of it: an [Over]. */
    val go: Any? = null,
    val tab: Tab? = null,
    /** It can be taken back with one touch. */
    val back: Boolean = false,
    /** Whether it is the same John as before, and a way to say that it is another one. */
    val whos: List<Namesakes.Same> = emptyList(),
    /** What a message had told about before, and may be the same payment. */
    val twin: Entry? = null,
    /** Answers to choose from: what is on the button, and what it says. */
    val choices: List<Pair<String, String>> = emptyList(),
    /** Tells two equal replies apart. */
    val at: Long = 0,
) {
    /** One at a time: the one that waits for an answer, or the one that is new. */
    val who: Namesakes.Same? get() = whos.find { !it.settled } ?: whos.find { it.new } ?: whos.singleOrNull()

    enum class Tone {
        /** Written down. */
        DONE,

        /** Nothing is written down yet, it needs an answer first. */
        ASKED,

        /** Not understood. Nothing was written down. */
        LOST,

        /** Only information. */
        TOLD,
    }
}

/**
 * The conversation with the text box, the microphone and the notification. All three share it, so
 * a question asked in one can be answered in another.
 */
class Chat(private val store: Store, private val now: () -> Long) {
    /** What is on screen. Null when there is nothing to show. */
    val reply = MutableStateFlow<Reply?>(null)

    private val one = Mutex()
    /** What was last put into another section all at once, for "undo". */
    private var moved: List<Entry>? = null
    private val BACK = Regex("undo(?: that| it)?|no|put (?:it|them|that) back|take (?:it|that) back|go back", RegexOption.IGNORE_CASE)
        private val UNDER = Regex("(.+?),? (?:put (?:it |that |this )?|file (?:it |that )?)?under (?:the |my |a )?(?:new )?(?:section |category )?(?:called )?(.+?)(?: section| category)?", RegexOption.IGNORE_CASE)
        private val AS_SECTION = Regex("(.+?),? (?:put (?:it |that )?)?(?:in|into|to|for|as|goes in|goes to) (?:the |my |a |an )?(?:new )?(?:(?:section|category) (?:called )?(.+)|(.+?) (?:section|category))", RegexOption.IGNORE_CASE)
        private val INTO = Regex("(.+\\d.*?),? (?:put (?:it |that )?)?(?:in|into|as|goes in|goes to) (?:the |my )?(.+)", RegexOption.IGNORE_CASE)
        private val KEEP = Regex("(?:i(?:'d| would)? (?:want|like|need) to |i wanna |help me |let me |please )?(?:save|keep|put aside|set aside)(?: up)? (?:about |around )?\\p{Sc}?(\\d[\\d.,]*)(?: ?\\p{L}{3,8})? (?:a|each|every|per) month", RegexOption.IGNORE_CASE)
    private val SECTION = Regex("(?:please |can you |could you )?(?:add|make|create|open|start|new)(?: me)?(?: a| an| another)?(?: new)? (?:(?:section|category|kind)(?: of spending)?(?: called| named| for|:)? (.+)|(\\p{L}+(?: \\p{L}+){0,2}) (?:section|category))", RegexOption.IGNORE_CASE)
    private var last: List<Entry> = emptyList()
    private var lastAt = 0L

    /** The words the last entries came from. */
    private var before = ""

    /** What was written down before those, for "remove the bread". */
    private var recent: List<Entry> = emptyList()

    /** What the last change was made to, and what the receipt showed before it. */
    private var changed: Pair<List<Entry>, List<Entry>>? = null
    private var waiting: Talk.Waiting? = null
    private var counted: List<Pair<Long, Long>> = emptyList()

    /** The sentence that made an entry, for as long as the app is open: when it turns out to be something else, that way of saying it is learned. */
    private val said = LinkedHashMap<Long, String>()

    private fun remember(id: Long, text: String) { said[id] = text; if (said.size > 60) said.remove(said.keys.first()) }

    /** The owner made something else of [old]: "that was a loan". */
    suspend fun learnFrom(old: Entry, new: Entry) { if (old.kind != new.kind) said[old.id]?.let { store.learnShape(it, new.kind) } }

    private fun talk(state: HomeState): Talk {
        // After a while "no, 6" is about something else.
        val fresh = now() - lastAt < REMEMBERED
        return Talk(state.parser, state.book, if (fresh) last else emptyList(), waiting, state.today, if (fresh) counted else emptyList(), if (fresh) before else "", if (fresh) recent else emptyList())
    }

    /** A strange sentence may be misunderstood, but it may never close the app. */
    private fun understand(state: HomeState, text: String, spoken: Boolean): Talk.Heard = try {
        // An answer to an open question comes first. Otherwise it may be a whole day in one go.
        val reply = if (waiting != null) talk(state).hear(text, spoken).takeIf { it is Talk.Heard.Change } else null
        reply ?: Telling(state.parser, state.book, state.today).hear(text)?.let(Talk.Heard::Day) ?: talk(state).hear(text, spoken)
    } catch (_: RuntimeException) {
        Talk.Heard.Lost("I don't get that one. Try it in other words.")
    }

    /** Advice, an order or something to remember. Null when it is none of those. */
    private suspend fun advised(state: HomeState, text: String): Reply? {
        val act = withContext(Thinking.on) { state.wise.hear(text) } ?: return null
        fun told(line: String, choices: List<Pair<String, String>> = emptyList(), undo: Boolean = false) = Reply(text, Reply.Tone.TOLD, line = line, choices = choices, back = undo).copy(at = now()).also { reply.value = it }
        suspend fun memos(all: List<app.hishab.core.Memo>) { val was = store.setting(Settings.MEMOS); store.set(Settings.MEMOS, app.hishab.core.Memo.write(all)); back = { if (was == null) store.unset(Settings.MEMOS) else store.set(Settings.MEMOS, was) } }
        return when (act) {
            is app.hishab.core.Wise.Act.Say -> told(if (state.settings.hidden) "Your sums are hidden. Touch the eye at the top first." else act.line)
            is app.hishab.core.Wise.Act.Ask -> told(act.question, act.answers)
            is app.hishab.core.Wise.Act.Remember -> { memos(state.settings.memos + act.memo); told("I'll remember: ${act.memo.text}", undo = true) }
            is app.hishab.core.Wise.Act.Forget -> { memos(state.settings.memos - act.memos.toSet()); told(if (act.memos.size == 1) "Forgotten: ${act.memos[0].text}" else "All ${act.memos.size} notes are gone", undo = true) }
            is app.hishab.core.Wise.Act.Count -> { val was = state.summary.accounts[act.account] ?: 0; store.count(act.account, act.amount); back = { store.count(act.account, was) }; told(act.line, undo = true) }
            is app.hishab.core.Wise.Act.Save -> {
                val saved = store.add(act.entries); last = saved; lastAt = now(); waiting = null; counted = emptyList(); changed = null; before = text
                Reply(text, Reply.Tone.DONE, saved, act.line).copy(at = now()).also { reply.value = it }
            }
        }
    }

    /** What saying this would do, without doing it. Null for a question and for nothing at all. */
    fun peek(state: HomeState, text: String): Talk.Heard? {
        if (text.isBlank() || keeping(state, text) != null || wish(state, text) != null || order(state, text) != null) return null
        filed(state, text)?.let { return peek(state, it.first) }
        message(state, text)?.let { return it }
        if (waiting == null && (state.answer(text) != null || state.wise.hear(text).let { it != null && it !is app.hishab.core.Wise.Act.Save } || state.wise.onlyAsks(text))) return null
        (if (waiting == null) state.wise.hear(text) as? app.hishab.core.Wise.Act.Save else null)?.let { return Talk.Heard.Save(ParseResult.Ok(it.entries)) }
        return understand(state, text, false)
    }

    /** "I want to save 300 a month" is a budget, not something that happened. */
    private fun keeping(state: HomeState, text: String): Long? = KEEP.matchEntire(text.trim().trimEnd('.', '!'))?.let { state.book.money.parse(it.groupValues[1].replace(",", "")) }?.takeIf { it > 0 }

    /** "Toner 12 under skincare", also when there is no such section yet: then there is one now. */
    private fun filed(state: HomeState, text: String): Pair<String, String>? {
        val t = text.trim().trimEnd('.', '!')
        val m = UNDER.matchEntire(t) ?: AS_SECTION.matchEntire(t) ?: INTO.matchEntire(t)?.takeIf { state.book.kindNamed(it.groupValues[2]) != null && state.parser.onlyPlace(it.groupValues[2]) == null } ?: return null
        val name = m.groupValues.drop(2).first { it.isNotEmpty() }.trim()
        return if (m.groupValues[1].none(Char::isDigit) || name.any(Char::isDigit) || name.length !in 2..24 || state.parser.onlyPlace(name) != null) null else m.groupValues[1].trim() to name
    }
    private suspend fun fileUnder(state: HomeState, text: String, rest: String, name: String, spoken: Boolean): Reply? {
        val first = sayIt(rest, spoken) ?: return null
        if (first.tone != Reply.Tone.DONE || first.entries.none { it.kind == Kind.EXPENSE || it.kind == Kind.LEND }) return first
        val old = state.book.kindNamed(name)
        val kind = old ?: store.addSection(name, app.hishab.core.Ready.signFor(name)) ?: return first
        val new = first.entries.map { e -> if (e.kind != Kind.EXPENSE && e.kind != Kind.LEND) e else e.copy(category = kind).also { store.fix(e, it) } }
        last = new
        return first.copy(said = text, entries = new, line = if (old == null) "${kind.label} is a new section. Things like this go there from now on." else first.line, at = now()).also { reply.value = it }
    }

    /** "Another John", "always this John" and "not spent yet", about what is on the receipt. */
    private suspend fun answered(state: HomeState, text: String): Reply? {
        val shown = reply.value?.takeIf { it.tone == Reply.Tone.DONE && it.ask == null && now() - it.at < REMEMBERED } ?: return null
        if (NOT_SPENT.matches(text.trim().trimEnd('.', '!'))) shown.borrowedFor()?.let { (loan, spent) ->
            store.delete(listOf(spent)); last = listOf(loan)
            return shown.copy(entries = listOf(loan), line = "Okay, it's only borrowed. Write it down when you spend it.", at = now()).also { reply.value = it }
        }
        shown.twin?.let { twin ->
            val t = text.trim().trimEnd('.', '!').lowercase()
            if (ONCE.matches(t)) {
                val typed = shown.entries.single()
                // What they call it is better than what the bank calls it. Where it came from, the bank knows.
                val one = twin.copy(note = typed.note.ifBlank { twin.note }, category = typed.category ?: twin.category)
                store.once(typed, one); last = listOf(one)
                return shown.copy(entries = listOf(one), line = "Counted once, from ${state.book.name(one.account)}.", twin = null, at = now()).also { reply.value = it }
            }
            if (TWO.matches(t)) return shown.copy(twin = null, line = "Okay, two payments.", at = now()).also { reply.value = it }
        }
        val who = shown.who ?: return null
        val (answer, name) = Namesakes.answer(text, who) ?: return null
        if (answer == Namesakes.Answer.OTHER) return somebodyElse(state, shown, who)
        if (answer == Namesakes.Answer.ALWAYS) store.set(Settings.alwaysKey(who.said), name)
        val entries = store.about(fresh(state, shown.entries), who.now, name); last = entries
        return shown.copy(entries = entries, line = if (answer == Namesakes.Answer.ALWAYS) "Okay, ${who.said} is always ${if (name.equals(who.said, true)) "this one" else name} from now on." else aside(entries), whos = shown.whos.map { if (it === who) who.copy(now = name, always = answer == Namesakes.Answer.ALWAYS, settled = true, new = false) else it }, at = now()).also { reply.value = it }
    }

    /** A new person with that name. From now on it isn't always the same one. */
    private suspend fun somebodyElse(state: HomeState, shown: Reply, who: Namesakes.Same): Reply {
        val new = Namesakes.next(who.said, state.everybody + who.all)
        store.unset(Settings.alwaysKey(who.said))
        val entries = store.about(fresh(state, shown.entries), who.now, new); last = entries
        return shown.copy(entries = entries, line = null, whos = shown.whos.filter { it !== who } + who.copy(now = new, all = who.all + new, always = false, settled = true, new = true), at = now()).also { reply.value = it }
    }
    private suspend fun fresh(state: HomeState, all: List<Entry>): List<Entry> { val now = (store.state.first() ?: state).entries; return all.map { e -> now.find { it.id == e.id } ?: e } }

    private fun List<Namesakes.Same>.name(e: Entry): Entry = find { it.said.equals(e.person, true) }?.let { e.copy(person = it.now) } ?: e
    /** Passed from one to another: how much of it was owed is known here. */
    private fun passedOn(state: HomeState, all: List<Entry>, whos: List<Namesakes.Same>) = Namesakes.passedOn(all.map { whos.name(it) }) { who -> state.summary.owes.find { it.first.equals(who, true) }?.second ?: 0 }
    private fun look(state: HomeState, entries: List<Entry>): List<Namesakes.Same> =
        Namesakes.lookAll(entries, state.everybody, state.summary.owed.map { it.first }, state.summary.owes.map { it.first }, state.settings::always)

    private fun wish(state: HomeState, text: String) = if (waiting != null) null else app.hishab.core.Wish.read(text, state.book.money, state.today, state.goals)

    private fun tell(text: String, line: String) = Reply(text, Reply.Tone.TOLD, line = line).copy(at = now()).also { reply.value = it }

    private fun message(state: HomeState, text: String): Talk.Heard? {
        if (!MessageReader.looksLikeOne(text)) return null
        val read = state.reader.read(text) ?: return Talk.Heard.Lost("I can't read this message. Type the amount and what it was.")
        return Talk.Heard.Save(ParseResult.Ok(listOf(read.entry)))
    }

    /** How the last thing that was changed by typing is taken back. */
    private var back: (suspend () -> Unit)? = null

    suspend fun say(text: String, spoken: Boolean = false): Reply? = one.withLock { sayIt(text, spoken) }

    /** Something to do. While a question of the app is open only what can't be an answer to it: "limit food to 200" is never where the money went. */
    private fun order(state: HomeState, text: String) = commands(state).read(text)?.takeIf { c ->
        waiting == null || c is app.hishab.core.Command.Limit || c is app.hishab.core.Command.Choose || c is app.hishab.core.Command.StopBudget || c is app.hishab.core.Command.Income || c is app.hishab.core.Command.PaidOn
    }

    private suspend fun sayIt(text: String, spoken: Boolean): Reply? {
        val state = store.state.first() ?: return Reply(text, Reply.Tone.LOST, line = "Open the app once to set it up.")
        if (text.isBlank()) return null
        answered(state, text)?.let { return it }
        // "Took 50 from another John"
        if (waiting == null && text.any(Char::isDigit)) Namesakes.another(text, state.everybody)?.let { rest ->
            val r = sayIt(rest, spoken) ?: return null
            val name = r.entries.firstNotNullOfOrNull { it.person }
            return if (r.tone != Reply.Tone.DONE || name == null) r else somebodyElse(state, r, r.whos.find { rest.contains(it.said, true) } ?: Namesakes.Same(name, name, listOf(name)))
        }
        val how = back; back = null
        if (how != null && BACK.matches(text.trim().trimEnd('.', '!'))) { how(); return tell(text, "Taken back") }
        filed(state, text)?.let { (rest, name) -> return fileUnder(state, text, rest, name, spoken) }
        keeping(state, text)?.let { keep ->
            // Said again it is a new number for saving. What they want to spend at most stays.
            val p = state.plan.having(app.hishab.core.Plan.Choice(keep, state.settings.spend))
            store.set(Settings.KEEP, keep.toString())
            return tell(text, chose(state, p))
        }
        wish(state, text)?.let { w ->
            val money = state.book.money
            when (w) {
                is app.hishab.core.Wish.Put -> {
                    val saved = store.aside(listOf(w.goal.name to w.amount), null)
                    val now = store.state.first() ?: state
                    val there = w.goal.saved(now.entries, now.shelves)
                    last = saved; lastAt = now(); waiting = null; counted = emptyList(); changed = null; before = text
                    return Reply(text, Reply.Tone.DONE, saved, if (there >= w.goal.amount) "${w.goal.name} is there!" else "${money.format(there)} of ${money.format(w.goal.amount)} for ${w.goal.name}").copy(at = now()).also { reply.value = it }
                }
                is app.hishab.core.Wish.Save -> {
                    val old = state.goals.find { it.name.equals(w.goal.name, true) }
                    store.setGoal(w.goal.copy(name = old?.name ?: w.goal.name, had = old?.had ?: 0), old?.name)
                    val each = w.goal.monthly(w.goal.amount - w.goal.saved(state.entries, state.shelves), state.today)
                    return tell(text, "Okay, ${money.format(w.goal.amount)} for ${w.goal.name}" + (if (each != null) ". That's ${money.format(each)} a month" else "") + (if (each != null && state.plan.comes != null && each > state.plan.rest) ", more than you can spare now. Open Budget to see what works." else ". It's part of what you save now, on your plan."))
                }
                is app.hishab.core.Wish.Free -> {
                    store.set(Settings.TRIALS, app.hishab.core.Trial.write(state.trials.filter { !it.name.equals(w.trial.name, true) } + w.trial))
                    return tell(text, "Okay, ${w.trial.name} is free until ${state.sayDay(w.trial.ends).let { d -> if (d in setOf("Today", "Tomorrow")) d.lowercase() else d }}. I'll remind you the day before.")
                }
            }
        }
        if (waiting == null && Regex("(?:oh,? )?(?:never ?mind|forget it|leave it|it's nothing|nothing)[.!]?", RegexOption.IGNORE_CASE).matches(text.trim())) return tell(text, "Okay")
        // "Cancel Netflix, what does that bring me?" only asks.
        val asks = Regex(", ?(?:what|how|is|would|should|can)\\b|\\?\\s*$", RegexOption.IGNORE_CASE).containsMatchIn(text)
        if (waiting == null && asks) advised(state, text)?.let { return it }
        order(state, text)?.let { c ->
            waiting = null
            val did = store.does(c, state)
            back = did.back
            return Reply(text, Reply.Tone.TOLD, line = did.line, go = did.go, tab = did.tab, back = did.back != null).copy(at = now()).also { reply.value = it }
        }
        if (waiting == null && !asks) advised(state, text)?.let { return it }
        SECTION.matchEntire(text.trim().trimEnd('.', '!'))?.let { m ->
            val name = (m.groupValues[1] + m.groupValues[2]).trim()
            val kind = store.addSection(name, app.hishab.core.Ready.signFor(name))
            if (kind != null) return Reply(text, Reply.Tone.TOLD, line = "${kind.label} is there. " + (app.hishab.core.Ready.find(name)?.let { "It knows ${it.words.take(3).joinToString(", ")} and more." } ?: "Put something in it once, and it learns what belongs there."), at = now()).also { reply.value = it }
        }
        val were = moved
        moved = null
        if (were != null && BACK.matches(text.trim().trimEnd('.', '!')) && store.unchange(were)) return Reply(text, Reply.Tone.TOLD, line = "Back to how it was").copy(at = now()).also { reply.value = it }
        if (waiting == null) withContext(Thinking.on) { app.hishab.core.Many.read(text, state.book, state.entries) { state.parser.onlyPlace(it) != null } }?.let { wish ->
            val to = wish.to
            val line = when {
                to == null -> "There is no section called ${wish.named} yet. Say “add a section called ${wish.named}” first."
                wish.entries.isEmpty() -> "All of it is in ${to.label} already"
                else -> {
                    store.replace(wish.entries, wish.entries.map { it.copy(category = to) })
                    moved = wish.entries
                    forget()
                    "${if (wish.entries.size == 1) "One entry is" else "${wish.entries.size} entries are"} in ${to.label} now. Say “undo” and it goes back."
                }
            }
            return Reply(text, Reply.Tone.TOLD, line = line).copy(at = now()).also { reply.value = it }
        }
        // Never on the thread that draws: the screen would stand still while it thinks.
        val (answer, heard) = withContext(Thinking.on) {
            val answer = if (waiting == null && !MessageReader.looksLikeOne(text)) state.answer(text) else null
            answer to if (answer != null) null else message(state, text) ?: understand(state, text, spoken)
        }
        // A question is never written down as if it had happened, even when there is no answer to it.
        if (waiting == null && answer == null && (heard is Talk.Heard.Save || heard is Talk.Heard.Day || heard is Talk.Heard.Asks) && state.wise.onlyAsks(text)) return Reply(text, Reply.Tone.LOST, line = "That's a question I can't answer yet. Try it in other words.").copy(at = now()).also { reply.value = it }
        val next = if (heard == null) Reply(text, Reply.Tone.TOLD, line = answer.orEmpty()) else act(state, text, heard)
        return next.copy(at = now()).also { reply.value = it }
    }

    private suspend fun act(state: HomeState, text: String, heard: Talk.Heard): Reply {
        val book = state.book
        val were = last
        fun done(entries: List<Entry>, line: String?, ask: Talk.Waiting?) = Reply(text, Reply.Tone.DONE, entries, line, ask).also { last = entries; lastAt = now(); waiting = ask; counted = emptyList(); changed = null; before = "" }
        return when (heard) {
            is Talk.Heard.Save -> {
                val r = heard.result
                val whos = if (heard.ask == null && r.missing == null) look(state, r.entries) else emptyList()
                val saved = store.add(passedOn(state, r.entries, whos), r.daysAgo, r.every, r.time)
                saved.singleOrNull()?.let { remember(it.id, heard.said ?: text) }
                done(saved, (if (heard.ask == null) aside(saved) else null) ?: r.why, heard.ask?.about(r.entries.zip(saved))).copy(missing = r.missing, whos = whos, twin = saved.singleOrNull()?.takeIf { heard.ask == null && r.missing == null && r.daysAgo == 0 && whos.isEmpty() }?.let { store.toldBefore(it) }).also { before = heard.said ?: text; recent = (recent + were).takeLast(10) }
            }
            is Talk.Heard.Change -> {
                val was = last
                val kept = last.filter { e -> heard.old.none { it.id == e.id } }
                val saved = store.replace(heard.old, heard.new, heard.daysAgo)
                val from = heard.old.singleOrNull(); val to = saved.singleOrNull()
                if (from != null && to != null) { learnFrom(from, to); said[from.id]?.let { remember(to.id, it) } }
                recent = recent.filter { e -> heard.old.none { it.id == e.id } }
                done(kept + saved, if (heard.ask != null) null else "Changed", heard.ask?.about(heard.new.zip(saved))).also { changed = heard.old to was; before = heard.said ?: Talk.retold(last, book) }
            }
            is Talk.Heard.Day -> {
                val told = heard.told
                val whos = if (told.ask == null && told.lost.isEmpty()) look(state, told.items.map { it.entry }) else emptyList()
                val saved = store.addDays(passedOn(state, told.items.map { it.entry }, whos).mapIndexed { i, e -> app.hishab.core.Telling.Item(e, told.items[minOf(i, told.items.lastIndex)].daysAgo) })
                told.counts.forEach { (account, minor) -> store.count(account, minor) }
                val lost = told.lost.takeIf { it.isNotEmpty() }?.joinToString(" and ") { "“$it”" }?.let { "I didn't get $it. Say that part again." }
                val counted = told.counts.takeIf { it.isNotEmpty() }?.joinToString(". ") { (account, minor) -> "${book.name(account)} is ${book.money.format(minor)} now" }
                done(saved, lost ?: counted ?: if (saved.size in 2..3 && saved[0].kind == Kind.BORROW) aside(saved) else null, told.ask?.about(told.items.map { it.entry }.zip(saved))).copy(whos = whos)
            }
            is Talk.Heard.Count -> {
                heard.places.forEach { (account, minor) -> store.count(account, minor) }
                counted = heard.places
                last = emptyList()
                lastAt = now()
                waiting = null
                Reply(text, Reply.Tone.TOLD, line = heard.places.joinToString(". ") { (account, minor) -> "${book.name(account)} is ${book.money.format(minor)} now" })
            }
            is Talk.Heard.Asks -> {
                waiting = heard.ask
                // A question about something that is already saved keeps showing it.
                val about = (heard.ask as? Talk.Waiting.Share)?.let { last }.orEmpty()
                Reply(text, if (about.isEmpty()) Reply.Tone.ASKED else Reply.Tone.DONE, about, ask = heard.ask)
            }
            is Talk.Heard.Rule -> {
                store.always(heard.key, heard.account)
                Reply(text, Reply.Tone.TOLD, line = "Okay, ${heard.label} always comes from ${book.name(heard.account)} now", ask = waiting)
            }
            // The open question stays open, so the same buttons still work.
            is Talk.Heard.Lost -> Reply(text, Reply.Tone.LOST, line = heard.message, ask = waiting)
            Talk.Heard.Undo, Talk.Heard.Back -> {
                val before = changed.takeIf { heard == Talk.Heard.Back }
                if (before != null && store.unchange(before.first)) return done(before.second, "Back to how it was", null)
                val gone = last
                store.undo(gone.map { it.id })
                forget()
                Reply(text, Reply.Tone.TOLD, line = "Taken back" + (gone.firstOrNull()?.let { ": ${it.title(book)}" } ?: ""))
            }
            Talk.Heard.Dropped -> {
                val was = waiting
                waiting = null
                if (was is Talk.Waiting.Place || was is Talk.Waiting.Share || was is Talk.Waiting.When) Reply(text, Reply.Tone.DONE, last, "Left it in ${book.name(last.lastOrNull()?.account)}")
                else Reply(text, Reply.Tone.TOLD, line = "Okay, nothing written down")
            }
        }
    }

    private suspend fun aside(saved: List<Entry>): String? {
        val now = store.state.first() ?: return null
        val monday = now.today.minusDays(now.today.dayOfWeek.value - 1L).atStartOfDay(now.zone).toInstant().toEpochMilli()
        // From one to another: who is owed what now.
        if (saved.size in 2..3 && saved[0].kind == Kind.BORROW && saved.drop(1).all { it.person != null && it.person.equals(saved[1].person, true) }) {
            val (john, jack) = saved[0].person to saved[1].person; val f = now.book.money::format
            val given = saved.find { it.kind == Kind.EXPENSE }
            return if (given == null) "You owe $john ${f(saved[0].amount)} more and $jack ${f(saved[0].amount)} less. Your total stays the same."
            else "You ${if (saved.size == 2) "didn't owe $jack anything" else "owed $jack only ${f(saved[1].amount)}"}, so ${f(given.amount)} counts as given. Your total goes down when you pay $john back."
        }
        // Borrowed for something: where it is counted, and when it is really gone.
        Reply("", Reply.Tone.DONE, saved).borrowedFor()?.let { (loan, spent) -> return "Counts as ${now.book.now(spent.category)?.label ?: "spent"} now. Your total goes down when you pay ${loan.person} back." }
        // What it was for, and what it comes to with everything before.
        saved.singleOrNull()?.takeIf { it.kind == Kind.LEND && it.note.isNotBlank() && it.person != null }?.let { e ->
            val all = now.summary.owed.find { it.first.equals(e.person, true) }?.second ?: e.amount
            return "For ${e.note.lowercase()}." + if (all > e.amount && !now.settings.hidden) " ${e.person} owes you ${now.book.money.format(all)} in all." else ""
        }
        // Someone who set a limit wants to know this first.
        saved.singleOrNull()?.takeIf { it.kind == Kind.EXPENSE }?.category?.let { kind ->
            now.settings.limit(kind)?.let { most -> return Habits.limit(kind, most, now.months.lastOrNull()?.kinds?.find { it.first == kind }?.second ?: 0, now.book.money) }
        }
        // And someone with a plan, what today still has.
        saved.singleOrNull()?.takeIf { it.kind == Kind.EXPENSE && now.settings.choice != null && now.day(it) == now.today && it.category?.base != app.hishab.core.Category.BILLS }?.let {
            val left = now.plan.left; return if (left >= 0) "${now.book.money.format(left)} left for today" else "${now.book.money.format(-left)} more than today had. From tomorrow it's ${now.book.money.format(now.plan.next)} a day"
        }
        return saved.singleOrNull()?.let { Habits.aside(it, now.entries, now.summary.owed, now.summary.owes, now.book.money, monday) }
    }

    /** The same question, about the entries as they were saved. */
    private fun Talk.Waiting.about(pairs: List<Pair<Entry, Entry>>): Talk.Waiting {
        val left = pairs.toMutableList()
        fun saved(e: Entry): Entry = left.indexOfFirst { it.first == e }.takeIf { it >= 0 }?.let { left.removeAt(it).second } ?: e
        return when (this) {
            is Talk.Waiting.Place -> copy(entries = entries.map(::saved))
            is Talk.Waiting.Share -> copy(entry = saved(entry))
            is Talk.Waiting.When -> copy(entry = saved(entry))
            else -> this
        }
    }

    /** Written down in another way, by a button or the number pad. It shows the same receipt. */
    suspend fun show(entries: List<Entry>, line: String? = null, byHand: Boolean = false) = one.withLock {
        last = entries
        lastAt = now()
        waiting = null
        counted = emptyList()
        reply.value = Reply("", Reply.Tone.DONE, entries, line, byHand = byHand, at = now())
    }

    /** Something on the receipt was changed by hand. */
    suspend fun fixed(new: Entry) = one.withLock {
        fun List<Entry>.with() = map { if (it.id == new.id) new else it }
        last = last.with()
        waiting = when (val w = waiting) {
            // Picking the account by hand answers the question.
            is Talk.Waiting.Place -> if (w.entries.any { it.id == new.id }) null else w
            is Talk.Waiting.Share -> if (w.entry.id == new.id) null else w
            else -> w
        }
        reply.value = reply.value?.takeIf { r -> r.entries.any { it.id == new.id } }?.let { it.copy(entries = it.entries.with(), ask = waiting, line = null) } ?: reply.value
    }

    suspend fun undo() = one.withLock {
        back?.let { how -> back = null; how(); reply.value = null; return@withLock }
        store.undo()
        forget()
        reply.value = null
    }

    /** An entry was deleted somewhere else. */
    suspend fun gone(id: Long) = one.withLock {
        if (last.any { it.id == id }) forget()
        if (reply.value?.entries.orEmpty().any { it.id == id }) reply.value = null
    }

    private fun forget() {
        last = emptyList()
        changed = null
        before = ""
        recent = emptyList()
        waiting = null
        counted = emptyList()
    }

    /** Puts the reply away. A question that nobody answered goes with it; what was saved stays. */
    fun close() {
        waiting = null
        reply.value = null
    }

    private companion object {
        val ONCE = Regex("(?:yes,? ?)?(?:(?:it's |it is )?the same(?: one| payment)?|same|count(?: it| that)? once|once)?")
        val TWO = Regex("(?:no,? ?)?(?:(?:it's |it is |they're )?(?:two|2|different|another one)(?: payments?| ones)?|not the same)?")
        val NOT_SPENT = Regex("(?:i )?(?:haven'?t|have not|didn'?t|did not|not) (?:spent|spend|used|use|paid|pay)(?: (?:it|that|anything))?(?: yet)?", RegexOption.IGNORE_CASE)
        const val REMEMBERED = 30L * 60 * 1000
    }
}

/** What an entry is called in a list. */
fun Entry.title(book: app.hishab.core.Book): String {
    val named = note.replaceFirstChar { it.uppercase() }
    return when (kind) {
        Kind.EXPENSE -> named.ifEmpty { if (person != null) "Gave $person" else category?.label ?: "Something" }
        Kind.INCOME -> named.ifEmpty { "Money in" }
        Kind.TRANSFER -> "${book.name(account)} to ${book.name(toAccount)}"
        Kind.LEND -> if (person == app.hishab.core.Parser.FRIENDS) "Friends owe you" else "Lent to $person"
        Kind.REPAY -> "$person paid you back"
        Kind.BORROW -> "Borrowed from $person"
        Kind.PAY_BACK -> "Paid $person back"
        Kind.OLD_DEBT -> "You owe $person"
        Kind.OLD_LOAN -> "$person owes you"
        Kind.GIVE_UP -> "$person won't pay back"
        Kind.HELD_MOVE -> "${book.name(account)} to ${book.name(toAccount)}"
        Kind.HELD_IN -> if (toAccount != null) "${book.name(toAccount)} to ${book.name(account)}" else "Came in"
        Kind.HELD_OUT -> if (toAccount != null) "${book.name(account)} to ${book.name(toAccount)}" else if (person != null) "Paid $person" else "Paid out"
        Kind.CORRECTION -> note
        Kind.OPENING -> note.ifEmpty { "Started with" }
    }
}

/** Where sentences are understood. Tests do it on the spot. */
internal object Thinking { var on: CoroutineDispatcher = Dispatchers.Default }

/** "Took 500 from John for car repair": the loan and what it went to. */
internal fun Reply.borrowedFor(): Pair<Entry, Entry>? = entries.takeIf { it.size == 2 }?.let { (a, b) -> (a to b).takeIf { a.kind == Kind.BORROW && b.kind == Kind.EXPENSE && a.amount == b.amount && a.note.isNotBlank() && a.note == b.note } }
