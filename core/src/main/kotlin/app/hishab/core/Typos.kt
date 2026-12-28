package app.hishab.core

/**
 * People type "meds", "tfr 200 to savings" and "restaraunt". Short forms are written out, and a word nobody knows becomes the
 * everyday word it was meant to be: a letter missing, doubled, swapped or wrong, or the vowels left out ("prkng").
 * Names, and every word that is known, stay as they are.
 */
internal object Typos {
    private val SHORT: Map<String, String> = mapOf(
        "groc" to "groceries", "grocs" to "groceries", "grcry" to "groceries", "dinr" to "dinner", "dins" to "dinner", "din" to "dinner", "sarnie" to "sandwich", "sammich" to "sandwich", "bevs" to "drinks", "chinese" to "chinese food", "maccies" to "mcdonalds", "mcds" to "mcdonalds",
        "mcd" to "mcdonalds", "maccas" to "mcdonalds", "sbux" to "starbucks", "starbs" to "starbucks", "bking" to "burger king", "chkn" to "chicken", "veg" to "vegetables", "vegg" to "vegetables", "froyo" to "frozen yoghurt", "cuppa" to "tea",
        "elec" to "electricity", "elect" to "electricity", "electric" to "electric", "lecky" to "electricity", "leccy" to "electricity", "wi-fi" to "wifi", "wfi" to "wifi", "rnt" to "rent", "ubr" to "uber", "bll" to "bill", "bss" to "bus", "txi" to "taxi", "gft" to "gift", "gfts" to "gifts", "shs" to "shoes", "cff" to "coffee", "brd" to "bread", "mlk" to "milk", "wtr" to "water",
        "bsu" to "bus", "dgo" to "dog", "dg" to "dog", "ct" to "cat", "fsh" to "fish", "tol" to "toll", "crm" to "cream", "jkt" to "jacket", "bak" to "back", "bck" to "back", "ow" to "owe", "snt" to "sent", "gve" to "gave", "gv" to "gave", "lnt" to "lent", "brrwd" to "borrowed", "movd" to "moved", "mvd" to "moved", "lodedd" to "loaded", "loded" to "loaded", "cashd" to "cashed", "pulld" to "pulled", "outta" to "out of", "in2" to "into",
        "vsa" to "visa", "rikshw" to "rickshaw", "tshrts" to "tshirts", "gona" to "gonna", "gna" to "gonna", "sle" to "sale", "pymt" to "payment", "pmt" to "payment", "bfst" to "breakfast", "drnks" to "drinks", "hosp" to "hospital", "pharma" to "pharmacy", "supermkt" to "supermarket", "mkt" to "market", "govt" to "government", "yrly" to "yearly", "mthly" to "monthly", "crd" to "card", "dbt" to "debit", "csh" to "cash", "bnk" to "bank", "svgs" to "savings", "thn" to "then", "mch" to "much", "wrk" to "work", "skool" to "school", "sum" to "some", "ordr" to "order", "ea" to "each", "fr" to "for", "bf" to "boyfriend", "gf" to "girlfriend", "nephw" to "nephew", "inet" to "internet", "ins" to "insurance", "insur" to "insurance", "mort" to "mortgage", "util" to "utilities", "utils" to "utilities", "sub" to "subscription", "subs" to "subscription",
        "nflx" to "netflix", "yt" to "youtube", "ytp" to "youtube premium", "appt" to "appointment", "apt" to "appointment", "appts" to "appointments", "docs" to "doctors", "gp" to "doctor", "physio" to "physio", "rx" to "prescription", "presc" to "prescription", "pharm" to "pharmacy", "vits" to "vitamins", "meds" to "medicine", "med" to "medicine", "tabs" to "tablets",
        "uni" to "university", "hw" to "homework", "stationary" to "stationery", "pkg" to "package", "pkng" to "parking", "xport" to "transport", "bday" to "birthday", "b-day" to "birthday", "xmas" to "christmas", "pres" to "present", "prezzie" to "present", "tix" to "tickets", "tkt" to "ticket", "tkts" to "tickets",
        "tfr" to "transfer", "trf" to "transfer", "xfer" to "transfer", "tx" to "transfer", "wdraw" to "withdraw", "w/d" to "withdrew", "withdrawl" to "withdrew", "withdrawal" to "withdrawal", "dep" to "deposit", "acct" to "account", "acc" to "account", "sav" to "savings", "cc" to "credit card", "dc" to "debit card",
        "recvd" to "received", "rcvd" to "received", "recd" to "received", "rec'd" to "received", "refnd" to "refund", "reimb" to "reimbursed", "sal" to "salary", "comm" to "commission", "lended" to "lent", "loaned" to "loaned", "payed" to "paid", "pd" to "paid", "spnt" to "spent", "bght" to "bought", "bt" to "bought", "purch" to "bought",
        "tdy" to "today", "2day" to "today", "tday" to "today", "yday" to "yesterday", "ytd" to "yesterday", "tmrw" to "tomorrow", "tmr" to "tomorrow", "ystrday" to "yesterday", "ystrdy" to "yesterday", "wk" to "week", "mth" to "month", "mo" to "month",
        "tp" to "toilet paper", "tpaste" to "toothpaste", "shmp" to "shampoo", "deo" to "deodorant", "accs" to "accessories", "sneaks" to "sneakers", "trnrs" to "trainers", "tee" to "t-shirt", "tshrt" to "tshirt", "hdphones" to "headphones", "buds" to "earbuds", "misc" to "miscellaneous",
    ) - setOf("electric", "physio", "withdrawal", "loaned", "docs", "chinese", "din", "tabs", "ins", "tx", "sub", "mo", "veg", "comm", "sal", "buds")

