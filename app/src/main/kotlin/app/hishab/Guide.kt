package app.hishab

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One short hint on a page about something that can't be seen by looking at it. Once "Got it" is pressed it never comes back. */
@Composable
internal fun Tip(state: HomeState, actions: Actions, key: String, text: String, icon: Int = R.drawable.ic_bulb) {
    if ("tip.$key" in state.settings.no) return
    Card(Modifier.padding(top = 10.dp)) {
        Row(Modifier.padding(start = 14.dp, end = 12.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Tile(icon, size = 36.dp, ground = colors.touch, color = colors.onTouch)
            Text(text, Modifier.weight(1f).padding(horizontal = 12.dp), style = Type.small)
            Small("Got it") { actions.turnDown("tip.$key") }
        }
    }
}

/** Everything that can be done here, in one place, each in one line. */
@Composable
internal fun GuideScreen(open: (Over) -> Unit, onClose: () -> Unit) = Page("How it works", "Everything you can do, and where.", onClose) {
    @Composable fun line(icon: Int, title: String, how: String, last: Boolean = false) = Item({ Tile(icon) }, title, how, last = last)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        BigButton("Take the tour again", Modifier.padding(start = 9.dp, end = 9.dp, top = 4.dp)) { open(Over.Tour) }
        Section("Writing something down") {
            line(R.drawable.ic_mic, "Say it or type it", "“Lunch 12, bus 2”. A whole day at once is fine too.")
            line(R.drawable.ic_keypad, "Or tap it", "The dots next to the microphone open the number pad. Pick what it was for, then Save.")
            line(R.drawable.ic_restore, "Somebody pays you back", "“Burger 300 that Sam will pay for”, or “I get it back” on the number pad.")
            line(R.drawable.ic_pencil, "Something is wrong", "Touch any line to change it, or say “no, it was 6”.")
            line(R.drawable.ic_trash, "Remove or repeat", "In History, slide a line left to remove it and right to do it again.", last = true)
        }
        Section("Payments that write themselves down") {
            line(R.drawable.ic_message, "From texts and notifications", "Turn them on in Settings, under “On and off”. Only banks and wallets are read, never your chats.")
            line(R.drawable.ic_check, "Counted once", "Your bank texts and its app shows it too: that's one payment. When I'm not sure I tell you, and you can press “It was two”.")
            line(R.drawable.ic_swap, "Bank to wallet", "Money you send to your own wallet is moved, not spent.", last = true)
        }
        // Whatever can be touched can be typed as well.
        Section("Everything works by typing") {
            line(R.drawable.ic_search, "Go anywhere", "“Open my budget”, “show Sam”, “find pizza”.")
            line(R.drawable.ic_own_tag, "Sections", "“Toner 12 under skincare” opens Skincare by itself. Things like it go there from then on.")
            line(R.drawable.ic_people, "Who pays you back", "“Bought meds for 500 that Maya will pay me back for”, “Sam will pay by Friday”, “forgive Sam”.")
            line(R.drawable.ic_repeat, "Bills and limits", "“Gym is 30 a month”, “cancel Netflix”, “skip rent this month”, “limit food to 300”.")
            line(R.drawable.ic_tune, "How it looks", "“Dark mode”, “use Dusk”, “bigger text”, “hide my money”.")
            line(R.drawable.ic_restore, "Take it back", "Say “undo”, whatever it was.", last = true)
        }
        Section("The three numbers on the first page") {
            line(R.drawable.ic_wallet, "You can spend", "What is in the places you pay from, less your bills, shared over the days until payday. Without a payday it's shared over thirty days. Savings stay out of it.")
            line(R.drawable.ic_bars, "Left", "About what you'll still have on the day before payday, or at month end, if you spend like you usually do. It needs a week to learn that.")
            line(R.drawable.ic_shopping, "Spent", "What has gone today.")
            line(R.drawable.ic_day, "When you get paid", "Settings, Payday. Or say “I get paid on the 25th”, “every Friday” or “my pay varies”.")
            line(R.drawable.ic_ask, "Where does it come from?", "Touch any of the three and it shows you the sum.", last = true)
        }
        Section("Looking at your money") {
            line(R.drawable.ic_home, "Any day", "Drag the handle on the first page, back or ahead.")
            line(R.drawable.ic_bars, "What it went on", "Flick the wheel on Insights, or touch a part of it.")
            line(R.drawable.ic_savings, "Budget", "Say how much to keep each month. It works out what you can spend on what.")
            line(R.drawable.ic_own_star, "Save for something", "“Save 1200 for a laptop by June”. The budget makes room for it.")
            line(R.drawable.ic_own_gift, "Free trials", "“Netflix trial ends Friday”. It tells you the day before.")
            line(R.drawable.ic_day, "Your week", "A report on Insights, and as a notification on the day you pick.")
            line(R.drawable.ic_search, "Find something", "“coffee last week” in History.", last = true)
        }
        Section("Good advice") {
            line(R.drawable.ic_shopping, "Is it okay?", "“Can I spend 200 and still have 1000 on Sunday?” It counts your bills and what you usually spend.")
            line(R.drawable.ic_day, "What's coming", "“How long will my money last?”, “how much will I have on Friday?”")
            line(R.drawable.ic_savings, "Saving", "“How much do I save in a week?”, “how can I save more?”, “what if I stop buying coffee?”")
            line(R.drawable.ic_note, "Things to remember", "“Remember the door code is 5512”. Ask for it later in any words.")
            line(R.drawable.ic_wallet, "When something goes wrong", "“I lost my wallet”, “my cash is gone”, “move everything from Bank to Savings”.", last = true)
        }
        Section("Asking it") {
            line(R.drawable.ic_ask, "Type a question", "“Who owes me?”, “when did I last pay rent?”, “biggest thing this month?”")
            line(R.drawable.ic_shopping, "Before you buy it", "“Can I afford shoes for 80?” It looks at your bills and your budget.")
            line(R.drawable.ic_bars, "Compare", "“Am I spending more than last month?”, also with a word: “on food”.")
            line(R.drawable.ic_swap, "Put many right at once", "“Move all pizza to eating out”. Say “undo” and they go back.", last = true)
        }
        Section("Places and people") {
            line(R.drawable.ic_cash, "Move money", "On Money, hold a block and drag it onto another one.")
            line(R.drawable.ic_lock, "Held for others", "Money that isn't yours. It can move to another one, or to a place of your own.")
            line(R.drawable.ic_pencil, "The amount is wrong", "Touch the block, then “Fix the amount”.")
            line(R.drawable.ic_people, "Lend, borrow, settle", "On Money, under “Between you and people”.")
            line(R.drawable.ic_lend, "Borrowed for something", "“Borrowed 30 from Sam for a cake” counts as food now, and leaves your total when you pay Sam back.")
            line(R.drawable.ic_swap, "From one to another", "“Took 10 from Maya to pay Leo”: you owe Maya more and Leo less.")
            line(R.drawable.ic_person_add, "Two with one name", "Say “took 20 from another John”, or press “Another John” after saving.", last = true)
        }
        Section("Making it yours") {
            line(R.drawable.ic_own_tag, "Sections", "Settings, Sections: add your own, rename them, throw them out.")
            line(R.drawable.ic_list, "The first page", "Settings, Home screen: what is on it, and in which order.")
            line(R.drawable.ic_eye_off, "Hide the sums", "The eye at the top of the first page.")
            line(R.drawable.ic_lock, "Lock it", "Settings, Lock Capful: your fingerprint, the PIN of the phone, or a PIN or password of its own.")
            line(R.drawable.ic_cloud, "Keep it safe", "Settings, Backup: sign in once and it looks after itself.", last = true)
        }
    }
}
