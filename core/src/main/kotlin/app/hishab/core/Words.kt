package app.hishab.core

/** The words the app knows before it has learned anything. Some depend on where the money is from. */
internal class Words private constructor(code: String) {
    private fun set(words: String): Set<String> = words.trim().split(Regex("\\s+")).toSet()

    val accounts: Map<String, AccountType> = buildMap {
        listOf("cash", "pocket", "wallet", "purse", "hand cash", "cash in hand").forEach { put(it, AccountType.CASH) }
        listOf("savings", "saving", "stash", "savings account", "piggy bank", "rainy day fund", "rainy day", "emergency fund", "nest egg", "savings pot", "savings jar").forEach { put(it, AccountType.SAVINGS) }
        listOf("bank", "card", "debit", "debit card", "bank card", "atm card", "bank account", "current account", "checking account", "checking", "salary account", "giro account").forEach { put(it, AccountType.BANK) }
        listOf("mobile wallet", "phone wallet", "digital wallet", "e wallet", "ewallet", "mobile money", "wallet app").forEach { put(it, AccountType.WALLET) }
        listOf("credit card", "creditcard", "cc", "mastercard", "master card", "visa", "amex").forEach { put(it, AccountType.CREDIT) }
    }

    /** Other spellings people use for a wallet's name. */
    val nicknames: Map<String, String> =
        mapOf("bikash" to "bkash", "b-kash" to "bkash", "bkash wallet" to "bkash", "mpesa" to "m-pesa", "gpay" to "google pay")