    /** The words money is spoken about in. What was meant is almost always one of these. */
    private val USUAL: List<String> = """
        moved loaded cashed pulled loaned added sent gave owed charged credited brought ordered card visa bank cash stipend recharged tutoring mowing tenant lodger premium recharge cylinder together printing printouts
        paid spent bought received borrowed lent transferred transfer withdrew withdraw deposit deposited refund refunded salary wages bonus income commission payment savings wallet account credit invoice client customer returned repaid cashback allowance pension
        food lunch dinner breakfast brunch snack snacks groceries grocery supermarket market coffee latte cappuccino espresso tea juice water milk bread butter cheese eggs chicken beef fish meat rice pasta noodles pizza burger burgers sandwich sandwiches salad soup fries
        chocolate biscuits cookies cake icecream yoghurt fruit fruits vegetables bananas apples oranges tomatoes potatoes onions sushi tacos kebab shawarma sausage sausages roll rolls cream tuna curry biryani restaurant takeaway takeout bakery cafe drinks beer wine whisky soda smoothie dessert doughnut doughnuts mcdonalds starbucks subway dominos
        electricity electric internet broadband wifi phone mobile rent mortgage insurance water heating utilities subscription subscriptions netflix spotify youtube council taxes licence membership laundry cleaning cleaner plumber electrician repair repairs maintenance
        petrol diesel fuel parking taxi carwash hometown uber bolt train trains bus metro subway tram ferry flight flights airport ticket tickets toll mechanic tyres garage scooter bicycle rickshaw transport travel hotel hostel luggage passport
        doctor doctors dentist dentists hospital clinic pharmacy medicine medicines prescription vitamins paracetamol ibuprofen antibiotics bandages glasses optician physiotherapy therapy therapist vaccine appointment checkup massage
        clothes clothing jeans trousers shirt tshirt jacket jumper sweater hoodie dress skirt shoes sneakers trainers sandals boots socks underwear jewellery watch headphones earphones earbuds charger cable laptop keyboard computer television furniture mattress curtains towels detergent shampoo toothpaste deodorant makeup perfume lipstick haircut barber salon toys books notebook stationery batteries
        cinema arcade movie movies concert theatre museum festival party gaming games game football cricket swimming bowling karaoke gym fitness
        flowers bouquet anniversary gift gifts present presents birthday christmas wedding charity donation church mosque
        school college university tuition course courses textbook textbooks homework supplies exam lessons lesson daycare nursery babysitter
        amazon shelves order orders litter chemist kids nephew niece vet kitten puppy yesterday today tomorrow package postage courier delivery
    """.trim().split(Regex("\\s+")).distinct()

