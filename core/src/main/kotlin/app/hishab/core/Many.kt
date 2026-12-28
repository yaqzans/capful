package app.hishab.core

/** "Move all pizza to eating out": many old entries put right with one sentence. */
object Many {
    /** [to] is missing when there is no section called [named] yet. */
    class Wish(val entries: List<Entry>, val what: String, val named: String, val to: Category?)

    private val SAID = listOf(
        Regex("(?:please |can you |could you )?(?:move|put|change|switch|sort|set|file|make) (?:all|every|each|any)(?: of)?(?: the| my)? (.+?) (?:to|into|under|in|as) (?:the |my )?(.+?)(?: section| category| instead| please)*", RegexOption.IGNORE_CASE),
        Regex("(?:all|every|each)(?: of)?(?: the| my)? (.+?) (?:should be|should go|goes|go|belongs?|is|are|counts?)(?: (?:to|into|under|in|as))? (?:the |my )?(.+?)(?: section| category| instead| please)*", RegexOption.IGNORE_CASE),
    )
    private val THINGS = Regex(" (?:entries|entry|things|ones|purchases|orders|payments|spending|stuff)$", RegexOption.IGNORE_CASE)

    /** Null when the sentence is about something else, or nothing like it was ever written down. */
    fun read(text: String, book: Book, entries: List<Entry>, isPlace: (String) -> Boolean): Wish? {
        val said = text.trim().trimEnd('.', '!')
        if (said.any(Char::isDigit) || said.length > 100) return null
        val (what, named) = SAID.firstNotNullOfOrNull { it.matchEntire(said) }?.destructured?.let { (a, b) -> a.replace(THINGS, "").trim() to b.trim() } ?: return null
        if (what.isEmpty() || isPlace(named) || isPlace(what)) return null
        val key = Parser.keyOf(what)
        // "Move all shopping to fun" means the section, "move all pizza" what was bought.
        val from = book.kindNamed(what)
        val some = entries.filter { it.kind == Kind.EXPENSE && if (from != null) it.category == from else key.isNotEmpty() && " $key " in " ${Parser.keyOf(it.note)} " }
        if (some.isEmpty()) return null
        val to = book.kindNamed(named)
        return Wish(some.filter { it.category != to }, what.lowercase(), named, to)
    }
}
