package app.hishab.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import java.util.Currency
import java.util.Locale

/**
 * Reads and writes amounts of one currency.
 *
 * [scale] is how many decimals amounts are stored with. It only ever grows, so
 * switching to a currency without cents and back again loses nothing.
 */
class Money(val code: String, private val locale: Locale = Locale.US, scale: Int = 0) {
    private val caps = code == Currencies.CAPS
    val digits: Int = if (caps) 2 else Currency.getInstance(code).defaultFractionDigits.coerceAtLeast(0)
    val scale: Int = maxOf(scale, digits)
    val symbol: String = if (caps) "caps" else Currencies.symbols[code] ?: code
    /** "5 caps", but "$5". */
    val symbolAfter: Boolean get() = caps
    private val marks = DecimalFormatSymbols.getInstance(locale)
    private val decimalComma = marks.decimalSeparator == ','
    val decimal: Char = if (decimalComma) ',' else '.'
    private val group: String = marks.groupingSeparator.toString()
    /** One whole dollar, taka or cap, as stored. */
    val one: Long = BigDecimal.ONE.movePointRight(this.scale).toLong()
    private val prefix = if (caps) "" else if (symbol.last().isLetter()) "$symbol\u00A0" else symbol

    override fun equals(other: Any?) = other is Money && other.code == code && other.decimal == decimal && other.scale == scale
    override fun hashCode() = code.hashCode()

    /** Reads "1,200", "1.200,50" or "$30". Returns null if it is not an amount. */
    fun parse(text: String): Long? = if (isSum(text)) text.split('+').filter { it.isNotEmpty() }.mapNotNull(::parse).sum().takeIf { it <= MAX.toLong() } else number(latinDigits(text).replace(symbol, "").replace(Regex("[\\s\u00A0\u202F']"), ""))?.let(::toMinor)

    fun toMinor(amount: BigDecimal): Long? {
        val minor = amount.setScale(digits, RoundingMode.HALF_UP).movePointRight(scale)
        return if (minor > MAX) null else minor.toLong()
    }

    /** Works out whether each comma or dot groups thousands or starts the decimals. */
    fun number(text: String): BigDecimal? {
        if (!text.matches(Regex("[\\d.,]*\\d[.,]?"))) return null
        val t = text.trimEnd('.', ',')
        val dots = t.count { it == '.' }
        val commas = t.count { it == ',' }
        val last = t.indexOfLast { it == '.' || it == ',' }
        val decimalAt = when {
            last < 0 -> null
            dots > 0 && commas > 0 -> last
            dots + commas > 1 -> null
            t.length - last - 1 != 3 -> last
            t[last] == ',' -> last.takeIf { decimalComma && digits == 3 }
            else -> last.takeUnless { decimalComma && digits != 3 }
        }
        val whole = t.substring(0, decimalAt ?: t.length).filter { it.isDigit() }
        val part = decimalAt?.let { t.substring(it + 1) }.orEmpty()
        return "${whole.ifEmpty { "0" }}.${part.ifEmpty { "0" }}".toBigDecimalOrNull()
    }

    fun format(minor: Long): String {
        val number = plain(minor)
        return (if (minor < 0) "−" else "") + prefix + number + if (caps) (if (number == "1") "\u00A0cap" else "\u00A0caps") else ""
    }

    /** Just the number, without a sign or symbol, for screens that draw those themselves. */
    fun plain(minor: Long): String {
        val text = BigDecimal(kotlin.math.abs(minor)).movePointLeft(scale).setScale(digits, RoundingMode.HALF_UP).toPlainString()
        val part = text.substringAfter('.', "").takeUnless { p -> p.all { it == '0' } }
        return grouped(text.substringBefore('.')) + (part?.let { "$decimal$it" } ?: "")
    }

    fun formatSigned(minor: Long): String = (if (minor > 0) "+" else "") + format(minor)

    /** Shows a half-typed amount, like "1,200.", without changing what was typed. */
    fun typed(text: String): String {
        if (isSum(text)) return plain(parse(text) ?: 0)
        val whole = text.substringBefore(decimal).ifEmpty { "0" }
        return grouped(whole) + if (decimal in text) decimal + text.substringAfter(decimal) else ""
    }

    /** What the number pad would hold for this amount. */
    fun toTyped(minor: Long): String = plain(minor).replace(group, "")

    /** The amount on the number pad after pressing a digit or the decimal mark. */
    fun press(text: String, key: Char): String {
        // "12 + 8 + 5": each part is typed like an amount of its own.
        if (key == '+') return if (text.isEmpty() || text.last() == '+' || text.length > 40) text else "$text+"
        if (isSum(text)) return text.substringBeforeLast('+') + "+" + press(text.substringAfterLast('+'), key)
        val part = text.substringAfter(decimal, "")
        return when {
            key == decimal -> if (digits == 0 || decimal in text) text else text.ifEmpty { "0" } + key
            decimal in text && part.length >= digits -> text
            decimal !in text && text.length >= 12 -> text
            text == "0" -> key.toString()
            else -> text + key
        }
    }

