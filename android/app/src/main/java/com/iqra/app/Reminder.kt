package com.iqra.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.iqra.app.data.Quran
import com.iqra.app.data.Store
import com.iqra.app.data.fmt

/**
 * تذكير الورد (أحمد 1.0.22):
 * - تذكير اختياري من الإعدادات، مفعّل افتراضيًا كل ساعة، والمستخدم
 *   يختار المدة أو يعطله براحته. تعطيله للتذكير بس، وباقي إشعارات
 *   الرسائل والسحب شغالة كما هي.
 * - تذكير ثابت كل 24 ساعة من وقت التسجيل، ما يتشالش ولا يتعطل.
 * العنوان «كمل قراءتك» والوصف واقف فين: سورة كذا آية كذا.
 * حدود صريحة: منبهات غير دقيقة توفيرًا للبطارية وبلا إذن منبه دقيق،
 * فممكن تتأخر دقائق؛ ولو المستخدم وقّف التطبيق إجباريًا من إعدادات
 * النظام أو منع الإشعارات، مفيش تذكير يوصل لحد ما يفتحه تاني.
 */
object Reminder {
  const val ACTION_USER = "com.iqra.app.REMINDER_USER"
  const val ACTION_FIXED = "com.iqra.app.REMINDER_FIXED"
  const val ACTION_SCHEDULED = "com.iqra.app.REMINDER_SCHEDULED"
  const val ACTION_INBOX = "com.iqra.app.INBOX_CHECK"
  const val ACTION_BOOT_PHRASE = "com.iqra.app.BOOT_PHRASE_NOTIFICATION"
  const val ACTION_PRAYER = "com.iqra.app.PRAYER_NOTIFICATION"
  private const val REQ_USER = 7101
  private const val REQ_FIXED = 7102
  private const val REQ_SCHEDULED = 7103
  private const val REQ_INBOX = 7150
  private const val REQ_BOOT_PHRASE = 7160
  private const val REQ_PRAYER = 7170
  private const val NOTIFICATION_PRAYER = 7270
  private const val NOTIFICATION_BOOT_PHRASE = 7260
  private const val DAY_MS = 24L * 60 * 60 * 1000

  val defaultBootPhrases = listOf(
    "تدبّر القرآن… ما تقراش وخلاص",
    "نيتك تقرأ لربنا، والمكافأة دعم وتحفيز ليك على الاستمرار",
    "كل حرف بتقراه بصدق له أجر، فخلي قلبك حاضر مع كل آية",
    "القرآن نور وهداية، اقرأ على مهلك وافهم المعنى",
    "آية واحدة بتدبر ممكن تغيّر يومك كله",
    "خلي نيتك رضا ربنا، وكل حاجة تانية تيجي بعده",
    "اقرأ وكأن الآيات بتكلمك أنت، لأنها فعلًا رسالة ليك",
    "الاستمرار القليل بصدق أحسن من الكتير من غير حضور قلب",
    "ربنا بيحب اللي يداوم على كتابه ولو بآيات قليلة كل يوم",
    "قبل ما تبدأ، جدد نيتك وخلي القراءة لربنا وحده",
  )

  /** اختيار عشوائي من غير تكرار نفس العبارة ورا بعض. */
  fun chooseBootPhrase(
    phrases: List<String>,
    lastPhrase: String,
    random: java.util.Random = java.util.Random(),
  ): String? {
    val distinct = phrases.map { it.trim() }
      .filter { it.isNotBlank() }.distinct()
    if (distinct.isEmpty()) return null
    val candidates = if (distinct.size > 1) {
      distinct.filter { it != lastPhrase.trim() }
    } else {
      // عبارة واحدة بس: ما نكررهاش ورا بعض ونزعج الناس.
      return null
    }
    return candidates[random.nextInt(candidates.size)]
  }

  fun bootPhraseIntervalMs(hours: Double): Long {
    val safe = hours.takeIf { it.isFinite() }?.coerceIn(1.0, 720.0) ?: 6.0
    return (safe * 60.0 * 60.0 * 1000.0).toLong()
      .coerceAtLeast(60L * 60 * 1000)
  }

