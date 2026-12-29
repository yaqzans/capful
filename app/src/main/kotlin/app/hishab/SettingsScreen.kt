package app.hishab

import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.hishab.core.AccountType
import app.hishab.core.Bill
import app.hishab.core.Category
import app.hishab.core.Currencies
import app.hishab.core.Kind
import app.hishab.core.Every
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun SettingsScreen(state: HomeState, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val s = state.settings
    fun mayRead() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        actions.set(Settings.MESSAGES, if (yes) "yes" else "no")
        if (!yes) Toast.makeText(context, "Your phone said no to reading messages", Toast.LENGTH_LONG).show()
    }
    Page("Settings", onClose = onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp)) {
            val monthly = state.bills.sumOf { it.perMonth }
            Card {
            Item({ Tile(R.drawable.ic_wallet, nth = 0) }, "What you pay with", state.usually(), arrow = true, onClick = { open(Over.Rules) })
            Item({ Tile(R.drawable.ic_savings, nth = 6) }, "Budget", state.settings.keep?.let { if (s.hidden) "On" else "Keeping ${state.book.money.format(it)} a month" } ?: "Pick how much to keep, the rest is worked out", arrow = true, onClick = { open(Over.Budget) })
            Item({ Tile(R.drawable.ic_day, nth = 9) }, "Payday", s.paid?.label?.replaceFirstChar(Char::uppercase) ?: state.ahead.payday?.let { "Seen by itself, next on ${state.sayDay(it)}" } ?: "When you get paid", arrow = true, onClick = { open(Over.Payday) })
            Item({ Tile(R.drawable.ic_repeat, nth = 1) }, "Monthly bills", if (monthly > 0) "${state.book.money.format(monthly)} a month" else "Rent, Netflix, phone", arrow = true, onClick = { open(Over.Bills) })
            Item({ Tile(R.drawable.ic_own_tag, nth = 2) }, "Sections", state.book.kinds.let { k -> k.take(4).joinToString(", ") { it.label } + if (k.size > 4) " and ${k.size - 4} more" else "" }, arrow = true, onClick = { open(Over.Sections) })
            Item({ Tile(R.drawable.ic_list, nth = 3) }, "Home screen", "What is on it, and where", arrow = true, onClick = { open(Over.Arrange) })
            Item({ Tile(R.drawable.ic_cloud, nth = 4) }, "Backup", state.backedUp(), arrow = true, onClick = { open(Over.Backup) })
            Item({ Coin(state.book.money) }, "Currency", Currencies.name(state.book.money.code, Locale.getDefault()), arrow = true, onClick = { open(Over.Currency) })
                Item({ Tile(R.drawable.ic_note, nth = 8) }, "What I remember", if (s.memos.isEmpty()) "“Remember the door code is 5512”" else "${s.memos.size} ${if (s.memos.size == 1) "thing" else "things"}", arrow = true, onClick = { open(Over.Memos) })
                Item({ Tile(R.drawable.ic_bulb, nth = 5) }, "How it works", "Everything you can do, and where", arrow = true, last = true, onClick = { open(Over.Guide) })
            }
            Section("Size") {
                Segments(Sizing.entries.map { it.label }, s.sizing.ordinal, Modifier.padding(horizontal = Side)) { actions.set(Settings.SIZE, Sizing.entries[it].name) }
            }
            Section("Look") {
                Segments(Look.entries.map { it.label }, s.look.ordinal, Modifier.padding(horizontal = Side)) { actions.set(Store.LOOK, Look.entries[it].name) }
                if (s.look == Look.AUTO) Text("Light by day, dark from seven in the evening.", Modifier.padding(start = Side, end = Side, top = 8.dp), colors.dim, style = Type.small)
                if (s.look != Look.DARK) Palettes(if (s.look == Look.AUTO) "By day" else null, false, s.day) { actions.set(Settings.DAY, it.name) }
                if (s.look != Look.LIGHT) Palettes(if (s.look == Look.AUTO) "In the evening" else null, true, s.evening) { actions.set(Settings.EVENING, it.name) }
            }
            Section("Your week") {
                @Composable fun days(title: String, now: java.time.DayOfWeek, key: String) {
                    Text(title, Modifier.padding(start = Side, end = Side, top = 4.dp, bottom = 6.dp), colors.dim, style = Type.small)
                    Row(Modifier.fillMaxWidth().padding(horizontal = Side - 5.dp).padding(bottom = 10.dp), Arrangement.spacedBy(4.dp)) {
                        (0L..6L).map { java.time.DayOfWeek.SATURDAY.plus(it) }.forEach { d ->
                            val on = d == now
                            Box(Modifier.weight(1f).semantics { selected = on; contentDescription = "$title ${d.name.lowercase()}" }.tap { actions.set(key, d.name) }.height(42.dp).background(if (on) colors.touch else colors.soft, ControlShape), Alignment.Center) {
                                Text(d.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH), color = if (on) colors.onTouch else colors.text, style = Type.small, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                days("It starts on", s.weekStart, Settings.WEEK_START)
                if (s.weekly) days("The report comes on", s.reportDay, Settings.REPORT_DAY)
                Choice(R.drawable.ic_bars, "Weekly report", "One notification, in the evening. It's always on Insights too.", s.weekly, last = true) { actions.set(Settings.WEEKLY, if (it) "yes" else "no") }
            }
            Section("Private") { Item({ Tile(R.drawable.ic_lock, nth = 7) }, "Lock Capful", when (s.lock) { Lock.PHONE -> "With your fingerprint or the PIN of this phone"; Lock.OWN -> "With a password of its own"; else -> "Fingerprint, PIN or a password. Now it's open." }, arrow = true, last = true, onClick = { open(Over.Lock) }) }
            Section("On and off") {
                Choice(R.drawable.ic_sound, "Sounds", "Soft keys, the ticking of the wheel, and a click when something is written down. None when the phone is on silent.", s.sound) { actions.set(Settings.SOUND, if (it) "yes" else "no") }
                Choice(R.drawable.ic_message, "Read payment messages", "When your bank or wallet texts you, it's written down. Nothing leaves your phone.", s.messages && mayRead()) { on ->
                    if (on && !mayRead()) ask.launch(Manifest.permission.RECEIVE_SMS) else actions.set(Settings.MESSAGES, if (on) "yes" else "no")
                }
                // Looked up again after coming back from Android's own page.
                var may by remember { mutableStateOf(PaymentNotes.allowed(context)) }
                androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { may = PaymentNotes.allowed(context); onPauseOrDispose {} }
                Choice(R.drawable.ic_own_phone, "Read payment notifications", "When your bank or wallet app shows a payment, it's written down. Only banks and wallets, never your chats, and nothing leaves your phone.", s.notes && may) { on ->
                    actions.set(Settings.NOTES, if (on) "yes" else "no"); if (on && !may) PaymentNotes.askAndroid(context)
                }
                if (s.notes && !may) Text("Android has to allow it: pick Capful in the list and turn it on. If it says “restricted”, open the app info of Capful, touch the three dots and allow restricted settings first.", Modifier.tap { PaymentNotes.askAndroid(context) }.padding(start = Side, end = Side, bottom = 10.dp), colors.accent, style = Type.small)
                Choice(R.drawable.ic_eye_off, "Hide my money", "Dots instead of what you have, here and on the widget.", s.hidden, last = true) { actions.set(Settings.HIDDEN, if (it) "yes" else "no") }
            }
            Section("About") {
                var licences by rememberSaveable { mutableStateOf(false) }
                Text("Everything stays on this phone. No account, no ads, and nothing is sent anywhere unless you set up a backup.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small)
                TextLink(if (licences) "Hide credits" else "Credits", Modifier.padding(start = 8.dp)) { licences = !licences }
                if (licences) Text(stringResource(R.string.credits), Modifier.padding(horizontal = Side), colors.dim, style = Type.small)
            }
        }
    }
}

/** Each palette as a small picture of itself, so nobody has to guess from a name. */
@Composable
private fun Palettes(title: String?, night: Boolean, current: Theme, onPick: (Theme) -> Unit) {
    if (title != null) Text(title, Modifier.padding(start = Side, top = 16.dp), colors.dim, style = Type.small)
    Row(Modifier.padding(start = Side, end = Side, top = 10.dp), Arrangement.spacedBy(10.dp)) {
        Theme.entries.filter { it.night == night }.forEach { t ->
            val on = t == current
            val ring = colors.accent
            Column(Modifier.weight(1f).semantics { selected = on }.tap(onClick = { onPick(t) }), horizontalAlignment = Alignment.CenterHorizontally) {
                val c = t.colors
                Canvas(Modifier.fillMaxWidth().aspectRatio(1.05f).then(if (on) Modifier.border(2.5.dp, ring, BlockShape).padding(5.dp) else Modifier.padding(5.dp)).clip(TileShape)) {
                    drawRect(c.hero)
                    val bar = size.width * 0.13f
                    listOf(0.30f, 0.44f, 0.36f, 0.56f).forEachIndexed { i, tall -> drawRoundRect(if (i == 3) c.heroLine else c.heroBar, Offset(size.width * (0.16f + i * 0.18f), size.height * (1 - tall)), Size(bar, size.height), CornerRadius(bar / 2)) }
                    drawCircle(c.touch, size.width * 0.13f, Offset(size.width * 0.32f, size.height * 0.30f))
                }
                Text(t.label, Modifier.padding(top = 4.dp), if (on) colors.text else colors.dim, style = Type.small.copy(fontWeight = if (on) Type.strong.fontWeight else Type.small.fontWeight), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Choice(icon: Int, title: String, detail: String, on: Boolean, last: Boolean = false, onSwitch: (Boolean) -> Unit) {
    val line = colors.line
    Row(Modifier.then(if (last) Modifier else Modifier.lineBelow(line, Side + 52.dp)).fillMaxWidth().padding(Side, 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Tile(icon)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = Type.strong)
            Text(detail, color = colors.dim, style = Type.small)
        }
        OnOff(on, title, onSwitch)
    }
}

private fun HomeState.at(time: Long): String = Instant.ofEpochMilli(time).atZone(zone).let { "${sayDay(it.toLocalDate()).replaceFirstChar(Char::lowercase)} at ${it.format(DateTimeFormatter.ofPattern("H:mm"))}" }

private fun HomeState.backedUp(): String = when {
    settings.driveOther != null -> "Which phone counts?"
    settings.driveAsks -> "Google wants you to sign in again"
    settings.driveAccount == null -> "Not in your Google Drive yet"
    settings.backedUp == null -> "Hasn't worked yet"
    else -> "Saved ${at(settings.backedUp)}"
}

/** Two phones with different things in them. Nothing is thrown away until somebody has said which one counts. */
@Composable
internal fun WhichPhone(state: HomeState, actions: Actions) {
    val (made, things, model) = state.settings.driveOther ?: return
    Notice(
        R.drawable.ic_own_phone, "Your Drive has something else",
        detail = "${if (things == 1) "1 thing" else "$things things"} from ${model.ifEmpty { "another phone" }}, saved ${state.at(made)}. Here you have ${state.entries.count { it.kind != Kind.OPENING }}. Which one counts?",
    ) {
        Chips(Modifier.padding(start = 34.dp, top = 12.dp)) { Small("The one in Drive", true) { actions.choose(true) }; Small("This phone") { actions.choose(false) } }
    }
}

@Composable
internal fun BackupScreen(state: HomeState, actions: Actions, onClose: () -> Unit) {
    val s = state.settings
    val context = LocalContext.current
    var replacing by remember { mutableStateOf<Uri?>(null) }
    var wiping by rememberSaveable { mutableStateOf(false) }
    val copy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(actions::saveCopy) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { replacing = it }
    val table = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { it?.let(actions::exportTable) }
    Page("Backup", onClose = onClose) {
        replacing?.let { uri ->
            Notice(R.drawable.ic_restore, "Replace everything with this backup?", detail = "What is in the app now goes away. A copy of it stays on this phone.") {
                Chips(Modifier.padding(start = 34.dp, top = 12.dp)) {
                    Small("Keep mine", true) { replacing = null }
                    Small("Replace") { actions.restore(uri); onClose() }
                }
            }
            return@Page
        }
        if (wiping) {
            Notice(R.drawable.ic_cloud, "Delete your backup from Google Drive?", detail = "All of Capful's backups there go for good, from every phone. What is on this phone stays. It is signed out too, so nothing goes back up by itself.") {
                Chips(Modifier.padding(start = 34.dp, top = 12.dp)) {
                    Small("Keep it", true) { wiping = false }
                    Small("Delete it") { wiping = false; actions.wipeDrive() }
                }
            }
            return@Page
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            WhichPhone(state, actions)
            Card { Column(Modifier.padding(start = Side - 5.dp, end = Side - 5.dp, top = 16.dp, bottom = 16.dp)) {
                val whose = s.driveAccount?.takeIf { "@" in it }?.let { "\n$it" }.orEmpty()
                Text(when { s.driveAccount == null -> "One sign-in, and it looks after itself."; s.driveAsks -> "Google wants you to sign in again"; else -> "In your Google Drive, by itself" }, style = Type.card)
                Text(
                    when {
                        s.driveAccount == null -> "It saves to your own Google Drive every day and after every change, also when the app is closed. On a new phone you sign in, and carry on."
                        s.driveAsks -> "It can't save until then. Nothing is lost."
                        s.failingSince != null && s.backedUp != null -> "Last saved ${state.at(s.backedUp)}. It tries again as soon as there is a connection."
                        s.backedUp != null -> "Saved ${state.at(s.backedUp)}. The last seven days are kept.$whose"
                        else -> "It saves as soon as there is a connection.$whose"
                    },
                    Modifier.padding(top = 4.dp), colors.dim,
                )
                Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                    if (s.driveAccount == null || s.driveAsks) BigButton("Sign in with Google", onClick = actions::signIn)
                    else {
                        BigButton("Save now", Modifier.weight(1f)) { actions.backUpNow() }
                        BigButton("Sign out", Modifier.weight(1f), quiet = true) { actions.leaveDrive() }
                    }
                }
                val phone = remember { PhoneBackup.last(context) }
                Text(if (phone != null) "Your phone's own backup has it too, from ${state.at(phone)}." else "Your phone's own backup takes it along as well, if that is on.", Modifier.padding(top = 12.dp), colors.dim, style = Type.small)
            } }
            Box(Modifier.height(6.dp))
            Item({ Tile(R.drawable.ic_restore) }, "Bring back a file", "After a mistake, or from another phone", arrow = true, onClick = { restore.launch(Backup.KINDS) })
            Item({ Tile(R.drawable.ic_note) }, "Save a copy yourself", "One file, wherever you want it", arrow = true, onClick = { copy.launch("capful-${state.today}.json") })
            Item({ Tile(R.drawable.ic_table) }, "Save as a spreadsheet", "Opens in Excel or Google Sheets", arrow = true, last = true, onClick = { table.launch("capful-${state.today}.csv") })
            if (s.driveAccount != null) TextLink("Delete my backup from Drive", Modifier.padding(start = 8.dp, top = 10.dp), color = colors.bad) { wiping = true }
            val first = remember(state.entries) { state.entries.filter { it.kind != Kind.OPENING }.minOfOrNull(state::day) }
            Section("What it keeps") {
                val people = remember(state.entries) { state.entries.mapNotNull { it.person?.lowercase() }.distinct().size }
                Column(Modifier.padding(horizontal = Side), Arrangement.spacedBy(8.dp)) {
                    listOf(listOf(state.entries.count { it.kind != Kind.OPENING } to "written down", state.book.accounts.size.let { it to if (it == 1) "place" else "places" }), listOf(people to if (people == 1) "person" else "people", state.bills.size.let { it to if (it == 1) "monthly bill" else "monthly bills" })).forEach { two ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            two.forEach { (n, what) -> Column(Modifier.weight(1f).background(colors.soft, BlockShape).padding(16.dp, 13.dp)) { Text("$n", style = Type.number); Text(what, color = colors.dim, style = Type.small, maxLines = 1) } }
                        }
                    }
                    Text(listOfNotNull(first?.let { "Everything since ${state.sayDay(it).replaceFirstChar { c -> if (it >= state.today.minusDays(1)) c.lowercase() else c.toString() }}" }, "what the app learned from you", "and your settings").joinToString(", ").replaceFirstChar(Char::uppercase) + ".", Modifier.padding(top = 6.dp), colors.dim, style = Type.small)
                }
            }
        }
    }
}

@Composable
internal fun BillsScreen(state: HomeState, actions: Actions, open: (Over) -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    var editing by remember { mutableStateOf<Bill?>(null) }
    var adding by rememberSaveable { mutableStateOf(state.bills.isEmpty() && state.trials.isEmpty()) }
    if (adding || editing != null) {
        BillScreen(
            state, editing, onSave = { actions.setBill(it); adding = false; editing = null },
            onDelete = { editing?.let { actions.deleteBill(it.id) }; editing = null },
            onClose = { if (state.bills.isEmpty() && state.trials.isEmpty()) onClose() else { adding = false; editing = null } },
        )
        return
    }
    Page("Monthly bills", "They write themselves down when they're due.", onClose) {
        val monthly = state.bills.sumOf { it.perMonth }
        Column(Modifier.padding(start = Side, top = 14.dp, bottom = 10.dp)) {
            Amount(money.plain(monthly), money)
            Text("a month, ${money.format(monthly * 12)} a year", color = colors.dim, style = Type.small)
        }
        if (state.bills.isNotEmpty()) BillDays(state)
        LazyColumn(Modifier.weight(1f)) {
            items(state.trials, key = { "free ${it.name}" }) { t -> Item({ Tile(R.drawable.ic_own_gift) }, t.name, "Free until ${state.sayDay(t.ends).let { if (it == "Today" || it == "Tomorrow" || it == "Yesterday") it.lowercase() else it }}", if (t.amount > 0) money.format(t.amount) else "", label = "Change", onClick = { open(Over.Free(t.name)) }) }
            items(state.bills, key = { it.id }) { b ->
                Item({ Tile(b.category.icon) }, b.name, state.sayDay(b.next) + (if (b.every == Every.MONTH) "" else ", every ${b.every.label}") + ", ${state.book.name(b.account)}", money.format(b.amount), Modifier.animateItem(), last = b == state.bills.last(), arrow = true, onClick = { editing = b })
            }
        }
        Row(Modifier.padding(Side, 12.dp), Arrangement.spacedBy(8.dp)) { BigButton("Add a bill", Modifier.weight(1f)) { adding = true }; BigButton("Free trial", Modifier.weight(1f), quiet = true) { open(Over.Free()) } }
    }
}

/** The next five weeks as a row of days with the bills standing on them. Slide along it to read each one. */
@Composable
private fun BillDays(state: HomeState) {
    val money = state.book.money
    val feel = LocalFeel.current
    val days = 35
    val on = remember(state.bills, state.today) {
        List(days) { n -> state.today.plusDays(n.toLong()).let { d -> state.bills.filter { b -> generateSequence(b) { it.copy(next = it.following) }.takeWhile { it.next <= d }.any { it.next == d } } } }
    }
    var at by remember(state.bills) { mutableIntStateOf(on.indexOfFirst { it.isNotEmpty() }.coerceAtLeast(0)) }
    val most = on.maxOf { d -> d.sumOf { it.amount } }.coerceAtLeast(1)
    val c = colors
    fun day(n: Int) = state.today.plusDays(n.toLong())
    val here = on[at]
    Column(Modifier.padding(horizontal = Side)) {
        fun go(x: Float, width: Int) { val to = (x / width * days).toInt().coerceIn(0, days - 1); if (to != at) { if (on[to].isNotEmpty()) feel.stop() else feel.tick(); at = to } }
        Canvas(
            Modifier.fillMaxWidth().height(84.dp).semantics { contentDescription = "Bills in the next five weeks"; stateDescription = state.sayDay(day(at)) }
                .pointerInput(on) { detectTapGestures { go(it.x, size.width) } }.pointerInput(on) { detectHorizontalDragGestures { change, _ -> change.consume(); go(change.position.x, size.width) } },
        ) {
            val slot = size.width / days
            val wide = slot - 2.5.dp.toPx()
            for (n in 0 until days) {
                val sum = on[n].sumOf { it.amount }
                // A phone bill can be a fiftieth of the rent, and both should be visible.
                val tall = if (sum == 0L) 4.dp.toPx() else 14.dp.toPx() + (size.height - 14.dp.toPx()) * kotlin.math.sqrt(sum.toFloat() / most)
                val color = if (n == at) c.touch else if (sum > 0) c.accent else c.line
                drawRoundRect(color, Offset(n * slot, size.height - tall), Size(wide, tall), CornerRadius(minOf(wide / 2, 3.dp.toPx())))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(10.dp)) {
            Text(state.sayDay(day(at)), style = Type.strong, maxLines = 1)
            Text(if (here.isEmpty()) "Nothing due" else here.joinToString(", ") { it.name }, Modifier.weight(1f), colors.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (here.isNotEmpty()) Text(money.format(here.sumOf { it.amount }), style = Type.strong, maxLines = 1)
        }
    }
}

@Composable
private fun BillScreen(state: HomeState, bill: Bill?, onSave: (Bill) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    val money = state.book.money
    var name by rememberSaveable { mutableStateOf(bill?.name.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(bill?.let { money.toTyped(it.amount) }.orEmpty()) }
    var every by rememberSaveable { mutableStateOf(bill?.every ?: Every.MONTH) }
    var next by rememberSaveable { mutableLongStateOf((bill?.next ?: state.today.plusDays(1)).toEpochDay()) }
    var account by rememberSaveable { mutableLongStateOf(bill?.account ?: state.book.accounts.firstOrNull { it.type == AccountType.BANK && (state.summary.accounts[it.id] ?: 0) > 0 }?.id ?: state.book.usual) }
    var choosingDay by rememberSaveable { mutableStateOf(false) }
    var choosingPlace by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    val amount = money.parse(text) ?: 0
    val day = LocalDate.ofEpochDay(next)
    AskAmount(
        if (bill == null) "What do you pay again and again?" else "Change ${bill.name}", money, text, { text = it }, "Save",
        {
            onSave(
                Bill(name.trim(), amount, account, bill?.category ?: state.parser.guess(name) ?: state.book.now(Category.BILLS) ?: Category.OTHER, every, day, if (bill != null && bill.next == day) bill.day else day.dayOfMonth, bill?.id ?: 0),
            )
        },
        onClose, enabled = amount > 0 && name.isNotBlank(),
        corner = { if (bill != null) IconButton(R.drawable.ic_trash, "Delete", color = colors.bad, onClick = onDelete) },
    ) {
        NameField(name, "Rent, Netflix, phone...", Modifier.padding(top = 4.dp, bottom = 10.dp)) { name = it }
        if (choosingPlace) PlaceChips(state.book.accounts, account, center = true) { account = it.id; choosingPlace = false }
        else Chips(center = true) {
            Chip("Every ${every.label}", R.drawable.ic_repeat) { every = Every.entries[(every.ordinal + 1) % Every.entries.size] }
            Chip("Next: ${state.sayDay(day).replaceFirstChar(Char::lowercase)}", R.drawable.ic_day, more = true) { choosingDay = true }
            if (bill != null) Chip("Skip this time", R.drawable.ic_skip) { onSave(bill.copy(next = bill.following)) }
            state.book.accounts.find { it.id == account }?.let { a -> Chip("From ${a.name}", a.type.icon, more = state.book.accounts.size > 1) { if (state.book.accounts.size > 1) choosingPlace = true } }
        }
    }
    if (choosingDay) PickDay(day, { it > state.today }, { choosingDay = false }) { next = it.toEpochDay(); choosingDay = false }
}

/** One short line at the bottom that goes away by itself. */
@Composable
internal fun Say(text: String?, onSaid: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(text) {
        if (text != null) {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            onSaid()
        }
    }
}
