package com.friday.wimm.ui.import_screen

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.friday.wimm.data.repository.TransactionRepository
import com.friday.wimm.util.CSVParser
import com.friday.wimm.data.model.totalYuan
import com.friday.wimm.util.XLSXParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException

class ImportViewModel(private val repository: TransactionRepository) : ViewModel() {
    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState

    data class ExportState(val busy: Boolean = false, val message: String? = null)
    private val _exportState = MutableStateFlow(ExportState())
    val exportState: StateFlow<ExportState> = _exportState

    fun clearExportResult() {
        if (_exportState.value.busy) return
        _exportState.value = ExportState()
    }

    fun exportToUri(context: Context, uri: Uri) {
        if (_exportState.value.busy) return
        _exportState.value = ExportState(busy = true)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val transactions = repository.getAllTransactions()
                val stream = context.contentResolver.openOutputStream(uri, "wt")
                    ?: throw java.io.IOException("无法打开文件")
                stream.use { CSVParser.write(it, transactions) }
                _exportState.value = ExportState(message = "已导出 ${transactions.size} 笔交易")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _exportState.value = ExportState(message = "保存失败，请检查剩余空间或选择其他位置")
            }
        }
    }

    fun importFromUri(context: Context, uri: Uri) {
        if (_importState.value == ImportState.Loading) return
        _importState.value = ImportState.Loading
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val fileName = getFileName(context, uri)
                val inputStream = context.contentResolver.openInputStream(uri)
                if (inputStream != null) {
                    val transactions = inputStream.use {
                        if (fileName.endsWith(".xlsx", ignoreCase = true)) XLSXParser.parse(it)
                        else CSVParser.parse(it)
                    }

                    if (transactions.isEmpty()) {
                        _importState.value = ImportState.Error("未解析到任何交易记录")
                        return@launch
                    }

                    // 计算文件时间范围
                    val minTime = transactions.minOf { it.timestamp }
                    val maxTime = transactions.maxOf { it.timestamp }

                    // 检查时间范围重叠
                    val overlapRecords = repository.checkTimeRangeOverlap(minTime, maxTime)

                    val saved = repository.importFile(fileName, transactions)
                    val insertedCount = saved.size
                    if (insertedCount == 0) {
                        _importState.value = ImportState.Error("账单中的交易已存在，未重复导入")
                        return@launch
                    }

                    val expenseCount = saved.count { it.type == "expense" }
                    val incomeCount = saved.count { it.type == "income" }
                    val totalExpense = saved.filter { it.type == "expense" }.totalYuan()
                    val totalIncome = saved.filter { it.type == "income" }.totalYuan()

                    _importState.value = ImportState.Success(
                        count = insertedCount,
                        totalCount = transactions.size,
                        expenseCount = expenseCount,
                        incomeCount = incomeCount,
                        totalExpense = totalExpense,
                        totalIncome = totalIncome,
                        fileName = fileName,
                        overlapCount = overlapRecords.size
                    )
                } else {
                    _importState.value = ImportState.Error("无法读取文件")
                }
            } catch (e: Exception) {
                _importState.value = ImportState.Error(e.message ?: "导入失败")
            }
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            _importState.value = ImportState.Loading
            try {
                repository.deleteAllFileAnalysis()
                _importState.value = ImportState.Cleared
            } catch (e: Exception) {
                _importState.value = ImportState.Error(e.message ?: "清空失败")
            }
        }
    }

    fun deleteFileAnalysis(fileId: Long) {
        viewModelScope.launch {
            repository.deleteFileAnalysis(fileId)
        }
    }

    suspend fun deleteImportRecord(fileId: Long) {
        repository.deleteFileAnalysis(fileId)
    }

    suspend fun getImportRecords() = repository.getAllImportRecords()

    suspend fun getTransactionsByFileId(fileId: Long) = repository.getTransactionsByFileId(fileId)

    private fun getFileName(context: Context, uri: Uri): String {
        var fileName = ""
        if (uri.scheme == "content") {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) {
                        fileName = it.getString(nameIndex) ?: ""
                    }
                }
            }
        }
        if (fileName.isEmpty()) {
            fileName = uri.lastPathSegment ?: ""
        }
        return fileName
    }

    sealed class ImportState {
        object Idle : ImportState()
        object Loading : ImportState()
        object Cleared : ImportState()
        data class Success(
            val count: Int,
            val totalCount: Int = 0,
            val expenseCount: Int = 0,
            val incomeCount: Int = 0,
            val totalExpense: Double = 0.0,
            val totalIncome: Double = 0.0,
            val fileName: String = "",
            val overlapCount: Int = 0  // 与已有数据重叠的导入记录数
        ) : ImportState()
        data class Error(val message: String) : ImportState()
    }

    class Factory(private val repository: TransactionRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ImportViewModel(repository) as T
        }
    }
}
