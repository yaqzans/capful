package app.hishab.core

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** One payment told more than once is one, two equal ones are two. The wordings are made up after the usual ones. */
class TwiceTest {
    private val accounts = listOf(Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(4, "bKash", AccountType.WALLET))
    private val book = Book(Money("BDT", Locale.US), accounts); private val reader = MessageReader(book, Parser(book), listOf("Sam"))
    private val entries = mutableListOf<Entry>(); private var seen = emptyList<Twice.Seen>(); private var time = 1_000_000_000L; private var ids = 0L
    private fun own(w: String) = w.isBlank() || accounts.any { it.type != AccountType.CASH && w.contains(it.name, true) } || Parser.isMoneyPlace(w)

    /** What the app does with a message. True when it is written down as something new. */
    private fun hear(source: String, text: String, after: Long = 1): Boolean {
        time += after * 1_000
        val read = reader.read(text, source.substringAfter(':')) ?: return false; val (ref, mark) = Twice.reference(text) to Twice.mark(text)
        val v = Twice.judge(read, source, ref, mark, time, entries, seen, ::own)
        val id = when (v) { Twice.Verdict.New -> { entries += read.entry.copy(id = ++ids, at = time); ids }; is Twice.Verdict.Same -> { v.better?.let { b -> entries[entries.indexOfFirst { it.id == b.id }] = b }; v.entry } }
        // Kept and read again, as it is on the phone.
        seen = Twice.read(Twice.write(seen + Twice.Seen(time, source, ref, mark, id, read.moved, read.balance, read.sure), time))
        return v == Twice.Verdict.New
    }
    private fun hand(e: Entry) { time += 1_000; entries += e.copy(id = ++ids, at = time) }
    private fun total(account: Long) = entries.sumOf { it.movements[account] ?: 0 } / 100
    private fun spent() = entries.sumOf { it.spending } / 100
    private fun fresh() { entries.clear(); seen = emptyList(); time += 86_400_000L * 9 }

    @Test fun theBankTextsAndItsAppShowsIt() {
        hear("sms:citybank", "Tk 250.00 spent at SHWAPNO on 29-12-26. Avl Bal Tk 9,750.00"); assertEquals(false, hear("app:com.city.touch", "You paid BDT 250.00 to SHWAPNO", 0))
        assertEquals(listOf(-250L, 250L), listOf(total(2), spent()))
        // The other way round, and later.
        fresh(); hear("app:com.city.touch", "You paid BDT 250.00 to SHWAPNO"); assertEquals(false, hear("sms:citybank", "Tk 250.00 spent at SHWAPNO on 29-12-26. Avl Bal Tk 9,750.00", 20 * 60)); assertEquals(250L, spent())
        // The very same text twice, also much later.
        assertEquals(false, hear("sms:citybank", "Tk 250.00 spent at SHWAPNO on 29-12-26. Avl Bal Tk 9,750.00", 6 * 3600)); assertEquals(1, entries.size)
    }

    @Test fun twoRidesForTheSamePrice() {
        for (n in 1..2) { assertEquals("ride $n", true, hear("sms:citybank", "Tk 20.00 paid to METRO. Avl Bal Tk ${1000 - n * 20}.00", 600)); assertEquals(false, hear("app:com.city.touch", "You paid BDT 20.00 to METRO", 2)) }
        assertEquals(listOf(2L, 40L), listOf(entries.size.toLong(), spent()))
        // Within a minute, and only the number tells them apart.
        fresh(); assertEquals(true, hear("sms:bKash", "Payment Tk 20.00 to METRO successful. TrxID 8AB12CD001")); assertEquals(true, hear("sms:bKash", "Payment Tk 20.00 to METRO successful. TrxID 8AB12CD002", 15)); assertEquals(false, hear("app:com.bkash", "Payment of Tk 20.00 to METRO done. TrxID 8AB12CD001", 5))
        assertEquals(40L, spent())
        // An app that says the same again in other words, at once.
        fresh(); hear("app:com.city.touch", "You paid BDT 20.00 to METRO"); assertEquals(false, hear("app:com.city.touch", "Payment successful: BDT 20.00 paid to METRO", 3))
    }

