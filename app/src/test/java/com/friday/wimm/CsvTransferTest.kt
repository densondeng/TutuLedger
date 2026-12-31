package com.friday.wimm

import com.friday.wimm.data.model.Transaction
import com.friday.wimm.util.CSVParser
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class CsvTransferTest {
    @Test fun exportedRecordsKeepDatesAndTextWhenImported() {
        val rows = listOf(
            Transaction(amount = 12.30, merchant = "茶,饮\"店\"", source = "wechat", timestamp = 1711100000123,
                note = "=测试\n第二行", transactionNo = "000000000000123456", dataSource = "notification"),
            Transaction(amount = 800.0, merchant = "'收入", source = "alipay", timestamp = 1722100000123,
                type = "income", note = "咖啡，蛋糕")
        )
        val buffer = ByteArrayOutputStream()
        CSVParser.write(buffer, rows)
        assertTrue(buffer.toString("UTF-8").contains("\"'=测试"))
        assertEquals(rows.map { it.copy(dataSource = "file") }, CSVParser.parse(buffer.toByteArray().inputStream()))
    }

    @Test fun legacyThreeColumnFilesStillImport() {
        val row = CSVParser.parse("金额,商户,时间\n3.50,\"果汁,面包\",今天\n".byteInputStream()).single()
        assertEquals("果汁,面包", row.merchant)
        assertEquals(3.5, row.amount, 0.0)
    }

    @Test fun emptyExportDoesNotCreateTransactions() {
        val output = ByteArrayOutputStream()
        CSVParser.write(output, emptyList())
        assertTrue(CSVParser.parse(output.toByteArray().inputStream()).isEmpty())
    }
}
