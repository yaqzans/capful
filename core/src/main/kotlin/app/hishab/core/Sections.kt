package app.hishab.core

/** Sections people often open, with the words that usually belong in them. Only a head start: whatever the owner does counts for more. */
class Ready private constructor(val name: String, val sign: String, private val also: Set<String>, val words: List<String>) {
    private val keys: Set<String> by lazy { words.map { Parser.keyOf(it) }.toSet() }

    companion object {
        val all: List<Ready> by lazy {
            Ready::class.java.getResourceAsStream("/sections.txt")?.bufferedReader()?.readLines().orEmpty().filter { '|' in it && !it.startsWith("#") }.map { l ->
                val (name, sign, also, words) = l.split("|")
                Ready(name, sign, also.split(",").toSet(), words.split(","))
            }
        }

        /** What is on the pictures that no ready section uses. */
        private val PICTURES = mapOf(
            "boat" to listOf("boat", "ship", "sailing", "yacht"), "bike" to listOf("bicycle", "bike", "cycling", "motorcycle"), "book" to listOf("book", "books", "reading", "novel", "magazine"), "music" to listOf("music", "guitar", "piano", "concert"),
            "camera" to listOf("camera", "photo", "photography", "film"), "ring" to listOf("ring", "jewelry", "wedding", "gold"), "cake" to listOf("cake", "birthday", "party", "bakery"), "wash" to listOf("laundry", "washing", "cleaning"),
            "heart" to listOf("love", "date", "charity", "girlfriend"), "phone" to listOf("phone", "mobile", "smartphone"), "tools" to listOf("tools", "pottery", "carpentry", "construction"), "plant" to listOf("garden", "farm", "bees", "flowers"),
        )

        private fun plain(name: String) = name.lowercase().replace(Regex("^(?:my|the|our) "), "").replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex(" {2,}"), " ").trim()

        /** The one meant by a name somebody typed: "my dogs" is Pets. */
        fun find(name: String): Ready? {
            val n = plain(name)
            fun hit(w: String) = all.find { plain(it.name) == w } ?: all.find { w in it.also }
            return hit(n) ?: hit(n.removeSuffix("s")) ?: hit(n + "s") ?: n.split(Regex(" (?:and|or|n) | & |, ?")).takeIf { it.size > 1 }?.firstNotNullOfOrNull { hit(it.trim()) }
        }

        /** Which sections would have use for these: each with where its things are in [notes], the fullest first. */
        fun ideas(notes: List<String>): List<Pair<Ready, List<Int>>> {
            val keys = notes.map { Parser.keyOf(it) }
            return all.map { r -> r to keys.indices.filter { i -> keys[i].let { k -> k in r.keys || k.substringAfterLast(' ').let { it.length > 3 && it in r.keys } } } }.filter { it.second.size >= 3 }.sortedWith(compareBy({ -it.second.size }, { it.first.words.size }))
        }

        /** What is left of a name that says something: "skincare stuff", "all my car expenses" and "hair & nails" are skincare, car, and hair and nails. */
        fun parts(name: String): List<String> = plain(name.replace("&", " and ").replace("+", " and ").replace("/", " and ")).split(Regex(" (?:and|or|n|und|y) |, ?")).map { p -> p.split(" ").filter { it !in FILLER }.joinToString(" ") }.filter { it.isNotEmpty() }
        private val FILLER = "stuff things thing expenses expense spending costs cost items item products product supplies general misc related all other money budget fund bills category section the my our for of".split(" ").toSet()

        /** Everything the library has for a name, also when it is two in one. */
        fun wordsFor(name: String): List<String> = meant(name).flatMap { it.words }.distinct()

        /** "Skin care routine" is skincare, "my scooter" a motorbike, "hobby: painting" art, and "household" all that a home needs. */
        fun meant(name: String): List<Ready> {
            find(name)?.let { r -> return listOf(r) + more(r) }
            return parts(name).flatMap { p ->
                val w = p.split(" ")
                find(p)?.let(::listOf) ?: (minOf(3, w.size - 1) downTo 1).firstNotNullOfOrNull { n -> w.windowed(n).mapNotNull { find(it.joinToString(" ")) }.takeIf { it.isNotEmpty() } }
                    // A word it has no section for, but close to the name of one: "kicks", "attire".
                    ?: w.filter { it.length > 3 }.firstNotNullOfOrNull { x -> all.map { r -> r to Meaning.nearest(x, listOf(r.name.lowercase()) + r.also.filter { ' ' !in it }) }.maxBy { it.second }.takeIf { it.second >= 0.78 }?.first }?.let(::listOf).orEmpty()
            }.flatMap { listOf(it) + more(it) }.distinct()
        }
        /** The sections of the library that have this word in them. */
        fun having(word: String): Set<Ready> = owners[word] ?: owners[word.removeSuffix("s")] ?: emptySet()
        private val owners: Map<String, Set<Ready>> by lazy { HashMap<String, MutableSet<Ready>>().also { m -> all.forEach { r -> r.words.forEach { m.getOrPut(Parser.keyOf(it).removeSuffix("s")) { mutableSetOf() } += r } } } }
        /** Some names are wide: what belongs in their parts belongs in them. */
        private val WIDE = mapOf("Home" to listOf("Furniture", "Kitchen", "Cleaning"), "Beauty" to listOf("Skincare", "Makeup", "Hair", "Nails", "Perfume"), "Clothes" to listOf("Jewellery"), "Kids" to listOf("Baby", "Toys"), "Education" to listOf("Books", "Stationery", "Exams", "Tuition"), "Sports" to listOf("Gym", "Football", "Cricket", "Tennis", "Running", "Swimming"),
            "Hobbies" to listOf("Art", "Knitting", "Photography", "Music", "Books"), "Pets" to listOf("Aquarium"), "Car" to listOf("Fuel"), "Eating out" to listOf("Delivery food", "Bubble tea"), "Groceries" to listOf("Vegetables", "Meat", "Bakery"), "Holidays" to listOf("Visa"), "Gadgets" to listOf("Computer", "Smart home"), "Garden" to listOf("Plants"), "Doctor" to listOf("Teeth"), "Medicine" to emptyList(), "Commute" to listOf("Taxi"))
        private fun more(r: Ready): List<Ready> = WIDE[r.name].orEmpty().mapNotNull { n -> all.find { it.name == n } }

