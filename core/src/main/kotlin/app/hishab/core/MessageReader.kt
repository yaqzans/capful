package app.hishab.core

/** Reads what a bank or wallet texts after a payment. Works for the usual wordings, not for one bank or country. */
class MessageReader(private val book: Book, private val parser: Parser, private val people: Collection<String> = emptyList()) {
    /** [balance] is what the message says is left, if it does. */
    data class Read(val entry: Entry, val balance: Long?)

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
        val balance = value(find("bal(?:ance)?\\b[^\\d]{0,24}?$amount", line))
        val fee = value(find("(?:fee|charge)\\b[^\\d]{0,10}?$amount", line)) ?: 0
        // The first amount that is not the balance, a fee or a limit is what moved.
        val rest = line.replace(Regex("(?:bal(?:ance)?|fee|charge|limit)\\b[^\\d]{0,24}?$amount", RegexOption.IGNORE_CASE), " ")
        val moved = value(find(amount, rest))?.takeIf { it > 0 } ?: return null

        val account = account(sender, line)
        val cash = book.first(AccountType.CASH)?.id
        val said = { words: String -> find("\\b(?:$words)\\b", rest) != null }
        val entry = when {
            said("cash out|atm|withdrawn|withdrawal|withdrew") && cash != null && cash != account -> Entry(Kind.TRANSFER, moved, account, toAccount = cash, fee = fee)
            said("cash in|cash deposit") && cash != null && cash != account -> Entry(Kind.TRANSFER, moved, cash, toAccount = account)
            said("add money|added money") -> {
                val from = book.accounts.firstOrNull { it.id != account && it.type != AccountType.CASH && find("\\b${Regex.escape(it.name)}\\b", line) != null } ?: book.first(AccountType.BANK)
                if (from != null && from.id != account) Entry(Kind.TRANSFER, moved, from.id, toAccount = account, fee = fee) else Entry(Kind.INCOME, moved, account)
            }
            said(IN) && !said("payment to|paid to|sent to") -> {
                val who = name(rest, "from|by")
                val friend = people.find { it.equals(who, ignoreCase = true) }
                if (friend != null) Entry(Kind.REPAY, moved, account, person = friend) else Entry(Kind.INCOME, moved, account, note = who)
            }
            said(OUT) -> {
                val who = name(rest, "to|at|for")
                Entry(Kind.EXPENSE, moved + fee, account, category = parser.guess(who), note = who)
            }
            else -> return null
        }
        return Read(entry, balance)
    }

    private fun account(sender: String, line: String): Long {
        val own = book.accounts.filter { it.type != AccountType.CASH }.sortedByDescending { it.name.length }
        fun known(a: Account) = !a.name.equals("bank", true) && !a.name.equals("savings", true)
        return (own.find { known(it) && sender.contains(it.name, ignoreCase = true) }
            ?: own.find { known(it) && find("\\b${Regex.escape(it.name)}\\b", line) != null }
            // A wallet app writes, and theirs has no name of its own yet: that is the one.
            ?: own.find { it.name == PLAIN_WALLET && Parser.PLACE_NAMES[sender.trim().lowercase().replace("-", "")]?.type == AccountType.WALLET }
            ?: book.first(AccountType.BANK) ?: own.firstOrNull())?.id ?: book.usual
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
        private const val NOT_MONEY_MOVING = "\\b(?:otp|one[- ]time|verification|pin code|offer|discount|cashback up to|win|congratulations|failed|declined|unsuccessful|reversed|" +
            "will be|is due|due date|due on|statement|requested|request(?:s|ed)? (?:money|payment)|insufficient|pending|apply now|loan offer|minimum due)\\b|\\d+% off"
    }
}
