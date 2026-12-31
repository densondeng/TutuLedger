package com.friday.wimm.util

import com.friday.wimm.data.model.CategoryRule
import com.friday.wimm.data.model.RuleKind
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.CodingErrorAction

internal object CategoryRuleFile {
    private const val HEADER = "类型,匹配内容,分类"
    private const val MAX_CHARS = 4 * 1024 * 1024

    fun write(output: OutputStream, rules: List<CategoryRule>) {
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write("\uFEFF$HEADER\r\n")
            for (rule in rules) {
                writer.write("${rule.kind.label},${CSVParser.cell(rule.term)},${CSVParser.cell(rule.category)}\r\n")
            }
        }
    }

    fun read(input: InputStream): List<CategoryRule> {
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        val text = java.io.InputStreamReader(input, decoder).use { reader ->
            val chunk = CharArray(8192)
            buildString {
                while (true) {
                    val count = reader.read(chunk)
                    if (count < 0) break
                    require(length + count <= MAX_CHARS) { "规则文件过大，请分批导入" }
                    append(chunk, 0, count)
                }
            }
        }
        val lines = text.removePrefix("\uFEFF").lineSequence().iterator()
        require(lines.hasNext() && CSVParser.fields(lines.next()) == HEADER.split(',')) {
            "请使用分类规则表格，表头为「$HEADER」"
        }
        val result = mutableListOf<CategoryRule>()
        val keys = mutableSetOf<Pair<RuleKind, String>>()
        var number = 1
        while (lines.hasNext()) {
            val line = lines.next()
            number++
            if (line.isBlank()) continue
            val record = StringBuilder(line)
            var quoted = line.count { it == '"' } % 2 != 0
            while (quoted) {
                require(lines.hasNext()) { "第 $number 行引号未闭合" }
                val next = lines.next()
                record.append('\n').append(next)
                number++
                quoted = next.count { it == '"' } % 2 == 0
            }
            val cells = CSVParser.fields(record.toString())
            require(cells.size == 3) { "第 $number 行应有三列" }
            val kind = RuleKind.entries.find { it.label == cells[0].trim() }
                ?: throw IllegalArgumentException("第 $number 行类型应为关键词或商户")
            val rule = CategoryRule(kind, cells[1].removePrefix("'").trim(), cells[2].removePrefix("'").trim())
            rule.validate()
            require(keys.add(rule.key)) { "第 $number 行与前面的规则重名，请合并后重试" }
            result.add(rule)
        }
        require(result.isNotEmpty()) { "文件中没有分类规则" }
        return result
    }
}
