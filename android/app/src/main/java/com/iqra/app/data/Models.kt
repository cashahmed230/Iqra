package com.iqra.app.data

import org.json.JSONObject
import java.text.DecimalFormat
import java.util.Locale

data class Me(
  val username: String = "",
  val email: String = "",
  val userId: Long = 0,
  val displayName: String = "",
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
  val mushafZoom: Int? = null,
  val font: String? = null,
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
    username = o.strOf("username"),
    email = o.strOf("email").ifBlank { o.strOf("username").takeIf { it.contains("@") } ?: "" },
    userId = o.longOf("user_id"),
    displayName = o.strOf("display_name", "name").ifBlank { o.strOf("username").substringBefore("@") },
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
    mushafZoom = if (settings.has("mushaf_zoom")) settings.optInt("mushaf_zoom", 100).coerceIn(100, 250) else null,
    font = settings.strOf("font").ifBlank { null },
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
  // أندرويد 7/8 ما عندوش java.time من غير desugaring، فالتحليل
  // الأساسي SimpleDateFormat المتاح على كل النسخ المدعومة
  val normalized = iso.replace(' ', 'T')
  val patterns = listOf(
    "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
    "yyyy-MM-dd'T'HH:mm:ss.SSS",
    "yyyy-MM-dd'T'HH:mm:ss",
  )
  for (pattern in patterns) {
    val parsed = runCatching {
      java.text.SimpleDateFormat(pattern, Locale.US).apply {
        isLenient = false
        if (!pattern.contains("XXX")) {
          timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
      }.parse(normalized)?.time
    }.getOrNull()
    if (parsed != null && parsed > 0L) return parsed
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

/** ساعة دقيقة ثانية بتوقيت القاهرة للوج والتحليل (أحمد 1.0.49) */
fun exactClock(iso: String): String {
  val millis = parseServerMillis(iso)
  if (millis <= 0L) return ""
  val cal = java.util.Calendar.getInstance(
    java.util.TimeZone.getTimeZone("Africa/Cairo"),
  ).apply { timeInMillis = millis }
  val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
  val minute = cal.get(java.util.Calendar.MINUTE)
  val second = cal.get(java.util.Calendar.SECOND)
  val h12 = if (hour % 12 == 0) 12 else hour % 12
  val period = when {
    hour == 0 -> "بالليل"; hour < 12 -> "صباحًا"
    hour == 12 -> "الضهر"; else -> "مساءً"
  }
  return "%d:%02d:%02d %s".format(h12, minute, second, period)
}

/** مدة مفهومة: يوم وكام ساعة وكام دقيقة وكام ثانية، مش 1400 دقيقة */
fun humanDuration(totalSeconds: Long): String {
  var rest = totalSeconds.coerceAtLeast(0)
  val days = rest / 86400; rest %= 86400
  val hours = rest / 3600; rest %= 3600
  val minutes = rest / 60; val seconds = rest % 60
  fun unit(n: Long, one: String, two: String, few: String, many: String) =
    when {
      n == 1L -> one; n == 2L -> two
      n in 3..10 -> "${fmt(n)} $few"; else -> "${fmt(n)} $many"
    }
  val parts = mutableListOf<String>()
  if (days > 0) parts += unit(days, "يوم", "يومين", "أيام", "يوم")
  if (hours > 0) parts += unit(hours, "ساعة", "ساعتين", "ساعات", "ساعة")
  if (minutes > 0) parts += unit(minutes, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
  if (seconds > 0 || parts.isEmpty())
    parts += unit(seconds, "ثانية", "ثانيتين", "ثواني", "ثانية")
  return parts.joinToString(" و")
}
