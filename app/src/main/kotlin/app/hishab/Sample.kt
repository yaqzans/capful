package app.hishab

import app.hishab.core.Account
import app.hishab.core.AccountType
import app.hishab.core.Bill
import app.hishab.core.Book
import app.hishab.core.Category
import app.hishab.core.Currencies
import app.hishab.core.Entry
import app.hishab.core.Every
import app.hishab.core.Kind
import app.hishab.core.Money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Somebody's last five weeks, all made up, in whatever money was chosen. The tour runs on it, and it is never saved anywhere. */
internal object Sample {
    const val CASH = 1L; const val BANK = 2L; const val SAVINGS = 3L; const val WALLET = 4L; const val GOLD = 5L; const val CARD = 6L
    private val places = listOf(
        Account(CASH, "Cash", AccountType.CASH), Account(BANK, "Bank", AccountType.BANK), Account(SAVINGS, "Savings", AccountType.SAVINGS),
        Account(WALLET, app.hishab.WALLET, AccountType.WALLET), Account(GOLD, "Gold", AccountType.THING), Account(CARD, "Credit card", AccountType.CREDIT),
    )

    /** [n] of about a dollar, in the smallest unit of [money]. */
    fun of(money: Money, n: Number): Long = Math.round(n.toDouble() * Currencies.everyday(money.code)) * money.one

    fun state(money: Money, zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now(), more: List<Entry> = emptyList()): HomeState {
        val today = now.atZone(zone).toLocalDate()
        fun at(ago: Int, hour: Int) = minOf(today.minusDays(ago.toLong()).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli(), now.toEpochMilli())
        var id = 0L
        val all = mutableListOf<Entry>()
        fun add(e: Entry) { all += e.copy(id = ++id, picked = true) }
        fun buy(ago: Int, hour: Int, n: Number, from: Long, kind: Category, what: String) = add(Entry(Kind.EXPENSE, of(money, n), from, category = kind, note = what, at = at(ago, hour)))
        for ((place, n) in listOf(CASH to 260, BANK to 2900, SAVINGS to 900, WALLET to 240, GOLD to 1200)) add(Entry(Kind.OPENING, of(money, n), place, at = at(36, 7)))
        for (d in 35 downTo 0) {
            val weekday = today.minusDays(d.toLong()).dayOfWeek.value
            if (weekday <= 5) buy(d, 8, 2, CASH, Category.TRANSPORT, "bus")
            if (d % 3 != 1) buy(d, 10, 4, CASH, Category.FOOD, "coffee")
            if (weekday <= 5) buy(d, 13, 8 + d % 4, CASH, Category.FOOD, "lunch")
            if (weekday == 6) buy(d, 17, 48 + d % 9, BANK, Category.FOOD, "groceries")
            if (weekday == 5 && d > 0) buy(d, 20, 19 + d % 5, WALLET, Category.FOOD, "pizza")
        }
        buy(31, 9, 620, BANK, Category.BILLS, "rent"); buy(27, 9, 15, CARD, Category.BILLS, "Netflix"); buy(24, 18, 62, CARD, Category.SHOPPING, "sneakers")
        buy(20, 19, 36, WALLET, Category.FUN, "concert"); buy(16, 12, 24, CASH, Category.HEALTH, "medicine"); buy(12, 16, 45, BANK, Category.SHOPPING, "headphones")
        buy(9, 19, 24, WALLET, Category.FUN, "cinema"); buy(6, 15, 30, CASH, Category.GIVING, "birthday gift"); buy(3, 20, 38, CARD, Category.FOOD, "sushi")
        add(Entry(Kind.INCOME, of(money, 1900), BANK, note = "salary", at = at(22, 9)))
        add(Entry(Kind.INCOME, of(money, 120), WALLET, note = "sold my old phone", at = at(14, 15)))
        for (d in listOf(29, 15, 4)) add(Entry(Kind.TRANSFER, of(money, 150), BANK, toAccount = CASH, at = at(d, 11)))
        add(Entry(Kind.TRANSFER, of(money, 200), BANK, toAccount = SAVINGS, at = at(21, 10))); add(Entry(Kind.TRANSFER, of(money, 80), BANK, toAccount = SAVINGS, at = at(7, 10)))
        add(Entry(Kind.LEND, of(money, 40), CASH, person = "Sam", at = at(8, 18))); add(Entry(Kind.LEND, of(money, 25), CASH, person = "Maya", at = at(2, 21)))
        add(Entry(Kind.BORROW, of(money, 60), CASH, person = "Leo", at = at(11, 12)))
        more.forEach { add(it.copy(at = now.toEpochMilli())) }
        fun next(day: Int): LocalDate = today.withDayOfMonth(day).let { if (it > today) it else it.plusMonths(1) }
        return HomeState.of(
            Book(money, places), all.sortedBy { it.at }, emptyMap(), now, zone,
            bills = listOf(Bill("Rent", of(money, 620), BANK, Category.BILLS, Every.MONTH, next(1), id = 1), Bill("Netflix", of(money, 15), CARD, Category.BILLS, Every.MONTH, next(5), id = 2), Bill("Internet", of(money, 35), BANK, Category.BILLS, Every.MONTH, next(12), id = 3)),
        )
    }
}