    /** Several amounts being added up on the number pad. */
    fun isSum(text: String) = text.firstOrNull()?.isDigit() == true && '+' in text

    /** The parts of a sum, to show under what they add up to. */
    fun parts(text: String): String? = if (isSum(text)) text.split('+').joinToString(" + ") { if (it.isEmpty()) "" else typed(it) }.trimEnd() else null

    private fun grouped(whole: String): String {
        val head = whole.dropLast(3)
        if (head.isEmpty()) return whole
        val size = if (code in Currencies.groupedByTwo) 2 else 3
        return head.reversed().chunked(size).joinToString(group.reversed()).reversed() + group + whole.takeLast(3)
    }

    companion object {
        private val MAX = BigDecimal(1_000_000_000_000_000L)

        /** Digits from any script become 0-9. */
        fun latinDigits(text: String): String = text.map { c ->
            when {
                c in '0'..'9' -> c
                c.isDigit() -> '0' + Character.digit(c, 10)
                c == '٫' -> '.'
                c == '٬' -> ','
                else -> c
            }
        }.joinToString("")
    }
}

object Currencies {
    /** Bottle caps: what everyone counts in until they pick something else. */
    const val CAPS = "CAPS"

    /** Roughly how many make up the price of a cup of coffee divided by four, in round numbers: only for examples that should look right. */
    private val SMALL = mapOf(
        "ALL" to 100, "AMD" to 500, "AOA" to 1000, "ARS" to 1000, "BDT" to 50, "BIF" to 2000, "CDF" to 2000, "CLP" to 1000, "COP" to 4000, "CRC" to 500, "CZK" to 20, "DJF" to 200, "DOP" to 50, "DZD" to 100, "EGP" to 50, "ETB" to 100,
        "GMD" to 50, "GNF" to 10000, "GYD" to 200, "HTG" to 100, "HUF" to 400, "IDR" to 10000, "INR" to 50, "IQD" to 1000, "IRR" to 100000, "ISK" to 100, "JMD" to 200, "JPY" to 100, "KES" to 100, "KGS" to 50, "KHR" to 4000, "KMF" to 500, "KPW" to 1000, "KRW" to 1000, "KZT" to 500,
        "LAK" to 20000, "LBP" to 100000, "LKR" to 200, "LRD" to 200, "MGA" to 5000, "MKD" to 50, "MMK" to 2000, "MNT" to 2000, "MUR" to 50, "MWK" to 2000, "MZN" to 50, "NGN" to 1000, "NIO" to 40, "NPR" to 100, "PHP" to 50, "PKR" to 200, "PYG" to 5000, "RSD" to 100, "RUB" to 100, "RWF" to 1000,
        "SDG" to 500, "SOS" to 500, "SSP" to 1000, "SYP" to 10000, "THB" to 20, "TWD" to 20, "TZS" to 2000, "UGX" to 4000, "UYU" to 50, "UZS" to 10000, "VND" to 20000, "VUV" to 100, "XAF" to 500, "XOF" to 500, "XPF" to 100, "YER" to 200, "ZMW" to 20, "ZAR" to 10, "MXN" to 10, "TRY" to 20, "UAH" to 20,
        "SEK" to 10, "NOK" to 10, "DKK" to 5, "HKD" to 5, "CNY" to 5, "PLN" to 4, "BRL" to 5, "MAD" to 10, "AFN" to 50, "NAD" to 10, "LSL" to 10, "SZL" to 10, "BWP" to 10, "SCR" to 10, "MVR" to 10, "MDL" to 10, "GHS" to 10, "ERN" to 10, "CUP" to 50, "CVE" to 100, "BTN" to 50, "HNL" to 20, "GTQ" to 5, "STN" to 20, "SRD" to 20, "MRU" to 40, "TTD" to 5,
    )
    fun everyday(code: String): Int = SMALL[code] ?: 1

    /** Bottle caps, then currencies in use today. */
    val codes: List<String> = (
        "CAPS AED AFN ALL AMD AOA ARS AUD AWG AZN BAM BBD BDT BHD BIF BMD BND BOB BRL BSD BTN BWP BYN BZD CAD CDF CHF " +
            "CLP CNY COP CRC CUP CVE CZK DJF DKK DOP DZD EGP ERN ETB EUR FJD FKP GBP GEL GHS GIP GMD GNF GTQ GYD HKD " +
            "HNL HTG HUF IDR INR IQD IRR ISK JMD JOD JPY KES KGS KHR KMF KPW KRW KWD KYD KZT LAK LBP LKR LRD LSL LYD " +
            "MAD MDL MGA MKD MMK MNT MOP MRU MUR MVR MWK MXN MYR MZN NAD NGN NIO NOK NPR NZD OMR PAB PEN PGK PHP PKR " +
            "PLN PYG QAR RON RSD RUB RWF SAR SBD SCR SDG SEK SGD SHP SOS SRD SSP STN SYP SZL THB TJS TMT TND TOP TRY " +
            "TTD TWD TZS UAH UGX USD UYU UZS VES VND VUV WST XAF XCD XOF XPF YER ZAR ZMW"
        ).split(" ")

