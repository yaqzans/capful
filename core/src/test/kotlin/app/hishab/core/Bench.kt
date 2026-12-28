package app.hishab.core

import java.io.File
import java.time.LocalDate
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Scores the understanding against a public set of expense messages. The set has no licence, so it
 * isn't in the project: tools/README.md says how to get it. Without it this does nothing.
 */
class Bench {
    private val home = File(System.getProperty("user.home"), ".cache/hishab-train")
    private val accounts = listOf(
        Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "PayPal", AccountType.WALLET), Account(4, "Credit card", AccountType.CREDIT),
        Account(5, "Apple Pay", AccountType.WALLET), Account(6, "Google Pay", AccountType.WALLET), Account(7, "Bit", AccountType.WALLET),
    )
    private val kinds = mapOf(
        "food_and_drink" to "FOOD", "groceries" to "FOOD", "transportation" to "TRANSPORT", "transport" to "TRANSPORT", "travel" to "TRANSPORT", "fuel" to "TRANSPORT", "entertainment" to "FUN", "health" to "HEALTH", "healthcare" to "HEALTH",
        "shopping" to "SHOPPING", "electronics" to "SHOPPING", "clothing" to "SHOPPING", "gifts" to "GIVING", "bills" to "BILLS", "utilities" to "BILLS", "home" to "SHOPPING BILLS", "books_and_education" to "SHOPPING BILLS",
        "education" to "BILLS SHOPPING", "beauty" to "HEALTH SHOPPING", "personal_care" to "HEALTH SHOPPING", "subscriptions" to "BILLS FUN", "fitness" to "HEALTH", "sports" to "FUN HEALTH SHOPPING", "charity" to "GIVING",
    )

    @Test fun publicSet() {
        val file = File(home, "bench.tsv")
        assumeTrue(file.exists())
        val parser = Parser(Book(Money("USD", Locale.US), accounts))
        var all = 0; var sums = 0; var counted = 0; var named = 0; var account = 0; var kinded = 0; var kind = 0; var none = 0; var wrongKind = 0
        val out = StringBuilder()
        for (line in file.readLines()) {
            val (text, amounts, method, categories) = line.split("\t")
            all++
            val r = parser.parse(text, LocalDate.of(2026, 12, 23))
            val e = (r as? ParseResult.Ok)?.entries.orEmpty()
            val total = amounts.split("|").sumOf { it.toBigDecimal() }.movePointRight(2).toLong()
            val right = e.sumOf { it.amount } == total && e.all { it.kind == Kind.EXPENSE }
            if (right) sums++
            if (e.size == amounts.split("|").size) counted++
            val wanted = when (method) { "cash" -> 1L; "credit_card", "card" -> 4L; "debit_card", "bank_transfer" -> 2L; "paypal" -> 3L; "apple_pay" -> 5L; "google_pay" -> 6L; "bit" -> 7L; else -> null }
            var bad = !right
            if (wanted != null && right) { named++; if (e.all { it.account == wanted || method == "credit_card" && it.account == 2L }) account++ else bad = true }
            val c = categories.split("|").distinct().singleOrNull()?.let(kinds::get)
            if (c != null && right) {
                kinded++
                val got = e.map { it.category }.distinct().singleOrNull()
                when { got == null -> { none++; bad = true }; got.name in c -> kind++; else -> { wrongKind++; bad = true } }
            }
            if (bad) out.append("${if (!right) "AMOUNT " else if (wanted != null && e.none { it.account == wanted }) "PLACE " else "KIND "}$text\n   wanted $amounts $method $categories\n   got    ${if (r is ParseResult.Ok) e.joinToString(" + ") { "${it.kind} ${it.amount / 100.0} ${accounts.find { a -> a.id == it.account }?.name} ${it.category} “${it.note}”" } else r}\n")
        }
        val score = "all $all, amounts right $sums, same number of things $counted, account right $account of $named, kind right $kind of $kinded (none $none, wrong $wrongKind)\n"
        File(home, "bench.out").writeText(score + out)
        println(score)
    }
}
