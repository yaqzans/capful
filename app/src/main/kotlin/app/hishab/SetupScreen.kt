package app.hishab

import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.AnimatedContent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hishab.core.AccountType
import app.hishab.core.Currencies
import app.hishab.core.Money
import java.util.Locale

data class NewAccount(val name: String, val type: AccountType, val amount: Long, /** What they usually pay with. */ val main: Boolean = false)

data class Setup(val currency: String, val accounts: List<NewAccount>, val owed: List<Pair<String, Long>> = emptyList(), val owes: List<Pair<String, Long>> = emptyList())

/** Wallet apps by the money of the country they are used in. Only names to pick from; anyone can type their own. */
private val WALLETS = mapOf(
    "BDT" to "bKash,Nagad,Rocket", "INR" to "PhonePe,Google Pay,Paytm", "PKR" to "Easypaisa,JazzCash", "NPR" to "eSewa,Khalti", "LKR" to "FriMi,Genie",
    "PHP" to "GCash,Maya", "IDR" to "GoPay,OVO,DANA", "MYR" to "Touch 'n Go,GrabPay", "SGD" to "GrabPay,PayLah", "THB" to "TrueMoney", "VND" to "MoMo,ZaloPay", "CNY" to "Alipay,WeChat Pay",
    "KRW" to "KakaoPay,Naver Pay", "JPY" to "PayPay,Suica", "KES" to "M-Pesa,Airtel Money", "TZS" to "M-Pesa,Tigo Pesa", "UGX" to "MTN MoMo,Airtel Money", "GHS" to "MTN MoMo", "NGN" to "OPay,PalmPay",
    "ZAR" to "SnapScan,Capitec Pay", "EGP" to "Vodafone Cash", "BRL" to "PicPay,Mercado Pago", "MXN" to "Mercado Pago", "ARS" to "Mercado Pago", "COP" to "Nequi,Daviplata", "PEN" to "Yape,Plin",
    "USD" to "PayPal,Venmo,Cash App", "CAD" to "PayPal", "GBP" to "PayPal,Revolut", "EUR" to "PayPal,Revolut", "PLN" to "PayPal,Revolut", "SEK" to "Swish,PayPal", "DKK" to "MobilePay", "NOK" to "Vipps", "CHF" to "Twint", "TRY" to "Papara",
)

/** Something to keep money in that can be ticked. */
private class Offer(val name: String, val type: AccountType, val detail: String = "")

private val strings = listSaver<SnapshotStateList<String>, String>({ it.toList() }, { mutableStateListOf(*it.toTypedArray()) })

private const val START = 0
private const val WHERE = 1

