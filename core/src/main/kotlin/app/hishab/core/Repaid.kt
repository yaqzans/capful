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
    /** "A burger for 300 that Nina will pay for". Only what is still to come: "Nina paid for it" is another story. */
    private val THEY_WILL = Regex("(?:$BEFORE|(?<=[\\p{L}\\d]) )(?:and |but |so |that |which )?($NAME)(?:'ll| will| is going to| are going to|'s going to| is gonna| gonna| going to|'s| is| has to| should| said (?:he|she|they)(?:'ll| will)| wants to) (?:pay|paying|cover|covering|handle|settle)(?: for)?(?: (?:it|that|this|them|those|the (?:whole )?(?:thing|bill)))?$WHEN$END", I)
    /** "Office lunch 250, the office pays". */
    private val THEY_DO = Regex("[,;.] ?(?:and |but )?((?:my |the |our )?(?:office|work|company|boss|job|client|landlord|school|university|insurance|employer))(?:'s| is)? (?:pays|paying|covers|covering|pays for (?:it|that|this|these))$WHEN$END", I)
    private val CLAIM = Regex("$BEFORE(?:and |but |so )?(?:i(?:'ll| will|'m going to| can| have to)? |will |to )?(?:claim|expense|bill) (?:it|that|this|them|everything)?(?: back)? ?(?:from|to|with|at) ($NAME)$WHEN$END", I)
    private val LOAN = Regex("$BEFORE(?:that|it|this)(?:'s| is| was|s) (?:a |just a |only a )?(?:loan|lent)(?: money)? (?:to|for) ($NAME)$END", I)
    private val SHARED = Regex("\\b(?:split|share|shared|equally|each|between us|both|third|quarter)\\b|\\bthey(?:'ll| will| all)? pay", I)
    private val THEY = setOf("he", "she", "they", "who", "him", "her", "hes", "shes", "he go", "she go")
    private val NOBODY = setOf("someone", "somebody", "they all", "sb")
    private val NOT_WHO = setOf("i", "we", "it", "that", "this", "you", "nobody", "and", "but", "so", "will", "is", "to", "just", "then", "go", "also", "card", "visa", "cash", "not", "never", "what", "which")

    /**
     * The many ways of saying it, brought to one: what it was first, and then "Nina will pay me back". [known] are the people that are
     * on the list. A sentence that says nothing of the sort comes back as it was.
     */
    fun tidy(text: String, known: Collection<String>, place: (String) -> Boolean = { false }): String {
        if (text.length > 220 || text.none(Char::isDigit)) return text
        // Mine and theirs in one breath: that is worked out further on, from the words as they are.
        if (Regex(" for me\\b.* for ", I).containsMatchIn(text)) return text
        var t = text.replace('’', '\'')
        for ((from, to) in SLIPS) t = from.replace(t, to)
        // "Sams ticket", when there is a Sam.
        for (k in known) if (k.length > 2 && !k.endsWith("s", true) && t.contains(k + "s ", true)) t = Regex("\\b(${Regex.escape(k)})s (?=\\p{L})", I).replace(t, "$1's ")
        t = t.replace(Regex(" in advance\\b", I), "")
        fun person(w: String) = w.lowercase().let { l -> known.any { it.equals(l, true) } || l in ROLES }
        // "Sam covered my dinner 18, i'll pay him back": the last part is what it means anyway.
        THEY_PAID.matchEntire(t)?.let { return it.groupValues[1].trim() }
        for ((from, to) in WAYS) from.matchEntire(t)?.let { m ->
            val new = Regex("\\$(\\d)").replace(to) { m.groupValues[it.groupValues[1].toInt()] }.trim()
            // Nobody borrows from their own savings.
            if (FROM.find(new)?.let { place(it.groupValues[1]) } != true) return new
        }
        // "Nina will pay me back (for) the 500 meds i bought"
        FIRST.matchEntire(t)?.let { m ->
            val (who, a, x, y, b) = m.destructured; val sum = a.ifEmpty { b }; val thing = x.ifEmpty { y }.replace(BOUGHT, "").trim()
            if (sum.isNotEmpty() && thing.isNotEmpty() && who.lowercase() !in NOT_WHO && who.lowercase() !in THEY) return "$thing $sum, $who will pay me back"
        }
        COVERED.matchEntire(t)?.let { m -> val (who, what, sum) = m.destructured; if (person(who) || who[0].isUpperCase() || t.contains("'s", true)) return "$what $sum, ${who.replaceFirstChar(Char::uppercase)} will pay me back" }
        for (r in ENDS) r.find(t)?.let { m ->
            val who = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: return@let
            val rest = t.substring(0, m.range.first).trim(' ', ',', ';')
            if (rest.none(Char::isDigit) || who.lowercase() in NOT_WHO || who.lowercase() in POSSESSIVE) return@let
            // "Karim store, will pay later" is what I still have to pay.
            if (r === ENDS[0] && !Regex("\\b(?:me|back|money|it|cash|return\\p{L}*|reimburs\\p{L}*|refund\\p{L}*)\\b", I).containsMatchIn(m.value) && !person(who) && who.lowercase() !in THEY) return@let
            if (who.lowercase() in THEY) return "$rest, $who will pay me back"
            // "On" and "pays" say it only about somebody who is known: "dinner 40 on friday" is about a day.
            if (r in SURE_WHO && !person(who)) return@let
            return "$rest, $who will pay me back"
        }
        return t
    }

    /**
     * Sentences in which only one of several things is paid back, taken apart so that each says one thing: "coffee 5 and sam's coffee 4
     * which he'll pay back", "meds 500 ammu will pay me back and lunch 9". Null for all others.
     */
    fun apart(text: String, known: Collection<String>, name: (String) -> Boolean = { w -> known.any { it.equals(w, true) } }, place: (String) -> Boolean = { false }): List<String>? {
        (passed(text, known, name) ?: fromPlace(text, name, place))?.let { return it }
        if (text.length > 260 || text.count(Char::isDigit) < 2) return null
        var t = text.trim().replace('’', '\'')
        for ((from, to) in SLIPS) t = from.replace(t, to)
        EACH_OWES.matchEntire(t)?.let { m ->
            val names = m.groupValues[1].split(Regex(",? and |, ?", I)).filter { it.isNotBlank() }
            if (names.size > 1 && names.all { n -> known(n, known) != null || n[0].isUpperCase() || ' ' !in n }) return names.map { "lent $it ${m.groupValues[2]}${m.groupValues[3]}" }
        }
        HIS_OWN.matchEntire(t)?.let { m ->
            val (count, what, price, who) = m.destructured
            val n = count.toIntOrNull() ?: listOf("two", "three", "four", "five", "six").indexOf(count.lowercase()).let { if (it < 0) return null else it + 2 }
            val each = price.replace(",", "").toBigDecimalOrNull() ?: return null
            if (n in 2..12) return listOf("$what ${(each * (n - 1).toBigDecimal()).toPlainString()}", "lent $who $price for $what")
        }
        FOR_ME.matchEntire(t)?.let { m -> val (what, mine, theirs, who) = m.destructured; return listOf("$what $mine", "lent $who $theirs for ${what.replace(Regex("^(?:bought|got|paid for) ", I), "")}") }
        MIDDLE.matchEntire(t)?.let { m -> val (one, back, rest) = m.destructured; if (one.count { it == ' ' } < 9 && SUMS.findAll(one).count() == 1) return listOf("$one $back", rest) }
        LAST.matchEntire(t)?.let { m -> val (first, last, back) = m.destructured; if (SUMS.findAll(last).count() == 1) return listOf(first, "$last $back".let { l -> OWNER.find(last)?.let { o -> known(o.groupValues[1], known) }?.let { who -> "${last.replace(OWNER, "").trim()}, $who will pay me back" } ?: l }) }
        return null
    }
    /** "Took 10 from John to pay Jack": one is owed more now, the other less. Whether each of them is a [name] decides it: rent is nobody. */
    private fun passed(text: String, known: Collection<String>, name: (String) -> Boolean): List<String>? {
        if (text.length > 160 || text.none(Char::isDigit) || !PAYING.containsMatchIn(text)) return null
        val t = text.trim().trimEnd('.', '!').replace('’', '\'')
        val who = "(?:my )?(?:" + (known.filter { ' ' in it }.map(Regex::escape) + "\\p{L}[\\p{L}-]+").joinToString("|") + ")"
        val sum = "(\\p{Sc}?\\d[\\d.,]*(?: ?(?:bucks|dollars|euros|pounds|caps|taka|rupees|tk))?)"
        val pay = "(?:pay(?: off)?|paid(?: off)?|give|gave|repay|repaid|return|returned|settle(?: up)? with|settled(?: up)? with|send|sent|clear|cleared)(?: (?:it|that|all of it|the money|this))?(?: (?:back to|back|to|off))?"
        val rest = "(?:'s (?:money|debt|loan))?(?: (?:back|off|with it|with that|for me|(?:his|her|their) money|(?:what|that|which) i (?:owe|owed)(?: (?:him|her|them))?|i (?:owe|owed)(?: (?:him|her|them))?))*"
        val get = "(?:took|take|borrowed|borrow|got|used|loaned|had)(?: a loan of)?"
        fun read(p: String, a: Int, b: Int, s: Int): List<String>? = Regex(p, I).matchEntire(t)?.groupValues?.let { g ->
            val (from, to) = g[a] to g[b]; fun bare(w: String) = w.replace(Regex("^my ", I), "")
            if (bare(from).equals(bare(to), true) || !name(bare(from)) || !name(bare(to))) null else listOf("borrowed ${g[s]} from $from", "paid $to back ${g[s]}")
        }
        return read("(?:i )?(?:just |also )?$get $sum (?:from|off|of) ($who),? (?:and |then |and then |so i could |so i can |in order )?(?:i )?(?:to )?(?:have to )?$pay ($who)$rest", 2, 3, 1)
            ?: read("($who) (?:gave|lent|loaned|sent|handed) me $sum,? (?:and |then |so i could |so i can )?(?:i )?(?:to )?$pay ($who)$rest", 1, 3, 2)
            ?: read("($who) (?:paid|gave|sent|repaid)(?: back)?(?: for me)? ($who)(?: back)?(?: the)? $sum (?:for me|on my behalf|(?:that |which |what )?i (?:owe|owed)(?: (?:him|her|them))?)", 1, 2, 3)
            ?: read("($who) (?:paid|gave|sent)(?: back)?(?: the)? $sum to ($who) (?:for me|on my behalf|(?:that |which |what )?i (?:owe|owed)(?: (?:him|her|them))?)", 1, 3, 2)
            ?: read("(?:i )?(?:paid|gave|repaid|sent)(?: back)? ($who)(?: back)? $sum,? (?:and |but )?(?:with |using |from )?(?:the |some )?(?:money |cash )?(?:that |which )?(?:i |it )?(?:was |is )?(?:borrowed|took|got|loaned)(?: it| that)?(?: from| off) ($who)", 3, 1, 2)
            ?: read("(?:i )?(?:paid|gave|repaid|sent)(?: back)? ($who)(?: back)? $sum (?:with|using|from) ($who)'s (?:money|cash)", 3, 1, 2)
    }
    /** "Took 10 from savings to pay Jack": paid from there, and nothing was borrowed. */
    private fun fromPlace(text: String, name: (String) -> Boolean, place: (String) -> Boolean): List<String>? = FROM_PLACE.matchEntire(text.trim().trimEnd('.', '!'))?.let { m ->
        val (sum, where, how, what) = m.destructured
        if (!place(where)) null else if (name(what)) listOf("${if (how.startsWith("g", true)) "gave" else "paid"} ${what.replaceFirstChar(Char::uppercase)} $sum from $where") else if (how.startsWith("g", true) && !how.startsWith("go", true) && !how.startsWith("ge", true)) null else listOf("$what $sum from $where")
    }
    private val FROM_PLACE = Regex("(?:i )?(?:just |also )?(?:took|take|used|pulled|withdrew|got)(?: out)? (\\p{Sc}?\\d[\\d.,]*) (?:from|out of|off) (?:my |the )?(\\p{L}+),? (?:and |then |and then )?(?:to )?(pay|paid|buy|bought|give|gave|get|got)(?: (?:for|to|off|back|the|my|a|an|some))* ([\\p{L}' ]+?)", I)
    private val FROM = Regex("^borrowed \\S+ from (\\p{L}+)")
    private val PAYING = Regex("\\b(?:pay|paid|give|gave|repa(?:y|id)|return|returned|settled?|send|sent|cleared?)\\b", I)
    private val SUMS = Regex("\\d[\\d.,]*")
    private val OWNER = Regex("\\b(\\p{L}{2,})'s ", I)
    private val EACH_OWES = Regex("((?:\\p{L}+(?:, | and |, and ))+\\p{L}+) (?:each|both|all) (?:still )?owes? me (\\p{Sc}?\\d[\\d.]*)(?: each)?( for .+?)?[ .!]*", I)
    private val HIS_OWN = Regex("(?:i |we )?(?:bought |got |booked |ordered |paid for )?(\\d{1,2}|two|three|four|five|six) (\\p{L}[\\p{L} ]*?),? (?:for |at |of )?\\p{Sc}?(\\d[\\d.,]*?)(?: each| apiece| a piece),? (?:and |but )?(\\p{L}+) (?:will |is going to |is gonna |gonna |should |has to )?(?:pays?|paying|pay me|pays me|pay me back|repay|cover|covers)(?: me)?(?: back)?(?: for)? (?:his|hers|theirs|her own|his own|one|one of them|her part|his part|her share|his share)[ .!]*", I)
    private val FOR_ME = Regex("(.+?) (\\p{Sc}?\\d[\\d.,]*) for me(?:,| and|, and) (\\p{Sc}?\\d[\\d.,]*) for (\\p{L}+)[,.;]? (?:and |but )?(?:he|she|they|\\p{L}+) .*?(?:pay|return|owe|give|back|later).*", I)
    private const val BACK = "(?:that |which |and |but )?(?:my )?\\p{L}+ (?:will |is going to |is gonna |gonna |has to |should |is )?(?:pay|paying|pays|return|returning|returns|give|giving|gives|send|sending|reimburse|reimbursing|reimburses|owes)(?: (?:me|it|that|the money|back|later|for it|for that|tomorrow|to me))+"
    private val MIDDLE = Regex("([^,;]*?\\d[^,;]*?),? ($BACK)(?:,? and |[,;.] ?(?:and |then |also )?| then | also )(.*\\d.*)", I)
    private val LAST = Regex("(.*\\d.*?)(?:,? and |[,;] ?|,? then |,? also )([^,;]*?\\d[^,;]*?),? ((?:that|which) (?:my )?\\p{L}+ .*?(?:back|later|me|return|reimburse|owe).*)", I)

    private val ROLES = "mom mum mam dad mother father brother sister bro sis wife husband boss office company work client friend cousin uncle aunt roommate flatmate neighbour neighbor landlord colleague grandma grandpa girlfriend boyfriend partner son daughter ammu abbu ammi abba amma appa baba mama papa".split(" ").toSet()
    internal fun role(w: String) = w.lowercase() in ROLES
    private val THEY_PAID = Regex("((?:my )?\\p{L}+ (?:covered|paid|paid for|got|bought|fronted|cleared) (?:me |my |our |for my |for me |for our ).*\\d[^,;]*?)[,;]? (?:and |but |so )?i (?:will |am going to |am gonna |gonna |have to |need to |must |should |still )?(?:pay|paying|return|give|repay)(?: (?:it|her|him|them|back|the money|that|later|soon|for it))*[ .!]*", I)
    /** Whole sentences that say it their own way. */
    private val WAYS: List<Pair<Regex, String>> = listOf(
        Regex("(?:i'm|i am|im) (?:still )?owed (\\p{Sc}?\\d[\\d.,]*) (?:by|from) (?:my )?(\\p{L}+)( for .+)?", I) to "lent $2 $1$3",
        Regex("(?:i )?(?:paid|put down|covered|fronted|put in|gave) (\\p{Sc}?\\d[\\d.,]*) (?:for|towards) (?:my )?(\\p{L}+)'s (?:share|part|half|portion|bit)(?: (?:of|for|in) (?:the |a |our )?([\\p{L} ]+?))?(?:,.*)?", I) to "lent $2 $1 for $3",
        Regex("(?:i )?(?:got|took|have|had)(?: my hands on)? (\\p{Sc}?\\d[\\d.,]*) (?:from|off|of) (?:my )?(\\p{L}+),? (?:and |but )?(?:i )?(?:gotta|have to|got to|must|need to|needs to|will|should|'ll|to be) (?:be )?(?:return|give|pay|repay|send|paid|returned|given)(?:ed)?(?: (?:it|her|him|them|back|that|later|soon|to (?:her|him|them)))*.*", I) to "borrowed $1 from $2",
        Regex("(?:i )?asked (?:my )?(\\p{L}+) for (\\p{Sc}?\\d[\\d.,]*),? (?:and |so )?(?:she|he|they)(?:'s| has)? (?:lent|loaned|gave|sent|handed)(?: (?:it|me|that|the money|over|to me))*(?: (?:as a loan|for now))?", I) to "borrowed $2 from $1",
        // "John paid 500 for my car repair, I owe him"
        Regex("(?:my )?(\\p{L}+) (?:paid|gave|spent|put down|covered) (\\p{Sc}?\\d[\\d.,]*\\d|\\p{Sc}?\\d) (?:for|on) (?:my |our |the )?([\\p{L}' ]+?)(?: for me)?,? (?:and |but |so )?i(?:'ll| will)? (?:still )?(?:owe|pay|have to pay|need to pay|must pay|gotta pay|will pay|should pay|return|give)(?: (?:it|him|her|them|back|that|to|the money|for it|later|soon|now))*", I) to "$1 paid for my $3 $2",
        // "Car repair 500, borrowed from John"
        Regex("(?:i )?(?:paid (?:for )?|spent on )?(?:my |the )?([\\p{L}' ]+?) (?:for |was )?(\\p{Sc}?\\d[\\d.,]*\\d|\\p{Sc}?\\d),? (?:and |but )?(?:i )?(?:with (?:the )?(?:money |cash )?(?:i |that i )?)?(?:borrowed|loaned)(?: it| the money| that| money| all of it| everything)? (?:from|off) (?:my )?(\\p{L}+)", I) to "borrowed $2 from $3 for $1",
        // "Borrowed 500 from John and spent it on car repair", "... to buy a bike"
        Regex("(?:i )?(?:borrowed|took|got a loan of|loaned) (\\p{Sc}?\\d[\\d.,]*) (?:from|off) (?:my )?(\\p{L}+),? (?:and |then |and then |to )(?:i )?(?:have to |had to )?(?:(?:spent|spend|used|use|put|paid|pay)(?: it| that| all of it| all| the money| everything)? (?:on|for|towards)|bought|buy|got|get|pay|paid)(?: (?:my|the|a|an|some|new))* ([\\p{L}' ]+?)(?: with it| with that)?", I) to "borrowed $1 from $2 for $3",
        Regex("(?:i )?(?:borrowed|took|loaned) (\\p{Sc}?\\d[\\d.,]*) (?:from|off) (?:my )?(\\p{L}+),? (?:and |then |to )(?:had to |have to )?(?:fix|fixed|repair|repaired|service|get|got) (?:my |the )?([\\p{L}]+?)(?: fixed| repaired| serviced)?", I) to "borrowed $1 from $2 for $3 repair",
        Regex("(?:my )?(\\p{L}+) (?:asked for|asked me for|wanted|needed|needs|need) (?:a loan of |to borrow )?(\\p{Sc}?\\d[\\d.,]*)(?: till .+?| until .+?| for .+?)?,? (?:and |so )?(?:i )?(?:gave|lent|sent|handed)(?: (?:it|her|him|them|over|to|that|the money))*", I) to "lent $1 $2",
    )
    private val POSSESSIVE = setOf("his", "her", "their", "my", "your", "our", "its", "store", "shop", "the")
    private val SLIPS = listOf(
        Regex("(?<=\\p{L})'s (?=(?:gonna|going to|paying|reimbursing|covering|returning|sending|settling|giving) )", I) to " is ", Regex("(?<=\\p{L})'s (?=(?:paying|covering)[ .!)]*$)", I) to " is ",
        Regex("(?<=\\p{L})'ll\\b", I) to " will",
        Regex("\\bpay(s|ing)? be back\\b", I) to "pay$1 me back", Regex("\\b(?:bck|bak|bacl|bcak|abck)\\b", I) to "back", Regex("\\b(?:latr|ltr|laterr|latter|l8r)\\b(?=[ .!]*$)", I) to "later", Regex("\\b(?:tht|taht|dat)\\b", I) to "that", Regex("\\b(?:wil|wll|iwll|wiil)\\b", I) to "will",
        Regex("\\b(?:gona|gna|goona)\\b", I) to "gonna", Regex("\\bpayy?(?:ed)? me bck\\b", I) to "pay me back", Regex("\\brembur(?:se|sed)\\b|\\breimburst\\b|\\breimberse\\b", I) to "reimburse", Regex("\\bshes\\b", I) to "she is", Regex("\\bhes\\b", I) to "he is", Regex("\\bshe's\\b", I) to "she is", Regex("\\bhe's\\b", I) to "he is",
        Regex("\\btheyll\\b", I) to "they will", Regex("\\bshell (?=pay|give|return|send|reimburse|cover)", I) to "she will ", Regex("\\bhell (?=pay|give|return|send|reimburse|cover)", I) to "he will ", Regex("\\bill (?=get|be|claim|pay|return|give|send)", I) to "i will ",
    )
    private val BOUGHT = Regex(" ?\\b(?:that |which )?(?:i|we) (?:just |already )?(?:bought|got|paid|ordered|covered|spent|purchased|had bought)(?: (?:for|him|her|them|it|today|yesterday))*\\b(?: for$)?", I)
    private const val SUM = "\\p{Sc}?\\d[\\d.,]*\\d|\\p{Sc}?\\d"
    private const val RETURNS = "(?:will |is going to |is gonna |gonna |going to |should |has to |needs to |must |is |said (?:she|he|they)(?:'d| would|'ll| will) |promised to )?(?:pay(?:s|ing)?|give(?:s)?|giving|return(?:s|ing)?|send(?:s|ing)?|reimburse(?:s)?|reimbursing|refund(?:s|ing)?|transfer(?:s|ring)?|hand(?:s|ing)?|settle(?:s)?|settling|square(?:s)?|squaring|sort(?:s|ing)?)"
    private const val THE_MONEY = "(?: (?:me|it|that|this|the money|the cash|the amount|my money|money|back|to me|for it|for that|for this|for them|all of it|everything|in full|the whole (?:thing|amount|lot|sum)|the full amount|up|with me|even|later|soon|tomorrow|tonight|next (?:week|month)|this (?:week|month)|(?:on )?(?:mon|tues|wednes|thurs|fri|satur|sun)day|when (?:he|she|they) gets? paid|after payday|by \\p{L}+day|in cash))"
    private const val WHO = "(?:my |the |our )?(\\p{L}[\\p{L}-]+)"
    private val FIRST = Regex("(?:and |so )?$WHO (?:will|is going to|is gonna|gonna|is|has to|needs to|should|'ll) ?(?:pay|paying|reimburse|reimbursing|refund|refunding)(?: me)?(?: back)?(?: for)?(?: the| my| a| those| these)?(?: ($SUM)(?: (?:for|on))?(?: the| my| a)? ([\\p{L}' ]+?)| ([\\p{L}' ]+?)(?: for| at| that cost| worth)? ($SUM))[ .!]*", I)
    private val ON = Regex("[ ,(]+(?:it's |its |that's |this is )?on $WHO[ .!]*$", I)
    private val PAYS_NOW = Regex("[ ,(]+$WHO (?:pays|is paying|paying)(?: for (?:it|this|that))?[ .!)]*$", I)
    private val SURE_WHO = setOf(ON, PAYS_NOW)
    private val ENDS = listOf(
        // "..., she'll return the money", "that Sam sends me the money for later"
        Regex("[ ,;(]+(?:and |but |so |cause |because |as )?(?:that |which )?$WHO (?:'ll |'d )?$RETURNS$THE_MONEY+(?: for)?$THE_MONEY*[ .!)]*$", I),
        Regex("[ ,;(]+(?:and |but |so )?(?:that |which )?$WHO (?:still )?owes me(?: (?:for (?:it|that|this|them)|that|it|this|the money|back|now))*[ .!)]*$", I),
        Regex("[ ,;(]+(?:and |but )?(?:i |i'll |i will |will |to |gonna |i'm )?(?:be |am |to )?(?:get|getting|collect|collecting|take|taking|receive|claim|claiming|expense|expensing)(?: (?:it|this|that|the money|money|all of it))?(?: back)? from $WHO$THE_MONEY*[ .!)]*$", I),
        Regex("[ ,;(]+(?:to be |will be |gets |getting |is being |which is )?(?:paid back|repaid|reimbursed|returned|refunded|covered) (?:to me )?by $WHO$THE_MONEY*[ .!)]*$", I),
        Regex("[ ,]+(?:on behalf of|in place of|instead of|as a loan (?:to|for)|on loan (?:to|for)) $WHO[ .!]*$", I), ON, PAYS_NOW,
    )
    private val COVERED = Regex("(?:i |we )?(?:covered|cleared|fronted|spotted|paid for) (?:my )?(\\p{L}+?)(?:'?s) ([\\p{L} ]+?),? (?:for |of |was |it was )?($SUM)(?:,? (?:and )?(?:she|he|they)(?: now)? owes? me(?: (?:it|that|now|for it))?| for now)[ .!]*", I)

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

    /** "Nina will pay for the shirt", somewhere in a longer story: who, for what, and the story without it. */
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
        return rest.replace(Regex("\\b(?:for|to) (?:my |the )?$n\\b(?!')", I), " ").replace(Regex("\\b(?:my )?$n(?:'s)? (?=[\\p{L}\\d])", I), "").replace(Regex(" {2,}"), " ").trim(' ', ',')
    }

    /** Somebody on the list, also when a letter of the name is missing, doubled or wrong. */
    fun known(who: String, people: Collection<String>): String? = people.find { it.equals(who, true) } ?: people.filter { it.length >= 4 && who.length >= 3 && it[0].equals(who[0], true) }.singleOrNull { Places.distance(it.lowercase(), who.lowercase()) == 1 }

    /** What a loan was for: "lent Nina 500 for meds". Not how long, and not till when. */
    fun reason(said: String): String? = REASON.find(said)?.groupValues?.get(1)?.trim()?.takeIf { w -> w.split(" ").none { it.lowercase() in NO_REASON } && w.length > 2 }
    private val REASON = Regex("\\bfor (?:the |a |an |my |his |her |their |some |our )?(\\p{L}[\\p{L}']*(?: \\p{L}[\\p{L}']*){0,2})(?= *(?:$|[,.;!]|\\d|(?:yesterday|today|last|this|on|from|with|in|and|he|she|they|i|that|which)\\b))", I)
    private val NO_REASON = "me him her them us it that this now free week weeks month months day days year years while bit time later tomorrow today yesterday tonight good sure real moment night weekend someone somebody everyone all both".split(" ").toSet()

    val NO_NAMES = setOf("his", "her", "their", "him", "them", "hes", "shes", "go", "the", "an", "all", "everyone", "everybody", "us", "it", "me", "that", "this", "work", "lunch", "dinner", "breakfast", "food", "a", "one", "two", "some", "school", "home")
}
