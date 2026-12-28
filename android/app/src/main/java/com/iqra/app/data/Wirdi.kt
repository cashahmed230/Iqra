package com.iqra.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.*

/**
 * «وردي اليومي» (أحمد): صلوات وأذكار وضحى وقيام ونوافل وشفع
 * ووتر يعلم صح، خاص بصاحبه بس على جهازه، بلا جواهر. مواقيت
 * الصلاة حساب محلي بطريقة مصر (فجر 19.5 وعشاء 17.5) من
 * مدينة يدوية أو موقع اختياري، من غير نت ومن غير إجبار موقع.
 * يتجدد بعد العشاء افتراضيًا بتحكم الأدمن.
 */
data class WirdiItem(
  val id: String,
  val title: String,
  val enabled: Boolean = true,
  val sortOrder: Int = 0,
) {
  fun normalized(index: Int = sortOrder) = copy(
    id = id.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_")
      .take(64).ifBlank { "wirdi_${index + 1}" },
    title = title.trim().take(120).ifBlank { "بند جديد" },
    sortOrder = index,
  )
  fun toJson() = normalized(sortOrder).let { d ->
    JSONObject().put("id", d.id).put("title", d.title)
      .put("enabled", d.enabled).put("sort_order", d.sortOrder)
  }
  companion object {
    fun fromJson(o: JSONObject, index: Int): WirdiItem? {
      val title = o.optString("title").ifBlank { o.optString("name") }
      if (title.isBlank()) return null
      return WirdiItem(
        id = o.optString("id").ifBlank { "wirdi_${index + 1}" },
        title = title,
        enabled = o.optBoolean("enabled", true),
        sortOrder = o.optInt("sort_order", index),
      ).normalized(index)
    }
  }
}

data class WirdiConfig(
  val enabled: Boolean = true,
  val notificationsEnabled: Boolean = true,
  val renewAfterIsha: Boolean = true,
  val items: List<WirdiItem> = DEFAULT_ITEMS,
) {
  fun normalized(): WirdiConfig {
    // ترحيل البنود القديمة: «النوافل والسنن» العامة بقت سنن
    // محددة بوقتها، والعصر مفيش له سنة.
    val migrated = if (items.any { it.id == "nawafil" } ||
      items.none { it.id == "sunnah_fajr" }) {
      val kept = items.filter { it.id != "nawafil" }
      val keptIds = kept.map { it.id }.toSet()
      val merged = kept + DEFAULT_ITEMS.filter { it.id !in keptIds }
      merged.sortedBy { d ->
        DEFAULT_ITEMS.indexOfFirst { it.id == d.id }
          .takeIf { it >= 0 } ?: (100 + d.sortOrder)
      }
    } else items
    val seen = mutableSetOf<String>()
    val clean = migrated.mapIndexedNotNull { i, d ->
      var n = d.normalized(i)
      if (n.id in seen) n = n.copy(id = "${n.id}_${i + 1}".take(64))
      seen += n.id
      n
    }.take(100)
    return copy(items = clean.ifEmpty { DEFAULT_ITEMS })
  }
  fun toJson() = normalized().let { cfg ->
    JSONObject()
      .put("wirdi_enabled", cfg.enabled)
      .put("wirdi_notifications_enabled", cfg.notificationsEnabled)
      .put("wirdi_renew_after_isha", cfg.renewAfterIsha)
      .put("wirdi_items", JSONArray().also { a ->
        cfg.items.forEach { a.put(it.toJson()) }
      })
  }
  companion object {
    val DEFAULT_ITEMS = listOf(
      "isha" to "صلاة العشاء",
      "sunnah_isha" to "ركعتين بعد العشاء",
      "qiyam" to "قيام الليل",
      "shaf_witr" to "الشفع والوتر",
      "sunnah_fajr" to "ركعتين قبل الفجر",
      "fajr" to "صلاة الفجر",
      "adhkar_sabah" to "أذكار الصباح",
      "duha" to "صلاة الضحى",
      "sunnah_dhuhr_before" to "أربع ركعات قبل الظهر",
      "dhuhr" to "صلاة الظهر",
      "sunnah_dhuhr_after" to "سنة بعد الظهر",
      "asr" to "صلاة العصر",
      "adhkar_masaa" to "أذكار المساء",
      "maghrib" to "صلاة المغرب",
      "sunnah_maghrib" to "ركعتين بعد المغرب",
    ).mapIndexed { i, (id, title) -> WirdiItem(id, title, true, i) }

    fun fromJson(o: JSONObject?): WirdiConfig? {
      if (o == null) return null
      val has = o.has("wirdi_enabled") || o.has("wirdi_items") ||
        o.has("wirdi_notifications_enabled") ||
        o.has("wirdi_renew_after_isha")
      if (!has) return null
      val arr = o.optJSONArray("wirdi_items")
      val items = if (arr == null) DEFAULT_ITEMS else
        List(arr.length()) { i ->
          arr.optJSONObject(i)?.let { WirdiItem.fromJson(it, i) }
        }.filterNotNull()
      return WirdiConfig(
        enabled = o.optBoolean("wirdi_enabled", true),
        notificationsEnabled =
          o.optBoolean("wirdi_notifications_enabled", true),
        renewAfterIsha = o.optBoolean("wirdi_renew_after_isha", true),
        items = items.ifEmpty { DEFAULT_ITEMS },
      ).normalized()
    }
  }
}