/** What do you count in, where do you keep it, how much is there, and done. Nothing is assumed: someone with only cash sees only cash. */
@Composable
fun SetupScreen(local: String?, locale: Locale = Locale.getDefault(), onRestore: (Uri) -> Unit = {}, onGoogle: () -> Unit = {}, onDone: (Setup) -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(START) }
    var currency by rememberSaveable { mutableStateOf(Currencies.CAPS) }
    // Names of the ticked places, in the order they are asked about.
    val picked = rememberSaveable(saver = strings) { mutableStateListOf("Cash") }
    val own = rememberSaveable(saver = strings) { mutableStateListOf() }
    val amounts = rememberSaveable(saver = strings) { mutableStateListOf(*Array(40) { "" }) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val offers = remember(local, currency, own.toList()) {
        listOf(Offer("Cash", AccountType.CASH, "In your pocket or purse"), Offer("Bank", AccountType.BANK, "An account or a debit card")) +
            WALLETS[if (currency == Currencies.CAPS) local else currency].orEmpty().ifEmpty { "PayPal" }.split(",").map { Offer(it, AccountType.WALLET) } +
            Offer("Savings", AccountType.SAVINGS, "Put away, not for every day") + Offer("Credit card", AccountType.CREDIT, "You pay it off later") + Offer("Gold", AccountType.THING, "Or something else worth money") + own.map { Offer(it, AccountType.WALLET) }
    }
    val money = remember(currency) { Money(currency, locale) }
    fun minor(typed: String) = money.parse(typed) ?: 0
    val places = offers.filter { it.name in picked }
    fun go(to: Int) { focus.clearFocus(); step = to }
    fun finish(main: Int) = onDone(Setup(currency, places.mapIndexed { i, o -> NewAccount(o.name, o.type, minor(amounts[offers.indexOf(o)]), main = i == main) }))
    // Savings and cards that are paid off later are seldom what someone reaches for.
    val payable = places.filter { it.type.spendable }
    BackHandler(step > START || naming) { if (naming) naming = false else go(step - 1) }

    var before by rememberSaveable { mutableStateOf(false) }
    if (before) {
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onRestore) }
        return Page("Carry on where you were", "Everything you wrote down comes back: places, people, bills and sections.", { before = false }) {
            BigButton("Sign in with Google", Modifier.padding(start = Side, end = Side, top = 18.dp, bottom = 10.dp), onClick = onGoogle)
            Text("Use the account your other phone saved to.", Modifier.padding(horizontal = Side), colors.dim, style = Type.small)
            Section("Or") { Item({ Tile(R.drawable.ic_restore) }, "Pick a backup file", "One you saved yourself", arrow = true, last = true, onClick = { pick.launch(Backup.KINDS) }) }
        }
    }
    if (naming) {
        val taken = offers.any { it.name.equals(name.trim(), ignoreCase = true) }
        return AskName(if (taken) "That one is already on the list" else "What is it called?", name, { name = it }, "Add it", { naming = false }, !taken, "Its name") {
            own += name.trim(); picked += name.trim(); name = ""; naming = false
        }
    }
    AnimatedContent(step, Modifier.fillMaxSize().background(colors.ground), transitionSpec = {
        val side = if (targetState > initialState) 1 else -1
        (slideInHorizontally(tween(260, easing = Settle)) { side * it / 5 } + fadeIn(tween(170, 40))) togetherWith (slideOutHorizontally(tween(200, easing = Settle)) { -side * it / 8 } + fadeOut(tween(90))) using null
    }, label = "step") { step -> when {
        step == START -> CurrencyStart(currency, locale, { currency = it }, { before = true }) { go(WHERE) }
        step == WHERE -> Column(Modifier.fillMaxSize().background(colors.ground).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = Side, end = Side, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { CurrencyChip(money, Currencies.name(currency, locale)) { go(START) } }
            }
            LazyColumn(Modifier.weight(1f)) {
                item {
                    Text("Where do you keep money?", Modifier.padding(start = Side, end = Side, top = 22.dp).semantics { heading() }, style = Type.title)
                    Text("Tick what you use. You can add more later.", Modifier.padding(start = Side, end = Side, top = 4.dp, bottom = 8.dp), colors.dim)
                }
                items(offers, key = { it.name }) { o ->
                    val on = o.name in picked
                    Item({ Tile(o.type.icon, ground = if (on) colors.accent else colors.soft, color = if (on) colors.onAccent else colors.accent) }, o.name, o.detail, onClick = { if (on) picked -= o.name else picked += o.name }, label = if (on) "Untick" else "Tick", modifier = Modifier.semantics { selected = on }, tick = on)
                }
                item { Another("Something else") { naming = true } }
            }
            BigButton("Next", Modifier.padding(start = Side, end = Side, top = 10.dp, bottom = 14.dp), places.isNotEmpty()) { go(WHERE + 1) }
        }
        step <= places.size + 1 -> {
            val o = places[step - 2]
            val at = offers.indexOf(o)
            val last = step == places.size + 1 && payable.size < 2
            AskAmount(
                when (o.type) { AccountType.CASH -> "How much cash do you have?"; AccountType.CREDIT -> "How much do you owe on it?"; AccountType.BANK -> "How much is in the bank?"; AccountType.SAVINGS -> "How much have you saved?"; AccountType.THING -> "What is it worth?"; else -> "How much is in ${o.name}?" },
                money, amounts[at], { amounts[at] = it }, if (last) "Done" else if (minor(amounts[at]) == 0L) "Nothing" else "Next",
                onDone = { if (last) finish(places.indexOf(payable.firstOrNull())) else go(step + 1) }, onBack = { go(step - 1) },
                hint = if (step == 2) "A rough guess is fine. You can fix it any time." else null,
                corner = { TextLink("I'll do this later") { focus.clearFocus(); finish(places.indexOf(payable.firstOrNull())) } },
            ) { SoFar(places.map { it.name to minor(amounts[offers.indexOf(it)]).let { m -> if (it.type == AccountType.CREDIT) 0 else m } }, money) }
        }
        else -> Page("What do you usually pay with?", "It's used when you don't say. The app learns the rest.", { go(step - 1) }) {
            Column(Modifier.padding(top = 10.dp)) {
                payable.forEach { o -> Item({ Tile(o.type.icon) }, o.name, last = o == payable.last(), arrow = true, onClick = { finish(places.indexOf(o)) }) }
            }
        }
    } }
}

/** The start of the home screen, filling up while the places are typed in. */
@Composable
private fun SoFar(places: List<Pair<String, Long>>, money: Money) {
    val filled = places.withIndex().filter { it.value.second > 0 }
    if (places.size < 2 || filled.isEmpty()) return
    val all = filled.sumOf { it.value.second }.toFloat()
    Column(Modifier.fillMaxWidth().padding(top = 26.dp).clearAndSetSemantics { contentDescription = "Together ${money.format(all.toLong())}" }) {
        Row(Modifier.fillMaxWidth().height(46.dp), Arrangement.spacedBy(3.dp)) {
            filled.forEach { (i, p) ->
                val (ground, ink) = colors.blocks[i % colors.blocks.size]
                val wide by animateFloatAsState((p.second / all).coerceAtLeast(0.14f), tween(320, easing = Settle), label = p.first)
                Box(Modifier.weight(wide).fillMaxHeight().background(ground, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp), Alignment.CenterStart) { Text(p.first, color = ink, style = Type.small, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip) }
            }
        }
        Text("${money.format(filled.sumOf { it.value.second })} so far", Modifier.padding(top = 8.dp), colors.dim, style = Type.small)
    }
}

