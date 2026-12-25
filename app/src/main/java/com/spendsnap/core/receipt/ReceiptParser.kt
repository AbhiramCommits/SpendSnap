package com.spendsnap.core.receipt

import java.time.DateTimeException
import java.time.LocalDate
import java.time.Month
import kotlin.math.abs

/** What could be read. A field that was not found stays null, and the user fills it in. */
data class ReceiptFields(
    val merchant: String? = null,
    val date: LocalDate? = null,
    val totalCents: Long? = null,
)

/**
 * Finds merchant, date and total in the recognised text of a receipt.
 *
 * @param dayFirst reads 04/05/2024 as 4 May. Only matters when both numbers can be a month.
 * @param today a receipt cannot be from a later day.
 */
class ReceiptParser(
    private val dayFirst: Boolean,
    private val today: LocalDate = LocalDate.now(),
) {
    fun parse(lines: List<TextLine>): ReceiptFields {
        val rows = toRows(lines)
        return ReceiptFields(merchant(rows), date(rows), total(rows))
    }

    /** The recogniser returns "Total" and "12.50" as separate pieces. This puts them back on one row. */
    private fun toRows(lines: List<TextLine>): List<String> {
        val rows = mutableListOf<Pair<Int, MutableList<TextLine>>>()
        lines.sortedBy { it.top + it.bottom }.forEach { line ->
            val center = (line.top + line.bottom) / 2
            val last = rows.lastOrNull()
            if (last != null && abs(center - last.first) < (line.bottom - line.top) / 2) {
                last.second += line
            } else {
                rows += center to mutableListOf(line)
            }
        }
        return rows.map { (_, pieces) -> pieces.sortedBy { it.left }.joinToString("  ") { it.text } }
    }

    private fun total(rows: List<String>): Long? {
        val payment = rows.indexOfFirst { PAID.containsMatchIn(it) && amounts(it).isNotEmpty() }
        // The tax summary below the payment has its own "total".
        val body = if (payment > 0 && rows.take(payment).any { totalRank(it) > 0 }) rows.take(payment) else rows
        val labelled =
            body.mapIndexedNotNull { index, row ->
                val rank = totalRank(row)
                val amount = amounts(row).lastOrNull() ?: rows.getOrNull(index + 1)?.takeIf(::isOnlyAmount)?.let { amounts(it).last() }
                if (rank > 0 && amount != null && amount > 0) rank to amount else null
            }
        val paid = paidMinusChange(rows, payment)
        val best = labelled.maxOfOrNull { it.first } ?: return paid
        // Cash is often rounded to 5 cents, and what was paid is what counts.
        if (paid != null && labelled.any { abs(it.second - paid) <= CASH_ROUNDING }) return paid
        return labelled.last { it.first == best }.second
    }

    /** 0 is no total, and a higher rank is closer to what was paid. */
    private fun totalRank(row: String): Int {
        val text = row.lowercase().replace(Regex("[^a-z&% ]"), "")
        return when {
            NOT_A_TOTAL.containsMatchIn(text) -> 0
            FINAL_TOTAL.containsMatchIn(text) -> 3
            !TOTAL.containsMatchIn(text) -> 0
            BEFORE_TAX.containsMatchIn(text) -> 1
            else -> 2
        }
    }

    private fun paidMinusChange(
        rows: List<String>,
        payment: Int,
    ): Long? {
        val paid = rows.getOrNull(payment)?.let { amounts(it).last() } ?: return null
        val changeRow = rows.drop(payment).firstOrNull { CHANGE.containsMatchIn(it) }
        // With change that cannot be read, the cash that was handed over says nothing.
        val change = if (changeRow == null) 0 else amounts(changeRow).lastOrNull() ?: return null
        return (paid - change).takeIf { it > 0 }
    }

    private fun isOnlyAmount(row: String) = amounts(row).size == 1 && row.count(Char::isLetter) <= 3

    private fun amounts(row: String): List<Long> =
        AMOUNT.findAll(row.replace(LETTER_IN_NUMBER) { digits(it.value) })
            .map { (it.groupValues[1].filter(Char::isDigit) + it.groupValues[2]).toLongOrNull() ?: 0 }
            .toList()

    private fun date(rows: List<String>): LocalDate? {
        // A date next to a label or a time is safer than one that may be part of an item code.
        val (likely, others) = rows.partition { it.contains("date", ignoreCase = true) || TIME.containsMatchIn(it) }
        return (likely + others).firstNotNullOfOrNull(::dateIn) ?: (likely + others).firstNotNullOfOrNull(::monthFirstDateIn)
    }

    private fun dateIn(row: String): LocalDate? {
        WORD_DATE.findAll(row).forEach { match ->
            val (day, month, year) = match.destructured
            valid(digits(year), monthNumber(month), digits(day))?.let { return it }
        }
        val text = row.replace(GAP_IN_DATE, "").replace(DATE_LIKE) { digits(it.value) }
        YEAR_FIRST.findAll(text).forEach { match ->
            val (year, month, day) = match.destructured
            valid(year, month.toInt(), day)?.let { return it }
        }
        NUMBER_DATE.findAll(text).forEach { match ->
            val (first, second, year) = listOf(1, 3, 4).map { match.groupValues[it] }
            val usual = if (dayFirst) valid(year, second.toInt(), first) else valid(year, first.toInt(), second)
            val swapped = if (dayFirst) valid(year, first.toInt(), second) else valid(year, second.toInt(), first)
            (usual ?: swapped)?.let { return it }
        }
        return null
    }

    /** "Jun 7, 2024" */
    private fun monthFirstDateIn(row: String): LocalDate? =
        MONTH_FIRST.findAll(row).firstNotNullOfOrNull { match ->
            val (month, day, year) = match.destructured
            valid(digits(year), monthNumber(month), digits(day))
        }

    private fun valid(
        year: String,
        month: Int,
        day: String,
    ): LocalDate? =
        try {
            val fullYear = year.toInt().let { if (it < 100) 2000 + it else it }
            LocalDate.of(fullYear, month, day.toInt()).takeIf { it.year >= 2000 && it <= today }
        } catch (_: DateTimeException) {
            null
        } catch (_: NumberFormatException) {
            null
        }

    private fun monthNumber(name: String) = Month.entries.first { it.name.startsWith(name.uppercase()) }.value

    private fun merchant(rows: List<String>): String? {
        val head = rows.take(HEAD_ROWS).map { it.trim(' ', '*', '-', '.', ',', ':', '=') }
        val company = head.indexOfFirst { COMPANY.containsMatchIn(it) && it.count(Char::isLetter) > 3 }
        if (company >= 0) {
            val row = head[company]
            val name = row.replace(COMPANY, "").count(Char::isLetter)
            val previous = head.getOrNull(company - 1)?.takeIf(::canBeAName)
            return clean(if (name < 4 && previous != null) "$previous $row" else row)
        }
        return head.firstOrNull(::canBeAName)?.let(::clean)
    }

    private fun canBeAName(row: String) =
        row.count(Char::isLetter) >= 3 && row.count(Char::isLetter) > row.count(Char::isDigit) && !NOT_A_NAME.containsMatchIn(row)

    /** Drops a registration number such as "(123456-X)" behind the name. */
    private fun clean(name: String) = name.replace(REGISTRATION, "").replace(Regex("\\s+"), " ").trim()

    private fun digits(text: String) =
        buildString {
            text.forEach { append(LOOKALIKES[it] ?: it) }
        }

    private companion object {
        const val HEAD_ROWS = 7
        const val CASH_ROUNDING = 4
        val LOOKALIKES = mapOf('O' to '0', 'o' to '0', 'D' to '0', 'I' to '1', 'l' to '1', '|' to '1', 'Z' to '2', 'S' to '5', 'B' to '8')

        val AMOUNT = Regex("""(?<![\d.,])(\d{1,3}(?:,\d{3})+|\d{1,6}) ?[.,] ?(\d{2})(?![\d%]| ?%|[.,]\d)""")
        val LETTER_IN_NUMBER = Regex("""(?<![A-Za-z])[\dOoIlZSB|]*\d[\dOoIlZSB|]* ?[.,] ?[\dOoIlZSB|]{2}(?![A-Za-z\d])""")

        val TOTAL = Regex("""\bt[o0]t[ae][li]?\b|\btotal|\bjumlah\b|\btota""")
        val FINAL_TOTAL =
            Regex(
                """(grand|final|nett?|round\w*) ?(total|tota)|tota\w* (after|round|due|payable|to pay)|""" +
                    """amount (due|to be paid|payable)|(balance|amount|amt) due|nett? (amount|amt)""",
            )
        val NOT_A_TOTAL =
            Regex(
                """sub|accepted|qty|quantity|item|saving|disc|change|round\w* ad|adj|total (gst|tax|sst|vat)|""" +
                    """tax total|(gst|tax) (amount|summary)|point|includ\w* in|includes .*%""",
            )
        val BEFORE_TAX = Regex("""\bex|before|without""")
        val PAID = Regex("""\b(cash\b|visa|master|paid|tender)""", RegexOption.IGNORE_CASE)
        val CHANGE = Regex("""\bchange""", RegexOption.IGNORE_CASE)

        val TIME = Regex("""\d{1,2}:\d{2}""")
        val GAP_IN_DATE = Regex("""(?<=[/\-]\d) (?=\d[/\-])""")
        val DATE_LIKE = Regex("""(?<![A-Za-z\d/\-.])[\dOoIlZSB|]{1,4}[/\-.][\dOoIlZSB|]{1,2}[/\-.][\dOoIlZSB|]{2,4}""")
        val NUMBER_DATE = Regex("""(?<![\w/\-.])(\d{1,2}) ?([/\-.]) ?(\d{1,2}) ?\2 ?(20\d{2}|\d{2}(?![\d/\-]))""")
        val YEAR_FIRST = Regex("""(?<!\d)(20\d{2})[/\-.]?(\d{2})[/\-.]?(\d{2})(?!\d)""")
        val WORD_DATE =
            Regex(
                """(?<!\d)([\dOIl]{1,2})[ /\-.]*(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)[A-Z]*[ /\-.,']*(\d{4}|\d{2})(?!\d)""",
                RegexOption.IGNORE_CASE,
            )
        val MONTH_FIRST =
            Regex(
                """\b(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)[A-Z]*[ .]*(\d{1,2})(?:st|nd|rd|th)?[ ,.']+(\d{4}|\d{2})(?![\d:])""",
                RegexOption.IGNORE_CASE,
            )

        val COMPANY =
            Regex(
                """\b(sdn\.?|bhd\.?|enterprise|trading|restaurant|restoran|llc|inc|ltd|corp|co|company|gmbh)\b\.?""",
                RegexOption.IGNORE_CASE,
            )
        val NOT_A_NAME =
            Regex(
                """invoice|receipt|\btel\b|\bfax\b|phone|gst|\breg\b|\bno[.:]|www|@|""" +
                    """jalan|\bjln\b|street|\broad\b|avenue|welcome|date|cashier|\bbill\b|feedback|survey|thank you""",
                RegexOption.IGNORE_CASE,
            )
        val REGISTRATION = Regex("""\(?\b(co\.? ?)?(no\.?|reg\.?)?[ :]*\d{4,}[\w ]*-? ?\w?\)?\s*$""", RegexOption.IGNORE_CASE)
    }
}