  /**
   * مزامنة تحكم الأدمن من إعدادات الخادم. لو التفعيل أو المدة
   * اتغيروا، الموعد الجاي يتحسب من دلوقتي بالمدة الجديدة، فلا
   * إشعار فوري مزعج ولا موعد قديم يفضل شغال.
   */
  fun syncBootPhraseConfig(
    context: Context,
    settings: org.json.JSONObject?,
  ) {
    if (settings == null) return
    val hasEnabled = settings.has("boot_phrase_notifications_enabled") ||
      settings.has("boot_phrase_notification_enabled")
    val hasInterval =
      settings.has("boot_phrase_notification_interval_hours") ||
        settings.has("boot_phrase_notifications_interval_hours")
    if (!hasEnabled && !hasInterval) return
    runCatching {
      val store = Store(context)
      val oldEnabled = store.bootPhraseNotificationsEnabled
      val oldInterval = store.bootPhraseNotificationIntervalHours
      val enabled = when {
        settings.has("boot_phrase_notifications_enabled") ->
          settings.optBoolean("boot_phrase_notifications_enabled", true)
        settings.has("boot_phrase_notification_enabled") ->
          settings.optBoolean("boot_phrase_notification_enabled", true)
        else -> oldEnabled
      }
      val interval = when {
        settings.has("boot_phrase_notification_interval_hours") ->
          settings.optDouble("boot_phrase_notification_interval_hours", 6.0)
        settings.has("boot_phrase_notifications_interval_hours") ->
          settings.optDouble("boot_phrase_notifications_interval_hours", 6.0)
        else -> oldInterval
      }.takeIf { it.isFinite() }?.coerceIn(1.0, 720.0) ?: 6.0
      store.bootPhraseNotificationsEnabled = enabled
      store.bootPhraseNotificationIntervalHours = interval
      if (enabled != oldEnabled ||
        kotlin.math.abs(interval - oldInterval) > 0.000001) {
        store.bootPhraseNotificationNextMs =
          System.currentTimeMillis() + bootPhraseIntervalMs(interval)
      }
      scheduleBootPhrase(context)
    }
  }

  fun scheduleBootPhrase(context: Context, forceNext: Boolean = false) {
    runCatching {
      val store = Store(context)
      val am = context.getSystemService(AlarmManager::class.java)
      if (store.token == null || !store.bootPhraseNotificationsEnabled ||
        store.cachedMe?.optBoolean("banned", false) == true) {
        // تعطيل عبارات التدبر ما يقتلش إشعارات الصلاة أبدًا
        am?.cancel(pending(context, ACTION_BOOT_PHRASE, REQ_BOOT_PHRASE))
        return
      }
      val now = System.currentTimeMillis()
      val intervalMs = bootPhraseIntervalMs(
        store.bootPhraseNotificationIntervalHours)
      var next = store.bootPhraseNotificationNextMs
      if (forceNext || next <= now || next > now + intervalMs + 60_000L) {
        next = now + intervalMs
        store.bootPhraseNotificationNextMs = next
      }
      setAlarm(context, ACTION_BOOT_PHRASE, REQ_BOOT_PHRASE, next)
    }
  }

  fun showBootPhrase(context: Context) {
    runCatching {
      val store = Store(context)
      if (store.token == null || !store.bootPhraseNotificationsEnabled ||
        store.cachedMe?.optBoolean("banned", false) == true) return
      val config = store.cachedConfig
      val arr = config?.optJSONArray("boot_phrases")
        ?: config?.optJSONObject("settings")?.optJSONArray("boot_phrases")
      val fromServer = if (arr == null) emptyList() else List(arr.length()) {
        arr.optString(it).trim()
      }.filter { it.isNotBlank() }
      val phrase = chooseBootPhrase(
        fromServer.ifEmpty { defaultBootPhrases },
        store.lastBootPhraseNotification,
      ) ?: return
      // إشعار واحد بنفس الرقم يستبدل القديم، ويعيش ساعة بس.
      if (Notifier.show(
          context,
          "عبارة تدبر من إقرأ",
          phrase,
          NOTIFICATION_BOOT_PHRASE,
          timeoutMs = 60L * 60 * 1000,
        )) {
        store.lastBootPhraseNotification = phrase
      }
    }
  }