/** Says what is being counted, and changes it. */
@Composable
fun CurrencyChip(money: Money, name: String, onClick: () -> Unit) {
    Row(
        Modifier.tap(label = "Change currency", onClick = onClick).background(colors.soft, ControlShape).height(44.dp).padding(start = 7.dp, end = 10.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Coin(money, size = 28.dp)
        Text(name, style = Type.small, maxLines = 1)
        Picture(R.drawable.ic_down, colors.dim, size = 18.dp)
    }
}

/** Bottle caps first, because they are what it starts with. Everything else by its name. */
private fun currencies(query: String, locale: Locale): List<String> {
    val first = listOf(Currencies.CAPS)
    return (first + (Currencies.codes - first.toSet()).sortedBy { Currencies.name(it, locale) }).filter { query.isBlank() || "$it ${Currencies.name(it, locale)}".contains(query.trim(), ignoreCase = true) }
}

/** The very first page: which money. The cap on top shows the sign of whatever is picked. */
@Composable
private fun CurrencyStart(current: String, locale: Locale, onPick: (String) -> Unit, onBefore: () -> Unit, onNext: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val found = remember(query, locale) { currencies(query, locale) }
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.ground).navigationBarsPadding().imePadding()) {
        val room = maxHeight
        Column(Modifier.fillMaxSize()) {
            // With the letters open, or on a very low screen, the list needs the room more.
            OnTop {
                Column(Modifier.fillMaxWidth().background(colors.ground).statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(end = Side, top = 6.dp), Arrangement.End) { TextLink("I used it before", onClick = onBefore) }
                    if (room > 560.dp) CapToss(remember(current) { Money(current, locale) }, Modifier.padding(top = 4.dp).fillMaxWidth().height(minOf(room * 0.31f, 290.dp)), minOf(room * 0.155f, 136.dp))
                }
            }
            Text("What do you count in?", Modifier.padding(start = Side, end = Side, top = 20.dp).semantics { heading() }, style = Type.title)
            Text("Pick your own money, or play with bottle caps first.", Modifier.padding(start = Side, end = Side, top = 4.dp), colors.dim)
            NameField(query, "Search", Modifier.padding(start = Side, end = Side, top = 12.dp), R.drawable.ic_search) { query = it }
            LazyColumn(Modifier.weight(1f).padding(top = 6.dp)) {
                items(found, key = { it }) { code -> CurrencyRow(code, current, locale) { focus.clearFocus(); onPick(code) } }
                if (found.isEmpty()) item { Text("No currency by that name", Modifier.padding(Side, 16.dp), colors.dim) }
            }
            BigButton(if (current == Currencies.CAPS) "Count in bottle caps" else "Count in ${Currencies.name(current, locale)}", Modifier.padding(start = Side, end = Side, top = 10.dp, bottom = 14.dp), onClick = onNext)
        }
    }
}

@Composable
private fun CurrencyRow(code: String, current: String, locale: Locale, onClick: () -> Unit) {
    val money = remember(code) { Money(code) }
    Item({ Coin(money) }, Currencies.name(code, locale), if (code != Currencies.CAPS && money.symbol != code) code else "", tick = code == current, modifier = Modifier.semantics { selected = code == current }, onClick = onClick)
}

/** Another currency, later on. */
@Composable
fun CurrencyScreen(current: String, local: String?, locale: Locale = Locale.getDefault(), note: String? = null, onPick: (String) -> Unit, onClose: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = onClose)
    val found = remember(query, locale) { currencies(query, locale) }
    Column(Modifier.fillMaxSize().background(colors.ground).systemBarsPadding().imePadding().padding(top = 6.dp)) {
        IconButton(R.drawable.ic_back, "Back", Modifier.padding(start = 8.dp), onClick = onClose)
        Text("What do you count in?", Modifier.padding(start = Side, end = Side, top = 6.dp).semantics { heading() }, style = Type.title)
        if (note != null) Text(note, Modifier.padding(start = Side, end = Side, top = 4.dp), colors.dim)
        NameField(query, "Search", Modifier.padding(start = Side, end = Side, top = 14.dp), R.drawable.ic_search) { query = it }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            items(found, key = { it }) { code -> CurrencyRow(code, current, locale) { onPick(code) } }
            if (found.isEmpty()) item { Text("No currency by that name", Modifier.padding(Side, 16.dp), colors.dim) }
        }
    }
}
