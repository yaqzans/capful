package app.hishab.core

import java.time.DayOfWeek
import java.time.LocalDate

/** Everything the app can do besides writing something down, as people say it. What is done with it is up to the app. */
sealed interface Command {
    data class Open(val page: Page, val about: String? = null) : Command
    data class Look(val dark: Boolean?) : Command
    data class Palette(val name: String) : Command
    data class Size(val name: String) : Command
    data class Turn(val what: Switch, val on: Boolean) : Command
    data class WeekStart(val day: DayOfWeek) : Command
    data class ReportDay(val day: DayOfWeek) : Command
    data class Currency(val code: String) : Command
    data object BackUp : Command
    data class AddPlace(val name: String, val type: AccountType, val amount: Long) : Command
    data class RenamePlace(val place: Account, val name: String) : Command
    data class AddPot(val name: String, val amount: Long) : Command
    data class AddBill(val name: String, val amount: Long, val every: Every, val next: LocalDate) : Command
    data class ChangeBill(val bill: Bill, val amount: Long) : Command
    data class SkipBill(val bill: Bill) : Command
    data class RemoveBill(val bill: Bill) : Command
    data class Limit(val kind: Category, val amount: Long?) : Command
    data object StopBudget : Command
    /** The most to spend each month, what to save each month, or both. */
    data class Choose(val save: Long?, val spend: Long?) : Command
    data class Income(val amount: Long) : Command
    data class PaidOn(val day: Payday) : Command
    data class RenamePerson(val person: String, val name: String) : Command
    data class RenameSection(val kind: Category, val name: String) : Command
    data class RemoveSection(val kind: Category) : Command
    data class RemoveGoal(val name: String) : Command
    data class RemoveTrial(val name: String) : Command
    data class Due(val person: String, val day: LocalDate) : Command
    data class Forgive(val person: String) : Command
    data class AddPerson(val name: String) : Command
    data class Find(val text: String) : Command

    enum class Page { SETTINGS, BUDGET, BILLS, SECTIONS, BACKUP, HOME_SCREEN, CURRENCY, GUIDE, TOUR, HISTORY, WEEK, MONEY, INSIGHTS, HOME, MOVE, NUMBER_PAD, PLACE, PERSON, POT, GOAL, RULES, NEW_PLACE, NEW_POT, SECTION, LOCK, PAYDAY }
    enum class Switch { SOUND, HIDDEN, WEEKLY, MESSAGES }
}

/** Reads [Command]s. [looks] are the names of the palettes the app has. */
class Commands(private val book: Book, private val bills: List<Bill>, private val people: List<String>, private val goals: List<String>, private val trials: List<String>, private val today: LocalDate, private val looks: List<String> = emptyList()) {
    private val money = book.money

    fun read(said: String): Command? {
        if (said.length > 90) return null
        val t = mended(said.trim().trimEnd('.', '!').replace('’', '\'').replace(Regex("\\s+"), " ")).let { POLITE.replace(it, "") }.trim()
        if (t.isEmpty() || t.endsWith("?") && !t.startsWith("where", true)) return null
        for ((r, make) in all) r.matchEntire(t)?.let { m -> make(m.groupValues.map { it.trim() })?.let { return it } }
        return null
    }

    // ---- small slips of the finger, only towards words that mean something here ----
    private fun mended(s: String) = Regex("\\p{L}{5,}").replace(s) { m -> val w = m.value.lowercase(); if (w in VOCABULARY || w + "s" in VOCABULARY || w.removeSuffix("s") in VOCABULARY) m.value else VOCABULARY.filter { kotlin.math.abs(it.length - w.length) <= 1 && it[0] == w[0] }.singleOrNull { Typos.slips(w, it) == 1 } ?: m.value }

