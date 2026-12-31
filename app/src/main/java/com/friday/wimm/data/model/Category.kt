package com.friday.wimm.data.model

data class Category(
    val id: Long = 0,
    val name: String,
    val color: String
)

val defaultCategories = listOf(
    "食品" to "#E28A45", "交通" to "#4683D3", "房租" to "#8E74C4", "日常用品" to "#258F86",
    "物业" to "#477A94", "水电燃气" to "#4099C2", "通讯" to "#6477BD", "购物" to "#D56D87",
    "医疗" to "#CA6664", "教育" to "#BA8E38", "娱乐" to "#9E73BC", "旅行" to "#428D74",
    "服饰" to "#C67869", "运动" to "#739C47", "人情往来" to "#AC758F", "其他" to "#778395"
).map { (name, color) -> Category(name = name, color = color) }
