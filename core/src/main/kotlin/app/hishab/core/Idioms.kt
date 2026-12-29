package app.hishab.core

/**
 * People say the same thing in a hundred ways. This turns the ones that would be misread into the one wording that
 * is understood further on: "first instalment from my brother, 50" is "my brother paid me back 50".
 */
internal object Idioms {
    private val I = RegexOption.IGNORE_CASE
    private const val N = "\\$?\\d[\\d.,]*k?"
    private const val WHO = "(?:my |the |our )?(?:\\p{L}+ )?\\p{L}[\\p{L}'-]*"
    private const val PAYER = "customers?|clients?|passengers?|buyers?|guests?|students?|tenants?|patients?"
    private const val SHOP = "shop|store|stall|stand|business|parlou?r|salon|cafe|restaurant|cart|food truck|bakery|counter"
    private const val INSTITUTION = "shop|store|seller|insurance|amazon|asos|ebay|company|airline|hotel|school|landlord|they|bank|restaurant|gym|uber|supplier|vendor"

    private val ALL: List<Pair<Regex, String>> = listOf(
        // ---- the way the owner says it ----
        "\\b(?:spotted|fronted) (?!(?:for|the|a|an|on|in|at|some|this|that|by)\\b)(\\p{L}+) (?=\\$?\\d)" to "lent $1 ", "\\b(?:yesterday too|too yesterday|also yesterday)\\b" to "yesterday",
        "^(?:the |my )?bank (?:added|paid(?: me)?|gave me|credited) ($N) (?:in |of )?interest(?: (?:to|into|in|on) (?:my |the )?(\\p{L}+))$" to "received $1 interest in $2", "^(?:the |my )?bank (?:added|paid(?: me)?|gave me|credited) ($N) (?:in |of )?interest$" to "received $1 interest",
        "\\bi(?:'ve| have) got ($N) (?:left )?on me\\b" to "i have $1 in cash", "^(?:oh )?(?:and )?(?:the |my |our )(nanny|maid|cook|driver|cleaner|babysitter|helper|gardener|tutor|teacher|guard|worker|plumber|electrician|barber|mechanic|painter|handyman) got ($N)" to "paid the $1 $2",
        "^(yesterday |today |last night |this morning )?(?:i )?(?:returned|took back|sent back|brought back) (?:the |my |a |some |those |these )?(.+?),? (?:and )?(?:i )?(?:got )?($N) (?:was |were |got )?(?:refunded|back)(.*)$" to "$1received $3 refund for $2$4",
        "^(.+?)(?: was| charged| cost| came to)? ($N),? (?:but |and )?(?:my |the )?(insurance|work|company|employer|school|health insurance) (?:pays|covers|will pay|will cover|refunds|reimburses|gives)(?: me)? ($N)(?: of it| of that)?(?: back)?$" to "$1 $2, $3 owes me $4",
        // Somebody else buys it, so it is money in.
        "^(?:the |my |a )?(?!(?:i|we|just|also|then|and)\\b)\\p{L}+(?: from \\p{L}+(?: \\p{L}+)?)? bought my (.+?) (?:for|at|off me for|from me for) ($N)" to "sold my $1 for $2",
        // When it comes back is not when it went.
        "^(?:i )?(?:gave|sent|handed) (\\p{L}+) ($N)(.*?),? (?:and )?(?:he|she|they)(?:'?ll| will| said (?:he|she|they)(?:'?ll| will|'?d))? (?:return|pay|give)s? .*(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day|tomorrow|payday|next (?:week|month)|the weekend|(?:the )?month end)$" to "lent $1 $2$3", "^(?:i )?(?:gave|sent|handed) (\\p{L}+) ($N)(.*?),? (?:till|until|til) (?:the |next |this )?(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day|tomorrow|payday|next (?:week|month)|the weekend|(?:the )?month end)$" to "lent $1 $2$3",
        ",? (?:and )?(?:he|she|they)(?:'?ll| will| said (?:he|she|they)(?:'?ll| will|'?d))? (?:return|pay|give)s? (?:it|me)?(?: back| it back| me back)? ?(?:on |by |this |next )?(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day|tomorrow|payday|next (?:week|month)|the weekend|(?:the )?month end)$" to "", " (?:till|until|til) (?:the |next |this )?(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day|tomorrow|payday|next (?:week|month)|the weekend|(?:the )?month end)$" to "",
        "^(?:i )?(?:settled up|squared up|settled|got even|got square) with (\\p{L}+),? ($N)" to "paid $1 back $2", "^(?:i )?(?:topped up|loaded|filled up|recharged) (?:my )?(bkash|nagad|rocket|upay|paypal|gcash|mpesa|wallet) with ($N) (?:in |of )?cash\\b.*$" to "moved $2 from cash to $1",
        "^(?:we (?:had|got|ordered|shared) |had |shared )(.+?),? (?:and )?my (?:part|share|bit) (?:was|is|came to) ($N)$" to "$1 $2", "^(?:the |my )?(\\p{L}+) got ($N) (?:off|from|out of) me$" to "paid the $1 $2",
        "($N) wallet$" to "$1 from my wallet", "\\b(split (?:it )?(?:three|four|five|six|3|4|5|6) ways),? (?:and )?(?:the )?(?:other|others)(?: (?:two|three|four|five|2|3|4|5))? (?:still )?owe me(?: back)?$" to "$1",
        "\\b(?:twice|two times),? (?:there and back|both ways)\\b" to "there and back",
        "^(?:my )?(\\p{L}+) cash ?-?out ($N) with (?:a )?($N) (?:charge|fee)$" to "withdrew $2 from $1 fee $3", "^(?:my )?(bkash|nagad|rocket|upay|paypal) cash ?-?out ($N)$" to "withdrew $2 from $1",
        "\\bflexi ?load\\b|\\bflexi\\b" to "mobile recharge", "^(?:i )?smoked (?:\\d+|$HOW) (cigarettes?|cigs?) (?:for )?($N)$" to "$1 $2",
        // ---- other languages that live inside English ----
        "^(?:payday,? )?($N) (?:landed|came in|came|arrived|hit|dropped)(?: in| into)? (?:my |the )?(?:bank account|account|bank)" to "received $1 in the bank", "^(?:i |we )?took ($N) in cash$" to "earned $1 in cash",
        "\\b(?:suweldo|sahod|sweldo)(?: ko)?\\b" to "salary", "\\bpasok na\\b" to "came in", "\\bsa bank\\b" to "in the bank", "\\btapos\\b" to "then", "\\bpamasahe\\b" to "bus fare",
        "\\butang ko kay (?:aling |mang |kuya |ate )?(\\p{L}+) ($N)" to "i owe $1 $2", "\\bhiram ako kay (?:aling |mang |kuya |ate )?(\\p{L}+) (?:ng )?($N)" to "borrowed $2 from $1",
        "\\bnakabayad na si (\\p{L}+) (?:ng )?($N)" to "$1 paid me back $2", "\\b(?:gave|binigyan) (?:kuya |ate )?(\\p{L}+) ($N) (?:na )?pautang\\b" to "lent $1 $2",
        "\\bload sa phone\\b" to "phone load", "\\b(\\p{L}+) theke (\\p{L}+)" to "$1 to $2", "\\b(?:kuya|bhai|vai|anna|didi|aling|mang) (?=\\p{L})" to "", "(?<=\\p{L}) (?:vai|bhai|anna|didi|apa)(?= )" to "",
        "\\bsmall small,? ?" to "",
        "\\bhalf(?: of it| of that)?(?: (?:he|she|they|i|we))? (?:went (?:in)?to|stayed in|stays in|is in|went in|gave (?:me )?(?:in )?|put in(?:to)?|into|kept in)(?: (?:the|my))? (?=\\p{L})" to "half in ",
        "^(?:i )?(?:got|received) ($N)(.*?),? (?:as )?a loan from (\\p{L}+)(?:,? not .*)?$" to "borrowed $1 from $3$2", "^(?:i )?gave ($N)(?: to someone)? as a loan(?: to)?" to "lent $1 to", ",? ?(?:i )?kept (?:it|them|all of it) (?:on me|with me|in my pocket)$" to " in cash",
        "\\b(?:quid|pounds?|pesos?|taka|rupees|euros?|naira|pesos)(?: lol)?,? (?:no wait |wait |sorry |no |lol |i mean |jk |just )+(?=dollars|bucks)" to "", "(?<=\\d) quid\\b" to " dollars", "\\bkal i\\b" to "yesterday i", "\\baaj\\b" to "today", "\\bsirf\\b" to "", "\\b(?:ystrdy|yest|ystd|ystday)\\b" to "yesterday",
        "\\bblew\\b" to "spent", "\\b(?:copped|scored|nabbed)\\b" to "bought", "\\b(he|she)s (?=(?:paying|giving|going|gonna|sending|not)\\b)" to "$1 is ", "\\bthere and back\\b(?=.*\\d|$)" to "", "\\blend me\\b" to "lent me",
        "\\b(split|shared|divided|halved|splitting|sharing)(?: (?:it|that|this|the bill))? (?:50 ?[/.-] ?50|50 50|fifty[ -]fifty|half and half|half half|down the middle|evenly|equally)\\b" to "$1 it", ",? (?:50 ?[/-] ?50|50 50|fifty[ -]fifty) with (?=\\p{L})" to " split with ",
        "^(?:a |the |my )?(?:customer|client|buyer) (?:paid|gave)(?: me)? ($N) for (two|three|four|five|six|\\d+) (\\p{L}+)$" to "sold $2 $3 $1",
        "\\b(?:\\d+|two|three|four|five|six) (pairs|packs|packets|plates|cups|bottles|cans|boxes|bags|bowls|kilos|kg|litres|liters|loaves|trays|jars|tins) of (?=.*\\d)(?!.*\\b(?:each|(?:a|an|per) (?:litre|liter|kilo|kg|pack|box|bag|bottle|pair|piece|dozen))\\b)" to "$1 of ",
        "($N)(?: split| shared)? between (?:me|us),? (?:and )?(?=\\p{L})" to "$1 split with ",
        "^received ($N) from (?:a |the |my )?(?:customer|client|buyer|neighbou?r) for (two|three|four|five|six|\\d+) (\\p{L}+)$" to "sold $3 $1", "^bank gave (?:me )?($N) interest" to "received $1 interest",
        "(?<!the )\\b(?:a )?couple (?:of )?(?:1,?000|thousand|grand)\\b" to "2000", "(?<!the )\\b(?:a )?couple (?:of )?(?:100|hundred)\\b" to "200", "\\b(\\d{1,2}) (?:pounds?|quid|euros?) (\\d\\d)\\b" to "$1.$2", "\\b(\\p{L}+) (?:pounds?|quid|euros?) (?=(?:ten|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)\\b)" to "$1 dollars ", "\\b(?:half a|a|one|two) dozen (?=\\p{L})(?!.*\\b(?:each|apiece|per)\\b)" to "",
        "\\b(?:in )?(?:notes and coins|coins and notes|notes|coins)(?: and (?:notes|coins))? on me\\b" to "on me", "\\bfrom my pocket money\\b" to "from my pocket", "\\bprepaid meter\\b" to "electricity meter",
        "^(?:the )?(.+?) was ($N),? (?:and |but )?with (?:the |a )?tip,? (?:i paid|it was|it came to|paid|that's|we paid) ($N)$" to "$1 $3",
        "^(.+?),? ($N),? (?:and )?my (?:share|part|half|bit) (?:is|was|came to) ($N),? (?:and |but )?(\\p{L}+) (?:paid|covered)(?: it all| for it| it| everything| the lot| for everyone)?$" to "i owe $4 $3 for $1",
        "^(?:two|three|four|five|six|seven|eight|nine|ten|\\d+) of us,? (?:me,? )?(.+?),? (?:had|shared|split|got|took) (?:a |an |the )?($N) (.+?),? (?:and |but )?i (?:covered|paid(?: for)?)(?: it| for it| it all| for everyone| everything| the lot)?$" to "$3 $2 split with $1",
        ",? (?:and )?paid by me\\b" to ",", "\\b(two|three|four|five|six|\\d) (\\p{L}+s)( (?:from|at|with|for) [^\\d,]+), (?=$N$)" to "$1 $2$3 ",
        "^(?:my |the )?(?:fares|takings|earnings|sales)(?: today)? (?:came to|were|was|made|added up to|totall?ed) ($N)" to "earned $1 from fares",
        "^(\\p{L}+) paid (?:for )?my (.+?),? (?:it was |which was )?($N),? (?:so |and )?(?:now )?i owe (?:her|him|them)(?: for (?:it|that))?$" to "i owe $1 $3 for $2",
        "^(\\p{L}+) paid for (?:both|all) (?:of )?our (.+?),? $N,? (?:so |and )?my (?:half|share|part) (?:is|was) ($N)\\b.*$" to "i owe $1 $3 for $2",
        "^(?:.*, )?(\\p{L}+) (?:covered|paid(?: for)?) (?:mine|me|my (?:share|part|half|bit)),? (?:so |and )?(?:now )?i owe (?:her|him|them) ($N)$" to "i owe $1 $2",
        "\\b(was|were) (?:actually|really|in fact) (?=$N)" to "$1 ",
        "^(?:later |early |late )?(?:in the|this) (?:morning|afternoon|evening),? (?=(?:i|we)\\b)" to "",
        "\\bhalf a dollar\\b" to "0.50", "\\ba dollar (?:and )?twenty[- ]five\\b" to "1.25", "\\ba dollar (?:and )?seventy[- ]five\\b" to "1.75", "\\ba dollar (?:and )?(?:fifty|a half)\\b" to "1.50",
        "\\ba dollar (?:and )?ten\\b" to "1.10", "\\ba dollar (?:and )?twenty\\b" to "1.20", "\\ba dollar (?:and )?thirty\\b" to "1.30", "\\ba dollar (?:and )?forty\\b" to "1.40",
        ",? (?:and )?not (?:splitting|sharing)(?: it)? with (?:anyone|anybody|\\p{L}+)\\b" to "", ",? (?:but )?(?:he|she|they) (?:never|has ?n'?t|have ?n'?t|did ?n'?t|has not) (?:paid|pay)(?: me)?(?: back)?(?: yet)?$" to "",
        "(?<=\\d) of (?:those|these|the) (?=\\p{L}+.*\\beach\\b)" to " ", ",? balance ($N) (?:next|later|on|after) .*$" to "",
        "^(?:(?:yesterday|today)'s |the |my )?(?:takings|sales|earnings|cash)(?: of)? ($N),? i (?:put|dropped|paid) (?:it |them )?(?:inside|in|into) (?:the |my )?(\\p{L}+)\\b.*$" to "moved $1 from cash to $2",
        "((?:borrowed|lent me|bummed|nicked)\\b.*?),? (?:and |but )?(?:i'?ll|i will|will|gotta|i gotta|i have to|i need to) (?:pay|give|return|send)(?: it)?(?: to)? (?:her|him|them|it|hers|his)\\b.*$" to "$1",
        "^(?:skint|broke),? (?=.*\\d)" to "", ",? (?:lol|lmao|haha+|hehe|ugh+|ouch|sigh|phew|yay|smh|sadly|finally|thank god|i swear)$" to "",
        "\\b(train|bus|flight|coach|ferry|ticket|tickets)\\b(.*\\d.*) return$" to "$1$2", "\\b(?:got |was |been |is )?(?:auto[- ]?debited|debited automatically|(?:taken|paid) by direct debit)\\b" to "from the bank",
        "^(?:i )?(?:halved|split) (?:a |the )?($N) (.+?) with (\\p{L}+),? (?:and |but )?(?:she|he|they) paid\\b.*$" to "i owe $3 half of $1 for $2", "(?<=\\d) \\+ (?=\\p{L})" to ", ",
        "^(?:i )?(?:gave|sent|handed|slipped) (?:my )?(\\p{L}+) ($N) (?:for|on) (?:his|her|their|the)?\\s?(birthday|bday|wedding|graduation|anniversary|baby shower|christmas|eid|diwali|new year|farewell|retirement)(?: gift| present)?$" to "$3 gift for $1 $2",
        "^(?:i )?(?:cleared|paid off|settled|finished|closed) (?:off )?(?:my |the )?($N) (?:loan|debt) (?:from|to|with|of) (?:my )?(\\p{L}+)$" to "paid $2 back $1",
        "^(?:the |my )?(\\p{L}+) reimbursed (?:me )?($N)" to "received $2 from $1", "^(?:the |my )?(.+?) (?:has )?(?:just )?(?:hit|came off|went off|came out of|was charged to|charged) (?:my |the )?(credit card|debit card|card|visa|bank|account|bkash),? (?:for )?($N)$" to "$1 $3 from $2",
        "\\b(?:loan )?(instal?lment|emi)s? to the bank\\b" to "loan $1", "^(?:i )?(?:did|drove|finished|completed) (?=\\d+ (?:rides|trips|runs|deliveries|lessons|haircuts|jobs|classes) (?:at|for) )" to "earned from ",
        "^(.+?) with \\p{L}+,? i paid (?:the lot|it all|for both|for everything|for it all),? ($N)$" to "$1 $2", "\\b(borrowed|lent|paid|gave)\\b(.*?) again(?:,? funny)?$" to "$1$2",
        "\\bflogged\\b" to "sold", "^deposited (?:the )?($N) (?:that )?i had in cash (?:at|in|into|to) (?:the |my )?bank\\b" to "moved $1 from cash to bank",
        "^(\\p{L}+) (?:was|is) (?:short|broke|stuck|skint|in trouble|out of cash),? (?:and |so )?i (?:lent|gave|sent|loaned|spotted) (?:her|him|them) ($N)" to "lent $1 $2",
        "^(?:i )?(?:just )?counted (?:up )?(?:the |my )?(purse|wallet|pocket|cash|till),? (?:and )?(?:there is |there's |it has |i have )?($N)(?: left| in it| now)*$" to "i have $2 in cash",
        "^(?:the |my )?(\\p{L}+(?: \\p{L}+)?)(?:'s| is| has) gone(?: out)?,? ($N)" to "paid $1 $2",
        "^half of (?:the |a )?($N) (.+?) was mine,? (?:but |and )?(\\p{L}+) paid(?: the lot| it all| for it| all of it)?$" to "i owe $3 half of $1 for $2",
        ",? (?:and )?i put (?:it|the lot|it all|all of it) on (?:my |the )?(\\p{L}+(?: card)?)(?:,? (?:and |so )?(?:they|everyone|both) (?:all )?owes? me.*)?$" to " on my $1",
        "\\b(?:my |the )?card,? the (credit|debit) one\\b" to "my $1 card", "($N) (?:a|per) night,? (?:paid |for |booked |stayed |i |we )*(\\d+|two|three|four|five) nights\\b" to "$2 nights at $1 each",
        "^(?:my |the )?((?:aunty |auntie |uncle )?\\p{L}+) (?:bought|got) me (?:a |some )?(\\p{L}+),? (?:it was )?($N),? (?:and )?i (?:have to|need to|must|should|will) (?:give|pay) (?:it|him|her|them)(?: him| her| them)? back$" to "i owe $1 $3 for $2",
        "^(?:.*\\b(?:mass|church|service|sermon)\\b,? )?(?:i )?(?:put|dropped) ($N) (?:in|into|on) the (?:collection |church )?(?:plate|basket)$" to "donated $1 to church",
        "\\bowe (?:the |my )?(?:corner|local|old|little) (?=shop)" to "owe the ",
        "\\bstraight (?=(?:in)?to\\b)" to "", "^cash sales\\b" to "sales",
        "($N)(?:\\.{2,}|,| -)? ?(?:i mean|no wait|wait no|no sorry|sorry|joke)[, ]+(?:it was |only )?(?=$N)" to "", "\\blast ?nite\\b|\\blastnight\\b" to "last night", "\\bfone\\b" to "phone", "\\b(?:a )?tenner\\b" to "10 dollars", "\\b(?:a )?fiver\\b" to "5 dollars",
        "^(\\p{L}+) got (?:his|her|their) ($N) back(?: off me| from me)?" to "paid $1 back $2", "\\b(\\p{L}+) chipped in (?=$N)" to "$1 gave me ", "\\bnicked ($N) (?:off|from) " to "borrowed $1 from ", "^kids'? pocket money (?=$N)" to "gave the kids ",
        "^(?:have |i have |i've |ive )?(?:got )?(?:only |about |just |still )*($N) (?:left )?in (?:my |the )?(purse|wallet|pocket|bank|savings)(?: (?:left|now))?$" to "i have $1 in $2",
        "^(birthday|christmas|eid|wedding) (?:money|cash) from (?:my )?" to "received $1 money from ",
        // ---- people ----
        "\\bpaid back (?:the )?($N) i (?:owed|owe|borrowed)(?: from| to)? (?:aunty |auntie |uncle |mr |mrs )?(\\p{L}+)" to "paid $2 back $1", "\\bborrowed ($N) (?:off|of) " to "borrowed $1 from ", "\\bspotted (?:my )?(?:room|flat|house)mate (\\p{L}+) ($N).*$" to "lent $1 $2",
        "^(?:remember )?i still (?:have to|need to|must) (?:give|pay) (\\p{L}+) ($N)$" to "i owe $1 $2", "^(mom|mum|dad|grandma|grandpa|auntie?|aunty|uncle|sister|brother|\\p{L}{3,}) sent (?=\\$?\\d)" to "$1 sent me ",
        "\\bthe bank of (dad|mom|mum|daddy)\\b" to "$1", "\\b(?:a )?friend of mine,? (?=\\p{L})" to "", "\\b(?:bkashed|b-kashed|bikashed) (me|her|him|them)\\b" to "sent $1 on bkash",
        "^returned (?:the )?($N) (?:dollars |bucks )?(?:that )?i (?:had )?(?:borrowed|took|owed)(?: from)? ($WHO)" to "paid $2 back $1", "^returned ($N) of (?:the|what) (?:money )?i (?:owe|owed) ($WHO)(?:,.*)?$" to "paid $2 back $1",
        "^returned some of (?:the|what) (?:money )?i (?:owe|owed) ($WHO),? ($N).*$" to "paid $1 back $2",
        "^(?:the |my )?(?:first|second|third|1st|2nd|3rd|next|last|final|another|monthly)? ?(?:instal?lment|payment)(?: on (?:the|my|his|her) loan)? from ($WHO?),? ($N)" to "$1 paid me back $2",
        "^(?:the |my )?(?:first|second|third|1st|2nd|3rd|next|last|final|another|monthly)? ?(?:instal?lment|payment)(?: on (?:the|my) loan)? to ($WHO?),? ($N)" to "paid $1 back $2",
        "\\b(mum|mom|dad|\\p{L}+)(?:'s| is) lending me\\b" to "$1 lent me", "^(?:i )?collected ($N) from ($WHO) (?:for|from|on) (?:the|his|her|my) loan" to "$2 paid me back $1",
        "^(?:i )?(?:have )?(?:taken|took|got) (?:a |an )?(?:loan of )?($N) (?:as )?(?:a )?loan from (?:the )?" to "took a loan of $1 from ",
        "^(?:i )?got ($N)(?: bucks| dollars)? (?:off|from) (\\p{L}+),? (?:and )?(?:i )?(?:have to|need to|must|will|got to)? ?(?:give|pay|return)(?: it| him| her| them)?(?: back)?\\b.*$" to "borrowed $1 from $2",
        "^(?:the |my )?(\\p{L}+) gave me (?:a |my )?(?:salary advance|advance salary|advance on my salary|an advance)(?: of)? ($N).*$" to "borrowed $2 from $1",
        "^(?:i )?paid (\\p{L}+?)'?s (.+?) ($N),? (?:and )?(?:he|she|they)\\b.*\\b(?:return|pay|give)\\b.*$" to "lent $1 $3 for $2",
        "^.*\\b(?:i )?owe (?:the |my )?(?:shop ?man|shop ?keeper|barber|tailor|mechanic|neighbou?r|guy|man|lady|butcher|grocer|plumber) (\\p{L}+) ($N)$" to "i owe $1 $2",
        "^((?:mrs?|ms|madam|auntie?|uncle) \\p{L}+|\\p{L}+) brought (?:me )?($N)" to "$1 paid me back $2",
        "^(?:i )?sent (?:\\p{L}+'s) (?:cousin|brother|sister|friend|mum|mom|dad|son|daughter|wife|husband) (\\p{L}+) ($N)" to "lent $1 $2",
        // ---- money that came in ----
        "^(?:my |the |our )?(?:$SHOP) (?:made|took(?: in)?|earned|did|brought in|sales(?: (?:were|was|today|are|came to))?)(?: today)? (?=$N)" to "shop income ",
        "^(?:my |the |our )?(?:$SHOP) sales\\b" to "shop income", "^(?:today'?s |total |my |the )*(?:sales|takings|revenue)(?: today)? (?:were |was |came to |is |are )?(?=$N)" to "shop income ",
        "^(?:the |my )?(nanny|maid|cook|driver|cleaner|babysitter|helper|gardener|tutor|teacher|guard|boy|worker) got paid\\b" to "paid $1", "\\b(auto|taxi|cab|bus|train|uber|rickshaw|cng|ride|flight)(?: ride)? back(?: home)?(?: (?:was|cost|for|came to))? (?=$N)" to "$1 home ",
        "\\bpaid off ($N) (?:on|of|from) (?:the |my )?(visa|credit card|card|mastercard|amex)\\b" to "paid $2 bill $1", "(?<=^|, |and )((?:the |my )?(?:\\p{L}+ )?(?:guy|man|boy|driver|lady|maid|porter|waiter)) got (?=$N)" to "paid $1 ", "\\bdash(?:ed)? (?:one |a |the )?(man|boy|woman|guy|beggar)\\b" to "gave a $1 as charity", "\\bsend me (?=$N)" to "sent me ", "^(?:\\p{L}+ ){0,2}order[:,]? (?:a )?(?:customer|client) paid (?:an? )?(?:advance|deposit)(?: of)? (?=$N)" to "received from customer ",
        "^(?:(?:the|my|a|an|one) )?(?:\\p{L}+ )?($PAYER) (?:finally |just |has )?(?:paid|pay|sent|gave|transferred|buy things|bought things)(?: me)?(?: an?| the)?(?: advance| deposit)?(?: of)? ($N)(?!.*\\b(?:put|savings|rest|half|kept)\\b)" to "received $2 from $1",
        "^(?:(?:the|my|a|an|one) )?(?:\\p{L}+ )?($PAYER) (?:finally |just |has )?(?:paid|settled)(?: me)? (?:the |his |her |my |an )?(?:\\p{L}+ ){0,2}(invoice|bill|balance),? ($N)(?: to| into)?" to "received $3 from $1 in",
        "^did an? (.+?) for (?:a |an |my |the )?(\\p{L}+),? (?:and )?(?:he|she|they)(?: just)? (?:sent|paid|gave)(?: me)? ($N)" to "received $3 for $1",
        "^(?:i )?(?:did|drove|finished|completed) (?:\\d+ )?(?:airport |delivery |taxi |uber )?(?:rides?|runs?|trips?|deliveries|jobs?|lessons?|shifts?|haircuts?|gigs?),? (?:and )?(?:made |earned |got )?(?=$N)" to "earned from rides ",
        "^(?:i )?(babysat|tutored|mowed|freelanced|dog ?sat)\\b(.*?),? (?:and )?(?:got|made|earned)(?: paid)? ($N)" to "earned $3 $1$2",
        "^(?:my |the )?tips?(?: (?:tonight|today|this shift|so far|were|was|came to|=))* (?=$N)" to "received tips ", "^((?:last |on )?(?:mon|tues|wednes|thurs|fri|satur|sun)day)(?:'s)? tips (?:were |was )?" to "$1 received tips ",
        "^(?:\\p{L}+ )?(?:cancelled|canceled) and refunded(?: me)? " to "refund ", "^returned (?:the |my |a )?((?:\\p{L}+ ){1,3}?|\\p{L}+),? ?(?:and )?(?:i )?(?:got )?($N) back\\b" to "refund $2 $1", "^returned (?:the |my |a )?((?:\\p{L}+ ?){1,3}),? (?:and )?(?:i )?got ($N) back\\b" to "refund $2 $1",
        "^(?:the |my )?($INSTITUTION) (?:has |have |just |finally )?(?:gave|paid|sent|returned)(?: me)?(?: (?:my|the))?(?: money| cash| deposit)?(?: back)?(?: me)?(?: (?:for )?(?:the|my) (?:\\p{L}+ )?\\p{L}+)? ($N)(?: deposit)?(?: back)?" to "refund $2 from $1",
        "^(?:reimbursement|reimbursed|refund|cashback)\\b" to "got refund", "^(birthday|christmas|eid|pocket|holiday|wedding) (?:money|cash) from\\b" to "got $1 gift from",
        "^((?:\\p{L}+ )?(?:ad|adsense|gig|freelance|side ?job|youtube|streaming)) money\\b" to "earned $1", "\\b(?:i )?resold\\b" to "sold", "^(\\d+ \\p{L}+) sold\\b" to "sold $1",
        "^cashed (?:a |the |my )?($N) (?:cheque|check)\\b,? ?(?:(?:it is |its |it's )?(?:in|into) (?:my |the )?wallet(?: now)?)?" to "received $1 cheque in cash", "^(?:a )?(?:check|cheque) (?:for |of )?($N) (?:was )?(?:deposited|paid|put) (?:in|into)\\b" to "received $1 in",
        "^($N)(?: dollars| bucks)? from (?=\\p{L}{3,}ing\\b)" to "earned $1 from ", "\\b(?:entered|hit|reached|landed in|came into|transferred to|went into) my (?:bank )?account\\b" to "in the bank", "\\binto my account\\b" to "into the bank",
        "\\b(maid|cook|driver|cleaner|nanny|staff|worker|helper|babysitter|gardener|guard)(?:'?s)? (?:wages|salary|pay)\\b" to "paid $1",
        "^(?:i )?made (?=$N)" to "earned ", "^(?:i )?(?:drive|drove|worked|did deliveries|did rides)\\b[^\\d]*\\b(?:made|earned|got) ($N)" to "earned $1 driving",
        "\\b(?:cleared|knocked off|paid down) ($N) (?:on|off|of) (?:the |my )?(credit card|visa|card|mastercard)\\b" to "paid $2 bill $1", "\\b(okada|bike|tuk ?tuk|tricycle|jeepney|bolt|lyft|metro|tram) back\\b" to "$1 home", "\\bthere was an? ($N) (?:atm |bank )?(fee|charge)\\b" to "$2 $1",
        "\\bgave (?:my |the )?(pastor|church|priest|imam|mosque|temple) ($N)" to "charity to $1 $2", "\\btook ($N) out (?:at|from) (?:the )?(?:cash machine|cashpoint|hole in the wall|atm)\\b" to "withdrew $1",
        // ---- between places ----
        "^(?:i )?(?:dipped into|dug into|went into) (?:my |the )?(\\p{L}+),? ($N) (?:to|for) (?:my |the )?(cash|wallet|pocket)\\b" to "moved $2 from $1 to $3", "^(?:i )?topped up (?:my )?(\\p{L}+) with ($N) (?:in |of |from )?(cash|bank|card)\\b.*$" to "moved $2 from $3 to $1",
        "\\bagent gave me cash for ($N) (\\p{L}+)" to "moved $1 from $2 to cash", "^(?:i )?put (?:my |the )?(?:spare |loose |leftover )?(?:change|coins) ($N) (?:in|into) (?:the |my )?savings\\b.*$" to "moved $1 from cash to savings",
        "\\bfrom (?:the )?(?:shop )?(?:cash ?box|till|drawer)\\b" to "from cash", "\\b(?:move|moved|shift|transfer|send) ($N) (cash|wallet|bank|savings|bkash|bikash|bcash|card|citi) to\\b" to "moved $1 from $2 to",
        "^cash ?out ($N) (?:from|at) (?:the |an )?atm\\b" to "withdrew $1",
        // ---- what is there now ----
        "^(?:my |the )?(\\p{L}+) (?:has|holds|is showing|shows|is at) ($N)(?: (?:in it|left|now))*$" to "i have $2 in $1", "^(?:my )?(pocket|wallet|purse) got ($N)$" to "i have $2 in cash", "^(?:there is )?nothing (?:left )?in (?:my |the )?(\\p{L}+) (?:except|but) ($N)$" to "i have $2 in $1", "^balance check[:,]? ?" to "i have ",
        "^(?:i )?(?:took|take|pulled|got) out (?:some )?cash\\b" to "withdrew", "^(?:i )?(?:took|pulled|got) (?:some )?cash out\\b" to "withdrew", "^(?:i )?(?:have|got) (?:some |a bit of )?cash ($N)$" to "i have $1 in cash",
        "(?:^|^too \\p{L}+, ?|^.{0,20}, ?)(?:i )?returned (?:one|1|some|\\d+)(?: of (?:them|those))? (?:for|and got)(?: back)? ($N)$" to "refund $1", "^(birthday|christmas|eid|wedding) (?:gift|present) from\\b" to "got $1 gift from",
        // ---- small things ----
        "^(?:my )?(\\p{L}+) fees? from (?:the |my |some )?(?:parents?|students?|pupils?|clients?|tenants?|members?) ($N)$" to "received $2 from $1",
        "\\b(?:prepaid |electric(?:ity)? )*meter (?:top ?up|recharge|units?|token)\\b" to "electricity meter",
        ",? direct debit (?:went|came|goes) out of (?:my |the )?bank\\b" to " from bank",
        "\\b($N) coins$" to "$1 cash",
        "\\b(?:apiece|a piece|a pop)\\b" to "each", "\\b(\\d{1,2}) cents each\\b" to "0.$1 each",
        "^(?:\\d{1,2}|two|three|four|five|six) \\p{L}+ (?:needed|need|wanted|had|got) [^,\\d]*, (?=paid|bought|got|spent)" to "",
        "\\b(?:route|line) \\d{1,3} (?=(?:minibus|bus|tram|matatu|jeepney|train|van)\\b.*\\d)" to "", "\\b\\d{1,2}[ -](?:hour|hr|day|week|month|minute|min|inch)s? (?=(?:parking|pass|ticket|plan|rental|hire|trip|course|subscription|membership|warranty|pizza|cable|tv|monitor|session|massage)\\b[^,]* \\d)(?!.*\\b(?:a|an|per|each) (?:hour|day|week|month))" to "",
        "\\b(?:a )?(?:quarter|half|quarter of|half of)(?: an?)? (?:kilo|kg|litre|liter|pound)s? (?:of )?(?=\\p{L}+.*\\d)" to "",
        "^(.+?) (?:was )?(?:marked|priced|listed|tagged|going for|selling for|down)(?: at| for| from)? $N,? (?:but |and |though )?(?:i |we )?(?:got|bought|had|took) (?:it|them) (?:for|at) ($N)$" to "$1 $2",
        "^(.+?) $N,? (?:and |but )?(?:i |we )?rounded (?:it |that )?up to ($N)\\b.*$" to "$1 $2",
        "^(?:i )?got paid ($N)( cash| in cash| by \\p{L}+)? for (?:\\p{L}+ing|\\d+|two|three|four|five) .*$" to "received payment $1$2", "^(?:a|the|my|one|some) (?:parent|mother|father|student|neighbou?r|lady|man|guy|woman|couple|family|company|school|patient|tourist) (?:paid|gave) me ($N) for (.+)$" to "earned $1 for $2",
        "^(?:the |my )?([^,\\d]+?) (?:brought (?:me )?in|fetched|earned me|made me) ($N)(.*)$" to "earned $2$3 from $1",
        "\\bagent gave me ($N)(?: cash| in cash)? (?:from|out of) (?:my |the )?(\\p{L}+)" to "moved $1 from $2 to cash",
        "^(?:i )?(?:gave |paid )?(?:an? |the )?advance (?:of |payment of )?($N)(.*?) to (?:the |my |our )?(\\p{L}+)\\b.*$" to "lent $3 $1$2",
        "^(?:i )?(?:had to )?ask(?:ed)? ((?:\\p{L}+ )?\\p{L}+) for ($N),? (?:and )?(?:i'?ll|i will|i have to|i must|will) (?:give|pay|return|send)\\b.*$" to "borrowed $2 from $1",
        "^(?:i )?(?:got|took|bought) ($N) worth of (.+?) on (?:tick|credit|tab|account) (?:from|at) (\\p{L}+)$" to "i owe $3 $1 for $2", ",? (?:the )?(?:loan|debt) (?:is )?(?:done|settled|over|cleared|closed|finished)$" to "",
        "^((?:.*\\d.*)),? (?:and )?(?!(?:he|she|they|i|we|it)\\b)(\\p{L}+) will (?:send|sent|give|pay|bring|transfer) me (?:back )?($N)$" to "$1, $2 owes me $3",
        "^my (?:share|part|half) (?:of|for) (?:the |a )?(.+?) (?:was|is|came to) ($N),? (?:and |but )?(\\p{L}+) paid (?:the whole (?:thing|bill|lot)|it all|for (?:it|everyone|all|us)|everything|all of it)\\b.*$" to "i owe $3 $2 for $1",
        // ---- numbers that are no money, when the price stands somewhere else ----
        "\\bsize \\d{1,3}(?:\\.5)?\\b(?=.*\\d)" to "", "\\broom \\d{1,4} (?=(?:at|in|of)\\b.*\\d)" to "room ", "\\b(?:number|no\\.?) \\d{1,4} (?=(?:bus|tram|train|route)\\b.*\\d)" to "",
        "\\b(iphone|galaxy|pixel|playstation|ps|xbox|windows|ipad) \\d{1,2}\\b(?=[^,\\d]*\\d)" to "$1", "\\binvoice (?:no\\.? |number |#)?\\d{2,6} (?:got|was|is|has been) paid,? ($N)" to "received $1 for invoice", "\\b(invoice|order|ticket) (?:no\\.? |number |#)\\d{2,6}\\b(?=.*\\d)" to "$1",
        "^(?:\\d{1,2}|two|three|four|five|six) ((?:\\p{L}+ )?\\p{L}+s and (?:a |some )?\\p{L}+) (?:came to|were|was|cost(?: me)?|for|total(?:l?ed)?) ($N)$" to "$1 $2",
        "\\b\\d+(?:\\.\\d+)? ?(?:kgs?|kilos?|grams?|litres?|liters?|ml|lbs?) (?:of )?(?=\\p{L}+.*\\d)(?!.*\\b(?:each|per|at|a (?:kg|kilo|litre|liter))\\b)" to "",
        // ---- money that came in ----
        "^(?:i )?(?:got|made|earned) ($N) in tips\\b.*$" to "received tips $1", "^(?:i )?(?:got|made|earned) ($N) tips$" to "received tips $1",
        "^(\\p{L}+) money from (?:the |my )?\\p{L}+,? ($N) (?:into|in|to) (.+)$" to "received $2 from $1 into $3", "^(?:i )?rented out (?:the |my |our )?[^,\\d]+,? ($N)( cash)?.*$" to "earned $1$2 from rent",
        "^(?:i )?(?:tutored|worked|cleaned|babysat|taught|mowed|played|delivered|painted|drove|fixed)\\b[^\\d]* and (?:earned|made|got) ($N)(.*)$" to "earned $1$2",
        "\\b(?:a |the |my )?(?:client|customer|buyer|tenant|lodger) paid (?:me )?(?:the |a |his |her )?(?:(?:second|first|other|final|last|remaining) )?(?:half|part|instal?lment|deposit|invoice|balance|rest),? ($N)" to "received $1 from client", "^(?:i )?got ($N) rent from\\b.*$" to "received $1 for rent",
        // ---- who owes whom ----
        "^(\\p{L}+) needed ($N)(?: for [^,\\d]*?)?,? so i (?:gave|lent|sent) (?:it|that)(?: to)?(?: him| her| them)?,? (?:and )?(?:he|she|they)(?:'ll| will| has to| have to).*$" to "lent $1 $2",
        "^(?:i'?m )?(?:still )?owing (?:to )?(\\p{L}+) ($N)" to "i owe $1 $2", "\\b(?:returned|gave back|paid back) (\\p{L}+)'s ($N)" to "paid $1 back $2",
        "\\b(\\p{L}+) (?:got|covered|paid(?: for)?|bought) my (\\p{L}+(?: \\p{L}+)?),? ($N),? (?:and |so )+i owe (?:him|her|them)\\b.*$" to "i owe $1 $3 for $2",
        "^(?:the |my )?(?:neighbou?r|friend|cousin|colleague|roommate|flatmate|brother|sister|boss),? (\\p{L}+),? (?:came (?:over |by |round )?and )?(?=(?:borrowed|returned|lent|gave)\\b)" to "$1 ",
        // ---- where it went ----
        "^(?:i )?dipped into (?:my |the )?(\\p{L}+) for ($N),? (?:and )?(?:now )?(?:it'?s |it is )?(?:now )?in (?:my |the )?(\\p{L}+)$" to "moved $2 from $1 to $3", "\\btook (?:out )?($N) (?:cash out|out in cash)\\b" to "withdrew $1",
        "\\bpaid (?:for )?the (gas|water|light|electric|electricity|internet|wifi|phone|cable) ($N)" to "paid $1 bill $2", "(?<=\\d) and the (gas|water|light|electric|electricity|internet|wifi|phone|cable) ($N)" to " and $1 bill $2",
        ",? (?:the )?bill was (?=$N)" to " ", "\\b(?:rikshaw|riksha|rickshah|rikshow|ricksaw)\\b" to "rickshaw", "\\bfor (?:the|our|my) little ones?\\b" to "for the baby",
        "\\bincome tax\\b" to "tax", "\\breturned cheque penalty\\b" to "cheque penalty fee", "\\b(?:and |n )?(\\p{L}+) skipped\\b" to "", "\\bfifty[ -]fifty\\b|\\b50[ -]50\\b" to "50/50", "\\bwe're\\b" to "we are", "\\bthey're\\b" to "they are", "\\bthat's\\b" to "that is", "\\bbrekkie\\b" to "breakfast",
    ).map { (a, b) -> Regex(a, I) to b }