    /** The money somebody means: "euros", "BDT", "japanese yen", "bottle caps". Null when it isn't one, or could be several. */
    fun said(name: String): String? {
        val n = name.lowercase().trim().removePrefix("the ")
        if (n.uppercase() in codes) return n.uppercase()
        SHORT[n]?.let { return it }
        val one = n.removeSuffix("s")
        return codes.filter { it != CAPS }.map { it to name(it, java.util.Locale.ENGLISH).lowercase() }.let { all -> all.filter { it.second == n || it.second == one }.ifEmpty { if (one.length < 4) emptyList() else all.filter { (_, w) -> one.split(" ").all { p -> p in w } } } }.singleOrNull()?.first
    }
    private val SHORT = mapOf("cap" to CAPS, "caps" to CAPS, "bottle caps" to CAPS, "dollar" to "USD", "dollars" to "USD", "usd" to "USD", "euro" to "EUR", "euros" to "EUR", "pound" to "GBP", "pounds" to "GBP", "quid" to "GBP", "yen" to "JPY", "rupee" to "INR", "rupees" to "INR", "taka" to "BDT", "yuan" to "CNY", "won" to "KRW", "peso" to "MXN", "pesos" to "MXN", "naira" to "NGN", "ringgit" to "MYR", "baht" to "THB", "rand" to "ZAR", "francs" to "CHF", "dirhams" to "AED", "dirham" to "AED", "riyal" to "SAR", "riyals" to "SAR", "real" to "BRL", "reais" to "BRL", "lira" to "TRY", "ruble" to "RUB", "rubles" to "RUB", "shillings" to "KES")

    internal val symbols: Map<String, String> = buildMap {
        "ARS AUD BBD BMD BND BSD BZD CAD CLP COP CUP DOP FJD GYD HKD JMD KYD LRD MXN NAD NZD SBD SGD SRD TTD TWD USD UYU XCD"
            .split(" ").forEach { put(it, "$") }
        "GBP FKP GIP SHP".split(" ").forEach { put(it, "£") }
        "JPY CNY".split(" ").forEach { put(it, "¥") }
        "DKK ISK NOK SEK".split(" ").forEach { put(it, "kr") }
        "PKR NPR LKR MUR SCR".split(" ").forEach { put(it, "Rs") }
        putAll(
            mapOf(
                "EUR" to "€", "INR" to "₹", "BDT" to "৳", "KRW" to "₩", "KPW" to "₩", "VND" to "₫", "PHP" to "₱",
                "THB" to "฿", "TRY" to "₺", "RUB" to "₽", "UAH" to "₴", "NGN" to "₦", "GHS" to "₵", "KZT" to "₸",
                "GEL" to "₾", "AMD" to "֏", "AZN" to "₼", "MNT" to "₮", "LAK" to "₭", "KHR" to "៛", "CRC" to "₡",
                "PYG" to "₲", "BRL" to "R$", "ZAR" to "R", "PLN" to "zł", "CZK" to "Kč", "HUF" to "Ft", "RON" to "lei",
                "IDR" to "Rp", "MYR" to "RM", "KES" to "KSh", "TZS" to "TSh", "UGX" to "USh",
            ),
        )
    }

    /** 1,20,000 instead of 120,000. */
    internal val groupedByTwo = setOf("BDT", "INR", "PKR", "NPR")

    fun name(code: String, locale: Locale): String =
        if (code == CAPS) "Bottle caps" else Currency.getInstance(code).getDisplayName(locale)

    /** The currency of a country like "BD", if it is one of [codes]. */
    fun of(country: String): String? =
        runCatching { Currency.getInstance(Locale.Builder().setRegion(country).build())?.currencyCode }.getOrNull()?.takeIf { it in codes }

    /** A believable small price, for examples. */
    fun example(code: String): String = when (code) {
        "BDT", "INR", "PKR", "NPR", "LKR", "PHP", "THB", "RUB", "EGP", "KES", "TWD", "CZK" -> "80"
        "JPY", "KRW", "HUF", "CLP", "NGN", "ISK", "KZT", "ARS" -> "900"
        "IDR", "VND", "COP", "UZS", "LAK", "MMK", "KHR", "IRR", "TZS", "UGX", "PYG", "LBP", "SYP" -> "20000"
        else -> "5"
    }
}
