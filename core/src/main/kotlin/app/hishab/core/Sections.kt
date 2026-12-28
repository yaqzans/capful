package app.hishab.core

/** Sections people often open, with the words that usually belong in them. Only a head start: whatever the owner does counts for more. */
class Ready private constructor(val name: String, val sign: String, private val also: Set<String>, val words: List<String>) {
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
            val given = Ready.find(s.kind.label)?.words.orEmpty().filter { it !in not }
            // What the owner said themselves beats what usually belongs there, and that beats an older section's.
            (own + label).forEach { w -> all[Parser.keyOf(w)] = s.kind }
            given.forEach { w -> all.putIfAbsent(Parser.keyOf(w), s.kind) }
            s.kind to (own + given + label).flatMap { it.split(" ").takeIf { w -> w.size == 1 }.orEmpty() }.distinct()
        }
        taken = all.filterKeys { it.isNotEmpty() }
    }

    val any get() = taken.isNotEmpty()
    private val theirs = book.sections.filter { it.kind.base == it.kind }.flatMap { s -> (s.words.filter { !it.startsWith("-") } + s.kind.label).map { Parser.keyOf(it) }.filter { ' ' !in it && it.length >= 4 }.map { it to s.kind } }.toMap()

    /** Single words of each section, as points on the map of meanings. */
    val words: Map<String, Category> by lazy { points.flatMap { (k, w) -> w.map { it to k } }.toMap() }

    private fun one(w: String) = taken[w] ?: taken[w.removeSuffix("s")] ?: taken[w + "s"] ?: if (w.endsWith("es")) taken[w.dropLast(2)] else null

    /** [together] tells whether two words are a thing of their own: a hot dog is no dog. */
    fun of(key: String, together: (String) -> Boolean): Category? {
        if (!any) return null
        val all = key.split(" ")
        one(key)?.let { return it }
        for (size in minOf(3, all.size) downTo 2) all.windowed(size).firstNotNullOfOrNull { one(it.joinToString(" ")) }?.let { return it }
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
    fun near(key: String, together: (String) -> Boolean, known: (String) -> Boolean): Category? {
        if (!any) return null
        val all = key.split(" ").takeWhile { it !in JOINING }
        // A beehive is a hive.
        all.reversed().firstNotNullOfOrNull { w -> theirs.entries.find { (own, k) -> w.length > own.length + 1 && w.endsWith(own) && w !in thrownOut[k].orEmpty() } }?.let { return it.value }
        return all.indices.reversed().filter { i -> !(i > 0 && ownThing(all[i - 1], all[i], together) || i < all.lastIndex && ownThing(all[i], all[i + 1], together)) }.firstNotNullOfOrNull { i ->
            points.filter { all[i] !in thrownOut[it.first].orEmpty() }.map { (k, w) -> k to Meaning.nearest(all[i], w) }.maxByOrNull { it.second }?.takeIf { it.second >= if (known(all[i])) VERY_CLOSE else CLOSE }?.first
        }
    }

    /** The owner said that this doesn't belong there. */
    fun refused(key: String, kind: Category) = key.split(" ").any { it in thrownOut[kind].orEmpty() }

    private companion object {
        const val CLOSE = 0.62
        const val VERY_CLOSE = 0.8
        val ITS_OWN = setOf("hot dog", "hot dogs", "corn dog", "corn dogs", "dog tag", "cat fish", "bar soap", "chocolate bar", "candy bar", "game pie")
        val JOINING = "from at for with to on in of and by after before".split(" ").toSet()
    }
}