data class PrayerCity(val name: String, val lat: Double, val lng: Double)

object PrayerTimes {
  val CITIES = listOf(
    PrayerCity("القاهرة", 30.0444, 31.2357),
    PrayerCity("الجيزة", 30.0131, 31.2089),
    PrayerCity("الإسكندرية", 31.2001, 29.9187),
    PrayerCity("مطروح", 31.3543, 27.2373),
    PrayerCity("المنصورة", 31.0409, 31.3785),
    PrayerCity("طنطا", 30.7865, 31.0004),
    PrayerCity("الزقازيق", 30.5877, 31.5020),
    PrayerCity("بنها", 30.4668, 31.1848),
    PrayerCity("شبين الكوم", 30.5570, 31.0106),
    PrayerCity("دمنهور", 31.0341, 30.4682),
    PrayerCity("كفر الشيخ", 31.1107, 30.9388),
    PrayerCity("دمياط", 31.4175, 31.8144),
    PrayerCity("بورسعيد", 31.2653, 32.3019),
    PrayerCity("الإسماعيلية", 30.5965, 32.2715),
    PrayerCity("السويس", 29.9668, 32.5498),
    PrayerCity("العريش", 31.1325, 33.7984),
    PrayerCity("الفيوم", 29.3084, 30.8428),
    PrayerCity("بني سويف", 29.0661, 31.0994),
    PrayerCity("المنيا", 28.1099, 30.7503),
    PrayerCity("أسيوط", 27.1783, 31.1859),
    PrayerCity("سوهاج", 26.5570, 31.6948),
    PrayerCity("قنا", 26.1642, 32.7267),
    PrayerCity("الأقصر", 25.6872, 32.6396),
    PrayerCity("أسوان", 24.0889, 32.8998),
    PrayerCity("الغردقة", 27.2579, 33.8116),
    PrayerCity("شرم الشيخ", 27.9158, 34.3300),
  )

  data class Day(
    val fajr: Long, val sunrise: Long, val dhuhr: Long,
    val asr: Long, val maghrib: Long, val isha: Long,
  ) {
    fun list() = listOf(
      "الفجر" to fajr, "الشروق" to sunrise, "الظهر" to dhuhr,
      "العصر" to asr, "المغرب" to maghrib, "العشاء" to isha,
    )
  }

  private fun dtr(d: Double) = d * PI / 180.0
  private fun rtd(r: Double) = r * 180.0 / PI
  private fun fixAngle(a: Double): Double {
    var x = a % 360.0; if (x < 0) x += 360.0; return x
  }
  private fun fixHour(a: Double): Double {
    var x = a % 24.0; if (x < 0) x += 24.0; return x
  }

