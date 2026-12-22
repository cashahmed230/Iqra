package com.iqra.app.data

import org.json.JSONObject
import java.text.DecimalFormat
import java.util.Locale

data class Me(
  val username: String = "",
  val gems: Long = 0,
  val totalGems: Long = 0,
  val banned: Boolean = false,
  val isAdmin: Boolean = false,
  val isModerator: Boolean = false,
  val permissions: List<String> = emptyList(),
  val surah: Int = 1,
  val ayah: Int = 1,
  val khatma: Int = 1,
  val theme: String? = null,
  val shape: String? = null,
  val reciter: String? = null,
  val mushafDark: Boolean? = null,
  val avatarUrl: String? = null,
  val serverLevel: Long? = null,
  val levelBonus: Long = 0,
  val withdrawMaxGems: Long? = null,
  val withdrawPending: Boolean = false,
) {
  // الليفل من الخادم (طبيعي + تعديل أدمن يدوي) ولو غاب نحسبه محليًا
  val canAdmin: Boolean get() = isAdmin || isModerator
  fun hasPerm(p: String) = isAdmin || p in permissions
  val level: Long get() = serverLevel ?: maxOf(0, totalGems / 10_000 + levelBonus)
  val levelProgress: Long get() = totalGems % 10_000
}

fun parseMe(root: JSONObject): Me {
  val o = root.optJSONObject("user") ?: root.optJSONObject("me") ?: root
  val pos = o.optJSONObject("position") ?: JSONObject()
  val settings = o.optJSONObject("settings") ?: JSONObject()
  val gems = o.longOf("gems", "balance_gems", "balance")
  val total = o.longOf("total_gems", "totalGems", "lifetime_gems", default = gems)
  return Me(
    username = o.strOf("username", "name"),
    gems = gems,
    totalGems = maxOf(total, gems),
    banned = o.boolOf("banned", "is_banned"),
    isAdmin = o.boolOf("is_admin", "isAdmin", "admin"),
    isModerator = o.boolOf("is_moderator"),
    permissions = o.optJSONArray("permissions")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList(),
    surah = pos.intOf("surah", default = o.intOf("surah", "current_surah", default = 1)).coerceIn(1, 114),
    ayah = pos.intOf("ayah", default = o.intOf("ayah", "current_ayah", default = 1))
      .coerceIn(1, AYAH_COUNTS[(pos.intOf("surah", default = o.intOf("surah", "current_surah", default = 1)).coerceIn(1, 114)) - 1]),
    khatma = pos.intOf("khatma", default = o.intOf("khatma", "khatmas", default = 1)).coerceAtLeast(1),
    theme = settings.strOf("theme").ifBlank { null },
    shape = settings.strOf("shape", "page_shape", "style").ifBlank { null },
    reciter = settings.strOf("reciter").ifBlank { null },
    mushafDark = if (settings.has("mushaf_dark")) settings.optBoolean("mushaf_dark", false) else null,
    avatarUrl = o.strOf("avatar_url", "avatarUrl").ifBlank { null },
    serverLevel = if (o.has("level") && !o.isNull("level")) o.optLong("level") else null,
    levelBonus = o.longOf("level_bonus"),
    withdrawMaxGems = if (o.has("withdraw_max_gems") && !o.isNull("withdraw_max_gems"))
      o.optLong("withdraw_max_gems") else null,
    withdrawPending = o.boolOf("withdraw_pending"),
  )
}

private val numberFormat = DecimalFormat("#,###", java.text.DecimalFormatSymbols(Locale.US))

/** 1,000 بصيغة واضحة */
fun fmt(n: Long): String = numberFormat.format(n)
fun fmt(n: Int): String = numberFormat.format(n.toLong())

/** الجواهر بالجنيه والقرش حسب سعر الخادم (gemsPerEgp من /api/config) */
fun egpText(gems: Long, gemsPerEgp: Long = 5_000): String {
  val piasters = if (gemsPerEgp > 0) gems * 100 / gemsPerEgp else 0L
  val pounds = piasters / 100
  val rest = piasters % 100
  return when {
    pounds > 0 && rest > 0 -> "${fmt(pounds)} جنيه و${fmt(rest)} قرش"
    pounds > 0 -> "${fmt(pounds)} جنيه"
    else -> "${fmt(rest)} قرش"
  }
}