    /** "5k" is 5,000 here too. */
    private fun sum(s: String): Long? {
        val n = s.trimEnd('.', ',').replace(Regex("\\p{Sc}"), "")
        return money.parse(if (n.endsWith("k", true)) n.dropLast(1).replace(",", "").toBigDecimalOrNull()?.multiply(1000.toBigDecimal())?.stripTrailingZeros()?.toPlainString() ?: return null else n)?.takeIf { it > 0 }
    }
    private fun day(s: String) = DayOfWeek.entries.find { it.name.lowercase().startsWith(s.lowercase().take(3)) && s.length >= 3 }
    private fun bill(s: String) = clean(s).let { n -> bills.find { it.name.equals(n, true) } ?: bills.filter { it.name.contains(n, true) || n.contains(it.name, true) }.singleOrNull() }
    private fun place(s: String) = clean(s).let { n -> book.accounts.find { it.name.equals(n, true) } }
    private fun person(s: String) = Repaid.known(clean(s), people)
    private fun clean(s: String) = s.replace(Regex("^(?:the|my|our|a|an) ", RegexOption.IGNORE_CASE), "").trim()
    private fun title(s: String) = clean(s).replaceFirstChar(Char::uppercase).take(24)
    private fun type(s: String): AccountType = when {
        Regex("credit", I).containsMatchIn(s) -> AccountType.CREDIT; Regex("sav", I).containsMatchIn(s) -> AccountType.SAVINGS; Regex("wallet|app|paypal|pay\\b", I).containsMatchIn(s) -> AccountType.WALLET
        Regex("gold|stock|crypto|shares|silver", I).containsMatchIn(s) -> AccountType.THING; Regex("cash|purse|drawer|jar|pocket|envelope", I).containsMatchIn(s) -> AccountType.CASH; Regex("bank|account|card", I).containsMatchIn(s) -> AccountType.BANK
        else -> Parser.placeNamed(s)?.type ?: AccountType.WALLET
    }

