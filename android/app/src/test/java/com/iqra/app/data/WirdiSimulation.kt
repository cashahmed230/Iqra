package com.iqra.app.data

import java.util.Calendar
import java.util.TimeZone

/** محاكاة مواقيت وردي: ترتيب الصلوات وفترة التجديد بعد العشاء. */
object WirdiSimulation {
  @JvmStatic
  fun main(args: Array<String>) {
    val tz = TimeZone.getTimeZone("Africa/Cairo")
    val cal = Calendar.getInstance(tz).apply {
      set(2026, 11, 27, 12, 0, 0)
    }
    val cairo = PrayerTimes.forDay(30.0444, 31.2357, cal.timeInMillis)
    check(cairo.fajr < cairo.sunrise && cairo.sunrise < cairo.dhuhr &&
      cairo.dhuhr < cairo.asr && cairo.asr < cairo.maghrib &&
      cairo.maghrib < cairo.isha) { "ترتيب مواقيت القاهرة غلط" }
    val alex = PrayerTimes.forDay(31.2001, 29.9187, cal.timeInMillis)
    check(alex.fajr > cairo.fajr) { "فجر إسكندرية لازم بعد القاهرة" }
    val beforeIsha = PrayerTimes.periodKey(
      30.0444, 31.2357, cairo.isha - 60_000L, true)
    val afterIsha = PrayerTimes.periodKey(
      30.0444, 31.2357, cairo.isha + 60_000L, true)
    check(beforeIsha == "2026-12-27") { beforeIsha }
    check(afterIsha == "2026-12-28") { afterIsha }
    println("WirdiSimulation OK fajr=${cairo.fajr} isha=${cairo.isha}")
  }
}
