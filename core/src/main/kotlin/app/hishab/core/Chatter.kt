package app.hishab.core

/**
 * People tell more than what they paid: "woke up late so I took a cab for 13, skipped breakfast". This leaves the part that is
 * about money, so that what was bought is a cab, and not a morning.
 */
internal object Chatter {
    private val I = RegexOption.IGNORE_CASE
    /** Where one part of a sentence ends and another begins. */
    private val CUT = Regex(
        ",\\s+(?:and |but |so |because )*|\\s+(?:so|but|because|cause|cuz|cos|while|although|though|until|till)\\s+(?=\\p{L})|\\s+and (?=(?:i|we|my|he|she|they|it|then|the|got|finally|am|is|was)\\b)|\\s+which (?=(?:was|is|were|felt|took|i)\\b)|\\s+since (?=(?:i|we|it|the|my)\\b)|" +
            "\\s+(?=(?:i|we) (?:got|bought|paid|took|grabbed|had|spent|picked|ordered)\\b)", I,
    )
    /** An aside about somebody, and debts that are none. */
    private val ASIDE = Regex(",? who (?:was|is|were|has|had|just|always|lives|works) [^,\\d]{2,50},|\\b(?:the |my )?\\p{L}+ (?:owes?|owed) (?:me |us )?nothing\\b[^,.\\d]*[,.]?|\\bi (?:owe|owed) (?:him|her|them|\\p{L}+) nothing\\b[^,.\\d]*[,.]?|,? which i paid (?:for )?myself\\b", I)
    /** A part without a sum may still say who, how, when or how many. Then it stays. */
    private val TELLS = Regex(
        "\\b(?:each|apiece|half|halves|third|split|shar(?:e|ed|ing)|back|owes?|owed|owing|tip|both|all|everything|rest|remaining|cash|cards?|bank|wallet|pocket|savings|account|credit|debit|visa|yesterday|ago|last|monday|tuesday|wednesday|thursday|friday|saturday|sunday|" +
            "treat|on me|loan|lent|lend|lending|borrow\\w*|repay\\w*|reimburs\\w*|refund\\w*|return\\w*|give|gave|paid|pays?|paying|cover\\w*|from|half price|discount|off|twice|double|same|total|altogether|salary|wage|withdr\\w*|transfer\\w*|moved|change)\\b", I,
    )

    /** The same without the small talk, or null when there is none. [names] are the places people keep money in, in small letters. */
    fun without(text: String, names: List<String>): String? {
        val plain = ASIDE.replace(text, ", ").replace(Regex("\\s*,\\s*(?:,\\s*)+"), ", ").trim(' ', ',')
        val parts = mutableListOf<String>(); val links = mutableListOf<String>(); var at = 0
        for (m in CUT.findAll(plain)) { if (m.range.first <= at && at > 0 || m.range.first == 0) continue; parts += plain.substring(at, m.range.first); links += m.value; at = m.range.last + 1 }
        parts += plain.substring(at)
        // What was bought may stand in a part without a sum: "had my hair done, 28". The network knows which words that is.
        val things = Roles.learned?.things(plain).orEmpty().filter { it.third > 0.3 }
        if (things.isEmpty()) return null
        val starts = parts.indices.map { i -> (0 until i).sumOf { parts[it].length + links[it].length } }
        val kept = parts.indices.filter { i -> things.any { it.first >= starts[i] && it.first < starts[i] + parts[i].length } || Telling.priced(parts[i]) || TELLS.containsMatchIn(parts[i]) || parts[i].lowercase().let { p -> names.any { " $it " in " $p " } } }
        if (kept.size == parts.size && plain.length == text.trim(' ', ',').length || kept.none { Telling.priced(parts[it]) }) return null
        val out = StringBuilder()
        kept.forEachIndexed { n, i -> if (n > 0) out.append(if (kept[n - 1] == i - 1) links[i - 1] else ", "); out.append(parts[i].trim()) }
        return out.toString().trim(' ', ',', '.')
    }
}
