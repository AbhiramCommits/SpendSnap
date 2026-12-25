package com.spendsnap.core.receipt

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Scores the parser on labelled receipts. Not a check: scripts/receipt_accuracy.sh sets
 * RECEIPTS to a JSONL file with the recognised text and the labels of each receipt.
 */
class ReceiptAccuracy {
    @Serializable
    private data class Labelled(
        val id: String,
        val millis: Long,
        val lines: List<PhotoLine>,
        val merchant: String,
        val date: String,
        val total: String,
    )

    @Test
    fun score() {
        val file = System.getenv("RECEIPTS")
        assumeTrue(file != null)
        val receipts = File(file!!).readLines().map { Json.decodeFromString<Labelled>(it) }
        val parser = ReceiptParser(dayFirst = System.getenv("MONTH_FIRST") == null, today = LocalDate.of(2026, 12, 25))
        val out = StringBuilder("id\tfield\tresult\tlabel\tread\n")
        receipts.forEach { receipt ->
            val read = parser.parse(receipt.lines.straighten())

            fun row(
                field: String,
                label: Any?,
                value: Any?,
                same: Boolean,
            ) = out.append(receipt.id, '\t', field, '\t')
                .append(
                    if (value == null) {
                        "empty"
                    } else if (same) {
                        "right"
                    } else {
                        "wrong"
                    },
                )
                .append("\t$label\t$value\n")

            row("merchant", receipt.merchant, read.merchant, similar(receipt.merchant, read.merchant.orEmpty()))
            val date = parser.parse(listOf(TextLine(receipt.date, 0, 0, 1, 1))).date
            row("date", date, read.date, date == read.date)
            val total = receipt.total.filter { it.isDigit() || it == '.' }.toBigDecimalOrNull()?.multiply(BigDecimal(100))?.toLong()
            row("total", total, read.totalCents, total == read.totalCents)
            val whole = read.merchant != null && read.date == date && read.totalCents == total
            row("all three", "", "", whole && similar(receipt.merchant, read.merchant!!))
        }
        File("$file.tsv").writeText(out.toString())
    }

    /** At most one letter or digit in five may differ, so a small recognition error still counts. */
    private fun similar(
        label: String,
        value: String,
    ): Boolean {
        val a = label.uppercase().filter(Char::isLetterOrDigit)
        val b = value.uppercase().filter(Char::isLetterOrDigit)
        var previous = IntArray(b.length + 1) { it }
        a.forEachIndexed { i, x ->
            val current = IntArray(b.length + 1).also { it[0] = i + 1 }
            b.forEachIndexed { j, y -> current[j + 1] = minOf(previous[j + 1] + 1, current[j] + 1, previous[j] + if (x == y) 0 else 1) }
            previous = current
        }
        return previous.last() <= maxOf(a.length, b.length) / 5
    }
}