    val categories: Map<String, Category> = buildMap {
        fun add(c: Category, words: String) = set(words).forEach { put(it.replace('-', ' '), c) }
        add(
            Category.FOOD,
            """food breakfast brunch lunch dinner supper snack water tea coffee latte espresso cappuccino matcha boba
            milkshake smoothie slushie slushy juice soda coke pepsi cola beer wine drink drinks milk egg eggs bread rice noodles pasta
            pizza burger fries sandwich wrap kebab shawarma falafel taco burrito sushi ramen curry biryani dosa samosa
            salad soup steak chicken fish meat fruit apple banana vegetables veggies chips crisps chocolate candy sweets
            cookie biscuit cake donut doughnut bagel croissant bakery icecream gelato restaurant cafe diner takeout
            takeaway meal grocery groceries supermarket starbucks mcdonalds kfc subway dominos doordash deliveroo
            foodpanda iftar sehri tiffin fuchka jhalmuri kopi teh mango mangoes doner jackfruit guava litchi pitha rosogolla mishti hilsa ilish bhuna khichuri haleem luchi porota chotpoti shingara paratha roti dal naan thali momo dumplings hotdog brownie muffin
            lassi borhani redbull cha singara milktea singapuri adobo lumpia pancit jollof suya nihari paneer puri pani-puri bbq barbecue ramen teriyaki muesli yoghurt lentils beans plantain ugali energy-drink gum icecreams ubereats zomato swiggy grubhub panera chipotle wendys popeyes""",
        )
        add(
            Category.TRANSPORT,
            """transport travel bus train metro tram taxi cab uber lyft bolt grab gojek careem pathao rickshaw tuktuk cng auto autorickshaw car van truck motorbike motorcycle tank tyre tires boda bodaboda matatu jeepney tricycle okada keke ojek songthaew rideshare ride-share taxis jeep ola indrive obhai shohoz bolt petro octane cab carwash
            ferry flight plane airport fare fuel petrol diesel gasoline parking toll scooter bike ride ticket hotel
            hostel airbnb""",
        )
        add(
            Category.SHOPPING,
            """shopping wipes formula padlock textbook highlighters cardigan jumper sponge sponges clothes shirt tshirt pants jeans dress skirt jacket coat hoodie shoes shoe sneakers socks bag
            hat watch jewelry gadget phone laptop charger cable headphones earbuds case book books notebook pen toy
            toys soap shampoo toothpaste makeup perfume furniture lamp amazon ebay ikea walmart zara
            shein temu aliexpress daraz aarong etsy uniqlo adidas nike target flipkart myntra mug shampoo tissue tissues towel
            raincoat umbrella stylus nib nibs seedling seedlings vinyl font fonts sticker stickers slippers sandals panjabi saree kurta lungi dress tie belt wallet purse cap earphones airpods powerbank mouse keyboard monitor tablet
            ipad iphone samsung headset controller scrubs case cover newspaper magazine stationery diapers nappies fabric tailor printer ink plant paint nails tool tools bulb""",
        )
        add(
            Category.BILLS,
            """bill rent mortgage electricity power gas heating internet wifi broadband mobile recharge topup
            netflix spotify youtube icloud claude chatgpt openai anthropic cursor copilot github gemini perplexity midjourney adobe canva notion figma
            dropbox disney hulu hbo crunchyroll audible patreon discord telegram zoom microsoft vercel aws godaddy namecheap vpn nordvpn surfshark
            linkedin duolingo udemy coursera subscription renewal insurance bills fee fees charge tax vat fine loan-payment tuition
            school laundry cleaning cleaner repair repairs domain hosting maid plumber electrician landlord wasa desco tutor tuitions coaching
            semester exam course lesson lessons daycare babysitter nanny accountant airtime data load electric bundle bundles stamps postage sim membership garbage postage courier parcel""",
        )
        add(
            Category.HEALTH,
            """health medicine med meds pill pills vitamins vitamin doctor hospital clinic pharmacy dentist therapy
            therapist gym yoga checkup glasses haircut barber salon napa ibuprofen melatonin tylenol advil paracetamol panadol prescription syrup inhaler pediatrician physio bandage bandages dentist xray vaccine
            spa massage manicure facial contacts optician""",
        )
        add(
            Category.FUN,
            """fun movie movies cinema concert game games steam playstation xbox nintendo party club bar pub museum
            zoo park bowling karaoke hobby theatre theater festival picnic turf football cricket billiards pool snooker arcade ps5 roblox fortnite
            pubg valorant genshin robux compshop skin diamonds battlepass lottery gacha concert """,
        )
        add(
            Category.GIVING,
            "gift gifts present charity donate donated donation tithe offering zakat sadaqah church mosque temple fundraiser beggar beggars homeless orphanage fitra qurbani tipped donated donate salami eidi flowers bouquet ",
        )
        if (code == "USD" || code == "CAD") put("gas", Category.TRANSPORT)
    }

    /** What people call this currency when typing. */
    val currency: Set<String> = buildSet {
        add(code.lowercase())
        Currencies.symbols[code]?.lowercase()?.takeIf { s -> s.all { it.isLetter() } }?.let(::add)
        addAll(
            when (code) {
                Currencies.CAPS -> set("cap caps bottlecap bottlecaps")
                "BDT" -> set("tk taka")
                "INR", "PKR", "NPR", "LKR" -> set("rs rupee rupees")
                "GBP" -> set("pound pounds quid")
                "EUR" -> set("euro euros")
                "JPY" -> set("yen")
                "CNY" -> set("yuan rmb")
                "KRW" -> set("won")
                "PHP", "MXN", "ARS", "CLP", "COP" -> set("peso pesos")
                "NGN" -> set("naira")
                "AED" -> set("dirham dirhams dhs")
                else -> if (Currencies.symbols[code] == "$") set("dollar dollars bucks") else emptySet()
            },
        )
    }

    val multipliers: Map<String, Long> = buildMap {
        put("thousand", 1_000L); put("grand", 1_000L); put("million", 1_000_000L)
        listOf("lakh", "lac", "lakhs").forEach { put(it, 100_000L) }
    }

    val lend = set("lent lend loan loaned owes owe")
    val borrow = set("borrow borrowed")
    val back = set("back returned return repaid")
    val received = set("got received get")
    val gave = set("gave give")
    val income = set("takings pension benefit benefits grant gig royalties royalty earnings payout salary paycheck paycheque payday wages wage bonus income refund refunded allowance freelance cashback stipend dividend dividends interest commission scholarship")