  /** حساب محلي بطريقة مصر، بتوقيت Africa/Cairo. */
  fun forDay(lat: Double, lng: Double, atMs: Long): Day {
    val tz = TimeZone.getTimeZone("Africa/Cairo")
    val cal = Calendar.getInstance(tz).apply { timeInMillis = atMs }
    val year = cal.get(Calendar.YEAR)
    val month = cal.get(Calendar.MONTH) + 1
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val tzHours = tz.getOffset(atMs) / 3_600_000.0
    // Julian day
    var y = year; var m = month
    if (m <= 2) { y -= 1; m += 12 }
    val a = floor(y / 100.0)
    val b = 2 - a + floor(a / 4.0)
    val jd = floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) +
      day + b - 1524.5
    val d = jd - 2451545.0
    val g = fixAngle(357.529 + 0.98560028 * d)
    val q = fixAngle(280.459 + 0.98564736 * d)
    val l = fixAngle(q + 1.915 * sin(dtr(g)) + 0.020 * sin(dtr(2 * g)))
    val e = 23.439 - 0.00000036 * d
    val ra = fixHour(rtd(atan2(cos(dtr(e)) * sin(dtr(l)), cos(dtr(l)))) / 15.0)
    val decl = rtd(asin(sin(dtr(e)) * sin(dtr(l))))
    val eqt = q / 15.0 - ra
    val noon = fixHour(12.0 + tzHours - lng / 15.0 - eqt)
    fun hourAngle(angle: Double): Double {
      val cosH = (sin(dtr(-angle)) - sin(dtr(decl)) * sin(dtr(lat))) /
        (cos(dtr(decl)) * cos(dtr(lat)))
      return rtd(acos(cosH.coerceIn(-1.0, 1.0))) / 15.0
    }
    fun asrHour(): Double {
      val angle = -rtd(atan(1.0 / (1.0 + tan(dtr(abs(lat - decl))))))
      return noon + hourAngle(angle)
    }
    fun toMs(hour: Double): Long {
      val c = Calendar.getInstance(tz).apply {
        set(year, month - 1, day, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
      }
      return c.timeInMillis + (hour * 3_600_000.0).roundToLong()
    }
    return Day(
      fajr = toMs(noon - hourAngle(19.5)),
      sunrise = toMs(noon - hourAngle(0.833)),
      dhuhr = toMs(noon),
      asr = toMs(asrHour()),
      maghrib = toMs(noon + hourAngle(0.833)),
      isha = toMs(noon + hourAngle(17.5)),
    )
  }

  /**
   * مفتاح فترة الورد: بعد العشاء يبدأ ورد اليوم اللي بعده،
   * وقبل العشاء ورد النهاردة. من غير تجديد بعد العشاء يبقى
   * بتاريخ النهاردة بتوقيت مصر.
   */
  fun periodKey(
    lat: Double, lng: Double, nowMs: Long, renewAfterIsha: Boolean,
  ): String {
    val tz = TimeZone.getTimeZone("Africa/Cairo")
    val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
    if (renewAfterIsha && nowMs >= forDay(lat, lng, nowMs).isha) {
      cal.add(Calendar.DAY_OF_MONTH, 1)
    }
    return "%04d-%02d-%02d".format(
      cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1,
      cal.get(Calendar.DAY_OF_MONTH),
    )
  }

  /** نافذة كل بند في ورد يومه: يتعلم في وقته بس ويقفل بعده. */
  fun window(id: String, lat: Double, lng: Double, periodKey: String): Pair<Long, Long>? {
    val tz = TimeZone.getTimeZone("Africa/Cairo")
    val parts = periodKey.split("-").mapNotNull { it.toIntOrNull() }
    if (parts.size != 3) return null
    val noon = Calendar.getInstance(tz).apply {
      set(parts[0], parts[1] - 1, parts[2], 12, 0, 0)
      set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val day = forDay(lat, lng, noon)
    val prev = forDay(lat, lng, noon - 86_400_000L)
    val next = forDay(lat, lng, noon + 86_400_000L)
    return when (id) {
      "isha", "sunnah_isha", "qiyam", "shaf_witr" -> prev.isha to day.fajr
      "sunnah_fajr", "adhkar_sabah" -> day.fajr to day.sunrise
      "fajr" -> day.fajr to day.dhuhr
      "duha" -> day.sunrise to day.dhuhr
      "sunnah_dhuhr_before", "dhuhr", "sunnah_dhuhr_after" -> day.dhuhr to day.asr
      "asr", "adhkar_masaa" -> day.asr to day.maghrib
      "maghrib", "sunnah_maghrib" -> day.maghrib to day.isha
      else -> null // بند مخصص من الأدمن: مفتوح طول الورد
    }
  }
}
