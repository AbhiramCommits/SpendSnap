package com.spendsnap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.spendsnap.core.receipt.MlKitReceiptReader
import com.spendsnap.core.receipt.ReceiptFields
import com.spendsnap.core.receipt.ReceiptParser
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** A clean drawn receipt: shows that recogniser and parser work together, not how accurate they are. */
@RunWith(AndroidJUnit4::class)
class ReceiptReaderTest {
    @Test
    fun readsADrawnReceipt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = Bitmap.createBitmap(700, 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image).apply { drawColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f }
        listOf("HARBOR COFFEE LLC" to "", "Date: 03/14/2026" to "", "Latte" to "4.50", "Bagel" to "3.25", "Total" to "7.75")
            .forEachIndexed { row, (left, right) ->
                canvas.drawText(left, 40f, 90f + row * 90, paint)
                canvas.drawText(right, 520f, 90f + row * 90, paint)
            }
        val file = File(context.cacheDir, "receipt.png")
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val text = runBlocking { MlKitReceiptReader(context).read(Uri.fromFile(file).toString()) }
        val fields = ReceiptParser(dayFirst = false, today = LocalDate.of(2026, 6, 1)).parse(text)

        assertThat(fields).isEqualTo(ReceiptFields("HARBOR COFFEE LLC", LocalDate.of(2026, 3, 14), 775))
    }
}
