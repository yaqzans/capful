package app.hishab.core

/**
 * Two people can be called John. The first one is "John", the next "John B" until they get a name of their own. Whether it is the same
 * one is asked, unless the owner said that it always is.
 */
object Namesakes {
    /**
     * What is known about who somebody is. [said] is the name in the sentence, [now] who it is written down for, [all] who it could be.
     * [always] when that was settled before, [settled] when there is nothing left to ask.
     */
    data class Same(val said: String, val now: String, val all: List<String>, val always: Boolean = false, val settled: Boolean = always, /** Made just now. */ val new: Boolean = false)

    /** Everybody that "John" could be: John, John B, John Smith. Of "John B" there is only one. */
    fun of(name: String, people: Collection<String>): List<String> = people.filter { it.equals(name, true) || it.startsWith("$name ", true) }.distinctBy { it.lowercase() }

    /** A name for the next one. */
    fun next(name: String, people: Collection<String>): String = ('B'..'Z').map { "$name $it" }.firstOrNull { n -> people.none { it.equals(n, true) } } ?: "$name ${people.size}"

    /**
     * Who the [entries] are about, before they are written down. [people] in the order they were last heard of. Null when there is
     * nothing to say about it: somebody new, or somebody there is only one of, like a mother or a boss.
     */
    fun look(entries: List<Entry>, people: List<String>, owed: Collection<String>, owes: Collection<String>, always: (String) -> String?): Same? {
        val said = entries.mapNotNull { it.person }.distinctBy { it.lowercase() }.singleOrNull()?.takeIf { it != Parser.FRIENDS && !it.equals("Someone", true) } ?: return null
        if (said.lowercase().split(" ").last() in ONE_OF) return null
        val all = of(said, people); if (all.isEmpty()) return null
        always(said)?.let { a -> all.find { it.equals(a, true) } }?.let { return Same(said, it, all, always = true) }
        // Money that comes back comes from somebody who had some.
        val back = entries.all { it.kind == Kind.REPAY || it.kind == Kind.PAY_BACK }
        if (back) all.filter { a -> (if (entries[0].kind == Kind.REPAY) owed else owes).any { it.equals(a, true) } }.singleOrNull()?.let { return if (all.size == 1) null else Same(said, it, all, settled = true) }
        if (back && all.size == 1) return null
        return Same(said, if (all.size == 1) said else all.first(), all)
    }

    /** What was borrowed from one to pay another. Whoever isn't owed that much gets the rest to keep: a debt is never less than nothing. */
    fun passedOn(entries: List<Entry>, owes: (String) -> Long): List<Entry> {
        // "Paid Jack 10 from savings", and Jack is still owed: that is not spent, it goes back.
        val (loan, back) = entries.takeIf { passed(it) } ?: return entries.flatMap { e ->
            val owed = if (e.kind == Kind.EXPENSE && e.person == null && e.paidBack == 0L && e.note.isNotBlank() && (e.category == null || e.category == Category.GIVING || e.category == Category.OTHER)) owes(e.note) else 0
            if (owed <= 0) listOf(e) else e.copy(kind = Kind.PAY_BACK, category = null, person = e.note.replaceFirstChar(Char::uppercase), note = "").let { p -> listOfNotNull(p.copy(amount = minOf(owed, e.amount)), p.copy(kind = Kind.EXPENSE, amount = e.amount - owed, category = Category.GIVING).takeIf { it.amount > 0 }) }
        }
        val owed = owes(back.person!!).coerceIn(0, back.amount)
        val rest = back.copy(kind = Kind.EXPENSE, amount = back.amount - owed, category = Category.GIVING)
        return listOfNotNull(loan, back.copy(amount = owed).takeIf { owed > 0 }, rest.takeIf { it.amount > 0 })
    }
    fun passed(entries: List<Entry>): Boolean = entries.size == 2 && entries[0].kind == Kind.BORROW && entries[1].kind == Kind.PAY_BACK && entries[0].amount == entries[1].amount && !entries[0].person.equals(entries[1].person, true)

    /** The same for a sentence with more than one person in it. With a whole crowd nothing is asked. */
    fun lookAll(entries: List<Entry>, people: List<String>, owed: Collection<String>, owes: Collection<String>, always: (String) -> String?): List<Same> {
        val each = entries.filter { it.person != null }.groupBy { it.person!!.lowercase() }.values.mapNotNull { look(it, people, owed, owes, always) }
        return if (each.size > 2) each.filter { it.settled } else each
    }

    /** "Took 50 from another John": the sentence without it, and that it is somebody else. */
    fun another(text: String, people: Collection<String>): String? =
        OTHER.findAll(text).firstOrNull { m -> people.any { it.equals(m.groupValues[1], true) || it.startsWith(m.groupValues[1] + " ", true) } }?.let { text.replaceRange(it.range, it.groupValues[1].replaceFirstChar(Char::uppercase)) }

    enum class Answer { SAME, ALWAYS, OTHER }

    /** An answer to "is it the same John?", said or typed. A name out of [s] is somebody to pick. */
    fun answer(text: String, s: Same): Pair<Answer, String>? {
        val t = text.trim().trimEnd('.', '!').replace('’', '\'').lowercase()
        val name = Regex.escape(s.said.lowercase())
        s.all.find { it.equals(t, true) }?.let { if (!s.settled || !it.equals(s.now, true)) return Answer.SAME to it }
        s.all.find { t == "always ${it.lowercase()}" }?.let { return Answer.ALWAYS to it }
        fun says(p: String) = Regex(p).matches(t)
        return when {
            says("(?:yes,? )?(?:it's |it is )?always(?: this| the same)?(?: one| $name| person)?") -> Answer.ALWAYS to s.now
            says("(?:no,? )?(?:it's |it is |that's |that was |this is )?(?:to |from |for |with )?(?:another|a different|a new|new|different|not the same|not this|not that|some other|the other|other|someone else|somebody else)(?: one| $name| person| guy| somebody)?") && !(s.settled && t == "other") -> Answer.OTHER to s.now
            s.settled -> null
            says("no|nope") -> Answer.OTHER to s.now
            says("(?:yes|yeah|yep|yup|sure)?,? ?(?:it's |it is )?(?:the )?(?:same(?: one| $name| person)?|this time|just this time|just this once|this $name)?") && t.isNotEmpty() -> Answer.SAME to s.now
            else -> null
        }
    }
    private val OTHER = Regex("\\b(?:another|a different|a new|some other|a second|my other|the other) (\\p{L}{2,})\\b", RegexOption.IGNORE_CASE)
    /** Most people have one of these. */
    private val ONE_OF = "mom mum mam mommy mummy mama dad daddy papa baba mother father wife husband boss landlord landlady girlfriend boyfriend partner fiance fiancee ammu abbu ammi abbi amma abba work office company bank insurance".split(" ").toSet()
}
