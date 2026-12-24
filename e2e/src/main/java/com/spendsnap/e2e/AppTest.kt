package com.spendsnap.e2e

import android.content.ContentValues
import android.content.Intent
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class AppTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val arguments = InstrumentationRegistry.getArguments()
    private val apiUrl = arguments.getString("apiUrl").orEmpty().trimEnd('/')

    @Before
    fun startWithAnEmptyApp() {
        device.pressHome()
        device.executeShellCommand("pm clear $APP")
        openApp()
        // Android removes the old task a moment after "pm clear" and can take the app that was just started with it.
        if (device.wait(Until.hasObject(By.desc("Add expense")), WAIT) != true) openApp()
        // The first start on a slow emulator takes longer than any later screen.
        find(By.desc("Add expense"), wait = 45_000)
    }

    @After
    fun online() = airplaneMode(false)

    @Test
    fun changesMadeOffline_reachTheServerOnce() {
        assumeTrue("needs -Pspendsnap.apiUrl", apiUrl.isNotEmpty())
        val run = "Run ${SystemClock.elapsedRealtime()}"
        addExpense("$run synced", "10.00")
        waitForServer(run) { it.size == 1 }

        airplaneMode(true)
        addExpense("$run offline", "20.00")
        addExpense("$run removed", "30.00")
        find(By.text("$run synced")).click()
        find(By.desc("Edit expense")).click()
        find(By.text("10.00")).text = "11.00"
        save()
        device.pressBack()
        find(By.text("$run removed")).click()
        find(By.desc("Delete expense")).click()
        find(By.text("Delete")).click()
        find(By.text("$run offline"))

        airplaneMode(false)
        waitForServer(run) { it == mapOf("$run synced" to 1_100L, "$run offline" to 2_000L) }
        assertThat(device.wait(Until.gone(By.text("Pending")), WAIT)).isTrue()
    }

    @Test
    fun cameraPhoto_isAttachedAndSaved() {
        find(By.desc("Add expense")).click()
        scrollTo(By.text("Camera")).click()
        val shutter = By.desc(Pattern.compile("shutter.*|take photo.*", Pattern.CASE_INSENSITIVE))
        val skip = By.text(Pattern.compile("next|got it|while using the app|continue", Pattern.CASE_INSENSITIVE))
        repeat(4) { if (!device.hasObject(shutter)) device.wait(Until.findObject(skip), 3_000)?.click() }
        find(shutter).click()
        find(By.desc(Pattern.compile("done|ok", Pattern.CASE_INSENSITIVE))).click()
        // The emulator's camera shows a room without text, so the photo is attached and nothing is filled in.
        scrollTo(By.text(Pattern.compile("Nothing was filled in.*|Read from the receipt.*")))
    }

    @Test
    fun csvFile_isImportedThroughTheFilePicker() {
        val name = "expenses-${SystemClock.elapsedRealtime()}.csv"
        val resolver = instrumentation.context.contentResolver
        val values = ContentValues()
        values.put(MediaStore.Downloads.DISPLAY_NAME, name)
        values.put(MediaStore.Downloads.MIME_TYPE, "text/csv")
        val file = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        resolver.openOutputStream(file)!!.bufferedWriter().use {
            it.write("date,merchant,amount,category\n2026-10-01,Cafe,10.00,Meals\n2026-10-02,Broken,abc,Meals\n")
        }
        find(By.desc("Add expense")).click()
        scrollTo(By.text("Import CSV")).click()
        find(By.text(name)).click()
        scrollTo(By.text("1 imported, 1 row error(s)"))
        resolver.delete(file, null, null)
    }

    private fun addExpense(
        merchant: String,
        amount: String,
    ) {
        find(By.desc("Add expense")).click()
        find(INPUT)
        val (merchantInput, amountInput) = device.findObjects(INPUT)
        merchantInput.text = merchant
        amountInput.text = amount
        save()
        find(By.text(merchant))
    }

    private fun save() = scrollTo(By.text("Save expense")).click()

    private fun find(
        selector: BySelector,
        wait: Long = WAIT,
    ): UiObject2 =
        checkNotNull(device.wait(Until.findObject(selector), wait)) {
            "Not on the screen: $selector. ${device.currentPackageName} shows: ${visibleTexts()}"
        }

    private fun visibleTexts(): List<String> =
        device.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { runCatching { it.text }.getOrNull() }

    private fun scrollTo(selector: BySelector): UiObject2 {
        repeat(5) {
            device.wait(Until.findObject(selector), 1_500)?.let { found -> return found }
            device.swipe(device.displayWidth / 2, device.displayHeight * 6 / 10, device.displayWidth / 2, device.displayHeight * 3 / 10, 20)
        }
        return find(selector)
    }

    private fun openApp() {
        val intent = checkNotNull(instrumentation.context.packageManager.getLaunchIntentForPackage(APP))
        instrumentation.context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun airplaneMode(on: Boolean) {
        device.executeShellCommand("cmd connectivity airplane-mode ${if (on) "enable" else "disable"}")
    }

    /** Merchant and cents of this run's expenses. */
    private fun server(run: String): Map<String, Long> {
        val connection = URL("$apiUrl/expenses").openConnection() as HttpURLConnection
        // Switching airplane mode can cut a connection without either side noticing.
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.setRequestProperty("Authorization", "Bearer ${arguments.getString("apiToken")}")
        val rows = JSONObject(connection.inputStream.bufferedReader().readText()).getJSONArray("expenses")
        val mine = (0 until rows.length()).map(rows::getJSONObject).filter { it.getString("merchant").startsWith(run) }
        val byMerchant = mine.associate { it.getString("merchant") to it.getLong("amountCents") }
        assertThat(byMerchant).hasSize(mine.size)
        return byMerchant
    }

    private fun waitForServer(
        run: String,
        done: (Map<String, Long>) -> Boolean,
    ) {
        val end = SystemClock.elapsedRealtime() + 90_000
        var last: Any? = null
        while (SystemClock.elapsedRealtime() < end) {
            val rows = runCatching { server(run) }.onFailure { last = it }.getOrNull()
            if (rows != null && done(rows)) return
            last = rows ?: last
            SystemClock.sleep(500)
        }
        error("The server still has: $last")
    }

    private companion object {
        const val APP = "com.spendsnap.debug"
        const val WAIT = 10_000L
        val INPUT: BySelector = By.clazz("android.widget.EditText")
    }
}