    private val all: List<Pair<Regex, (List<String>) -> Command?>> = buildList {
        fun on(pattern: String, make: (List<String>) -> Command?) { add(Regex(pattern, I) to make) }
        // ---- bills
        on("$ADD (?:monthly |recurring |new )?(?:bill|subscription)(?: for| called)? (.+?) (?:for |of |at )?$N(?: (?:a|per|every|each) (week|month|year)| (weekly|monthly|yearly))?(?: (?:on|starting|due|from)(?: the)? (.+))?") { g -> bills(g[1], g[2], g[3] + g[4], g[5]) }
        on("(.+?) (?:is|costs|comes to|goes for) $N (?:a|per|every|each) (week|month|year)(?: (?:on|due on|due)(?: the)? (.+))?") { g -> if (goals.any { it.equals(clean(g[1]), true) } || Regex("\\b(?:i|we|salary|pay|budget|income)\\b", I).containsMatchIn(g[1])) null else bill(g[1])?.let { b -> sum(g[2])?.let { Command.ChangeBill(b, it) } } ?: bills(g[1], g[2], g[3], g[4]) }
        on("(?:change|set|update|raise|lower|make) (?:the |my )?(.+?)(?: bill| subscription)? (?:to|at) $N(?: (?:a|per) month)?") { g -> val s = sum(g[2]); bill(g[1])?.let { b -> s?.let { Command.ChangeBill(b, it) } } ?: book.kindNamed(clean(g[1]).removeSuffix(" budget").removeSuffix(" limit"))?.let { k -> s?.let { Command.Limit(k, it) } } }
        on("(?:skip|don't pay|not paying|pause)(?: the| my)? (.+?)(?: bill| subscription)?(?: this| next)?(?: time| month| once)?") { g -> bill(g[1])?.let(Command::SkipBill) }
        on("(?:$DROP|unsubscribe from|unsubscribed from|i cancelled|i canceled|i stopped|stopped)(?: the| my)? (.+?)(?: bill| subscription| trial| free trial| goal| membership)?") { g -> val n = clean(g[1]); trials.find { it.equals(n, true) }?.let(Command::RemoveTrial) ?: bill(n)?.let(Command::RemoveBill) ?: goals.find { it.equals(n, true) }?.let(Command::RemoveGoal) }
        // ---- limits and the budget
        on("(?:keep|limit|cap|hold)(?: my| the)? (.+?)(?: spending| budget| costs)? (?:to|at|under|below|within) $N(?: (?:a|per|each|every) month)?") { g -> val s = sum(g[2]); book.kindNamed(clean(g[1]))?.let { k -> s?.let { Command.Limit(k, it) } } }
        on("(?:set |make |give me )?(?:a |the |my )?(?:(?:budget|limit) (?:of )?$N (?:for|on) (.+?)|(.+?) (?:budget|limit)(?: is| to| of| at)? $N)(?: (?:a|per|each|every) month)?") { g -> val s = sum(g[1] + g[4]); book.kindNamed(clean(g[2] + g[3]))?.let { k -> s?.let { Command.Limit(k, it) } } }
        on("(?:spend |spending )?(?:no more than|at most|max|maximum|only|not more than) $N (?:on|for) (.+?)(?: (?:a|per|each|every|this) month)?") { g -> val s = sum(g[1]); book.kindNamed(clean(g[2]))?.let { k -> s?.let { Command.Limit(k, it) } } }
        on("(?:$DROP|no|lift)(?: the| my)? (?:limit|cap|budget) (?:for|on|of) (.+)|(?:$DROP)(?: the| my)? (.+?) (?:limit|cap|budget)") { g -> book.kindNamed(clean(g[1] + g[2]))?.let { Command.Limit(it, null) } }
        val most = "(?:no more than |not more than |at most |max |maximum |only |just |about |like |up to )?"; val each = "(?: (?:a|per|each|every|this|in a|for the|for this) month)?"
        val want = "(?:i (?:want to|wanna|would like to|need to|can|will|plan to|should) |i'd like to |i'll |let me |help me )?"
        on("${want}spend(?:ing)? $most$N$each(?:,? and| but|,)?(?: still| just| only| also)?(?: to)? (?:save|saving|keep|put aside) $most$N$each") { g -> val a = sum(g[1]); val b = sum(g[2]); if (a != null && b != null) Command.Choose(b, a) else null }
        on("$want(?:save|keep|put aside) $most$N$each(?:,? and| but|,)?(?: still| just| only| also)?(?: to)? spend $most$N$each") { g -> val a = sum(g[1]); val b = sum(g[2]); if (a != null && b != null) Command.Choose(a, b) else null }
        on("${want}spend(?:ing)? (?:no more than|not more than|at most|max|maximum|only|just|up to|less than|under) $N$each") { g -> sum(g[1])?.let { Command.Choose(null, it) } }
        on("${want}spend $N (?:a|per|each|every|this) month") { g -> sum(g[1])?.let { Command.Choose(null, it) } }
        on("(?:set |make )?(?:my |the |a )?(?:monthly |month's )?(?:budget|spending limit)(?: for (?:the|this) month)?(?: is| to| of| at)? $N$each") { g -> sum(g[1])?.let { Command.Choose(null, it) } }
        on("(?:stop|end|quit|turn off|$DROP)(?: using)?(?: the| my)? budget(?:ing)?") { Command.StopBudget }
        on("(?:i (?:earn|make|get|bring home)|my (?:income|salary|pay|wage) is|income is|salary is|set (?:my )?(?:income|salary) to) (?:about |around )?$N(?: (?:a|per|each|every) month| monthly)?") { g -> if (Regex("month|income|salary|pay is|wage", I).containsMatchIn(g[0])) sum(g[1])?.let(Command::Income) else null }
        on(".*\\b(?:paid|payday|pay day|pay|salary|paycheck|paycheque|wages?|income)\\b.*") { g -> Payday.said(g[0])?.let(Command::PaidOn) }
        // ---- people
        on("(.+?) (?:will|is going to|is gonna|has to|should|promised to|said (?:he|she|they)(?:'ll| will| would)) (?:pay|return|give)(?: (?:me|it|back|the money|everything))+ (?:by|on|before|in|next|this|at) (.+)|(.+?) pays (?:me )?back (?:by|on|before|in|next) (.+)") { g -> person(g[1] + g[3])?.let { p -> Later.read(g[2] + g[4], today)?.let { Command.Due(p, it) } } }
        on("(?:remind me(?: about| of| that)?|ask) (.+?)(?:'s (?:debt|loan|money))?(?: owes me)? (?:on|by|in|next|at)(?: the)? (.+)") { g -> person(g[1])?.let { p -> Later.read(g[2], today)?.let { Command.Due(p, it) } } }
        on("(?:forgive|write off|let go of|forget)(?: about)? (.+?)(?:'s)?(?: debt| loan| money)?|(.+?) (?:won't|will not|will never|isn't going to|is not going to|can't|is never going to)(?: ever)? (?:pay|return|give)(?: (?:me|it|back|the money))*") { g -> person(g[1] + g[2])?.let(Command::Forgive) }
        on("$ADD (?:person|friend|contact|someone called|somebody called) (.+)") { g -> title(g[1]).takeIf { it.length > 1 && it.none(Char::isDigit) }?.let(Command::AddPerson) }
        // ---- places and money of others
        on("(?:$ADD|i have|i also have|i use) (?:another |new |a |an |my )*(?:place|account|wallet|bank|card|credit card|savings|savings account|bank account|mobile wallet)(?: called| named|:) (.+?)(?: (?:with|has|having|and it has) $N(?: in it)?)?") { g -> if (place(g[1]) != null) null else Command.AddPlace(title(g[1]), type(g[0].substringBefore(" called").substringBefore(" named") + " " + g[1]), if (g[2].isEmpty()) 0 else sum(g[2]) ?: 0) }
        on("$ADD (.+?) (?:as|to) (?:a |an |my )?(?:places?|accounts?|wallet|bank|bank account|savings|credit card|card|wallets)(?: (?:with|has) $N)?") { g -> if (place(g[1]) != null || g[1].any(Char::isDigit)) null else Command.AddPlace(title(g[1]), type("${g[0].substringAfterLast(" as ").substringAfterLast(" to ")} ${g[1]}"), if (g[2].isEmpty()) 0 else sum(g[2]) ?: 0) }
        on("(?:rename|call|change)(?: the name of)? (.+?)(?: section| category| account| wallet)? (?:to|as|into) (.+)|call (.+?) (\\p{L}+)") { g -> val old = g[1] + g[3]; val new = title(g[2] + g[4]); if (new.any(Char::isDigit)) null else place(old)?.let { Command.RenamePlace(it, new) } ?: book.kindNamed(clean(old))?.let { Command.RenameSection(it, new) }
            // "Call Sam to come over" is no name for Sam.
            ?: if (g[3].isEmpty() && Regex("rename|change the name", I).containsMatchIn(g[0])) people.find { it.equals(clean(old), true) }?.let { Command.RenamePerson(it, g[2].trim().replaceFirstChar(Char::uppercase)) } else null }
        on("(?:$ADD|i'm holding|im holding|i am holding|holding) (?:a |some )?(?:pot|money for others|held money|fund|kitty|collection)(?: called| named| for) (.+?)(?: (?:with|has|of) $N)?") { g -> Command.AddPot(title(g[1]), if (g[2].isEmpty()) 0 else sum(g[2]) ?: 0) }
        on("(?:$DROP|close)(?: the| my)? (.+?)(?: section| category| account| place| wallet)?") { g -> val n = clean(g[1]); book.kindNamed(n)?.takeIf { it.base != Category.OTHER && Regex("section|category", I).containsMatchIn(said(g)) || it.own }?.let(Command::RemoveSection) ?: place(n)?.let { Command.Open(Command.Page.PLACE, it.name) } ?: book.pots.find { it.name.equals(n, true) }?.let { Command.Open(Command.Page.POT, it.name) } }
        // ---- how it looks and sounds
        on("(?:go |switch to |turn on |use |make it |set |change to )*(?:the )?(dark|night|light|day|bright|auto|automatic)(?: (?:mode|theme|look))?(?: on)?|(?:turn off|disable) (?:the )?(dark|light)(?: mode)?") { g -> if (g[0].split(" ").size < 2) null else Command.Look(if (g[1].startsWith("auto", true)) null else if (g[2].isNotEmpty()) g[2].equals("light", true) else g[1].lowercase() in setOf("dark", "night")) }
        if (looks.isNotEmpty()) on("(?:use|switch to|change to|change|set|try|go|put on|make it|i want)(?: the| my| a)?(?: look| theme| colou?rs?)?(?: to)? (${looks.distinct().joinToString("|") { Regex.escape(it) }})(?: (?:look|theme|colou?rs?|mode))?") { g -> Command.Palette(looks.first { it.equals(g[1], true) }) }
        on("(?:make |set |use )?(?:the |my )?(?:text|letters|font|size|everything|words|it)(?: size)?(?: to| be)? (bigger|larger|large|big|smaller|small|normal|medium)|(bigger|larger|large|smaller|small|normal) (?:text|letters|font|size|words)(?: please)?") { g -> Command.Size(when ((g[1] + g[2]).lowercase()) { "bigger", "larger", "large", "big" -> "LARGE"; "smaller", "small" -> "SMALL"; else -> "NORMAL" }) }
        on("(?:turn |switch )?(on|off)(?: the| my| all)? (sounds?|clicks?|weekly reports?|reports?|message reading|reading messages|sms reading)|(?:turn|switch) (?:the |my )?(sounds?|clicks?|weekly reports?|reports?|message reading) (on|off)|(mute|unmute)(?: the)?(?: app| sounds?)?|(?:be |stay )?(quiet|silent)") { g ->
            val yes = (g[1] + g[4]).equals("on", true) || g[5].equals("unmute", true)
            val what = (g[2] + g[3]).lowercase(); Command.Turn(if ("report" in what) Command.Switch.WEEKLY else if ("message" in what || "sms" in what) Command.Switch.MESSAGES else Command.Switch.SOUND, yes)
        }
        on("(hide|show|unhide|cover)(?: me)?(?: all)?(?: the| my)? (?:money|balance|balances|amounts?|sums?|numbers?|totals?)(?: again)?|(?:privacy|private) mode( off)?") { g -> Command.Turn(Command.Switch.HIDDEN, if (g[1].isEmpty()) g[2].isEmpty() else g[1].lowercase() in setOf("hide", "cover")) }
        on("(?:my |the )?week (?:starts?|begins?|should start|to start) (?:on|from|at) (\\p{L}+)|(?:start|begin) (?:my |the )?week (?:on|from) (\\p{L}+)|set (?:the )?(?:week start|start of the week) to (\\p{L}+)") { g -> day(g[1] + g[2] + g[3])?.let(Command::WeekStart) }
        on("(?:give me |send me |show me |send |i want )?(?:my |the )?(?:weekly )?report (?:comes? |should come )?(?:on|every) (\\p{L}+?)s?") { g -> day(g[1])?.let(Command::ReportDay) }
        on("(?:change|set|switch|use)(?: the| my)? (?:currency|money)(?: to| as| into)? (.+)|(?:count|use|show(?: it)?|switch to|change to)(?: in| to)? (.+?)(?: as (?:the |my )?currency)?") { g -> Currencies.said(clean(g[1] + g[2]))?.let(Command::Currency) }
        on("(?:back ?up|save)(?: (?:my|the|all|everything|data|now|it|please|money|app))*(?: to (?:google )?drive)?(?: now)?") { g -> if (Regex("back ?up", I).containsMatchIn(said(g)) || Regex("everything|data|drive", I).containsMatchIn(said(g))) Command.BackUp else null }
        // ---- going somewhere
        on("(?:$SHOW)(?: the| my| all| your)* (.+?)(?: page| screen| tab| please)?") { g -> page(g[1]) }
        on("(?:find|search for|search|look for|look up|show me all|show all|list all|list)(?: the| my| all)* (.+)") { g -> clean(g[1]).takeIf { it.length > 1 }?.let { page(it) ?: Command.Find(it) } }
        on("(settings|options|preferences|budget|bills|subscriptions|sections|categories|history|insights|backup|help|tour|report|weekly report|guide|how it works|number pad|move money|transfer)") { g -> page(g[1]) }
        on("(?:un)?lock(?: (?:the |my |this )?(?:app|capful))?(?: with (?:a |my )?(?:password|pin|passcode|fingerprint|finger))?|(?:set|add|change|make|create|use|turn on|turn off|remove)(?: up)?(?: a| my| the)? (?:password|passcode|pin|pin code|lock|app lock|fingerprint(?: lock)?)(?: (?:lock|for (?:the app|capful|this app)))?|(?:password )?protect (?:the app|capful|my money|this app)") { Command.Open(Command.Page.LOCK) }
        on("(?:help|how does (?:this|it) work|what can (?:you|i) do(?: here)?|what can i (?:type|say|ask))") { Command.Open(Command.Page.GUIDE) }
    }