    /** Real words that are one slip away from a usual one. */
    val REAL = """
        goggles tapos tray trays skint galing gaming bills till tills tile tiles tiler rental renter lunchbox dine diner diners shirts shorts skirts boat boats boot coat coats cape caps cab cabs bun buns bin bins mint mints lint lime limes line lines rice dice mice price wine vine pear pears peas pea bean beans beam beet beets meal meals
        bed beds bead beads bread broad tent tents rant toy toys tow towing taxes texts bath bathe cloth cloths clove cloves glove gloves plumb plum plums prawn prawns lamp lamps lamb clay play player printer painter paint paints pint pints flat flats float slab salt malt mall malls mail nail nails sail tail tailor trailer trainer
        sitter setter letter latter ladder lotion lotions notion motion moped mopeds hostel hotel motel saloon balloon balloons candle candles handle cradle bridle bride groom broom brooms barber barbers farmer farmers former charm charms chart charts cart carts card cards court courts course corset socket sockets rocket pocket packet packets jacket racket
        petal petals pedal pedals medal medals metal rental dental mental gin inn ink inks pen pens pan pans pin pins pot pots pit cot cots hut hat hats mat mats net nets nut nuts oat oats oar rope ropes robe robes soap soaps soup soups soak sock sack sacks suck truck trucks track tracks trick
        brush brushes bush blush crush crash creche peach peaches beach bleach leash lease leasing loan loans loaf loaves leaf leek leeks leak week cheek check cheque cheques
    """.trim().split(Regex("\\s+")).toSet()

    private val WORD = Regex("(?<![\\p{L}\\d@#])[\\p{L}][\\p{L}'/-]*(?![\\p{L}\\d])|\\b2day\\b")
    private val WHO_COMES = Regex("(?:to|from|lent|gave|owe|owes|paid|with|for|and|sent|by|mr|mrs|ms|aunt|auntie|uncle) $", RegexOption.IGNORE_CASE)
    private val seen = HashMap<String, String?>()

    /** [known] says whether a word is somebody's name, a place, or anything else that has a meaning already. */
    fun fix(text: String, known: (String) -> Boolean): String {
        if (text.length > 600) return text
        // "Grocries54.20": the space was forgotten.
        val said = CONTEXT.fold(GLUED.replace(text, "$1 $2")) { t, (r, to) -> r.replace(t, to) }
        val out = mend(said, known)
        // Somebody who writes "gft" also writes "4 mom" and "2 savings". With whole words around it, 4 is a number.
        return if (out == said || out.count { it == ' ' } < 2) out else FOR.replace(TO.replace(out) { m -> if (NUMBER.findAll(out).count() > 1) " to " else m.value }) { m -> if (NUMBER.findAll(out).count() > 1) " for " else m.value }
    }

    private val GLUED = Regex("(?<![\\p{L}\\d])([\\p{L}]{4,})(\\d+(?:[.,]\\d+)?)(?![\\p{L}\\d])")
    private val NUMBER = Regex("\\d+(?:[.,]\\d+)*")
    // Never before something that can be counted: "4 shirts" are four.
    private val FOR = Regex("(?<=[\\p{L}\\d]) 4 (?=(?!\\p{L}+s\\b)\\p{L})")
    private val TO = Regex("(?<=[\\p{L}\\d]) 2 (?=(?:my |the )?(?:savings|bank|bkash|wallet|cash|checking|account|visa|paypal|mom|mum|dad|mosque|church|charity|temple)\\b)", RegexOption.IGNORE_CASE)

