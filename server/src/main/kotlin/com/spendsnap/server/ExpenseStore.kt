package com.spendsnap.server

import kotlinx.serialization.Serializable
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

@Serializable
data class Expense(
    val clientUuid: String,
    val merchant: String,
    val amountCents: Long,
    val currency: String,
    val categoryId: String,
    val occurredAt: Long,
    val note: String = "",
    val updatedAt: Long,
    val remoteId: String? = null,
)

/** One SQLite file. A deleted expense stays as a marker, so that a late upload cannot bring it back. */
class ExpenseStore(path: String) : AutoCloseable {
    private val connection: Connection = DriverManager.getConnection("jdbc:sqlite:$path")

    init {
        connection.createStatement().use {
            it.execute(
                """
                CREATE TABLE IF NOT EXISTS expenses (
                    id TEXT PRIMARY KEY, merchant TEXT NOT NULL, amountCents INTEGER NOT NULL,
                    currency TEXT NOT NULL, categoryId TEXT NOT NULL, occurredAt INTEGER NOT NULL,
                    note TEXT NOT NULL, updatedAt INTEGER NOT NULL, isDeleted INTEGER NOT NULL DEFAULT 0
                )
                """,
            )
        }
    }

    /** Stores [expense] unless a newer version is known, and returns the version that is kept. */
    @Synchronized
    fun put(expense: Expense): Expense {
        prepare(
            """
            INSERT INTO expenses VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)
            ON CONFLICT(id) DO UPDATE SET merchant = excluded.merchant, amountCents = excluded.amountCents,
                currency = excluded.currency, categoryId = excluded.categoryId, occurredAt = excluded.occurredAt,
                note = excluded.note, updatedAt = excluded.updatedAt, isDeleted = 0
            WHERE excluded.updatedAt >= expenses.updatedAt
            """,
            expense.clientUuid, expense.merchant, expense.amountCents, expense.currency,
            expense.categoryId, expense.occurredAt, expense.note, expense.updatedAt,
        ) { executeUpdate() }
        return prepare("SELECT * FROM expenses WHERE id = ?", expense.clientUuid) { executeQuery().rows().single() }
    }

    @Synchronized
    fun delete(
        id: String,
        updatedAt: Long,
    ) {
        prepare(
            """
            INSERT INTO expenses VALUES (?, '', 0, '', '', 0, '', ?, 1)
            ON CONFLICT(id) DO UPDATE SET merchant = '', amountCents = 0, note = '',
                updatedAt = excluded.updatedAt, isDeleted = 1
            WHERE excluded.updatedAt >= expenses.updatedAt
            """,
            id,
            updatedAt,
        ) { executeUpdate() }
    }

    @Synchronized
    fun all(): List<Expense> = prepare("SELECT * FROM expenses WHERE isDeleted = 0 ORDER BY occurredAt DESC") { executeQuery().rows() }

    override fun close() = connection.close()

    private fun <T> prepare(
        sql: String,
        vararg values: Any,
        run: PreparedStatement.() -> T,
    ): T =
        connection.prepareStatement(sql).use { statement ->
            values.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
            statement.run()
        }

    private fun ResultSet.rows(): List<Expense> =
        buildList {
            while (next()) {
                val id = getString("id")
                add(
                    Expense(
                        clientUuid = id, merchant = getString("merchant"), amountCents = getLong("amountCents"),
                        currency = getString("currency"), categoryId = getString("categoryId"),
                        occurredAt = getLong("occurredAt"), note = getString("note"),
                        updatedAt = getLong("updatedAt"), remoteId = "srv-$id",
                    ),
                )
            }
        }
}
