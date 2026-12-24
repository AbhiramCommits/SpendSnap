package com.spendsnap

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.spendsnap.data.local.SpendSnapDatabase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), SpendSnapDatabase::class.java)

    @Test
    fun version1Expenses_surviveTheUpdate() {
        helper.createDatabase("migration-test", 1).use {
            it.execSQL(
                "INSERT INTO expenses VALUES " +
                    "('e1', 'Cafe', 450, 'USD', 'category-meals', 1, '', NULL, 'SYNCED', 'remote-1', 2)",
            )
        }
        helper.runMigrationsAndValidate("migration-test", 2, true).use { database ->
            database.query("SELECT merchant, amountCents, isDeleted FROM expenses").use {
                assertThat(it.moveToFirst()).isTrue()
                assertThat(it.getString(0)).isEqualTo("Cafe")
                assertThat(it.getLong(1)).isEqualTo(450)
                assertThat(it.getInt(2)).isEqualTo(0)
            }
        }
    }
}
