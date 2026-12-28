package com.iqra.app.data

fun main() {
  var checks = 0
  fun check(value: Boolean, label: String) {
    checks++
    require(value) { label }
  }
  check(parseEgpToPiasters("500") == 50_000L, "whole")
  check(parseEgpToPiasters("12.5") == 1_250L, "decimal")
  check(parseEgpToPiasters("١٢٫٥٠") == 1_250L, "arabic")
  check(parseEgpToPiasters("0") == null, "zero")
  check(parseEgpToPiasters("-5") == null, "negative")
  check(parseEgpToPiasters("1.234") == null, "fraction")
  check(piastersText(50_000) == "500 جنيه", "format")
  check(piastersText(-250) == "-2 جنيه و50 قرش", "negative format")
  check(gemsToPiasters(25_000, 5_000) == 500L, "gems egp")
  val now = 1_767_225_600_000L // 2026-01-01 00:00 UTC = 02:00 Cairo
  val day = egyptDayStartMillis(now)
  val month = egyptMonthStartMillis(now)
  check(day == month, "new year cairo day month")
  val items = listOf(
    ManualExpense("a", 10_000, "إعلان ممول", now),
    ManualExpense("b", 5_000, "", day - 1),
  )
  check(manualExpensesSince(items, day, now) == 10_000L, "today manual")
  val totals = ExpensePeriodTotals(10_000, 500, 200)
  check(totals.netPiasters == 10_300L && totals.complete, "net")
  val partial = ExpensePeriodTotals(10_000, 500, null)
  check(!partial.complete, "partial")
  val round = manualExpensesFromJson(manualExpensesToJson(items))
  check(round.size == 2 && round[0].id == "a", "json")
  println("ExpensesSimulation: $checks checks passed")
}