    private val COUNTS = "a one two three four five six seven eight nine ten eleven twelve".split(" ").withIndex().associate { (i, w) -> w to maxOf(i, 1) }
    private fun many(w: String) = (w.toIntOrNull() ?: COUNTS[w.lowercase()] ?: 1).toBigDecimal()
    private fun String.sum() = trim('$', ' ').trimEnd('.', ',').replace(",", "").toBigDecimal()
    private fun java.math.BigDecimal.said() = setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    private const val HOW = "\\d{1,2}|a|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"

    /** Sayings that take a little arithmetic. */
    private val WORKED: List<Pair<Regex, (List<String>) -> String>> = listOf<Pair<String, (List<String>) -> String>>(
        // "Split an uber with Tom, 9 each": it was 18.
        "^(?:i |we )?(?:split|shared|halved) (?:an?|the|some|our)? ?(.+?) (?:with|between me and) (?:my )?(\\p{L}+),? (?:it was |that'?s |so )?($N)(?: dollars| bucks)? (?:each|apiece|a piece|per person|a head)$" to { g -> "${g[1]} ${(g[3].sum() * 2.toBigDecimal()).said()} split with ${g[2]}" },
        // "36, I paid, two friends owe me 12 each"
        "(?:,? (?:and )?i paid(?: (?:it all|for (?:it|all|everyone|everybody)))?)?,? (?:and )?($HOW|\\d) (?:of (?:my|the) )?(?:friends|people|others|mates|colleagues|coworkers|cousins)(?: each)? (?:still )?owe me ($N)(?: dollars| bucks)?(?: each)?$" to { g -> ", friends owe me ${(if ("each" in g[0]) many(g[1]) * g[2].sum() else g[2].sum()).said()}" },
        "($HOW) adults?(?: tickets?)?(?: at| for)? ($N)(?: each)?,? (?:and |plus )?($HOW) (?:child|kid|children|kids|senior|student)s?(?: tickets?)?(?: at| for)? ($N)(?: each)?" to { g -> "tickets ${(many(g[1]) * g[2].sum() + many(g[3]) * g[4].sum()).said()}" },
        "^(.+?)(?: was| came to| cost)? ($N),? (?:and |plus )?(?:we |i )?(?:left|gave|tipped)(?: another)? ($N) (?:for|to) the (?:waiter|waitress|driver|server|barber|staff|rider|porter|guy|lady|cleaner|delivery \\p{L}+)$" to { g -> "${g[1]} ${(g[2].sum() + g[3].sum()).said()}" },
        "^(.+?) ($N) (?:plus|and|\\+) ($N) (?:for )?(?:the )?(?:insurance|delivery|service|shipping|tax|vat|booking fee|packing|packaging|handling|corkage)(?: fee| charge)?$" to { g -> "${g[1]} ${(g[2].sum() + g[3].sum()).said()}" },
        "^(\\d{1,2}|$HOW) ((?:\\p{L}+ )?(\\p{L}+?)e?s) (?:at|for) ($N)(?: dollars| bucks| caps)? (?:a|an|per|each) \\3$" to { g -> "${g[2]} ${(many(g[1]) * g[4].sum()).said()}" },
        "^(.+?) ($N) (?:there|going|to go|one way),? (?:and|plus) ($N) (?:back|coming back|going back|returning|return)$" to { g -> "${g[1]} ${(g[2].sum() + g[3].sum()).said()}" },
        "\\bboth ways,? ($N) each(?: way)?" to { g -> (g[1].sum() * 2.toBigDecimal()).said() },
        "^(?:$HOW) of us (?:had|ate|got|shared) (.+?) (?:for|at) ($N),? (?:and )?i paid,? (?:and |so )?(?:the )?(?:other )?(?:two|three|four|five|others|\\d)?,? ?((?:\\p{L}+,? )+?and \\p{L}+),? (?:all )?owe me\\b.*$" to { g -> "${g[1]} ${g[2]} split with ${g[3]}" },
        "\\b(?:did|cut|fixed|washed|repaired|sewed|cleaned|groomed) ($HOW) ((?:\\p{L}+ )?\\p{L}+s)(?: (?:in|at) my \\p{L}+)? (?:at|for) ($N) each( cash| in cash)?" to { g -> "earned ${(many(g[1]) * g[3].sum()).said()}${g[4]} from ${g[2]}" },
        "^($HOW) dozen ([^,\\d]+?),? (?:at )?($N) (?:a|per|the)(?: dozen)?$" to { g -> "${g[2]} ${(many(g[1]) * g[3].sum()).said()}" },
        "^half[- ]price ([^,\\d]+?),? (?:the )?(?:ticket|tag|label|sign|sticker)(?: price)? (?:said|was|says|had) ($N)$" to { g -> "${g[1]} ${(g[2].sum() / 2.toBigDecimal()).said()}" },
        "^(.+?) ($N) with (?:a |the |my )?(\\d{1,2}) ?(?:%|percent|per cent) (?:\\p{L}+ )?(?:discount|off|reduction|coupon)$" to { g -> "${g[1]} ${(g[2].sum() * (100.toBigDecimal() - g[3].sum()) / 100.toBigDecimal()).said()}" },
        "^(.+?) $N,? (?:and |so |but )?(?:i )?gave (?:him|her|them|the \\p{L}+) ($N),? (?:and |, )?(?:i )?(?:told|said)(?: him| her| them)?(?: to)? keep (?:the change|the rest|it)$" to { g -> "${g[1]} ${g[2]}" },
        "^(\\p{L}+) and (?:i|me) (?:shared|split|had) (?:a |an |the )?($N) (?:dollar |buck |caps? )?(\\p{L}+(?: \\p{L}+)?),? (?:and )?(?:he|she|they|\\1) paid\\b.*$" to { g -> "i owe ${g[1]} ${(g[2].sum() / 2.toBigDecimal()).said()} for ${g[3]}" },
        "^(?:i |we )?went (?:dutch|halves|halfsies) with (\\p{L}+) on (?:a |an |the |our )?($N) (?:dollar |buck |caps? )?(\\p{L}+(?: \\p{L}+)?),? (?:and )?(?:he|she|they|\\1) paid\\b.*$" to { g -> "i owe ${g[1]} ${(g[2].sum() / 2.toBigDecimal()).said()} for ${g[3]}" },
        "^(?:\\d|three|four|five|six) of us (?:ate|had food|had dinner|had lunch|went out|dined),? (?:me,? )?((?:\\p{L}+,? )+?and \\p{L}+),? ($N) (?:in )?(?:total|altogether|all in),? i paid$" to { g -> "food ${g[2]} split with ${g[1]}" },
        "^(.*?) (?:was |were )?on me(?: today| tonight)?,? ($N) for me,? ((?:\\p{L}+,? )*and \\p{L}+),? (?:and )?they each owe me $N$" to { g -> "${g[1]} ${g[2]} split with ${g[3]}" },
    ).map { (a, b) -> Regex(a, I) to b }