        /** A picture for a name nobody thought of, by what it means. */
        fun signFor(name: String): String = find(name)?.sign ?: plain(name).split(" ").firstNotNullOfOrNull { w ->
            PICTURES.entries.map { (sign, like) -> sign to Meaning.nearest(w, like) }.maxBy { it.second }.takeIf { it.second > 0.62 }?.first
        } ?: plain(name).split(" ").firstNotNullOfOrNull { w -> all.map { it to Meaning.nearest(w, it.words.filter { x -> ' ' !in x } + it.name.lowercase()) }.maxBy { it.second }.takeIf { it.second > 0.5 }?.first?.sign } ?: "tag"
    }
}

/** Decides whether something belongs in a section the owner opened. */
internal class Sections(private val book: Book) {
    private val taken: Map<String, Category>
    private val points: List<Pair<Category, List<String>>>
    private val thrownOut = book.sections.associate { s -> s.kind to s.words.filter { it.startsWith("-") }.map { Parser.keyOf(it.drop(1)) }.toSet() }

    init {
        val all = LinkedHashMap<String, Category>()
        points = book.sections.filter { it.kind.base.let { b -> b == it.kind } }.map { s ->
            val not = s.words.filter { it.startsWith("-") }.map { it.drop(1) }.toSet()
            val own = s.words.filter { !it.startsWith("-") }
            val label = Parser.keyOf(s.kind.label)
            val given = Ready.wordsFor(s.kind.label).filter { it !in not }
            // What the owner said themselves beats what usually belongs there, and that beats an older section's.
            (own + label).forEach { w -> all[Parser.keyOf(w)] = s.kind }
            s.kind to (own + given + label).flatMap { it.split(" ").takeIf { w -> w.size == 1 }.orEmpty() }.distinct()
        }
        // Of two sections that both have it, the one with less in it is the more exact one: a lipstick is makeup before it is beauty.
        book.sections.filter { it.kind.base == it.kind }.map { it to Ready.wordsFor(it.kind.label) }.filter { it.second.isNotEmpty() }.sortedBy { it.second.size }.forEach { (s, given) ->
            val not = s.words.filter { it.startsWith("-") }.map { Parser.keyOf(it.drop(1)) }.toSet()
            given.forEach { w -> Parser.keyOf(w).let { k -> if (k !in not) all.putIfAbsent(k, s.kind) } }
        }
        taken = all.filterKeys { it.isNotEmpty() }
    }

    val any get() = taken.isNotEmpty()
    private val theirs = book.sections.filter { it.kind.base == it.kind }.flatMap { s -> (s.words.filter { !it.startsWith("-") } + s.kind.label).map { Parser.keyOf(it) }.filter { ' ' !in it && it.length >= 4 }.map { it to s.kind } }.toMap()

    /** Single words of each section, as points on the map of meanings. */
    val words: Map<String, Category> by lazy { points.flatMap { (k, w) -> w.map { it to k } }.toMap() }

    /** Sections the library has words for. */
    private val known: Set<Category> = book.sections.filter { Ready.meant(it.kind.label).isNotEmpty() }.map { it.kind }.toSet()
    /** The words of each name that say something, with what they are called. */
    private val named: List<Pair<Category, List<String>>> = book.sections.filter { it.kind.base == it.kind }.map { s -> s.kind to Ready.parts(s.kind.label).flatMap { it.split(" ") }.filter { it.length > 2 }.distinct() }
    private val byName: Map<String, Category> = named.flatMap { (k, w) -> w.map { it to k } }.toMap()

