package app.hishab.core

/** Reads what a bank or wallet texts after a payment. Works for the usual wordings, not for one bank or country. */
class MessageReader(private val book: Book, private val parser: Parser, private val people: Collection<String> = emptyList()) {
    /** [balance] is what the message says is left, if it does. */
    data class Read(val entry: Entry, val balance: Long?) {
        /** What moved, without the fee. And whether the message named the place, or it was only the likeliest one. */
        var moved: Long = entry.amount; internal set
        var sure: Boolean = true; internal set
    }

    private val money = book.money

    /** Someone counting in caps still gets messages in real money, so then any currency will do. */
    private val unit: String = (
        if (money.code == Currencies.CAPS) Currencies.codes.flatMap { listOf(it, Currencies.symbols[it].orEmpty()) } + LOCAL.values.flatten()
        else listOf(money.code, money.symbol) + LOCAL[money.code].orEmpty()
        ).filter { it.isNotBlank() }.distinct().sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    private val amount = "(?:(?<![A-Za-z])(?:$unit)\\.?\\s?([\\d][\\d,.]*\\d|\\d)|(?<![\\w.,])([\\d][\\d,.]*\\d|\\d)\\s?(?:$unit)(?![A-Za-z]))"

    private fun find(pattern: String, text: String) = Regex(pattern, RegexOption.IGNORE_CASE).find(text)
    private fun value(match: MatchResult?): Long? = match?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.let(money::parse)

    fun read(text: String, sender: String = ""): Read? {
        val line = Money.latinDigits(text).replace(Regex("\\s+"), " ")
        if (find(NOT_MONEY_MOVING, line) != null) return null
        val balance = value(find("$BALANCE$amount", line)) ?: value(find("$amount$IS_LEFT", line))
        val fee = value(find("\\b(?:fee|charge)\\b[^\\d]{0,10}?$amount", line)) ?: 0
        // The first amount that is not the balance, a fee or a limit is what moved.
        val rest = listOf("$BALANCE$amount", "$amount$IS_LEFT", "\\b(?:fee|charge|vat|limit)\\b[^\\d]{0,24}?$amount").fold(line) { t, r -> t.replace(Regex(r, RegexOption.IGNORE_CASE), " ") }
        val moved = value(find(amount, rest))?.takeIf { it > 0 } ?: return null

        val to = ownPlace("to|into|towards", line, sender); val from = ownPlace("from|via", line, sender)
        val out = Regex("\\b(?:$OUT)\\b", RegexOption.IGNORE_CASE).containsMatchIn(rest) && to != null
        val named = named(sender, line, if (out) to else from)
        val account = named ?: book.first(AccountType.BANK)?.id ?: book.accounts.filter { it.type != AccountType.CASH }.maxByOrNull { it.name.length }?.id ?: book.usual
        val cash = book.first(AccountType.CASH)?.id
        val said = { words: String -> find("\\b(?:$words)\\b", rest) != null }
        val entry = when {
            said("cash out|atm|withdrawn|withdrawal|withdrew") && cash != null && cash != account -> Entry(Kind.TRANSFER, moved, account, toAccount = cash, fee = fee)
            // A wallet calls it "cash in" when anybody puts money on it, also a brother. Only a number or a name says so, and then it isn't the owner's own cash.
            said("cash in") -> Entry(Kind.INCOME, moved, account, note = name(rest, "from|by"))
            said("cash deposit") && cash != null && cash != account -> Entry(Kind.TRANSFER, moved, cash, toAccount = account)
            said("add money|added money") -> {
                val from = book.accounts.firstOrNull { it.id != account && it.type != AccountType.CASH && find("\\b${Regex.escape(it.name)}\\b", line) != null } ?: book.first(AccountType.BANK)
                if (from != null && from.id != account) Entry(Kind.TRANSFER, moved, from.id, toAccount = account, fee = fee) else Entry(Kind.INCOME, moved, account)
            }
            said(IN) && !said("payment to|paid to|sent to") && from != null && from != account -> Entry(Kind.TRANSFER, moved, from, toAccount = account)
            said(IN) && !said("payment to|paid to|sent to") -> {
                val who = name(rest, "from|by")
                val friend = people.find { it.equals(who, ignoreCase = true) }
                if (friend != null) Entry(Kind.REPAY, moved, account, person = friend) else Entry(Kind.INCOME, moved, account, note = who)
            }
            // "500 sent to bKash", says the bank: it is still theirs, only somewhere else.
            out && to != account -> Entry(Kind.TRANSFER, moved, account, toAccount = to, fee = fee)
            said(OUT) -> {
                val who = name(rest, "to|at|for")
                Entry(Kind.EXPENSE, moved + fee, account, category = parser.guess(who), note = who)
            }
            else -> return null
        }
        return Read(entry, balance).also { it.moved = moved; it.sure = named != null }
    }