    private const val HOURS = "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"
    private val HOUR = Regex("(?<=\\p{L}) at (?:$HOURS|noon|midnight)(?=,.*\\d| (?:this|in the|tonight)\\b.*\\d)", I)
    private val PLOT = Regex("(?: (?:from|at|in|on|to|by|of))? ?\\b(?:plot|gate|platform|terminal|floor|seat|lane|unit|chapter|season|episode) (?:$HOURS|\\d{1,3})\\b(?=.*\\d)", I)

    /** "Opened the shop at seven", "Nadia from plot six": numbers in words that are no sums. Taken out before anything is cut into pieces. */
    fun noSums(text: String): String = PLOT.replace(HOUR.replace(text, ""), "")

    fun plain(line: String): String {
        var s = noSums(line)
        for ((from, to) in WORKED) s = from.replace(s) { m -> runCatching { to(m.groupValues) }.getOrDefault(m.value) }
        for ((from, to) in ALL) s = from.replace(s, to)
        return if (s == line) line else s.replace(Regex(" {2,}"), " ").trim(' ', ',')
    }

    // ---- not about money that moved ----

    private val ASKING = Regex("^(?:(?:hey|so|and|ok|please|umm?),? )*(?:how (?:much|many|long|do|does|did|can|is|are|come)|what(?:'?s| is| are| did| do| was| if)?|when(?:'?s)?|where(?:'?s)?|why|who(?:'?s)?|which|(?:is|are|am|was|were|does|do|did|should|shall|would|will|could|has|have) (?:i|you|we|he|she|it|they|sam|my|the|this|that|there|rent|\\p{L}+)|can (?:i|you|we|u))\\b", I)
    private val HELPING = Regex("\\b(?:log|add|note|track|record|write|put|save|enter|categori[sz]e|mark)\\b", I)
    private val CHAT = Regex("^(?:thanks?|thank (?:u|you)|thx|ty|cheers|ugh+|lol|haha+|wow|omg|cool|nice|great|okay?|yay|damn|bruh|delete (?:everything|all)|it(?:'?s| is) (?:raining|hot|cold|late|snowing|so)|i(?:'?m| am) (?:tired|bored|broke|sad|happy|hungry|fine)|good (?:morning|night|evening|day)|love you|bye|see you|hi there|hello there|happy (?:birthday|new year|eid|diwali)|merry christmas|i(?:'?m| am) (?:so |really )?(?:broke|tired|bored|sleepy)|remind me|lemme know|let me know|you'?re |undone the|show (?:me )?(?:last|this|my)|it (?:rained|snowed))\\b", I)
    private val NOT_DONE = Regex("\\b(?:thinking of|thinking about) (?:getting|buying)\\b|\\bwants paying\\b|\\b(?:did ?n'?t|have ?n'?t|not) (?:pay|paid) (?:it |him |her |them )?yet\\b|\\bwas on (?!me\\b|my\\b|visa|the|offer|sale|bkash|cash|card)\\p{L}+(?: today)?$|\\b(?:almost|nearly) (?:bought|paid|spent|got)\\b|\\b(?:did ?n[o']?t|dint|didnt|haven'?t|have not|never) (?:spend|spent|buy|bought|pay|paid) (?:anything|a thing|any money)\\b|\\bnothing (?:spent|bought) today\\b|\\bso (?:it was )?(?:nothing|free)$|\\bbut (?:i )?(?:did ?n'?t|didnt|decided not to|changed my mind)(?: in the end| buy it| get it)?$|\\b(?:salary|pay|wages|rent) should be\\b|\\b(?:his|her|their|\\p{L}+'s) treat\\b|\\b(?:don'?t|do not|dont) owe (?:him|her|them|anyone) (?:anything|a thing)\\b|\\bsalary is (?:late|not in|delayed)\\b", I)
    private val NOT_MONEY = Regex("\\b(?:meeting|class|call|appointment|flight|train|exam) is at \\d|\\bphone number\\b|\\bi(?:'?m| am) \\d{1,2} (?:next|today|tomorrow|years)|\\b\\d+ (?:miles|km|kilomet(?:er|re)s) (?:to|away|from)\\b", I)
    private val NOT_YET = Regex("^(?:i )?(?:need|have|want|got|must|should|gotta|plan|going|gonna) (?:to )?(?:pay|buy|get|order)\\b", I)

