package com.friday.wimm.data.repository

import com.friday.wimm.data.database.DatabaseHelper
import com.friday.wimm.data.database.ImportRecord
import com.friday.wimm.data.database.MerchantTotal
import com.friday.wimm.data.model.Card
import com.friday.wimm.data.model.Transaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TransactionRepository(private val dbHelper: DatabaseHelper) {

    suspend fun insertDeduplicated(transaction: Transaction, eventKey: String? = null, manual: Boolean = false): DatabaseHelper.SaveResult =
        withContext(Dispatchers.IO) { dbHelper.insertTransactionDeduplicated(transaction, eventKey, manual) }

    suspend fun fillMissingMerchant(original: Transaction, merchant: String): Boolean = withContext(Dispatchers.IO) {
        dbHelper.fillMissingMerchant(original, merchant)
    }

    internal suspend fun addManual(row: Transaction, category: String?) = withContext(Dispatchers.IO) {
        dbHelper.addManual(row, category)
    }

    suspend fun importReceipt(row: Transaction, category: String?) = withContext(Dispatchers.IO) {
        dbHelper.importReceipt(row, category)
    }

    suspend fun importFile(name: String, rows: List<Transaction>): List<Transaction> = withContext(Dispatchers.IO) {
        dbHelper.importFile(name, rows)
    }

    suspend fun getAllTransactions(): List<Transaction> = withContext(Dispatchers.IO) {
        dbHelper.getAllTransactions()
    }

    suspend fun getTransactionsByTimeRange(startTime: Long, endTime: Long): List<Transaction> =
        withContext(Dispatchers.IO) {
            dbHelper.getTransactionsByTimeRange(startTime, endTime)
        }

    suspend fun getMerchantTotals(): List<MerchantTotal> = withContext(Dispatchers.IO) {
        dbHelper.getMerchantTotals()
    }

    suspend fun getTotalAmount(): Pair<Double, Double> = withContext(Dispatchers.IO) {
        dbHelper.getTotalAmount()
    }

    suspend fun clearAllTransactions() = withContext(Dispatchers.IO) {
        dbHelper.clearAllTransactions()
    }

    suspend fun deleteFileAnalysis(fileId: Long) = withContext(Dispatchers.IO) {
        dbHelper.deleteFileAnalysis(fileId)
    }

    suspend fun deleteAllFileAnalysis() = withContext(Dispatchers.IO) {
        dbHelper.deleteAllFileAnalysis()
    }

    suspend fun getTransactionsByFileId(fileId: Long): List<Transaction> = withContext(Dispatchers.IO) {
        dbHelper.getTransactionsByFileId(fileId)
    }

    suspend fun getPendingTransactions(): List<Transaction> = withContext(Dispatchers.IO) {
        dbHelper.getPendingTransactions()
    }

    suspend fun getPendingTransactionsByCard(card: Card): List<Transaction> = withContext(Dispatchers.IO) {
        dbHelper.getPendingTransactionsByCard(card)
    }

    suspend fun deleteTransaction(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.deleteTransaction(id)
    }

    suspend fun updateTransaction(original: Transaction, edited: Transaction, category: String?) = withContext(Dispatchers.IO) {
        dbHelper.updateTransaction(original, edited, category)
    }

    suspend fun getTransactionsByMerchant(merchant: String): List<Transaction> = withContext(Dispatchers.IO) {
        dbHelper.getTransactionsByMerchant(merchant)
    }

    // 导入记录管理
    suspend fun getAllImportRecords(): List<ImportRecord> = withContext(Dispatchers.IO) {
        dbHelper.getAllImportRecords()
    }

    suspend fun checkTimeRangeOverlap(startTime: Long, endTime: Long): List<ImportRecord> =
        withContext(Dispatchers.IO) {
            dbHelper.checkTimeRangeOverlap(startTime, endTime)
        }
}