    /** First what was bought, and then what is left. Only the first is a payment, whatever numbers are in the second. */
    @Test fun purchaseAndThenBalance() {
        val bought = listOf("Purchase of BDT 250.00 at SHWAPNO with your card ending 1234 on 29-DEC-26.", "BDT 250.00 has been debited from A/C ***1234 for POS purchase at SHWAPNO.", "Dear Customer, Tk 250.00 spent at SHWAPNO using card 4321**1234.")
        val left = listOf("Your A/C balance is Tk 9,750.00 now.", "Balance of A/C ***1234 is Tk 9,750.00 as of 29/12/26 14:05.", "Dear Customer, available balance in your account no 1234567 is BDT 9,750.00.", "Tk 9,750.00 is available in your A/C ***1234.",
            "Your A/C ***1234 balance is BDT 9,750.00 after purchase of BDT 250.00.", "After payment of Tk 250.00 the current balance of A/C ***1234 is Tk 9,750.00", "Avl bal after transaction: BDT 9,750.00. Purchase BDT 250.00.", "A/C ***1234 debited BDT 250.00. Bal BDT 9,750.00.")
        for (a in bought) for (b in left) for (late in listOf(3L, 240L)) { fresh(); assertEquals(a, true, hear("sms:citybank", a)); assertEquals("$a / $b", false, hear("sms:citybank", b, late)); assertEquals("$a / $b", listOf(1L, 250L, -250L), listOf(entries.size.toLong(), spent(), total(2))) }
        // The balance first is no payment either.
        for (b in left.take(4)) { fresh(); assertEquals(b, false, hear("sms:citybank", b)); assertEquals(b, 0, entries.size) }
        // Two purchases, each with its own balance after it.
        fresh(); hear("sms:citybank", bought[0]); hear("sms:citybank", left[4], 5); assertEquals(true, hear("sms:citybank", bought[0].replace("29-DEC", "30-DEC"), 900)); hear("sms:citybank", "Your A/C ***1234 balance is BDT 9,500.00 after purchase of BDT 250.00.", 5); assertEquals(500L, spent())
    }

    /** The way the two big wallets write, line by line or all in one, and their apps next to it. */
    @Test fun walletsWithTheirApps() {
        fun one(source: String, text: String) { fresh(); assertEquals(text, true, hear(source, text)) }
        one("sms:Nagad", "Payment to 'SHWAPNO' is Successful.\nAmount: Tk 250.00\nTxnID: 71ABCD23\nBalance: Tk 1,750.00\n29/12/2026 14:05"); assertEquals(false, hear("app:com.konasl.nagad", "Payment successful. Tk 250.00 paid to SHWAPNO. TxnID: 71ABCD23")); assertEquals(250L, spent())
        one("sms:bKash", "Payment Tk 250.00 to SHWAPNO successful. Ref 1. Fee Tk 0.00. Balance Tk 1,750.00. TrxID 8AB12CD001 at 29/12/2026 14:05"); assertEquals(false, hear("app:com.bKash.customerapp", "Payment of Tk 250.00 to SHWAPNO is successful", 2)); assertEquals(false, hear("sms:bKash", "Your bKash account balance is Tk 1,750.00", 30)); assertEquals(listOf(-250L, 250L), listOf(total(4), spent()))
        one("sms:bKash", "Send Money Tk 500.00 to 01700000000 successful. Fee Tk 5.00. Balance Tk 1,000.00. TrxID 8AB12CD003"); assertEquals(false, hear("app:com.bKash.customerapp", "Send Money of Tk 500.00 to 01700000000 is successful", 2)); assertEquals(505L, spent())
        one("sms:bKash", "Mobile Recharge Tk 100.00 to 01700000000 successful. Balance Tk 900.00. TrxID 8AB12CD004"); assertEquals(100L, spent())
        // What says that nothing has moved yet, or never will.
        for (t in listOf("Your OTP for payment of Tk 250.00 is 123456", "Payment of Tk 250.00 to SHWAPNO failed", "Pay Tk 250.00 bill before 30/12, it is due", "Get Tk 50 cashback offer on payment", "Your bKash account balance is Tk 1,750.00")) { fresh(); assertEquals(t, false, hear("sms:bKash", t)); assertEquals(t, 0, entries.size) }
    }