  /** إشعار صلاة محلي بمواقيت مدينة المستخدم (وردي اليومي). */
  fun schedulePrayer(context: Context) {
    runCatching {
      val store = Store(context)
      val am = context.getSystemService(AlarmManager::class.java)
      val cfg = com.iqra.app.data.WirdiConfig.fromJson(
        store.cachedJson("wirdi_config"))
        ?: com.iqra.app.data.WirdiConfig()
      if (store.token == null || !cfg.enabled || !cfg.notificationsEnabled ||
        store.cachedMe?.optBoolean("banned", false) == true) {
        am?.cancel(pending(context, ACTION_PRAYER, REQ_PRAYER))
        return
      }
      val loc = store.cachedJson("wirdi_location")
      val lat = loc?.optDouble("lat", 30.0444) ?: 30.0444
      val lng = loc?.optDouble("lng", 31.2357) ?: 31.2357
      val now = System.currentTimeMillis()
      val today = com.iqra.app.data.PrayerTimes.forDay(lat, lng, now)
      val prayers = listOf(
        "الفجر" to today.fajr, "الظهر" to today.dhuhr,
        "العصر" to today.asr, "المغرب" to today.maghrib,
        "العشاء" to today.isha,
      )
      val next = prayers.firstOrNull { it.second > now }
      val (name, at) = if (next != null) next else {
        val tomorrow = com.iqra.app.data.PrayerTimes.forDay(
          lat, lng, now + DAY_MS)
        "الفجر" to tomorrow.fajr
      }
      val intent = Intent(context, ReminderReceiver::class.java)
        .setAction(ACTION_PRAYER).putExtra("prayer_name", name)
      val pi = PendingIntent.getBroadcast(
        context, REQ_PRAYER, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      // إشعار الصلاة في المعاد بالضبط مش قبله
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        am?.canScheduleExactAlarms() == true) {
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
      } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        am?.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
      } else {
        am?.set(AlarmManager.RTC_WAKEUP, at, pi)
      }
    }
  }

  fun showPrayer(context: Context, name: String) {
    runCatching {
      val store = Store(context)
      // فحص وقت التنفيذ: تعطيل الورد/إشعاراته أو الحظر بعد
      // الجدولة يمنع الإشعار، مش يوصله رغم التعطيل.
      val cfg = com.iqra.app.data.WirdiConfig.fromJson(
        store.cachedJson("wirdi_config"))
        ?: com.iqra.app.data.WirdiConfig()
      if (store.token == null || !cfg.enabled ||
        !cfg.notificationsEnabled ||
        store.cachedMe?.optBoolean("banned", false) == true) return
      Notifier.show(
        context,
        "حان وقت صلاة $name",
        "قوم صلّي $name، وعلّم صح في وردك اليومي",
        NOTIFICATION_PRAYER,
        timeoutMs = 60L * 60 * 1000,
      )
    }
  }

  private fun pending(context: Context, action: String, req: Int): PendingIntent {
    val intent = Intent(context, ReminderReceiver::class.java).setAction(action)
    return PendingIntent.getBroadcast(
      context, req, intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  private fun setAlarm(context: Context, action: String, req: Int, atMs: Long) {
    val am = context.getSystemService(AlarmManager::class.java) ?: return
    val pi = pending(context, action, req)
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
      } else {
        am.set(AlarmManager.RTC_WAKEUP, atMs, pi)
      }
    }
  }

  /** جدولة/إلغاء حسب الإعدادات والدخول؛ الثابت اليومي دائمًا للمسجل */
  fun schedule(context: Context) {
    runCatching {
      val store = Store(context)
      val am = context.getSystemService(AlarmManager::class.java)
      if (store.token == null) {
        am?.cancel(pending(context, ACTION_USER, REQ_USER))
        am?.cancel(pending(context, ACTION_FIXED, REQ_FIXED))
        am?.cancel(pending(context, ACTION_INBOX, REQ_INBOX))
        am?.cancel(pending(context, ACTION_BOOT_PHRASE, REQ_BOOT_PHRASE))
        am?.cancel(pending(context, ACTION_PRAYER, REQ_PRAYER))
        cancelScheduled(context)
        return
      }
      // فحص إشعارات في الخلفية كل ربع ساعة والتطبيق مقفول (بلا
      // FCM): رصيد/سحب/إذاعة يطلعوا إشعار نظام من غير فتح التطبيق
      setAlarm(context, ACTION_INBOX, REQ_INBOX,
        System.currentTimeMillis() + 15L * 60 * 1000)
      val now = System.currentTimeMillis()
      if (store.reminderEnabled) {
        val intervalMs = store.reminderIntervalHours.coerceIn(1, 24) * 60L * 60 * 1000
        setAlarm(context, ACTION_USER, REQ_USER, now + intervalMs)
      } else {
        am?.cancel(pending(context, ACTION_USER, REQ_USER))
      }
      // الثابت: كل 24 ساعة من وقت التسجيل بالظبط
      val anchor = store.registeredAtMs.takeIf { it > 0 } ?: now.also {
        store.registeredAtMs = it
      }
      var next = anchor + DAY_MS
      while (next <= now) next += DAY_MS
      setAlarm(context, ACTION_FIXED, REQ_FIXED, next)
      scheduleBootPhrase(context)
      scheduleScheduled(context)
      schedulePrayer(context)
    }
  }

  /**
   * مهام مجدولة متعددة من الأدمن (أحمد 1.0.48): كل مهمة إشعار
   * كل يوم في وقت عشوائي جوه مدى ساعاتها (ضحى 8-11 صباحًا،
   * قيام ليل 1-5 بالليل)، ولكل مهمة منبهها وموعدها المحفوظ
   * بمعرفها فما يتغيرش مع كل فتح. نهاية أصغر من البداية =
   * المدى بيعدي نص الليل.
   */
  data class ScheduledTask(
    val id: String, val title: String, val body: String,
    val startHour: Int, val endHour: Int, val enabled: Boolean,
  )

  fun scheduledTasks(store: Store): List<ScheduledTask> {
    val raw = store.scheduledTasksJson
    if (raw.isNotBlank()) {
      val arr = runCatching { org.json.JSONArray(raw) }.getOrNull()
      if (arr != null) return List(arr.length()) { i ->
        val o = arr.optJSONObject(i) ?: org.json.JSONObject()
        ScheduledTask(
          id = o.optString("id").ifBlank { "task-$i" },
          title = o.optString("title"),
          body = o.optString("body"),
          startHour = o.optInt("start_hour", 1).coerceIn(0, 23),
          endHour = o.optInt("end_hour", 5).coerceIn(0, 23),
          enabled = o.optBoolean("enabled", true),
        )
      }
    }
    // قبل أول مزامنة للقائمة: المهمة القديمة الواحدة كما هي
    return listOf(ScheduledTask(
      id = "legacy-1",
      title = store.scheduledReminderTitle,
      body = store.scheduledReminderBody,
      startHour = store.scheduledReminderStartHour,
      endHour = store.scheduledReminderEndHour,
      enabled = store.scheduledReminderEnabled,
    ))
  }

  private fun pendingTask(context: Context, index: Int, taskId: String):
      PendingIntent {
    val intent = Intent(context, ReminderReceiver::class.java)
      .setAction(ACTION_SCHEDULED).putExtra("task_id", taskId)
    return PendingIntent.getBroadcast(
      context, REQ_SCHEDULED + index, intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  private fun cancelScheduled(context: Context) {
    val am = context.getSystemService(AlarmManager::class.java) ?: return
    for (i in 0 until 50) {
      am.cancel(pendingTask(context, i, ""))
    }
  }

  private fun nextMap(store: Store): org.json.JSONObject =
    runCatching { org.json.JSONObject(store.scheduledTaskNextJson) }
      .getOrDefault(org.json.JSONObject())

  fun scheduleScheduled(context: Context) {
    runCatching {
      val store = Store(context)
      val am = context.getSystemService(AlarmManager::class.java)
        ?: return
      cancelScheduled(context)
      if (store.token == null) return
      val now = System.currentTimeMillis()
      val next = nextMap(store)
      scheduledTasks(store).take(50).forEachIndexed { index, task ->
        if (!task.enabled) return@forEachIndexed
        var at = next.optLong(task.id, 0L)
        if (at <= now) {
          at = randomInWindow(task.startHour, task.endHour, now)
          next.put(task.id, at)
        }
        runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at,
              pendingTask(context, index, task.id))
          } else {
            am.set(AlarmManager.RTC_WAKEUP, at,
              pendingTask(context, index, task.id))
          }
        }
      }
      store.scheduledTaskNextJson = next.toString()
    }
  }

  /** وقت عشوائي بالدقيقة جوه نافذة اليوم؛ لو دلوقتي جواها
   *  يسحب بين دلوقتي+دقيقتين ونهايتها، ولو خلصت يبقى بكره.
   *  نهاية أصغر من البداية = النافذة بتعدي نص الليل. */
  fun randomInWindow(startHour: Int, endHour: Int, nowMs: Long): Long {
    val start = startHour.coerceIn(0, 23)
    var windowMinutes = (endHour.coerceIn(0, 23) - start) * 60
    if (windowMinutes <= 0) windowMinutes += 24 * 60
    // هامش 10 دقائق قبل النهاية عشان تأخير المنبه غير الدقيق
    val usable = (windowMinutes - 10).coerceAtLeast(1)
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = nowMs
    cal.set(java.util.Calendar.HOUR_OF_DAY, start)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    // نافذة بدأت امبارح ولسه شغالة (بتعدي نص الليل)
    if (cal.timeInMillis > nowMs &&
        nowMs < cal.timeInMillis - 24L * 60 * 60 * 1000 + windowMinutes * 60_000L) {
      cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
    }
    val rnd = java.util.Random()
    val windowStart = cal.timeInMillis
    val windowEnd = windowStart + usable * 60_000L
    return when {
      nowMs < windowStart ->
        windowStart + rnd.nextInt(usable) * 60_000L
      nowMs < windowEnd - 2 * 60_000L -> {
        val from = nowMs + 2 * 60_000L
        from + (rnd.nextDouble() * (windowEnd - from)).toLong()
      }
      else -> {
        cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        cal.timeInMillis + rnd.nextInt(usable) * 60_000L
      }
    }
  }

  /** بعد ضرب مهمة: نافذتها الجاية حصرًا، مفيش تكرار نفس اليوم */
  fun scheduleScheduledTomorrow(context: Context, taskId: String = "") {
    runCatching {
      val store = Store(context)
      if (store.token == null) return
      val task = scheduledTasks(store)
        .firstOrNull { it.id == taskId } ?: return
      if (!task.enabled) return
      val start = task.startHour.coerceIn(0, 23)
      var windowMinutes = (task.endHour.coerceIn(0, 23) - start) * 60
      if (windowMinutes <= 0) windowMinutes += 24 * 60
      val usable = (windowMinutes - 10).coerceAtLeast(1)
      val now = System.currentTimeMillis()
      val cal = java.util.Calendar.getInstance()
      cal.timeInMillis = now
      cal.set(java.util.Calendar.HOUR_OF_DAY, start)
      cal.set(java.util.Calendar.MINUTE, 0)
      cal.set(java.util.Calendar.SECOND, 0)
      cal.set(java.util.Calendar.MILLISECOND, 0)
      if (cal.timeInMillis > now &&
          now < cal.timeInMillis - DAY_MS + windowMinutes * 60_000L) {
        cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
      }
      cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
      val next = nextMap(store)
      next.put(task.id, cal.timeInMillis +
        java.util.Random().nextInt(usable) * 60_000L)
      store.scheduledTaskNextJson = next.toString()
      scheduleScheduled(context)
    }
  }

  fun showScheduled(context: Context, taskId: String = "") {
    runCatching {
      val store = Store(context)
      if (store.token == null) return
      val tasks = scheduledTasks(store)
      val index = tasks.indexOfFirst { it.id == taskId }
      val task = tasks.getOrNull(index) ?: return
      if (!task.enabled) return
      // الإشعار المجدول يعيش ساعة واحدة بس وبعدين يختفي لوحده
      Notifier.show(context,
        task.title.ifBlank { "إقرأ" }, task.body, 7250 + index,
        timeoutMs = 60L * 60 * 1000)
    }
  }

  /** فحص الجرس في الخلفية: طلب واحد مشفر، والجديد يطلع إشعار */
  fun checkInbox(context: Context) {
    runCatching {
      val store = Store(context)
      val token = store.token ?: return
      com.iqra.app.data.Api.token = token
      com.iqra.app.data.Api.appVersion = runCatching {
        context.packageManager
          .getPackageInfo(context.packageName, 0).versionName
      }.getOrNull().orEmpty().ifBlank { "1.0.74" }
      DeviceKey.init(context)
      val items = kotlinx.coroutines.runBlocking {
        com.iqra.app.data.Api.broadcasts()
          .let { res ->
            val arr = res.optJSONArray("items")
            if (arr == null) emptyList()
            else List(arr.length()) { arr.optJSONObject(it) ?: org.json.JSONObject() }
          }
      }
      val seen = store.seenBroadcastIds()
      val deleted = store.deletedBroadcastIds()
      val primed = store.broadcastsPrimed
      items.filter {
        !com.iqra.app.data.broadcastExpired(it)
      }.filter {
        val id = it.optString("id")
        id.isNotBlank() && id !in seen && id !in deleted
      }.forEach { b ->
        val targeted = b.optString("kind").isNotBlank() ||
          b.optString("target_username").isNotBlank()
        if (!primed && !targeted) {
          store.markBroadcastSeen(b.optString("id"))
        } else if (Notifier.show(
            context,
            com.iqra.app.data.broadcastDisplayTitle(b),
            com.iqra.app.data.broadcastDisplayBody(b),
            b.optString("id").hashCode(),
            timeoutMs = (
              com.iqra.app.data.broadcastExpiryMillis(b) -
                System.currentTimeMillis()
              ).coerceAtLeast(0L))) {
          store.markBroadcastSeen(b.optString("id"))
        }
      }
      if (!primed) store.broadcastsPrimed = true
    }
  }

  fun show(context: Context) {
    runCatching {
      val store = Store(context)
      if (store.token == null) return
      val me = store.cachedMe
      val pos = me?.optJSONObject("position")
      val surah = (pos?.optInt("surah", 1) ?: 1).coerceIn(1, 114)
      val ayah = (pos?.optInt("ayah", 1) ?: 1).coerceAtLeast(1)
      val name = runCatching { Quran.surah(surah).name }.getOrDefault("")
      val where = if (name.isNotBlank()) "سورة $name" else "سورة ${fmt(surah)}"
      Notifier.show(
        context,
        "كمل قراءتك",
        "واقف عند $where • آية رقم ${fmt(ayah)}، كمل وردك وخد جواهرك",
        7200,
        timeoutMs = 60L * 60 * 1000,
      )
    }
  }
}

class ReminderReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    when (intent.action) {
      Reminder.ACTION_USER -> {
        val store = Store(context)
        if (store.reminderEnabled && store.token != null) {
          Reminder.show(context)
        }
        Reminder.schedule(context)
      }
      Reminder.ACTION_FIXED -> {
        Reminder.show(context)
        Reminder.schedule(context)
      }
      Reminder.ACTION_SCHEDULED -> {
        val taskId = intent.getStringExtra("task_id") ?: ""
        Reminder.showScheduled(context, taskId)
        Reminder.scheduleScheduledTomorrow(context, taskId)
      }
      Reminder.ACTION_INBOX -> {
        val result = goAsync()
        Thread {
          try { Reminder.checkInbox(context) }
          finally {
            Reminder.schedule(context)
            result.finish()
          }
        }.start()
      }
      Reminder.ACTION_BOOT_PHRASE -> {
        Reminder.showBootPhrase(context)
        Reminder.scheduleBootPhrase(context, forceNext = true)
      }
      Reminder.ACTION_PRAYER -> {
        Reminder.showPrayer(
          context, intent.getStringExtra("prayer_name") ?: "الصلاة")
        Reminder.schedulePrayer(context)
      }
      Intent.ACTION_BOOT_COMPLETED -> Reminder.schedule(context)
    }
  }
}