    private fun said(g: List<String>) = g[0]

    private fun bills(name: String, amount: String, every: String, on: String): Command? {
        val n = title(name.replace(Regex(" (?:bill|subscription)$", I), "")); val s = sum(amount) ?: return null
        if (n.length < 2 || n.any(Char::isDigit)) return null
        val e = when { every.startsWith("week", true) -> Every.WEEK; every.startsWith("year", true) -> Every.YEAR; else -> Every.MONTH }
        return Command.AddBill(n, s, e, if (on.isBlank()) today.plusMonths(1).withDayOfMonth(1) else Later.read(on, today) ?: return null)
    }

    private fun page(said: String): Command? {
        val n = clean(said).lowercase().removeSuffix(" page").removeSuffix(" screen")
        PAGES.entries.find { n in it.value }?.let { return Command.Open(it.key) }
        place(n)?.let { return Command.Open(Command.Page.PLACE, it.name) }
        book.pots.find { it.name.equals(n, true) }?.let { return Command.Open(Command.Page.POT, it.name) }
        people.find { it.equals(n.removeSuffix("'s"), true) }?.let { return Command.Open(Command.Page.PERSON, it) }
        goals.find { it.equals(n, true) }?.let { return Command.Open(Command.Page.GOAL, it) }
        book.kindNamed(n)?.let { return Command.Open(Command.Page.SECTION, it.label) }
        return null
    }

