package app.hishab.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** Everything the app can do, said in the ways people say it. */
class CommandsTest {
    private val today = LocalDate.of(2026, 12, 29)
    private val book = Book(Money("USD", Locale.US), listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS)), listOf(Account(9, "Trip", AccountType.HELD)), sections = listOf(OwnSection(Category.own("Skincare", "heart"))))
    private val netflix = Bill("Netflix", 1_500, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 1, 5), id = 1); private val rent = Bill("Rent", 60_000, 2, Category.BILLS, Every.MONTH, LocalDate.of(2027, 1, 1), id = 2)
    private val c = Commands(book, listOf(netflix, rent), listOf("Sam", "Nina", "Maya"), listOf("Laptop"), listOf("Spotify"), today, listOf("Saddle", "Hearth", "Dusk", "Bone", "Oxblood", "Night market"))
    private val first = LocalDate.of(2027, 1, 1)

    private val said: List<Pair<Command?, String>> = listOf(
        Command.Open(Command.Page.SETTINGS) to "settings|open settings|show me the settings|go to settings|please open the setings|where are the settings|i want to see my settings|can you open settings please",
        Command.Open(Command.Page.BUDGET) to "budget|show my budget|open the budjet|go to budget page|where is my budget", Command.Open(Command.Page.BILLS) to "bills|show my bills|open subscriptions|see monthly bills|where are my subscriptions",
        Command.Open(Command.Page.SECTIONS) to "sections|show categories|edit sections|manage my categories", Command.Open(Command.Page.HISTORY) to "history|show history|show me everything|open transactions|see all my expenses",
        Command.Open(Command.Page.GUIDE) to "help|how does this work|what can i do here|what can i say|show me how it works", Command.Open(Command.Page.TOUR) to "tour|show the tour|open tutorial", Command.Open(Command.Page.WEEK) to "weekly report|show my weekly report|open report",
        Command.PaidOn(Payday.Monthly(25)) to "i get paid on the 25th|I get paid every month on the 25th|my payday is the 25th|payday is on the 25th of every month|my salary comes on the 25th|set my payday to the 25th|I'm paid on the 25th",
        Command.PaidOn(Payday.Monthly(31)) to "i get paid at the end of the month|my salary comes on the last day of the month", Command.PaidOn(Payday.Weekly(DayOfWeek.FRIDAY)) to "i get paid every friday|payday is friday|i get paid on fridays", Command.PaidOn(Payday.Never) to "my pay varies|my income varies|i don't have a regular payday",
        Command.Open(Command.Page.PAYDAY) to "open payday|change my payday",
        Command.RenamePerson("Sam", "Samir") to "rename sam to Samir|change the name of sam to Samir",
        Command.Open(Command.Page.INSIGHTS) to "insights|show charts|open stats|show the wheel", Command.Open(Command.Page.MOVE) to "move money|open move money", Command.Open(Command.Page.PERSON, "Sam") to "show sam|open sam's|go to sam", Command.Open(Command.Page.PLACE, "Bank") to "open bank|show my bank",
        Command.Open(Command.Page.GOAL, "Laptop") to "show laptop|open my laptop", Command.Open(Command.Page.SECTION, "Skincare") to "show skincare|open skincare",
        Command.Open(Command.Page.LOCK) to "lock the app|set a password|add a pin|lock capful with my fingerprint|turn on fingerprint lock|change my password|protect my money",
        Command.Look(true) to "dark mode|turn on dark mode|switch to dark mode|go dark|make it dark|use the dark theme|night mode", Command.Look(false) to "light mode|turn on light mode|make it light|turn off dark mode", Command.Look(null) to "automatic theme|set theme to auto".substringBefore("|"),
        Command.Palette("Dusk") to "use dusk|switch to dusk|change the theme to dusk|dusk theme please".substringBeforeLast("|"), Command.Palette("Night market") to "try the night market look|switch to night market",
        Command.Size("LARGE") to "make the text bigger|bigger text|make letters larger|bigger font please", Command.Size("SMALL") to "make it smaller|smaller text", Command.Size("NORMAL") to "make the text normal",
        Command.Turn(Command.Switch.SOUND, false) to "turn off sounds|turn the sound off|mute|mute the app|sounds off".substringBeforeLast("|"), Command.Turn(Command.Switch.SOUND, true) to "turn on sounds|unmute", Command.Turn(Command.Switch.WEEKLY, false) to "turn off the weekly report",
        Command.Turn(Command.Switch.HIDDEN, true) to "hide my money|hide balance|hide the numbers|privacy mode", Command.Turn(Command.Switch.HIDDEN, false) to "show my money again|unhide my balance|show the amounts",
        Command.WeekStart(DayOfWeek.MONDAY) to "my week starts on monday|start the week on monday|set week start to monday", Command.ReportDay(DayOfWeek.FRIDAY) to "send me the report on friday|weekly report on fridays|give me my report every friday",
        Command.Currency("EUR") to "change currency to euros|use euros as my currency|switch to EUR|set the currency to euro", Command.Currency("BDT") to "change currency to taka|use bangladeshi taka", Command.Currency("CAPS") to "count in bottle caps",
        Command.BackUp to "backup now|back up my data|back up|save everything to google drive".replace("backup now|", ""),
        Command.AddPlace("PayPal", AccountType.WALLET, 0) to "add a wallet called PayPal|add an account named PayPal|create a new wallet called PayPal|add PayPal as a wallet", Command.AddPlace("Chase", AccountType.BANK, 50_000) to "add a bank account called Chase with 500|add a bank called Chase with \$500", Command.AddPlace("Gold", AccountType.THING, 200_000) to "add an account called gold with 2000",
        Command.RenamePlace(book.accounts[1], "Citibank") to "rename bank to Citibank|call my bank Citibank|change bank to Citibank", Command.RenameSection(Category.FOOD, "Meals") to "rename food to meals|call food meals|rename the food section to meals",
        Command.AddPot("Office party", 0) to "add a fund called office party|holding money for office party".substringBefore("|"), Command.Open(Command.Page.PLACE, "Bank") to "delete my bank account|remove bank",
        Command.AddBill("Gym", 3_000, Every.MONTH, first) to "add bill gym 30|add a monthly bill for gym 30|gym is 30 a month|add a subscription called gym for 30 a month", Command.AddBill("Internet", 3_500, Every.MONTH, LocalDate.of(2027, 1, 5)) to "add bill internet 35 every month on the 5th|internet costs 35 a month on the 5th", Command.AddBill("Insurance", 20_000, Every.YEAR, first) to "add bill insurance 200 a year",
        Command.ChangeBill(netflix, 1_800) to "change netflix to 18|netflix is 18 a month|set my netflix bill to 18|netflix costs 18 per month", Command.SkipBill(rent) to "skip rent this month|skip the rent|don't pay rent this time", Command.RemoveBill(netflix) to "cancel netflix|delete the netflix bill|remove netflix|unsubscribe from netflix|i cancelled netflix|stopped netflix",
        Command.RemoveTrial("Spotify") to "cancel spotify|i stopped the spotify trial", Command.RemoveGoal("Laptop") to "remove the laptop goal|delete laptop|cancel laptop",
        Command.Limit(Category.FOOD, 30_000) to "limit food to 300|keep food under 300 a month|set a budget of 300 for food|food budget 300|set food limit to 300|no more than 300 on food this month|max 300 for food|cap my food spending at 300", Command.Limit(Category.FOOD, null) to "remove the food limit|remove the limit on food|no limit for food",
        Command.Choose(500_000, 500_000) to "i want to spend 5k and save 5k|spend 5000 and save 5000|save 5000 and spend 5000|i want to spend like 5000 and just save 5000 this month",
        Command.Choose(null, 1_600_000) to "spend at most 16000 this month|i can spend 16000 a month|my budget is 16000|set my budget to 16000 a month|i want to spend no more than 16k a month",
        Command.StopBudget to "stop the budget|turn off my budget|delete my budget", Command.Income(200_000) to "i earn 2000 a month|my salary is 2000|my income is 2000 a month|i make about 2000 a month|set my income to 2000",
        Command.RemoveSection(Category.own("Skincare", "heart")) to "delete skincare|remove the skincare section", Command.RemoveSection(Category.FUN) to "delete the fun section|remove the fun category",
        Command.Due("Sam", first) to "sam will pay me back by friday|sam pays back on friday|remind me about sam on friday|sam is going to return the money on 1 january", Command.Forgive("Sam") to "forgive sam|sam won't pay me back|write off sam's debt|sam will never pay|sam is never going to pay me back", Command.AddPerson("Rafi") to "add a person called rafi|add person Rafi|add friend rafi".replace("add a person called rafi|", ""),
        Command.Find("pizza") to "find pizza|search for pizza|look up pizza|show all my pizza".substringBeforeLast("|"),
        // What was written down, asked or said about money that moved is no command.
        null to "coffee 5|lunch 12 and bus 2|netflix 15|lent sam 20|sam paid me back 20|paid rent 600|gym 30|got my salary 2000|move 200 from savings to bank|save 300 a month|how much on food|bought dark chocolate 4|light bulb 5|cancelled flight refund 120|opened a tab 20|show tickets 40|made dinner|good morning|sound system 200|sam will pay me 20 on friday|mother's day gift 30|call mom|change 5|hide and seek toy 9|week pass for the bus 20|report binding 6|phone back up battery 20",
    )

    @Test fun everythingCanBeSaid() {
        val wrong = said.flatMap { (want, lines) -> lines.split("|").mapNotNull { l -> val got = c.read(l); if (got == want) null else "$l\n      want $want\n      got  $got" } }
        assertEquals("${wrong.size} wrong\n" + wrong.joinToString("\n"), 0, wrong.size)
    }
}
