package com.spendsnap

import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendsnap.core.receipt.MlKitReceiptReader
import com.spendsnap.core.receipt.PhotoLine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@Serializable
data class ReceiptText(val id: String, val millis: Long, val lines: List<PhotoLine>)

/**
 * Not a check: reads every photo in the app's external `receipts` folder with ML Kit and writes the
 * text to `receipt-text.jsonl`. scripts/receipt_accuracy.sh uses it. Skipped when there is no folder.
 */
@RunWith(AndroidJUnit4::class)
class ReceiptTextDump {
    @Test
    fun dump() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = requireNotNull(context.getExternalFilesDir(null))
        val photos = File(folder, "receipts").listFiles { file -> file.extension == "jpg" }?.sorted().orEmpty()
        assumeTrue(photos.isNotEmpty())
        val reader = MlKitReceiptReader(context)
        File(folder, "receipt-text.jsonl").bufferedWriter().use { out ->
            photos.forEach { photo ->
                val started = SystemClock.elapsedRealtime()
                val lines = runBlocking { reader.readPhoto(Uri.fromFile(photo).toString()) }
                out.appendLine(Json.encodeToString(ReceiptText(photo.nameWithoutExtension, SystemClock.elapsedRealtime() - started, lines)))
            }
        }
    }
}
