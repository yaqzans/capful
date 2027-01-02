package app.hishab.core

import java.time.LocalDate

enum class AccountType {
    CASH, BANK, SAVINGS, WALLET,

    /** A credit card. Its balance is below zero while something is owed on it. */
    CREDIT,

    /** A pot of other people's money, such as prizes to hand out. Never part of the total. */
    HELD,

    /** Gold, or something else that is worth money. It counts, but nobody pays with it. */
    THING;

    /** Whether everyday things are paid from here. */
    val spendable: Boolean get() = this != SAVINGS && this != THING && this != HELD
}

/** What a wallet app is called until someone gives it its own name. No brands to pick from: they would make this an app for one country. */
const val PLAIN_WALLET = "Mobile wallet"

/** Somewhere money is kept. People name their own: "bKash", "PayPal", "Holiday jar". */
data class Account(val id: Long, val name: String, val type: AccountType)

/**
 * What spending was for. Eight are there from the start, and people open their own: "Pets", "School", "Boat".
 * One of their own is written down with its name and picture in it, so an entry can always say what it was, also in a backup.
 */
class Category private constructor(val name: String, val label: String, /** The picture of one that was added. */ val sign: String? = null) {
    val own get() = sign != null

    /** What it counts as. Food that was renamed "Meals" is still food to everything that has to know. */
    val base: Category get() = if (sign == null) this else entries.find { it.name.lowercase() == sign } ?: this

    override fun equals(other: Any?) = other is Category && other.name == name
    override fun hashCode() = name.hashCode()
    override fun toString() = name

    companion object {
        val FOOD = Category("FOOD", "Food")
        val TRANSPORT = Category("TRANSPORT", "Transportation")
        val SHOPPING = Category("SHOPPING", "Shopping")
        val BILLS = Category("BILLS", "Bills")
        val HEALTH = Category("HEALTH", "Health")
        val FUN = Category("FUN", "Fun")
        val GIVING = Category("GIVING", "Giving")
        val OTHER = Category("OTHER", "Other")

        /** The ones that are always there. */
        val entries = listOf(FOOD, TRANSPORT, SHOPPING, BILLS, HEALTH, FUN, GIVING, OTHER)

        fun own(label: String, sign: String) = label.replace(Regex("[|\\n\\t#]"), " ").trim().let { Category("+$sign|$it", it, sign) }

        /** From how it was written down. */
        fun valueOf(name: String): Category =
            entries.find { it.name == name } ?: if (name.startsWith("+") && '|' in name) own(name.substringAfter('|'), name.substring(1).substringBefore('|')) else OTHER
    }
}

/** A section somebody opened, and the words that belong in it. */
data class OwnSection(val kind: Category, val words: List<String> = emptyList())

enum class Kind {
    /** Money already in an account when it was added to the app. */
    OPENING,

    /** Money someone already owed at setup. It was never part of the total. */
    OLD_LOAN,

    /** Money the owner already owed. No account changes when it is written down, only when it is paid back. */
    OLD_DEBT,
    EXPENSE,
    INCOME,
    TRANSFER,
    LEND,
    REPAY,

    /** Gap found when counting an account. [Entry.amount] is negative if money was missing. */
    CORRECTION,

    /**
     * Other people's money coming into a pot, and going out to someone. [Entry.account] is the pot. With a [Entry.toAccount] the
     * other side is a place of the owner's own: where it went, or where it came from. The total changes, but like a loan it is
     * neither income nor spending.
     */
    HELD_IN,
    HELD_OUT,

    /** From one pot ([Entry.account]) to another ([Entry.toAccount]). Nothing of the owner's changes. */
    HELD_MOVE,

    /** A loan that will never come back. [Entry.fee] is the part that was once in the total, so it is spending now. */
    GIVE_UP,

    /** Money someone lent the owner, and money going back to them. Neither income nor spending. */
    BORROW,
    PAY_BACK,
}