    /** A place of the owner's own that the money went to or came from: by its name, or the only wallet when it is a wallet. Not the one that writes. */
    private fun ownPlace(before: String, line: String, sender: String): Long? {
        val own = book.accounts.filter { it.type != AccountType.CASH && !it.name.equals("bank", true) && !it.name.equals("savings", true) && !sender.contains(it.name, true) }.sortedByDescending { it.name.length }
        fun after(name: String) = find("\\b(?:$before) (?:your |my |the )?${Regex.escape(name)}\\b", line) != null
        return (own.find { after(it.name) } ?: own.filter { it.type == AccountType.WALLET }.singleOrNull()?.takeIf { w -> w.name == PLAIN_WALLET && Parser.placeNamed(sender)?.type != AccountType.WALLET && Parser.PLACE_NAMES.any { (k, p) -> p.type == AccountType.WALLET && after(k) } })?.id
    }

    /** Whose message it is. [other] is where the money went to or came from, so that isn't it. */
    private fun named(sender: String, line: String, other: Long?): Long? {
        val own = book.accounts.filter { it.type != AccountType.CASH }.sortedByDescending { it.name.length }
        fun known(a: Account) = !a.name.equals("bank", true) && !a.name.equals("savings", true)
        return (own.find { known(it) && sender.contains(it.name, ignoreCase = true) }
            ?: own.find { known(it) && it.id != other && find("\\b${Regex.escape(it.name)}\\b", line) != null }
            // A wallet app writes, and theirs has no name of its own yet: that is the one.
            ?: own.find { it.name == PLAIN_WALLET && Parser.PLACE_NAMES[sender.trim().lowercase().replace("-", "")]?.type == AccountType.WALLET }
            )?.id
    }

    /** "to SHWAPNO successful" is Shwapno. A bare phone number is nobody the owner would recognise. */
    private fun name(line: String, before: String): String {
        val found = Regex("\\b(?:$before)\\s+(.+?)(?=\\s+(?:is|was|has|on|at|for|from|via|using|successful|successfully|completed|ref|trxid|txn|with|by|dated)\\b|[.,;:]\\s|[.,;]?$)", RegexOption.IGNORE_CASE)
            .findAll(line).map { it.groupValues[1].trim(' ', '.', ',', '*') }
            .firstOrNull { n -> n.count { it.isLetter() } >= 3 && n.length <= 40 && !Regex("^(your|a/?c|acct|account|card|you)\\b.*", RegexOption.IGNORE_CASE).matches(n) } ?: return ""
        return if (found.none { it.isLowerCase() }) found.lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else found
    }

    companion object {
        /** Long and full of bank words. Such a text must never be split up into expenses, balance and all. */
        fun looksLikeOne(text: String): Boolean =
            text.length > 40 && Regex("\\b(?:bal|balance|trxid|txn|a/c|acct|card ending|ref|otp|successful|debited|credited)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)

        private val LOCAL = mapOf("BDT" to listOf("Tk", "BDT", "Taka"), "INR" to listOf("Rs", "INR"), "PKR" to listOf("Rs"), "NPR" to listOf("Rs"), "LKR" to listOf("Rs"), "KES" to listOf("Ksh"), "NGN" to listOf("NGN", "N"))
        private const val IN = "received|credited|deposited|refund|refunded|salary|credit of"
        private const val OUT = "paid|payment|debited|spent|purchase|purchased|sent|send money|charged|transferred|transfer|recharge|used at|debit of|bought"
        /** Up to the sum that is left, past the number of the account, but not into another sentence or something that was bought. */
        private const val BALANCE = "\\bbal(?:ance)?\\b(?:(?!\\b(?:paid|spent|debited|credited|purchased?|received|sent|payment|withdrawn|transferred)\\b|[.;] )[\\s\\S]){0,60}?"
        private const val IS_LEFT = "\\s(?:is|remains|remaining|left|available)\\b"
        private const val NOT_MONEY_MOVING = "\\b(?:otp|one[- ]time|verification|pin code|offer|discount|cashback up to|win|congratulations|failed|declined|unsuccessful|reversed|" +
            "will be|is due|due date|due on|statement|requested|request(?:s|ed)? (?:money|payment)|insufficient|pending|apply now|loan offer|minimum due)\\b|\\d+% off"
    }
}