    companion object {
        private val I = RegexOption.IGNORE_CASE
        private const val N = "(?:\\p{Sc} ?)?(\\d[\\d.,]*k?)(?: ?(?:dollars?|bucks?|euros?|pounds?|quid|taka|tk|rupees?|caps?))?"
        private const val ADD = "(?:add|make|create|open|set up|new|start|put in)(?: a| an| another| the| my| new)*"
        private const val DROP = "delete|remove|cancel|get rid of|throw out|drop|erase|take out|take off"
        private const val SHOW = "open|show me|show|go to|take me to|see|view|bring up|check|let me see|i want to see|where is|where are|where do i find|where can i find|where can i see|where can i change|change|edit|manage"
        private val POLITE = Regex("^(?:(?:hey|hi|ok|okay|so|and|please|pls|can you|could you|can we|would you|i want to|i'd like to|i would like to|i wanna|let's|lets|just|now)[, ]+)+|(?:,? (?:please|pls|for me|thanks|thank you|now|from now on))+$", I)
        private val PAGES = mapOf(
            Command.Page.SETTINGS to setOf("settings", "setting", "options", "preferences", "configuration", "sound settings", "sounds", "look", "looks", "theme", "themes", "colours", "colors", "size", "text size"),
            Command.Page.BUDGET to setOf("budget", "budgets", "budget plan", "goals", "goal", "savings goals", "saving goals", "what i can spend", "what i'm saving for", "limits", "spending limits"),
            Command.Page.BILLS to setOf("bills", "bill", "monthly bills", "subscriptions", "recurring bills", "recurring payments", "free trials", "trials"), Command.Page.SECTIONS to setOf("sections", "section", "categories", "category", "kinds"),
            Command.Page.BACKUP to setOf("backup", "backups", "back up", "google drive", "drive", "export", "spreadsheet"), Command.Page.HOME_SCREEN to setOf("home screen", "home screen layout", "layout", "what's on the home screen", "widgets", "blocks"),
            Command.Page.PAYDAY to setOf("payday", "pay day", "my payday", "when i get paid", "salary day"),
            Command.Page.LOCK to setOf("lock", "app lock", "password", "passcode", "pin", "fingerprint", "security", "privacy", "privacy settings"),
            Command.Page.CURRENCY to setOf("currency", "currencies", "money symbol"), Command.Page.GUIDE to setOf("help", "guide", "how it works", "how this works", "instructions", "manual", "tips", "features"), Command.Page.TOUR to setOf("tour", "the tour", "tutorial", "introduction", "intro"),
            Command.Page.HISTORY to setOf("history", "everything", "entries", "transactions", "past", "expenses", "spending", "all entries", "log", "records", "list", "latest"), Command.Page.WEEK to setOf("week", "weekly report", "report", "this week", "week report"),
            Command.Page.MONEY to setOf("money", "accounts", "places", "wallets", "balances", "balance", "where my money is", "debts", "loans", "people", "who owes me", "lending"), Command.Page.INSIGHTS to setOf("insights", "insight", "charts", "chart", "statistics", "stats", "wheel", "where it went", "analytics", "graphs"),
            Command.Page.HOME to setOf("home", "home page", "main page", "start", "first page"), Command.Page.MOVE to setOf("move money", "transfer", "transfers", "moving money"), Command.Page.NUMBER_PAD to setOf("number pad", "keypad", "numpad", "calculator", "pad"),
            Command.Page.RULES to setOf("rules", "what i pay with", "payment rules", "default account", "default wallet", "what you pay with"), Command.Page.NEW_PLACE to setOf("new place", "new account", "new wallet"), Command.Page.NEW_POT to setOf("money for others", "held money", "held for others"),
        )
        private val VOCABULARY = (PAGES.values.flatten().flatMap { it.split(" ") } + "currency delete remove cancel rename change section category subscription budget limit account wallet forgive smaller bigger larger automatic report weekly monthly yearly sounds balance settings hide switch search backup".split(" ") + DayOfWeek.entries.map { it.name.lowercase() }).filter { it.length >= 5 }.toSet()
    }
}
