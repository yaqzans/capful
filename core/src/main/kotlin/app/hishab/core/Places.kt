package app.hishab.core

/**
 * Finds accounts by what people call them: "bKash", "b cash", "bikash" and "my wallet" for cash.
 * Phones write down names like bKash the way they sound, so sounding alike is enough.
 */
internal class Places(book: Book, words: Words, taken: Set<String>) {
    private val exact: Map<String, Long> = buildMap {
        words.accounts.forEach { (word, type) ->
            // Someone without a credit card who says "credit card" still means the one card they have.
            val account = book.first(type) ?: if (type == AccountType.CREDIT && word !in setOf("cc", "visa")) book.first(AccountType.BANK) else if (word.endsWith("card")) book.first(AccountType.CREDIT) else null
            account?.let { put(word, it.id) }
        }
        val named = book.accounts.map { it.id to it.name.lowercase().trim() }
        named.forEach { (id, name) ->
            val joined = name.filter { it.isLetterOrDigit() }
            val stem = joined.removeSuffix("bank")
            if (stem != joined && stem.length >= 3) {
                putIfAbsent(stem, id)
                put("$stem bank", id)
            }
            if (joined.length >= 3) put(joined, id)
        }
        named.forEach { (id, name) -> if (name.isNotEmpty()) put(name, id) }
        words.nicknames.forEach { (nickname, name) -> get(name)?.let { put(nickname, it) } }
        taken.forEach(::remove)
    }
    private val sounds: Map<String, Pair<String, Long>> = book.accounts.mapNotNull { a ->
        val name = a.name.lowercase().filter { it.isLetter() }
        // Names that are ordinary words, like Rocket, have to be typed as they are.
        if (name.length < 4 || name in ORDINARY || name in words.accounts || name in taken) null else sound(name).takeIf { it.length >= 3 }?.let { it to (name to a.id) }
    }.toMap()
    private val longest = exact.keys.maxOfOrNull { it.count { c -> c == ' ' } + 1 } ?: 1
    private val known = words.categories.keys

    /** The account that starts at [at], and how many words its name takes up. */
    fun find(pieces: List<String>, at: Int): Pair<Long, Int>? {
        for (size in minOf(maxOf(longest, 2), pieces.size - at) downTo 1) {
            val some = pieces.subList(at, at + size)
            exact[some.joinToString(" ")]?.let { id -> return if (size > 1 || isPlace(pieces, at)) id to size else null }
            if (size <= 2) alike(some)?.let { return it to size }
        }
        return null
    }

    private fun alike(some: List<String>): Long? {
        if (some.any { w -> w.any { !it.isLetter() && it != '-' } }) return null
        if (some.size == 2 && (some[0].length > 4 || some[0] in LITTLE || some[0] in exact)) return null
        val word = some.joinToString("").filter { it.isLetter() }
        if (word.length < 4 || (some.size == 1 && (word in known || word in exact || word in LITTLE))) return null
        sounds[sound(word)]?.let { (name, id) -> if (distance(word, name) <= 2 + (some.size - 1)) return id }
        if (some.size == 2) return null
        return sounds.values.firstOrNull { (name, _) -> name.length >= 5 && word[0] == name[0] && distance(word, name) <= 1 }?.second
    }

    /** "my wallet" is where money is. "a wallet" is something to buy, and so is a birthday card. */
    private fun isPlace(pieces: List<String>, at: Int): Boolean {
        val word = pieces[at]
        val before = pieces.getOrNull(at - 1)
        val after = pieces.getOrNull(at + 1)
        val pointed = before in setOf("my", "with", "from", "using", "in", "via", "by", "of", "on", "to", "into", "through", "used", "use")
        return when (word) {
            "wallet", "purse", "pocket" -> pointed && after != "money"
            "card" -> pointed || before == "the" || before == "paid" || (after == null && before?.any { it.isDigit() } == true)
            "cash" -> after != "back"
            "visa" -> after !in setOf("fee", "fees", "application", "office", "interview") && before !in setOf("tourist", "student", "work")
            else -> true
        }
    }

    companion object {
        private val ORDINARY = "rocket wise square chime cash savings bank upay curve monzo revolutnot current simple ally".split(" ").toSet()
        private val LITTLE = "a an the i me my by in on at to of for and with from some paid got buy pay add put cash back bus was is it or".split(" ").toSet()

        /** What is left of a word when only the sound counts: "bikash", "bcash" and "bee cash" are all "bksh". */
        fun sound(word: String): String {
            val hard = StringBuilder()
            word.forEachIndexed { i, c ->
                val next = word.getOrNull(i + 1)
                hard.append(when {
                    c == 'c' && next in setOf('e', 'i', 'y') -> 's'
                    c == 'c' && next != 'h' -> 'k'
                    c == 'q' -> 'k'
                    c == 'z' -> 's'
                    c == 'p' && next == 'h' -> 'f'
                    c == 'h' && i > 0 && word[i - 1] == 'p' -> null
                    else -> c
                } ?: return@forEachIndexed)
            }
            return hard.filterIndexed { i, c -> i == 0 || (c !in "aeiouy" && c != hard[i - 1]) }.toString()
        }

        fun distance(a: String, b: String): Int {
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return row[b.length]
        }
    }
}
