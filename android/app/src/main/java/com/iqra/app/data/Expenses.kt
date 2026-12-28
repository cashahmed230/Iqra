package com.iqra.app.data

import java.util.Calendar
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * مصاريف الأدمن اليدوية فقط (مثل إعلان ممول). سحوبات الناس
 * وتبرعات البرنامج ليست سجلات هنا ولا تُعدّل أو تُحذف؛ تدخل
 * الإحصائيات والإجمالي فقط من بيانات الخادم.
 */
data class ManualExpense(
  val id: String,
  val amountPiasters: Long,
  val reason: String = "",
  val createdAtMillis: Long,
  val updatedAtMillis: Long = createdAtMillis,
) {
  fun toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("amount_piasters", amountPiasters)
    .put("reason", reason)
    .put("created_at_millis", createdAtMillis)
    .put("updated_at_millis", updatedAtMillis)

  companion object {
    fun fromJson(o: JSONObject): ManualExpense? {
      val id = o.optString("id").trim()
      val amount = o.optLong("amount_piasters", 0L)
      val created = o.optLong("created_at_millis", 0L)
      if (id.isBlank() || amount <= 0L || created <= 0L) return null
      return ManualExpense(
        id = id,
        amountPiasters = amount,
        reason = o.optString("reason").trim().take(300),
        createdAtMillis = created,
        updatedAtMillis = o.optLong("updated_at_millis", created)
          .coerceAtLeast(created),
      )
    }
  }
}

fun manualExpensesToJson(items: List<ManualExpense>): String {
  val a = JSONArray()
  items.forEach { a.put(it.toJson()) }
  return a.toString()
}

fun manualExpensesFromJson(raw: String?): List<ManualExpense> {
  if (raw.isNullOrBlank()) return emptyList()
  val a = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
  return (0 until a.length()).mapNotNull { i ->
    a.optJSONObject(i)?.let(ManualExpense::fromJson)
  }.distinctBy { it.id }.sortedByDescending { it.createdAtMillis }
}

/** مبلغ جنيه مكتوب حر: 500 أو 12.5 أو ١٢٫٥٠. يرجع قروش. */
fun parseEgpToPiasters(raw: String): Long? {
  val normalized = raw.trim()
    .map { ch ->
      when (ch) {
        in '٠'..'٩' -> ('0'.code + (ch.code - '٠'.code)).toChar()
        in '۰'..'۹' -> ('0'.code + (ch.code - '۰'.code)).toChar()
        '٫', ',' -> '.'
        else -> ch
      }
    }.joinToString("")
    .replace(" ", "")
  if (!normalized.matches(Regex("""\d+(\.\d{1,2})?"""))) return null
  val parts = normalized.split('.')
  val pounds = parts[0].toLongOrNull() ?: return null
  if (pounds > 10_000_000_000L) return null
  val piasters = if (parts.size == 2) parts[1].padEnd(2, '0').toLong() else 0L
  val total = pounds * 100L + piasters
  return total.takeIf { it > 0L }
}

fun piastersText(piasters: Long): String {
  val sign = if (piasters < 0) "-" else ""
  val abs = kotlin.math.abs(piasters)
  val pounds = abs / 100L
  val rest = abs % 100L
  return sign + when {
    pounds > 0L && rest > 0L -> "${fmt(pounds)} جنيه و${fmt(rest)} قرش"
    pounds > 0L -> "${fmt(pounds)} جنيه"
    else -> "${fmt(rest)} قرش"
  }
}

fun gemsToPiasters(gems: Long, gemsPerEgp: Long): Long =
  if (gemsPerEgp <= 0L) 0L else gems * 100L / gemsPerEgp

data class ExpensePeriodTotals(
  val manualPiasters: Long,
  val withdrawalsPiasters: Long?,
  val programDonationsPiasters: Long?,
) {
  val complete: Boolean =
    withdrawalsPiasters != null && programDonationsPiasters != null
  val netPiasters: Long =
    manualPiasters + (withdrawalsPiasters ?: 0L) -
      (programDonationsPiasters ?: 0L)
}

fun egyptDayStartMillis(nowMillis: Long): Long {
  val cal = Calendar.getInstance(TimeZone.getTimeZone("Africa/Cairo"))
  cal.timeInMillis = nowMillis
  cal.set(Calendar.HOUR_OF_DAY, 0)
  cal.set(Calendar.MINUTE, 0)
  cal.set(Calendar.SECOND, 0)
  cal.set(Calendar.MILLISECOND, 0)
  return cal.timeInMillis
}

fun egyptMonthStartMillis(nowMillis: Long): Long {
  val cal = Calendar.getInstance(TimeZone.getTimeZone("Africa/Cairo"))
  cal.timeInMillis = nowMillis
  cal.set(Calendar.DAY_OF_MONTH, 1)
  cal.set(Calendar.HOUR_OF_DAY, 0)
  cal.set(Calendar.MINUTE, 0)
  cal.set(Calendar.SECOND, 0)
  cal.set(Calendar.MILLISECOND, 0)
  return cal.timeInMillis
}

fun manualExpensesSince(
  items: List<ManualExpense>,
  sinceMillis: Long,
  nowMillis: Long,
): Long = items.filter {
  it.createdAtMillis in sinceMillis..nowMillis
}.sumOf { it.amountPiasters }