    @Test fun fromTheBankIntoTheWallet() {
        val bank = "Tk 500.00 debited from your A/C and sent to bKash. Avl Bal Tk 9,500.00"; val plain = "Your A/C was debited by Tk 500.00. Avl Bal Tk 9,500.00"
        val wallet = "Add Money Tk 500.00 from Bank successful. Balance Tk 700.00. TrxID 9AB12CD001"; val got = "You have received Tk 500.00 from CITY BANK. Balance Tk 700.00. TrxID 9AB12CD001"
        for ((a, b) in listOf(bank to wallet, wallet to bank, plain to wallet, wallet to plain, plain to got, got to plain, bank to got, got to bank)) {
            fresh(); hear(if ("A/C" in a) "sms:citybank" else "sms:bKash", a); hear(if ("A/C" in b) "sms:citybank" else "sms:bKash", b, 4)
            assertEquals("$a / $b", listOf(1L, -500L, 500L, 0L), listOf(entries.size.toLong(), total(2), total(4), spent()))
        }
        // Money from a friend is no move of one's own.
        fresh(); hear("sms:citybank", plain); assertEquals(true, hear("sms:bKash", "You have received Tk 500.00 from SAM. Balance Tk 700.00.", 60)); assertEquals(2, entries.size)
    }

    @Test fun whatWasTyped() {
        // Typed first: the message knows where it came from.
        hand(Entry(Kind.EXPENSE, 25_000, 1, category = Category.FOOD, note = "groceries")); assertEquals(false, hear("sms:citybank", "Tk 250.00 spent at SHWAPNO. Avl Bal Tk 9,750.00", 300)); assertEquals(listOf(0L, -250L), listOf(total(1), total(2))); assertEquals("groceries", entries.single().note)
        // Said to be cash, or something else altogether: that is another one.
        fresh(); hand(Entry(Kind.EXPENSE, 25_000, 1, category = Category.FOOD, note = "groceries", picked = true)); assertEquals(true, hear("sms:citybank", "Tk 250.00 spent at SHWAPNO. Avl Bal Tk 9,750.00", 300))
        fresh(); hand(Entry(Kind.EXPENSE, 2_000, 1, category = Category.FOOD, note = "tea")); assertEquals(true, hear("sms:citybank", "Tk 20.00 paid to METRO. Avl Bal Tk 980.00", 300))
        // The message first, and then typed.
        fresh(); hear("sms:citybank", "Tk 250.00 spent at SHWAPNO. Avl Bal Tk 9,750.00"); hand(Entry(Kind.EXPENSE, 25_000, 1, category = Category.FOOD, note = "groceries")); assertEquals(1L.let { entries[0].id }, Twice.toldBefore(entries[1], entries, seen, time)!!.id)
        assertEquals(null, Twice.toldBefore(entries[1].copy(amount = 26_000), entries, seen, time)); assertEquals(null, Twice.toldBefore(entries[1].copy(picked = true), entries, seen, time))
    }

    @Test fun numbersOfPayments() {
        for ((text, ref) in listOf("TrxID 8AB12CD001 at 12:30" to "8AB12CD001", "Txn ID: ab99887766" to "AB99887766", "Ref no 123456789012" to "123456789012", "Ref lunch. Balance" to "", "Reference: rent money" to "", "UTR 412345678901" to "412345678901", "Ref 12. TrxID 9ZZ11YY22" to "9ZZ11YY22")) assertEquals(text, ref, Twice.reference(text))
        val e = Entry(Kind.TRANSFER, 500, 2, toAccount = 4, fee = 5, note = "a & b=c \t é", category = Category.FOOD, person = "Sam", at = 9, id = 3, picked = true); assertEquals(e, Twice.unpack(Twice.pack(e))); assertEquals(null, Twice.unpack("x"))
    }
}