    /** "Chess clock" and "luna vet" say it themselves. */
    private fun saysSo(all: List<String>): Category? = all.indices.reversed().firstNotNullOfOrNull { i ->
        val w = all[i].removeSuffix("'s"); val k = byName[w] ?: byName[w.removeSuffix("s")] ?: byName[w + "s"] ?: return@firstNotNullOfOrNull null
        k.takeIf { w !in thrownOut[k].orEmpty() && !(i < all.lastIndex && "$w ${all[i + 1]}" in ITS_OWN) && !(i > 0 && "${all[i - 1]} $w" in ITS_OWN) }
    }

    private fun one(w: String) = taken[w] ?: taken[w.removeSuffix("s")] ?: taken[w + "s"] ?: if (w.endsWith("es")) taken[w.dropLast(2)] else null

    /** [together] tells whether two words are a thing of their own: a hot dog is no dog. */
    fun of(key: String, together: (String) -> Boolean): Category? {
        if (!any) return null
        val all = key.split(" ")
        one(key)?.let { return it }
        for (size in minOf(3, all.size) downTo 2) all.windowed(size).firstNotNullOfOrNull { one(it.joinToString(" ")) }?.let { return it }
        saysSo(all)?.let { return it }
        // What it is comes last, before "from", "for" and the like.
        val head = all.indexOfFirst { it in JOINING }.let { if (it <= 0) all.size else it }
        val order = (0 until head).reversed() + (head until all.size)
        for (i in order) {
            val hit = one(all[i]) ?: continue
            fun two(a: Int) = ownThing(all[a], all[a + 1], together)
            if (i > 0 && two(i - 1) || i < all.lastIndex && two(i)) continue
            return hit
        }
        return null
    }

    private fun ownThing(a: String, b: String, together: (String) -> Boolean) = "$a $b".let { it in ITS_OWN || together(it) }

    /** Nothing says so, but it is very close in meaning to what is in there. What everybody has a place for has to be closer still. */
    fun near(key: String, together: (String) -> Boolean, known: (String) -> Double): Category? {
        if (!any) return null
        val all = key.split(" ").takeWhile { it !in JOINING }
        // A beehive is a hive.
        all.reversed().firstNotNullOfOrNull { w -> theirs.entries.find { (own, k) -> w.length > own.length + 1 && w.endsWith(own) && w !in thrownOut[k].orEmpty() } }?.let { return it.value }
        val alone = all.indices.reversed().filter { i -> !(i > 0 && ownThing(all[i - 1], all[i], together) || i < all.lastIndex && ownThing(all[i], all[i + 1], together)) }.map { all[it] }
        alone.firstNotNullOfOrNull { w -> best(w, known(w)) }?.let { return it }
        // "Bottle of red wine", "food for luna": what comes after says what it is about.
        return null
    }

    /** The section a word belongs in, by the dictionary first and then by how near it is. [least] is lower when nothing else has a place for it. */
    private fun best(w: String, least: Double): Category? {
        if (w.length < 3) return null
        // It has a well known section of its own, and that one isn't open: coffee is not tea.
        val other = Ready.find(w)
        val strict = least >= VERY_CLOSE
        val open = named.filter { w !in thrownOut[it.first].orEmpty() }
        open.map { (k, names) -> k to (names.maxOfOrNull { Links.of(w, it) } ?: 0.0) }.maxByOrNull { it.second }?.takeIf { it.second >= if (strict) 0.7 else 0.45 }?.let { return it.first }
        if (other != null && points.none { (k, _) -> Ready.find(k.label) === other }) return null
        // Jeans are clothes, however near they are to what people wear in a gym. Only a section nobody thought of may still want them.
        val theirsAlready = Ready.having(w).isNotEmpty()
        points.filter { (k, _) -> w !in thrownOut[k].orEmpty() && !(theirsAlready && k in known) }.map { (k, words) -> k to Meaning.nearest(w, words) }.maxByOrNull { it.second }?.takeIf { it.second >= least }?.let { return it.first }
        if (strict) return null
        return open.filter { !(theirsAlready && it.first in known) }.map { (k, names) -> k to (names.filter { !Links.siblings(w, it) }.maxOfOrNull { Meaning.relation(w, it) } ?: -2.0) }.maxByOrNull { it.second }?.takeIf { it.second >= if (least > CLOSE) RELATED + 0.3 else RELATED }?.first
    }

    /** The owner said that this doesn't belong there. */
    fun refused(key: String, kind: Category) = key.split(" ").any { it in thrownOut[kind].orEmpty() }

    companion object {
        /** How close it has to be: nothing else has a place for it, a general one like shopping has, or it plainly belongs somewhere else. */
        const val CLOSE = 0.6
        const val CLOSER = 0.7
        const val VERY_CLOSE = 0.8
        /** Nearer than words of their sort usually are. */
        const val RELATED = -0.6
        private val ITS_OWN = setOf("hot dog", "hot dogs", "corn dog", "corn dogs", "dog tag", "cat fish", "bar soap", "chocolate bar", "candy bar", "game pie")
        private val JOINING = "from at for with to on in of and by after before".split(" ").toSet()
    }
}
