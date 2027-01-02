package app.hishab.core

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The wordings are made up after the usual ones. No real messages belong here. */
class MessageReaderTest {
    private val accounts = listOf(
        Account(1, "Cash", AccountType.CASH), Account(2, "Bank", AccountType.BANK), Account(3, "Savings", AccountType.SAVINGS), Account(4, "bKash", AccountType.WALLET),
    )

    private fun read(text: String, sender: String = "bKash", code: String = "BDT"): MessageReader.Read? {
        val book = Book(Money(code, Locale.US), accounts)
        return MessageReader(book, Parser(book), listOf("Sam")).read(text, sender)
    }

    @Test fun walletMessages() {
        assertEquals(
            MessageReader.Read(Entry(Kind.EXPENSE, 35_000, 4, category = Category.FOOD, note = "Shwapno"), 120_050),
            read("Payment Tk 350.00 to SHWAPNO successful. Ref 12. Fee Tk 0.00. Balance Tk 1,200.50. TrxID 8AB12CD at 01/01/2027 12:30"),
        )
        assertEquals(Entry(Kind.EXPENSE, 50_500, 4, note = ""), read("Send Money Tk 500.00 to 01700000000 successful. Ref 1. Fee Tk 5.00. Balance Tk 1,000.00. TrxID 8AB")!!.entry)
        assertEquals(Entry(Kind.TRANSFER, 200_000, 4, toAccount = 1, fee = 3_700), read("Cash Out Tk 2,000.00 to 01700000000 successful. Fee Tk 37.00. Balance Tk 100.00.")!!.entry)
        assertEquals("somebody sent it", Entry(Kind.INCOME, 100_000, 4), read("Cash In Tk 1,000.00 from 01700000000 successful. Fee Tk 0.00. Balance Tk 1,100.00.")!!.entry)
        assertEquals(Entry(Kind.INCOME, 100_000, 4, note = ""), read("You have received Tk 1,000.00 from 01700000000. Fee Tk 0.00. Balance Tk 2,000.00.")!!.entry)
        assertEquals(Entry(Kind.REPAY, 100_000, 4, person = "Sam"), read("You have received Tk 1,000.00 from SAM. Balance Tk 2,000.00.")!!.entry)
    }

    @Test fun bankMessages() {
        assertEquals(
            MessageReader.Read(Entry(Kind.EXPENSE, 1_249, 2, category = Category.FOOD, note = "Starbucks"), 98_010),
            read("Your card ending 1234 was charged $12.49 at STARBUCKS on 01/02. Available balance: $980.10", "MYBANK", "USD"),
        )
        assertEquals(Entry(Kind.INCOME, 250_000, 2), read("USD 2,500.00 credited to your a/c XX123 on 02-01-27. Avl Bal USD 3,000.00", "MYBANK", "USD")!!.entry)
        assertEquals(Entry(Kind.TRANSFER, 10_000, 2, toAccount = 1), read("Rs.100.00 withdrawn from ATM on 02-01-27. Avl Bal Rs.900", "MYBANK", "INR")!!.entry)
    }

    @Test fun capsTakeAnyCurrency() = assertEquals(35_000L, read("Payment Tk 350.00 to SHWAPNO successful.", code = Currencies.CAPS)!!.entry.amount)

    @Test fun everythingElseIsLeftAlone() {
        for (text in listOf(
            "Your OTP is 123456 for a payment of Tk 500.00", "Get 20% off when you pay Tk 500 today", "Payment of Tk 500.00 to SHOP failed",
            "Your bill of Tk 900.00 is due on 5 January", "See you at 5?", "Sam sent you a photo", "Payment successful", "Win Tk 5000 now", "$20.00 paid to Shop",
        )) assertNull(text, read(text))
    }

    /** The wallet has no name of its own yet, and its app writes. Its message is about the wallet, a bank's is about the bank. */
    @Test fun aWalletWithoutItsOwnName() {
        val book = Book(Money("BDT", Locale.US), accounts.map { if (it.id == 4L) it.copy(name = PLAIN_WALLET) else it })
        fun from(sender: String) = MessageReader(book, Parser(book), listOf("Sam")).read("Payment Tk 350.00 to SHWAPNO successful.", sender)!!.entry.account
        assertEquals(listOf(4L, 4L, 4L, 2L), listOf("bKash", "GCash", "M-PESA", "CITIBANK").map(::from))
    }

    @Test fun tellsMessagesFromTyping() {
        assertEquals(true, MessageReader.looksLikeOne("Payment Tk 35.00 to STARBUCKS successful. Balance Tk 120.00"))
        for (typed in listOf("coffee 5", "120 dinner paypal split with sam, ali and maya", "bus 3, coffee 5, lunch 12, tea 2, water 1, snacks 4")) assertEquals(false, MessageReader.looksLikeOne(typed))
    }
}