    /** Why a line has nothing to write down, or null when it may have. */
    fun nothing(line: String): String? {
        val priced = Regex("(?<![\\p{L}\\d])\\$?\\d|\\b(?:two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|\\p{L}+teen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred|thousand|dollars?|bucks?)\\b", I).containsMatchIn(line)
        val s = line.trim().trimEnd('?', '!', '.', ' ')
        return when {
            NOT_DONE.containsMatchIn(s) -> "Okay, nothing to write down then."
            NOT_MONEY.containsMatchIn(s) && Regex("\\d[\\d.,]*").findAll(s).count() == 1 -> "That doesn't sound like money. Try something like “coffee 5”."
            priced -> null
            NOT_YET.containsMatchIn(s) -> "Tell me when it's paid, and how much it was."
            HELPING.containsMatchIn(s) -> null
            CHAT.containsMatchIn(s) -> "Tell me what you spent, like “coffee 5”."
            ASKING.containsMatchIn(s) && s.split(" ").size > 2 -> "I can't answer that one. Try “how much on food?” or “who owes me?”."
            else -> null
        }
    }

    // ---- slips of the finger in the words that matter most ----

    private val KEY = ("received withdrew withdraw salary bought paid lent borrowed borrow cash bank wallet savings credit spent earned sold transferred returned bill groceries lunch dinner breakfast coffee " +
        "the from just didn't yesterday today refund deposit owes owed ticket medicine electricity internet").split(" ")

    /** "lnt sma 10" is "lent sam 10". [known] says whether a word is fine the way it is. */
    fun repaired(line: String, names: Collection<String>, known: (String) -> Boolean): String {
        if (line.length > 400) return line
        return line.split(" ").joinToString(" ") { w ->
            val clean = w.trim(',', '.', '!', '?', ':', ';').lowercase()
            if (KEY.any { k -> clean.startsWith(k) && clean.length > k.length } || clean.length < 3 || clean.any { !it.isLetter() } || clean in KEY || known(clean)) w
            else {
                val room = if (clean.length >= 7) 2 else 1
                val near = (names.map { it.lowercase() }.filter { ' ' !in it && it.length >= 3 } + KEY).map { it to off(clean, it) }.filter { (k, d) -> d <= room && (k[0] == clean[0] || d == 1 && k.length > 4) && !(d == 1 && k.length == clean.length && k.length <= 4 && k.toSet() != clean.toSet()) }.minByOrNull { it.second }?.first
                if (near == null) w else w.lowercase().replace(clean, near)
            }
        }
    }

    /** Letters added, left out, changed or swapped. */
    private fun off(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 2) return 9
        val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }
}
