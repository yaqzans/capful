package app.hishab.core

/**
 * "Bought a chair 120, work will reimburse me": paid with one's own money, and somebody gives it back later. That is no
 * spending, it is owed. This finds who, and what is left of the sentence without it.
 */
internal object Repaid {
    /** [who] is null when nobody was named. With [they], it is a "he" who has to be somewhere in the rest. */
    class Found(val rest: String, val who: String?, val they: Boolean, val half: Boolean)

    private const val NAME = "(?:my |the |our )?\\p{L}[\\p{L}-]*(?-i: \\p{Lu}[\\p{L}-]*)?"
    private const val WHEN = "(?: (?:it|that|this|all|all of it|everything|for it|for that|for this|back|later|soon|then|today|tonight|tomorrow|next (?:week|month|year|time)|this (?:week|month)|at the end of the (?:week|month)|when (?:he|she|they) (?:can|has it|get paid|gets paid)|on \\p{L}+day|in (?:january|february|march|april|may|june|july|august|september|october|november|december)|after payday|for sure|thank god|though|tho|lol|btw))*"
    private const val WILL = "(?:'ll| will| wil| is going to| are going to|'s going to| is gonna| are gonna|'s gonna| gonna| going to|'s| is| are| has to| have to| should| promised to| said (?:he|she|they)(?:'ll| will)| wants to)?"
    private const val PAYS = "(?:repay(?:s|ing)?(?: me)?|reimburs(?:e|es|ing)(?: me)?|refund(?:s|ing)? me|pay(?:s|ing)? (?:me |it |that |this |all |half |for it |of it )*back|pay(?:s|ing)? me(?: for (?:it|this|that))?|giv(?:e|es|ing) (?:me )?(?:the money|it|that|the cash)(?: back)?(?: to me)?|send(?:s|ing)? me (?:the money|it))"
    private const val BEFORE = "(?:^|[,.;:]+ ?| (?:and|but|so|cos|cause|because|since) |(?<=[\\p{L}\\d]) )"
    private const val END = "[ .!]*$"
    private val I = RegexOption.IGNORE_CASE

    private val I_GET = Regex("$BEFORE(?:and |but |so )?i(?:'ll| will|'m going to|'m gonna| am going to| am gonna| should| can)? ?(?:get|be|am|getting|am getting|'m getting|expect|claim)(?: getting)? (?:(?:it|that|this|the money|all of it|everything|half of it) ?(?:all )?(?:back|repaid|reimbursed)?|repaid|reimbursed|refunded|paid back|paid for it|money back)$WHEN(?: (?:by|from) ($NAME))?$WHEN$END", I)
    private val BY = Regex("(?:$BEFORE|\\()(?:it |that |this )?(?:to be |gets? |getting |being |will be |'ll be |is )?(?:reimbursed|refunded|repaid|paid back|covered) by ($NAME)$WHEN\\)?$END", I)
    private val THEY_PAY = Regex("$BEFORE(?:and |but |so )?($NAME)$WILL ?$PAYS$WHEN(?: by ($NAME))?$END", I)
    /** "A burger for 300 that Ammu will pay for". Only what is still to come: "Ammu paid for it" is another story. */
    private val THEY_WILL = Regex("(?:$BEFORE|(?<=[\\p{L}\\d]) )(?:and |but |so |that |which )?($NAME)(?:'ll| will| is going to| are going to|'s going to| is gonna| gonna| going to|'s| is| has to| should| said (?:he|she|they)(?:'ll| will)| wants to) (?:pay|paying|cover|covering|handle|settle)(?: for)?(?: (?:it|that|this|them|those|the (?:whole )?(?:thing|bill)))?$WHEN$END", I)
    /** "Office lunch 250, the office pays". */
    private val THEY_DO = Regex("[,;.] ?(?:and |but )?((?:my |the |our )?(?:office|work|company|boss|job|client|landlord|school|university|insurance|employer))(?:'s| is)? (?:pays|paying|covers|covering|pays for (?:it|that|this|these))$WHEN$END", I)
    private val CLAIM = Regex("$BEFORE(?:and |but |so )?(?:i(?:'ll| will|'m going to| can| have to)? |will |to )?(?:claim|expense|bill) (?:it|that|this|them|everything)?(?: back)? ?(?:from|to|with|at) ($NAME)$WHEN$END", I)
    private val LOAN = Regex("$BEFORE(?:that|it|this)(?:'s| is| was|s) (?:a |just a |only a )?(?:loan|lent)(?: money)? (?:to|for) ($NAME)$END", I)
    private val SHARED = Regex("\\b(?:split|share|shared|equally|each|between us|both|third|quarter)\\b|\\bthey(?:'ll| will| all)? pay", I)
    private val THEY = setOf("he", "she", "they", "who", "him", "her", "hes", "shes", "he go", "she go")
    private val NOBODY = setOf("someone", "somebody", "they all", "sb")
    private val NOT_WHO = setOf("i", "we", "it", "that", "this", "you", "nobody", "and", "but", "so", "will", "is", "to", "just", "then", "go", "also", "card", "visa", "cash", "not", "never", "what", "which")

