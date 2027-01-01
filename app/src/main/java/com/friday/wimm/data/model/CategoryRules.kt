package com.friday.wimm.data.model

internal enum class RuleKind(val label: String) { KEYWORD("关键词"), MERCHANT("商户") }

internal data class CategoryRule(val kind: RuleKind, val term: String, val category: String) {
    val key get() = kind to if (kind == RuleKind.KEYWORD) term.lowercase() else term

    fun validate() {
        require(term.isNotBlank()) { "请填写${kind.label}" }
        require(category.isNotBlank() && category !in setOf("未分类", "跟随商户", "跟随商户分类")) {
            "请填写有效的分类名称"
        }
    }
}

private val placeholders = setOf("未知", "未知收入", "未知支出", "未知商户", "地铁出站（商户未知）", "未知对方", "微信支付", "支付宝", "未填写")
internal fun canRememberMerchant(name: String) = name.isNotBlank() && name.trim() !in placeholders

// 商户按完整名称匹配。多个关键词命中时优先最长词，同长度按出现顺序。
internal class CategoryRules(
    val merchants: Map<String, String> = emptyMap(),
    val keywords: Map<String, String> = emptyMap()
) {
    private val byInitial = keywords.entries.groupBy { it.key.first().lowercaseChar() }

    fun keywordCategory(name: String): String? {
        var best: Map.Entry<String, String>? = null
        for (index in name.indices) {
            val candidates = byInitial[name[index].lowercaseChar()] ?: continue
            for (rule in candidates) {
                if (rule.key.length > (best?.key?.length ?: 0) && name.startsWith(rule.key, index, ignoreCase = true)) {
                    best = rule
                }
            }
        }
        return best?.value
    }

    fun categoryFor(row: Transaction, categories: Map<Long, String>) =
        categories[row.categoryId] ?: merchants[row.merchant.trim()] ?: row.suggestedCategory
            ?: keywordCategory(row.merchant.trim()) ?: "未分类"

    fun categoryFor(merchant: String, categoryId: Long?, categories: Map<Long, String>): String {
        val name = merchant.trim()
        return categories[categoryId] ?: merchants[name] ?: keywordCategory(name) ?: "未分类"
    }

    fun entries(): List<CategoryRule> = keywords.map { CategoryRule(RuleKind.KEYWORD, it.key, it.value) } +
        merchants.map { CategoryRule(RuleKind.MERCHANT, it.key, it.value) }
}

private val originalKeywords = mapOf(
    "食品" to "零食 食品 茶 奶茶 茶饮 茶叶 咖啡 瑞幸 星巴克 饮品 餐饮 餐厅 快餐 饭店 饭馆 食堂 早餐 小吃 夜宵 火锅 烧烤 牛肉面 面馆 米粉 麻辣烫 水果 生鲜 菜市场 蔬菜 烘焙 面包 蛋糕 甜品 美团外卖 饿了么 肯德基 麦当劳",
    "交通" to "地铁 公交 出租车 打车 滴滴出行 网约车 高德打车 骑行 单车 停车 停车场 停车费 路桥 高速公路 加油站 中石化 中石油 充电桩 铁路 12306",
    "房租" to "房租 租金 租房 房屋租赁 自如租房",
    "日常用品" to "超市 便利店 百货店 日用 杂货 洗护 家居 纸巾 茶具 茶几",
    "物业" to "物业 物管费 小区管理费",
    "水电燃气" to "水费 电费 燃气 供电 电网 自来水 供暖 暖气费",
    "通讯" to "话费 宽带 中国移动 中国联通 中国电信 流量包",
    "购物" to "商场 商城 购物中心 百货 淘宝 天猫 京东 拼多多 唯品会",
    "医疗" to "医院 药房 药店 大药房 医疗 诊所 口腔 体检",
    "教育" to "书店 书城 教育 培训 学费 课程",
    "娱乐" to "电影 影院 KTV 游戏 网吧 剧本杀 游乐园",
    "旅行" to "酒店 宾馆 民宿 机票 航空 携程 景区 旅行社",
    "服饰" to "服饰 服装 女装 男装 童装 鞋店 优衣库",
    "运动" to "健身 瑜伽 游泳 羽毛球 篮球馆 体育馆",
    "人情往来" to "红包 礼金 随礼"
).flatMap { (category, words) -> words.split(' ').map { it to category } }.toMap()

