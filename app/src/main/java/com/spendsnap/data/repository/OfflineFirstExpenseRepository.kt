package com.spendsnap.data.repository

import com.spendsnap.data.local.SyncState
import com.spendsnap.data.local.dao.ExpenseDao
import com.spendsnap.data.local.dao.MonthlyCategoryTotal
import com.spendsnap.data.local.entity.CategoryEntity
import com.spendsnap.data.local.entity.ExpenseEntity
import com.spendsnap.data.remote.ExpenseDto
import com.spendsnap.data.remote.SpendSnapApi
import com.spendsnap.sync.SyncScheduler
import kotlinx.coroutines.flow.Flow
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfflineFirstExpenseRepository
    @Inject
    constructor(
        private val expenseDao: ExpenseDao,
        private val categoryDao: com.spendsnap.data.local.dao.CategoryDao,
        private val api: SpendSnapApi,
        private val syncScheduler: SyncScheduler,
    ) : ExpenseRepository {
        override fun observeExpenses(): Flow<List<ExpenseEntity>> = expenseDao.observeAll()

        override fun observeExpense(id: String): Flow<ExpenseEntity?> = expenseDao.observeById(id)

        override fun observeCategories(): Flow<List<CategoryEntity>> = categoryDao.observeAll()

        override fun observeUnsyncedCount(): Flow<Int> = expenseDao.observeUnsyncedCount()

        override fun observeMonthlyBreakdown(yearMonth: YearMonth): Flow<List<MonthlyCategoryTotal>> {
            val (start, end) = monthBounds(yearMonth)
            return expenseDao.observeMonthlyBreakdown(start, end)
        }

        override fun observeMonthlyTotal(yearMonth: YearMonth): Flow<Long> {
            val (start, end) = monthBounds(yearMonth)
            return expenseDao.observeMonthlyTotal(start, end)
        }

        override suspend fun upsert(expense: ExpenseEntity) = upsertAll(listOf(expense))

        override suspend fun upsertAll(expenses: List<ExpenseEntity>) {
            if (expenses.isEmpty()) return
            expenseDao.upsertAll(
                expenses.map {
                    it.copy(syncState = SyncState.PENDING, updatedAt = nextVersion(it.id))
                },
            )
            syncScheduler.requestImmediateSync()
        }

        override suspend fun delete(id: String) {
            expenseDao.markDeleted(id, nextVersion(id))
            syncScheduler.requestImmediateSync()
        }

        override suspend fun syncPending(): SyncResult {
            var synced = 0
            var failed = 0
            expenseDao.getSyncable().forEach { expense ->
                try {
                    upload(expense)
                    synced += 1
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    expenseDao.markFailed(expense.id, expense.updatedAt)
                    failed += 1
                }
            }
            return SyncResult(
                syncedCount = synced,
                failedCount = failed,
                remainingCount = expenseDao.countUnsynced(),
            )
        }

        private suspend fun upload(expense: ExpenseEntity) {
            if (expense.isDeleted) {
                api.deleteExpense(expense.id, expense.updatedAt)
                expenseDao.removeDeleted(expense.id, expense.updatedAt)
                return
            }
            val remote = api.putExpense(expense.id, expense.toDto())
            val remoteId = requireNotNull(remote.remoteId) { "The server accepted an expense without an id" }
            expenseDao.markSynced(expense.id, remoteId, expense.updatedAt)
        }

        /** A later write always gets a higher version, also when the clock was set back. */
        private suspend fun nextVersion(id: String): Long {
            val current = expenseDao.getById(id)?.updatedAt ?: 0
            return maxOf(System.currentTimeMillis(), current + 1)
        }

        private fun ExpenseEntity.toDto() =
            ExpenseDto(
                clientUuid = id,
                merchant = merchant,
                amountCents = amountCents,
                currency = currency,
                categoryId = categoryId,
                occurredAt = occurredAt,
                note = note,
                updatedAt = updatedAt,
            )

        private fun monthBounds(yearMonth: YearMonth): Pair<Long, Long> {
            val zone = ZoneId.systemDefault()
            val start = yearMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = yearMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            return start to end
        }
    }
