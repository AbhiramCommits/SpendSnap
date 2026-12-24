package com.spendsnap.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.spendsnap.data.local.entity.ExpenseEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses WHERE isDeleted = 0 ORDER BY occurredAt DESC, updatedAt DESC")
    fun observeAll(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE id = :id AND isDeleted = 0")
    fun observeById(id: String): Flow<ExpenseEntity?>

    @Query("SELECT COUNT(*) FROM expenses WHERE syncState != 'SYNCED'")
    fun observeUnsyncedCount(): Flow<Int>

    @Query(
        """
        SELECT categoryId,
               SUM(amountCents) AS totalCents,
               COUNT(*) AS expenseCount
        FROM expenses
        WHERE occurredAt >= :startInclusive AND occurredAt < :endExclusive AND isDeleted = 0
        GROUP BY categoryId
        ORDER BY totalCents DESC
        """,
    )
    fun observeMonthlyBreakdown(
        startInclusive: Long,
        endExclusive: Long,
    ): Flow<List<MonthlyCategoryTotal>>

    @Query(
        """
        SELECT COALESCE(SUM(amountCents), 0)
        FROM expenses
        WHERE occurredAt >= :startInclusive AND occurredAt < :endExclusive AND isDeleted = 0
        """,
    )
    fun observeMonthlyTotal(
        startInclusive: Long,
        endExclusive: Long,
    ): Flow<Long>

    @Query(
        """
        SELECT * FROM expenses
        WHERE syncState IN ('PENDING', 'FAILED')
        ORDER BY updatedAt ASC
        """,
    )
    suspend fun getSyncable(): List<ExpenseEntity>

    @Query("SELECT * FROM expenses WHERE id = :id")
    suspend fun getById(id: String): ExpenseEntity?

    @Query("SELECT COUNT(*) FROM expenses")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM expenses WHERE syncState != 'SYNCED'")
    suspend fun countUnsynced(): Int

    @Upsert
    suspend fun upsert(expense: ExpenseEntity)

    @Upsert
    suspend fun upsertAll(expenses: List<ExpenseEntity>)

    /** Hides the row and queues the deletion for upload. */
    @Query("UPDATE expenses SET isDeleted = 1, syncState = 'PENDING', updatedAt = :updatedAt WHERE id = :id")
    suspend fun markDeleted(
        id: String,
        updatedAt: Long,
    )

    /**
     * [sentUpdatedAt] is the version that was uploaded. A row that changed during the
     * upload no longer matches, so it stays in the queue.
     */
    @Query(
        """
        UPDATE expenses
        SET syncState = 'SYNCED', remoteId = :remoteId
        WHERE id = :id AND updatedAt = :sentUpdatedAt
        """,
    )
    suspend fun markSynced(
        id: String,
        remoteId: String,
        sentUpdatedAt: Long,
    )

    @Query("UPDATE expenses SET syncState = 'FAILED' WHERE id = :id AND updatedAt = :sentUpdatedAt")
    suspend fun markFailed(
        id: String,
        sentUpdatedAt: Long,
    )

    @Query("DELETE FROM expenses WHERE id = :id AND isDeleted = 1 AND updatedAt = :sentUpdatedAt")
    suspend fun removeDeleted(
        id: String,
        sentUpdatedAt: Long,
    )
}
