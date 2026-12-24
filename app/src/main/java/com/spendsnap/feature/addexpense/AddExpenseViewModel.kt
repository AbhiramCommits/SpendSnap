package com.spendsnap.feature.addexpense

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spendsnap.core.amount.AmountParser
import com.spendsnap.core.csv.CsvExpenseImporter
import com.spendsnap.core.receipt.ReceiptFields
import com.spendsnap.core.receipt.ReceiptParser
import com.spendsnap.core.receipt.ReceiptReader
import com.spendsnap.data.local.entity.ExpenseEntity
import com.spendsnap.data.repository.ExpenseRepository
import com.spendsnap.telemetry.Telemetry
import com.spendsnap.telemetry.TelemetryEvents
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CancellationException
import javax.inject.Inject

@HiltViewModel
class AddExpenseViewModel
    @Inject
    constructor(
        private val repository: ExpenseRepository,
        savedStateHandle: SavedStateHandle,
        private val csvImporter: CsvExpenseImporter,
        private val telemetry: Telemetry,
        private val receiptReader: ReceiptReader,
    ) : ViewModel() {
        private val initialExpenseId: String? = savedStateHandle["expenseId"]
        private val _uiState =
            MutableStateFlow(
                AddExpenseUiState(expenseId = initialExpenseId),
            )
        val uiState = _uiState.asStateFlow()

        init {
            load()
        }

        fun onEvent(event: AddExpenseEvent) {
            when (event) {
                is AddExpenseEvent.MerchantChanged ->
                    _uiState.update {
                        it.copy(merchant = event.value, merchantError = null, formError = null)
                    }

                is AddExpenseEvent.AmountChanged ->
                    _uiState.update {
                        it.copy(amount = event.value, amountError = null, formError = null)
                    }

                is AddExpenseEvent.CategorySelected ->
                    _uiState.update {
                        it.copy(selectedCategoryId = event.categoryId)
                    }

                is AddExpenseEvent.DateSelected ->
                    _uiState.update {
                        it.copy(occurredAt = event.occurredAt, isDateChosen = true)
                    }

                is AddExpenseEvent.NoteChanged ->
                    _uiState.update {
                        it.copy(note = event.value)
                    }

                is AddExpenseEvent.ReceiptCaptured -> readReceipt(event.uri)

                AddExpenseEvent.CameraMissing -> _uiState.update { it.copy(formError = "No camera app found") }
                is AddExpenseEvent.ImportCsv -> importCsv(event.content)
                AddExpenseEvent.Save -> save()
                AddExpenseEvent.DismissError -> _uiState.update { it.copy(formError = null) }
                AddExpenseEvent.DismissImportReport ->
                    _uiState.update {
                        it.copy(importSummary = null, importErrors = emptyList())
                    }
            }
        }

        private fun load() {
            viewModelScope.launch {
                val categories = repository.observeCategories().first()
                val existing = initialExpenseId?.let { repository.observeExpense(it).first() }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        categories = categories,
                        selectedCategoryId =
                            existing?.categoryId
                                ?: state.selectedCategoryId.ifBlank { categories.firstOrNull()?.id.orEmpty() },
                        merchant = existing?.merchant ?: state.merchant,
                        amount = existing?.let { formatCentsForEditing(it.amountCents) } ?: state.amount,
                        occurredAt = existing?.occurredAt ?: state.occurredAt,
                        note = existing?.note ?: state.note,
                        receiptUri = existing?.receiptUri ?: state.receiptUri,
                        formError =
                            if (initialExpenseId != null && existing == null) {
                                "Expense not found"
                            } else {
                                state.formError
                            },
                    )
                }
            }
        }

        /** Fills in only what the user has left empty. A photo that cannot be read is still attached. */
        private fun readReceipt(uri: String) {
            _uiState.update { it.copy(receiptUri = uri, isReadingReceipt = true, receiptMessage = null) }
            viewModelScope.launch {
                val fields =
                    try {
                        ReceiptParser(usesDayFirst(Locale.getDefault())).parse(receiptReader.read(uri))
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (error: Exception) {
                        telemetry.recordNonFatal(error)
                        ReceiptFields()
                    }
                _uiState.update { it.withReceipt(fields) }
            }
        }

        private fun AddExpenseUiState.withReceipt(fields: ReceiptFields): AddExpenseUiState {
            val merchantRead = fields.merchant?.takeIf { merchant.isBlank() }
            val totalRead = fields.totalCents?.takeIf { amount.isBlank() }
            val dateRead = fields.date?.takeIf { !isDateChosen && expenseId == null }
            val read = listOfNotNull(merchantRead?.let { "merchant" }, totalRead?.let { "amount" }, dateRead?.let { "date" })
            return copy(
                isReadingReceipt = false,
                merchant = merchantRead ?: merchant,
                amount = totalRead?.let(::formatCentsForEditing) ?: amount,
                occurredAt = dateRead?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: occurredAt,
                merchantError = if (merchantRead != null) null else merchantError,
                amountError = if (totalRead != null) null else amountError,
                receiptMessage =
                    if (read.isEmpty()) {
                        "Nothing was filled in from the photo."
                    } else {
                        "Read from the receipt: ${read.joinToString()}. Please check."
                    },
            )
        }

        private fun usesDayFirst(locale: Locale): Boolean {
            val pattern = (DateFormat.getDateInstance(DateFormat.SHORT, locale) as? SimpleDateFormat)?.toPattern().orEmpty()
            return pattern.indexOf('d') < pattern.indexOf('M')
        }

        private fun save() {
            val state = _uiState.value
            val merchant = state.merchant.trim()
            val merchantError = if (merchant.isEmpty()) "Merchant is required" else null
            val amountCents = AmountParser.parse(state.amount, Locale.getDefault())
            val amountError =
                if (amountCents == null) {
                    "Enter an amount greater than zero"
                } else {
                    null
                }

            if (merchantError != null || amountError != null) {
                _uiState.update {
                    it.copy(merchantError = merchantError, amountError = amountError)
                }
                return
            }
            if (state.selectedCategoryId.isBlank()) {
                _uiState.update { it.copy(formError = "Choose a category") }
                return
            }

            val cents = requireNotNull(amountCents)
            val expense =
                ExpenseEntity(
                    id = state.expenseId ?: UUID.randomUUID().toString(),
                    merchant = merchant,
                    amountCents = cents,
                    categoryId = state.selectedCategoryId,
                    occurredAt = state.occurredAt,
                    note = state.note.trim(),
                    receiptUri = state.receiptUri,
                )
            _uiState.update { it.copy(isSaving = true, formError = null) }
            viewModelScope.launch {
                try {
                    repository.upsert(expense)
                    telemetry.logEvent(
                        TelemetryEvents.EXPENSE_CREATED,
                        mapOf(
                            "amount_cents" to cents,
                            "category_id" to state.selectedCategoryId,
                            "has_receipt" to (state.receiptUri != null),
                        ),
                    )
                    if (state.receiptUri != null) {
                        telemetry.logEvent(
                            TelemetryEvents.RECEIPT_CAPTURED,
                            mapOf("expense_id" to expense.id),
                        )
                    }
                    _uiState.update { it.copy(isSaving = false, saved = true) }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            formError = error.message ?: "Could not save this expense",
                        )
                    }
                }
            }
        }

        private fun importCsv(content: String) {
            val categories = _uiState.value.categories
            if (categories.isEmpty()) {
                _uiState.update { it.copy(formError = "Categories are still loading") }
                return
            }
            _uiState.update { it.copy(isImporting = true, formError = null) }
            viewModelScope.launch {
                val result = csvImporter.parse(content, categories)
                try {
                    if (result.expenses.isNotEmpty()) {
                        repository.upsertAll(result.expenses)
                    }
                    telemetry.logEvent(
                        TelemetryEvents.CSV_IMPORTED,
                        mapOf(
                            "valid_count" to result.validCount,
                            "invalid_count" to result.errors.size,
                            "total_count" to (result.validCount + result.errors.size),
                        ),
                    )
                    _uiState.update {
                        it.copy(
                            isImporting = false,
                            importSummary = result.summary,
                            importErrors = result.errors,
                        )
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    _uiState.update {
                        it.copy(
                            isImporting = false,
                            formError = error.message ?: "CSV import failed",
                        )
                    }
                }
            }
        }

        private fun formatCentsForEditing(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString()
    }
