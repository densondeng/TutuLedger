package com.friday.wimm

import com.friday.wimm.data.model.*
import com.friday.wimm.util.CategoryRuleFile
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class CategoryRulesTest {
    @Test fun prefersLongerKeywordsThenFirstOccurrence() {
        val rules = CategoryRules(keywords = defaultKeywords)
        assertTrue(defaultKeywords.values.all { name -> defaultCategories.any { it.name == name } })
        for ((name, category) in mapOf("时代商场" to "购物", "零食很忙" to "食品", "喜茶" to "食品",
            "华南餐饮有限公司" to "食品", "茶具店" to "日常用品", "市中心医院" to "医疗",
            "西山商场停车场" to "交通", "瑞达物业" to "物业", "好声音ktv" to "娱乐")) {
            assertEquals(name, category, rules.keywordCategory(name))
        }
        assertNull(rules.keywordCategory("王小明"))
    }

    @Test fun chainNamesWorkInReceiptsAndStillRespectMerchantOverrides() {
        val rules = CategoryRules(mapOf("蜜雪冰城（东门店）" to "饮料"), defaultKeywords)
        for ((name, category) in mapOf(
            "胖哥俩肉蟹煲（万达店）" to "食品", "胖哥俩" to "食品", "蜜雪冰城" to "食品",
            "蜜雪冰城·大学城店" to "食品", "Mixue" to "食品", "古茗" to "食品",
            "海底捞" to "食品", "塔斯汀中国汉堡" to "食品", "瑞幸咖啡" to "食品",
            "美宜佳" to "日常用品", "京东便利店" to "日常用品", "小米之家" to "购物",
            "曹操出行" to "交通", "京东健康" to "医疗", "迪卡侬" to "运动", "万达影城" to "娱乐",
            "蜜雪冰城（东门店）" to "饮料"
        )) {
            val row = Transaction(amount = 8.0, merchant = name, source = "wechat", timestamp = 1)
            assertEquals(name, category, rules.categoryFor(row, emptyMap()))
        }
        assertEquals(defaultKeywords.size, defaultKeywords.keys.distinctBy { it.lowercase() }.size)
    }

    @Test fun specificPaymentWinsOverMerchantAndKeyword() {
        val row = Transaction(amount = 12.0, merchant = "  零食很忙 ", source = "alipay", timestamp = 1)
        val rules = CategoryRules(mapOf("零食很忙" to "日常用品"), defaultKeywords)
        assertEquals("日常用品", rules.categoryFor(row, emptyMap()))
        assertEquals("食品", rules.categoryFor(row.copy(merchant = "零食很忙东门店"), emptyMap()))
        assertEquals("购物", rules.categoryFor(row.copy(categoryId = 2), mapOf(2L to "购物")))
        for (name in listOf("未知支出", "未知收入", "地铁出站（商户未知）", "未知", "支付宝", "")) assertFalse(canRememberMerchant(name))
    }

    @Test fun tableRoundTripPreservesSpecialNamesAndProtectsFormulas() {
        val rules = CategoryRules(mapOf("=商户,\"甲\"" to "日用,品", "0123" to "教育",
            "'小店" to "购物", "第一行\n第二行" to "食品"), defaultKeywords).entries()
        val out = ByteArrayOutputStream()
        CategoryRuleFile.write(out, rules)
        assertTrue(out.toString("UTF-8").contains("'=商户"))
        assertEquals(rules, CategoryRuleFile.read(out.toByteArray().inputStream()))
    }

    @Test fun rejectsConflictingOrMalformedTables() {
        for (text in listOf("交易时间,金额", "类型,匹配内容,分类\n商户,,食品",
            "类型,匹配内容,分类\n关键词,ktv,娱乐\n关键词,KTV,购物", "类型,匹配内容,分类\n关键词,,交通",
            "类型,匹配内容,分类\n商户,东门,未分类", "类型,匹配内容,分类\n商户,\"未闭合,购物")) {
            assertThrows(IllegalArgumentException::class.java) { CategoryRuleFile.read(text.byteInputStream()) }
        }
    }
}
