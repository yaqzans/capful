package app.hishab

import app.hishab.core.AccountType
import app.hishab.core.Category
import app.hishab.core.Command
import app.hishab.core.Commands
import app.hishab.core.Currencies
import app.hishab.core.Goal
import app.hishab.core.Kind
import app.hishab.core.Trial
import java.util.Locale
import kotlinx.coroutines.flow.first

/** What came of a [Command]: what to say, where to go, and how to take it back. */
internal class Did(val line: String, val go: Over? = null, val tab: Tab? = null, val back: (suspend () -> Unit)? = null)

internal fun commands(state: HomeState) = Commands(
    state.book, state.bills, (state.people + (state.summary.owed + state.summary.owes).map { it.first } + state.entries.mapNotNull { it.person } + state.settings.added).distinctBy { it.lowercase() },
    state.goals.map { it.name }, state.trials.map { it.name }, state.today, Theme.entries.map { it.label },
)

/** Does what was typed, and remembers how to undo it. */
internal suspend fun Store.does(c: Command, state: HomeState): Did {
    val money = state.book.money
    fun f(minor: Long) = money.format(minor)
    /** Sets something, and puts back what it was. */
    suspend fun put(line: String, vararg to: Pair<String, String?>): Did {
        val were = to.map { it.first to setting(it.first) }
        to.forEach { (k, v) -> if (v == null) unset(k) else set(k, v) }
        return Did(line, back = { were.forEach { (k, v) -> if (v == null) unset(k) else set(k, v) } })
    }
    fun opens(what: Over, name: String) = Did(name, go = what)
    return when (c) {
        is Command.Open -> when (c.page) {
            Command.Page.SETTINGS -> opens(Over.Settings, "Settings"); Command.Page.BUDGET -> opens(Over.Budget, "Your budget"); Command.Page.BILLS -> opens(Over.Bills, "Monthly bills"); Command.Page.SECTIONS -> opens(Over.Sections, "Sections")
            Command.Page.BACKUP -> opens(Over.Backup, "Backup"); Command.Page.LOCK -> opens(Over.Lock, "Lock Capful"); Command.Page.PAYDAY -> opens(Over.Payday, "Your payday"); Command.Page.HOME_SCREEN -> opens(Over.Arrange, "Your home screen"); Command.Page.CURRENCY -> opens(Over.Currency, "Currency"); Command.Page.GUIDE -> opens(Over.Guide, "How it works")
            Command.Page.TOUR -> opens(Over.Tour, "The tour"); Command.Page.HISTORY -> opens(Over.History, "Everything you wrote down"); Command.Page.WEEK -> opens(Over.Week, "Your week"); Command.Page.MOVE -> opens(Over.Move(), "Move money")
            Command.Page.NUMBER_PAD -> opens(Over.New(), "The number pad"); Command.Page.RULES -> opens(Over.Rules, "What you pay with"); Command.Page.NEW_PLACE -> opens(Over.NewPlace, "A new place"); Command.Page.NEW_POT -> opens(Over.NewPot, "Money for others")
            Command.Page.MONEY -> Did("Your money", tab = Tab.MONEY); Command.Page.INSIGHTS -> Did("Insights", tab = Tab.INSIGHTS); Command.Page.HOME -> Did("Home", tab = Tab.HOME)
            Command.Page.PLACE -> state.book.accounts.find { it.name == c.about }?.let { opens(Over.Place(it.id), it.name) } ?: Did("I can't find that")
            Command.Page.POT -> state.book.pots.find { it.name == c.about }?.let { opens(Over.Pot(it.id), it.name) } ?: Did("I can't find that")
            Command.Page.PERSON -> opens(Over.Person(c.about.orEmpty()), c.about.orEmpty()); Command.Page.GOAL -> opens(Over.SaveFor(c.about), c.about.orEmpty()); Command.Page.SECTION -> opens(Over.Found(kind = c.about), c.about.orEmpty())
        }
        is Command.Find -> opens(Over.Found(text = c.text), "Looking for “${c.text}”")
        is Command.Look -> if (c.dark == null) put("Light by day, dark in the evening", Store.LOOK to Look.AUTO.name) else put(if (c.dark == true) "Dark it is" else "Light it is", Store.LOOK to (if (c.dark == true) Look.DARK else Look.LIGHT).name)
        is Command.Palette -> {
            val all = Theme.entries.filter { it.label.equals(c.name, true) }
            // A look that is there for the day and for the evening goes on for both.
            val shown = all.find { it.night } to all.find { !it.night }
            val to = listOfNotNull(shown.second?.let { Settings.DAY to it.name }, shown.first?.let { Settings.EVENING to it.name }) + if (all.size == 1 && state.settings.look != Look.AUTO) listOf(Store.LOOK to (if (all[0].night) Look.DARK else Look.LIGHT).name) else emptyList()
            put("${all[0].label}, nice" + if (all.size == 1 && state.settings.look == Look.AUTO) (if (all[0].night) ". You'll see it in the evening." else ". You'll see it by day.") else "", *to.toTypedArray())
        }
        is Command.Size -> put("How is this?", Settings.SIZE to c.name)
        is Command.Turn -> when (c.what) {
            Command.Switch.SOUND -> put(if (c.on) "Sounds are on" else "Quiet now", Settings.SOUND to if (c.on) "yes" else "no")
            Command.Switch.HIDDEN -> put(if (c.on) "Your money is hidden" else "There it is again", Settings.HIDDEN to if (c.on) "yes" else "no")
            Command.Switch.WEEKLY -> put(if (c.on) "The weekly report comes ${state.settings.reportDay.let { it.name.lowercase().replaceFirstChar(Char::uppercase) }}" else "No weekly report any more", Settings.WEEKLY to if (c.on) "yes" else "no")
            // Android has to be asked first, and that only works on the page itself.
            Command.Switch.MESSAGES -> if (c.on) opens(Over.Settings, "Turn on “Read payment messages” here") else put("It doesn't read messages any more", Settings.MESSAGES to "no")
        }
        is Command.WeekStart -> put("Your week starts on ${c.day.name.lowercase().replaceFirstChar(Char::uppercase)}", Settings.WEEK_START to c.day.name)
        is Command.ReportDay -> put("Your report comes on ${c.day.name.lowercase().replaceFirstChar(Char::uppercase)}", Settings.REPORT_DAY to c.day.name, Settings.WEEKLY to "yes")
        is Command.Currency -> { val was = money.code; setCurrency(c.code); Did("Counting in ${Currencies.name(c.code, Locale.ENGLISH)} now. The numbers stay the same.", back = { setCurrency(was) }) }
        Command.BackUp -> if (state.settings.driveAccount == null && state.settings.backupTo == null) opens(Over.Backup, "Pick where it goes, once") else Did("Backing up", go = Over.Backup)
        is Command.AddPlace -> {
            if ((state.book.accounts + state.book.pots).any { it.name.equals(c.name, true) }) return Did("You already have ${c.name}")
            val id = addAccount(c.name, c.type, c.amount)
            Did("${c.name} is there" + if (c.amount > 0) ", with ${f(c.amount)}" else ". Say “I have 200 in ${c.name}” to set what is in it", back = { fresh().book.accounts.find { it.id == id }?.let { removeAccount(it, null) } })
        }
        is Command.RenamePlace -> { rename(c.place, c.name); Did("${c.place.name} is called ${c.name} now", back = { rename(c.place.copy(name = c.name), c.place.name) }) }
        is Command.AddPot -> { val id = addPot(c.name, c.amount); Did("${c.name} is there, apart from your own money", back = { removePot(id) }) }
        is Command.AddBill -> {
            val from = state.book.accounts.firstOrNull { it.type == AccountType.BANK }?.id ?: state.book.usual
            setBill(app.hishab.core.Bill(c.name, c.amount, from, state.parser.guess(c.name) ?: state.book.now(Category.BILLS) ?: Category.OTHER, c.every, c.next))
            Did("${c.name}, ${f(c.amount)} a ${c.every.label}, next on ${state.sayDay(c.next)}. It writes itself down.", back = { fresh().bills.filter { it.name == c.name && it.amount == c.amount }.maxByOrNull { it.id }?.let { deleteBill(it.id) } })
        }
        is Command.ChangeBill -> { setBill(c.bill.copy(amount = c.amount)); Did("${c.bill.name} is ${f(c.amount)} now, it was ${f(c.bill.amount)}", back = { setBill(c.bill) }) }
        is Command.SkipBill -> { setBill(c.bill.paid()); Did("Skipped. ${c.bill.name} is next on ${state.sayDay(c.bill.following)}", back = { setBill(c.bill) }) }
        is Command.RemoveBill -> { deleteBill(c.bill.id); Did("${c.bill.name} is off the list. That's ${f(c.bill.perMonth * 12)} a year.", back = { setBill(c.bill) }) }
        is Command.Limit -> put(if (c.amount == null) "No limit for ${c.kind.label.lowercase()} any more" else "${c.kind.label}: at most ${f(c.amount ?: 0)} a month. ${f(state.months.lastOrNull()?.kinds?.find { it.first == c.kind }?.second ?: 0)} is gone this month.", Settings.limitKey(c.kind) to c.amount?.toString())
        Command.StopBudget -> put("No budget any more. What you save for is still there.", Settings.KEEP to null, Settings.SPEND to null)
        is Command.Choose -> { val p = state.plan.having(app.hishab.core.Plan.Choice(c.save, c.spend)); put(chose(state, p), Settings.KEEP to c.save?.toString(), Settings.SPEND to c.spend?.toString()) }
        is Command.Income -> put("${f(c.amount)} a month comes in. The budget goes by that.", Settings.INCOME to c.amount.toString())
        is Command.PaidOn -> put(if (c.day == app.hishab.core.Payday.Never) "Okay, it varies. What you have is shared over thirty days." else "You get paid ${c.day.label}. Next on ${state.sayDay(c.day.next(state.today)!!)}.", Settings.PAID to c.day.write())
        is Command.RenameSection -> { changeSection(c.kind, c.name, c.kind.sign ?: "tag", state.book.sections.find { it.kind == c.kind }?.words.orEmpty()); Did("${c.kind.label} is called ${c.name} now", back = { fresh().book.kindNamed(c.name)?.let { changeSection(it, c.kind.label, c.kind.sign ?: "tag", state.book.sections.find { s -> s.kind == c.kind }?.words.orEmpty()) } }) }
        is Command.RemoveSection -> {
            val had = state.entries.filter { it.category == c.kind }; val words = state.book.sections.find { it.kind == c.kind }?.words.orEmpty()
            removeSection(c.kind, null)
            Did("${c.kind.label} is gone." + if (had.isEmpty()) "" else " What was in it went where it fits best.", back = { addSection(c.kind.label, c.kind.sign ?: "tag", words)?.let { moveInto(it, had) } })
        }
        is Command.RemoveGoal -> { val g = state.goals.first { it.name == c.name }; setGoal(null, c.name); Did("Not saving for ${c.name} any more. The money stays in your savings.", back = { set(Settings.GOALS, Goal.write(fresh().goals + g)) }) }
        is Command.RemoveTrial -> put("${c.name} is off the list", Settings.TRIALS to Trial.write(state.trials.filter { it.name != c.name }))
        is Command.RenamePerson -> if (renamePerson(c.person, c.name)) Did("${c.person} is called ${c.name} now", back = { renamePerson(c.name, c.person) }) else Did("You already have somebody called ${c.name}")
        is Command.Due -> put("I'll remind you about ${c.person} on ${state.sayDay(c.day).let { if (it == "Today" || it == "Tomorrow") it.lowercase() else it }}", Settings.dueKey(c.person) to c.day.toEpochDay().toString())
        is Command.Forgive -> {
            val sum = state.summary.owed.find { it.first.equals(c.person, true) }?.second ?: return Did("${c.person} doesn't owe you anything")
            val before = state.entries.map { it.id }.toSet(); giveUp(c.person)
            Did("${c.person} doesn't owe you the ${f(sum)} any more", back = { delete(fresh().entries.filter { it.id !in before && it.kind == Kind.GIVE_UP }) })
        }
        is Command.AddPerson -> if (state.people.any { it.equals(c.name, true) }) Did("${c.name} is there already", go = Over.Person(c.name)) else put("${c.name} is there", Settings.PEOPLE to (state.settings.added + c.name).joinToString("\n")).let { Did(it.line, back = it.back) }
    }
}

private suspend fun Store.fresh(): HomeState = state.first { it != null }!!
