package com.iqra.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.iqra.app.ui.AppTexts

object Notifier {
  const val CHANNEL_ID = "iqra_broadcasts_no_vibration"

  fun ensureChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel = NotificationChannel(
        CHANNEL_ID,
        AppTexts.transform("إذاعة وإشعارات إقرأ"),
        NotificationManager.IMPORTANCE_HIGH,
      ).apply {
        description = AppTexts.transform("رسائل الإدارة وتنبيهات القراءة والسحب")
        enableVibration(false)
      }
      context.getSystemService(NotificationManager::class.java)
        ?.createNotificationChannel(channel)
    }
  }

  fun show(context: Context, title: String, body: String, id: Int,
    timeoutMs: Long = 0L): Boolean {
   return runCatching {
    ensureChannel(context)
    val intent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
      putExtra("open_broadcasts", true)
    }
    val pending = PendingIntent.getActivity(
      context, id, intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setLargeIcon(BitmapFactory.decodeResource(context.resources, R.drawable.login_hero))
      .setContentTitle(AppTexts.transform(title))
      .setContentText(AppTexts.transform(body))
      .setStyle(NotificationCompat.BigTextStyle().bigText(AppTexts.transform(body)))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setAutoCancel(true)
      .setVibrate(null)
      .setContentIntent(pending)
      .apply { if (timeoutMs > 0) setTimeoutAfter(timeoutMs) }
      .build()
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    NotificationManagerCompat.from(context).notify(id, notification)
    true
   }.getOrDefault(false)
  }

  fun cancelIds(context: Context, ids: Collection<Int>) {
    runCatching {
      val nm = NotificationManagerCompat.from(context)
      ids.forEach { nm.cancel(it) }
    }
  }

  /** مسح إشعارات رسائل بعينها من الستارة (أحمد 1.0.53: فتح الجرس
   *  كأنه قرأ كل حاجة) — مش cancelAll عشان التذكير والمهام يفضلوا */
  fun cancel(context: Context, broadcastIds: Collection<String>) {
    runCatching {
      val nm = NotificationManagerCompat.from(context)
      broadcastIds.forEach { if (it.isNotBlank()) nm.cancel(it.hashCode()) }
    }
  }
}