/** One thing that happened to the money. Amounts are whole minor units (cents, paisa, yen). */
data class Entry(
    val kind: Kind,
    val amount: Long,
    val account: Long,
    /** Destination of a TRANSFER, and the other side when held money moves. */
    val toAccount: Long? = null,
    /** Taken from [account] on top of a TRANSFER. This part is spending. */
    val fee: Long = 0,
    /** What others gave back for a group EXPENSE, and where it went. For held money it is the own place it went [through]. */
    val paidBack: Long = 0,
    val paidBackAccount: Long? = null,
    val category: Category? = null,
    val person: String? = null,
    val note: String = "",
    val at: Long = 0,
    val id: Long = 0,
    /** The owner said which account it was, so it teaches more than a guess nobody corrected. */
    val picked: Boolean = false,
    /** How much of what changed in the own places belongs to others. Worked out by [Ledger.settle], never stored. */
    val theirs: Long = 0,
) {
    /** Other people's money that came into or left one of the owner's own places, like their wallet, instead of being kept apart. */
    val through: Long? get() = if ((kind == Kind.HELD_IN || kind == Kind.HELD_OUT) && toAccount == null) paidBackAccount else null

    /** How much each account gained or lost. */
    val movements: Map<Long, Long>
        get() {
            val m = mutableMapOf<Long, Long>()
            fun move(account: Long, minor: Long) {
                if (minor != 0L) m[account] = (m[account] ?: 0) + minor
            }
            when (kind) {
                Kind.OLD_LOAN, Kind.OLD_DEBT, Kind.HELD_MOVE, Kind.GIVE_UP -> Unit
                Kind.HELD_IN -> { toAccount?.let { move(it, -amount) }; through?.let { move(it, amount) } }
                Kind.HELD_OUT -> { toAccount?.let { move(it, amount) }; through?.let { move(it, -amount) } }
                Kind.OPENING, Kind.INCOME, Kind.REPAY, Kind.CORRECTION, Kind.BORROW -> move(account, amount)
                Kind.LEND, Kind.PAY_BACK -> move(account, -amount)
                Kind.EXPENSE -> {
                    move(account, -amount)
                    move(paidBackAccount ?: account, paidBack)
                }
                Kind.TRANSFER -> {
                    move(account, -amount - fee)
                    move(toAccount ?: account, amount)
                }
            }
            return m
        }

    /** How much each pot of other people's money gained or lost. */
    val heldMoves: Map<Long, Long>
        get() = when (kind) {
            Kind.HELD_IN -> mapOf(account to amount)
            Kind.HELD_OUT -> mapOf(account to -amount)
            Kind.HELD_MOVE -> if (toAccount == null || toAccount == account) emptyMap() else mapOf(account to -amount, toAccount to amount)
            else -> emptyMap()
        }

    val heldChange: Long get() = heldMoves.values.sum()

    /** Only about other people's money: nothing of the owner's own changed, so it stays out of their history and their days. */
    val aside: Boolean get() = heldMoves.isNotEmpty() && movements.isEmpty()

    /** What changed for the owner. Other people's money passing through is not theirs. */
    val totalChange: Long get() = movements.values.sum() - theirs

    val spending: Long
        get() = when (kind) {
            Kind.EXPENSE -> maxOf(0, amount - paidBack)
            Kind.TRANSFER, Kind.GIVE_UP -> fee
            Kind.CORRECTION -> maxOf(0, -amount)
            else -> 0
        }
}

enum class Every(val label: String) { WEEK("week"), MONTH("month"), YEAR("year") }