    /** Adds to the price instead of being a separate thing: "45 shirt tax 2.50". */
    val extras = set("fee fees charge tax vat delivery tip tips shipping")

    /** A number before one of these counts things, so it is not a price. */
    val units = set("pk pkt pcs packs pack cups cup pcs pieces piece kg g lb lbs oz ml mg gb tb mb liters litres liter litre inch inches km miles packs pack packets packet bottles bottle boxes box cans can plates plate bags pairs pair days nights hrs hr hours gallon gallons cartons carton rolls roll minutes people persons am pm percent % dozen")

    val withdraw = set("atm withdraw withdrew withdrawn withdrawal cashout")
    val transfer = set("transfer transferred moved move")
    val deposit = set("deposit deposited")

    /** Never useful in a note. */
    val filler = set("paid spent bought via using")

    /** Dropped from the start or end of a note, kept in the middle ("bus to work"). */
    val edges = EDGES

    /** The word that was probably meant: "cofee" is coffee. Only for longer words, where one slip can't make another word. */
    fun nearly(word: String): String? =
        if (word.length < 5 || word.any { !it.isLetter() }) null
        else categories.keys.filter { it.length >= 6 && it[0] == word[0] && oneSlip(word, it) }.takeIf { all -> all.map(categories::get).distinct().size == 1 }?.first()

    /** Names of money other than [currency]. A sum in one of these can't be added as it is. */
    val foreign: Set<String> =
        if (code == Currencies.CAPS) emptySet()
        else set("dollar dollars bucks usd euro euros eur taka tk bdt rupee rupees inr yen yuan rmb peso pesos naira dirham dirhams riyal riyals ringgit baht gbp quid") - currency -
            (if (Currencies.symbols[code] == "$") set("bucks usd dollar dollars") else emptySet())

    /** One letter missing, extra, wrong or swapped with its neighbour. */
    private fun oneSlip(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        val start = a.zip(b).takeWhile { it.first == it.second }.size
        val (x, y) = a.drop(start) to b.drop(start)
        return x.drop(1) == y || y.drop(1) == x || x.drop(1) == y.drop(1) ||
            (x.length > 1 && y.length > 1 && x[0] == y[1] && x[1] == y[0] && x.drop(2) == y.drop(2))
    }

