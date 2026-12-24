package com.spendsnap.data.remote

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Keeps expenses in memory with the rules of the real server. Used in tests and when no server is configured. */
class FakeSpendSnapApi(
    @Volatile var delayMillis: Long = 20,
) : SpendSnapApi {
    private val mutex = Mutex()
    private val rows = linkedMapOf<String, ExpenseDto>()
    private val deletions = mutableMapOf<String, Long>()
    private var failuresRemaining = 0
    private var lostResponsesRemaining = 0

    /** The next calls fail before they reach the server. */
    fun failNextRequests(count: Int = 1) = synchronized(this) { failuresRemaining = count }

    /** The next calls are stored, but the phone never sees the answer. */
    fun loseNextResponses(count: Int = 1) = synchronized(this) { lostResponsesRemaining = count }

    suspend fun allExpenses(): List<ExpenseDto> = mutex.withLock { rows.values.toList() }

    override suspend fun putExpense(
        id: String,
        expense: ExpenseDto,
    ): ExpenseDto =
        call {
            val known = maxOf(rows[id]?.updatedAt ?: 0, deletions[id] ?: 0)
            if (expense.updatedAt >= known) rows[id] = expense.copy(remoteId = "remote-$id")
            rows[id] ?: expense.copy(remoteId = "remote-$id")
        }

    override suspend fun deleteExpense(
        id: String,
        updatedAt: Long,
    ) = call {
        if (updatedAt >= (rows[id]?.updatedAt ?: 0)) {
            rows.remove(id)
            deletions[id] = updatedAt
        }
    }

    override suspend fun getExpenses(): ExpenseListResponse = call { ExpenseListResponse(rows.values.toList()) }

    private suspend fun <T> call(block: () -> T): T {
        if (delayMillis > 0) delay(delayMillis)
        if (synchronized(this) { failuresRemaining-- > 0 }) throw IOException("Simulated network failure")
        val answer = mutex.withLock { block() }
        if (synchronized(this) { lostResponsesRemaining-- > 0 }) throw IOException("Simulated lost response")
        return answer
    }
}
