package com.spendsnap.core.receipt

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class ReceiptParserTest {
    private val today = LocalDate.of(2026, 6, 1)

    private fun parse(
        vararg rows: String,
        dayFirst: Boolean = false,
    ) = ReceiptParser(dayFirst, today).parse(
        // "|" separates pieces that the recogniser returns on their own.
        rows.flatMapIndexed { row, text ->
            text.split("|").mapIndexed { column, piece ->
                TextLine(piece.trim(), column * 100, row * 20 + column, column * 100 + 90, row * 20 + 15 + column)
            }
        },
    )

    @Test
    fun readsAnOrdinaryReceipt() {
        val fields =
            parse(
                "TAX INVOICE", "HARBOR COFFEE LLC", "12 Pier Street", "03/14/2026 09:41 AM", "Latte | 4.50", "Bagel | 3.25",
                "Subtotal | 7.75", "Tax | 0.62", "Total | 8.37", "Visa | 8.37",
            )
        assertThat(fields).isEqualTo(ReceiptFields("HARBOR COFFEE LLC", LocalDate.of(2026, 3, 14), 837))
    }

    @Test
    fun repairsLettersThatLookLikeDigits() {
        val fields = parse("Corner Shop", "Date: Z5/12/2O25", "Total | 1O. 5O", dayFirst = true)
        assertThat(fields.date).isEqualTo(LocalDate.of(2025, 12, 25))
        assertThat(fields.totalCents).isEqualTo(1050)
    }

    @Test
    fun cashRounding_usesWhatWasPaid() {
        assertThat(parse("Shop", "Total | 60.31", "Cash | 70.30", "Change | 10.00").totalCents).isEqualTo(6030)
    }

    @Test
    fun ignoresTotalsOfTheTaxSummary() {
        val fields = parse("Shop", "Total incl. tax | 42.90", "Cash | 50.00", "Change | 7.10", "Total | 40.47 | 2.43")
        assertThat(fields.totalCents).isEqualTo(4290)
    }

    @Test
    fun unreadableChange_givesNoTotal() {
        assertThat(parse("Shop", "Cash | 20.00", "Change | l3l5").totalCents).isNull()
    }

    @Test
    fun ambiguousDates_followTheLocale() {
        assertThat(parse("04/05/2026", dayFirst = true).date).isEqualTo(LocalDate.of(2026, 5, 4))
        assertThat(parse("04/05/2026", dayFirst = false).date).isEqualTo(LocalDate.of(2026, 4, 5))
        assertThat(parse("28/05/2026", dayFirst = false).date).isEqualTo(LocalDate.of(2026, 5, 28))
    }

    @Test
    fun rejectsDatesThatCannotBe() {
        assertThat(parse("Date 31/02/2026", "Date 14/03/2031", "HDO3-04-06").date).isNull()
    }

    @Test
    fun readsDatesWithMonthNames() {
        assertThat(parse("28 MAR 26").date).isEqualTo(LocalDate.of(2026, 3, 28))
    }

    @Test
    fun emptyPhoto_givesNothing() {
        assertThat(parse("")).isEqualTo(ReceiptFields())
    }

    @Test
    fun skipsSlogansAboveTheShopName() {
        assertThat(parse("Give us feedback @ survey.shop.example", "Thank you! ID #: 7W1", "Corner Shop", "Totel | 4.50"))
            .isEqualTo(ReceiptFields("Corner Shop", null, 450))
    }

    @Test
    fun readsDatesWithTheMonthNameFirst() {
        assertThat(parse("Shop", "Jun 7, 2024 01:39PM").date).isEqualTo(LocalDate.of(2024, 6, 7))
        assertThat(parse("Shop", "Jun07'08 01:39PM").date).isEqualTo(LocalDate.of(2008, 6, 7))
        assertThat(parse("Shop", "10 Mar 2023 17:00").date).isEqualTo(LocalDate.of(2023, 3, 10))
        assertThat(parse("Shop", "Mar 10 12:30").date).isNull()
        assertThat(parse("Shop", "Mar 2023").date).isNull()
    }

    @Test
    fun readsPhotosThatWereTakenTiltedSidewaysOrUpsideDown() {
        val pieces =
            listOf("Corner Shop" to 10, "03/14/2026" to 10, "Total" to 10, "10.50" to 900, "Closing words" to 10)
        val rows = listOf(0, 1, 2, 2, 3)
        listOf(0, 4, -6, 93, 178, -178, -88).forEach { degrees ->
            val angle = Math.toRadians(degrees.toDouble())
            val lines =
                pieces.mapIndexed { index, (text, left) ->
                    val top = rows[index] * 40
                    val corners = listOf(left to top, left + 90 to top, left + 90 to top + 30, left to top + 30)
                    val onPhoto =
                        corners.map { (x, y) ->
                            listOf((x * cos(angle) - y * sin(angle)).roundToInt(), (x * sin(angle) + y * cos(angle)).roundToInt())
                        }
                    PhotoLine(text, onPhoto, degrees.toFloat())
                }
            assertWithMessage("turned by $degrees").that(ReceiptParser(dayFirst = false, today = today).parse(lines.straighten()))
                .isEqualTo(ReceiptFields("Corner Shop", LocalDate.of(2026, 3, 14), 1050))
        }
    }
}
