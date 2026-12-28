package app.hishab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SectionsTest {
    private val cash = Account(1, "Cash", AccountType.CASH)
    private fun own(name: String, vararg words: String) = OwnSection(Category.own(name, Ready.signFor(name)), words.toList())
    private fun book(vararg s: OwnSection, without: Set<Category> = emptySet()) = Book(Money("CAPS"), listOf(cash), sections = s.toList(), without = without)
    private fun kind(p: Parser, text: String) = (p.parse(text) as ParseResult.Ok).entries.single().category?.label

    private fun check(b: Book, vararg pairs: Pair<String, String?>) {
        val p = Parser(b)
        val wrong = pairs.mapNotNull { (text, want) -> runCatching { kind(p, text) }.getOrElse { "! ${it.message}" }.takeIf { it != want }?.let { "$text: wanted $want, got $it" } }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** The common ones know their words the moment they are opened. */
    @Test fun commonOnesWork() = check(
        book(own("Pets"), own("Education"), own("Beauty"), own("Car"), own("Coffee")),
        "vet 40" to "Pets", "cat food 12" to "Pets", "dog food from the market 9" to "Pets", "new collar for the puppy 7" to "Pets", "hot dog 4" to "Food", "fish and chips 9" to "Food",
        "tuition 300" to "Education", "photocopies 2" to "Education", "chemistry textbook 45" to "Education", "exam fee 30" to "Education",
        "haircut 15" to "Beauty", "nail polish 6" to "Beauty", "petrol 40" to "Car", "car wash 8" to "Car", "bus 2" to "Travel", "latte 5" to "Coffee", "lunch 9" to "Food", "rent 600" to "Bills", "shoes 50" to "Shopping",
    )

    /** What it is called doesn't have to be the name we thought of. */
    @Test fun otherNamesMeanTheSame() {
        for (name in listOf("My dogs", "Animals", "cat", "Pet care")) check(book(own(name)), "vet 40" to name, "kibble 20" to name)
        for (name in listOf("School", "Study", "University")) check(book(own(name)), "tuition 300" to name, "textbook 45" to name)
        assertEquals("paw", Ready.signFor("Puppies")); assertEquals("car", Ready.signFor("Motorbike"))
    }

    @Test fun howClose() {
        for ((a, b) in listOf("bus" to "car", "yacht" to "boat", "taxi" to "car", "train" to "car", "puppies" to "puppy", "beehive" to "hive", "glaze" to "clay", "bread" to "coffee", "tea" to "coffee", "medicine" to "vet", "novel" to "book", "canoe" to "boat", "ferry" to "boat", "honey" to "bees", "school" to "university", "ship" to "boat", "guitar" to "piano"))
            println("EXAM $a $b ${"%.2f".format(Meaning.nearest(a, listOf(b)))}")
    }

    /** One nobody thought of: its name, a few examples, and what is close to them in meaning. */
    @Test fun nicheOnesWork() {
        check(book(own("Boat", "mooring", "sail repair")), "mooring 80" to "Boat", "sail repair 40" to "Boat", "boat engine 300" to "Boat", "ferry engine 20" to "Boat", "lunch 9" to "Food")
        check(book(own("Bees", "hive", "beekeeping")), "new hive 60" to "Bees", "beekeeping suit 45" to "Bees", "beehive frames 20" to "Bees", "coffee 4" to "Food")
        check(book(own("Pottery", "clay", "kiln")), "clay 12" to "Pottery", "kiln time 15" to "Pottery", "pottery class 25" to "Pottery", "rice 5" to "Food")
    }

    /** The ones from the start are no different: they can be renamed or thrown out. */
    @Test fun nothingIsFixed() {
        val meals = OwnSection(Category.own("Meals", "food"))
        val b = book(meals, without = setOf(Category.FUN))
        check(b, "lunch 9" to "Meals", "pizza 12" to "Meals", "bus 2" to "Travel", "cinema 12" to null)
        assertEquals(listOf("Meals", "Travel", "Shopping", "Bills", "Health", "Giving", "Other"), b.kinds.map { it.label })
        assertEquals(Category.FOOD, meals.kind.base)
        assertEquals(meals.kind, Category.valueOf(meals.kind.name))
    }

    /** What the owner put right beats everything, and a word can be thrown out of a section. */
    @Test fun theOwnerIsRight() {
        val pets = own("Pets")
        assertEquals("Food", kind(Parser(book(pets), learned = mapOf("cat food" to Learned(Category.FOOD))), "cat food 5"))
        assertEquals("Pets", kind(Parser(book(pets), learned = mapOf("tofu" to Learned(pets.kind))), "tofu 5"))
        assertEquals(false, kind(Parser(book(own("Pets", "-rabbit"))), "rabbit 15") == "Pets")
        // Saying it works for one's own sections as well.
        assertEquals("Pets", kind(Parser(book(pets)), "tofu 5 under pets"))
        assertNull(book().kindNamed("pets"))
    }
}