// 单独保留这批新增词，旧账本升级时只补充新品牌，避免恢复已被删除的旧关键词。
internal val chainKeywords: Map<String, String> = buildMap {
    fun brands(category: String, names: String) {
        for (name in names.split(' ')) put(name, category)
    }

    // 正餐、火锅、烤肉
    brands("食品", "胖哥俩 海底捞 呷哺呷哺 湊湊 凑凑火锅 巴奴 小龙坎 蜀大侠 大龙燚 珮姐老火锅 重庆刘一手 谭鸭血 袁老四 朱光玉 佩姐火锅 楠火锅 德庄火锅 小肥羊 东来顺 捞王 怂火锅 季季红 七欣天")
    brands("食品", "海伦司 小龙翻大江 鱼你在一起 鱼酷 姚姚酸菜鱼 蜀王火锅 小肥牛火锅 刘一锅 蛙来哒 蛙小侠 炉鱼 探炉烤鱼 胡大饭馆")
    brands("食品", "西贝莜面村 外婆家 绿茶餐厅 新白鹿 太二酸菜鱼 九毛九 探鱼 烤匠 江边城外 半天妖 费大厨 小菜园 农耕记 湘辣辣 小厨娘 新荣记 陶然居 西贝餐饮 炊烟小炒 黄记煌 陶陶居 广州酒家 点都德 南京大牌档 全聚德 眉州东坡")
    brands("食品", "老乡鸡 老娘舅 乡村基 大米先生 真功夫 永和大王 永和豆浆 和合谷 南城香 小女当家 超意兴 杨铭宇黄焖鸡 吉野家 萨莉亚 西堤牛排 豪客来 汉拿山 木屋烧烤 丰茂烤串 很久以前羊肉串")
    // 粉面、包点、小吃与快餐
    brands("食品", "杨国福麻辣烫 张亮麻辣烫 觅姐麻辣烫 麻辣王子 冒大仙 麻六记 阿香米线 蒙自源 无名缘 正新鸡排 绝味鸭脖 周黑鸭 煌上煌 紫燕百味鸡 廖记棒棒鸡 久久丫")
    brands("食品", "和府捞面 遇见小面 马记永 陈香贵牛肉面 张拉拉兰州 五爷拌面 李先生牛肉面 味千拉面 老碗会 袁记云饺 熊大爷 喜家德 吉祥馄饨 巴比馒头 庆丰包子铺 蔡林记 五芳斋 知味观")
    brands("食品", "塔斯汀 华莱士 德克士 汉堡王 必胜客 达美乐 尊宝比萨 棒约翰 赛百味 金拱门 麦乐送 摩斯汉堡 汉堡小子 贝克汉堡 KFC McDonald's McDonalds PizzaHut Subway")
    // 茶饮、咖啡、甜品
    brands("食品", "蜜雪冰城 蜜雪集团 MIXUE 喜茶 HEYTEA 奈雪の茶 奈雪的茶 霸王茶姬 CHAGEE 茶百道 古茗 沪上阿姨 书亦烧仙草 益禾堂 一点点奶茶 1点点 CoCo都可 茶颜悦色 快乐柠檬 阿水大杯茶 茶话弄")
    brands("食品", "茶救星球 甜啦啦 茶理宜世 眷茶 茉莉奶白 茉酸奶 鲜芋仙 悸动烧仙草 柠季 林里手打柠檬茶 阿嬷手作 爷爷不泡茶 7分甜 七分甜 新时沏")
    brands("食品", "库迪 幸运咖 挪瓦咖啡 太平洋咖啡 皮爷咖啡 麦咖啡 蓝瓶咖啡 代数学家咖啡 Manner Luckin Cotti Starbucks TimHortons Tims天好 NOWWA MStand SeesawCoffee")
    brands("食品", "DQ冰淇淋 哈根达斯 满记甜品 许留山 好利来 鲍师傅 泸溪河 幸福西饼 味多美 元祖蛋糕 85度C 85°C 巴黎贝甜 面包新语 稻香村 廿一客 21cake 仟吉 罗莎蛋糕 安德鲁森 虎头局")
    brands("食品", "沪咖 柠檬向右 挞柠 柠檬共和国 柠檬工坊 熊姬 椿风 LINLEE 一只酸奶牛")
    // 零食、水果和买菜
    brands("食品", "零食很忙 赵一鸣零食 鸣鸣很忙 零食有鸣 来伊份 良品铺子 三只松鼠 百草味 盐津铺子 盼盼食品 薛记炒货 零食优选 悠百佳 好想你枣 百果园 鲜丰水果 果多美 洪九果品 切果NOW")
    brands("食品", "钱大妈 盒马 叮咚买菜 小象超市 美团买菜 每日优鲜 朴朴超市 美团优选 多多买菜 兴盛优选 十荟团")
    // 超市、便利店、个护和家居
    brands("日常用品", "沃尔玛 山姆会员店 山姆会员商店 Costco 开市客 麦德龙 永辉超市 永辉生活 大润发 华润万家 华润苏果 家乐福 胖东来 物美超市 人人乐 步步高超市 联华超市 世纪联华 好又多 家家悦 北京华联 盒马X会员店")
    brands("日常用品", "全家便利 FamilyMart 罗森 Lawson 7-Eleven 7Eleven 7-11便利 711便利 便利蜂 美宜佳 天福便利 红旗连锁 易捷便利 昆仑好客 可的便利 十足便利 好德便利 唐久便利 金虎便利 芙蓉兴盛 京东便利店")
    brands("日常用品", "屈臣氏 万宁超市 名创优品 MINISO 无印良品 MUJI 宜家家居 IKEA 京东京造 伶俐饰品 调色师 话梅美妆 三福百货 京东七鲜")
    brands("购物", "苏宁易购 国美电器 小米之家 华为体验店 华为授权体验店 迪信通 苹果零售店 AppleStore 京东五星电器 京东之家 唯品仓 得物平台 泡泡玛特 POPMART 乐高授权店")
    brands("服饰", "海澜之家 森马服饰 美特斯邦威 太平鸟服饰 波司登 雅戈尔服饰 七匹狼 巴拉巴拉 江南布衣 以纯服饰 拉夏贝尔 URBANREVIVO UNIQLO ZARA H&M GAP服饰 安踏体育 李宁体育 特步 乔丹体育 鸿星尔克 彪马 阿迪达斯 耐克 斯凯奇 斐乐 新百伦 adidas NIKE Skechers NewBalance")
    brands("交通", "曹操出行 T3出行 享道出行 如祺出行 首汽约车 阳光出行 哈啰出行 嘀嗒出行 高德用车 萝卜快跑 美团骑行 哈啰单车 青桔单车 神州租车 一嗨租车 滴滴加油 团油 中国石化 中国石油 中海油 特来电 星星充电 小桔充电 途虎养车 捷停车 停简单 ETCP")
    brands("医疗", "大参林 益丰大药房 老百姓大药房 一心堂 国大药房 海王星辰 健之佳 同仁堂 漱玉平民 九州通大药房 高济健康 美团买药 叮当快药 阿里健康 京东健康 京东大药房 爱尔眼科 美年大健康 瑞尔齿科 拜博口腔")
    brands("旅行", "华住会 汉庭 如家快捷 锦江之星 锦江酒店 尚客优 维也纳酒店 亚朵 全季酒店 桔子酒店 格林豪泰 速8酒店 7天酒店 七天酒店 希尔顿 万豪酒店 洲际酒店 香格里拉酒店 飞猪旅行 去哪儿网 同程旅行 艺龙旅行 马蜂窝旅行")
    brands("娱乐", "万达影城 中影国际影城 大地影院 横店影视 CGV影城 博纳影城 金逸影城 猫眼电影 淘票票 迪士尼乐园 环球影城 欢乐谷 方特欢乐世界 长隆旅游 唱吧麦颂 纯K量贩 爱奇艺 腾讯视频 优酷视频 芒果TV 哔哩哔哩 网易云音乐 QQ音乐 酷狗音乐 大麦网")
    brands("教育", "新华书店 西西弗书店 中信书店 樊登读书 帆书会员 得到课程 学而思 新东方教育 猿辅导 作业帮 有道精品课 粉笔教育 中公教育 华图教育 斑马AI课")
    brands("运动", "迪卡侬 乐刻运动 超级猩猩 威尔仕健身 一兆韦德 中田健身 快快智能健身 KEEP会员")
    brands("房租", "自如寓 自如生活 泊寓 冠寓 魔方公寓 链家租房 贝壳租房")
    brands("物业", "万科物业 万物云 碧桂园服务 保利物业 绿城服务 金地物业 龙湖智创生活 招商积余")
    brands("水电燃气", "国家电网 南方电网 新奥燃气 华润燃气 港华燃气 中国燃气 深圳水务 北控水务")
    brands("通讯", "中国广电 广电网络 移动营业厅 联通营业厅 电信营业厅 中国铁通")
}

internal val defaultKeywords = originalKeywords + chainKeywords
