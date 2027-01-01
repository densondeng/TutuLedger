package com.friday.wimm.data.database

import android.content.ContentValues
import android.content.Context
import androidx.core.database.sqlite.transaction
import com.friday.wimm.service.PaymentRules
import com.friday.wimm.service.ReceiptParser
import com.friday.wimm.data.model.toCents
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.friday.wimm.data.model.Card
import com.friday.wimm.data.model.CardCategory
import com.friday.wimm.data.model.CardMerchantCategory
import com.friday.wimm.data.model.Category
import com.friday.wimm.data.model.defaultCategories
import com.friday.wimm.data.model.CategoryRule
import com.friday.wimm.data.model.CategoryRules
import com.friday.wimm.data.model.RuleKind
import com.friday.wimm.data.model.canRememberMerchant
import com.friday.wimm.data.model.chainKeywords
import com.friday.wimm.data.model.defaultKeywords
import com.friday.wimm.data.model.MerchantCategory
import com.friday.wimm.data.model.Transaction

class DatabaseHelper(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    private val version = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val changes: kotlinx.coroutines.flow.StateFlow<Long> = version

    fun changed() {
        do {
            val before = version.value
        } while (!version.compareAndSet(before, before + 1))
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(SQL_CREATE_TRANSACTIONS)
        db.execSQL(SQL_CREATE_CATEGORIES)
        db.execSQL(SQL_CREATE_MERCHANT_CATEGORIES)
        db.execSQL(SQL_CREATE_IMPORT_RECORDS)
        db.execSQL(SQL_CREATE_CARDS)
        db.execSQL(SQL_CREATE_CARD_CATEGORIES)
        db.execSQL(SQL_CREATE_CARD_MERCHANT_CATEGORIES)
        indexes(db)
        initializeCategories(db)
        initializeKeywords(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE transactions ADD COLUMN type TEXT DEFAULT 'expense'")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE transactions ADD COLUMN transactionNo TEXT")
        }
        if (oldVersion < 4) {
            // 升级到版本4：添加 dataSource 字段标记来源（file/notification）
            db.execSQL("ALTER TABLE transactions ADD COLUMN dataSource TEXT DEFAULT 'file'")
            // 创建导入记录表
            db.execSQL(SQL_CREATE_IMPORT_RECORDS)
        }
        if (oldVersion < 5) {
            // 升级到版本5：添加 fileId 字段关联导入文件
            db.execSQL("ALTER TABLE transactions ADD COLUMN fileId INTEGER DEFAULT 0")
        }
        if (oldVersion < 6) {
            // 升级到版本6：添加卡片和分类表
            db.execSQL(SQL_CREATE_CARDS)
            db.execSQL(SQL_CREATE_CARD_CATEGORIES)
            db.execSQL(SQL_CREATE_CARD_MERCHANT_CATEGORIES)
        }
        if (oldVersion < 8) {
            db.execSQL("ALTER TABLE transactions RENAME TO legacy_transactions")
            db.execSQL(SQL_CREATE_TRANSACTIONS)
            db.execSQL("""INSERT INTO transactions
                (id,amountCents,merchant,categoryId,source,timestamp,note,type,transactionNo,dataSource,fileId)
                SELECT id,CAST(ROUND(amount * 100) AS INTEGER),merchant,categoryId,source,timestamp,
                    COALESCE(note,''),COALESCE(type,'expense'),transactionNo,COALESCE(dataSource,'file'),COALESCE(fileId,0)
                FROM legacy_transactions""")
            db.execSQL("DROP TABLE legacy_transactions")
        }
        if (oldVersion < 12) indexes(db)
        if (oldVersion < 9) initializeCategories(db)
        if (oldVersion < 11) initializeKeywords(db, oldVersion)
    }

    internal fun initializeKeywords(db: SQLiteDatabase, oldVersion: Int = 0) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS keyword_categories (
            keyword TEXT PRIMARY KEY COLLATE NOCASE NOT NULL CHECK(length(trim(keyword)) > 0),
            categoryId INTEGER NOT NULL
        )""")
        // 只为现存分类初始化，升级时不恢复用户已经删除的分类。
        val additions = if (oldVersion < 10) defaultKeywords else chainKeywords
        for ((keyword, category) in additions) {
            db.execSQL("""INSERT OR IGNORE INTO keyword_categories(keyword, categoryId)
                SELECT ?, id FROM categories WHERE name = ? ORDER BY id LIMIT 1""", arrayOf(keyword, category))
        }
    }

    // 新建、从旧版升级或恢复旧备份时执行一次。用户删除的预置分类不会在重启时重建。
    internal fun initializeCategories(db: SQLiteDatabase) {
        db.execSQL("""INSERT INTO categories(name, color)
            SELECT trim(cc.name), COALESCE(MIN(cc.color), '#39796B') FROM card_categories cc
            JOIN cards c ON c.id = cc.cardId AND c.isGlobal = 1
            WHERE trim(cc.name) <> '' AND NOT EXISTS (SELECT 1 FROM categories WHERE name = trim(cc.name))
            GROUP BY trim(cc.name)""")
        db.execSQL("""INSERT OR REPLACE INTO merchant_categories(merchant, categoryId)
            SELECT m.merchant, MIN(g.id) FROM card_merchant_categories m
            JOIN cards c ON c.id = m.cardId AND c.isGlobal = 1
            JOIN card_categories cc ON cc.id = m.categoryId AND cc.cardId = c.id
            JOIN categories g ON g.name = trim(cc.name) GROUP BY m.merchant""")
        db.delete("card_merchant_categories", "cardId IN (SELECT id FROM cards WHERE isGlobal = 1)", null)
        db.delete("card_categories", "cardId IN (SELECT id FROM cards WHERE isGlobal = 1)", null)
        for (category in defaultCategories) {
            db.execSQL("INSERT INTO categories(name,color) SELECT ?,? WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = ?)",
                arrayOf(category.name, category.color, category.name))
        }
    }

    private fun indexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_transactions_pending ON transactions(timestamp) WHERE amountCents <= 0")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_transactions_time ON transactions(timestamp)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_transactions_no ON transactions(transactionNo)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_transactions_merchant ON transactions(merchant, timestamp)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_transactions_file ON transactions(fileId)")
    }

    // 清空所有交易记录
    fun clearAllTransactions() {
        val db = writableDatabase
        db.delete("transactions", null, null)
        db.delete("import_records", null, null)
        changed()
    }

    // 删除指定文件的分析数据
    fun deleteFileAnalysis(fileId: Long) {
        require(fileId > 0)
        writableDatabase.transaction {
            delete("transactions", "fileId = ?", arrayOf(fileId.toString()))
            delete("import_records", "id = ?", arrayOf(fileId.toString()))
        }
        changed()
    }

    // 删除所有文件分析数据（只删除文件导入的数据，保留其他来源的账单）
    fun deleteAllFileAnalysis() {
        val db = writableDatabase
        db.transaction {
            delete("transactions", "dataSource = 'file'", null)
            delete("import_records", null, null)
        }
        changed()
    }

    // 获取指定文件的交易记录
    fun getTransactionsByFileId(fileId: Long): List<Transaction> {
        val transactions = mutableListOf<Transaction>()
        val db = readableDatabase
        val cursor = db.query("transactions", null, "fileId = ?", arrayOf(fileId.toString()), null, null, "timestamp DESC")
        with(cursor) {
            while (moveToNext()) {
                transactions.add(cursorToTransaction(this))
            }
        }
        cursor.close()
        return transactions
    }

    private fun cursorToTransaction(cursor: android.database.Cursor): Transaction {
        return Transaction(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            amount = cursor.getLong(cursor.getColumnIndexOrThrow("amountCents")) / 100.0,
            merchant = cursor.getString(cursor.getColumnIndexOrThrow("merchant")),
            categoryId = if (cursor.isNull(cursor.getColumnIndexOrThrow("categoryId"))) null else cursor.getLong(cursor.getColumnIndexOrThrow("categoryId")),
            source = cursor.getString(cursor.getColumnIndexOrThrow("source")),
            timestamp = cursor.getLong(cursor.getColumnIndexOrThrow("timestamp")),
            note = cursor.getString(cursor.getColumnIndexOrThrow("note")),
            type = cursor.getString(cursor.getColumnIndexOrThrow("type")),
            transactionNo = try { cursor.getString(cursor.getColumnIndexOrThrow("transactionNo")) } catch (e: Exception) { null },
            dataSource = try { cursor.getString(cursor.getColumnIndexOrThrow("dataSource")) } catch (e: Exception) { "file" },
            fileId = try { cursor.getLong(cursor.getColumnIndexOrThrow("fileId")) } catch (e: Exception) { 0 }
        )
    }

    // 导入记录管理
    private fun addImportRecord(fileName: String, startTime: Long, endTime: Long, count: Int): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("fileName", fileName)
            put("startTime", startTime)
            put("endTime", endTime)
            put("count", count)
            put("importTime", System.currentTimeMillis())
        }
        return db.insertOrThrow("import_records", null, values)
    }

    fun getAllImportRecords(): List<ImportRecord> {
        val records = mutableListOf<ImportRecord>()
        val db = readableDatabase
        val cursor = db.query("import_records", null, null, null, null, null, "importTime DESC")
        with(cursor) {
            while (moveToNext()) {
                records.add(ImportRecord(
                    id = getLong(getColumnIndexOrThrow("id")),
                    fileName = getString(getColumnIndexOrThrow("fileName")),
                    startTime = getLong(getColumnIndexOrThrow("startTime")),
                    endTime = getLong(getColumnIndexOrThrow("endTime")),
                    count = getInt(getColumnIndexOrThrow("count")),
                    importTime = getLong(getColumnIndexOrThrow("importTime"))
                ))
            }
        }
        cursor.close()
        return records
    }

    // 检查时间范围重叠
    fun checkTimeRangeOverlap(startTime: Long, endTime: Long): List<ImportRecord> {
        val records = mutableListOf<ImportRecord>()
        val db = readableDatabase
        val cursor = db.rawQuery(
            "SELECT * FROM import_records WHERE startTime <= ? AND endTime >= ?",
            arrayOf(endTime.toString(), startTime.toString())
        )
        with(cursor) {
            while (moveToNext()) {
                records.add(ImportRecord(
                    id = getLong(getColumnIndexOrThrow("id")),
                    fileName = getString(getColumnIndexOrThrow("fileName")),
                    startTime = getLong(getColumnIndexOrThrow("startTime")),
                    endTime = getLong(getColumnIndexOrThrow("endTime")),
                    count = getInt(getColumnIndexOrThrow("count")),
                    importTime = getLong(getColumnIndexOrThrow("importTime"))
                ))
            }
        }
        cursor.close()
        return records
    }

    data class SaveResult(val id: Long, val inserted: Boolean, val reason: String,
        val updated: Boolean = false, val saved: Transaction? = null)

    // 页面刷新可能补出真实单号，保留本次事件到原记录的映射，避免重复入账。
    private data class Recent(val id: Long, val timestamp: Long, val manual: Boolean)
    private val events = linkedMapOf<String, Recent>()

    @Synchronized
    fun insertTransactionDeduplicated(transaction: Transaction, eventKey: String? = null, manual: Boolean = false): SaveResult {
        val time = transaction.timestamp
        events.entries.removeAll { kotlin.math.abs(time - it.value.timestamp) > 60000L }
        val previous = events[eventKey]
        val result = writableDatabase.transaction {
            save(this, transaction, previous, manual)
        }
        if (eventKey != null && result.id > 0) {
            if (events.size >= 256) events.remove(events.keys.first())
            events[eventKey] = Recent(result.id, previous?.takeIf { it.id == result.id }?.timestamp ?: time,
                previous?.manual ?: manual)
        }
        if (result.inserted || result.updated) changed()
        return result
    }

    // 截图识别可能晚于手工编辑或删除，只允许补全当初那条记录。
    fun fillMissingMerchant(original: Transaction, merchant: String): Boolean {
        if (original.merchant !in setOf("未知支出", "未知收入") || merchant.isBlank()) return false
        val values = ContentValues().apply { put("merchant", merchant) }
        val count = writableDatabase.update("transactions", values,
            "id = ? AND source = ? AND type = ? AND timestamp = ? AND amountCents = ? AND merchant = ? AND COALESCE(transactionNo,'') = ?",
            arrayOf(original.id.toString(), original.source, original.type, original.timestamp.toString(),
                original.amount.toCents().toString(), original.merchant, original.transactionNo.orEmpty()))
        if (count == 1) changed()
        return count == 1
    }

    private fun enrich(db: SQLiteDatabase, old: Transaction, incoming: Transaction): SaveResult {
        val values = ContentValues()
        val complete = old.amount == 0.0 && incoming.amount > 0
        if (complete) values.put("amountCents", incoming.amount.toCents())
        if (old.merchant.startsWith("未知") && !incoming.merchant.startsWith("未知")) {
            values.put("merchant", incoming.merchant)
        }
        val number = incoming.transactionNo
        if (number != null && !number.startsWith("notify_") && !number.startsWith("page_") &&
            (old.transactionNo?.startsWith("notify_") == true || old.transactionNo?.startsWith("page_") == true)) {
            values.put("transactionNo", number)
        }
        if (values.size() > 0) db.update("transactions", values, "id = ?", arrayOf(old.id.toString()))
        val reason = if (values.size() > 0) "补全已有记录" else "重复事件或交易单号"
        val saved = old.copy(amount = if (complete) incoming.amount else old.amount,
            merchant = values.getAsString("merchant") ?: old.merchant,
            transactionNo = values.getAsString("transactionNo") ?: old.transactionNo)
        return SaveResult(old.id, false, reason, values.size() > 0, saved)
    }

    private fun save(db: SQLiteDatabase, transaction: Transaction, previous: Recent? = null, manual: Boolean = false): SaveResult {
        require(transaction.amount.isFinite() && transaction.amount >= 0)
        val paymentPage = transaction.dataSource == "accessibility"
        if (!transaction.transactionNo.isNullOrBlank()) {
            // 先查整本账，再用短期页面缓存补全，避免同一单号因收支方向误判而重复入账。
            db.query("transactions", null, "transactionNo = ? AND source = ?", arrayOf(transaction.transactionNo, transaction.source),
                null, null, null).use {
                if (it.moveToFirst()) {
                    val existing = cursorToTransaction(it)
                    if (PaymentRules.compatible(existing, transaction)) {
                        val result = enrich(db, existing, transaction)
                        if (result.updated) return result
                        val reason = if (transaction.transactionNo.startsWith("page_")) {
                            "跳过新增：本次页面已记账"
                        } else "跳过新增：该交易单号已记账"
                        return result.copy(reason = reason)
                    }
                    return SaveResult(existing.id, false, "相同单号或事件的字段冲突，保留原记录", saved = existing)
                }
            }
        }
        if (previous != null) {
            db.query("transactions", null, "id = ? AND source = ? AND type = ? AND timestamp BETWEEN ? AND ?",
                arrayOf(previous.id.toString(), transaction.source, transaction.type,
                    (previous.timestamp - 8000).toString(), (previous.timestamp + 8000).toString()), null, null, null).use {
                if (it.moveToFirst()) {
                    val row = cursorToTransaction(it)
                    if (PaymentRules.compatible(row, transaction)) return enrich(db, row, transaction)
                }
            }
        }
        val args = arrayOf((transaction.timestamp - 8000).toString(), (transaction.timestamp + 8000).toString())
        val candidates = mutableListOf<Transaction>()
        db.query("transactions", null, "timestamp BETWEEN ? AND ?", args, null, null, null).use {
            while (it.moveToNext()) {
                val row = cursorToTransaction(it)
                if (paymentPage && row.dataSource != "file") {
                    if (manual && row.dataSource == "accessibility") candidates.add(row)
                } else if (PaymentRules.samePayment(row, transaction)) {
                    return SaveResult(row.id, false, "渠道方向商户金额时间匹配")
                }
            }
        }
        // 系统浮窗可能使同一支付页换一个窗口编号。仅手动复读时匹配唯一的近期自动记录。
        if (manual && transaction.dataSource == "accessibility" && transaction.amount > 0) {
            val recent = events.filter { (key, event) -> key.startsWith("page_") && !event.manual }
                .values.mapTo(mutableSetOf()) { it.id }
            val target = candidates.singleOrNull { it.id in recent && it.amount == transaction.amount &&
                PaymentRules.compatible(it, transaction) }
            if (target != null) return enrich(db, target, transaction)
        }
        if (paymentPage && transaction.amount == 0.0) {
            return SaveResult(0, false, "缺少金额，等待页面更新")
        }
        val reason = if (transaction.amount > 0) "入账成功" else "已保存待补录"
        return SaveResult(insertTransaction(transaction), true, reason)
    }

    private fun insertTransaction(transaction: Transaction): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("amountCents", transaction.amount.toCents())
            put("merchant", transaction.merchant)
            val suggested = transaction.suggestedCategory?.takeIf { transaction.categoryId == null }
            val category = if (suggested != null) {
                val name = merchantLabels()[transaction.merchant.trim()] ?: suggested
                categoryId(db, name)
            } else transaction.categoryId
            put("categoryId", category)
            put("source", transaction.source)
            put("timestamp", transaction.timestamp)
            put("note", transaction.note)
            put("type", transaction.type)
            put("transactionNo", transaction.transactionNo)
            put("dataSource", transaction.dataSource)
            put("fileId", transaction.fileId)
        }
        return db.insertOrThrow("transactions", null, values)
    }

    fun importFile(name: String, rows: List<Transaction>): List<Transaction> {
        val inserted = writableDatabase.transaction {
            val file = addImportRecord(name, rows.minOf { it.timestamp }, rows.maxOf { it.timestamp }, 0)
            val saved = rows.filter { save(this, it.copy(fileId = file)).inserted }
            if (saved.isEmpty()) delete("import_records", "id = ?", arrayOf(file.toString()))
            else update("import_records", ContentValues().apply {
                put("count", saved.size)
                put("startTime", saved.minOf { it.timestamp })
                put("endTime", saved.maxOf { it.timestamp })
            }, "id = ?", arrayOf(file.toString()))
            saved
        }
        changed()
        return inserted
    }

    fun changeMerchant(rows: List<Transaction>, newName: String?) {
        require(rows.isNotEmpty() && (newName == null || newName.isNotBlank()))
        writableDatabase.transaction {
            rows.forEach { row ->
                val where = "id = ? AND merchant = ? AND timestamp = ? AND amountCents = ?"
                val args = arrayOf(row.id.toString(), row.merchant, row.timestamp.toString(), row.amount.toCents().toString())
                val changes = if (newName == null) delete("transactions", where, args)
                    else update("transactions", ContentValues().apply { put("merchant", newName) }, where, args)
                check(changes == 1)
            }
        }
        changed()
    }

    fun getPendingTransactions(): List<Transaction> {
        val transactions = mutableListOf<Transaction>()
        val db = readableDatabase
        val cursor = db.query("transactions", null, "amountCents <= 0", null, null, null, "timestamp DESC")
        with(cursor) {
            while (moveToNext()) {
                transactions.add(cursorToTransaction(this))
            }
        }
        cursor.close()
        return transactions
    }

    fun getPendingTransactionsByCard(card: Card): List<Transaction> {
        val transactions = mutableListOf<Transaction>()
        val db = readableDatabase
        val baseCondition = "amountCents <= 0"
        val selection = if (card.isGlobal) {
            baseCondition
        } else if (card.endTime > 0) {
            "$baseCondition AND timestamp >= ? AND timestamp <= ?"
        } else {
            "$baseCondition AND timestamp >= ?"
        }
        val selectionArgs = if (card.isGlobal) {
            null
        } else if (card.endTime > 0) {
            arrayOf(card.startTime.toString(), card.endTime.toString())
        } else {
            arrayOf(card.startTime.toString())
        }
        db.query("transactions", null, selection, selectionArgs, null, null, "timestamp DESC").use { cursor ->
            while (cursor.moveToNext()) transactions.add(cursorToTransaction(cursor))
        }
        return transactions
    }

    fun deleteTransaction(id: Long) {
        val db = writableDatabase
        db.delete("transactions", "id = ?", arrayOf(id.toString()))
        changed()
    }

    fun updateTransaction(original: Transaction, edited: Transaction, category: String?) {
        writableDatabase.transaction {
            val id = arrayOf(original.id.toString())
            query("transactions", null, "id = ?", id, null, null, null).use {
                check(it.moveToFirst() && cursorToTransaction(it) == original) { "交易已经变化，请重新打开后修改" }
            }
            val number = edited.transactionNo
            if (!number.isNullOrBlank() && (number != original.transactionNo || original.source != edited.source)) {
                query("transactions", arrayOf("id"), "source = ? AND transactionNo = ? AND id <> ?",
                    arrayOf(edited.source, number, original.id.toString()), null, null, null).use {
                    require(!it.moveToFirst()) { "该支付渠道已有相同交易单号" }
                }
            }
            val values = ContentValues().apply {
                put("amountCents", edited.amount.toCents())
                put("merchant", edited.merchant)
                put("type", edited.type)
                put("source", edited.source)
                put("timestamp", edited.timestamp)
                put("transactionNo", number)
                put("note", edited.note)
            }
            applyCategory(this, values, category, edited.merchant)
            check(update("transactions", values, "id = ?", id) == 1)
        }
        changed()
    }

    private fun categoryId(db: SQLiteDatabase, name: String): Long {
        require(name.isNotEmpty() && name !in listOf("未分类", "跟随商户", "跟随商户分类")) { "请使用其他分类名称" }
        return db.query("categories", arrayOf("id"), "name = ? COLLATE NOCASE", arrayOf(name), null, null, null).use {
            if (it.moveToFirst()) it.getLong(0) else null
        } ?: db.insertOrThrow("categories", null, ContentValues().apply {
            put("name", name)
            put("color", "#39796B")
        })
    }

    private fun applyCategory(db: SQLiteDatabase, values: ContentValues, category: String?, merchant: String) {
        // 仅用户明确选择分类并成功保存时学习。恢复跟随商户只解除这笔的指定分类。
        if (category == null) return
        if (category.isBlank()) {
            values.putNull("categoryId")
            return
        }
        val id = categoryId(db, category.trim())
        values.put("categoryId", id)
        if (canRememberMerchant(merchant)) saveMerchant(db, merchant.trim(), id)
    }

    // 手动录入允许连续记两笔同额交易，不套用支付页面的短时间去重规则。
    internal fun addManual(row: Transaction, category: String?) {
        require(row.dataSource == "manual" && row.id == 0L && row.fileId == 0L && row.transactionNo == null)
        require(row.amount.isFinite() && row.amount.toCents() > 0 && row.timestamp in 1..System.currentTimeMillis())
        require(row.type in setOf("expense", "income") && row.merchant.isNotBlank() && row.source.isNotBlank())
        writableDatabase.transaction {
            val values = ContentValues()
            applyCategory(this, values, category, row.merchant)
            insertTransaction(row.copy(categoryId = values.getAsLong("categoryId")))
        }
        changed()
    }

    fun importReceipt(row: Transaction, category: String?) {
        require(row.dataSource == "ocr" && row.amount > 0 && row.timestamp > 0)
        writableDatabase.transaction {
            val args = arrayOf(row.source, row.transactionNo.orEmpty(), (row.timestamp - 8000).toString(),
                (row.timestamp + 8000).toString())
            query("transactions", null, "source = ? AND (transactionNo = ? OR timestamp BETWEEN ? AND ?)",
                args, null, null, null).use { cursor ->
                while (cursor.moveToNext()) {
                    require(!ReceiptParser.duplicate(cursorToTransaction(cursor), row)) {
                        "已有相同单号或相近的同额交易，请核对原账单"
                    }
                }
            }
            val values = ContentValues()
            applyCategory(this, values, category, row.merchant)
            insertTransaction(row.copy(categoryId = values.getAsLong("categoryId"),
                suggestedCategory = row.suggestedCategory.takeIf { category == null }))
        }
        changed()
    }

    fun getTransactionsByMerchant(merchant: String): List<Transaction> {
        val transactions = mutableListOf<Transaction>()
        val db = readableDatabase
        val cursor = db.query("transactions", null, "merchant = ?", arrayOf(merchant), null, null, "timestamp DESC")
        with(cursor) {
            while (moveToNext()) {
                transactions.add(cursorToTransaction(this))
            }
        }
        cursor.close()
        return transactions
    }

    fun getAllTransactions(): List<Transaction> {
        val transactions = mutableListOf<Transaction>()
        val db = readableDatabase
        val cursor = db.query("transactions", null, null, null, null, null, "timestamp DESC")

        with(cursor) {
            while (moveToNext()) {
                transactions.add(cursorToTransaction(this))
            }
        }
        cursor.close()
        return transactions
    }

    // 按时间范围查询交易记录
    fun getTransactionsByTimeRange(startTime: Long, endTime: Long): List<Transaction> {
        val transactions = mutableListOf<Transaction>()
        val db = readableDatabase
        val cursor = db.query(
            "transactions",
            null,
            "timestamp BETWEEN ? AND ?",
            arrayOf(startTime.toString(), endTime.toString()),
            null,
            null,
            "timestamp DESC"
        )

        with(cursor) {
            while (moveToNext()) {
                transactions.add(cursorToTransaction(this))
            }
        }
        cursor.close()
        return transactions
    }

    fun getMerchantTotals(): List<MerchantTotal> {
        val totals = mutableListOf<MerchantTotal>()
        val db = readableDatabase
        val cursor = db.rawQuery(
            "SELECT merchant, SUM(amountCents) / 100.0 as total, type FROM transactions GROUP BY merchant, type ORDER BY total DESC",
            null
        )

        with(cursor) {
            while (moveToNext()) {
                val total = MerchantTotal(
                    merchant = getString(getColumnIndexOrThrow("merchant")),
                    total = getDouble(getColumnIndexOrThrow("total")),
                    type = getString(getColumnIndexOrThrow("type"))
                )
                totals.add(total)
            }
        }
        cursor.close()
        return totals
    }

    fun getTotalAmount(): Pair<Double, Double> {
        val db = readableDatabase
        val cursor = db.rawQuery(
            "SELECT SUM(CASE WHEN type = 'expense' THEN amountCents / 100.0 ELSE 0 END) as totalExpense, " +
            "SUM(CASE WHEN type = 'income' THEN amountCents / 100.0 ELSE 0 END) as totalIncome FROM transactions",
            null
        )
        var totalExpense = 0.0
        var totalIncome = 0.0
        if (cursor.moveToFirst()) {
            totalExpense = cursor.getDouble(0)
            totalIncome = cursor.getDouble(1)
        }
        cursor.close()
        return Pair(totalExpense, totalIncome)
    }

    // 分类操作
    fun insertCategory(category: Category): Long {
        val name = category.name.trim()
        require(name.isNotEmpty() && name !in listOf("未分类", "跟随商户", "跟随商户分类")) { "请使用其他分类名称" }
        val id = writableDatabase.transaction {
            query("categories", arrayOf("id"), "name = ? COLLATE NOCASE", arrayOf(name), null, null, null).use {
                require(!it.moveToFirst()) { "已有同名分类" }
            }
            insertOrThrow("categories", null, ContentValues().apply {
                put("name", name)
                put("color", category.color)
            })
        }
        changed()
        return id
    }

    fun getAllCategories(): List<Category> {
        val categories = mutableListOf<Category>()
        val db = readableDatabase
        val cursor = db.query("categories", null, null, null, null, null, "id ASC")

        with(cursor) {
            while (moveToNext()) {
                val category = Category(
                    id = getLong(getColumnIndexOrThrow("id")),
                    name = getString(getColumnIndexOrThrow("name")),
                    color = getString(getColumnIndexOrThrow("color"))
                )
                categories.add(category)
            }
        }
        cursor.close()
        return categories
    }

    fun deleteCategory(category: Category) {
        writableDatabase.transaction {
            val args = arrayOf(category.id.toString())
            update("transactions", ContentValues().apply { putNull("categoryId") }, "categoryId = ?", args)
            delete("merchant_categories", "categoryId = ?", args)
            delete("keyword_categories", "categoryId = ?", args)
            delete("categories", "id = ?", args)
        }
        changed()
    }

    fun merchantLabels(): Map<String, String> = buildMap {
        readableDatabase.rawQuery("""SELECT m.merchant, c.name FROM merchant_categories m
            JOIN categories c ON c.id = m.categoryId""", null).use { cursor ->
            while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1))
        }
    }

    fun merchantNames(): List<String> = buildList {
        readableDatabase.rawQuery("""SELECT merchant FROM transactions UNION SELECT merchant FROM merchant_categories
            ORDER BY merchant""", null).use { cursor ->
            while (cursor.moveToNext()) add(cursor.getString(0))
        }
    }

    private fun saveMerchant(db: SQLiteDatabase, merchant: String, categoryId: Long) {
        db.replaceOrThrow("merchant_categories", null, ContentValues().apply {
            put("merchant", merchant)
            put("categoryId", categoryId)
        })
    }

    fun setMerchantCategory(merchant: String, categoryId: Long?) {
        writableDatabase.transaction {
            if (categoryId != null) saveMerchant(this, merchant.trim(), categoryId)
            else delete("merchant_categories", "merchant = ?", arrayOf(merchant.trim()))
        }
        changed()
    }

    internal fun categoryRules(): CategoryRules {
        val keywords = buildMap {
            readableDatabase.rawQuery("""SELECT k.keyword, c.name FROM keyword_categories k
                JOIN categories c ON c.id = k.categoryId ORDER BY c.id, k.keyword""", null).use { cursor ->
                while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1))
            }
        }
        return CategoryRules(merchantLabels(), keywords)
    }

    // 直接编辑和整表导入共用同一事务。重命名不能覆盖其他规则，批量导入按预览合并。
    internal fun saveRules(rules: List<CategoryRule>, original: CategoryRule? = null, merging: Boolean = false) {
        writableDatabase.transaction {
            if (original != null) {
                val args = arrayOf(original.term)
                val removed = when (original.kind) {
                    RuleKind.KEYWORD -> delete("keyword_categories", "keyword = ?", args)
                    RuleKind.MERCHANT -> delete("merchant_categories", "merchant = ?", args)
                }
                require(removed == 1) { "规则已变化，请重新打开" }
            }
            val ids = mutableMapOf<String, Long>()
            for (rule in rules) {
                rule.validate()
                val id = ids.getOrPut(rule.category) { categoryId(this, rule.category) }
                val keyword = rule.kind == RuleKind.KEYWORD
                val table = if (keyword) "keyword_categories" else "merchant_categories"
                val column = if (keyword) "keyword" else "merchant"
                val values = ContentValues().apply {
                    put(column, rule.term)
                    put("categoryId", id)
                }
                val mode = if (merging) SQLiteDatabase.CONFLICT_REPLACE else SQLiteDatabase.CONFLICT_IGNORE
                require(insertWithOnConflict(table, null, values, mode) != -1L) { "已存在同名规则，请直接修改" }
            }
        }
        changed()
    }

    fun getMerchantCategory(merchant: String): MerchantCategory? {
        val db = readableDatabase
        val cursor = db.query(
            "merchant_categories",
            null,
            "merchant = ?",
            arrayOf(merchant),
            null,
            null,
            null
        )

        var merchantCategory: MerchantCategory? = null
        if (cursor.moveToFirst()) {
            merchantCategory = MerchantCategory(
                merchant = cursor.getString(cursor.getColumnIndexOrThrow("merchant")),
                categoryId = cursor.getLong(cursor.getColumnIndexOrThrow("categoryId"))
            )
        }
        cursor.close()
        return merchantCategory
    }

    // 卡片操作
    fun insertCard(card: Card): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("name", card.name)
            put("startTime", card.startTime)
            put("endTime", card.endTime)
            put("isGlobal", if (card.isGlobal) 1 else 0)
            put("createdAt", card.createdAt)
        }
        return db.insertOrThrow("cards", null, values).also { changed() }
    }

    fun getAllCards(): List<Card> {
        val cards = mutableListOf<Card>()
        val db = readableDatabase
        val cursor = db.query("cards", null, null, null, null, null, "createdAt ASC")
        with(cursor) {
            while (moveToNext()) {
                cards.add(Card(
                    id = getLong(getColumnIndexOrThrow("id")),
                    name = getString(getColumnIndexOrThrow("name")),
                    startTime = getLong(getColumnIndexOrThrow("startTime")),
                    endTime = getLong(getColumnIndexOrThrow("endTime")),
                    isGlobal = getInt(getColumnIndexOrThrow("isGlobal")) == 1,
                    createdAt = getLong(getColumnIndexOrThrow("createdAt"))
                ))
            }
        }
        cursor.close()
        return cards
    }

    fun getCard(cardId: Long): Card? {
        val db = readableDatabase
        val cursor = db.query("cards", null, "id = ?", arrayOf(cardId.toString()), null, null, null)
        var card: Card? = null
        if (cursor.moveToFirst()) {
            card = Card(
                id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                startTime = cursor.getLong(cursor.getColumnIndexOrThrow("startTime")),
                endTime = cursor.getLong(cursor.getColumnIndexOrThrow("endTime")),
                isGlobal = cursor.getInt(cursor.getColumnIndexOrThrow("isGlobal")) == 1,
                createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("createdAt"))
            )
        }
        cursor.close()
        return card
    }

    fun updateCard(card: Card) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("name", card.name)
            put("startTime", card.startTime)
            put("endTime", card.endTime)
        }
        db.update("cards", values, "id = ?", arrayOf(card.id.toString()))
        changed()
    }

    fun deleteCard(cardId: Long) {
        val db = writableDatabase
        db.delete("card_merchant_categories", "cardId = ?", arrayOf(cardId.toString()))
        db.delete("card_categories", "cardId = ?", arrayOf(cardId.toString()))
        db.delete("cards", "id = ?", arrayOf(cardId.toString()))
        changed()
    }

    // 卡片分类操作
    fun insertCardCategory(cardCategory: CardCategory): Long {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("cardId", cardCategory.cardId)
            put("name", cardCategory.name)
            put("color", cardCategory.color)
        }
        return db.insert("card_categories", null, values)
    }

    fun getCardCategories(cardId: Long): List<CardCategory> {
        val categories = mutableListOf<CardCategory>()
        val db = readableDatabase
        val cursor = db.query("card_categories", null, "cardId = ?", arrayOf(cardId.toString()), null, null, "name ASC")
        with(cursor) {
            while (moveToNext()) {
                categories.add(CardCategory(
                    id = getLong(getColumnIndexOrThrow("id")),
                    cardId = getLong(getColumnIndexOrThrow("cardId")),
                    name = getString(getColumnIndexOrThrow("name")),
                    color = getString(getColumnIndexOrThrow("color"))
                ))
            }
        }
        cursor.close()
        return categories
    }

    fun deleteCardCategory(categoryId: Long) {
        val db = writableDatabase
        db.delete("card_merchant_categories", "categoryId = ?", arrayOf(categoryId.toString()))
        db.delete("card_categories", "id = ?", arrayOf(categoryId.toString()))
        changed()
    }

    // 卡片收款方分类映射
    fun setCardMerchantCategory(cardId: Long, merchant: String, categoryId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("card_merchant_categories", "cardId = ? AND merchant = ?", arrayOf(cardId.toString(), merchant))
            val values = ContentValues().apply {
                put("cardId", cardId)
                put("merchant", merchant)
                put("categoryId", categoryId)
            }
            db.insert("card_merchant_categories", null, values)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun getCardMerchantCategory(cardId: Long, merchant: String): Long? {
        val db = readableDatabase
        val cursor = db.query(
            "card_merchant_categories",
            arrayOf("categoryId"),
            "cardId = ? AND merchant = ?",
            arrayOf(cardId.toString(), merchant),
            null, null, null
        )
        var categoryId: Long? = null
        if (cursor.moveToFirst()) {
            categoryId = cursor.getLong(cursor.getColumnIndexOrThrow("categoryId"))
        }
        cursor.close()
        return categoryId
    }

    internal fun cardMerchantLabels(cardId: Long): Map<String, String> = buildMap {
        readableDatabase.rawQuery("""SELECT m.merchant, c.name FROM card_merchant_categories m
            JOIN card_categories c ON c.id = m.categoryId AND c.cardId = m.cardId
            WHERE m.cardId = ?""", arrayOf(cardId.toString())).use { cursor ->
            while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1))
        }
    }

    internal fun cardAmounts(start: Long, end: Long): Pair<Long, Long> {
        val sql = """SELECT SUM(CASE WHEN type = 'expense' THEN amountCents END),
            SUM(CASE WHEN type = 'income' THEN amountCents END) FROM transactions
            WHERE timestamp BETWEEN ? AND ? AND amountCents > 0"""
        return readableDatabase.rawQuery(sql, arrayOf(start.toString(), end.toString())).use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0) to cursor.getLong(1)
        }
    }

    // 按时间倒序逐行累计，汇总不加载备注、订单号等明细，也不构造整本交易列表。
    internal inline fun scanTotals(start: Long, end: Long, withCategory: Boolean, withSource: Boolean,
        accept: (Long, Long, String, Boolean, Long?, String, String) -> Unit) {
        val columns = buildList {
            add("timestamp")
            add("amountCents")
            add("merchant")
            add("type = 'expense'")
            if (withCategory) add("categoryId")
            if (withSource) {
                add("source")
                add("dataSource")
            }
        }
        val sql = """SELECT ${columns.joinToString()} FROM transactions
            WHERE timestamp BETWEEN ? AND ? AND amountCents > 0 AND type IN ('expense','income')
            ORDER BY timestamp DESC"""
        readableDatabase.rawQuery(sql, arrayOf(start.toString(), end.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                accept(cursor.getLong(0), cursor.getLong(1), cursor.getString(2), cursor.getInt(3) == 1,
                    if (withCategory && !cursor.isNull(4)) cursor.getLong(4) else null,
                    if (withSource) cursor.getString(columns.size - 2) else "",
                    if (withSource) cursor.getString(columns.size - 1).orEmpty() else "")
            }
        }
    }

    companion object {
        const val DATABASE_NAME = "expense_database"
        const val DATABASE_VERSION = 12

        private const val SQL_CREATE_TRANSACTIONS = """
            CREATE TABLE transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                amountCents INTEGER NOT NULL,
                merchant TEXT NOT NULL,
                categoryId INTEGER,
                source TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                note TEXT DEFAULT '',
                type TEXT DEFAULT 'expense',
                transactionNo TEXT,
                dataSource TEXT DEFAULT 'file',
                fileId INTEGER DEFAULT 0
            )
        """

        private const val SQL_CREATE_CATEGORIES = """
            CREATE TABLE categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                color TEXT NOT NULL
            )
        """

        private const val SQL_CREATE_MERCHANT_CATEGORIES = """
            CREATE TABLE merchant_categories (
                merchant TEXT PRIMARY KEY,
                categoryId INTEGER NOT NULL
            )
        """

        private const val SQL_CREATE_IMPORT_RECORDS = """
            CREATE TABLE import_records (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fileName TEXT NOT NULL,
                startTime INTEGER NOT NULL,
                endTime INTEGER NOT NULL,
                count INTEGER NOT NULL,
                importTime INTEGER NOT NULL
            )
        """

        private const val SQL_CREATE_CARDS = """
            CREATE TABLE cards (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                startTime INTEGER NOT NULL,
                endTime INTEGER DEFAULT 0,
                isGlobal INTEGER DEFAULT 0,
                createdAt INTEGER NOT NULL
            )
        """

        private const val SQL_CREATE_CARD_CATEGORIES = """
            CREATE TABLE card_categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                cardId INTEGER NOT NULL,
                name TEXT NOT NULL,
                color TEXT DEFAULT '#E57373',
                FOREIGN KEY (cardId) REFERENCES cards(id) ON DELETE CASCADE
            )
        """

        private const val SQL_CREATE_CARD_MERCHANT_CATEGORIES = """
            CREATE TABLE card_merchant_categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                cardId INTEGER NOT NULL,
                merchant TEXT NOT NULL,
                categoryId INTEGER NOT NULL,
                FOREIGN KEY (cardId) REFERENCES cards(id) ON DELETE CASCADE,
                FOREIGN KEY (categoryId) REFERENCES card_categories(id) ON DELETE CASCADE
            )
        """
    }
}

data class MerchantTotal(
    val merchant: String,
    val total: Double,
    val type: String = "expense",
    val lastTimestamp: Long = 0L
)

data class ImportRecord(
    val id: Long,
    val fileName: String,
    val startTime: Long,
    val endTime: Long,
    val count: Int,
    val importTime: Long
)