    fun find(text: String): Found? {
        val t = text.trim().replace('’', '\'')
        // Shared by several, or a part each: that is worked out elsewhere.
        if (SHARED.containsMatchIn(t)) return null
        for (r in listOf(I_GET, BY, CLAIM, LOAN, THEY_PAY, THEY_WILL, THEY_DO)) {
            val m = r.find(t) ?: continue
            // A sum in there says that only a part comes back, and that is read elsewhere.
            if (m.value.any(Char::isDigit)) continue
            var who = m.groupValues.drop(1).lastOrNull { it.isNotEmpty() }?.let { w -> Regex("^(?:my|the|our) ", I).replace(w, "").trim() }
            if (r === I_GET && m.groupValues[1].isEmpty() && !Regex("back|repaid|reimbursed|refunded|paid for it", I).containsMatchIn(m.value)) continue
            // "The money" and "it back" are nobody's name.
            val low = who?.lowercase()
            if (low in NOT_WHO) continue
            val they = low in THEY
            if (they || low in NOBODY) who = null
            return Found(t.substring(0, m.range.first).trim(' ', ',', '.', ';', ':', '(') , who?.replaceFirstChar(Char::uppercase), they, Regex("\\bhalf\\b", I).containsMatchIn(t))
        }
        return null
    }

    /** "Ammu will pay for the shirt", somewhere in a longer story: who, for what, and the story without it. */
    fun forOne(text: String): Triple<String, String, String>? = FOR_ONE.find(text)?.takeIf { it.groupValues[1].lowercase().let { w -> w !in NOT_WHO && w !in THEY } }?.let { m ->
        Triple(m.groupValues[1].replaceFirstChar(Char::uppercase), m.groupValues[2].lowercase(), text.removeRange(m.range).trim())
    }
    private val FOR_ONE = Regex("[,.;]? ?(?:and |but |so )?\\b(?:my |the )?(\\p{L}+)(?:'ll| will| is going to| is gonna| gonna| is) (?:pay|paying|cover|covering|repay|reimburse)(?: me)?(?: back)?(?: for)? the (\\p{L}{3,})(?= ?[,.;!]| and | then | but |$)", I)

    /** Whoever "he" is: a name that is known, or the one it was bought for. */
    fun named(rest: String, known: Collection<String>): String? =
        Regex("\\p{L}+").findAll(rest.replace(Regex("'s\\b"), "")).firstNotNullOfOrNull { m -> known.find { it.equals(m.value, true) } }
            ?: Regex("\\b(?:for|to) (?:my |the )?(\\p{L}{2,})", I).findAll(rest).map { it.groupValues[1] }.firstOrNull { it.lowercase() !in NO_NAMES }?.replaceFirstChar(Char::uppercase)

    /** "Headphones 80 for sam" is headphones, and "Rafi's medicine" is medicine. */
    fun without(rest: String, who: String): String {
        val n = Regex.escape(who)
        return rest.replace(Regex("\\b(?:for|to) (?:my |the )?$n\\b(?!')", I), " ").replace(Regex("\\b(?:my )?$n's ", I), "").replace(Regex(" {2,}"), " ").trim(' ', ',')
    }

    val NO_NAMES = setOf("his", "her", "their", "him", "them", "hes", "shes", "go", "the", "an", "all", "everyone", "everybody", "us", "it", "me", "that", "this", "work", "lunch", "dinner", "breakfast", "food", "a", "one", "two", "some", "school", "home")
}