    private fun mend(said: String, known: (String) -> Boolean): String {
        return WORD.replace(said) { m ->
            val w = m.value; val low = w.lowercase()
            SHORT[low]?.let { return@replace it }
            if (low.length < 4 || known(low) || low in USUAL || ' ' in low) return@replace w
            // "Lent Tayla 20" is a name, and so is anything written with a capital in the middle of a sentence.
            val before = said.substring(0, m.range.first)
            if (w[0].isUpperCase() && before.isNotBlank() && !before.trimEnd().endsWith('.')) return@replace w
            val meant = synchronized(seen) { seen.getOrPut(low) { nearest(low) } } ?: return@replace w
            // After "to" or "from" somebody may come that nobody has heard of. Then only a sure slip counts.
            if (WHO_COMES.containsMatchIn(before) && slips(low, meant) > 1) w else meant
        }
    }

    private val CONTEXT: List<Pair<Regex, String>> = listOf(
        "\\bdr'?s? (?=visit|appt|appointment|fee|bill|check)" to "doctor ", "\\b(?:w|with) (?:the |my )?dr\\b(?!\\.? \\p{Lu})" to "with doctor", "\\bdocs? (?=appt|appointment|visit)" to "doctor ", "\\bgot pd\\b" to "got paid",
        "^bk (?=\\d)" to "burger king ", "\\b(gave|paid|pd|sent|give) (?:it )?bk\\b" to "$1 back", "\\b(me|him|her|them) bk\\b" to "$1 back", "\\bph (?=bill)" to "phone ", "\\bgas (?:n|&|and) elec\\w*" to "utilities",
        "\\btop ?up (bkash|nagad|paypal|wallet) " to "topped up $1 ", "\\bmed (?=bill|check)" to "medical ", "\\bice crm\\b|\\bicecrm\\b" to "ice cream", "\\bcar ?wsh\\b|\\bcarwsh\\b" to "car wash", "\\bbusticket\\b" to "bus ticket", "\\bdont? ?know how m\\w*ch\\b|\\b(?:dk|idk) how m\\w*ch\\b" to "don't know how much", "->" to " to ", "\\bteh (?=\\p{L})" to "the ", "\\b(?:pd|paid|payed) (\\p{L}+) b(?:a|c)?k\\b" to "paid $1 back", "^(rent|rnt|rnet|insurance|electricity|elec|wifi|internet|water|gas|council tax|tuition|fees|school fees|phone bill|mortgage|bills?) (?:pd|paid|payed) (?=\\d)" to "paid $1 ", "\\bwater (?:n|&|and) gas\\b" to "utilities", "^tenants? (?:pd|paid)(?: me)?(?: the)?(?: rnt| rent)? (?=\\d)" to "received rent from tenant ", "\\bchecki?n(?:g)?\\b(?!-)" to "bank",
    ).map { (a, b) -> Regex(a, RegexOption.IGNORE_CASE) to b }

    private fun nearest(w: String): String? {
        val most = if (w.length >= 8) 2 else 1
        val near = USUAL.asSequence().filter { kotlin.math.abs(it.length - w.length) <= most && (it[0] == w[0] || it.length > 4 && w.length > 4 && it[1] == w[0] && it[0] == w[1]) }
            .map { it to slips(w, it) }.filter { it.second <= most }.toList()
        // The one with the fewest slips. With two that are as near, the one that keeps the last letter too.
        near.minWithOrNull(compareBy({ it.second }, { if (it.first.last() == w.last()) 0 else 1 }, { USUAL.indexOf(it.first) }))?.let { return it.first }
        // "Desiel": the right letters in the wrong order.
        if (w.length > 4) USUAL.firstOrNull { it.length == w.length && it[0] == w[0] && it.last() == w.last() && it.toList().sorted() == w.toList().sorted() }?.let { return it }
        // "Prkng", "dinr", "chrgr": somebody left the vowels out.
        if (w.count { it in "aeiou" } * 3 <= w.length) bones(w).let { b -> if (b.length >= 3) USUAL.filter { it[0] == w[0] && bones(it) == b }.minByOrNull { it.length }?.let { return it } }
        return null
    }

    /** The consonants, without doubles. */
    private fun bones(w: String): String = buildString { for (c in w) if (c !in "aeiou'-" && (isEmpty() || last() != c)) append(c) }

    /** How many letters are missing, too many, wrong or swapped with the next one. */
    internal fun slips(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }
}
