package com.friday.wimm.util

import com.friday.wimm.data.model.Transaction
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object CSVParser {
    private const val HEADER = "交易时间,收支,金额,商户,支付渠道,备注,交易单号,时间戳,原始来源"

    // 保护表格内的文本和长单号，回读时还原前缀。
    internal fun cell(value: String): String {
        val text = if (value.startsWith("'") || value.trimStart().firstOrNull() in listOf('=', '+', '-', '@') ||
            value.firstOrNull()?.isDigit() == true) "'$value" else value
        return "\"" + text.replace("\"", "\"\"") + "\""
    }

    fun write(output: OutputStream, transactions: List<Transaction>) {
        val date = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write("\uFEFF$HEADER\r\n")
            for (tx in transactions) {
                val channel = when (tx.source) {
                    "wechat" -> "微信支付"
                    "alipay" -> "支付宝"
                    else -> tx.source
                }
                val row = listOf(date.format(Instant.ofEpochMilli(tx.timestamp)),
                    if (tx.type == "income") "收入" else "支出", tx.amount.toString(),
                    cell(tx.merchant), cell(channel), cell(tx.note), cell(tx.transactionNo.orEmpty()),
                    tx.timestamp.toString(), cell(tx.dataSource))
                writer.write(row.joinToString(",") + "\r\n")
            }
        }
    }

    internal fun fields(record: String): List<String> {
        val result = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < record.length) {
            val ch = record[i++]
            when {
                ch == '"' && quoted && record.getOrNull(i) == '"' -> {
                    field.append('"')
                    i++
                }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> {
                    result.add(field.toString())
                    field.clear()
                }
                else -> field.append(ch)
            }
        }
        require(!quoted) { "账单有未闭合的引号" }
        result.add(field.toString())
        return result
    }

    fun parse(inputStream: InputStream): List<Transaction> {
        val transactions = mutableListOf<Transaction>()
        inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val first = reader.readLine()?.removePrefix("\uFEFF") ?: return emptyList()
            val exported = first == HEADER
            var line = if (exported) reader.readLine() else first
            while (line != null) {
                if (line.isNotBlank()) {
                    val record = StringBuilder(line)
                    var quoted = line.count { it == '"' } % 2 != 0
                    while (quoted) {
                        val next = reader.readLine() ?: error("账单有未闭合的引号")
                        record.append('\n').append(next)
                        quoted = next.count { it == '"' } % 2 == 0
                    }
                    val parts = fields(record.toString())
                    if (exported) {
                        require(parts.size == 9 && parts[1] in listOf("收入", "支出")) { "交易明细格式错误" }
                        val amount = parts[2].toDouble()
                        require(amount.isFinite()) { "交易金额格式错误" }
                        transactions.add(Transaction(
                            amount = amount, merchant = parts[3].removePrefix("'"),
                            source = when (val channel = parts[4].removePrefix("'")) {
                                "微信支付" -> "wechat"
                                "支付宝" -> "alipay"
                                else -> channel
                            },
                            timestamp = parts[7].toLong(), type = if (parts[1] == "收入") "income" else "expense",
                            note = parts[5].removePrefix("'"), transactionNo = parts[6].removePrefix("'").ifEmpty { null }
                        ))
                    } else if (parts.size >= 3) {
                        val amount = parts[0].trim().toDoubleOrNull()
                        val merchant = parts[1].trim()
                        if (amount != null && amount.isFinite() && merchant.isNotBlank()) {
                            transactions.add(Transaction(amount = amount, merchant = merchant,
                                source = "csv", timestamp = System.currentTimeMillis()))
                        }
                    }
                }
                line = reader.readLine()
            }
        }
        return transactions
    }
}
