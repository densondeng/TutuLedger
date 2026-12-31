package com.friday.wimm.data.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

fun Double.toCents(): Long = BigDecimal.valueOf(this).movePointRight(2)
    .setScale(0, RoundingMode.HALF_UP)
    .longValueExact()

fun List<Transaction>.totalYuan(): Double = sumOf { it.amount.toCents() } / 100.0

fun Transaction.booked(today: LocalDate, zone: ZoneId): Boolean =
    amount.isFinite() && amount > 0 && amount.toCents() > 0 && type in setOf("expense", "income") &&
        Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate() <= today

fun calendarAverages(total: Double, start: LocalDate, end: LocalDate): Triple<Double, Double, Double> {
    val days = ChronoUnit.DAYS.between(start, end) + 1
    val months = ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)) + 1
    require(days > 0)
    return Triple(total / days, total / months, total / (end.year - start.year + 1))
}