fun egpShort(gems: Long, gemsPerEgp: Long = 5_000): String {
  val value = if (gemsPerEgp > 0) gems.toDouble() / gemsPerEgp else 0.0
  return if (value == value.toLong().toDouble()) "${fmt(value.toLong())} ج"
  else String.format(Locale.US, "%.2f ج", value)
}


/** تحليل وقت الخادم بكل صوره: بمنطقة زمنية، أو بلا منطقة (Mongo بيرجع
 *  naive UTC فـisoformat بلا Z، وده كان بيخلي «منذ كذا» فاضية خالص)،
 *  أو epoch بالثواني/الملي ثانية. */
fun parseServerMillis(raw: String): Long {
  val iso = raw.trim()
  if (iso.isBlank() || iso == "null") return 0L
  iso.toLongOrNull()?.let { return if (it < 100_000_000_000L) it * 1000 else it }
  runCatching { return java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli() }
  runCatching { return java.time.Instant.parse(iso).toEpochMilli() }
  runCatching {
    return java.time.LocalDateTime.parse(iso.replace(' ', 'T'))
      .toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
  }
  return 0L
}

/** وقت نسبي بالتوقيت الصح: منذ دقيقة/ساعة/يوم/شهر بدل التاريخ */
fun relativeTime(iso: String): String {
  if (iso.isBlank()) return ""
  val millis = parseServerMillis(iso)
  if (millis <= 0L) return "" // مفيش تاريخ مكتوب خالص (أحمد 1.0.22)
  val seconds = ((System.currentTimeMillis() - millis) / 1000)
    .coerceAtLeast(0)
  fun unit(n: Long, one: String, two: String, few: String, many: String): String =
    when {
      n <= 1L -> "منذ $one"
      n == 2L -> "منذ $two"
      n in 3..10 -> "منذ ${fmt(n)} $few"
      else -> "منذ ${fmt(n)} $many"
    }
  return when {
    seconds < 60 -> unit(seconds, "ثانية", "ثانيتين", "ثواني", "ثانية")
    seconds < 90 -> "منذ دقيقة"
    seconds < 3600 -> unit(seconds / 60, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
    seconds < 5400 -> "منذ ساعة"
    seconds < 86400 -> unit(seconds / 3600, "ساعة", "ساعتين", "ساعات", "ساعة")
    seconds < 172800 -> "منذ يوم"
    seconds < 604800 -> unit(seconds / 86400, "يوم", "يومين", "أيام", "يوم")
    seconds < 1209600 -> "منذ أسبوع"
    seconds < 2592000 -> unit(seconds / 604800, "أسبوع", "أسبوعين", "أسابيع", "أسبوع")
    seconds < 5184000 -> "منذ شهر"
    seconds < 31536000 -> unit(seconds / 2592000, "شهر", "شهرين", "شهور", "شهر")
    else -> unit(seconds / 31536000, "سنة", "سنتين", "سنين", "سنة")
  }
}

/** المتبقي على انتهاء/حذف إذاعة: متبقي كذا، أو دائمة، أو انتهت */
fun remainingTime(iso: String): String {
  if (iso.isBlank() || iso == "null") return "دائمة"
  val millis = parseServerMillis(iso)
  if (millis <= 0L) return "دائمة"
  val seconds = (millis - System.currentTimeMillis()) / 1000
  if (seconds <= 0) return "انتهت وهتتحذف"
  fun unit(n: Long, one: String, two: String, few: String, many: String): String =
    when {
      n <= 1L -> "متبقي $one"
      n == 2L -> "متبقي $two"
      n in 3..10 -> "متبقي ${fmt(n)} $few"
      else -> "متبقي ${fmt(n)} $many"
    }
  return when {
    seconds < 60 -> unit(seconds, "ثانية", "ثانيتين", "ثواني", "ثانية")
    seconds < 90 -> "متبقي دقيقة"
    seconds < 3600 -> unit(seconds / 60, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
    seconds < 5400 -> "متبقي ساعة"
    seconds < 86400 -> unit(seconds / 3600, "ساعة", "ساعتين", "ساعات", "ساعة")
    seconds < 172800 -> "متبقي يوم"
    seconds < 604800 -> unit(seconds / 86400, "يوم", "يومين", "أيام", "يوم")
    seconds < 1209600 -> "متبقي أسبوع"
    seconds < 2592000 -> unit(seconds / 604800, "أسبوع", "أسبوعين", "أسابيع", "أسبوع")
    seconds < 5184000 -> "متبقي شهر"
    else -> unit(seconds / 2592000, "شهر", "شهرين", "شهور", "شهر")
  }
}
