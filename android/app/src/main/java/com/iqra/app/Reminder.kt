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
  private const val REQ_USER = 7101
  private const val REQ_FIXED = 7102
  private const val DAY_MS = 24L * 60 * 60 * 1000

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
        return
      }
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
      Intent.ACTION_BOOT_COMPLETED -> Reminder.schedule(context)
    }
  }
}
