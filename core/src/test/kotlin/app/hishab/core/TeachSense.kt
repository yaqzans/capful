package app.hishab.core

import java.io.DataOutputStream
import java.io.File
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Makes `sense.bin` from labelled sentences. Runs only while the file `~/.cache/hishab-train/people/teach` exists. See tools/words/README.md. */
class TeachSense {
    private val home = File(System.getProperty("user.home"), ".cache/hishab-train/people")

    private val book = Book(Money("USD", Locale.US), listOf(
        Account(1, "Cash", AccountType.CASH), Account(2, "Citibank", AccountType.BANK), Account(3, "bKash", AccountType.WALLET),
        Account(4, "Savings", AccountType.SAVINGS), Account(5, "Visa", AccountType.CREDIT)))

    @Test fun teach() {
        assumeTrue(File(home, "teach").exists())
        val parser = Parser(book)
        parser.sense = null
        val data = mutableListOf<Triple<Set<String>, Char, String>>()
        var names = 0; var found = 0; val missed = StringBuilder(); var skipped = 0
        for (f in File("../tools/words/sentences").listFiles()!!.sorted()) for (line in f.readLines()) {
            val (k, who, text) = line.split(" | ", limit = 3).takeIf { it.size == 3 } ?: continue
            val (clues, someone) = runCatching { parser.cluesOf(text) }.getOrNull() ?: run { skipped++; null } ?: continue
            data += Triple(clues, k.trim()[0], text)
            if (k.trim()[0] in "LRBPD") { names++; if (someone != null && who.lowercase().split(" ").last() in someone.lowercase()) found++ else missed.append("$who <> $someone | $text\n") }
        }
        // The phrases the rules were made with, as well.
        for (f in listOf("phrases.txt", "phrases-typed.txt", "phrases-spoken.txt", "phrases-learned.txt")) for (line in javaClass.getResourceAsStream("/$f")!!.bufferedReader().readLines()) {
            val (text, want) = line.split("=>").map(String::trim).takeIf { it.size == 2 } ?: continue
            if (" + " in want || want[0].uppercaseChar() !in Sense.KINDS) continue
            val clues = runCatching { parser.cluesOf(text) }.getOrNull()?.first ?: continue
            data += Triple(clues, want[0].uppercaseChar(), text)
        }
        val out = StringBuilder("${data.size} sentences, $skipped skipped, names $found of $names\n")
        fun Set<String>.rule() = first { it.startsWith("rule ") }[5]
        val mixed = data.shuffled(kotlin.random.Random(3))
        var right = 0; var ruled = 0; var sureRight = 0; var sure = 0
        val wrong = StringBuilder()
        val perKind = Sense.KINDS.associateWith { IntArray(2) }
        for (fold in 0 until 5) {
            val sense = Sense.train(mixed.filterIndexed { i, _ -> i % 5 != fold }.map { it.first to it.second })
            for ((clues, k, text) in mixed.filterIndexed { i, _ -> i % 5 == fold }) {
                val (got, p) = sense.of(clues).first()
                val rule = clues.rule()
                if (got == k) right++ else wrong.append("$k got $got ${(p * 100).toInt()}% rule $rule | $text\n")
                if (rule == k) ruled++
                perKind.getValue(k).let { it[1]++; if (got == k) it[0]++ }
                if (p >= 0.6) { sure++; if (got == k) sureRight++ }
            }
        }
        out.append("rules alone ${ruled * 100 / data.size}%, learned ${right * 1000 / data.size / 10.0}%, when sure ${sureRight * 1000 / sure / 10.0}% of ${sure * 100 / data.size}%\n")
        out.append(perKind.entries.joinToString { "${it.key} ${it.value[0]}/${it.value[1]}" }).append("\n")
        val all = Sense.train(data.map { it.first to it.second })
        val file = File("src/main/resources/sense.bin")
        DataOutputStream(file.outputStream().buffered()).use(all::write)
        out.append("${file.length() / 1024} KB\n")
        File(home, "teach.out").writeText("$out\n--- wrong\n$wrong\n--- names\n$missed")
        println(out)
    }
}