    companion object {
        val EDGES = "a an the i me my for from on by with in at to of got and last + - & = it was is were our some we so then also just".split(" ").toSet()

        /** Mom and dad are given money far more often than they are lent it. */
        val FAMILY = "mom mum mommy mummy dad daddy mother father ma baba abbu ammu wife husband son daughter kid kids grandma grandpa grandmother grandfather brother sister nephew niece".split(" ").toSet()

        /** Things that can only be paid for online, so hardly ever with notes and coins. */
        private val ONLINE = (
            "netflix spotify youtube icloud claude chatgpt openai anthropic cursor copilot github gemini perplexity midjourney grok adobe canva notion figma dropbox disney hulu hbo " +
                "crunchyroll audible patreon discord zoom microsoft vercel aws godaddy namecheap vpn nordvpn surfshark linkedin duolingo udemy coursera domain hosting steam " +
                "playstation psn xbox nintendo kindle twitch roblox fortnite valorant pubg aliexpress temu shein amazon ebay subscription airbnb paypal"
            ).split(" ").toSet()

        fun isOnline(key: String) = " online " in " $key " || key.split(" ").any { it in ONLINE }

        /** Everyday words and shops from everywhere, by what they are for. Made by tools/train-words.py. */
        private val trained: Pair<Map<String, Category>, Map<String, Category>> by lazy {
            val kinds = mapOf('F' to Category.FOOD, 'T' to Category.TRANSPORT, 'S' to Category.SHOPPING, 'B' to Category.BILLS, 'H' to Category.HEALTH, 'U' to Category.FUN, 'G' to Category.GIVING, 'O' to Category.OTHER)
            val words = HashMap<String, Category>()
            val shops = HashMap<String, Category>(16_000)
            Words::class.java.getResourceAsStream("/words.txt")?.bufferedReader()?.forEachLine { line ->
                if (line.startsWith("#")) return@forEachLine
                val (what, kind, list) = line.split(" ", limit = 3)
                val into = if (what == "words") words else shops
                list.split("|").forEach { into[it] = kinds.getValue(kind[0]) }
            }
            // Written by hand, so these win. A name with a space in it is looked up like a shop's.
            Words::class.java.getResourceAsStream("/more-words.txt")?.bufferedReader()?.forEachLine { line ->
                if (!line.startsWith("#") && line.length > 2) line.substring(2).split("|").forEach { (if (' ' in it) shops else words)[it] = kinds.getValue(line[0]) }
            }
            words to shops
        }

        /** Dishes, drinks, clothes, medicines, products and places from everywhere, by name. Made by tools/words/world.py. */
        private val world: Map<String, Char> by lazy {
            val all = HashMap<String, Char>(60_000)
            Words::class.java.getResourceAsStream("/world.txt")?.bufferedReader()?.forEachLine { line ->
                if (!line.startsWith("#") && line.length > 2) line.substring(2).split("|").forEach { all[it] = line[0] }
            }
            all
        }

        private val MARKS = Regex("\\p{M}+")
        private fun plain(s: String) = java.text.Normalizer.normalize(s.replace('ı', 'i').replace('ł', 'l').replace('ø', 'o').replace('đ', 'd').replace('’', '\''), java.text.Normalizer.Form.NFKD).replace(MARKS, "")

        /** The kind of a thing whose name is one letter away from [word]: one missing, one too many, one wrong or two swapped. */
        fun worldNearly(word: String): Category? {
            val w = plain(word)
            fun close(a: String): Boolean {
                if (a.length !in w.length - 1..w.length + 1 || a[0] != w[0]) return false
                val same = a.commonPrefixWith(w).length
                val x = a.substring(same); val y = w.substring(same)
                return x.drop(1) == y || x == y.drop(1) || x.drop(1) == y.drop(1) || x.length > 1 && y.length > 1 && x[0] == y[1] && x[1] == y[0] && x.drop(2) == y.drop(2)
            }
            return world.keys.firstOrNull { ' ' !in it && world[it] != 'P' && close(it) }?.let { world(it) }
        }

        /** What a thing with this name is, in one or in many. A place only counts when [places] is set: "paris" alone, not "paris baguette". */
        fun world(name: String, places: Boolean = false): Category? {
            val n = plain(name)
            val hit = world[n] ?: world[n.replace('-', ' ')] ?: world[n.removeSuffix("s")] ?: world[n.removeSuffix("es")] ?: (if (n.endsWith("ies")) world[n.dropLast(3) + "y"] else null) ?: world[n + "s"]
            // An everyday word alone means too many things: wire is hardware, and also a way to send money.
            val common = if (' ' in n || '-' in n) Int.MAX_VALUE else minOf(Meaning.rank(n), Meaning.rank(n.removeSuffix("s")))
            return when (hit) {
                'F' -> Category.FOOD.takeIf { common > 5_000 }
                'S' -> Category.SHOPPING.takeIf { common > 12_000 }
                'H' -> Category.HEALTH
                'T' -> Category.TRANSPORT
                'P' -> if (places) Category.TRANSPORT else null
                else -> null
            }
        }

        fun trained(word: String): Category? = trained.first[word]
        fun shop(name: String): Category? = trained.second[name]

        /** Reads the word list ahead of time, so the first thing typed isn't slow. */
        fun warmUp() { trained; world; Meaning.warmUp() }

        private val cache = java.util.concurrent.ConcurrentHashMap<String, Words>()
        fun of(code: String): Words = cache.getOrPut(code) { Words(code) }
    }
}