/** Something paid again and again, like rent or Netflix. [day] is the day of the month it belongs to, so the 31st survives February. */
data class Bill(
    val name: String,
    val amount: Long,
    val account: Long,
    val category: Category?,
    val every: Every,
    val next: LocalDate,
    val day: Int = next.dayOfMonth,
    val id: Long = 0,
) {
    val following: LocalDate
        get() = when (every) {
            Every.WEEK -> next.plusWeeks(1)
            Every.MONTH -> next.plusMonths(1)
            Every.YEAR -> next.plusYears(1)
        }.let { if (every == Every.WEEK) it else it.withDayOfMonth(minOf(day, it.lengthOfMonth())) }

    val perMonth: Long
        get() = when (every) {
            Every.WEEK -> amount * 52 / 12
            Every.MONTH -> amount
            Every.YEAR -> amount / 12
        }

    fun paid() = copy(next = following)
}

/** What the user taught the app about a word or phrase by correcting it. */
data class Learned(val category: Category? = null, val account: Long? = null)

/** The currency and accounts everything else is read and written with. */
data class Book(val money: Money, val accounts: List<Account>, /** Other people's money. */ val pots: List<Account> = emptyList(), /** What the owner says they usually pay with. */ val main: Long? = null, /** Places no longer used. Only their names still matter. */ val closed: List<Account> = emptyList(),
    /** Sections the owner opened or renamed. */ val sections: List<OwnSection> = emptyList(), /** The ones from the start that they don't want. */ val without: Set<Category> = emptySet()) {
    /** Money going from one place to another, whether they are the owner's own or hold other people's money. */
    fun move(amount: Long, from: Long, to: Long): Entry {
        val (out, into) = listOf(from, to).map { id -> pots.any { it.id == id } }
        return when {
            out && into -> Entry(Kind.HELD_MOVE, amount, from, toAccount = to, picked = true)
            out -> Entry(Kind.HELD_OUT, amount, from, toAccount = to, picked = true)
            into -> Entry(Kind.HELD_IN, amount, to, toAccount = from, picked = true)
            else -> Entry(Kind.TRANSFER, amount, from, toAccount = to, picked = true)
        }
    }

    /** From where to where, for anything that moved between two places. */
    fun ends(e: Entry): Pair<Long, Long>? = e.toAccount?.let { if (e.kind == Kind.HELD_IN) it to e.account else e.account to it }

    /** Every section there is now, in the order they are offered. */
    val kinds: List<Category> by lazy {
        val renamed = sections.map { it.kind }.filter { it.base != it }
        (Category.entries - Category.OTHER).mapNotNull { k -> renamed.find { it.base == k } ?: k.takeIf { it !in without } } + sections.map { it.kind }.filter { it.base == it } + (renamed.find { it.base == Category.OTHER } ?: Category.OTHER)
    }

    /** The section that stands for [kind] now, or null when the owner has none for it. */
    fun now(kind: Category?): Category? = if (kind == null || kind.own) kind else sections.find { it.kind.base == kind && it.kind != kind }?.kind ?: kind.takeIf { it !in without }

    /** "transport", "pets" or "eating out", the way somebody would say it. */
    fun kindNamed(name: String): Category? {
        val n = name.trim().lowercase()
        fun same(label: String) = label.lowercase().let { it == n || it == n.removeSuffix("s") || it + "s" == n }
        return kinds.find { same(it.label) } ?: Ready.find(n)?.let { r -> sections.find { it.kind.label.equals(r.name, true) || it.kind.sign == r.sign }?.kind }
            // What it was called until version 1.4, and what else people say. A section of their own with that name comes first.
            ?: if (n in setOf("travel", "travelling", "traveling", "transport", "transports")) now(Category.TRANSPORT) else null
    }

    fun name(id: Long?) = (accounts + pots + closed).find { it.id == id }?.name ?: "Cash"
    fun first(type: AccountType) = accounts.firstOrNull { it.type == type }

    /** Where money comes from when nobody says. */
    val usual: Long get() = main?.takeIf { id -> accounts.any { it.id == id } } ?: (first(AccountType.CASH) ?: accounts.firstOrNull())?.id ?: 0

    /** Notes and coins, for "took out 100". */
    val cash: Long get() = first(AccountType.CASH)?.id ?: usual
}
